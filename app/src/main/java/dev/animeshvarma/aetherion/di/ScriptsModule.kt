package dev.animeshvarma.aetherion.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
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
    fun provideScriptActionDispatcher(
        apiClient: InstagramApiClient,
        deviceFingerprint: DeviceFingerprint
    ): ScriptActionDispatcher {
        val notesClient = NotesClient(
            transport = InstagramNotesTransport(apiClient),
            selfUserIdProvider = { deviceFingerprint.selfUserId },
            selfUsernameProvider = { deviceFingerprint.selfUsername }
        )
        val notesHandler = NotesActionHandler(notesClient)
        return ScriptActionDispatcher(notesHandler)
    }
}
