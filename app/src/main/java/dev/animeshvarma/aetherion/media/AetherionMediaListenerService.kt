package dev.animeshvarma.aetherion.media

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Event-driven now-playing reader using notification-listener granted MediaSession access. */
@AndroidEntryPoint
class AetherionMediaListenerService : NotificationListenerService() {

    @Inject
    lateinit var nowPlayingState: NowPlayingState

    override fun onListenerConnected() {
        super.onListenerConnected()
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
        nowPlayingState.update(null)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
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
        val track = runCatching { readActivePlaying() }.getOrNull()
        nowPlayingState.update(track)
    }

    private fun readActivePlaying(): NowPlayingTrack? {
        val manager = getSystemService(MediaSessionManager::class.java) ?: return null
        val component = ComponentName(this, AetherionMediaListenerService::class.java)
        val sessions = manager.getActiveSessions(component)
        for (controller in sessions) {
            if (controller.playbackState?.state != android.media.session.PlaybackState.STATE_PLAYING) continue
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
