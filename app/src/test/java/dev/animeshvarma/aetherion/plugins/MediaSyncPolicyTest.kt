package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSyncPolicyTest {

    @Test
    fun fallbackStartsAllowedThenSuppressedWhileLocalMediaControlsPlayback() {
        var state = MediaSyncState()
        assertTrue(MediaSyncPolicy.fallbackAllowed(state, pluginUsesMedia = true))
        assertTrue(MediaSyncPolicy.fallbackAllowed(state, pluginUsesMedia = false))

        state = MediaSyncPolicy.onPlaying()
        assertFalse(MediaSyncPolicy.fallbackAllowed(state, pluginUsesMedia = true))
        assertTrue("non-media plugins still poll", MediaSyncPolicy.fallbackAllowed(state, pluginUsesMedia = false))

        state = MediaSyncPolicy.onNotPlaying(state)
        assertTrue("idle grace scheduled", state.idleScheduled)
        assertFalse("fallback still suppressed during 2-min grace", MediaSyncPolicy.fallbackAllowed(state, true))

        state = MediaSyncPolicy.afterIdleCheck()
        assertFalse(state.deviceObserved)
        assertFalse(state.idleScheduled)
        assertTrue("fallback resumes after idle check", MediaSyncPolicy.fallbackAllowed(state, true))
    }

    @Test
    fun idleTimerIsScheduledOnlyOnceUntilPlaybackOrCheck() {
        val initial = MediaSyncState()
        assertEquals(initial, MediaSyncPolicy.onNotPlaying(initial))

        val playing = MediaSyncPolicy.onPlaying()
        val waiting = MediaSyncPolicy.onNotPlaying(playing)
        assertTrue(waiting.idleScheduled)
        assertEquals(waiting, MediaSyncPolicy.onNotPlaying(waiting))

        val resumed = MediaSyncPolicy.onPlaying()
        assertEquals(MediaSyncState(deviceObserved = true, idleScheduled = false), resumed)
    }
}
