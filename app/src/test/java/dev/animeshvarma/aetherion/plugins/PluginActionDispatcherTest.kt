package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState

import dev.animeshvarma.aetherion.notes.InstagramNotesTransport
import dev.animeshvarma.aetherion.notes.NoteHistoryStore
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginActionDispatcherTest {

    private class RecordedCall(
        val friendlyName: String,
        val rootField: String,
        val docId: String,
        val variablesJson: String,
        val clientEndpoint: String?
    )

    private class FakeNotesTransport(
        private val replies: MutableList<() -> NotesGraphQlHttpResult>
    ) : NotesGraphQlTransport {
        val calls = mutableListOf<RecordedCall>()

        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult {
            calls += RecordedCall(friendlyName, rootField, docId, variablesJson, clientEndpoint)
            return replies.removeAt(0).invoke()
        }
    }

    private fun dispatcherWith(
        transport: FakeNotesTransport,
        noteHistory: NoteHistoryStore? = null,
        logSink: (String) -> Unit = {}
    ): PluginActionDispatcher {
        val client = NotesClient(
            transport = transport,
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        return PluginActionDispatcher(
            handler = NotesActionHandler(client, noteHistory = noteHistory),
            logSink = logSink,
            foregroundState = AppForegroundState(initial = true)
        )
    }

    private fun parseRequest(
        requestId: String,
        action: String,
        actionType: String,
        payload: JsonObject
    ): PluginActionRequest = PluginActionRequest(
        requestId = requestId,
        action = action,
        actionType = actionType,
        priority = "STANDARD",
        payload = payload
    )

    @Test
    fun parseUsesAuthoritativeReadClassificationIgnoringScriptActionType() = runBlocking {
        val transport = FakeNotesTransport(
            mutableListOf(reply(200, """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""))
        )
        val dispatcher = dispatcherWith(transport)
        val response = dispatcher.handle(
            parseRequest(
                requestId = "req-parse",
                action = "notes.parse",
                actionType = "WRITE",
                payload = JsonObject(
                    mapOf(
                        "scope" to JsonPrimitive("profile"),
                        "target_user_id" to JsonPrimitive("1001")
                    )
                )
            ),
            approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("req-parse", response.getValue("request_id").jsonPrimitive.content)
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(0, response.getValue("data").jsonObject.getValue("notes").jsonArray.size)
        assertEquals(1, transport.calls.size)
        assertEquals(
            dev.animeshvarma.aetherion.notes.NotesApi.Operations.INBOX_TRAY_FOR_USER,
            transport.calls.single().friendlyName
        )
    }

    @Test
    fun createRequiresExplicitPerRunApprovalAndIgnoresScriptActionType() = runBlocking {
        val transport = FakeNotesTransport(
            mutableListOf(
                reply(200, createSuccessBody()),
                reply(200, createSuccessBody())
            )
        )
        val dispatcher = dispatcherWith(transport)
        val request = parseRequest(
            requestId = "req-create",
            action = "notes.create",
            actionType = "READ",
            payload = JsonObject(mapOf("text" to JsonPrimitive("synthetic text")))
        )

        val denied = dispatcher.handle(request, approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertTrue(
            denied.getValue("error_message").jsonPrimitive.content.contains("approval")
        )
        assertTrue(transport.calls.isEmpty())

        val deniedExplicit = dispatcher.handle(request, approval = PluginRunApproval(approved = false),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", deniedExplicit.getValue("status").jsonPrimitive.content)
        assertTrue(transport.calls.isEmpty())

        val allowed = dispatcher.handle(request, approval = PluginRunApproval(approved = true),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", allowed.getValue("status").jsonPrimitive.content)
        assertEquals(
            "item-synthetic-1",
            allowed.getValue("data").jsonObject.getValue("note").jsonObject
                .getValue("note_id").jsonPrimitive.content
        )
        assertEquals(1, transport.calls.size)
        assertEquals(
            dev.animeshvarma.aetherion.notes.NotesApi.Operations.CREATE_ITEM,
            transport.calls.single().friendlyName
        )
        val sentVars = PluginJson.json.parseToJsonElement(transport.calls.single().variablesJson)
            .jsonObject
        val params = sentVars.getValue("request").jsonObject
            .getValue("additional_params").jsonObject
            .getValue("note_create_params").jsonObject
        assertEquals("synthetic text", params.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun successfulPluginNoteCreateRecordsSanitizedHistoryWithActor() = runBlocking {
        val dir = Files.createTempDirectory("note-history-dispatch").toFile()
        val store = NoteHistoryStore(File(dir, "note_history.json"))
        val transport = FakeNotesTransport(
            mutableListOf(
                reply(200, """{"data":{"xdt_create_inbox_tray_item":{"inbox_tray_item":{"inbox_tray_item_type":"note","inbox_tray_item_id":"item-synthetic-1","note_dict":{"note_id":"item-synthetic-1","text":"fresh note text","note_style":0,"audience":0,"author_id":"1001","created_at":1999913600,"expires_at":2000000000,"note_response_info":{"music_note_response_info":null}},"is_sparse_item":false},"inbox_tray_metadata":null,"success":true,"exception_message":null,"exception_cause":null}}}""")
            )
        )
        val dispatcher = dispatcherWith(transport, noteHistory = store)
        val request = parseRequest(
            requestId = "req-history",
            action = "notes.create",
            actionType = "WRITE",
            payload = JsonObject(mapOf("text" to JsonPrimitive("fresh note text")))
        )
        val failed = dispatcher.handle(request, approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", failed.getValue("status").jsonPrimitive.content)
        assertEquals(0, store.load().size)

        val allowed = dispatcher.handle(request, approval = PluginRunApproval(approved = true),
            permissions = ALL_TEST_PERMISSIONS, pluginId = "euterpe"
        )
        assertEquals("SUCCESS", allowed.getValue("status").jsonPrimitive.content)
        val entries = store.load()
        assertEquals(1, entries.size)
        assertEquals("notes.create", entries.single().action)
        assertEquals("euterpe", entries.single().plugin)
        assertEquals("fresh note text", entries.single().newText)
        assertEquals(0, entries.single().noteStyle)
        assertFalse(entries.single().hasMusic)
        assertFalse(entries.single().hasGif)
        assertTrue(entries.single().timestamp > 0L)
        dir.deleteRecursively()
        Unit
    }

    @Test
    fun deleteRequiresApprovalAndMapsSuccessAndFailure() = runBlocking {
        val transport = FakeNotesTransport(
            mutableListOf(
                reply(200, profileWithOwnNoteBody()),
                reply(200, """{"data":{"xdt_delete_inbox_tray_item":null}}"""),
                reply(200, emptyProfileBody()),
                reply(429, "")
            )
        )
        val dispatcher = dispatcherWith(transport)
        val deleteRequest = parseRequest(
            requestId = "req-delete",
            action = "notes.delete",
            actionType = "READ",
            payload = JsonObject(mapOf("note_id" to JsonPrimitive("item-synthetic-1")))
        )
        val denied = dispatcher.handle(deleteRequest, approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertTrue(transport.calls.isEmpty())

        val deleted = dispatcher.handle(deleteRequest, approval = PluginRunApproval(approved = true),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", deleted.getValue("status").jsonPrimitive.content)
        assertTrue(
            deleted.getValue("data").jsonObject.getValue("deleted_item_id")
                .jsonPrimitive.content.isNotBlank()
        )
        assertEquals(3, transport.calls.size)

        val parseRequest = parseRequest(
            requestId = "req-rate",
            action = "notes.parse",
            actionType = "READ",
            payload = JsonObject(mapOf("scope" to JsonPrimitive("inbox_tray")))
        )
        val rateLimited = dispatcher.handle(parseRequest,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", rateLimited.getValue("status").jsonPrimitive.content)
        assertTrue(
            rateLimited.getValue("error_message").jsonPrimitive.content.contains("rate-limited")
        )
        assertEquals(4, transport.calls.size)
    }

    @Test
    fun logActionsAreAcknowledgedLocallyWithSanitizedText() = runBlocking {
        val transport = FakeNotesTransport(mutableListOf())
        val sinkLines = mutableListOf<String>()
        val hostLines = mutableListOf<String>()
        val dispatcher = dispatcherWith(transport) { line -> sinkLines += line }
        val request = parseRequest(
            requestId = "req-log",
            action = "misc.log_info",
            actionType = "WRITE",
            payload = JsonObject(
                mapOf(
                    "message" to JsonPrimitive(
                        "note_id=12345678901234567 Bearer IGT:2:syntheticSecretToken1234567890 done"
                    )
                )
            )
        )
        val response = dispatcher.handle(request, hostLog = { line -> hostLines += line },
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(1, sinkLines.size)
        assertEquals(1, hostLines.size)
        val line = sinkLines.single()
        assertFalse(line.contains("12345678901234567"))
        assertFalse(line.contains("syntheticSecretToken"))
        assertTrue(line.contains("note_id=<redacted>"))
        assertTrue(transport.calls.isEmpty())

        val errorResponse = dispatcher.handle(
            parseRequest(
                "req-log-error",
                "misc.log_error",
                "WRITE",
                JsonObject(mapOf("message" to JsonPrimitive("short error status")))
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", errorResponse.getValue("status").jsonPrimitive.content)
        assertEquals(2, sinkLines.size)
        assertTrue(sinkLines.last().contains("short error status"))
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun unknownActionFailsSanitizedWithoutTransportOrPayloadLeak() = runBlocking {
        val transport = FakeNotesTransport(mutableListOf())
        val sinkLines = mutableListOf<String>()
        val dispatcher = dispatcherWith(transport) { line -> sinkLines += line }
        val response = dispatcher.handle(
            parseRequest(
                requestId = "req-unknown",
                action = "notes.unsupported_mutation",
                actionType = "WRITE",
                payload = JsonObject(
                    mapOf(
                        "note_id" to JsonPrimitive("12345678901234567"),
                        "secret" to JsonPrimitive("Bearer IGT:2:syntheticSecretTokenABCDEFGH123456")
                    )
                )
            ),
            approval = PluginRunApproval(approved = true),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.UNSUPPORTED_ACTION_MESSAGE,
            response.getValue("error_message").jsonPrimitive.content
        )
        assertFalse(response.toString().contains("syntheticSecretToken"))
        assertFalse(response.toString().contains("12345678901234567"))
        assertTrue(transport.calls.isEmpty())
        assertTrue(sinkLines.isEmpty())
    }

    @Test
    fun handlerFailureMapsSanitizedFixedErrorAndDoesNotRetry() = runBlocking {
        val transport = FakeNotesTransport(
            mutableListOf(
                reply(200, """{"message":"challenge_required"}""")
            )
        )
        val dispatcher = dispatcherWith(transport)
        val response = dispatcher.handle(
            parseRequest(
                "req-checkpoint",
                "notes.parse",
                "READ",
                JsonObject(mapOf("scope" to JsonPrimitive("inbox_tray")))
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
        assertTrue(
            response.getValue("error_message").jsonPrimitive.content.contains("checkpoint")
        )
        assertEquals(1, transport.calls.size)
        assertEquals(JsonPrimitive(true).booleanOrNull, true)
    }

    private fun reply(code: Int, body: String): () -> NotesGraphQlHttpResult =
        { NotesGraphQlHttpResult(code, body) }

    private fun profileWithOwnNoteBody(): String = """
        {
          "data": {
            "xdt_get_inbox_tray_items": {
              "inbox_tray_items": [
                {
                  "inbox_tray_item_type": "note",
                  "inbox_tray_item_id": "item-synthetic-1",
                  "note_dict": {
                    "note_id": "item-synthetic-1",
                    "text": "synthetic text",
                    "author_id": "1001"
                  },
                  "is_sparse_item": false
                }
              ],
              "inbox_tray_metadata": null
            }
          }
        }
    """.trimIndent()

    private fun emptyProfileBody(): String =
        """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""

    private fun createSuccessBody(): String = """
        {
          "data": {
            "xdt_create_inbox_tray_item": {
              "inbox_tray_item": {
                "inbox_tray_item_type": "note",
                "inbox_tray_item_id": "item-synthetic-1",
                "note_dict": {
                  "note_id": "item-synthetic-1",
                  "text": "synthetic text",
                  "note_style": 0,
                  "audience": 0,
                  "author_id": "1001",
                  "created_at": 1999913600,
                  "expires_at": 2000000000,
                  "note_response_info": {"music_note_response_info": null}
                },
                "is_sparse_item": false
              },
              "inbox_tray_metadata": null,
              "success": true,
              "exception_message": null,
              "exception_cause": null
            }
          }
        }
    """.trimIndent()
}
