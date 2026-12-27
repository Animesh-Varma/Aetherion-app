package dev.animeshvarma.aetherion.verification

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.animeshvarma.aetherion.bloks.BloksLoginOrchestrator
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.util.DeviceFingerprint

/**
 * Debug-only Hilt entry point exposing the real native clients to the instrumentation
 * verification harness. It is not part of release builds.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface VerificationEntryPoint {
    fun bloksLoginOrchestrator(): BloksLoginOrchestrator
    fun deviceFingerprint(): DeviceFingerprint
    fun notesClient(): NotesClient
    fun notesPickerClient(): NotesPickerClient
    fun profileViewClient(): ProfileViewClient
}
