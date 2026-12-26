package dev.animeshvarma.aetherion.plugins

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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

    const val HUB_OPT_OUT_KEY = "plugins.hub.opt_out"

    fun isEphemeralField(field: PluginUiField): Boolean =
        PluginJson.isEphemeralType(field.type)

    /** Picker selections carry picker session state and are never persisted. */
    fun isPersistable(field: PluginUiField): Boolean =
        field.persistent && !isEphemeralField(field)

    /** Obvious credential-style field names must not be silently saved as plain settings. */
    fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase().filter { it.isLetterOrDigit() }
        return SENSITIVE_KEY_PARTS.any { normalized.contains(it) }
    }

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

    fun filterPersistent(
        schema: PluginUiSchema,
        values: Map<String, JsonElement>
    ): Map<String, JsonElement> {
        val result = LinkedHashMap<String, JsonElement>()
        for ((key, value) in values) {
            val field = schema.settings[key] ?: continue
            if (!isPersistable(field)) continue
            if (!isValidValue(field, value)) continue
            result[key] = value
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
            result[key] = value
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
        store.getString(PluginPersistenceCodec.enabledKey(pluginId)) != "false"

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
    }

    fun hasConsent(
        pluginId: String,
        version: String,
        hash: String,
        permissions: PluginPermissions
    ): Boolean = store.getString(PluginPersistenceCodec.consentKey(pluginId)) ==
        consentSignature(version, hash, permissions)

    fun consentSignature(
        version: String,
        hash: String,
        permissions: PluginPermissions
    ): String = "$version|$hash|${permissions.signature()}"

    fun saveConsent(
        pluginId: String,
        version: String,
        hash: String,
        permissions: PluginPermissions
    ) {
        store.putString(
            PluginPersistenceCodec.consentKey(pluginId),
            consentSignature(version, hash, permissions)
        )
        store.putString(
            PluginPersistenceCodec.grantedPermissionsKey(pluginId),
            PluginJson.json.encodeToString(PluginPermissions.serializer(), permissions)
        )
    }

    fun clearConsent(pluginId: String) {
        store.remove(PluginPersistenceCodec.consentKey(pluginId))
        store.remove(PluginPersistenceCodec.grantedPermissionsKey(pluginId))
    }

    fun grantedPermissions(pluginId: String): PluginPermissions? {
        val raw = store.getString(PluginPersistenceCodec.grantedPermissionsKey(pluginId))
            ?: return null
        return runCatching {
            PluginJson.json.decodeFromString(PluginPermissions.serializer(), raw)
        }.getOrNull()
    }

    fun isHubOptOut(): Boolean = store.getString(PluginPersistenceCodec.HUB_OPT_OUT_KEY) == "true"

    fun setHubOptOut(enabled: Boolean) {
        store.putString(PluginPersistenceCodec.HUB_OPT_OUT_KEY, if (enabled) "true" else "false")
    }
}
