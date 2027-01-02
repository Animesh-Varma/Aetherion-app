package dev.animeshvarma.aetherion

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import dagger.hilt.android.HiltAndroidApp
import dev.animeshvarma.aetherion.crypto.LegacyWebSessionCleanup
import dev.animeshvarma.aetherion.network.CronetTransport
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.notes.LegacyNoteHistoryCleanup
import dev.animeshvarma.aetherion.plugins.PluginAutoSync
import dev.animeshvarma.aetherion.service.PluginSyncController
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@HiltAndroidApp
class AetherionApplication : Application() {

    @Inject
    lateinit var apiClient: InstagramApiClient

    @Inject
    lateinit var cronetTransport: CronetTransport

    @Inject
    lateinit var appForegroundState: AppForegroundState

    @Inject
    lateinit var pluginAutoSync: PluginAutoSync

    @Inject
    lateinit var pluginSyncController: PluginSyncController

    private val startedActivities = AtomicInteger(0)
    private val initialForegroundSeeded = AtomicBoolean(false)
    private val lastNetwork = AtomicReference<Network?>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = lastNetwork.getAndSet(network)
            if (previous != null && previous != network && ::apiClient.isInitialized) {
                apiClient.onNetworkChanged()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        LegacyWebSessionCleanup.clearAll(this)
        LegacyNoteHistoryCleanup.clear(this)

        // Seed the direct-flow session state before any Activity/ViewModel request runs.
        if (::apiClient.isInitialized) {
            apiClient.onInitialNetworkBinding()
            apiClient.onAppForeground()
            initialForegroundSeeded.set(true)
        }

        if (::pluginAutoSync.isInitialized) {
            pluginAutoSync.start()
        }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedActivities.incrementAndGet() == 1) {
                    if (::appForegroundState.isInitialized) {
                        appForegroundState.setForeground(true)
                    }
                    if (::pluginSyncController.isInitialized) {
                        pluginSyncController.refresh()
                    }
                    if (initialForegroundSeeded.compareAndSet(true, false)) return
                    if (::apiClient.isInitialized) apiClient.onAppForeground()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                if (startedActivities.decrementAndGet() == 0) {
                    if (::appForegroundState.isInitialized) {
                        appForegroundState.setForeground(false)
                    }
                    if (::apiClient.isInitialized) {
                        apiClient.onAppBackground()
                    }
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        val connectivityManager =
            getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        lastNetwork.set(connectivityManager?.activeNetwork)
        runCatching { connectivityManager?.registerDefaultNetworkCallback(networkCallback) }
    }

    override fun onTerminate() {
        super.onTerminate()
        if (::cronetTransport.isInitialized) {
            cronetTransport.close()
        }
    }
}
