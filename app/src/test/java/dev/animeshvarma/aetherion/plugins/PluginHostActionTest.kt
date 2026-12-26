package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState

import dev.animeshvarma.aetherion.network.ExternalJsonClient
import dev.animeshvarma.aetherion.network.ExternalJsonHttpResponse
import dev.animeshvarma.aetherion.network.ExternalJsonTransport
import dev.animeshvarma.aetherion.network.ExternalTextClient
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.NotesPickerTransport
import dev.animeshvarma.aetherion.notes.PickerHttpResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHostActionTest {

    private class FakeNotesTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(200, "{}")
    }

    private class FakePickerTransport(private val searchBody: String) : NotesPickerTransport {
        override suspend fun musicBrowser(uuid: String, browseSessionId: String) =
            PickerHttpResponse(500, "")
        override suspend fun musicSearchV2(
            product: String,
            uuid: String,
            browseSessionId: String,
            query: String,
            searchSessionId: String
        ) = PickerHttpResponse(200, searchBody)
        override suspend fun placeSearch(variablesJson: String) = PickerHttpResponse(500, "")
        override suspend fun gifSearch(requestSurface: String, query: String, mediaTypes: String) =
            PickerHttpResponse(500, "")
        override suspend fun closeFriendsMembers(
            isListCreation: String,
            paginationEnabled: String,
            pageSize: String
        ) = PickerHttpResponse(500, "")
    }

    private fun request(action: String, payload: Map<String, String>) =
        PluginActionRequest(
            requestId = "req-1",
            action = action,
            actionType = "WRITE",
            priority = "STANDARD",
            payload = JsonObject(payload.mapValues { JsonPrimitive(it.value) })
        )

    private fun notesClient() = NotesClient(
        transport = FakeNotesTransport(),
        selfUserIdProvider = { "1001" },
        selfUsernameProvider = { "synthetic_user" }
    )

    @Test
    fun findMusicReturnsFirstTrackAsMusicPayload() = runBlocking {
        val body = """
            {
              "alacorn_session_id": "alacorn-synthetic",
              "items": [{
                "track": {
                  "audio_asset_id": "asset-1",
                  "audio_cluster_id": "cluster-1",
                  "title": "Synthetic Song",
                  "display_artist": "Synthetic Artist",
                  "highlight_start_times_in_ms": [1500]
                }
              }]
            }
        """.trimIndent()
        val picker = NotesPickerClient(
            transport = FakePickerTransport(body),
            deviceIdProvider = { "device-synthetic" },
            newBrowseSessionId = { "browse-synthetic" },
            newSearchSessionId = { "search-synthetic" }
        )
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient()),
            notesPickerClient = picker,
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(request("notes.find_music", mapOf("query" to "Synthetic Song")),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        val music = response.getValue("data").jsonObject.getValue("music").jsonObject
        assertEquals("asset-1", music.getValue("audio_asset_id").jsonPrimitive.content)
        assertEquals("cluster-1", music.getValue("audio_cluster_id").jsonPrimitive.content)
        assertEquals("Synthetic Song", music.getValue("title").jsonPrimitive.content)
        assertEquals("1500", music.getValue("start_time").jsonPrimitive.content)
    }

    @Test
    fun findMusicRejectsBlankAndNoMatch() = runBlocking {
        val emptyBody = """{"alacorn_session_id":"alacorn","items":[]}"""
        val picker = NotesPickerClient(
            transport = FakePickerTransport(emptyBody),
            deviceIdProvider = { "device-synthetic" },
            newBrowseSessionId = { "browse-synthetic" },
            newSearchSessionId = { "search-synthetic" }
        )
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient()),
            notesPickerClient = picker,
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val blank = dispatcher.handle(request("notes.find_music", mapOf("query" to "   ")),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", blank.getValue("status").jsonPrimitive.content)
        assertFalse(blank.getValue("error_message").jsonPrimitive.content.contains("Synthetic"))
    }

    @Test
    fun netGetJsonUsesAllowlistedClientWithoutLoggingUrl() = runBlocking {
        val urls = mutableListOf<String>()
        val transport = object : ExternalJsonTransport {
            override suspend fun get(url: String): ExternalJsonHttpResponse {
                urls += url
                return ExternalJsonHttpResponse(200, """{"recenttracks":{"track":[]}}""")
            }
        }
        val logs = mutableListOf<String>()
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient()),
            externalJsonClient = ExternalJsonClient(transport),
            logSink = { logs += it },
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request(
                "net.get_json",
                mapOf("url" to "https://ws.audioscrobbler.com/2.0/?method=ping&api_key=synthetic-secret")
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertTrue(response.getValue("data").jsonObject.containsKey("json"))
        assertEquals(1, urls.size)
        assertTrue(logs.isEmpty())
        assertFalse(response.toString().contains("synthetic-secret"))
        assertFalse(logs.toString().contains("synthetic-secret"))

        val blocked = dispatcher.handle(
            request("net.get_json", mapOf("url" to "https://example.com/steal")),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", blocked.getValue("status").jsonPrimitive.content)
        assertEquals(1, urls.size)
    }

    @Test
    fun netGetTextUsesAllowlistedTextClientWithoutLoggingUrl() = runBlocking {
        val urls = mutableListOf<String>()
        val transport = object : ExternalJsonTransport {
            override suspend fun get(url: String): ExternalJsonHttpResponse {
                urls += url
                return ExternalJsonHttpResponse(200, "<rss><channel/></rss>")
            }
        }
        val logs = mutableListOf<String>()
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(notesClient()),
            externalTextClient = ExternalTextClient(transport),
            logSink = { logs += it },
            foregroundState = AppForegroundState(initial = true)
        )
        val textPermissions = PluginPermissions(networkDomains = listOf("lfm.xiffy.nl"))
        val response = dispatcher.handle(
            request("net.get_text", mapOf("url" to "https://lfm.xiffy.nl/synthetic_user")),
            permissions = textPermissions
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals("<rss><channel/></rss>", response.getValue("data").jsonObject.getValue("text").jsonPrimitive.content)
        assertEquals(1, urls.size)
        assertTrue(logs.isEmpty())

        val blocked = dispatcher.handle(
            request("net.get_text", mapOf("url" to "https://example.com/steal")),
            permissions = textPermissions
        )
        assertEquals("FAILED", blocked.getValue("status").jsonPrimitive.content)
        assertEquals(1, urls.size)
    }
}
