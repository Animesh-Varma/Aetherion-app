package dev.animeshvarma.aetherion.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class NowPlayingTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val playing: Boolean = true,
    val source: String = "device"
)

/** Latest currently-playing media metadata captured by the notification listener (event-driven). */
@Singleton
class NowPlayingState @Inject constructor() {
    private val _track = MutableStateFlow<NowPlayingTrack?>(null)
    val track: StateFlow<NowPlayingTrack?> = _track.asStateFlow()

    fun update(value: NowPlayingTrack?) {
        if (_track.value != value) {
            _track.value = value
        }
    }
}
