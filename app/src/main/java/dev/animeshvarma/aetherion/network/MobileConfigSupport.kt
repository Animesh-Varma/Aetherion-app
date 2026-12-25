package dev.animeshvarma.aetherion.network

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object MobileConfigConstants {
    const val TD_V2_ID = "36878096738025908"
    const val CONGESTION_KEY_ID = "36878096738091445"
    const val CONGESTION_VALUE_ID = "36878096738156982"
    const val TD_V2_HEADER = "x-fb-tasos-td-v2-config"
    const val CONGESTION_HEADER = "x-meta-tasos-congestion-config"
    const val QUERY_HASH = "b852ff09c77f3f39784ab5a3fd92fba7"
    const val ONE_QUERY_HASH =
        "6ffcc9dc6ac1b8133d88d9f3d636304800d474805da3ce1fb54c1c5baeaf4f21"

    val TARGET_IDS = listOf(TD_V2_ID, CONGESTION_KEY_ID, CONGESTION_VALUE_ID)

    fun signedBody(deviceId: String, familyDeviceId: String): String {
        val payload = buildString {
            append("\"query_hash\":\"").append(QUERY_HASH).append("\",")
            append("\"one_query_hash\":\"").append(ONE_QUERY_HASH).append("\",")
            append("\"bool_opt_policy\":\"0\",")
            append("\"device_id\":\"").append(escapeJson(deviceId)).append("\",")
            append("\"family_device_id\":\"").append(escapeJson(familyDeviceId)).append("\",")
            append("\"fetch_type\":\"SYNC_FULL\",")
            append("\"unit_type\":\"1\",")
            append("\"use_case\":\"STANDARD\",")
            append("\"fetch_mode\":\"CONFIG_SYNC_ONLY\",")
            append("\"missing_params_count\":\"0\",")
            append("\"mobileconfigsessionless\":\"\"")
        }
        return "SIGNATURE.{" + payload + "}"
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}

data class MobileConfigValues(
    val tdV2: String? = null,
    val congestionKey: String? = null,
    val congestionValue: String? = null
) {
    fun hasAny(): Boolean =
        !tdV2.isNullOrBlank() || !congestionKey.isNullOrBlank() || !congestionValue.isNullOrBlank()
}

data class MobileConfigTargetFinding(
    val id: String,
    val presentInJson: Boolean,
    val presentInRaw: Boolean,
    val valueType: String?,
    val valueLength: Int?,
    val valueFormat: String?
) {
    val label: String
        get() = when (id) {
            MobileConfigConstants.TD_V2_ID -> "td_v2"
            MobileConfigConstants.CONGESTION_KEY_ID -> "cong_key"
            else -> "cong_value"
        }
}

data class MobileConfigConfigsStructure(
    val present: Boolean = false,
    val containerType: String? = null,
    val keyCount: Int? = null,
    val entries: List<String> = emptyList(),
    val indicatorFields: List<String> = emptyList()
) {
    fun sanitizedSummary(): String {
        if (!present) return "configs=absent"
        val type = containerType ?: "unknown"
        val count = keyCount ?: 0
        val entryText = entries.joinToString(",")
        val indicatorText = indicatorFields.joinToString(",")
        return "configs_kind=$type configs_key_count=$count " +
            "configs_entries=[$entryText] configs_indicator_fields=[$indicatorText]"
    }
}

data class MobileConfigInspection(
    val bodyKind: String,
    val bodyLength: Int,
    val contentType: String?,
    val topLevelKeys: List<String>,
    val targets: List<MobileConfigTargetFinding>,
    val values: MobileConfigValues,
    val messageRawLength: Int? = null,
    val messageSafeValue: String? = null,
    val bodyStatusRawLength: Int? = null,
    val bodyStatusSafeValue: String? = null,
    val configs: MobileConfigConfigsStructure = MobileConfigConfigsStructure()
) {
    val congestionKeyCanonical: Boolean
        get() = values.congestionKey == MobileConfigConstants.CONGESTION_HEADER

    fun sanitizedSummary(httpStatus: Int, headersReady: Boolean): String {
        val safeContentType = contentType
            ?.takeIf { it.length <= 100 && it.matches(Regex("[A-Za-z0-9./;= +_-]+")) }
            ?: "unparsed"
        val targetParts = targets.joinToString(" ") { finding ->
            val present = if (finding.presentInJson) "json" else "absent"
            val raw = if (finding.presentInRaw) "raw" else "no_raw"
            val type = finding.valueType ?: "none"
            val len = finding.valueLength?.toString() ?: "0"
            val fmt = finding.valueFormat ?: "none"
            "${finding.label}=$present/$raw type=$type len=$len format=$fmt"
        }
        val messagePart = when {
            messageSafeValue != null -> "error_message_safe=$messageSafeValue"
            messageRawLength != null -> "error_message_len=$messageRawLength"
            else -> "error_message=absent"
        }
        val bodyStatusPart = when {
            bodyStatusSafeValue != null -> "json_status_safe=$bodyStatusSafeValue"
            bodyStatusRawLength != null -> "json_status_len=$bodyStatusRawLength"
            else -> "json_status=absent"
        }
        return "status=$httpStatus body_kind=$bodyKind body_bytes=$bodyLength " +
            "content_type=$safeContentType top_keys=[${topLevelKeys.joinToString(",")}] " +
            "$messagePart $bodyStatusPart ${configs.sanitizedSummary()} " +
            "$targetParts congestion_key_canonical=$congestionKeyCanonical " +
            "headers_ready=$headersReady td_v2_len=${values.tdV2?.length ?: 0} " +
            "cong_key_len=${values.congestionKey?.length ?: 0} " +
            "cong_value_len=${values.congestionValue?.length ?: 0}"
    }
}

object MobileConfigParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val safeKey = Regex("[A-Za-z0-9_.-]{1,64}")
    private val safeDiagnosticText = Regex("[A-Za-z0-9 ._:\\-]{1,80}")
    private val longHexPattern = Regex("[A-Fa-f0-9]{12,}")
    private val tokenLikePattern = Regex("[A-Za-z0-9_\\-]{32,}")
    private const val MAX_CONFIG_ENTRY_LOGS = 48

    fun inspect(bodyBytes: ByteArray, contentType: String?): MobileConfigInspection {
        val text = String(bodyBytes, Charsets.UTF_8)
        val root = if (text.isBlank()) null else runCatching {
            json.parseToJsonElement(text)
        }.getOrNull()
        val bodyKind = when {
            bodyBytes.isEmpty() -> "empty"
            root != null -> "json"
            looksBinary(bodyBytes) -> "binary"
            else -> "non_json"
        }
        val topKeys = when (root) {
            is JsonObject -> root.entries.take(32).map { (key, value) ->
                val safe = if (safeKey.matches(key)) key else "<field>"
                "$safe:${jsonType(value)}"
            }
            is JsonArray -> listOf("array:${root.size}")
            else -> emptyList()
        }
        val found = if (root != null) findTargets(root) else emptyMap()
        val values = MobileConfigValues(
            tdV2 = plainString(found[MobileConfigConstants.TD_V2_ID])?.takeIf { it.isNotBlank() },
            congestionKey = plainString(found[MobileConfigConstants.CONGESTION_KEY_ID])
                ?.takeIf { it.isNotBlank() },
            congestionValue = plainString(found[MobileConfigConstants.CONGESTION_VALUE_ID])
                ?.takeIf { it.isNotBlank() }
        )
        val targets = MobileConfigConstants.TARGET_IDS.map { id ->
            val element = found[id]
            val value = plainString(element)?.takeIf { it.isNotBlank() }
            MobileConfigTargetFinding(
                id = id,
                presentInJson = element != null,
                presentInRaw = text.contains(id),
                valueType = element?.let { jsonType(it) },
                valueLength = value?.length,
                valueFormat = value?.let { formatClass(it) }
            )
        }
        val rootObj = root as? JsonObject
        val messageRaw = plainString(rootObj?.get("message"))
        val bodyStatusRaw = plainString(rootObj?.get("status"))
        val configsStructure = describeConfigs(rootObj?.get("configs"))
        return MobileConfigInspection(
            bodyKind = bodyKind,
            bodyLength = bodyBytes.size,
            contentType = contentType,
            topLevelKeys = topKeys,
            targets = targets,
            values = values,
            messageRawLength = messageRaw?.length,
            messageSafeValue = safeDiagnosticValue(messageRaw),
            bodyStatusRawLength = bodyStatusRaw?.length,
            bodyStatusSafeValue = safeDiagnosticValue(bodyStatusRaw),
            configs = configsStructure
        )
    }

    private fun describeConfigs(configs: JsonElement?): MobileConfigConfigsStructure {
        if (configs == null || configs is JsonNull) return MobileConfigConfigsStructure(present = false)
        val objectConfigs = configs as? JsonObject
        if (objectConfigs == null) {
            val type = jsonType(configs)
            val detail = if (configs is JsonPrimitive && configs.isString) {
                "string(len=${configs.content.length},fmt=${formatClass(configs.content)})"
            } else {
                type
            }
            return MobileConfigConfigsStructure(
                present = true,
                containerType = type,
                keyCount = null,
                entries = listOf("<value>:$detail")
            )
        }
        val entries = mutableListOf<String>()
        val indicators = mutableListOf<String>()
        var count = 0
        fun addEntry(prefix: String, key: String, value: JsonElement, depth: Int) {
            if (count >= MAX_CONFIG_ENTRY_LOGS) return
            val safe = safeKey.matches(key)
            val safeName = if (safe) key else "<field>"
            val path = if (prefix.isEmpty()) safeName else "$prefix.$safeName"
            val description = describeValue(value, depth)
            val line = if (description.startsWith("object(") || description.startsWith("array(")) {
                "$path:$description"
            } else {
                "$path:$description"
            }
            entries += line
            count++
            if (safe && isIndicatorKey(key)) indicators += "$path:$description"
            if (value is JsonObject && depth < 2) {
                value.forEach { (childKey, childValue) ->
                    addEntry(path, childKey, childValue, depth + 1)
                }
            }
        }
        objectConfigs.forEach { (key, value) -> addEntry("", key, value, 0) }
        return MobileConfigConfigsStructure(
            present = true,
            containerType = "object",
            keyCount = objectConfigs.size,
            entries = entries,
            indicatorFields = indicators
        )
    }

    private fun describeValue(value: JsonElement, depth: Int): String = when (value) {
        is JsonObject -> "object(size=${value.size})"
        is JsonArray -> "array(size=${value.size})"
        is JsonNull -> "null"
        is JsonPrimitive -> when {
            value.isString -> "string(len=${value.content.length},fmt=${formatClass(value.content)})"
            value.content == "true" || value.content == "false" -> "boolean"
            else -> "number"
        }
        else -> "unknown"
    }

    private fun isIndicatorKey(key: String): Boolean {
        val lower = key.lowercase()
        return lower.contains("schema") ||
            lower.contains("version") ||
            lower.contains("params_map") ||
            lower.contains("param_map") ||
            lower == "params"
    }

    internal fun safeDiagnosticValue(value: String?): String? {
        if (value == null || value.isEmpty() || value.length > 80) return null
        if (!safeDiagnosticText.matches(value)) return null
        if (value.contains('@')) return null
        if (longHexPattern.containsMatchIn(value)) return null
        if (tokenLikePattern.containsMatchIn(value)) return null
        return value
    }

    private fun findTargets(root: JsonElement): Map<String, JsonElement> {
        val found = linkedMapOf<String, JsonElement>()
        fun record(id: String, element: JsonElement) {
            if (id in MobileConfigConstants.TARGET_IDS && !found.containsKey(id)) {
                found[id] = element
            }
        }
        fun walk(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val selfId = extractTargetId(element)
                    if (selfId != null) {
                        val candidate = element["value"]
                            ?: element["config_value"]
                            ?: element["val"]
                        if (candidate != null) record(selfId, candidate)
                    }
                    for ((key, value) in element) {
                        if (key in MobileConfigConstants.TARGET_IDS) record(key, value)
                        if (value is JsonObject) {
                            val nestedId = extractTargetId(value)
                            if (nestedId != null) {
                                val candidate = value["value"]
                                    ?: value["config_value"]
                                    ?: value["val"]
                                if (candidate != null) record(nestedId, candidate)
                            }
                        }
                        walk(value)
                    }
                }
                is JsonArray -> element.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return found
    }

    private fun extractTargetId(obj: JsonObject): String? {
        for (name in listOf("id", "config_id", "key", "name")) {
            val value = plainString(obj[name] ?: continue) ?: continue
            if (value in MobileConfigConstants.TARGET_IDS) return value
        }
        return null
    }

    private fun plainString(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString && it !is JsonNull }?.content

    private fun jsonType(element: JsonElement): String = when (element) {
        is JsonObject -> "object"
        is JsonArray -> "array"
        is JsonNull -> "null"
        is JsonPrimitive -> when {
            element.isString -> "string"
            element.content == "true" || element.content == "false" -> "boolean"
            else -> "number"
        }
        else -> "unknown"
    }

    private fun formatClass(value: String): String = when {
        value.isEmpty() -> "empty"
        value.length <= 128 && value.matches(Regex("[A-Za-z0-9_.:-]+")) -> "safe_token"
        else -> "other"
    }

    private fun looksBinary(bytes: ByteArray): Boolean {
        val sample = bytes.take(256)
        if (sample.isEmpty()) return false
        return sample.any { (it.toInt() and 0xFF) == 0 } ||
            sample.count { val b = it.toInt() and 0xFF; b < 0x09 || (b in 0x0E..0x1F) } > sample.size / 5
    }
}

class MobileConfigStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var loaded = false
    private var tdV2Value: String? = null
    private var congestionKeyValue: String? = null
    private var congestionValueValue: String? = null

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        tdV2Value = prefs.getString(KEY_TD_V2, null)
        congestionKeyValue = prefs.getString(KEY_CONGESTION_KEY, null)
        congestionValueValue = prefs.getString(KEY_CONGESTION_VALUE, null)
        loaded = true
    }

    @Synchronized
    fun update(values: MobileConfigValues) {
        val td = values.tdV2?.takeIf { isSafeConfigValue(it) }
        val key = values.congestionKey?.takeIf { isSafeHeaderName(it) }
        val value = values.congestionValue?.takeIf { isSafeConfigValue(it) }
        val editor = prefs.edit()
        if (td != null) editor.putString(KEY_TD_V2, td) else editor.remove(KEY_TD_V2)
        if (key != null) editor.putString(KEY_CONGESTION_KEY, key) else editor.remove(KEY_CONGESTION_KEY)
        if (value != null) editor.putString(KEY_CONGESTION_VALUE, value) else editor.remove(KEY_CONGESTION_VALUE)
        editor.apply()
        tdV2Value = td
        congestionKeyValue = key
        congestionValueValue = value
        loaded = true
    }

    @Synchronized
    fun tdV2Config(): String? {
        ensureLoaded()
        return tdV2Value?.takeIf { isSafeConfigValue(it) }
    }

    @Synchronized
    fun congestionHeader(): Pair<String, String>? {
        ensureLoaded()
        val key = congestionKeyValue ?: return null
        val value = congestionValueValue ?: return null
        if (key != MobileConfigConstants.CONGESTION_HEADER) return null
        if (!isSafeConfigValue(value)) return null
        return key to value
    }

    companion object {
        private const val PREFS_NAME = "aetherion_mobileconfig"
        private const val KEY_TD_V2 = "td_v2_config"
        private const val KEY_CONGESTION_KEY = "congestion_key"
        private const val KEY_CONGESTION_VALUE = "congestion_value"

        internal fun isSafeHeaderName(value: String): Boolean =
            value.length in 1..64 && value.matches(Regex("[a-z0-9-]+"))

        internal fun isSafeConfigValue(value: String): Boolean =
            value.isNotBlank() && value.length <= 512 &&
                value.all { it.code in 0x20..0x7E && it != '\r' && it != '\n' }
    }
}
