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

        center.append("Euterpe", "Composer ready.", isWarmup = true)
        assertEquals(4, center.logs.value.size)
        assertTrue(center.logs.value.last().isWarmup)

        center.clear()
        assertTrue(center.logs.value.isEmpty())
    }
}
