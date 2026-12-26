package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginLogScrollPolicyTest {

    @Test
    fun preExistingLogsNeverScrollOnOpenEvenWhenRunningStateWasStale() {
        val state = PluginLogScrollPolicy.initial(count = 5, lastId = 50L)
        val (_, shouldScroll) = PluginLogScrollPolicy.onLogsUpdated(state, 5, 50L, isRunning = false)
        assertFalse(shouldScroll)
        val (_, staleRunning) = PluginLogScrollPolicy.onLogsUpdated(state, 5, 50L, isRunning = true)
        assertFalse("unchanged logs must not scroll on run start", staleRunning)
    }

    @Test
    fun onlyNewLogsDuringVisibleRunScroll() {
        val initial = PluginLogScrollPolicy.initial(count = 2, lastId = 20L)
        val (state, duringRun) = PluginLogScrollPolicy.onLogsUpdated(initial, 3, 30L, isRunning = true)
        assertTrue(duringRun)
        val (_, outsideRun) = PluginLogScrollPolicy.onLogsUpdated(state, 4, 40L, isRunning = false)
        assertFalse("logs appended outside a visible run must not scroll", outsideRun)
        val (cleared, _) = PluginLogScrollPolicy.onLogsUpdated(
            PluginLogScrollState(state.count, state.lastId), 0, null, isRunning = false
        )
        val (_, firstRunLog) = PluginLogScrollPolicy.onLogsUpdated(cleared, 1, 90L, isRunning = true)
        assertTrue("new log after clearing scrolls during a run", firstRunLog)
    }

    @Test
    fun trimmedSameCountReplacementWithNewIdScrollsDuringRun() {
        val state = PluginLogScrollPolicy.initial(count = 500, lastId = 500L)
        val (_, shouldScroll) = PluginLogScrollPolicy.onLogsUpdated(state, 500, 501L, isRunning = true)
        assertTrue(shouldScroll)
    }
}
