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
import java.util.Locale

/** Canonical validation for declared permission scopes and exact HTTPS network hosts. */
object PluginPermissionPolicy {
    val ALLOWED_ACTION_SCOPES: Set<String> = setOf(
        "profile.read",
        "media.read",
        "notes.read",
        "notes.create",
        "notes.delete"
    )
    private val HOSTNAME_LABEL = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    fun normalizeDomain(raw: String, field: String = "network_domains"): String {
        if (raw.isEmpty()) {
            throw IllegalArgumentException("$field entry must not be empty; expected an exact hostname")
        }
        if (raw != raw.trim() || raw.any { it.isWhitespace() }) {
            throw IllegalArgumentException("$field entry must not contain whitespace; expected an exact hostname: '$raw'")
        }
        val lower = raw.lowercase(Locale.ROOT)
        if (listOf("://", "/", "@", ":", "*", "?", "#").any { it in lower }) {
            throw IllegalArgumentException(
                "$field entry must be an exact hostname without scheme, path, port, userinfo, or wildcard: '$raw'"
            )
        }
        if (lower.startsWith(".") || lower.endsWith(".") || ".." in lower) {
            throw IllegalArgumentException(
                "$field entry is not a valid exact hostname (leading/trailing dot or empty label): '$raw'"
            )
        }
        if (lower.length > 253) {
            throw IllegalArgumentException("$field entry is not a valid exact hostname (too long): '$raw'")
        }
        val labels = lower.split(".")
        if (labels.size < 2) {
            throw IllegalArgumentException("$field entry must be a multi-label hostname: '$raw'")
        }
        if (labels.any { !HOSTNAME_LABEL.matches(it) }) {
            throw IllegalArgumentException("$field entry has an invalid hostname label: '$raw'")
        }
        if (labels.last().all { it.isDigit() }) {
            throw IllegalArgumentException("$field entry must be a hostname, not an IP address: '$raw'")
        }
        return lower
    }

    fun normalizeDomains(raw: List<String>, field: String = "network_domains"): List<String> {
        val result = LinkedHashSet<String>()
        for (item in raw) result += normalizeDomain(item, field)
        return result.toList()
    }

    fun normalizeActions(raw: List<String>, field: String = "actions"): List<String> {
        val result = LinkedHashSet<String>()
        for (item in raw) {
            if (item.isEmpty()) {
                throw IllegalArgumentException("$field entry must not be empty")
            }
            if (item != item.trim() || item.any { it.isWhitespace() }) {
                throw IllegalArgumentException("$field entry must not contain whitespace: '$item'")
            }
            val lower = item.lowercase(Locale.ROOT)
            if (lower !in ALLOWED_ACTION_SCOPES) {
                throw IllegalArgumentException(
                    "$field entry is not a supported permission scope: '$item' " +
                        "(expected one of: ${ALLOWED_ACTION_SCOPES.sorted().joinToString(", ")})"
                )
            }
            result += lower
        }
        return result.toList()
    }

    fun normalized(permissions: PluginPermissions): PluginPermissions? = runCatching {
        permissions.copy(
            actions = normalizeActions(permissions.actions),
            networkDomains = normalizeDomains(permissions.networkDomains)
        )
    }.getOrNull()
}

@Serializable
data class PluginPermissions(
    val actions: List<String> = emptyList(),
    @SerialName("network_domains") val networkDomains: List<String> = emptyList(),
    val storage: Boolean = false,
    val secrets: List<String> = emptyList(),
    @SerialName("background_work") val backgroundWork: Boolean = false,
    @SerialName("no_step") val noStep: Boolean = false
) {
    fun normalizedOrNull(): PluginPermissions? = PluginPermissionPolicy.normalized(this)

    fun isValid(): Boolean = normalizedOrNull() != null

    fun signature(): String {
        val normalized = normalizedOrNull()
        if (normalized == null) {
            return "invalid|" + buildString {
                append(actions.joinToString(",") { it.lowercase(Locale.ROOT) })
                append('|')
                append(networkDomains.joinToString(",") { it.lowercase(Locale.ROOT) })
                append('|')
                append(storage)
                append('|')
                append(secrets.distinct().sorted().joinToString(","))
                append('|')
                append(backgroundWork)
                append('|')
                append(noStep)
            }
        }
        return buildString {
            append(normalized.actions.distinct().sorted().joinToString(","))
            append('|')
            append(normalized.networkDomains.distinct().sorted().joinToString(","))
            append('|')
            append(normalized.storage)
            append('|')
            append(normalized.secrets.distinct().sorted().joinToString(","))
            append('|')
            append(normalized.backgroundWork)
            append('|')
            append(normalized.noStep)
        }
    }

    fun expandedFrom(previous: PluginPermissions): Boolean {
        val currentNormalized = normalizedOrNull() ?: return true
        val previousNormalized = previous.normalizedOrNull() ?: return true
        val oldActions = previousNormalized.actions.toSet()
        val oldDomains = previousNormalized.networkDomains.toSet()
        val oldSecrets = previousNormalized.secrets.toSet()
        return currentNormalized.actions.any { it !in oldActions } ||
            currentNormalized.networkDomains.any { it !in oldDomains } ||
            currentNormalized.secrets.any { it !in oldSecrets } ||
            (currentNormalized.storage && !previousNormalized.storage) ||
            (currentNormalized.backgroundWork && !previousNormalized.backgroundWork) ||
            (currentNormalized.noStep && !previousNormalized.noStep)
    }
}

/** Authoritative plugin metadata from the app-owned Included manifest or a Hub manifest. */
@Serializable
data class PluginManifest(
    val id: String = "",
    val module: String = "",
    val title: String = "",
    val version: String = "",
    val publisher: String = "",
    @SerialName("developer_email") val developerEmail: String = "",
    val description: String = "",
    val logo: String = "",
    val source: String = "included",
    @SerialName("hub_reviewed") val hubReviewed: Boolean = false,
    @SerialName("action_label") val actionLabel: String = "Run",
    @SerialName("confirm_run") val confirmRun: Boolean = false,
    @SerialName("confirm_title") val confirmTitle: String = "",
    @SerialName("confirm_message") val confirmMessage: String = "",
    val hash: String = "",
    @SerialName("background_sync_seconds") val backgroundSyncSeconds: Int = 0,
    val permissions: PluginPermissions = PluginPermissions()
)

/** Optional developer contact email from a Hub manifest; only simple validated addresses are linked. */
object PluginDeveloperContact {
    private val EMAIL_PATTERN = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun valid(email: String): String? {
        val clean = email.trim()
        return clean.takeIf { it.length <= 254 && EMAIL_PATTERN.matches(it) }
    }

    fun mailto(email: String): String? = valid(email)?.let { "mailto:$it" }
}

@Serializable
data class PluginManifestFile(
    val version: Int = 1,
    val plugins: List<PluginManifest> = emptyList()
)

@Serializable
data class DiscoveredPlugin(
    val module: String = "",
    @SerialName("declared_permissions") val declaredPermissions: PluginPermissions? = null
)

/** Display model built from the authoritative manifest (or marked unofficial for local files). */
data class PluginDescriptor(
    val module: String,
    val id: String,
    val title: String,
    val description: String,
    val version: String,
    val publisher: String,
    val developerEmail: String = "",
    val source: String,
    val hubReviewed: Boolean = false,
    val logo: String = "",
    val hash: String = "",
    val actionLabel: String = "Run",
    val confirmRun: Boolean = false,
    val confirmTitle: String = "",
    val confirmMessage: String = "",
    val permissions: PluginPermissions = PluginPermissions(),
    val backgroundSyncSeconds: Int = 0,
    val compatibilityIssue: String? = null
) {
    val isCustom: Boolean get() = module.startsWith("custom.")
    val isIncluded: Boolean get() = source == "included"
    val isUnofficial: Boolean get() = source == "unofficial"
}

/** Schema field returned by plugin build_ui(). */
@Serializable
data class PluginStyleOption(
    val id: String = "",
    val label: String = "",
    @SerialName("background_hex") val backgroundHex: String = "",
    @SerialName("text_hex") val textHex: String = ""
)

@Serializable
data class PluginUiField(
    val type: String,
    val label: String = "",
    val default: JsonElement? = null,
    val description: String = "",
    val persistent: Boolean = false,
    val multiline: Boolean = false,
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

/** Explicit per-run approval captured by the plugin confirmation dialog. Never persisted. */
data class PluginRunApproval(
    val approved: Boolean = false
) {
    companion object {
        val None = PluginRunApproval(approved = false)
        val PerRunApproved = PluginRunApproval(approved = true)
    }
}

object PluginJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    val EPHEMERAL_FIELD_TYPES = setOf("music_picker", "location_picker", "gif_picker")
    private val modulePattern = Regex("^(plugins|custom)\\.[A-Za-z_][A-Za-z0-9_]{0,63}$")

    fun isEphemeralType(type: String): Boolean =
        type.lowercase() in EPHEMERAL_FIELD_TYPES

    fun parseDiscoveredPlugins(raw: String): List<DiscoveredPlugin> {
        val decoded = runCatching {
            json.decodeFromString(ListSerializer(DiscoveredPlugin.serializer()), raw)
        }.getOrElse { return emptyList() }
        val byModule = LinkedHashMap<String, DiscoveredPlugin>()
        for (item in decoded) {
            if (!modulePattern.matches(item.module)) continue
            val normalizedPermissions = if (item.declaredPermissions != null) {
                item.declaredPermissions.normalizedOrNull() ?: continue
            } else {
                null
            }
            byModule.putIfAbsent(item.module, item.copy(declaredPermissions = normalizedPermissions))
        }
        return byModule.values.toList()
    }

    private fun normalizedManifest(manifest: PluginManifest): PluginManifest {
        val normalized = manifest.permissions.normalizedOrNull()
            ?: throw IllegalArgumentException(
                "Plugin manifest permissions are invalid: network_domains must be exact " +
                    "hostnames and actions must be supported permission scopes."
            )
        return manifest.copy(permissions = normalized)
    }

    fun parseManifestFile(raw: String): PluginManifestFile {
        val parsed = json.decodeFromString(PluginManifestFile.serializer(), raw)
        return parsed.copy(plugins = parsed.plugins.map(::normalizedManifest))
    }

    fun parseManifest(raw: String): PluginManifest =
        normalizedManifest(json.decodeFromString(PluginManifest.serializer(), raw))

    fun parseUiSchema(raw: String): PluginUiSchema =
        json.decodeFromString(PluginUiSchema.serializer(), raw)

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
