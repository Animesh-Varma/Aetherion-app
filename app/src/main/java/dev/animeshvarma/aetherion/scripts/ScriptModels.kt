package dev.animeshvarma.aetherion.scripts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One dynamic field rendered by the Scripts tab from a script's `build_ui()` schema. */
@Serializable
data class ScriptUiField(
    val type: String,
    val label: String = "",
    val default: JsonElement? = null,
    val description: String = "",
    val persistent: Boolean = false,
    val options: List<String>? = null,
    val min: Int? = null,
    val max: Int? = null,
    val provider: String? = null,
    val icon: String? = null
)

@Serializable
data class ScriptUiSchema(
    @SerialName("plugin_title") val title: String = "",
    @SerialName("plugin_description") val description: String = "",
    val settings: Map<String, ScriptUiField> = emptyMap()
)

/** Parsed SDK action request forwarded by the Python transport bridge. */
data class ScriptActionRequest(
    val requestId: String,
    val action: String,
    val actionType: String,
    val priority: String,
    val payload: JsonObject
)

data class ScriptRunOutcome(
    val result: JsonElement?,
    val actions: List<ScriptActionRequest>,
    val logs: List<String>
)

/**
 * Explicit per-run approval captured by the Scripts UI confirmation dialog.
 * Never persisted and never inferred from script-supplied action_type values.
 */
data class ScriptRunApproval(
    val approved: Boolean = false
) {
    companion object {
        val None = ScriptRunApproval(approved = false)
        val PerRunApproved = ScriptRunApproval(approved = true)
    }
}

/** Pure JSON helpers, usable from JVM unit tests without Chaquopy. */
object ScriptJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun parseUiSchema(raw: String): ScriptUiSchema {
        val schema = json.decodeFromString(ScriptUiSchema.serializer(), raw)
        if (schema.settings.values.none { field ->
                field.type.equals("music_picker", ignoreCase = true) && field.persistent
            }
        ) {
            return schema
        }
        // Picker sessions contain one-shot IDs and must never be persisted, regardless of the
        // schema flag supplied by a script.
        val normalized = LinkedHashMap<String, ScriptUiField>()
        for ((key, field) in schema.settings) {
            normalized[key] = if (
                field.type.equals("music_picker", ignoreCase = true) && field.persistent
            ) {
                field.copy(persistent = false)
            } else {
                field
            }
        }
        return schema.copy(settings = normalized)
    }

    fun parseRequest(raw: String): ScriptActionRequest {
        val root = json.parseToJsonElement(raw).jsonObject
        return ScriptActionRequest(
            requestId = root["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            action = root["action"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            actionType = root["action_type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            priority = root["priority"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            payload = root["payload"]?.jsonObject ?: JsonObject(emptyMap())
        )
    }

    /**
     * Values for `run(sdk, options, log)`: start from field defaults, overlay
     * persisted values only for `persistent = true` fields, then explicit input.
     */
    fun optionsPayload(
        schema: ScriptUiSchema,
        persistedValues: Map<String, JsonElement> = emptyMap(),
        input: Map<String, JsonElement> = emptyMap()
    ): JsonObject {
        val merged = LinkedHashMap<String, JsonElement>()
        for ((key, field) in schema.settings) {
            val default = field.default
            if (default != null && default !is JsonNull) {
                merged[key] = default
            }
            if (field.persistent) {
                persistedValues[key]?.let { merged[key] = it }
            }
            input[key]?.let { merged[key] = it }
        }
        return JsonObject(merged)
    }

    fun successResponse(
        requestId: String,
        data: JsonElement = JsonObject(emptyMap())
    ): JsonObject = JsonObject(
        mapOf(
            "request_id" to JsonPrimitive(requestId),
            "status" to JsonPrimitive("SUCCESS"),
            "data" to data,
            "error_message" to JsonNull
        )
    )

    fun failedResponse(
        requestId: String,
        errorMessage: String
    ): JsonObject = JsonObject(
        mapOf(
            "request_id" to JsonPrimitive(requestId),
            "status" to JsonPrimitive("FAILED"),
            "data" to JsonNull,
            "error_message" to JsonPrimitive(ScriptLogSanitizer.sanitize(errorMessage))
        )
    )
}
