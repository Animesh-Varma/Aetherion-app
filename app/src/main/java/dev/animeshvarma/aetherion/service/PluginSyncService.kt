package dev.animeshvarma.aetherion.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.MainActivity
import dev.animeshvarma.aetherion.R
import dev.animeshvarma.aetherion.plugins.PluginAutoSync
import dev.animeshvarma.aetherion.plugins.PluginManifestRepository
import dev.animeshvarma.aetherion.plugins.PluginPersistenceStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PluginSyncEligibility @Inject constructor(
    private val store: PluginPersistenceStore,
    private val manifestRepository: PluginManifestRepository
) {
    fun eligible(): Boolean = manifestRepository.bundledManifest().any { manifest ->
        manifest.backgroundSyncSeconds > 0 &&
            manifest.permissions.backgroundWork &&
            !store.isDeleted(manifest.id) &&
            store.isEnabled(manifest.id) &&
            store.isBackgroundAutoOptIn(manifest.id) &&
            store.hasConsent(
                manifest.id,
                manifest.version,
                manifest.hash,
                manifest.permissions,
                manifest.backgroundSyncSeconds
            )
    }
}

@Singleton
class PluginSyncController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eligibility: PluginSyncEligibility,
    private val autoSync: PluginAutoSync
) {
    fun refresh() {
        autoSync.refreshPlugins()
        if (!eligibility.eligible()) {
            PluginSyncService.stop(context)
            return
        }
        runCatching { PluginSyncService.start(context) }
    }
}

@AndroidEntryPoint
class PluginSyncService : Service() {

    @Inject
    lateinit var eligibility: PluginSyncEligibility

    @Inject
    lateinit var autoSync: PluginAutoSync

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // Always enter foreground first so a startForegroundService() call never misses its window.
        startForeground(NOTIFICATION_ID, buildNotification())
        if (!eligibility.eligible()) {
            stopSelf()
            return
        }
        autoSync.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!eligibility.eligible()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        autoSync.start()
        return START_STICKY
    }

    // Android 15+ limits dataSync foreground services (6h/24h); stop cleanly when timed out.
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Background plugin sync",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps enabled background plugins in sync while Aetherion is closed."
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Background plugin updates are active")
            .setContentIntent(pending)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "aetherion_plugin_sync"
        private const val NOTIFICATION_ID = 4601
        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PluginSyncService::class.java)
            )
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, PluginSyncService::class.java))
        }
    }
}
