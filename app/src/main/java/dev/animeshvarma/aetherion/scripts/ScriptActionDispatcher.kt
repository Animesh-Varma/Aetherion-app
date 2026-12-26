package dev.animeshvarma.aetherion.scripts

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.notes.NotesActionClassification
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesActionRequest
import dev.animeshvarma.aetherion.notes.NotesActionResult
import dev.animeshvarma.aetherion.notes.NotesApprovalClass
import dev.animeshvarma.aetherion.notes.NotesApprovalGrant
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.profile.ProfileFetchOutcome
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.profile.ViewedProfile
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Host-side dispatcher for SDK action envelopes arriving from an app-hosted script.
 *
 * Classification and approval requirements are authoritative here and in [NotesActionRegistry],
 * never from the script-supplied `action_type`. Profile reads are read-only; Notes writes need a
 * fresh explicit [ScriptRunApproval] for this run and no grant is persisted. Logging actions are
 * acknowledged locally and sanitized.
 */
class ScriptActionDispatcher(
    private val handler: NotesActionHandler,
    private val profileClient: ProfileViewClient? = null,
    private val logSink: (String) -> Unit = { message ->
        LoggingInterceptor.logSanitizedDiagnostic("SCRIPTS", message)
    }
) {
    suspend fun handle(
        request: ScriptActionRequest,
        approval: ScriptRunApproval? = null,
        hostLog: (String) -> Unit = {}
    ): JsonObject {
        val action = request.action
        if (action == ACTION_LOG_INFO || action == ACTION_LOG_ERROR) {
            val raw = (request.payload["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val safe = ScriptLogSanitizer.sanitize(raw)
            if (safe.isNotBlank()) {
                logSink(safe)
                hostLog(safe)
            }
            return ScriptJson.successResponse(request.requestId)
        }

        if (action in PROFILE_READ_ACTIONS) {
            return handleProfileAction(request)
        }

        val supported = action in SUPPORTED_NOTES_ACTIONS
        val spec = NotesActionRegistry.specFor(action)
        if (!supported || spec == null) {
            return ScriptJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        }

        val grant: NotesApprovalGrant? = when (spec.classification) {
            NotesActionClassification.READ -> null
            NotesActionClassification.WRITE -> {
                if (approval?.approved != true) {
                    return ScriptJson.failedResponse(
                        request.requestId,
                        NotesErrorMapper.approvalRequired().message
                    )
                }
                NotesApprovalGrant(
                    action = spec.action,
                    approved = true,
                    classification = spec.classification,
                    approvalClass = spec.approvalClass
                )
            }
        }
        if (spec.classification == NotesActionClassification.WRITE &&
            grant?.approvalClass != spec.approvalClass
        ) {
            return ScriptJson.failedResponse(request.requestId, NotesErrorMapper.notSupported().message)
        }

        val result = handler.handle(
            NotesActionRequest(
                action = action,
                payload = request.payload,
                approval = grant
            )
        )
        return mapResult(request.requestId, result)
    }

    private suspend fun handleProfileAction(request: ScriptActionRequest): JsonObject {
        val client = profileClient
            ?: return ScriptJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        val username = (request.payload["username"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.contentOrNull
            .orEmpty()
        if (request.action == ACTION_PROFILE_GET) {
            return when (val outcome = client.fetch(username)) {
                is ProfileFetchOutcome.Success -> ScriptJson.successResponse(
                    request.requestId,
                    buildJsonObject {
                        put(
                            "profile",
                            ScriptJson.json.encodeToJsonElement(
                                ViewedProfile.serializer(),
                                outcome.profile
                            )
                        )
                    }
                )
                is ProfileFetchOutcome.Failure ->
                    ScriptJson.failedResponse(request.requestId, outcome.error.message)
            }
        }

        val resolvedUserId = client.resolveUserId(username)
        if (resolvedUserId == null) {
            return ScriptJson.failedResponse(
                request.requestId,
                "Could not find that Instagram username."
            )
        }
        return ScriptJson.successResponse(
            request.requestId,
            buildJsonObject { put("profile_id", JsonPrimitive(resolvedUserId)) }
        )
    }

    private fun mapResult(requestId: String, result: NotesActionResult): JsonObject {
        if (!result.ok) {
            val message = result.error?.message ?: DEFAULT_FAILURE_MESSAGE
            return ScriptJson.failedResponse(requestId, message)
        }
        return ScriptJson.successResponse(requestId, result.fields)
    }

    companion object {
        const val ACTION_LOG_INFO = "misc.log_info"
        const val ACTION_LOG_ERROR = "misc.log_error"
        const val ACTION_PROFILE_GET = "profile.get"
        const val ACTION_INFO_PROFILE_ID = "info.get_profile_id"
        const val UNSUPPORTED_ACTION_MESSAGE = "action not supported by Scripts host yet"
        const val DEFAULT_FAILURE_MESSAGE = "Notes action failed"
        val PROFILE_READ_ACTIONS = setOf(
            ACTION_PROFILE_GET,
            ACTION_INFO_PROFILE_ID
        )
        val SUPPORTED_NOTES_ACTIONS = setOf(
            NotesActionRegistry.PARSE,
            NotesActionRegistry.CREATE,
            NotesActionRegistry.DELETE
        )
    }
}
