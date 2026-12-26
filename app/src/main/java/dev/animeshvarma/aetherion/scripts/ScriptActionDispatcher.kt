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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Host-side dispatcher for SDK action envelopes arriving from an app-hosted script.
 *
 * Classification and approval requirements come from [NotesActionRegistry], never from the
 * script-supplied `action_type`. Writes need a fresh explicit [ScriptRunApproval] for this run;
 * no grant is persisted. Logging actions are acknowledged locally and sanitized.
 */
class ScriptActionDispatcher(
    private val handler: NotesActionHandler,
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
        const val UNSUPPORTED_ACTION_MESSAGE = "action not supported by Scripts host yet"
        const val DEFAULT_FAILURE_MESSAGE = "Notes action failed"
        val SUPPORTED_NOTES_ACTIONS = setOf(
            NotesActionRegistry.PARSE,
            NotesActionRegistry.CREATE,
            NotesActionRegistry.DELETE
        )
    }
}
