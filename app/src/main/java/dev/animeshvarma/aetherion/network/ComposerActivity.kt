package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Read-only requests performed by the real app when a note composer opens. */
interface ComposerActivityApi {
    suspend fun listeningNow(): NotesOutcome<Boolean>
    suspend fun spotifyAccountLinking(): NotesOutcome<Boolean>
    suspend fun preloadMusicShelf(): NotesOutcome<Boolean>
    suspend fun madridViewer(): NotesOutcome<Boolean>
    suspend fun profileInfo(): NotesOutcome<Boolean>
    suspend fun audioSearchFilters(): NotesOutcome<Boolean>
}

class InstagramComposerActivityApi(
    private val notesClient: NotesClient,
    private val notesPickerClient: NotesPickerClient,
    private val apiClient: InstagramApiClient,
    private val deviceFingerprint: DeviceFingerprint
) : ComposerActivityApi {
    override suspend fun listeningNow(): NotesOutcome<Boolean> = notesClient.readListeningNow()
    override suspend fun spotifyAccountLinking(): NotesOutcome<Boolean> =
        notesClient.readSpotifyAccountLinking()
    override suspend fun preloadMusicShelf(): NotesOutcome<Boolean> =
        notesPickerClient.preloadMusicBrowser()
    override suspend fun madridViewer(): NotesOutcome<Boolean> = notesClient.refreshMadridViewer()
    override suspend fun audioSearchFilters(): NotesOutcome<Boolean> =
        notesClient.readAudioSearchFilters()

    override suspend fun profileInfo(): NotesOutcome<Boolean> {
        val self = deviceFingerprint.selfUserId.trim()
        if (self.isEmpty() || self.length > 32 || !self.all { it in '0'..'9' }) {
            return NotesOutcome.Failure(NotesErrorMapper.notLoggedIn())
        }
        return try {
            val response = apiClient.getUserInfo(self)
            if (response.isSuccessful) {
                NotesOutcome.Success(true)
            } else {
                NotesOutcome.Failure(NotesErrorMapper.serverRejected())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            NotesOutcome.Failure(NotesErrorMapper.networkError())
        }
    }
}

/** Injected before approved write actions; logs every real read-only step to the Activity panel. */
interface PreWriteActivity {
    suspend fun run(log: (String) -> Unit)
}

class ComposerActivity(
    private val api: ComposerActivityApi,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    private val jitterMillis: () -> Long = { Random.nextLong(120L, 381L) },
    private val diagnosticLog: (String) -> Unit = { message ->
        LoggingInterceptor.logSanitizedDiagnostic("ACTIVITY", message)
    }
) : PreWriteActivity {
    override suspend fun run(log: (String) -> Unit) {
        step(log, "Checked listening activity", api::listeningNow)
        step(log, "Checked linked music account", api::spotifyAccountLinking)
        step(log, "Loaded music shelf", api::preloadMusicShelf)
        step(log, "Refreshed composer details", api::madridViewer)
        step(log, "Refreshed profile details", api::profileInfo)
        step(log, "Loaded music filters", api::audioSearchFilters)
        log("Composer ready.")
    }

    private suspend fun step(
        log: (String) -> Unit,
        label: String,
        call: suspend () -> NotesOutcome<Boolean>
    ) {
        val outcome = try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val ok = (outcome as? NotesOutcome.Success)?.value == true
        val line = if (ok) label else "$label (unavailable)"
        log(line)
        diagnosticLog("activity=$line")
        if (ok) {
            val wait = jitterMillis().coerceIn(100L, 400L)
            delayMillis(wait)
        }
    }
}
