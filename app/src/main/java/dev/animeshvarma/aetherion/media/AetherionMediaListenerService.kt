package dev.animeshvarma.aetherion.media

import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.AudioManager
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
import dev.animeshvarma.aetherion.plugins.MediaAudibilityPolicy
import javax.inject.Inject

/**
 * Event-driven now-playing reader using notification-listener granted MediaSession access.
 *
 * Refreshes on notification changes, active-session changes and MediaController callbacks
 * (metadata, playback state, session destroyed) so automatic song changes and pause/stop/resume
 * transitions are captured even when a player does not repost its notification. Callback refreshes
 * read the already-known controllers first so a transient active-session query failure cannot
 * drop now-playing state. No polling.
 */
@AndroidEntryPoint
class AetherionMediaListenerService : NotificationListenerService() {

    @Inject
    lateinit var nowPlayingState: NowPlayingState

    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { _ -> refreshActiveSessions() }
    private val controllerLock = Any()
    @Volatile
    private var activeSessionsRegistered = false
    private val controllerCallbacks =
        LinkedHashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        registerActiveSessionsListener()
        refreshActiveSessions()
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

    private fun currentControllers(): List<MediaController> = synchronized(controllerLock) {
        controllerCallbacks.values.map { it.first }
    }

    /**
     * Notification fallback and callback refresh: read known controllers first; if none are
     * playing, publish the stop (idle timer) immediately, then opportunistically prune ended
     * sessions. Only when no controllers are known do we query active sessions.
     */
    private fun refresh() {
        val known = currentControllers()
        if (known.isEmpty()) {
            refreshActiveSessions()
            return
        }
        val track = runCatching { readActivePlaying(known) }.getOrNull()
        nowPlayingState.update(track)
        if (track == null) {
            val fresh = runCatching { activeSessions() }.getOrNull()
            if (fresh != null) {
                syncControllerCallbacks(fresh)
                nowPlayingState.update(runCatching { readActivePlaying(fresh) }.getOrNull())
            }
        }
    }

    private fun refreshActiveSessions() {
        val controllers = runCatching { activeSessions() }.getOrNull() ?: return
        syncControllerCallbacks(controllers)
        nowPlayingState.update(runCatching { readActivePlaying(controllers) }.getOrNull())
    }

    private fun activeSessions(): List<MediaController> {
        val manager = getSystemService(MediaSessionManager::class.java) ?: return emptyList()
        val component = ComponentName(this, AetherionMediaListenerService::class.java)
        return manager.getActiveSessions(component).orEmpty()
    }

    private fun syncControllerCallbacks(controllers: List<MediaController>) {
        val activeTokens = controllers.map { it.sessionToken }.toSet()
        synchronized(controllerLock) {
            val iterator = controllerCallbacks.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in activeTokens) {
                    runCatching { entry.value.first.unregisterCallback(entry.value.second) }
                    iterator.remove()
                }
            }
        }
        for (controller in controllers) {
            val token = controller.sessionToken
            val alreadyRegistered = synchronized(controllerLock) { token in controllerCallbacks }
            if (alreadyRegistered) continue
            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = handleControllerCallback()
                override fun onPlaybackStateChanged(state: PlaybackState?) = handleControllerCallback()
                override fun onSessionDestroyed() {
                    synchronized(controllerLock) {
                        controllerCallbacks.remove(token)?.let { (ctrl, cb) ->
                            runCatching { ctrl.unregisterCallback(cb) }
                        }
                    }
                    refreshActiveSessions()
                }
            }
            runCatching { controller.registerCallback(callback, mainHandler) }
                .onSuccess {
                    synchronized(controllerLock) {
                        if (token !in controllerCallbacks) controllerCallbacks[token] = controller to callback
                    }
                }
        }
    }

    private fun handleControllerCallback() {
        val controllers = currentControllers()
        if (controllers.isEmpty()) {
            refreshActiveSessions()
            return
        }
        val track = runCatching { readActivePlaying(controllers) }.getOrNull()
        nowPlayingState.update(track)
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
        val musicActive = runCatching {
            getSystemService(AudioManager::class.java)?.isMusicActive == true
        }.getOrDefault(false)
        if (!musicActive) return null
        for (controller in controllers) {
            val playbackState = controller.playbackState?.state
            if (!MediaAudibilityPolicy.isAudiblePlaying(playbackState, musicActive)) {
                continue
            }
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
            val packageName = runCatching { controller.packageName.orEmpty() }.getOrDefault("")
            return NowPlayingTrack(
                title = title.trim(),
                artist = artist.trim(),
                album = album.trim(),
                playing = true,
                source = "device",
                packageName = packageName.trim(),
                appLabel = appLabel(packageName)
            )
        }
        return null
    }

    private fun appLabel(packageName: String): String {
        if (packageName.isBlank()) return ""
        return runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString().trim()
        }.getOrDefault("")
    }

    private fun MediaMetadata.text(key: String): String? {
        val value = getString(key) ?: return null
        return value.takeIf { it.isNotBlank() }
    }
}
