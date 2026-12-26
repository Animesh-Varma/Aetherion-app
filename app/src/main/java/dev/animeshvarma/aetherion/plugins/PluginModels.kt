package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One plugin declared by the Python plugin package metadata. */
@Serializable
data class PluginDescriptor(
    val module: String = "",
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val version: String = "",
    @SerialName("action_label") val actionLabel: String = "Run",
    @SerialName("confirm_run") val confirmRun: Boolean = false,
    @SerialName("confirm_title") val confirmTitle: String = "",
    @SerialName("confirm_message") val confirmMessage: String = ""
)

@Serializable
data class PluginStyleOption(
    val id: String = "",
    val label: String = "",
    @SerialName("background_hex") val backgroundHex: String = "",
    @SerialName("text_hex") val textHex: String = ""
)

/** One dynamic field rendered by a plugin's settings page from its `build_ui()` schema. */
@Serializable
data class PluginUiField(
    val type: String,
    val label: String = "",
    val default: JsonElement? = null,
    val description: String = "",
    val persistent: Boolean = false,
    val options: List<String>? = null,
    val styles: List<PluginStyleOption>? = null,
    val min: Int? = null,
    val max: Int? = null,
    val provider: String? = null,
    val icon: String? = null
)

@Serializable
data class PluginUiSchema(
    @SerialName("plugin_title") val title: String = "",
    @SerialName("plugin_description") val description: String = "",
    val settings: Map<String, PluginUiField> = emptyMap()
)

/** Parsed SDK action request forwarded by the Python transport bridge. */
data class PluginActionRequest(
    val requestId: String,
    val action: String,
    val actionType: String,
    val priority: String,
    val payload: JsonObject
)

data class PluginRunOutcome(
    val result: JsonElement?,
    val actions: List<PluginActionRequest>,
    val logs: List<String>
)

/**
 * Explicit per-run approval captured by the Scripts UI confirmation dialog.
 * Never persisted and never inferred from script-supplied action_type values.
 */
data class PluginRunApproval(
    val approved: Boolean = false
) {
    companion object {
        val None = PluginRunApproval(approved = false)
        val PerRunApproved = PluginRunApproval(approved = true)
    }
}

/** Pure JSON helpers, usable from JVM unit tests without Chaquopy. */
object PluginJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    val EPHEMERAL_FIELD_TYPES = setOf("music_picker", "location_picker", "gif_picker")
    private val pluginModulePattern = Regex("^plugins\\.[A-Za-z_][A-Za-z0-9_]*$")
    private val pluginIdPattern = Regex("^[A-Za-z0-9_.-]{1,64}$")

    fun isEphemeralType(type: String): Boolean =
        type.lowercase() in EPHEMERAL_FIELD_TYPES

    fun parsePlugins(raw: String): List<PluginDescriptor> {
        val decoded = runCatching {
            json.decodeFromString(ListSerializer(PluginDescriptor.serializer()), raw)
        }.getOrElse { return emptyList() }
        val byId = LinkedHashMap<String, PluginDescriptor>()
        for (item in decoded) {
            if (!pluginModulePattern.matches(item.module)) continue
            if (!pluginIdPattern.matches(item.id)) continue
            if (item.title.isBlank()) continue
            val safe = item.copy(
                title = item.title.trim().take(80),
                description = item.description.trim().take(300),
                version = item.version.trim().take(32).ifBlank { "0.0.0" },
                actionLabel = item.actionLabel.trim().take(40).ifBlank { "Run" },
                confirmTitle = item.confirmTitle.trim().take(80),
                confirmMessage = item.confirmMessage.trim().take(200)
            )
            byId.putIfAbsent(safe.id, safe)
        }
        return byId.values.toList()
    }

    fun parseUiSchema(raw: String): PluginUiSchema {
        val schema = json.decodeFromString(PluginUiSchema.serializer(), raw)
        if (schema.settings.values.none { field ->
                isEphemeralType(field.type) && field.persistent
            }
        ) {
            return schema
        }
        // Picker sessions contain one-shot IDs and must never be persisted, regardless of the
        // schema flag supplied by a plugin.
        val normalized = LinkedHashMap<String, PluginUiField>()
        for ((key, field) in schema.settings) {
            normalized[key] = if (isEphemeralType(field.type) && field.persistent) {
                field.copy(persistent = false)
            } else {
                field
            }
        }
        return schema.copy(settings = normalized)
    }

    fun parseRequest(raw: String): PluginActionRequest {
        val root = json.parseToJsonElement(raw).jsonObject
        return PluginActionRequest(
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
        schema: PluginUiSchema,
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
            "error_message" to JsonPrimitive(PluginLogSanitizer.sanitize(errorMessage))
        )
    )
}
