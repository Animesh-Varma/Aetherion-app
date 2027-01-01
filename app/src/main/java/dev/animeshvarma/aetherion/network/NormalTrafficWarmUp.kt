package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.notes.InboxTrayResult
import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.util.Constants
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.ResponseBody
import retrofit2.Response
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

data class WarmUpHttpResult(val httpCode: Int) {
    val isSuccessful: Boolean
        get() = httpCode in 200..299
}

/**
 * Read-only operations used by the normal warm-up sequence. Kept as an interface so sequence
 * and stop behavior can be unit-tested with a fake transport.
 */
interface NormalTrafficApi {
    suspend fun reelsTray(fields: Map<String, String>): WarmUpHttpResult
    suspend fun feedTimeline(fields: Map<String, String>): WarmUpHttpResult
    suspend fun latestReelMedia(userIdsJson: String, uuid: String): WarmUpHttpResult
    suspend fun icebreakers(): WarmUpHttpResult
    suspend fun pendingRequestsPreview(filters: String): WarmUpHttpResult
    suspend fun inboxTray(): NotesOutcome<InboxTrayResult>
    suspend fun newsInbox(timezoneOffsetSeconds: Int, timezoneName: String): WarmUpHttpResult
}

class InstagramNormalTrafficApi(
    private val apiClient: InstagramApiClient,
    deviceFingerprint: DeviceFingerprint
) : NormalTrafficApi {

    private val notesClient = NotesClient(
        transport = InstagramNotesTransport(apiClient),
        selfUserIdProvider = { deviceFingerprint.selfUserId },
        selfUsernameProvider = { deviceFingerprint.selfUsername }
    )

    override suspend fun reelsTray(fields: Map<String, String>): WarmUpHttpResult = execute {
        apiClient.postWarmUpReelsTray(
            reason = fields.getValue("reason"),
            timezoneOffset = fields.getValue("timezone_offset"),
            traySessionId = fields.getValue("tray_session_id"),
            requestId = fields.getValue("request_id"),
            uuid = fields.getValue("_uuid"),
            pageSize = fields.getValue("page_size")
        )
    }

    override suspend fun feedTimeline(fields: Map<String, String>): WarmUpHttpResult = execute {
        apiClient.postWarmUpFeedTimeline(fields)
    }

    override suspend fun latestReelMedia(
        userIdsJson: String,
        uuid: String
    ): WarmUpHttpResult = execute {
        apiClient.postLatestReelMedia(userIdsJson, uuid)
    }

    override suspend fun icebreakers(): WarmUpHttpResult = execute {
        apiClient.getIcebreakers()
    }

    override suspend fun pendingRequestsPreview(filters: String): WarmUpHttpResult = execute {
        apiClient.getPendingRequestsPreview(filters)
    }

    override suspend fun inboxTray(): NotesOutcome<InboxTrayResult> =
        notesClient.readInboxTray()

    override suspend fun newsInbox(
        timezoneOffsetSeconds: Int,
        timezoneName: String
    ): WarmUpHttpResult = execute {
        apiClient.getNewsInbox(
            timezoneOffset = timezoneOffsetSeconds.toString(),
            timezoneName = timezoneName
        )
    }

    private suspend fun execute(
        call: suspend () -> Response<ResponseBody>
    ): WarmUpHttpResult {
        val response = try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return WarmUpHttpResult(0)
        }
        val code = response.code()
        runCatching { response.raw().close() }
        return WarmUpHttpResult(code)
    }
}

/**
 * Natural read-only warm-up sequence after an authenticated profile load.
 * Stops on the first non-2xx/failed response; never retries or sends mutations.
 */
class NormalTrafficRunner(
    private val api: NormalTrafficApi,
    private val deviceIdProvider: () -> String,
    private val phoneIdProvider: () -> String,
    private val selfUserIdProvider: () -> String,
    private val timezoneOffsetSecondsProvider: () -> Int,
    private val timezoneNameProvider: () -> String,
    private val batteryLevelProvider: () -> Int,
    private val isChargingProvider: () -> Boolean,
    private val isDarkModeProvider: () -> Boolean,
    private val hasCameraPermissionProvider: () -> Boolean,
    private val bloksVersioningId: String = Constants.BLOKS_VERSION,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val newRequestId: () -> String = { UUID.randomUUID().toString() },
    private val random: Random = Random.Default,
    private val jitterMillis: () -> Long = { random.nextLong(350L, 1851L) },
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    private val stepOrder: (List<String>) -> List<String> = { steps -> steps.shuffled(random) },
    private val log: (String) -> Unit = { LoggingInterceptor.logSanitizedDiagnostic("WARMUP", it) }
) {

    private val orderLock = Any()
    private var lastOrder: List<String>? = null

    suspend fun run() {
        val selfUserId = selfUserIdProvider().trim()
        val deviceId = deviceIdProvider().trim()
        if (selfUserId.isEmpty() || deviceId.isEmpty()) {
            log("op=warmup http=0 ok=false error=missing_session")
            return
        }
        val timezoneOffsetSeconds = timezoneOffsetSecondsProvider()
        val timezoneName = timezoneNameProvider()
        val timelineSessionId = newRequestId()

        // Extension point: future read-only warm-up reads can be added to this list; keep them
        // bounded, read-only and permission-free of mutations, never mixing in writes.
        val operations = listOf(
            "reels_tray",
            "feed_timeline",
            "get_latest_reel_media",
            "icebreakers",
            "pending_requests_preview",
            "inbox_tray",
            "news_inbox"
        )
        val ordered = synchronized(orderLock) {
            var candidate = stepOrder(operations)
            if (candidate == lastOrder && candidate.size > 1) {
                candidate = candidate.drop(1) + candidate.first()
            }
            lastOrder = candidate
            candidate
        }
        for ((index, op) in ordered.withIndex()) {
            val ok = when (op) {
                "reels_tray" -> runRest("reels_tray") {
                    api.reelsTray(
                        NormalTrafficPayloads.reelsTrayFields(
                            deviceId = deviceId,
                            timezoneOffsetSeconds = timezoneOffsetSeconds,
                            traySessionId = newRequestId(),
                            requestId = newRequestId()
                        )
                    )
                }
                "feed_timeline" -> runRest("feed_timeline") {
                    api.feedTimeline(
                        NormalTrafficPayloads.feedTimelineFields(
                            uuid = deviceId,
                            phoneId = phoneIdProvider(),
                            deviceId = deviceId,
                            sessionId = timelineSessionId,
                            requestId = newRequestId(),
                            timezoneOffsetSeconds = timezoneOffsetSeconds,
                            timezoneName = timezoneName,
                            batteryLevel = batteryLevelProvider(),
                            isCharging = isChargingProvider(),
                            isDarkMode = isDarkModeProvider(),
                            hasCameraPermission = hasCameraPermissionProvider(),
                            nowMillis = nowMillis(),
                            bloksVersioningId = bloksVersioningId
                        )
                    )
                }
                "get_latest_reel_media" -> runRest("get_latest_reel_media") {
                    api.latestReelMedia(
                        userIdsJson = NormalTrafficPayloads.latestReelUserIdsJson(selfUserId),
                        uuid = deviceId
                    )
                }
                "icebreakers" -> runRest("icebreakers") { api.icebreakers() }
                "pending_requests_preview" -> runRest("pending_requests_preview") {
                    api.pendingRequestsPreview(NormalTrafficPayloads.PENDING_INBOX_FILTERS)
                }
                "inbox_tray" -> runInboxTray()
                "news_inbox" -> runRest("news_inbox") {
                    api.newsInbox(timezoneOffsetSeconds, timezoneName)
                }
                else -> true
            }
            if (!ok) return
            if (index < ordered.lastIndex) delayBetween()
        }
        log("op=warmup ok=true")
    }

    private suspend fun runInboxTray(): Boolean {
        val inboxResult = try {
            api.inboxTray()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        return when (inboxResult) {
            is NotesOutcome.Success -> {
                log("op=inbox_tray ok=true")
                true
            }
            is NotesOutcome.Failure -> {
                log("op=inbox_tray ok=false error=${inboxResult.error.code.wire}")
                log("op=warmup ok=false stopped_at=inbox_tray error=${inboxResult.error.code.wire}")
                false
            }
            null -> {
                log("op=inbox_tray http=0 ok=false")
                log("op=warmup ok=false stopped_at=inbox_tray http=0")
                false
            }
        }
    }

    private suspend fun runRest(
        op: String,
        call: suspend () -> WarmUpHttpResult
    ): Boolean {
        val result = try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            WarmUpHttpResult(0)
        }
        val ok = result.isSuccessful
        log("op=$op http=${result.httpCode} ok=$ok")
        if (!ok) {
            log("op=warmup ok=false stopped_at=$op http=${result.httpCode}")
        }
        return ok
    }

    private suspend fun delayBetween() {
        val wait = jitterMillis().coerceIn(350L, 1800L)
        delayMillis(wait)
    }
}

/**
 * App-scoped one-shot trigger for the warm-up sequence. Only one sequence runs per
 * authenticated session/process; reset on logout/new login. Launches asynchronously so login
 * and profile UI are never blocked.
 */
class SessionWarmUp(
    private val hasActiveSession: () -> Boolean,
    private val appScope: CoroutineScope,
    private val runnerFactory: () -> NormalTrafficRunner,
    private val log: (String) -> Unit = { LoggingInterceptor.logSanitizedDiagnostic("WARMUP", it) }
) {
    private val started = AtomicBoolean(false)

    @Volatile
    private var job: Job? = null

    fun trigger() {
        if (!hasActiveSession()) return
        if (!started.compareAndSet(false, true)) return
        job = appScope.launch {
            try {
                runnerFactory().run()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                log("op=warmup http=0 ok=false error=unexpected")
            }
        }
    }

    fun reset() {
        started.set(false)
        job?.cancel()
        job = null
    }
}
