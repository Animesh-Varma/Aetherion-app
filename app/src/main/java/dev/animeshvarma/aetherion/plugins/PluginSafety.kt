package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.profile.ViewedProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull

/** Short, sanitized logs for the Scripts panel/LoggingInterceptor. */
object PluginLogSanitizer {
    private const val MAX_LINE_LENGTH = 220

    private val assignmentPattern = Regex(
        "(?i)\\b(note_id|item_id|user_id|target_user_id|username|user_name|target_username|" +
            "thread_id|sessionid|ds_user_id|ig_auth|authorization|cookie|set-cookie|password|" +
            "passwd|api_key|apikey|client_secret|secret|credential|credentials|token|" +
            "access_token|refresh_token|x-ig-[a-z0-9-]+|ig-u-[a-z0-9-]+)\\s*[=:]\\s*([^\\s,;\\]\\}]+)"
    )
    private val bearerPattern = Regex("(?i)\\bBearer\\s+\\S+")

    fun sanitize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var text = raw.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim()
        text = text.replace(Regex("\\s+"), " ")
        text = text.replace(bearerPattern, "Bearer <redacted>")
        text = text.replace(assignmentPattern) { match ->
            "${match.groupValues[1]}=<redacted>"
        }
        text = LoggingInterceptor.redact(text)
        if (text.length > MAX_LINE_LENGTH) {
            text = text.take(MAX_LINE_LENGTH - 3) + "..."
        }
        return text
    }
}

data class PluginResultPresentation(
    val ok: Boolean,
    val message: String,
    val profile: ViewedProfile? = null
)

/** Turns a script result into a small human-friendly status plus optional profile view. */
object PluginResultPresenter {
    fun present(result: JsonElement?): PluginResultPresentation {
        if (result == null || result is JsonNull) {
            return PluginResultPresentation(false, "No result returned.")
        }
        val obj = result as? JsonObject
            ?: return PluginResultPresentation(false, "Unexpected script result.")
        val ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull ?: true
        if (!ok) {
            val error = (obj["error"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            val message = PluginLogSanitizer.sanitize(error ?: "Something went wrong.")
                .ifBlank { "Something went wrong." }
            return PluginResultPresentation(false, message)
        }
        val view = (obj["view"] as? JsonPrimitive)?.contentOrNull
        val profileElement = obj["profile"]
        if (view == "profile") {
            val profile = (profileElement as? JsonObject)?.let { element ->
                runCatching {
                    PluginJson.json.decodeFromJsonElement(ViewedProfile.serializer(), element)
                }.getOrNull()
            } ?: return PluginResultPresentation(false, "Could not open that profile.")
            return PluginResultPresentation(true, "Profile loaded.", profile)
        }
        val action = (obj["action"] as? JsonPrimitive)?.contentOrNull
        val explicit = (obj["message"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }
        val message = explicit?.let { PluginLogSanitizer.sanitize(it) }
            ?.takeIf { it.isNotBlank() }
            ?: when (action) {
                "notes.create" -> "Note shared."
                else -> "Done."
            }
        return PluginResultPresentation(true, message)
    }
}

/**
 * Safe, short result summary for the UI. Raw response payloads (note text, IDs, music asset
 * IDs, theme/URL values) are never copied into the display string.
 */
object PluginResultSummary {
    private val allowedTopLevelScalars = listOf(
        "ok", "mode", "action", "status", "scope", "visibility", "color",
        "has_music", "has_gif", "has_location", "comments_enabled"
    )

    fun summarize(result: JsonElement?): String {
        if (result == null || result is JsonNull) return "No result returned."
        val obj = result as? JsonObject
            ?: return "Result unavailable (non-object response)."
        val safe = LinkedHashMap<String, JsonElement>()
        for (key in allowedTopLevelScalars) {
            val value = obj[key] ?: continue
            if (value is JsonPrimitive && value !is JsonNull) {
                safe[key] = value
            }
        }
        (obj["error"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
            safe["error"] = JsonPrimitive(PluginLogSanitizer.sanitize(it))
        }
        for (presenceKey in listOf("target_username", "target_user_id", "note_id")) {
            val value = obj[presenceKey]
            if (value != null && value !is JsonNull) {
                safe["${presenceKey}_present"] = JsonPrimitive(true)
            }
        }

        val response = obj["response"] as? JsonObject
        if (response != null) {
            (response["status"] as? JsonPrimitive)?.contentOrNull?.let {
                safe["response_status"] = JsonPrimitive(it)
            }
            (response["error_message"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() }?.let {
                    safe["response_error"] = JsonPrimitive(PluginLogSanitizer.sanitize(it))
                }
            val data = response["data"] as? JsonObject
            if (data != null) {
                (data["notes"] as? JsonArray)?.let { notes ->
                    safe["notes_count"] = JsonPrimitive(notes.size)
                }
                (data["sparse_item_count"] as? JsonPrimitive)?.intOrNull?.let {
                    safe["sparse_item_count"] = JsonPrimitive(it)
                }
                (data["from_cache"] as? JsonPrimitive)?.booleanOrNull?.let {
                    safe["from_cache"] = JsonPrimitive(it)
                }
                val note = data["note"] as? JsonObject
                if (note != null) {
                    safe["has_note"] = JsonPrimitive(true)
                    if ((note["note_id"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true) {
                        safe["note_id_present"] = JsonPrimitive(true)
                    }
                    (note["text"] as? JsonPrimitive)?.contentOrNull?.let {
                        safe["text_len"] = JsonPrimitive(it.length)
                    }
                    (note["note_style"] as? JsonPrimitive)?.contentOrNull?.let {
                        safe["note_style"] = JsonPrimitive(it)
                    }
                    (note["audience"] as? JsonPrimitive)?.contentOrNull?.let {
                        safe["audience"] = JsonPrimitive(it)
                    }
                    (note["custom_theme"] as? JsonObject)?.let {
                        safe["custom_theme_present"] = JsonPrimitive(true)
                    }
                    (note["has_music"] as? JsonPrimitive)?.booleanOrNull?.let {
                        safe["has_music"] = JsonPrimitive(it)
                    }
                    (note["success"] as? JsonPrimitive)?.booleanOrNull?.let {
                        safe["create_success"] = JsonPrimitive(it)
                    }
                }
                if ((data["deleted_item_id"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true) {
                    safe["deleted_item_id_present"] = JsonPrimitive(true)
                }
                (data["verified"] as? JsonPrimitive)?.booleanOrNull?.let {
                    safe["verified"] = JsonPrimitive(it)
                }
                (data["already_absent"] as? JsonPrimitive)?.booleanOrNull?.let {
                    safe["already_absent"] = JsonPrimitive(it)
                }
            }
        }
        return JsonObject(safe).toString()
    }
}
