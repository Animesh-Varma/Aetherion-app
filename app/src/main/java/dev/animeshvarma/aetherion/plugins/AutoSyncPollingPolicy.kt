package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Fallback polling interval policy: the manifest's background_sync_seconds is the base default,
 * while a plugin's persisted `poll_minutes` setting (if present and valid) overrides the base.
 * Values are clamped to 60..3600 seconds; adaptive backoff multiplies this base.
 */
object AutoSyncPollingPolicy {
    val ALLOWED_MINUTES = listOf(1, 5, 10, 15, 30, 60)
    private val SETTING_PATTERN = Regex("^(\\d{1,4})(?:\\s*(?:min|mins|minute|minutes))?$", RegexOption.IGNORE_CASE)

    fun minutesFromSetting(raw: JsonElement?): Int? {
        val primitive = raw as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        val text = primitive.contentOrNull?.trim() ?: return null
        val match = SETTING_PATTERN.matchEntire(text) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    fun baseSeconds(manifestSeconds: Int, rawSetting: JsonElement?): Int {
        val manifestBase = manifestSeconds.coerceIn(MIN_SECONDS, MAX_SECONDS)
        val minutes = minutesFromSetting(rawSetting) ?: return manifestBase
        return (minutes * 60).coerceIn(MIN_SECONDS, MAX_SECONDS)
    }

    const val MIN_SECONDS = 60
    const val MAX_SECONDS = 3600
}
