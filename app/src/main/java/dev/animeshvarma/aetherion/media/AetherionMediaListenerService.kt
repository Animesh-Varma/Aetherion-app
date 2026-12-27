package dev.animeshvarma.aetherion.media

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Event-driven now-playing reader using notification-listener granted MediaSession access.
 *
 * Refreshes on notification changes AND on MediaController callbacks (metadata, playback state,
 * active-session changes, session destroyed), so automatic song changes and pause/stop/resume
 * transitions are captured even when a player does not repost its notification. No polling.
 */
@AndroidEntryPoint
class AetherionMediaListenerService : NotificationListenerService() {

    @Inject
    lateinit var nowPlayingState: NowPlayingState

    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { _ -> refresh() }
    private val controllerLock = Any()
    @Volatile
    private var activeSessionsRegistered = false
    private val controllerCallbacks =
        LinkedHashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        registerActiveSessionsListener()
        refresh()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn != null && isMediaNotification(sbn.notification)) refresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn == null || isMediaNotification(sbn.notification)) refresh()
    }

    override fun onListenerDisconnected() {
        unregisterActiveSessionsListener()
        unregisterControllerCallbacks()
        nowPlayingState.update(null)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        unregisterActiveSessionsListener()
        unregisterControllerCallbacks()
        nowPlayingState.update(null)
        super.onDestroy()
    }

    private fun isMediaNotification(notification: Notification): Boolean {
        val extras = notification.extras ?: return false
        return extras.containsKey(MediaMetadata.METADATA_KEY_TITLE) ||
            extras.containsKey("android.media.metadata.TITLE") ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
    }

    private fun refresh() {
        val controllers = runCatching { activeSessions() }.getOrNull().orEmpty()
        syncControllerCallbacks(controllers)
        val track = runCatching { readActivePlaying(controllers) }.getOrNull()
        nowPlayingState.update(track)
    }

    private fun activeSessions(): List<MediaController> {
        val manager = getSystemService(MediaSessionManager::class.java) ?: return emptyList()
        val component = ComponentName(this, AetherionMediaListenerService::class.java)
        return manager.getActiveSessions(component).orEmpty()
    }

    private fun syncControllerCallbacks(controllers: List<MediaController>) {
        val activeTokens = controllers.map { it.sessionToken }.toSet()
        val removed = mutableListOf<MediaController.Callback>()
        synchronized(controllerLock) {
            val iterator = controllerCallbacks.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in activeTokens) {
                    removed += entry.value.second
                    runCatching { entry.value.first.unregisterCallback(entry.value.second) }
                    iterator.remove()
                }
            }
        }
        removed.clear()
        for (controller in controllers) {
            val token = controller.sessionToken
            val alreadyRegistered = synchronized(controllerLock) { token in controllerCallbacks }
            if (alreadyRegistered) continue
            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
                override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
                override fun onSessionDestroyed() = refresh()
            }
            runCatching { controller.registerCallback(callback, mainHandler) }
                .onSuccess {
                    synchronized(controllerLock) {
                        if (token !in controllerCallbacks) controllerCallbacks[token] = controller to callback
                    }
                }
        }
    }

    private fun registerActiveSessionsListener() {
        if (activeSessionsRegistered) return
        val manager = getSystemService(MediaSessionManager::class.java) ?: return
        val component = ComponentName(this, AetherionMediaListenerService::class.java)
        runCatching {
            manager.addOnActiveSessionsChangedListener(activeSessionsListener, component, mainHandler)
        }.onSuccess { activeSessionsRegistered = true }
    }

    private fun unregisterActiveSessionsListener() {
        if (!activeSessionsRegistered) return
        val manager = getSystemService(MediaSessionManager::class.java)
        if (manager != null) {
            runCatching { manager.removeOnActiveSessionsChangedListener(activeSessionsListener) }
        }
        activeSessionsRegistered = false
    }

    private fun unregisterControllerCallbacks() {
        synchronized(controllerLock) {
            for ((controller, callback) in controllerCallbacks.values) {
                runCatching { controller.unregisterCallback(callback) }
            }
            controllerCallbacks.clear()
        }
    }

    private fun readActivePlaying(controllers: List<MediaController>): NowPlayingTrack? {
        for (controller in controllers) {
            if (controller.playbackState?.state != PlaybackState.STATE_PLAYING) continue
            val metadata = controller.metadata ?: continue
            val title = metadata.text(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: continue
            val artist = metadata.text(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: ""
            val album = metadata.text(MediaMetadata.METADATA_KEY_ALBUM)
                ?: metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
                ?: ""
            return NowPlayingTrack(
                title = title.trim(),
                artist = artist.trim(),
                album = album.trim(),
                playing = true,
                source = "device"
            )
        }
        return null
    }

    private fun MediaMetadata.text(key: String): String? {
        val value = getString(key) ?: return null
        return value.takeIf { it.isNotBlank() }
    }
}
