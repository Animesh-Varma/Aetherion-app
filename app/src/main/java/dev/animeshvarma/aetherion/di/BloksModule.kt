package dev.animeshvarma.aetherion.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.bloks.BloksLoginOrchestrator
import dev.animeshvarma.aetherion.crypto.ZcaAttestationManager
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.UsdidRegistrationManager
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BloksModule {

    @Provides
    @Singleton
    fun provideBloksOrchestrator(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint,
        zcaAttestationManager: ZcaAttestationManager,
        usdidRegistrationManager: UsdidRegistrationManager
    ): BloksLoginOrchestrator {
        return BloksLoginOrchestrator(
            apiClient,
            deviceFingerprint,
            zcaAttestationManager,
            usdidRegistrationManager
        )
    }
}