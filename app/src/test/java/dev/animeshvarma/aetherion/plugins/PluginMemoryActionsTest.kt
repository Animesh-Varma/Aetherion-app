package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginMemoryActionsTest {

    private class MemoryStore : PluginKeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
        override fun allKeys(): Set<String> = values.keys.toSet()
    }

    private class NoopTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String, rootField: String, docId: String,
            variablesJson: String, clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(200, "{}")
    }

    private fun dispatcher(foreground: Boolean = true): PluginActionDispatcher {
        val client = NotesClient(
            transport = NoopTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val persistence = PluginPersistenceStore(MemoryStore())
        return PluginActionDispatcher(
            handler = NotesActionHandler(client),
            logSink = {},
            foregroundState = AppForegroundState(initial = foreground),
            persistenceStore = persistence
        )
    }

    private fun request(action: String, payload: Map<String, kotlinx.serialization.json.JsonElement>) =
        PluginActionRequest(
            requestId = "req-memory",
            action = action,
            actionType = "WRITE",
            priority = "STANDARD",
            payload = JsonObject(payload)
        )

    @Test
    fun savesAndRetrievesPluginScopedMemoryUnderStorageScope() = runBlocking {
        val dispatcher = dispatcher()
        val storagePermissions = PluginPermissions(storage = true)
        val save = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_SAVE,
                mapOf(
                    "key" to JsonPrimitive("last_listened_at_ms"),
                    "value" to JsonPrimitive(1700000000000L)
                )
            ),
            permissions = storagePermissions,
            pluginId = "euterpe"
        )
        assertEquals("SUCCESS", save.getValue("status").jsonPrimitive.content)
        assertTrue(save.getValue("data").jsonObject.getValue("saved").jsonPrimitive.booleanOrNull == true)

        val retrieve = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_RETRIEVE,
                mapOf("key" to JsonPrimitive("last_listened_at_ms"))
            ),
            permissions = storagePermissions,
            pluginId = "euterpe"
        )
        assertEquals("SUCCESS", retrieve.getValue("status").jsonPrimitive.content)
        val data = retrieve.getValue("data").jsonObject
        assertTrue(data.getValue("found").jsonPrimitive.booleanOrNull == true)
        assertEquals("1700000000000", data.getValue("value").jsonPrimitive.content)

        val otherPlugin = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_RETRIEVE,
                mapOf("key" to JsonPrimitive("last_listened_at_ms"))
            ),
            permissions = storagePermissions,
            pluginId = "other_plugin"
        ).getValue("data").jsonObject
        assertTrue(otherPlugin.getValue("found").jsonPrimitive.booleanOrNull == false)
    }

    @Test
    fun memoryRequiresStorageScopePluginIdAndValidKey() = runBlocking {
        val dispatcher = dispatcher()
        val noStorage = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_RETRIEVE,
                mapOf("key" to JsonPrimitive("k"))
            ),
            permissions = PluginPermissions(storage = false),
            pluginId = "euterpe"
        )
        assertEquals("FAILED", noStorage.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            noStorage.getValue("error_message").jsonPrimitive.content
        )

        val noPluginId = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_SAVE,
                mapOf("key" to JsonPrimitive("k"), "value" to JsonPrimitive("v"))
            ),
            permissions = PluginPermissions(storage = true)
        )
        assertEquals("FAILED", noPluginId.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.MEMORY_UNAVAILABLE_MESSAGE,
            noPluginId.getValue("error_message").jsonPrimitive.content
        )

        val badKey = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_SAVE,
                mapOf("key" to JsonPrimitive("bad key"), "value" to JsonPrimitive("v"))
            ),
            permissions = PluginPermissions(storage = true),
            pluginId = "euterpe"
        )
        assertEquals("FAILED", badKey.getValue("status").jsonPrimitive.content)
        assertTrue(badKey.getValue("error_message").jsonPrimitive.content.contains("Invalid memory key"))
    }

    @Test
    fun foregroundOnlyPluginCannotUseMemoryInBackground() = runBlocking {
        val dispatcher = dispatcher(foreground = false)
        val response = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_MEMORY_SAVE,
                mapOf("key" to JsonPrimitive("k"), "value" to JsonPrimitive("v"))
            ),
            permissions = PluginPermissions(storage = true, backgroundWork = false),
            pluginId = "euterpe"
        )
        assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.FOREGROUND_ONLY_MESSAGE,
            response.getValue("error_message").jsonPrimitive.content
        )
    }
}
