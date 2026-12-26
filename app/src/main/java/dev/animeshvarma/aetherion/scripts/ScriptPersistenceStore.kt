package dev.animeshvarma.aetherion.scripts

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

interface ScriptKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPreferencesScriptStore(context: Context) : ScriptKeyValueStore {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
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
        const val PREFS_NAME = "aetherion_scripts"
    }
}

/** Validation/filtering of persisted values; only explicitly persistent fields are saved. */
object ScriptPersistenceCodec {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun storageKey(moduleName: String): String =
        "scripts.${moduleName.removePrefix("scripts.")}.values"

    fun isEphemeralField(field: ScriptUiField): Boolean =
        field.type.equals("music_picker", ignoreCase = true)

    /** Music-picker selections carry picker session state and are never persisted. */
    fun isPersistable(field: ScriptUiField): Boolean =
        field.persistent && !isEphemeralField(field)

    fun isValidValue(field: ScriptUiField, value: JsonElement): Boolean {
        if (field.type.lowercase() == "music_picker") {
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
        schema: ScriptUiSchema,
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

class ScriptPersistenceStore(
    private val store: ScriptKeyValueStore
) {
    fun load(moduleName: String, schema: ScriptUiSchema): Map<String, JsonElement> {
        val root = ScriptPersistenceCodec.decode(
            store.getString(ScriptPersistenceCodec.storageKey(moduleName))
        ) ?: return emptyMap()
        val result = LinkedHashMap<String, JsonElement>()
        for ((key, value) in root) {
            val field = schema.settings[key] ?: continue
            if (!ScriptPersistenceCodec.isPersistable(field)) continue
            if (!ScriptPersistenceCodec.isValidValue(field, value)) continue
            result[key] = value
        }
        return result
    }

    fun save(
        moduleName: String,
        schema: ScriptUiSchema,
        values: Map<String, JsonElement>
    ) {
        val filtered = ScriptPersistenceCodec.filterPersistent(schema, values)
        val key = ScriptPersistenceCodec.storageKey(moduleName)
        if (filtered.isEmpty()) {
            store.remove(key)
        } else {
            store.putString(key, JsonObject(filtered).toString())
        }
    }

    fun clear(moduleName: String) {
        store.remove(ScriptPersistenceCodec.storageKey(moduleName))
    }
}
