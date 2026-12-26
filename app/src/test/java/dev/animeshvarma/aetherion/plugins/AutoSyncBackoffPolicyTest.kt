package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSyncBackoffPolicyTest {

    @Test
    fun successfulTrackUpdateResetsBackoffAndUnchangedOrIdleRunsBackOffToCap() {
        val updated = JsonObject(mapOf("ok" to JsonPrimitive(true), "playing" to JsonPrimitive(true)))
        val skipped = JsonObject(mapOf("ok" to JsonPrimitive(true), "skipped" to JsonPrimitive(true), "playing" to JsonPrimitive(true)))
        val idle = JsonObject(mapOf("ok" to JsonPrimitive(true), "playing" to JsonPrimitive(false)))
        val failed = JsonObject(mapOf("ok" to JsonPrimitive(false)))
        assertEquals(1, AutoSyncBackoffPolicy.nextMultiplier(4, updated))
        assertEquals(2, AutoSyncBackoffPolicy.nextMultiplier(1, skipped))
        assertEquals(4, AutoSyncBackoffPolicy.nextMultiplier(2, idle))
        assertEquals(8, AutoSyncBackoffPolicy.nextMultiplier(4, failed))
        assertEquals(12, AutoSyncBackoffPolicy.nextMultiplier(12, skipped))
        assertEquals(12, AutoSyncBackoffPolicy.nextMultiplier(8, failed))
        assertEquals(2, AutoSyncBackoffPolicy.nextMultiplier(1, null))
        assertEquals(12, AutoSyncBackoffPolicy.nextMultiplier(12, null))
    }

    @Test
    fun intervalUsesBaseFrequencyTimesBackoffAndStopsGrowingAtCap() {
        assertEquals(300_000L, AutoSyncBackoffPolicy.intervalMs(300, 1))
        assertEquals(3_600_000L, AutoSyncBackoffPolicy.intervalMs(300, 12))
        assertEquals(60_000L, AutoSyncBackoffPolicy.intervalMs(60, 1))
        assertEquals(300_000L, AutoSyncBackoffPolicy.intervalMs(300, 0))
    }
}
