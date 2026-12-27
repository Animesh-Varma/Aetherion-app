package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.network.NativeSteps
import dev.animeshvarma.aetherion.network.WarmupLog
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeStepsDispatcherTest {

    private class NoopTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String, rootField: String, docId: String,
            variablesJson: String, clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(
            200,
            """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""
        )
    }

    private class RecordingSteps : NativeSteps {
        val actions = mutableListOf<String>()
        override suspend fun prepare(action: String, log: (WarmupLog) -> Unit) {
            actions += action
            log(WarmupLog(action, "Prepared $action"))
        }
    }

    private fun dispatcher(steps: NativeSteps): PluginActionDispatcher {
        val client = NotesClient(
            transport = NoopTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        return PluginActionDispatcher(
            handler = NotesActionHandler(client),
            nativeSteps = steps,
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
    }

    private fun parseRequest() = PluginActionRequest(
        requestId = "req-parse",
        action = "notes.parse",
        actionType = "READ",
        priority = "STANDARD",
        payload = JsonObject(mapOf("scope" to JsonPrimitive("inbox_tray")))
    )

    @Test
    fun hostRunsNativeStepsBeforeSdkAction() = runBlocking {
        val steps = RecordingSteps()
        val response = dispatcher(steps).handle(
            parseRequest(),
            permissions = PluginPermissions(actions = listOf("notes.read"))
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("notes.parse"), steps.actions)
    }

    @Test
    fun noStepSkipsNativePreparation() = runBlocking {
        val steps = RecordingSteps()
        val response = dispatcher(steps).handle(
            parseRequest(),
            permissions = PluginPermissions(
                actions = listOf("notes.read"),
                noStep = true
            )
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(emptyList<String>(), steps.actions)
    }

    @Test
    fun warmupLogReceivesNativePreparationWhilePluginLogActionsUseHostLog() = runBlocking {
        val steps = RecordingSteps()
        val pluginLogs = mutableListOf<String>()
        val warmupLogs = mutableListOf<WarmupLog>()
        val response = dispatcher(steps).handle(
            parseRequest(),
            permissions = PluginPermissions(actions = listOf("notes.read")),
            hostLog = { pluginLogs += it },
            warmupLog = { warmupLogs += it }
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("Prepared notes.parse"), warmupLogs.map { it.message })
        assertEquals("notes.parse", warmupLogs.single().action)
        assertEquals(emptyList<String>(), pluginLogs)

        val logRequest = PluginActionRequest(
            requestId = "req-log",
            action = "misc.log_info",
            actionType = "READ",
            priority = "STANDARD",
            payload = JsonObject(mapOf("message" to JsonPrimitive("Plugin says hello")))
        )
        val logResponse = dispatcher(steps).handle(
            logRequest,
            permissions = PluginPermissions(actions = listOf("notes.read")),
            hostLog = { pluginLogs += it },
            warmupLog = { warmupLogs += it }
        )
        assertEquals("SUCCESS", logResponse.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("Plugin says hello"), pluginLogs)
        assertEquals(listOf("Prepared notes.parse"), warmupLogs.map { it.message })
        assertEquals("notes.parse", warmupLogs.single().action)
    }
}
