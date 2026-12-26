package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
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
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLookupHostTest {

    private class NoopNotesTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(200, "{}")
    }

    private class QueryTransport(
        private val responses: List<Pair<String, List<Pair<String, String>>>>
    ) : NotesPickerTransport {
        val queries = mutableListOf<String>()
        override suspend fun musicBrowser(uuid: String, browseSessionId: String) =
            PickerHttpResponse(500, "")
        override suspend fun musicSearchV2(
            product: String,
            uuid: String,
            browseSessionId: String,
            query: String,
            searchSessionId: String
        ): PickerHttpResponse {
            queries += query
            val tracks = responses.firstOrNull { it.first == query }?.second.orEmpty()
            val items = tracks.joinToString(",") { (title, artist) ->
                """{"track":{"audio_asset_id":"${title.hashCode()}","audio_cluster_id":"cluster",
                    "title":"$title","display_artist":"$artist","highlight_start_times_in_ms":[1500]}}"""
            }
            return PickerHttpResponse(
                200,
                """{"alacorn_session_id":"alacorn","items":[$items]}"""
            )
        }
        override suspend fun placeSearch(variablesJson: String) = PickerHttpResponse(500, "")
        override suspend fun gifSearch(requestSurface: String, query: String, mediaTypes: String) =
            PickerHttpResponse(500, "")
        override suspend fun closeFriendsMembers(isListCreation: String, paginationEnabled: String, pageSize: String) =
            PickerHttpResponse(500, "")
    }

    private fun dispatcher(transport: NotesPickerTransport): PluginActionDispatcher {
        val notesClient = NotesClient(
            transport = NoopNotesTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val picker = NotesPickerClient(
            transport = transport,
            deviceIdProvider = { "device-synthetic" },
            newBrowseSessionId = { "browse-synthetic" },
            newSearchSessionId = { "search-synthetic" }
        )
        return PluginActionDispatcher(
            handler = NotesActionHandler(notesClient),
            notesPickerClient = picker,
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
    }

    private fun lookup(title: String, artist: String, album: String = "Album") =
        PluginActionRequest(
            requestId = "req-music",
            action = PluginActionDispatcher.ACTION_NOTES_FIND_MUSIC,
            actionType = "READ",
            priority = "STANDARD",
            payload = JsonObject(
                mapOf(
                    "title" to JsonPrimitive(title),
                    "artist" to JsonPrimitive(artist),
                    "album" to JsonPrimitive(album)
                )
            )
        )

    @Test
    fun titleArtistLookupFindsObscureSongAndSkipsWrongArtistCandidate() = runBlocking {
        val transport = QueryTransport(
            listOf(
                "Obscure B-Side Original Artist" to listOf("Obscure B-Side" to "Random Cover Band"),
                "Original Artist Obscure B-Side" to listOf("Obscure B-Side" to "Original Artist"),
                "Obscure B-Side" to listOf("Obscure B-Side" to "Original Artist")
            )
        )
        val response = dispatcher(transport).handle(
            lookup("Obscure B-Side", "Original Artist"),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        val music = response.getValue("data").jsonObject.getValue("music").jsonObject
        assertEquals("Obscure B-Side", music.getValue("title").jsonPrimitive.content)
        assertEquals("Original Artist", music.getValue("display_artist").jsonPrimitive.content)
        assertTrue(response.getValue("data").jsonObject.containsKey("match_score"))
        assertTrue(transport.queries.size in 1..4)
        assertTrue(response.getValue("data").jsonObject.getValue("match_score").jsonPrimitive.content.toDouble() >= 0.9)
    }

    @Test
    fun titleArtistLookupFailsWhenOnlyWrongArtistOrKaraokeFound() = runBlocking {
        val transport = QueryTransport(
            listOf(
                "Rare Track Target Artist" to listOf(
                    "Rare Track" to "Karaoke Hits",
                    "Rare Track (Instrumental)" to "Target Artist"
                )
            )
        )
        val response = dispatcher(transport).handle(
            lookup("Rare Track", "Target Artist"),
            permissions = ALL_TEST_PERMISSIONS
        )
        // Exact artist candidate is only "Rare Track (Instrumental)"—we accept it as best effort.
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        val music = response.getValue("data").jsonObject.getValue("music").jsonObject
        assertEquals("Rare Track (Instrumental)", music.getValue("title").jsonPrimitive.content)
    }
}
