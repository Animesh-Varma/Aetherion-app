package dev.animeshvarma.aetherion.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.notes.InstagramNotesPickerTransport
import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.profile.InstagramProfileViewTransport
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.scripts.ScriptActionDispatcher
import dev.animeshvarma.aetherion.scripts.ScriptPersistenceStore
import dev.animeshvarma.aetherion.scripts.SharedPreferencesScriptStore
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ScriptsModule {

    @Provides
    @Singleton
    fun provideScriptPersistenceStore(
        @ApplicationContext context: Context
    ): ScriptPersistenceStore = ScriptPersistenceStore(
        SharedPreferencesScriptStore(context)
    )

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
    fun provideProfileViewClient(
        apiClient: InstagramApiClient
    ): ProfileViewClient = ProfileViewClient(InstagramProfileViewTransport(apiClient))

    @Provides
    @Singleton
    fun provideScriptActionDispatcher(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint,
        profileViewClient: ProfileViewClient
    ): ScriptActionDispatcher {
        val notesClient = NotesClient(
            transport = InstagramNotesTransport(apiClient),
            selfUserIdProvider = { deviceFingerprint.selfUserId },
            selfUsernameProvider = { deviceFingerprint.selfUsername }
        )
        val notesHandler = NotesActionHandler(
            client = notesClient,
            usernameResolver = { username -> profileViewClient.resolveUserId(username) }
        )
        return ScriptActionDispatcher(
            handler = notesHandler,
            profileClient = profileViewClient
        )
    }
}
