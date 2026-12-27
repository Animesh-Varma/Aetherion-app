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
    val source: String = "device",
    val packageName: String = "",
    val appLabel: String = ""
)

/** Latest currently-playing media metadata captured by the notification listener (event-driven). */
@Singleton
class NowPlayingState @Inject constructor() {
    private val _track = MutableStateFlow<NowPlayingTrack?>(null)
    val track: StateFlow<NowPlayingTrack?> = _track.asStateFlow()

    private val _observedPackages = MutableStateFlow<Set<String>>(emptySet())
    /** Packages observed providing media sessions in this process (for the music app picker). */
    val observedPackages: StateFlow<Set<String>> = _observedPackages.asStateFlow()

    /** Epoch millis when local playback last transitioned from playing to stopped, if known. */
    @Volatile
    var lastPlayedAtMs: Long? = null
        private set

    fun update(value: NowPlayingTrack?, nowMs: Long = System.currentTimeMillis()) {
        val previous = _track.value
        if (previous?.playing == true && value?.playing != true) {
            lastPlayedAtMs = nowMs
        }
        if (value != null && value.playing && value.packageName.isNotBlank()) {
            val current = _observedPackages.value
            if (value.packageName !in current) {
                _observedPackages.value = (current + value.packageName).toList().takeLast(32).toSet()
            }
        }
        if (previous != value) {
            _track.value = value
        }
    }
}
