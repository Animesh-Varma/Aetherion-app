package dev.animeshvarma.aetherion.verification

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import dev.animeshvarma.aetherion.auth.NoopLoginObserver
import dev.animeshvarma.aetherion.notes.GifSelection
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.NoteCreateSpec
import dev.animeshvarma.aetherion.notes.NoteCustomization
import dev.animeshvarma.aetherion.notes.NoteDict
import dev.animeshvarma.aetherion.notes.NotesApi
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.PlaceSelection
import dev.animeshvarma.aetherion.profile.ProfileFetchOutcome
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.util.Constants
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@Serializable
private data class VerificationCredentials(val username: String = "", val password: String = "")

private data class ItemCheck(val index: String, val passed: Boolean, val detail: String)

/**
 * Daily live verification harness. Runs through the real native login/session and native
 * Notes/profile paths, writes a sanitized JSON result to app files, and deletes every note it
 * creates. It never logs credentials, usernames, IDs, note titles or raw exception bodies.
 */
@RunWith(AndroidJUnit4::class)
class DailyVerificationTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun runDailyVerification() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val checkedAt = Instant.now().toString()
        val resultFile = File(context.filesDir, "verification_result.json")
        val credsFile = File(context.filesDir, "verification_credentials.json")
        var result: VerificationRunResult = VerificationPolicy.checkFailed(
            checkedAt,
            "verification did not run"
        )
        val pendingNoteIds = mutableSetOf<String>()

        var notesClient: NotesClient? = null
        var selfId: String = ""
        var selfUsername: String = ""
        try {
            val creds = readCredentials(credsFile)
            if (creds == null) {
                result = VerificationPolicy.checkFailed(checkedAt, "verification credentials unavailable")
            } else {
                val entry = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    VerificationEntryPoint::class.java
                )
                val orchestrator = entry.bloksLoginOrchestrator()
                val fingerprint = entry.deviceFingerprint()
                notesClient = entry.notesClient()
                val picker = entry.notesPickerClient()
                val profileClient = entry.profileViewClient()

                var username = creds.username.trim()
                val loginFailure = try {
                    val loginResult = orchestrator.login(
                        creds.username,
                        creds.password,
                        NoopLoginObserver,
                        verificationAllowMissingZca2Receipt = true
                    )
                    val profile = orchestrator.fetchProfile(NoopLoginObserver)
                    username = fingerprint.selfUsername.trim().takeIf { it.isNotBlank() && it != "account" }
                        ?: loginResult.username.trim().takeIf { it.isNotBlank() }
                        ?: profile.username.trim().takeIf { it.isNotBlank() }
                        ?: creds.username.trim()
                    val id = fingerprint.selfUserId.trim()
                    if (!loginResult.success) {
                        "login failed"
                    } else if (id.isEmpty() || id.length > 32 || !id.all { it in '0'..'9' }) {
                        "account id unavailable"
                    } else {
                        selfId = id
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    VerificationPolicy.classifyLoginFailure(t)
                }
                selfUsername = username

                if (loginFailure != null) {
                    val detail = if (loginFailure == "login failed") {
                        "login failed"
                    } else {
                        "login failed: $loginFailure"
                    }
                    result = VerificationPolicy.checkFailed(checkedAt, detail)
                } else {
                    val checks = mutableListOf<ItemCheck>()
                    checks += runItemWithRetry("001") { checkColour(notesClient, selfId, pendingNoteIds) }
                    checks += runItemWithRetry("002") { checkMusic(notesClient, picker, selfId, pendingNoteIds) }
                    checks += runItemWithRetry("003") { checkVisibility(notesClient, selfId, pendingNoteIds) }
                    checks += runItemWithRetry("004") { checkGif(notesClient, picker, selfId, pendingNoteIds) }
                    checks += runItemWithRetry("005") { checkLocation(notesClient, picker, selfId, pendingNoteIds) }
                    checks += runItemWithRetry("027") {
                        checkPostCount(profileClient, selfUsername)
                    }
                    val networkFailures = checks.count { check ->
                        !check.passed && VerificationPolicy.isTransientNetworkFailure(check.detail)
                    }
                    if (VerificationPolicy.networkFailureMajority(networkFailures)) {
                        result = VerificationPolicy.deviceNetworkFailed(
                            checkedAt,
                            "device network unavailable during verification"
                        )
                    } else {
                        result = VerificationPolicy.passed(
                            checkedAt,
                            checks.map { check ->
                                val meta = VerificationPolicy.liveItems.first { it.index == check.index }
                                VerificationItemResult(
                                    index = check.index,
                                    name = meta.name,
                                    status = if (check.passed) VerificationPolicy.STATUS_PASSED
                                    else VerificationPolicy.STATUS_BROKEN,
                                    detail = VerificationPolicy.sanitizeReason(check.detail)
                                )
                            }
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            result = VerificationPolicy.checkFailed(
                checkedAt,
                "verification error: ${VerificationPolicy.classifyFailure(t)}"
            )
        } finally {
            if (pendingNoteIds.isNotEmpty()) {
                notesClient?.let { client ->
                    for (noteId in pendingNoteIds.toList()) {
                        repeat(3) { attempt ->
                            val deleted = runCatching { client.deleteNote(noteId) }.getOrNull()
                            if (deleted is NotesOutcome.Success) {
                                pendingNoteIds.remove(noteId)
                                return@repeat
                            }
                            if (attempt < 2) delay(700)
                        }
                    }
                }
            }
            credsFile.delete()
            val reportResult = result.copy(
                instagramReferenceVersion = Constants.IG_VERSION,
                instagramReferenceVersionCode = Constants.IG_VERSION_CODE
            )
            resultFile.writeText(VerificationPolicy.encode(reportResult))
        }
        assertTrue("verification result was not written", resultFile.isFile)
    }

    private fun readCredentials(file: File): VerificationCredentials? {
        return try {
            if (!file.isFile) return null
            val raw = file.readText()
            file.delete()
            val parsed = json.decodeFromString(VerificationCredentials.serializer(), raw)
            if (parsed.username.isBlank() || parsed.password.isBlank()) null else parsed
        } catch (_: Throwable) {
            file.delete()
            null
        }
    }

    private suspend fun runItem(index: String, block: suspend () -> ItemCheck): ItemCheck {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ItemCheck(index, false, "failed: ${VerificationPolicy.classifyFailure(t)}")
        }
    }

    private suspend fun runItemWithRetry(index: String, block: suspend () -> ItemCheck): ItemCheck {
        var retries = 0
        var result = runItem(index, block)
        while (VerificationPolicy.shouldRetryNetworkFailure(result.passed, result.detail, retries)) {
            retries += 1
            delay(VerificationPolicy.retryDelayMs(retries))
            result = runItem(index, block)
        }
        return result
    }

    private fun failureDetail(stage: String, outcome: NotesOutcome.Failure): String =
        "$stage failed: ${outcome.error.code.wire}"

    private suspend fun readOwnNote(client: NotesClient, selfId: String, noteId: String): NoteDict? {
        repeat(2) { attempt ->
            when (val result = client.readProfileNote(selfId)) {
                is NotesOutcome.Success -> {
                    val match = result.value.items
                        .filter { it.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue }
                        .firstOrNull { it.noteDict?.noteId == noteId }
                        ?.noteDict
                    if (match != null) return match
                }
                is NotesOutcome.Failure -> Unit
            }
            if (attempt == 0) delay(800)
        }
        return null
    }

    private suspend fun createVerifyDelete(
        client: NotesClient,
        selfId: String,
        spec: NoteCreateSpec,
        pendingNoteIds: MutableSet<String>,
        verify: (NoteDict) -> Boolean
    ): ItemCheck {
        var noteId: String? = null
        var passed = false
        var detail = "verification failed"
        try {
            val created = when (val result = client.createNote(spec)) {
                is NotesOutcome.Success -> result.value
                is NotesOutcome.Failure -> return ItemCheck("", false, failureDetail("create", result))
            }
            val id = created.note.noteId?.takeIf { it.isNotBlank() }
                ?: return ItemCheck("", false, "create failed: missing note id")
            noteId = id
            pendingNoteIds += id
            val readBack = readOwnNote(client, selfId, id)
                ?: return ItemCheck("", false, "read-back failed: note not found")
            if (!verify(readBack)) {
                return ItemCheck("", false, "read-back failed: field mismatch")
            }
            when (val deleted = client.deleteNote(id)) {
                is NotesOutcome.Success -> {
                    pendingNoteIds.remove(id)
                    noteId = null
                    passed = true
                    detail = "verified and cleaned up"
                }
                is NotesOutcome.Failure -> {
                    detail = failureDetail("delete", deleted)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            detail = "failed: ${VerificationPolicy.classifyFailure(t)}"
        } finally {
            val leftover = noteId
            if (leftover != null && leftover in pendingNoteIds) {
                val retry = runCatching { client.deleteNote(leftover) }.getOrNull()
                if (retry is NotesOutcome.Success) {
                    pendingNoteIds.remove(leftover)
                }
            }
        }
        return ItemCheck("", passed, detail)
    }

    private suspend fun checkColour(
        client: NotesClient,
        selfId: String,
        pending: MutableSet<String>
    ): ItemCheck {
        val spec = NoteCreateSpec(
            text = "Aetherion daily check colour",
            customization = NoteCustomization(
                textColorHex = "#FFFFFF",
                secondaryTextColorHex = "#FFFFFF",
                backgroundColorHex = "#0A84FF",
                activationType = NotesApi.NoteActivationType.USER_LED_CUSTOMIZATION.wireValue
            )
        )
        val base = createVerifyDelete(client, selfId, spec, pending) { note ->
            val theme = note.customTheme
            note.noteStyle == NotesApi.NoteStyle.DEFAULT.wireValue &&
                theme != null &&
                theme.backgroundColorHex.equals("#0A84FF", ignoreCase = true) &&
                theme.activationType == NotesApi.NoteActivationType.USER_LED_CUSTOMIZATION.wireValue
        }
        return base.copy(index = "001")
    }

    private suspend fun checkMusic(
        client: NotesClient,
        picker: NotesPickerClient,
        selfId: String,
        pending: MutableSet<String>
    ): ItemCheck {
        val selection = pickMusic(picker)
            ?: return ItemCheck("002", false, "music picker returned no result")
        val spec = NoteCreateSpec(
            text = "Aetherion daily check music",
            music = selection.toMusicNoteCreateInfo()
        )
        val base = createVerifyDelete(client, selfId, spec, pending) { note ->
            val musicResponse = note.noteResponseInfo?.musicNoteResponseInfo
            val musicInfo = musicResponse?.musicInfo
            val asset = musicInfo?.musicAssetInfo
            note.noteStyle == NotesApi.NoteStyle.MUSIC.wireValue &&
                musicResponse != null &&
                musicInfo != null &&
                (asset != null || musicInfo.musicConsumptionInfo != null)
        }
        return base.copy(index = "002")
    }

    private suspend fun pickMusic(picker: NotesPickerClient): MusicPickerSelection? {
        when (val result = picker.fetchMusicTracks()) {
            is NotesOutcome.Success -> result.value.firstOrNull()?.let { return it }
            is NotesOutcome.Failure -> Unit
        }
        return when (val result = picker.searchMusic("love")) {
            is NotesOutcome.Success -> result.value.firstOrNull()
            is NotesOutcome.Failure -> null
        }
    }

    private suspend fun checkVisibility(
        client: NotesClient,
        selfId: String,
        pending: MutableSet<String>
    ): ItemCheck {
        val spec = NoteCreateSpec(
            text = "Aetherion daily check visibility",
            audience = NotesApi.NoteAudience.CLOSE_FRIENDS
        )
        val base = createVerifyDelete(client, selfId, spec, pending) { note ->
            note.audience == NotesApi.NoteAudience.CLOSE_FRIENDS.wireValue
        }
        return base.copy(index = "003")
    }

    private suspend fun checkGif(
        client: NotesClient,
        picker: NotesPickerClient,
        selfId: String,
        pending: MutableSet<String>
    ): ItemCheck {
        val selection = pickGif(picker)
            ?: return ItemCheck("004", false, "GIF picker returned no result")
        val spec = NoteCreateSpec(
            text = "Aetherion daily check GIF",
            gif = selection.toGifNoteCreateInfo()
        )
        val base = createVerifyDelete(client, selfId, spec, pending) { note ->
            note.noteStyle == NotesApi.NoteStyle.GIF.wireValue &&
                note.noteResponseInfo?.gifNoteResponseInfo != null
        }
        return base.copy(index = "004")
    }

    private suspend fun pickGif(picker: NotesPickerClient): GifSelection? {
        when (val result = picker.fetchFirstGif("cat")) {
            is NotesOutcome.Success -> return result.value
            is NotesOutcome.Failure -> Unit
        }
        return when (val result = picker.fetchFirstGif("")) {
            is NotesOutcome.Success -> result.value
            is NotesOutcome.Failure -> null
        }
    }

    private suspend fun checkLocation(
        client: NotesClient,
        picker: NotesPickerClient,
        selfId: String,
        pending: MutableSet<String>
    ): ItemCheck {
        val selection = pickPlace(picker)
            ?: return ItemCheck("005", false, "location picker returned no result")
        val spec = NoteCreateSpec(
            text = "Aetherion daily check location",
            location = selection.toLocationNoteCreateInfo()
        )
        val base = createVerifyDelete(client, selfId, spec, pending) { note ->
            note.noteStyle == NotesApi.NoteStyle.LOCATION.wireValue &&
                note.noteResponseInfo?.locationNoteResponseInfo != null
        }
        return base.copy(index = "005")
    }

    private suspend fun pickPlace(picker: NotesPickerClient): PlaceSelection? {
        for (query in listOf("Paris", "London")) {
            when (val result = picker.searchFirstPlace(query)) {
                is NotesOutcome.Success -> return result.value
                is NotesOutcome.Failure -> Unit
            }
        }
        return null
    }

    private suspend fun checkPostCount(
        profileClient: ProfileViewClient,
        selfUsername: String
    ): ItemCheck {
        if (selfUsername.isBlank()) {
            return ItemCheck("027", false, "account username unavailable")
        }
        return when (val result = profileClient.fetch(selfUsername)) {
            is ProfileFetchOutcome.Success -> {
                val count = result.profile.mediaCount
                if (count >= 0) ItemCheck("027", true, "profile fetched; numeric media count verified")
                else ItemCheck("027", false, "profile returned invalid media count")
            }
            is ProfileFetchOutcome.Failure ->
                ItemCheck("027", false, "profile fetch failed: ${result.error.code.name.lowercase()}")
        }
    }
}
