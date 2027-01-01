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
    suspend fun run(action: String, log: (WarmupLog) -> Unit)
}

class ComposerActivity(
    private val api: ComposerActivityApi,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    private val random: Random = Random.Default,
    private val jitterMillis: () -> Long = { random.nextLong(180L, 1150L) },
    private val diagnosticLog: (String) -> Unit = { message ->
        LoggingInterceptor.logSanitizedDiagnostic("ACTIVITY", message)
    }
) : PreWriteActivity {
    private data class Step(
        val label: String,
        val call: suspend () -> NotesOutcome<Boolean>
    )

    private val orderLock = Any()
    private var lastOrder: List<String>? = null

    override suspend fun run(action: String, log: (WarmupLog) -> Unit) {
        log(WarmupLog(action, WarmupLogPolicy.triggerLine(action)))
        val core = listOf(
            Step("Checked listening activity", api::listeningNow),
            Step("Checked linked music account", api::spotifyAccountLinking),
            Step("Loaded music shelf", api::preloadMusicShelf)
        )
        val optionalPool = listOf(
            Step("Refreshed composer details", api::madridViewer),
            Step("Refreshed profile details", api::profileInfo),
            Step("Loaded music filters", api::audioSearchFilters)
        )
        // Captured composer preloads are the core; the remaining captured reads vary by
        // composer path, so pick a shuffled subset, shuffle the order and jitter every delay.
        // Extension point: future read-only composer preloads can be added to optionalPool.
        val optional = optionalPool
            .shuffled(random)
            .take(random.nextInt(1, optionalPool.size + 1))
        val ordered = synchronized(orderLock) {
            var candidate = (core + optional).shuffled(random)
            if (candidate.map { it.label } == lastOrder && candidate.size > 1) {
                candidate = candidate.drop(1) + candidate.first()
            }
            lastOrder = candidate.map { it.label }
            candidate
        }
        for (step in ordered) {
            executeStep(action, log, step)
        }
        log(WarmupLog(action, "Composer ready."))
    }

    private suspend fun executeStep(action: String, log: (WarmupLog) -> Unit, step: Step) {
        val outcome = try {
            step.call()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val ok = (outcome as? NotesOutcome.Success)?.value == true
        val line = if (ok) step.label else "${step.label} (unavailable)"
        log(WarmupLog(action, line))
        diagnosticLog("activity=$line")
        if (ok) {
            val wait = jitterMillis().coerceIn(150L, 1400L)
            delayMillis(wait)
        }
    }
}
