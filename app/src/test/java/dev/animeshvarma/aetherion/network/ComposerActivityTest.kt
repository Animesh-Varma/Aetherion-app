package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesApi
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesErrorMapper
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import dev.animeshvarma.aetherion.notes.NotesOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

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

    private val stepForCall = mapOf(
        "listening" to "Checked listening activity",
        "spotify" to "Checked linked music account",
        "music_shelf" to "Loaded music shelf",
        "madrid" to "Refreshed composer details",
        "profile" to "Refreshed profile details",
        "filters" to "Loaded music filters"
    )

    @Test
    fun composerActivityVariesOptionalStepsButAlwaysRunsCapturedCore() = runBlocking {
        val orders = mutableSetOf<List<String>>()
        for (seed in 0..12) {
            val api = FakeComposerApi()
            val logs = mutableListOf<String>()
            val delays = mutableListOf<Long>()
            val activity = ComposerActivity(
                api = api,
                delayMillis = { delays += it },
                jitterMillis = { 250L },
                random = Random(seed),
                diagnosticLog = {}
            )
            activity.run(NotesActionRegistry.CREATE) { logs += it.message }
            assertEquals(listOf("listening", "spotify", "music_shelf"), api.calls.take(3))
            assertTrue(api.calls.size in 4..6)
            assertEquals(api.calls.size, delays.size)
            assertTrue(delays.all { it == 250L })
            assertEquals("Composer ready.", logs.last())
            assertEquals(
                listOf(WarmupLogPolicy.triggerLine(NotesActionRegistry.CREATE)) +
                    api.calls.map { stepForCall.getValue(it) } + "Composer ready.",
                logs
            )
            orders += api.calls
        }
        assertTrue("composer activity should vary across runs", orders.size > 1)
    }

    @Test
    fun composerActivityMarksFailedStepsUnavailableAndContinues() = runBlocking {
        val api = FakeComposerApi(
            outcomes = mapOf("listening" to NotesOutcome.Failure(NotesErrorMapper.rateLimited())),
            failing = setOf("spotify")
        )
        val logs = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val activity = ComposerActivity(
            api = api,
            delayMillis = { delays += it },
            jitterMillis = { 300L },
            random = Random(0),
            diagnosticLog = {}
        )
        activity.run(NotesActionRegistry.CREATE) { logs += it.message }
        assertEquals(WarmupLogPolicy.triggerLine(NotesActionRegistry.CREATE), logs[0])
        assertTrue(logs[1].endsWith("(unavailable)"))
        assertTrue(logs[2].endsWith("(unavailable)"))
        assertFalse(logs[3].endsWith("(unavailable)"))
        assertEquals("Composer ready.", logs.last())
        assertEquals("Loaded music shelf", logs[3])
        assertEquals(api.calls.size - 2, delays.size)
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
