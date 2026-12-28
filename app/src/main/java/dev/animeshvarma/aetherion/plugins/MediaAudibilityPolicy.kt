package dev.animeshvarma.aetherion.plugins

import android.media.session.PlaybackState

/**
 * MediaSession state can be stale or report PLAYING for a silent/background app.
 * Only treat a session as playing now-playing when the device music stream is audible too.
 */
object MediaAudibilityPolicy {
    fun isAudiblePlaying(playbackState: Int?, musicActive: Boolean): Boolean {
        if (!musicActive) return false
        return playbackState == PlaybackState.STATE_PLAYING ||
            playbackState == PlaybackState.STATE_BUFFERING
    }
}
