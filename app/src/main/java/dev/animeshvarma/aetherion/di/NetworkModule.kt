package dev.animeshvarma.aetherion.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.crypto.KeystoreManager
import dev.animeshvarma.aetherion.crypto.UsdidSigner
import dev.animeshvarma.aetherion.crypto.ZcaAttestationManager
import dev.animeshvarma.aetherion.network.CronetTransport
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.InstagramNormalTrafficApi
import dev.animeshvarma.aetherion.network.MobileConfigProbeClient
import dev.animeshvarma.aetherion.network.NormalTrafficRunner
import dev.animeshvarma.aetherion.network.SessionWarmUp
import dev.animeshvarma.aetherion.network.MobileConfigStore
import dev.animeshvarma.aetherion.network.UsdidRegistrationManager
import dev.animeshvarma.aetherion.util.BandwidthTracker
import dev.animeshvarma.aetherion.util.ConnectionInfo
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import dev.animeshvarma.aetherion.util.DeviceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideCoroutineScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Provides
    @Singleton
    fun provideDeviceFingerprint(@ApplicationContext context: Context): DeviceFingerprint {
        return DeviceFingerprint(context)
    }

    @Provides
    @Singleton
    fun provideKeystoreManager(
        @ApplicationContext context: Context,
        deviceFingerprint: DeviceFingerprint
    ): KeystoreManager {
        return KeystoreManager(context, deviceFingerprint)
    }

    @Provides
    @Singleton
    fun provideUsdidSigner(@ApplicationContext context: Context): UsdidSigner {
        return UsdidSigner(
            context.applicationContext.getSharedPreferences("aetherion_usdid", Context.MODE_PRIVATE)
        )
    }

    @Provides
    @Singleton
    fun provideDeviceProfile(@ApplicationContext context: Context): DeviceProfile {
        return DeviceProfile(context)
    }

    @Provides
    @Singleton
    fun provideConnectionInfo(@ApplicationContext context: Context): ConnectionInfo {
        return ConnectionInfo(context)
    }

    @Provides
    @Singleton
    fun provideCronetTransport(
        @ApplicationContext context: Context,
        deviceProfile: DeviceProfile
    ): CronetTransport {
        return CronetTransport(context.applicationContext, deviceProfile.userAgent)
    }

    @Provides
    @Singleton
    fun provideBandwidthTracker(@ApplicationContext context: Context): BandwidthTracker {
        val prefs = context.getSharedPreferences("aetherion_bandwidth", Context.MODE_PRIVATE)
        val stored = prefs.getLong(BandwidthTracker.PREF_KEY_LAST_MEASURED, -1L)
            .takeIf { it >= 0L }
        return BandwidthTracker(
            persistedEstimateKbps = stored,
            onEstimateChanged = { kbps ->
                prefs.edit().putLong(BandwidthTracker.PREF_KEY_LAST_MEASURED, kbps).apply()
            }
        )
    }

    @Provides
    @Singleton
    fun provideMobileConfigStore(@ApplicationContext context: Context): MobileConfigStore {
        return MobileConfigStore(context)
    }

    @Provides
    @Singleton
    fun provideMobileConfigProbeClient(
        apiClient: InstagramApiClient,
        mobileConfigStore: MobileConfigStore
    ): MobileConfigProbeClient {
        return MobileConfigProbeClient(apiClient, mobileConfigStore)
    }

    @Provides
    @Singleton
    fun provideZcaAttestationManager(
        @ApplicationContext context: Context,
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint
    ): ZcaAttestationManager {
        return ZcaAttestationManager(context, apiClient, deviceFingerprint)
    }

    @Provides
    @Singleton
    fun provideUsdidRegistrationManager(
        @ApplicationContext context: Context,
        apiClient: InstagramApiClient,
        usdidSigner: UsdidSigner
    ): UsdidRegistrationManager {
        return UsdidRegistrationManager(context, apiClient, usdidSigner)
    }

    @Provides
    @Singleton
    fun provideApiClient(
        deviceFingerprint: DeviceFingerprint,
        deviceProfile: DeviceProfile,
        connectionInfo: ConnectionInfo,
        bandwidthTracker: BandwidthTracker,
        cronetTransport: CronetTransport,
        keystoreManager: KeystoreManager,
        usdidSigner: UsdidSigner,
        mobileConfigStore: MobileConfigStore,
        scope: CoroutineScope
    ): InstagramApiClient {
        return InstagramApiClient(
            deviceFingerprint = deviceFingerprint,
            deviceProfile = deviceProfile,
            connectionInfo = connectionInfo,
            bandwidthTracker = bandwidthTracker,
            cronetTransport = cronetTransport,
            keystoreManager = keystoreManager,
            usdidSigner = usdidSigner,
            mobileConfigStore = mobileConfigStore,
            scope = scope
        )
    }

    @Provides
    @Singleton
    fun provideSessionWarmUp(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint,
        deviceProfile: DeviceProfile,
        scope: CoroutineScope
    ): SessionWarmUp {
        val normalApi = InstagramNormalTrafficApi(apiClient, deviceFingerprint)
        return SessionWarmUp(
            hasActiveSession = { deviceFingerprint.hasActiveSession() },
            appScope = scope,
            runnerFactory = {
                NormalTrafficRunner(
                    api = normalApi,
                    deviceIdProvider = { deviceFingerprint.deviceId },
                    phoneIdProvider = { deviceFingerprint.phoneId },
                    selfUserIdProvider = { deviceFingerprint.selfUserId },
                    timezoneOffsetSecondsProvider = { deviceProfile.timeZoneOffsetSeconds },
                    timezoneNameProvider = { deviceProfile.timeZoneName },
                    batteryLevelProvider = { deviceProfile.batteryLevel() },
                    isChargingProvider = { deviceProfile.isCharging() },
                    isDarkModeProvider = { deviceProfile.isDarkMode() },
                    hasCameraPermissionProvider = { deviceProfile.hasCameraPermission() }
                )
            }
        )
    }
}