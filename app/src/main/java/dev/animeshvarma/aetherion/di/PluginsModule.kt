package dev.animeshvarma.aetherion.di

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.network.ComposerActivity
import dev.animeshvarma.aetherion.network.ComposerActivityApi
import dev.animeshvarma.aetherion.network.ExternalJsonClient
import dev.animeshvarma.aetherion.network.ExternalTextClient
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.InstagramComposerActivityApi
import dev.animeshvarma.aetherion.network.OkHttpExternalJsonTransport
import dev.animeshvarma.aetherion.network.NativeStepRunner
import dev.animeshvarma.aetherion.network.NativeSteps
import dev.animeshvarma.aetherion.network.PreWriteActivity
import dev.animeshvarma.aetherion.notes.InstagramNotesPickerTransport
import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NoteHistoryStore
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.media.NowPlayingState
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.profile.InstagramProfileViewTransport
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.plugins.AndroidKeystoreSecretCipher
import dev.animeshvarma.aetherion.plugins.CachedPluginHubRepository
import dev.animeshvarma.aetherion.plugins.RawGithubTextFetcher
import dev.animeshvarma.aetherion.plugins.PluginActionDispatcher
import dev.animeshvarma.aetherion.plugins.PluginFiles
import dev.animeshvarma.aetherion.plugins.PluginManifestRepository
import dev.animeshvarma.aetherion.plugins.PluginSecretStore
import dev.animeshvarma.aetherion.plugins.SecretCipher
import dev.animeshvarma.aetherion.plugins.HubPluginRegistry
import dev.animeshvarma.aetherion.plugins.PluginHubRepository
import dev.animeshvarma.aetherion.plugins.PluginPersistenceStore
import dev.animeshvarma.aetherion.plugins.SharedPreferencesPluginStore
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import javax.inject.Singleton
import java.io.File

@Module
@InstallIn(SingletonComponent::class)
object PluginsModule {

    @Provides
    @Singleton
    fun provideAppForegroundState(): AppForegroundState = AppForegroundState()

    @Provides
    @Singleton
    fun providePluginPersistenceStore(
        @ApplicationContext context: Context
    ): PluginPersistenceStore = PluginPersistenceStore(
        SharedPreferencesPluginStore(context)
    )

    @Provides
    @Singleton
    fun provideCachedHubRepository(
        @ApplicationContext context: Context
    ): CachedPluginHubRepository = CachedPluginHubRepository(
        context,
        RawGithubTextFetcher(
            ExternalTextClient(
                OkHttpExternalJsonTransport(),
                allowedHosts = setOf("raw.githubusercontent.com")
            )
        )
    )

    @Provides
    @Singleton
    fun providePluginHubRepository(repo: CachedPluginHubRepository): PluginHubRepository = repo

    @Provides
    @Singleton
    fun providePluginFiles(
        @ApplicationContext context: Context
    ): PluginFiles = PluginFiles(context)

    @Provides
    @Singleton
    fun provideHubPluginRegistry(repo: CachedPluginHubRepository): HubPluginRegistry = repo

    @Provides
    @Singleton
    fun providePluginManifestRepository(
        @ApplicationContext context: Context,
        pluginFiles: PluginFiles,
        hubRegistry: HubPluginRegistry,
        persistenceStore: PluginPersistenceStore
    ): PluginManifestRepository = PluginManifestRepository(
        context,
        pluginFiles,
        hubRegistry,
        persistenceStore
    )

    @Provides
    @Singleton
    fun provideSecretCipher(): SecretCipher = AndroidKeystoreSecretCipher()

    @Provides
    @Singleton
    fun providePluginSecretStore(
        @ApplicationContext context: Context,
        cipher: SecretCipher
    ): PluginSecretStore = PluginSecretStore(
        SharedPreferencesPluginStore(context, "aetherion_plugin_secrets"),
        cipher
    )

    @Provides
    @Singleton
    fun provideExternalJsonClient(): ExternalJsonClient =
        ExternalJsonClient(OkHttpExternalJsonTransport())

    @Provides
    @Singleton
    fun provideExternalTextClient(): ExternalTextClient =
        ExternalTextClient(OkHttpExternalJsonTransport())

    @Provides
    @Singleton
    fun provideNoteHistoryStore(
        @ApplicationContext context: Context
    ): NoteHistoryStore = NoteHistoryStore(File(context.filesDir, "note_history.json"))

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
    fun provideNativeSteps(
        preWriteActivity: PreWriteActivity,
        api: ComposerActivityApi
    ): NativeSteps = NativeStepRunner(preWriteActivity, api)

    @Provides
    @Singleton
    fun provideProfileViewClient(
        apiClient: InstagramApiClient
    ): ProfileViewClient = ProfileViewClient(InstagramProfileViewTransport(apiClient))

    @Provides
    @Singleton
    fun providePluginActionDispatcher(
        @ApplicationContext context: Context,
        notesClient: NotesClient,
        notesPickerClient: NotesPickerClient,
        externalJsonClient: ExternalJsonClient,
        externalTextClient: ExternalTextClient,
        profileViewClient: ProfileViewClient,
        preWriteActivity: PreWriteActivity,
        nativeSteps: NativeSteps,
        appForegroundState: AppForegroundState,
        nowPlayingState: NowPlayingState,
        persistenceStore: PluginPersistenceStore,
        noteHistoryStore: NoteHistoryStore
    ): PluginActionDispatcher {
        val notesHandler = NotesActionHandler(
            client = notesClient,
            usernameResolver = { username -> profileViewClient.resolveUserId(username) },
            noteHistory = noteHistoryStore
        )
        return PluginActionDispatcher(
            handler = notesHandler,
            profileClient = profileViewClient,
            preWriteActivity = preWriteActivity,
            nativeSteps = nativeSteps,
            notesPickerClient = notesPickerClient,
            externalJsonClient = externalJsonClient,
            externalTextClient = externalTextClient,
            nowPlayingState = nowPlayingState,
            foregroundState = appForegroundState,
            mediaAccessProvider = {
                NotificationManagerCompat.getEnabledListenerPackages(context)
                    .contains(context.packageName)
            },
            persistenceStore = persistenceStore
        )
    }
}
