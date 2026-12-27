package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginLogCenterTest {

    @Test
    fun appendsSanitizedPluginLogsDeduplicatesAndClears() {
        val center = PluginLogCenter()
        center.append("Euterpe", "Checking Last.fm…")
        assertEquals(1, center.logs.value.size)
        assertEquals("Euterpe", center.logs.value.single().plugin)

        // Immediate identical repeat is deduplicated.
        center.append("Euterpe", "Checking Last.fm…")
        assertEquals(1, center.logs.value.size)

        center.append("Euterpe", "token=shortSecret password=pw123")
        val last = center.logs.value.last().message
        assertFalse(last.contains("shortSecret"))
        assertFalse(last.contains("pw123"))
        assertTrue(last.contains("<redacted>"))

        center.append("Set Note", "Sharing your note…")
        assertEquals(3, center.logs.value.size)
        assertEquals("Set Note", center.logs.value.last().plugin)

        center.append("Euterpe", "Composer ready.", isWarmup = true, warmupAction = "notes.create")
        assertEquals(4, center.logs.value.size)
        assertTrue(center.logs.value.last().isWarmup)
        assertEquals("notes.create", center.logs.value.last().warmupAction)

        center.clear()
        assertTrue(center.logs.value.isEmpty())
    }

    @Test
    fun logsAreCappedAtTwoHundredAndOldestEntriesDrop() {
        assertEquals(200, PluginLogCenter.MAX_LOGS)
        val center = PluginLogCenter()
        repeat(250) { index -> center.append("Euterpe", "line $index") }
        val logs = center.logs.value
        assertEquals(200, logs.size)
        assertEquals("line 50", logs.first().message)
        assertEquals("line 249", logs.last().message)
    }
}
