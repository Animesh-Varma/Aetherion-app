package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.media.NowPlayingState
import dev.animeshvarma.aetherion.media.NowPlayingTrack
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaNowPlayingActionTest {

    private class NoopTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String, rootField: String, docId: String,
            variablesJson: String, clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(200, "{}")
    }

    private fun dispatcher(state: NowPlayingState): PluginActionDispatcher {
        val client = NotesClient(
            transport = NoopTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        return PluginActionDispatcher(
            handler = NotesActionHandler(client),
            nowPlayingState = state,
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
    }

    private val request = PluginActionRequest(
        requestId = "req-media",
        action = PluginActionDispatcher.ACTION_MEDIA_NOW_PLAYING,
        actionType = "READ",
        priority = "STANDARD",
        payload = JsonObject(emptyMap())
    )

    @Test
    fun returnsCurrentTrackOnlyWithMediaReadScope() = runBlocking {
        val state = NowPlayingState()
        state.update(
            NowPlayingTrack(
                "Synthetic Song",
                "Synthetic Artist",
                "Synthetic Album",
                packageName = "com.example.music",
                appLabel = "Example Music"
            )
        )
        val allowed = dispatcher(state).handle(
            request,
            permissions = PluginPermissions(actions = listOf("media.read"))
        )
        assertEquals("SUCCESS", allowed.getValue("status").jsonPrimitive.content)
        val data = allowed.getValue("data").jsonObject
        assertTrue(data.getValue("playing").jsonPrimitive.content == "true")
        val track = data.getValue("track").jsonObject
        assertEquals("Synthetic Song", track.getValue("title").jsonPrimitive.content)
        assertEquals("Synthetic Artist", track.getValue("artist").jsonPrimitive.content)
        assertEquals("device", track.getValue("source").jsonPrimitive.content)
        assertEquals("com.example.music", track.getValue("package_name").jsonPrimitive.content)
        assertEquals("Example Music", track.getValue("app_label").jsonPrimitive.content)
        assertEquals("com.example.music", data.getValue("package_name").jsonPrimitive.content)
        assertEquals("Example Music", data.getValue("app_label").jsonPrimitive.content)

        val denied = dispatcher(state).handle(
            request,
            permissions = PluginPermissions(actions = listOf("notes.read"))
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
    }

    @Test
    fun returnsNotPlayingWhenNoActiveSession() = runBlocking {
        val response = dispatcher(NowPlayingState()).handle(
            request,
            permissions = PluginPermissions(actions = listOf("media.read"))
        )
        val data = response.getValue("data").jsonObject
        assertFalse(data.getValue("playing").jsonPrimitive.content == "true")
        assertTrue(data.getValue("track").toString() == "null")
        assertTrue(data.getValue("last_played_at_ms").toString() == "null")
    }

    @Test
    fun exposesLastPlayedTimestampWhenPlaybackStops() = runBlocking {
        val state = NowPlayingState()
        state.update(NowPlayingTrack("Synthetic Song", "Synthetic Artist"))
        val playing = dispatcher(state).handle(
            request,
            permissions = PluginPermissions(actions = listOf("media.read"))
        ).getValue("data").jsonObject
        assertTrue(playing.getValue("last_played_at_ms").toString() == "null")

        val before = System.currentTimeMillis()
        state.update(null)
        val after = System.currentTimeMillis()
        val stopped = dispatcher(state).handle(
            request,
            permissions = PluginPermissions(actions = listOf("media.read"))
        ).getValue("data").jsonObject
        val lastPlayed = stopped.getValue("last_played_at_ms").jsonPrimitive.content.toLong()
        assertTrue(lastPlayed in before..after)
        assertEquals("false", stopped.getValue("playing").jsonPrimitive.content)
    }
}
