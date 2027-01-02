package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.media.NowPlayingState
import dev.animeshvarma.aetherion.network.ExternalJsonClient
import dev.animeshvarma.aetherion.network.ExternalTextClient
import dev.animeshvarma.aetherion.network.NativeSteps
import dev.animeshvarma.aetherion.network.PreWriteActivity
import dev.animeshvarma.aetherion.network.WarmupLog
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.notes.NotesActionClassification
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesActionRequest
import dev.animeshvarma.aetherion.notes.NotesActionResult
import dev.animeshvarma.aetherion.notes.NotesApprovalClass
import dev.animeshvarma.aetherion.notes.NotesApprovalGrant
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.MusicMatcher
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.profile.ProfileFetchOutcome
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.profile.ViewedProfile
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Host-side dispatcher for SDK action envelopes arriving from an app-hosted plugin.
 *
 * Every envelope is authorized here, including envelopes sent by plugin Python code through the
 * SDK transport directly; the plugin-supplied `action_type` is never trusted for classification
 * or approval. [NotesActionRegistry] is authoritative for Notes read/write classes. Profile and
 * media reads are read-only; Notes writes need a fresh explicit [PluginRunApproval] for this run
 * and no grant is persisted. Network actions are allowed only for the calling plugin's granted
 * exact hosts. `misc.log_info`/`misc.log_error` are intentionally local-only sanitized logging
 * actions that need no declared scope (but still respect the foreground gate). Any other action
 * is rejected as unsupported. Approved note creates first run the injected read-only composer
 * preload activity and report it to the Activity panel.
 */
class PluginActionDispatcher(
    private val handler: NotesActionHandler,
    private val profileClient: ProfileViewClient? = null,
    private val preWriteActivity: PreWriteActivity? = null,
    private val nativeSteps: NativeSteps? = null,
    private val notesPickerClient: NotesPickerClient? = null,
    private val externalJsonClient: ExternalJsonClient? = null,
    private val externalTextClient: ExternalTextClient? = null,
    private val nowPlayingState: NowPlayingState? = null,
    private val logSink: (String) -> Unit = { message ->
        LoggingInterceptor.logSanitizedDiagnostic("PLUGINS", message)
    },
    private val foregroundState: AppForegroundState,
    private val mediaAccessProvider: () -> Boolean = { false },
    private val persistenceStore: PluginPersistenceStore? = null
) {
    suspend fun handle(
        request: PluginActionRequest,
        permissions: PluginPermissions,
        approval: PluginRunApproval? = null,
        hostLog: (String) -> Unit = {},
        warmupLog: (WarmupLog) -> Unit = { entry -> hostLog(entry.message) },
        pluginId: String? = null
    ): JsonObject {
        val action = request.action
        if (!permissions.backgroundWork && !foregroundState.isForeground()) {
            return PluginJson.failedResponse(request.requestId, FOREGROUND_ONLY_MESSAGE)
        }
        if (action in LOCAL_LOG_ACTIONS) {
            val raw = (request.payload["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val safe = PluginLogSanitizer.sanitize(raw)
            if (safe.isNotBlank()) {
                logSink(safe)
                hostLog(safe)
            }
            return PluginJson.successResponse(request.requestId)
        }

        if (action !in SUPPORTED_HOST_ACTIONS) {
            return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        }
        if (!isActionPermitted(action, request.payload, permissions)) {
            return PluginJson.failedResponse(request.requestId, ACTION_NOT_PERMITTED_MESSAGE)
        }

        if (action in PROFILE_READ_ACTIONS) {
            prepareNative(action, permissions, warmupLog)
            return handleProfileAction(request)
        }
        if (action == ACTION_NOTES_FIND_MUSIC) {
            prepareNative(action, permissions, warmupLog)
            return handleFindMusic(request)
        }
        if (action == ACTION_NET_GET_JSON) {
            return handleNetGetJson(request, permissions)
        }
        if (action == ACTION_NET_GET_TEXT) {
            return handleNetGetText(request, permissions)
        }
        if (action == ACTION_MEDIA_NOW_PLAYING) {
            return handleMediaNowPlaying(request)
        }
        if (action == ACTION_MEMORY_SAVE) {
            return handleMemorySave(request, pluginId)
        }
        if (action == ACTION_MEMORY_RETRIEVE) {
            return handleMemoryRetrieve(request, pluginId)
        }

        val supported = action in SUPPORTED_NOTES_ACTIONS
        val spec = NotesActionRegistry.specFor(action)
        if (!supported || spec == null) {
            return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        }

        val grant: NotesApprovalGrant? = when (spec.classification) {
            NotesActionClassification.READ -> null
            NotesActionClassification.WRITE -> {
                if (approval?.approved != true) {
                    return PluginJson.failedResponse(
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
            return PluginJson.failedResponse(request.requestId, NotesErrorMapper.notSupported().message)
        }
        prepareNative(action, permissions, warmupLog)

        val result = handler.handle(
            NotesActionRequest(
                action = action,
                payload = request.payload,
                approval = grant
            ),
            actor = pluginId
        )
        return mapResult(request.requestId, result)
    }

    private suspend fun prepareNative(
        action: String,
        permissions: PluginPermissions,
        warmupLog: (WarmupLog) -> Unit
    ) {
        if (permissions.noStep) return
        if (nativeSteps != null) {
            nativeSteps.prepare(action, warmupLog)
        } else if (action == NotesActionRegistry.CREATE) {
            preWriteActivity?.run(action, warmupLog)
        }
    }

    private fun payloadText(request: PluginActionRequest, key: String): String =
        (request.payload[key] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull && it.isString }
            ?.contentOrNull
            .orEmpty()
            .trim()

    private suspend fun handleFindMusic(request: PluginActionRequest): JsonObject {
        val client = notesPickerClient
            ?: return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        val query = payloadText(request, "query")
        val title = payloadText(request, "title")
        val artist = payloadText(request, "artist")
        val album = payloadText(request, "album")
        if (title.isBlank()) {
            if (query.isEmpty()) {
                return PluginJson.failedResponse(request.requestId, "Enter a song to search for.")
            }
            return when (val outcome = client.searchMusic(query)) {
                is NotesOutcome.Success -> {
                    val track = outcome.value.firstOrNull()
                        ?: return PluginJson.failedResponse(request.requestId, "No matching song found.")
                    PluginJson.successResponse(
                        request.requestId,
                        buildJsonObject { put("music", track.toFieldJson()) }
                    )
                }
                is NotesOutcome.Failure ->
                    PluginJson.failedResponse(request.requestId, outcome.error.message)
            }
        }

        var bestTrack: MusicPickerSelection? = null
        var bestScore = 0.0
        var lastError: String? = null
        for (variant in MusicMatcher.queries(title, artist, album)) {
            when (val outcome = client.searchMusic(variant)) {
                is NotesOutcome.Success -> {
                    val match = MusicMatcher.best(title, artist, outcome.value)
                    if (match != null && match.score > bestScore) {
                        bestScore = match.score
                        bestTrack = match.track
                    }
                }
                is NotesOutcome.Failure -> lastError = outcome.error.message
            }
            if (bestScore >= 0.90) break
        }
        val track = bestTrack ?: return PluginJson.failedResponse(
            request.requestId,
            lastError?.takeIf { it.isNotBlank() } ?: "No matching song found on Instagram."
        )
        return PluginJson.successResponse(
            request.requestId,
            buildJsonObject {
                put("music", track.toFieldJson())
                put("match_score", kotlinx.serialization.json.JsonPrimitive(bestScore))
            }
        )
    }

    private suspend fun handleNetGetJson(
        request: PluginActionRequest,
        permissions: PluginPermissions
    ): JsonObject {
        val client = externalJsonClient
            ?: return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        val allowedHosts = normalizedNetworkHosts(permissions)
            ?: return PluginJson.failedResponse(request.requestId, ACTION_NOT_PERMITTED_MESSAGE)
        val urlPrimitive = request.payload["url"] as? JsonPrimitive
        val url = urlPrimitive
            ?.takeIf { it !is JsonNull && it.isString }
            ?.contentOrNull
            .orEmpty()
        val result = client.getJson(url, allowedHosts)
        return if (result.ok && result.json != null) {
            PluginJson.successResponse(
                request.requestId,
                buildJsonObject { put("json", result.json) }
            )
        } else {
            PluginJson.failedResponse(
                request.requestId,
                result.errorMessage ?: "External request failed."
            )
        }
    }

    private fun handleMediaNowPlaying(request: PluginActionRequest): JsonObject {
        val track = nowPlayingState?.track?.value
        val playing = track != null && track.playing && track.title.isNotBlank()
        return PluginJson.successResponse(
            request.requestId,
            buildJsonObject {
                put("playing", JsonPrimitive(playing))
                put("media_access", JsonPrimitive(mediaAccessProvider()))
                put(
                    "last_played_at_ms",
                    nowPlayingState?.lastPlayedAtMs?.let { JsonPrimitive(it) } ?: JsonNull
                )
                if (playing && track != null) {
                    put("package_name", JsonPrimitive(track.packageName))
                    put("app_label", JsonPrimitive(track.appLabel))
                    put(
                        "track",
                        buildJsonObject {
                            put("title", JsonPrimitive(track.title))
                            put("artist", JsonPrimitive(track.artist))
                            put("album", JsonPrimitive(track.album))
                            put("source", JsonPrimitive(track.source))
                            put("package_name", JsonPrimitive(track.packageName))
                            put("app_label", JsonPrimitive(track.appLabel))
                        }
                    )
                } else {
                    put("track", JsonNull)
                }
            }
        )
    }

    private suspend fun handleNetGetText(
        request: PluginActionRequest,
        permissions: PluginPermissions
    ): JsonObject {
        val client = externalTextClient
            ?: return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        val allowedHosts = normalizedNetworkHosts(permissions)
            ?: return PluginJson.failedResponse(request.requestId, ACTION_NOT_PERMITTED_MESSAGE)
        val urlPrimitive = request.payload["url"] as? JsonPrimitive
        val url = urlPrimitive
            ?.takeIf { it !is JsonNull && it.isString }
            ?.contentOrNull
            .orEmpty()
        val result = client.getText(url, allowedHosts)
        return if (result.ok && result.text != null) {
            PluginJson.successResponse(
                request.requestId,
                buildJsonObject { put("text", result.text) }
            )
        } else {
            PluginJson.failedResponse(
                request.requestId,
                result.errorMessage ?: "External request failed."
            )
        }
    }

    private fun normalizedNetworkHosts(permissions: PluginPermissions): Set<String>? =
        permissions.normalizedOrNull()?.networkDomains?.toSet()

    private fun isActionPermitted(
        action: String,
        payload: JsonObject,
        permissions: PluginPermissions
    ): Boolean {
        val normalized = permissions.normalizedOrNull() ?: return false
        if (action == ACTION_NET_GET_JSON || action == ACTION_NET_GET_TEXT) {
            val allowedHosts = normalized.networkDomains.toSet()
            val url = (payload["url"] as? JsonPrimitive)
                ?.takeIf { it !is JsonNull && it.isString }
                ?.contentOrNull
                .orEmpty()
                .trim()
            val parsed = url.toHttpUrlOrNull() ?: return false
            if (parsed.scheme != "https" || parsed.port != 443) return false
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
            val host = parsed.host.lowercase()
            return host in allowedHosts
        }
        if (action == ACTION_MEMORY_SAVE || action == ACTION_MEMORY_RETRIEVE) {
            return normalized.storage
        }
        val scope = when (action) {
            NotesActionRegistry.PARSE, ACTION_NOTES_FIND_MUSIC -> "notes.read"
            ACTION_PROFILE_GET, ACTION_INFO_PROFILE_ID -> "profile.read"
            ACTION_MEDIA_NOW_PLAYING -> "media.read"
            NotesActionRegistry.CREATE -> "notes.create"
            NotesActionRegistry.DELETE -> "notes.delete"
            else -> null
        } ?: return false
        return scope in normalized.actions
    }

    private suspend fun handleProfileAction(request: PluginActionRequest): JsonObject {
        val client = profileClient
            ?: return PluginJson.failedResponse(request.requestId, UNSUPPORTED_ACTION_MESSAGE)
        val username = (request.payload["username"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.contentOrNull
            .orEmpty()
        if (request.action == ACTION_PROFILE_GET) {
            return when (val outcome = client.fetch(username)) {
                is ProfileFetchOutcome.Success -> PluginJson.successResponse(
                    request.requestId,
                    buildJsonObject {
                        put(
                            "profile",
                            PluginJson.json.encodeToJsonElement(
                                ViewedProfile.serializer(),
                                outcome.profile
                            )
                        )
                    }
                )
                is ProfileFetchOutcome.Failure ->
                    PluginJson.failedResponse(request.requestId, outcome.error.message)
            }
        }

        val resolvedUserId = client.resolveUserId(username)
        if (resolvedUserId == null) {
            return PluginJson.failedResponse(
                request.requestId,
                "Could not find that Instagram username."
            )
        }
        return PluginJson.successResponse(
            request.requestId,
            buildJsonObject { put("profile_id", JsonPrimitive(resolvedUserId)) }
        )
    }

    private fun handleMemorySave(request: PluginActionRequest, pluginId: String?): JsonObject {
        val store = persistenceStore
            ?: return PluginJson.failedResponse(request.requestId, MEMORY_UNAVAILABLE_MESSAGE)
        val id = pluginId?.takeIf { it.isNotBlank() }
            ?: return PluginJson.failedResponse(request.requestId, MEMORY_UNAVAILABLE_MESSAGE)
        val key = (request.payload["key"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull && it.isString }
            ?.contentOrNull
            ?.takeIf { MEMORY_KEY_PATTERN.matches(it) }
            ?: return PluginJson.failedResponse(request.requestId, "Invalid memory key.")
        val value = request.payload["value"] ?: JsonNull
        return if (store.saveMemory(id, key, value)) {
            PluginJson.successResponse(
                request.requestId,
                buildJsonObject { put("saved", JsonPrimitive(true)) }
            )
        } else {
            PluginJson.failedResponse(request.requestId, "Could not save plugin memory.")
        }
    }

    private fun handleMemoryRetrieve(request: PluginActionRequest, pluginId: String?): JsonObject {
        val store = persistenceStore
            ?: return PluginJson.failedResponse(request.requestId, MEMORY_UNAVAILABLE_MESSAGE)
        val id = pluginId?.takeIf { it.isNotBlank() }
            ?: return PluginJson.failedResponse(request.requestId, MEMORY_UNAVAILABLE_MESSAGE)
        val key = (request.payload["key"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull && it.isString }
            ?.contentOrNull
            ?.takeIf { MEMORY_KEY_PATTERN.matches(it) }
            ?: return PluginJson.failedResponse(request.requestId, "Invalid memory key.")
        val value = store.retrieveMemory(id, key)
        return PluginJson.successResponse(
            request.requestId,
            buildJsonObject {
                put("value", value ?: JsonNull)
                put("found", JsonPrimitive(value != null))
            }
        )
    }

    private fun mapResult(requestId: String, result: NotesActionResult): JsonObject {
        if (!result.ok) {
            val message = result.error?.message ?: DEFAULT_FAILURE_MESSAGE
            return PluginJson.failedResponse(requestId, message)
        }
        return PluginJson.successResponse(requestId, result.fields)
    }

    companion object {
        const val ACTION_LOG_INFO = "misc.log_info"
        const val ACTION_LOG_ERROR = "misc.log_error"
        const val ACTION_PROFILE_GET = "profile.get"
        const val ACTION_INFO_PROFILE_ID = "info.get_profile_id"
        const val ACTION_NOTES_FIND_MUSIC = "notes.find_music"
        const val ACTION_NET_GET_JSON = "net.get_json"
        const val ACTION_NET_GET_TEXT = "net.get_text"
        const val ACTION_MEDIA_NOW_PLAYING = "media.now_playing"
        const val ACTION_MEMORY_SAVE = "misc.memory_save"
        const val ACTION_MEMORY_RETRIEVE = "misc.memory_retrieve"
        val LOCAL_LOG_ACTIONS = setOf(ACTION_LOG_INFO, ACTION_LOG_ERROR)
        const val MEMORY_UNAVAILABLE_MESSAGE = "Plugin storage is unavailable."
        private val MEMORY_KEY_PATTERN = Regex("^[A-Za-z0-9_.-]{1,64}$")
        const val UNSUPPORTED_ACTION_MESSAGE = "action not supported by Plugins host yet"
        const val ACTION_NOT_PERMITTED_MESSAGE = "Action is not permitted for this plugin."
        const val FOREGROUND_ONLY_MESSAGE =
            "This plugin is foreground-only and cannot act while Aetherion is in the background."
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
        val SUPPORTED_HOST_ACTIONS = PROFILE_READ_ACTIONS + SUPPORTED_NOTES_ACTIONS +
            setOf(
                ACTION_NOTES_FIND_MUSIC,
                ACTION_NET_GET_JSON,
                ACTION_NET_GET_TEXT,
                ACTION_MEDIA_NOW_PLAYING,
                ACTION_MEMORY_SAVE,
                ACTION_MEMORY_RETRIEVE
            )
    }
}
