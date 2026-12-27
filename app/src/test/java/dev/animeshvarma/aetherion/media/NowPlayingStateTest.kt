package dev.animeshvarma.aetherion.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingStateTest {

    @Test
    fun titleArtistAndAlbumChangesEmitNewTracks() = runBlocking {
        val state = NowPlayingState()
        val emissions = mutableListOf<NowPlayingTrack?>()
        val collector = launch(Dispatchers.Unconfined) {
            state.track.take(5).toList(emissions)
        }
        val base = NowPlayingTrack("Song A", "Artist A", "Album A")
        state.update(base)
        state.update(base.copy(title = "Song B"))
        state.update(base.copy(title = "Song B", artist = "Artist B"))
        state.update(base.copy(title = "Song B", artist = "Artist B", album = "Album B"))
        // Re-emitting an identical track is ignored by the StateFlow.
        state.update(base.copy(title = "Song B", artist = "Artist B", album = "Album B"))
        collector.join()

        assertEquals(5, emissions.size)
        assertNull(emissions[0])
        assertEquals("Song A", emissions[1]?.title)
        assertEquals("Song B", emissions[2]?.title)
        assertEquals("Artist B", emissions[3]?.artist)
        assertEquals("Album B", emissions[4]?.album)
        assertNull("song changes while playing must not mark playback stopped", state.lastPlayedAtMs)
    }

    @Test
    fun playingToStoppedEmitsNullAndRecordsStopTimestampOnce() {
        val state = NowPlayingState()
        state.update(NowPlayingTrack("Song A", "Artist A"), nowMs = 1_000L)
        assertNull(state.lastPlayedAtMs)

        state.update(null, nowMs = 5_000L)
        assertNull(state.track.value)
        assertEquals(5_000L, state.lastPlayedAtMs)

        // Repeated null refreshes while already stopped must not move the stop timestamp.
        state.update(null, nowMs = 9_000L)
        assertEquals(5_000L, state.lastPlayedAtMs)
    }

    @Test
    fun playbackResumeKeepsPriorStopTimestampUntilNextStop() {
        val state = NowPlayingState()
        state.update(NowPlayingTrack("Song A", "Artist A"))
        state.update(null, nowMs = 2_000L)
        state.update(NowPlayingTrack("Song A", "Artist A"))
        assertEquals(2_000L, state.lastPlayedAtMs)

        state.update(NowPlayingTrack("Song B", "Artist B"))
        assertEquals(2_000L, state.lastPlayedAtMs)

        state.update(null, nowMs = 8_000L)
        assertEquals(8_000L, state.lastPlayedAtMs)
    }

    @Test
    fun packageAndAppLabelAreTrackedAndObservedPackagesRecorded() {
        val state = NowPlayingState()
        val first = NowPlayingTrack(
            "Synthetic Song",
            "Synthetic Artist",
            packageName = "com.example.music",
            appLabel = "Example Music"
        )
        state.update(first)
        assertEquals("com.example.music", state.track.value?.packageName)
        assertEquals("Example Music", state.track.value?.appLabel)
        assertEquals(setOf("com.example.music"), state.observedPackages.value)

        state.update(first.copy(packageName = "com.other.player", appLabel = "Other Player"))
        assertEquals("com.other.player", state.track.value?.packageName)
        assertEquals(setOf("com.example.music", "com.other.player"), state.observedPackages.value)
    }
}
