package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState

import dev.animeshvarma.aetherion.network.PreWriteActivity
import dev.animeshvarma.aetherion.network.WarmupLog
import dev.animeshvarma.aetherion.network.WarmupLogPolicy
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreWriteActivityOrderTest {

    private class RecordingTransport(private val events: MutableList<String>) :
        NotesGraphQlTransport {
        var calls = 0
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult {
            calls++
            events += "create"
            return NotesGraphQlHttpResult(
                200,
                """
                    {"data":{"xdt_create_inbox_tray_item":{
                      "inbox_tray_item":{"inbox_tray_item_type":"note","inbox_tray_item_id":"item-1",
                        "note_dict":{"note_id":"item-1","text":"synthetic","note_style":0,"audience":0,"author_id":"1001","created_at":1999913600,"expires_at":2000000000}},
                      "success":true,"exception_message":null,"exception_cause":null
                    }}}
                """.trimIndent()
            )
        }
    }

    private class RecordingActivity(
        private val events: MutableList<String>,
        private val lines: List<String>
    ) : PreWriteActivity {
        override suspend fun run(action: String, log: (WarmupLog) -> Unit) {
            events += "activity"
            log(WarmupLog(action, WarmupLogPolicy.triggerLine(action)))
            lines.forEach { log(WarmupLog(action, it)) }
        }
    }

    private fun request(action: String, payload: JsonObject) = PluginActionRequest(
        requestId = "req-1",
        action = action,
        actionType = "WRITE",
        priority = "STANDARD",
        payload = payload
    )

    @Test
    fun approvedCreateRunsActivityBeforeCreateAndLogsIt() = runBlocking {
        val events = mutableListOf<String>()
        val hostLogs = mutableListOf<String>()
        val transport = RecordingTransport(events)
        val notesClient = NotesClient(
            transport = transport,
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient),
            preWriteActivity = RecordingActivity(events, listOf("Checked feed", "Composer ready.")),
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request("notes.create", JsonObject(mapOf("text" to JsonPrimitive("synthetic")))),
            approval = PluginRunApproval(approved = true),
            hostLog = { hostLogs += it },
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").toString().trim('"'))
        assertEquals(listOf("activity", "create"), events)
        assertEquals(
            listOf(
                WarmupLogPolicy.triggerLine("notes.create"),
                "Checked feed",
                "Composer ready."
            ),
            hostLogs
        )
        assertEquals(1, transport.calls)
    }

    @Test
    fun deniedCreateAndReadActionsDoNotRunActivity() = runBlocking {
        val events = mutableListOf<String>()
        val transport = RecordingTransport(events)
        val notesClient = NotesClient(
            transport = transport,
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient),
            preWriteActivity = RecordingActivity(events, listOf("should not run")),
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val denied = dispatcher.handle(
            request("notes.create", JsonObject(mapOf("text" to JsonPrimitive("synthetic")))),
            approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", denied.getValue("status").toString().trim('"'))
        assertTrue(events.isEmpty())
        assertEquals(0, transport.calls)

        val unknown = dispatcher.handle(
            request("profile.get", JsonObject(mapOf("username" to JsonPrimitive("synthetic_user")))),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", unknown.getValue("status").toString().trim('"'))
        assertFalse(events.contains("activity"))
    }
}
