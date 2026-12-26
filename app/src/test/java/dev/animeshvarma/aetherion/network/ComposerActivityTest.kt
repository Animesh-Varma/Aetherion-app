package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.notes.NotesApi
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import dev.animeshvarma.aetherion.notes.NotesOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerActivityTest {

    private class FakeComposerApi(
        private val outcomes: Map<String, NotesOutcome<Boolean>> = emptyMap(),
        private val failing: Set<String> = emptySet()
    ) : ComposerActivityApi {
        val calls = mutableListOf<String>()

        private fun call(name: String): NotesOutcome<Boolean> {
            calls += name
            if (name in failing) throw IllegalStateException("synthetic failure")
            return outcomes[name] ?: NotesOutcome.Success(true)
        }

        override suspend fun listeningNow(): NotesOutcome<Boolean> = call("listening")
        override suspend fun spotifyAccountLinking(): NotesOutcome<Boolean> = call("spotify")
        override suspend fun preloadMusicShelf(): NotesOutcome<Boolean> = call("music_shelf")
        override suspend fun madridViewer(): NotesOutcome<Boolean> = call("madrid")
        override suspend fun profileInfo(): NotesOutcome<Boolean> = call("profile")
        override suspend fun audioSearchFilters(): NotesOutcome<Boolean> = call("filters")
    }

    @Test
    fun composerActivityRunsCapturedOrderAndLogsEveryStep() = runBlocking {
        val api = FakeComposerApi()
        val logs = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val activity = ComposerActivity(
            api = api,
            delayMillis = { delays += it },
            jitterMillis = { 150L },
            diagnosticLog = {}
        )
        activity.run { logs += it }
        assertEquals(
            listOf("listening", "spotify", "music_shelf", "madrid", "profile", "filters"),
            api.calls
        )
        assertEquals(
            listOf(
                "Checked listening activity",
                "Checked linked music account",
                "Loaded music shelf",
                "Refreshed composer details",
                "Refreshed profile details",
                "Loaded music filters",
                "Composer ready."
            ),
            logs
        )
        assertEquals(6, delays.size)
        assertTrue(delays.all { it == 150L })
    }

    @Test
    fun composerActivityIsBestEffortAndMarksUnavailableSteps() = runBlocking {
        val api = FakeComposerApi(
            outcomes = mapOf("listening" to NotesOutcome.Failure(NotesErrorMapper.rateLimited())),
            failing = setOf("spotify")
        )
        val logs = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val activity = ComposerActivity(
            api = api,
            delayMillis = { delays += it },
            jitterMillis = { 150L },
            diagnosticLog = {}
        )
        activity.run { logs += it }
        assertEquals(6, api.calls.size)
        assertEquals("Checked listening activity (unavailable)", logs[0])
        assertEquals("Checked linked music account (unavailable)", logs[1])
        assertEquals("Loaded music shelf", logs[2])
        assertEquals("Composer ready.", logs.last())
        assertEquals(4, delays.size)
    }

    @Test
    fun notesClientComposerHelpersUseCapturedOperations() = runBlocking {
        val calls = mutableListOf<Triple<String, String, String>>()
        val transport = object : NotesGraphQlTransport {
            override suspend fun post(
                friendlyName: String,
                rootField: String,
                docId: String,
                variablesJson: String,
                clientEndpoint: String?
            ): NotesGraphQlHttpResult {
                calls += Triple(friendlyName, rootField, docId)
                return NotesGraphQlHttpResult(200, """{"data":{}}""")
            }
        }
        val client = NotesClient(
            transport = transport,
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        assertTrue(client.readListeningNow() is NotesOutcome.Success)
        assertTrue(client.readSpotifyAccountLinking() is NotesOutcome.Success)
        assertTrue(client.readAudioSearchFilters() is NotesOutcome.Success)
        assertTrue(client.refreshMadridViewer() is NotesOutcome.Success)
        assertEquals(
            listOf(
                Triple(
                    NotesApi.Operations.LISTENING_NOW,
                    NotesApi.RootFields.LISTENING_NOW,
                    NotesApi.DocIds.LISTENING_NOW
                ),
                Triple(
                    NotesApi.Operations.SPOTIFY_ACCOUNT_LINKING,
                    NotesApi.RootFields.SPOTIFY_ACCOUNT_LINKING,
                    NotesApi.DocIds.SPOTIFY_ACCOUNT_LINKING
                ),
                Triple(
                    NotesApi.Operations.AUDIO_SEARCH_FILTERS,
                    NotesApi.RootFields.AUDIO_SEARCH_FILTERS,
                    NotesApi.DocIds.AUDIO_SEARCH_FILTERS
                ),
                Triple(
                    NotesApi.Operations.MADRID_VIEWER_FIELDS,
                    NotesApi.RootFields.MADRID_VIEWER_FIELDS,
                    NotesApi.DocIds.MADRID_VIEWER_FIELDS
                )
            ),
            calls
        )
    }
}
