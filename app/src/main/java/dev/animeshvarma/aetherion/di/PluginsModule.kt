package dev.animeshvarma.aetherion.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.network.ComposerActivity
import dev.animeshvarma.aetherion.network.ComposerActivityApi
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.InstagramComposerActivityApi
import dev.animeshvarma.aetherion.network.PreWriteActivity
import dev.animeshvarma.aetherion.notes.InstagramNotesPickerTransport
import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.profile.InstagramProfileViewTransport
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.plugins.OfflinePluginHubRepository
import dev.animeshvarma.aetherion.plugins.PluginActionDispatcher
import dev.animeshvarma.aetherion.plugins.PluginHubRepository
import dev.animeshvarma.aetherion.plugins.PluginPersistenceStore
import dev.animeshvarma.aetherion.plugins.SharedPreferencesPluginStore
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PluginsModule {

    @Provides
    @Singleton
    fun providePluginPersistenceStore(
        @ApplicationContext context: Context
    ): PluginPersistenceStore = PluginPersistenceStore(
        SharedPreferencesPluginStore(context)
    )

    @Provides
    @Singleton
    fun providePluginHubRepository(): PluginHubRepository = OfflinePluginHubRepository()

    @Provides
    @Singleton
    fun provideNotesPickerClient(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint
    ): NotesPickerClient = NotesPickerClient(
        transport = InstagramNotesPickerTransport(apiClient),
        deviceIdProvider = { deviceFingerprint.deviceId }
    )

    @Provides
    @Singleton
    fun provideNotesClient(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint
    ): NotesClient = NotesClient(
        transport = InstagramNotesTransport(apiClient),
        selfUserIdProvider = { deviceFingerprint.selfUserId },
        selfUsernameProvider = { deviceFingerprint.selfUsername }
    )

    @Provides
    @Singleton
    fun provideComposerActivityApi(
        notesClient: NotesClient,
        notesPickerClient: NotesPickerClient,
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint
    ): ComposerActivityApi = InstagramComposerActivityApi(
        notesClient = notesClient,
        notesPickerClient = notesPickerClient,
        apiClient = apiClient,
        deviceFingerprint = deviceFingerprint
    )

    @Provides
    @Singleton
    fun providePreWriteActivity(api: ComposerActivityApi): PreWriteActivity =
        ComposerActivity(api)

    @Provides
    @Singleton
    fun provideProfileViewClient(
        apiClient: InstagramApiClient
    ): ProfileViewClient = ProfileViewClient(InstagramProfileViewTransport(apiClient))

    @Provides
    @Singleton
    fun providePluginActionDispatcher(
        notesClient: NotesClient,
        profileViewClient: ProfileViewClient,
        preWriteActivity: PreWriteActivity
    ): PluginActionDispatcher {
        val notesHandler = NotesActionHandler(
            client = notesClient,
            usernameResolver = { username -> profileViewClient.resolveUserId(username) }
        )
        return PluginActionDispatcher(
            handler = notesHandler,
            profileClient = profileViewClient,
            preWriteActivity = preWriteActivity
        )
    }
}
