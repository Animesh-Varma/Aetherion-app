package dev.animeshvarma.aetherion.plugins

/** Pure media/fallback state machine for event-driven auto-sync and two-minute idle grace. */
data class MediaSyncState(
    val deviceObserved: Boolean = false,
    val idleScheduled: Boolean = false
)

sealed interface MediaSyncEffect {
    data object None : MediaSyncEffect
    data object RunPlayingNow : MediaSyncEffect
    data class ScheduleIdle(val delayMs: Long) : MediaSyncEffect
}

object MediaSyncPolicy {
    const val IDLE_GRACE_MS = 120_000L

    fun onPlaying(): MediaSyncState = MediaSyncState(deviceObserved = true, idleScheduled = false)

    fun onNotPlaying(state: MediaSyncState): MediaSyncState =
        if (state.deviceObserved && !state.idleScheduled) {
            state.copy(idleScheduled = true)
        } else {
            state
        }

    fun afterIdleCheck(): MediaSyncState = MediaSyncState(
        deviceObserved = false,
        idleScheduled = false
    )

    /**
     * Pure event reducer for NowPlayingState track emissions. A playing track (initial playback or
     * any automatic metadata/song change) runs immediately; a stop/null transition after local
     * playback schedules the two-minute idle check once; repetitive non-playing/null emissions do
     * not duplicate timers, and resuming playback runs immediately while cancelling the timer.
     */
    fun onTrackEvent(
        state: MediaSyncState,
        isPlaying: Boolean,
        idleTimerActive: Boolean
    ): Pair<MediaSyncState, MediaSyncEffect> {
        if (isPlaying) {
            return onPlaying() to MediaSyncEffect.RunPlayingNow
        }
        val next = onNotPlaying(state)
        val effect = if (next.idleScheduled && !idleTimerActive) {
            MediaSyncEffect.ScheduleIdle(IDLE_GRACE_MS)
        } else {
            MediaSyncEffect.None
        }
        return next to effect
    }

    /** While local media has been observed, keep Last.fm fallback from overriding track/idle state. */
    fun fallbackAllowed(state: MediaSyncState, pluginUsesMedia: Boolean): Boolean =
        !(pluginUsesMedia && state.deviceObserved)
}
