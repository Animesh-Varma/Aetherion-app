package dev.animeshvarma.aetherion.plugins

import android.media.session.PlaybackState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAudibilityPolicyTest {
    @Test
    fun requiresBothPlayingOrBufferingStateAndActiveMusicStream() {
        assertTrue(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_PLAYING, true))
        assertTrue(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_BUFFERING, true))
        assertFalse(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_PLAYING, false))
        assertFalse(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_BUFFERING, false))
        assertFalse(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_PAUSED, true))
        assertFalse(MediaAudibilityPolicy.isAudiblePlaying(PlaybackState.STATE_STOPPED, true))
        assertFalse(MediaAudibilityPolicy.isAudiblePlaying(null, true))
    }
}
