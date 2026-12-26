package dev.animeshvarma.aetherion.plugins

/** Pure media/fallback state machine for event-driven auto-sync and two-minute idle grace. */
data class MediaSyncState(
    val deviceObserved: Boolean = false,
    val idleScheduled: Boolean = false
)

object MediaSyncPolicy {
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

    /** While local media has been observed, keep Last.fm fallback from overriding track/idle state. */
    fun fallbackAllowed(state: MediaSyncState, pluginUsesMedia: Boolean): Boolean =
        !(pluginUsesMedia && state.deviceObserved)
}
