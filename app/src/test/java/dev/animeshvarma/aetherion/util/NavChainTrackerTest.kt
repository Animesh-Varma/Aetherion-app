package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavChainTrackerTest {

    @Test
    fun defaultChainUsesValidGrammarAndUnpaddedTimestamp() {
        val tracker = NavChainTracker(nowMs = { 1234567890123L })
        val chain = tracker.currentChain()
        assertEquals(
            "MainActivity:aetherion_login:1:app_launch:1234567890.123:::1234567890.123",
            chain
        )
        assertTrue(
            Regex(
                "[A-Za-z][A-Za-z0-9_]*:[a-z0-9_]+:\\d+:[a-z0-9_]+:\\d+\\.\\d+:::\\d+\\.\\d+"
            ).matches(chain)
        )
    }

    @Test
    fun timestampFractionIsNotZeroPadded() {
        assertEquals("1.0", NavChainTracker.formatTimestamp(1000L))
        assertEquals("1.5", NavChainTracker.formatTimestamp(1005L))
        assertEquals("1.234", NavChainTracker.formatTimestamp(1234L))
    }

    @Test
    fun recordedEntriesAreJoinedAndLongChainsTruncateAsResearched() {
        var now = 1000L
        val tracker = NavChainTracker(nowMs = { now })
        repeat(12) { index ->
            tracker.record("Screen$index", "module_$index", "tap_$index", now)
            now += 1000L
        }
        val entries = tracker.currentChain().split(",")
        assertEquals(11, entries.size)
        assertEquals("Screen0:module_0:1:tap_0:1.0:::1.0", entries[0])
        assertEquals("Screen2:module_2:3:tap_2:3.0:::3.0", entries[2])
        assertEquals("TRUNCATEDx2", entries[3])
        assertEquals("Screen5:module_5:6:tap_5:6.0:::6.0", entries[4])
        assertEquals("Screen11:module_11:12:tap_11:12.0:::12.0", entries[10])
    }

    @Test
    fun tokensAreSanitizedToGrammarSafeCharacters() {
        val tracker = NavChainTracker(nowMs = { 5000L })
        tracker.record("Main Activity!", "Login Home", "Tap:Submit")
        val chain = tracker.currentChain()
        assertTrue(chain.contains("MainActivity:login_home:1:tap_submit:5.0:::5.0"))
    }
}
