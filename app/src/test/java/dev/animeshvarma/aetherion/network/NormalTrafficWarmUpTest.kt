package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.InboxTrayResult
import dev.animeshvarma.aetherion.notes.NotesError
import dev.animeshvarma.aetherion.notes.NotesErrorCode
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.util.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NormalTrafficWarmUpTest {

    @Test
    fun payloadBuildersMatchCapturedV460Shapes() {
        val reels = NormalTrafficPayloads.reelsTrayFields(
            deviceId = "device-synthetic-0001",
            timezoneOffsetSeconds = 19800,
            traySessionId = "tray-synthetic-0001",
            requestId = "request-synthetic-0001"
        )
        assertEquals(
            listOf(
                "reason",
                "timezone_offset",
                "tray_session_id",
                "request_id",
                "_uuid",
                "page_size"
            ),
            reels.keys.toList()
        )
        assertEquals("cold_start", reels["reason"])
        assertEquals("19800", reels["timezone_offset"])
        assertEquals("tray-synthetic-0001", reels["tray_session_id"])
        assertEquals("request-synthetic-0001", reels["request_id"])
        assertEquals("device-synthetic-0001", reels["_uuid"])
        assertEquals("50", reels["page_size"])

        val timeline = NormalTrafficPayloads.feedTimelineFields(
            uuid = "device-synthetic-0001",
            phoneId = "phone-synthetic-0001",
            deviceId = "device-synthetic-0001",
            sessionId = "session-synthetic-0001",
            requestId = "request-synthetic-0002",
            timezoneOffsetSeconds = 19800,
            timezoneName = "Asia/Kolkata",
            batteryLevel = 73,
            isCharging = true,
            isDarkMode = true,
            hasCameraPermission = false,
            nowMillis = 1700000000000L
        )
        assertEquals(
            listOf(
                "has_camera_permission",
                "client_seen_store_media_list",
                "feed_view_info",
                "phone_id",
                "reason",
                "battery_level",
                "timezone_offset",
                "client_recorded_request_time_ms",
                "device_timezone_name",
                "device_id",
                "request_id",
                "is_pull_to_refresh",
                "_uuid",
                "push_disabled",
                "include_attribution_ui_data",
                "is_charging",
                "is_non_feed_surface",
                "is_dark_mode",
                "will_sound_on",
                "session_id",
                "bloks_versioning_id"
            ),
            timeline.keys.toList()
        )
        assertEquals("0", timeline["has_camera_permission"])
        assertEquals("", timeline["client_seen_store_media_list"])
        assertEquals("[]", timeline["feed_view_info"])
        assertEquals("phone-synthetic-0001", timeline["phone_id"])
        assertEquals("cold_start_fetch", timeline["reason"])
        assertEquals("73", timeline["battery_level"])
        assertEquals("19800", timeline["timezone_offset"])
        assertEquals("1700000000000", timeline["client_recorded_request_time_ms"])
        assertEquals("Asia/Kolkata", timeline["device_timezone_name"])
        assertEquals("device-synthetic-0001", timeline["device_id"])
        assertEquals("request-synthetic-0002", timeline["request_id"])
        assertEquals("0", timeline["is_pull_to_refresh"])
        assertEquals("device-synthetic-0001", timeline["_uuid"])
        assertEquals("true", timeline["push_disabled"])
        assertEquals("true", timeline["include_attribution_ui_data"])
        assertEquals("1", timeline["is_charging"])
        assertEquals("0", timeline["is_non_feed_surface"])
        assertEquals("1", timeline["is_dark_mode"])
        assertEquals("0", timeline["will_sound_on"])
        assertEquals("session-synthetic-0001", timeline["session_id"])
        assertEquals(Constants.BLOKS_VERSION, timeline["bloks_versioning_id"])

        val darkOff = NormalTrafficPayloads.feedTimelineFields(
            uuid = "device-synthetic-0001",
            phoneId = "phone-synthetic-0001",
            deviceId = "device-synthetic-0001",
            sessionId = "session-synthetic-0001",
            requestId = "request-synthetic-0003",
            timezoneOffsetSeconds = 0,
            timezoneName = "UTC",
            batteryLevel = 150,
            isCharging = false,
            isDarkMode = false,
            hasCameraPermission = true,
            nowMillis = 1700000000001L
        )
        assertEquals("1", darkOff["has_camera_permission"])
        assertEquals("100", darkOff["battery_level"])
        assertEquals("0", darkOff["is_charging"])
        assertEquals("0", darkOff["is_dark_mode"])

        val userIds = NormalTrafficPayloads.latestReelUserIdsJson("1001")
        val arr = Json.parseToJsonElement(userIds).jsonArray
        assertEquals(1, arr.size)
        assertEquals("1001", arr.single().jsonPrimitive.content)
        val latest = NormalTrafficPayloads.latestReelMediaFields(userIds, "device-synthetic-0001")
        assertEquals(listOf("user_ids", "_uuid"), latest.keys.toList())
        assertEquals(userIds, latest["user_ids"])
        assertEquals("device-synthetic-0001", latest["_uuid"])

        val news = NormalTrafficPayloads.newsInboxQuery(19800, "Asia/Kolkata")
        assertEquals(
            listOf(
                "could_truncate_feed",
                "should_skip_su",
                "mark_as_seen",
                "timezone_offset",
                "push_disabled",
                "timezone_name"
            ),
            news.keys.toList()
        )
        assertEquals("true", news["could_truncate_feed"])
        assertEquals("true", news["should_skip_su"])
        assertEquals("false", news["mark_as_seen"])
        assertEquals("19800", news["timezone_offset"])
        assertEquals("true", news["push_disabled"])
        assertEquals("Asia/Kolkata", news["timezone_name"])
        assertEquals("[]", NormalTrafficPayloads.PENDING_INBOX_FILTERS)
    }

    @Test
    fun payloadBuildersRejectMissingValues() {
        assertThrows { NormalTrafficPayloads.reelsTrayFields("", 0, "a", "b") }
        assertThrows { NormalTrafficPayloads.reelsTrayFields("a", 0, "", "b") }
        assertThrows { NormalTrafficPayloads.reelsTrayFields("a", 0, "b", "") }
        assertThrows { NormalTrafficPayloads.latestReelUserIdsJson("") }
        assertThrows { NormalTrafficPayloads.latestReelUserIdsJson("not-numeric") }
        assertThrows { NormalTrafficPayloads.latestReelMediaFields("", "a") }
        assertThrows { NormalTrafficPayloads.newsInboxQuery(0, "") }
        assertThrows {
            NormalTrafficPayloads.feedTimelineFields(
                uuid = "a",
                phoneId = "b",
                deviceId = "c",
                sessionId = "d",
                requestId = "e",
                timezoneOffsetSeconds = 0,
                timezoneName = "",
                batteryLevel = 50,
                isCharging = false,
                isDarkMode = false,
                hasCameraPermission = false,
                nowMillis = 1L
            )
        }
    }

    @Test
    fun sequenceOrderDelaysAndSanitizedLogs() = runBlocking {
        val api = FakeNormalTrafficApi()
        val delays = mutableListOf<Long>()
        val logs = mutableListOf<String>()
        val runner = testRunner(
            api = api,
            delays = delays,
            logs = logs,
            jitter = { 777L },
            stepOrder = { it }
        )
        runner.run()

        assertEquals(
            listOf(
                "reels_tray",
                "feed_timeline",
                "get_latest_reel_media",
                "icebreakers",
                "pending_requests_preview",
                "inbox_tray",
                "news_inbox"
            ),
            api.calls
        )
        assertEquals(6, delays.size)
        assertTrue(delays.all { it == 777L })
        assertEquals("cold_start", api.reelsFields?.get("reason"))
        assertEquals("cold_start_fetch", api.timelineFields?.get("reason"))
        assertEquals("[]", api.timelineFields?.get("feed_view_info"))
        assertEquals("", api.timelineFields?.get("client_seen_store_media_list"))
        assertEquals("[\"1001\"]", api.latestUserIdsJson)
        assertEquals("device-synthetic-0001", api.latestUuid)
        assertEquals("[]", api.pendingFilters)
        assertEquals(19800, api.newsTimezoneOffset)
        assertEquals("Asia/Kolkata", api.newsTimezoneName)
        assertTrue(logs.any { it == "op=reels_tray http=200 ok=true" })
        assertTrue(logs.any { it == "op=inbox_tray ok=true" })
        assertTrue(logs.any { it == "op=warmup ok=true" })
        val joined = logs.joinToString("\n")
        assertFalse(joined.contains("device-synthetic"))
        assertFalse(joined.contains("phone-synthetic"))
        assertFalse(joined.contains("1001"))
        assertFalse(joined.contains("tray-synthetic"))
    }

    @Test
    fun operationsCanRunInCustomOrder() = runBlocking {
        val api = FakeNormalTrafficApi()
        val runner = testRunner(
            api = api,
            delays = mutableListOf(),
            logs = mutableListOf(),
            jitter = { 777L },
            stepOrder = { steps -> steps.reversed() }
        )
        runner.run()
        assertEquals(
            listOf(
                "news_inbox",
                "inbox_tray",
                "pending_requests_preview",
                "icebreakers",
                "get_latest_reel_media",
                "feed_timeline",
                "reels_tray"
            ),
            api.calls
        )
    }

    @Test
    fun productionDefaultsVaryOrderAndTimingWithinBoundsAcrossRuns() = runBlocking {
        val api = FakeNormalTrafficApi()
        val delays = mutableListOf<Long>()
        val logs = mutableListOf<String>()
        var idCounter = 0
        val runner = NormalTrafficRunner(
            api = api,
            deviceIdProvider = { "device-synthetic-0001" },
            phoneIdProvider = { "phone-synthetic-0001" },
            selfUserIdProvider = { "1001" },
            timezoneOffsetSecondsProvider = { 19800 },
            timezoneNameProvider = { "Asia/Kolkata" },
            batteryLevelProvider = { 73 },
            isChargingProvider = { true },
            isDarkModeProvider = { true },
            hasCameraPermissionProvider = { false },
            nowMillis = { 1700000000000L },
            newRequestId = { "id-synthetic-${idCounter++}" },
            delayMillis = { delays.add(it) },
            log = { logs.add(it) }
        )
        val expected = setOf(
            "reels_tray",
            "feed_timeline",
            "get_latest_reel_media",
            "icebreakers",
            "pending_requests_preview",
            "inbox_tray",
            "news_inbox"
        )
        val orders = mutableListOf<List<String>>()
        val allDelays = mutableListOf<Long>()
        repeat(4) {
            val beforeCalls = api.calls.size
            val beforeDelays = delays.size
            runner.run()
            val runCalls = api.calls.drop(beforeCalls)
            val runDelays = delays.drop(beforeDelays)
            assertEquals(expected, runCalls.toSet())
            assertEquals(7, runCalls.size)
            assertEquals(6, runDelays.size)
            assertTrue(runDelays.all { it in 350L..1800L })
            if (orders.isNotEmpty()) {
                assertTrue("consecutive warm-up runs should not be in identical order", orders.last() != runCalls)
            }
            orders += runCalls
            allDelays += runDelays
        }
        assertTrue("warm-up order should vary", orders.toSet().size > 1)
        assertTrue("warm-up jitter timing should vary", allDelays.toSet().size > 1)
        assertTrue(logs.count { it == "op=warmup ok=true" } == 4)
    }

    @Test
    fun stopsOnHttp401And403And429WithoutRetrying() = runBlocking {
        val cases = listOf(
            Triple("feed_timeline", 401, 2),
            Triple("icebreakers", 429, 4),
            Triple("pending_requests_preview", 403, 5)
        )
        for ((failingOp, code, expectedCalls) in cases) {
            val api = FakeNormalTrafficApi(failures = mapOf(failingOp to code))
            val logs = mutableListOf<String>()
            val delays = mutableListOf<Long>()
            testRunner(api = api, delays = delays, logs = logs, jitter = { 500L }).run()
            assertEquals("stop op=$failingOp", expectedCalls, api.calls.size)
            assertEquals(failingOp, api.calls.last())
            assertTrue(
                "missing failure log for $failingOp",
                logs.any { it == "op=$failingOp http=$code ok=false" }
            )
            assertTrue(
                "missing stop log for $failingOp",
                logs.any { it == "op=warmup ok=false stopped_at=$failingOp http=$code" }
            )
            assertFalse(logs.any { it == "op=warmup ok=true" })
            assertEquals(expectedCalls - 1, delays.size)
        }
    }

    @Test
    fun stopsOnNetworkFailureAndNon2xxWithoutRetry() = runBlocking {
        val api = FakeNormalTrafficApi(failures = mapOf("reels_tray" to 0))
        val logs = mutableListOf<String>()
        testRunner(api = api, delays = mutableListOf(), logs = logs, jitter = { 500L }).run()
        assertEquals(listOf("reels_tray"), api.calls)
        assertTrue(logs.any { it == "op=reels_tray http=0 ok=false" })

        val serverErr = FakeNormalTrafficApi(failures = mapOf("news_inbox" to 500))
        val errLogs = mutableListOf<String>()
        testRunner(api = serverErr, delays = mutableListOf(), logs = errLogs, jitter = { 500L }).run()
        assertEquals(7, serverErr.calls.size)
        assertEquals("news_inbox", serverErr.calls.last())
        assertTrue(errLogs.any { it == "op=warmup ok=false stopped_at=news_inbox http=500" })
        assertFalse(errLogs.any { it == "op=warmup ok=true" })
    }

    @Test
    fun stopsOnNotesCheckpointAndRateLimitFailures() = runBlocking {
        for (code in listOf(NotesErrorCode.CHECKPOINT_REQUIRED, NotesErrorCode.RATE_LIMITED)) {
            val error = NotesError(code, "synthetic", retryable = false)
            val api = FakeNormalTrafficApi(inboxResult = NotesOutcome.Failure(error))
            val logs = mutableListOf<String>()
            testRunner(api = api, delays = mutableListOf(), logs = logs, jitter = { 500L }).run()
            assertEquals(
                listOf(
                    "reels_tray",
                    "feed_timeline",
                    "get_latest_reel_media",
                    "icebreakers",
                    "pending_requests_preview",
                    "inbox_tray"
                ),
                api.calls
            )
            assertTrue(logs.any { it == "op=inbox_tray ok=false error=${code.wire}" })
            assertTrue(
                logs.any { it == "op=warmup ok=false stopped_at=inbox_tray error=${code.wire}" }
            )
            assertFalse(logs.any { it.contains("secret") })
        }
    }

    @Test
    fun sessionWarmUpTriggersOnceAndResetsForNewSession() = runBlocking {
        val api = FakeNormalTrafficApi()
        val runner = testRunner(api = api, delays = mutableListOf(), logs = mutableListOf(), jitter = { 500L })
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val warmUp = SessionWarmUp(
            hasActiveSession = { true },
            appScope = scope,
            runnerFactory = { runner },
            log = { }
        )
        warmUp.trigger()
        warmUp.trigger()
        assertEquals(7, api.calls.size)
        warmUp.reset()
        warmUp.trigger()
        assertEquals(14, api.calls.size)

        val inactiveApi = FakeNormalTrafficApi()
        val inactive = SessionWarmUp(
            hasActiveSession = { false },
            appScope = scope,
            runnerFactory = {
                testRunner(
                    api = inactiveApi,
                    delays = mutableListOf(),
                    logs = mutableListOf(),
                    jitter = { 500L }
                )
            },
            log = { }
        )
        inactive.trigger()
        assertTrue(inactiveApi.calls.isEmpty())
    }

    private fun testRunner(
        api: NormalTrafficApi,
        delays: MutableList<Long>,
        logs: MutableList<String>,
        jitter: () -> Long,
        stepOrder: (List<String>) -> List<String> = { it }
    ): NormalTrafficRunner {
        var idCounter = 0
        return NormalTrafficRunner(
            api = api,
            deviceIdProvider = { "device-synthetic-0001" },
            phoneIdProvider = { "phone-synthetic-0001" },
            selfUserIdProvider = { "1001" },
            timezoneOffsetSecondsProvider = { 19800 },
            timezoneNameProvider = { "Asia/Kolkata" },
            batteryLevelProvider = { 73 },
            isChargingProvider = { true },
            isDarkModeProvider = { true },
            hasCameraPermissionProvider = { false },
            nowMillis = { 1700000000000L },
            newRequestId = { "id-synthetic-${idCounter++}" },
            random = Random(1234),
            jitterMillis = jitter,
            delayMillis = { delays.add(it) },
            stepOrder = stepOrder,
            log = { logs.add(it) }
        )
    }

    private fun assertThrows(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }
}

private class FakeNormalTrafficApi(
    private val failures: Map<String, Int> = emptyMap(),
    private val inboxResult: NotesOutcome<InboxTrayResult> = NotesOutcome.Success(
        InboxTrayResult(items = emptyList())
    )
) : NormalTrafficApi {
    val calls = mutableListOf<String>()
    var reelsFields: Map<String, String>? = null
    var timelineFields: Map<String, String>? = null
    var latestUserIdsJson: String? = null
    var latestUuid: String? = null
    var pendingFilters: String? = null
    var newsTimezoneOffset: Int? = null
    var newsTimezoneName: String? = null

    private fun result(op: String): WarmUpHttpResult {
        calls.add(op)
        return WarmUpHttpResult(failures[op] ?: 200)
    }

    override suspend fun reelsTray(fields: Map<String, String>): WarmUpHttpResult {
        reelsFields = fields
        return result("reels_tray")
    }

    override suspend fun feedTimeline(fields: Map<String, String>): WarmUpHttpResult {
        timelineFields = fields
        return result("feed_timeline")
    }

    override suspend fun latestReelMedia(
        userIdsJson: String,
        uuid: String
    ): WarmUpHttpResult {
        latestUserIdsJson = userIdsJson
        latestUuid = uuid
        return result("get_latest_reel_media")
    }

    override suspend fun icebreakers(): WarmUpHttpResult = result("icebreakers")

    override suspend fun pendingRequestsPreview(filters: String): WarmUpHttpResult {
        pendingFilters = filters
        return result("pending_requests_preview")
    }

    override suspend fun inboxTray(): NotesOutcome<InboxTrayResult> {
        calls.add("inbox_tray")
        return inboxResult
    }

    override suspend fun newsInbox(
        timezoneOffsetSeconds: Int,
        timezoneName: String
    ): WarmUpHttpResult {
        newsTimezoneOffset = timezoneOffsetSeconds
        newsTimezoneName = timezoneName
        return result("news_inbox")
    }
}
