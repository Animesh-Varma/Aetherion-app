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


    @Test
    fun playingTrackOrAutomaticSongChangeRunsImmediately() {
        val initial = MediaSyncState()
        val (s1, e1) = MediaSyncPolicy.onTrackEvent(initial, isPlaying = true, idleTimerActive = false)
        assertEquals(MediaSyncState(deviceObserved = true, idleScheduled = false), s1)
        assertEquals(MediaSyncEffect.RunPlayingNow, e1)

        // Next track metadata event while still playing (automatic song change) also runs immediately.
        val (s2, e2) = MediaSyncPolicy.onTrackEvent(s1, isPlaying = true, idleTimerActive = false)
        assertEquals(s1, s2)
        assertEquals(MediaSyncEffect.RunPlayingNow, e2)

        // Resuming inside idle grace cancels the timer and runs the playing update immediately.
        val waiting = MediaSyncState(deviceObserved = true, idleScheduled = true)
        val (resumed, resumeEffect) =
            MediaSyncPolicy.onTrackEvent(waiting, isPlaying = true, idleTimerActive = true)
        assertEquals(MediaSyncState(deviceObserved = true, idleScheduled = false), resumed)
        assertEquals(MediaSyncEffect.RunPlayingNow, resumeEffect)
    }

    @Test
    fun stopAfterPlaybackSchedulesTwoMinuteIdleCheckOnce() {
        val playing = MediaSyncPolicy.onPlaying()
        val (waiting, schedule) =
            MediaSyncPolicy.onTrackEvent(playing, isPlaying = false, idleTimerActive = false)
        assertEquals(MediaSyncState(deviceObserved = true, idleScheduled = true), waiting)
        assertEquals(MediaSyncEffect.ScheduleIdle(120_000L), schedule)

        val (stillWaiting, duplicate) =
            MediaSyncPolicy.onTrackEvent(waiting, isPlaying = false, idleTimerActive = true)
        assertEquals(waiting, stillWaiting)
        assertEquals(MediaSyncEffect.None, duplicate)

        // If the state says a timer is expected but no job is active, scheduling is retried.
        val (rescheduledState, rescheduled) =
            MediaSyncPolicy.onTrackEvent(waiting, isPlaying = false, idleTimerActive = false)
        assertEquals(waiting, rescheduledState)
        assertEquals(MediaSyncEffect.ScheduleIdle(120_000L), rescheduled)
    }

    @Test
    fun stopWithoutObservedLocalPlaybackDoesNotScheduleIdleCheck() {
        val (state, effect) =
            MediaSyncPolicy.onTrackEvent(MediaSyncState(), isPlaying = false, idleTimerActive = false)
        assertEquals(MediaSyncState(), state)
        assertEquals(MediaSyncEffect.None, effect)
    }
}
