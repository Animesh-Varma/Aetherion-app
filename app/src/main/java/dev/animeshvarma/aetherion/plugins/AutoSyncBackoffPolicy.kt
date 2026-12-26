package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Adaptive fallback polling: unchanged/skipped/no-track auto runs double the interval up to a
 * cap, while a real update resets back to the manifest base interval. Local media events and
 * manual runs reset the multiplier so the newest state is handled promptly.
 */
object AutoSyncBackoffPolicy {
    fun nextMultiplier(previous: Int, result: JsonElement?): Int {
        val obj = result as? JsonObject
        val ok = (obj?.get("ok") as? JsonPrimitive)?.booleanOrNull
        val skipped = (obj?.get("skipped") as? JsonPrimitive)?.booleanOrNull == true
        val playing = (obj?.get("playing") as? JsonPrimitive)?.booleanOrNull
        val noUpdate = result == null || ok == false || skipped || playing == false
        val current = previous.coerceAtLeast(1)
        return if (noUpdate) (current * 2).coerceAtMost(MAX_MULTIPLIER) else 1
    }

    fun intervalMs(baseSeconds: Int, multiplier: Int): Long =
        baseSeconds.coerceAtLeast(1) * 1000L * multiplier.coerceIn(1, MAX_MULTIPLIER)

    const val MAX_MULTIPLIER = 12
}
