package dev.animeshvarma.aetherion.plugins

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

interface PluginKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
    fun allKeys(): Set<String>
}

class SharedPreferencesPluginStore(
    context: Context,
    prefsName: String = PREFS_NAME
) : PluginKeyValueStore {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun allKeys(): Set<String> = prefs.all.keys.toSet()

    companion object {
        const val PREFS_NAME = "aetherion_plugins"
    }
}

/** Validation/filtering of persisted values; only explicitly persistent fields are saved. */
object PluginPersistenceCodec {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun storageKey(moduleName: String): String =
        "plugins.${moduleName.removePrefix("plugins.")}.values"

    fun enabledKey(pluginId: String): String = "plugins.$pluginId.enabled"

    fun deletedKey(pluginId: String): String = "plugins.$pluginId.deleted"

    fun consentKey(pluginId: String): String = "plugins.$pluginId.consent"

    fun grantedPermissionsKey(pluginId: String): String = "plugins.$pluginId.permissions"

    fun grantedSyncSecondsKey(pluginId: String): String = "plugins.$pluginId.granted_sync_seconds"

    fun hubInstalledKey(pluginId: String): String = "plugins.$pluginId.hub_installed"

    fun hubUpdateOptOutKey(pluginId: String): String = "plugins.$pluginId.hub_update_opt_out"

    fun backgroundAutoKey(pluginId: String): String = "plugins.$pluginId.background_auto"

    fun memoryKey(pluginId: String): String = "plugins.$pluginId.memory"

    fun isEphemeralField(field: PluginUiField): Boolean =
        PluginJson.isEphemeralType(field.type)

    /**
     * Music/location pickers never persist (session IDs/coordinates stay ephemeral). A GIF
     * picker may opt in for a non-sensitive config choice (Euterpe's idle GIF) and is
     * sanitized to gif_media_id/is_sticker by [sanitizePersistedValue].
     */
    fun isPersistable(field: PluginUiField): Boolean {
        if (!field.persistent) return false
        return when (field.type.lowercase()) {
            "music_picker", "location_picker" -> false
            else -> true
        }
    }

    /** Obvious credential-style field names must not be silently saved as plain settings. */
    fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase().filter { it.isLetterOrDigit() }
        return SENSITIVE_KEY_PARTS.any { normalized.contains(it) }
    }

    const val MAX_APP_PICKER_ITEMS = 64
    private val APP_PACKAGE_PATTERN = Regex("^[A-Za-z0-9_.]{1,200}$")

    private val SENSITIVE_KEY_PARTS = listOf(
        "apikey",
        "accesskey",
        "secret",
        "token",
        "password",
        "passwd",
        "credential"
    )

    fun isValidValue(field: PluginUiField, value: JsonElement): Boolean {
        if (field.type.equals("app_picker", ignoreCase = true)) {
            val array = value as? JsonArray ?: return false
            if (array.size > MAX_APP_PICKER_ITEMS) return false
            return array.all { item ->
                val primitive = item as? JsonPrimitive ?: return@all false
                primitive.isString && primitive.contentOrNull?.trim()?.let {
                    APP_PACKAGE_PATTERN.matches(it)
                } == true
            }
        }
        if (PluginJson.isEphemeralType(field.type)) {
            return value is JsonObject || value is JsonNull
        }
        val primitive = value as? JsonPrimitive ?: return false
        return when (field.type.lowercase()) {
            "bool" -> !primitive.isString && primitive.booleanOrNull != null
            "string", "oauth" -> primitive.isString
            "dropdown" -> {
                if (!primitive.isString) return false
                val content = primitive.contentOrNull ?: return false
                field.options?.contains(content) == true
            }
            "style_picker" -> {
                if (!primitive.isString) return false
                val content = primitive.contentOrNull ?: return false
                field.styles?.any { it.id == content } == true
            }
            "integer", "int" -> {
                if (primitive.isString) return false
                val number = primitive.intOrNull ?: return false
                val min = field.min
                val max = field.max
                (min == null || number >= min) && (max == null || number <= max)
            }
            else -> false
        }
    }

    /**
     * Keep only non-sensitive identifiers for persistent picker values: a persisted GIF is
     * just `gif_media_id` + optional `is_sticker` (no display title/preview URL).
     */
    fun sanitizePersistedValue(field: PluginUiField, value: JsonElement): JsonElement? {
        if (field.type.equals("app_picker", ignoreCase = true)) {
            val array = value as? JsonArray ?: return null
            val packages = LinkedHashSet<String>()
            for (item in array) {
                val primitive = item as? JsonPrimitive ?: continue
                if (!primitive.isString) continue
                val packageName = primitive.contentOrNull?.trim().orEmpty()
                if (APP_PACKAGE_PATTERN.matches(packageName)) packages += packageName
                if (packages.size >= MAX_APP_PICKER_ITEMS) break
            }
            return JsonArray(packages.map { JsonPrimitive(it) })
        }
        if (field.type.equals("gif_picker", ignoreCase = true)) {
            val obj = value as? JsonObject ?: return null
            val id = obj["gif_media_id"] as? JsonPrimitive
            if (id == null || !id.isString || id.content.isBlank()) return null
            val cleaned = LinkedHashMap<String, JsonElement>()
            cleaned["gif_media_id"] = JsonPrimitive(id.content.trim())
            val sticker = obj["is_sticker"] as? JsonPrimitive
            if (sticker != null && !sticker.isString) {
                cleaned["is_sticker"] = sticker
            }
            return JsonObject(cleaned)
        }
        return value
    }

    fun filterPersistent(
        schema: PluginUiSchema,
        values: Map<String, JsonElement>
    ): Map<String, JsonElement> {
        val result = LinkedHashMap<String, JsonElement>()
        for ((key, value) in values) {
            val field = schema.settings[key] ?: continue
            if (!isPersistable(field)) continue
            if (!isValidValue(field, value)) continue
            val sanitized = sanitizePersistedValue(field, value) ?: continue
            result[key] = sanitized
        }
        return result
    }

    fun decode(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }
}

class PluginPersistenceStore(
    private val store: PluginKeyValueStore
) {
    fun load(moduleName: String, schema: PluginUiSchema): Map<String, JsonElement> {
        val root = PluginPersistenceCodec.decode(
            store.getString(PluginPersistenceCodec.storageKey(moduleName))
        ) ?: return emptyMap()
        val result = LinkedHashMap<String, JsonElement>()
        for ((key, value) in root) {
            val field = schema.settings[key] ?: continue
            if (!PluginPersistenceCodec.isPersistable(field)) continue
            if (!PluginPersistenceCodec.isValidValue(field, value)) continue
            val sanitized = PluginPersistenceCodec.sanitizePersistedValue(field, value) ?: continue
            result[key] = sanitized
        }
        return result
    }

    fun save(
        moduleName: String,
        schema: PluginUiSchema,
        values: Map<String, JsonElement>
    ) {
        val filtered = PluginPersistenceCodec.filterPersistent(schema, values)
        val key = PluginPersistenceCodec.storageKey(moduleName)
        if (filtered.isEmpty()) {
            store.remove(key)
        } else {
            store.putString(key, JsonObject(filtered).toString())
        }
    }

    fun clear(moduleName: String) {
        store.remove(PluginPersistenceCodec.storageKey(moduleName))
    }

    fun isEnabled(pluginId: String): Boolean =
        store.getString(PluginPersistenceCodec.enabledKey(pluginId)) == "true"

    fun setEnabled(pluginId: String, enabled: Boolean) {
        store.putString(PluginPersistenceCodec.enabledKey(pluginId), if (enabled) "true" else "false")
    }

    fun isDeleted(pluginId: String): Boolean =
        store.getString(PluginPersistenceCodec.deletedKey(pluginId)) == "true"

    fun setDeleted(pluginId: String, deleted: Boolean) {
        if (deleted) {
            store.putString(PluginPersistenceCodec.deletedKey(pluginId), "true")
        } else {
            store.remove(PluginPersistenceCodec.deletedKey(pluginId))
        }
    }

    fun clearPluginState(pluginId: String, moduleName: String) {
        clear(moduleName)
        store.remove(PluginPersistenceCodec.enabledKey(pluginId))
        clearConsent(pluginId)
        store.remove(PluginPersistenceCodec.hubUpdateOptOutKey(pluginId))
        store.remove(PluginPersistenceCodec.memoryKey(pluginId))
        store.remove(PluginPersistenceCodec.hubInstalledKey(pluginId))
    }

    /** Remember the last Hub-installed bundle identity so outdated installs can be offered updates. */
    fun saveHubInstalled(pluginId: String, version: String, hash: String) {
        if (pluginId.isBlank() || version.isBlank() || hash.isBlank()) return
        store.putString(
            PluginPersistenceCodec.hubInstalledKey(pluginId),
            version + "|" + hash
        )
    }

    fun hubInstalledVersionHash(pluginId: String): Pair<String, String>? {
        val raw = store.getString(PluginPersistenceCodec.hubInstalledKey(pluginId)) ?: return null
        val parts = raw.split("|", limit = 2)
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return parts[0] to parts[1]
    }

    /** Legacy/migration fallback: parse version|hash from the persisted consent signature. */
    fun consentedVersionHash(pluginId: String): Pair<String, String>? {
        val raw = store.getString(PluginPersistenceCodec.consentKey(pluginId)) ?: return null
        val parts = raw.split("|")
        if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return parts[0] to parts[1]
    }

    fun clearHubInstalled(pluginId: String) {
        store.remove(PluginPersistenceCodec.hubInstalledKey(pluginId))
    }

    /**
     * Plugin-scoped persistent memory for `misc.memory_save`/`misc.memory_retrieve` (used by
     * plugins with the storage scope). Values are capped, never logged, and cleared on delete.
     */
    fun saveMemory(pluginId: String, key: String, value: JsonElement): Boolean {
        if (!validMemoryId(pluginId) || !validMemoryKey(key)) return false
        val current = decodeMemory(pluginId).toMutableMap()
        current[key] = value
        val serialized = JsonObject(current).toString()
        if (serialized.length > MAX_MEMORY_CHARS) return false
        store.putString(PluginPersistenceCodec.memoryKey(pluginId), serialized)
        return true
    }

    fun retrieveMemory(pluginId: String, key: String): JsonElement? {
        if (!validMemoryId(pluginId) || !validMemoryKey(key)) return null
        return decodeMemory(pluginId)[key]
    }

    /** Raw persisted plugin settings value for a host-recognized key (e.g. poll_minutes). */
    fun loadRawValue(moduleName: String, key: String): JsonElement? {
        val root = PluginPersistenceCodec.decode(
            store.getString(PluginPersistenceCodec.storageKey(moduleName))
        ) ?: return null
        return root[key]
    }

    private fun decodeMemory(pluginId: String): JsonObject =
        PluginPersistenceCodec.decode(store.getString(PluginPersistenceCodec.memoryKey(pluginId)))
            ?: JsonObject(emptyMap())

    private fun validMemoryId(value: String): Boolean =
        Regex("^[A-Za-z0-9_.-]{1,64}$").matches(value)

    private fun validMemoryKey(value: String): Boolean =
        Regex("^[A-Za-z0-9_.-]{1,64}$").matches(value)

    fun hasConsent(
        pluginId: String,
        version: String,
        hash: String,
        permissions: PluginPermissions,
        backgroundSyncSeconds: Int
    ): Boolean {
        val normalized = permissions.normalizedOrNull() ?: return false
        return store.getString(PluginPersistenceCodec.consentKey(pluginId)) ==
            consentSignature(version, hash, normalized, backgroundSyncSeconds)
    }

    fun consentSignature(
        version: String,
        hash: String,
        permissions: PluginPermissions,
        backgroundSyncSeconds: Int
    ): String {
        val normalized = permissions.normalizedOrNull() ?: return "invalid"
        return "$version|$hash|${normalized.signature()}|$backgroundSyncSeconds"
    }

    fun saveConsent(
        pluginId: String,
        version: String,
        hash: String,
        permissions: PluginPermissions,
        backgroundSyncSeconds: Int
    ) {
        val normalized = permissions.normalizedOrNull() ?: return
        store.putString(
            PluginPersistenceCodec.consentKey(pluginId),
            consentSignature(version, hash, normalized, backgroundSyncSeconds)
        )
        store.putString(
            PluginPersistenceCodec.grantedPermissionsKey(pluginId),
            PluginJson.json.encodeToString(PluginPermissions.serializer(), normalized)
        )
        store.putString(
            PluginPersistenceCodec.grantedSyncSecondsKey(pluginId),
            backgroundSyncSeconds.toString()
        )
    }

    fun clearConsent(pluginId: String) {
        store.remove(PluginPersistenceCodec.consentKey(pluginId))
        store.remove(PluginPersistenceCodec.grantedPermissionsKey(pluginId))
        store.remove(PluginPersistenceCodec.grantedSyncSecondsKey(pluginId))
        store.remove(PluginPersistenceCodec.backgroundAutoKey(pluginId))
    }

    fun grantedBackgroundSyncSeconds(pluginId: String): Int? =
        store.getString(PluginPersistenceCodec.grantedSyncSecondsKey(pluginId))?.toIntOrNull()

    fun grantedPermissions(pluginId: String): PluginPermissions? {
        val raw = store.getString(PluginPersistenceCodec.grantedPermissionsKey(pluginId))
            ?: return null
        return runCatching {
            PluginJson.json.decodeFromString(PluginPermissions.serializer(), raw).normalizedOrNull()
        }.getOrNull()
    }

    fun isHubUpdateOptOut(pluginId: String): Boolean =
        store.getString(PluginPersistenceCodec.hubUpdateOptOutKey(pluginId)) == "true"

    fun setHubUpdateOptOut(pluginId: String, enabled: Boolean) {
        if (enabled) {
            store.putString(PluginPersistenceCodec.hubUpdateOptOutKey(pluginId), "true")
        } else {
            store.remove(PluginPersistenceCodec.hubUpdateOptOutKey(pluginId))
        }
    }

    /** True when any installed, enabled plugin has an explicit background auto opt-in + consent. */
    fun hasEnabledBackgroundAutoOptIn(): Boolean {
        for (key in store.allKeys()) {
            if (!key.startsWith("plugins.") || !key.endsWith(".background_auto")) continue
            val pluginId = key.removePrefix("plugins.").removeSuffix(".background_auto")
            if (pluginId.isBlank()) continue
            if (store.getString(key) != "true") continue
            if (!isEnabled(pluginId)) continue
            if (store.getString(PluginPersistenceCodec.consentKey(pluginId)).isNullOrBlank()) continue
            return true
        }
        return false
    }

    companion object {
        private const val MAX_MEMORY_CHARS = 16_384
    }

    fun isBackgroundAutoOptIn(pluginId: String): Boolean =
        store.getString(PluginPersistenceCodec.backgroundAutoKey(pluginId)) == "true"

    fun setBackgroundAutoOptIn(pluginId: String, enabled: Boolean) {
        if (enabled) {
            store.putString(PluginPersistenceCodec.backgroundAutoKey(pluginId), "true")
        } else {
            store.remove(PluginPersistenceCodec.backgroundAutoKey(pluginId))
        }
    }
}
