package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStepRunnerTest {

    private class FakeActivity(private val calls: MutableList<String>) : PreWriteActivity {
        override suspend fun run(action: String, log: (WarmupLog) -> Unit) {
            calls += "composer"
            log(WarmupLog(action, WarmupLogPolicy.triggerLine(action)))
            log(WarmupLog(action, "Composer ready."))
        }
    }

    private class FakeApi(private val calls: MutableList<String>) : ComposerActivityApi {
        override suspend fun listeningNow(): NotesOutcome<Boolean> {
            calls += "listening"; return NotesOutcome.Success(true)
        }
        override suspend fun spotifyAccountLinking(): NotesOutcome<Boolean> {
            calls += "spotify"; return NotesOutcome.Success(true)
        }
        override suspend fun preloadMusicShelf(): NotesOutcome<Boolean> {
            calls += "shelf"; return NotesOutcome.Success(true)
        }
        override suspend fun madridViewer(): NotesOutcome<Boolean> {
            calls += "viewer"; return NotesOutcome.Success(true)
        }
        override suspend fun profileInfo(): NotesOutcome<Boolean> {
            calls += "profile"; return NotesOutcome.Success(true)
        }
        override suspend fun audioSearchFilters(): NotesOutcome<Boolean> {
            calls += "filters"; return NotesOutcome.Success(true)
        }
    }

    private fun runner(calls: MutableList<String>): NativeStepRunner = NativeStepRunner(
        preWriteActivity = FakeActivity(calls),
        api = FakeApi(calls),
        delayMillis = { },
        jitterMillis = { 0L },
        diagnosticLog = {}
    )

    @Test
    fun createUsesComposerActivity() = runBlocking {
        val calls = mutableListOf<String>()
        val logs = mutableListOf<WarmupLog>()
        runner(calls).prepare(NotesActionRegistry.CREATE) { logs += it }
        assertEquals(listOf("composer"), calls)
        assertEquals(
            listOf(
                WarmupLogPolicy.triggerLine(NotesActionRegistry.CREATE),
                "Composer ready."
            ),
            logs.map { it.message }
        )
        assertTrue(logs.all { it.action == NotesActionRegistry.CREATE })
    }

    @Test
    fun findMusicPerformsMusicSurfaceSteps() = runBlocking {
        val calls = mutableListOf<String>()
        val logs = mutableListOf<WarmupLog>()
        runner(calls).prepare("notes.find_music") { logs += it }
        assertEquals(setOf("listening", "shelf", "filters"), calls.toSet())
        assertEquals(3, calls.size)
        assertEquals(WarmupLogPolicy.triggerLine("notes.find_music"), logs.first().message)
        assertEquals("Music search ready.", logs.last().message)
        assertTrue(logs.all { it.action == "notes.find_music" })
    }

    @Test
    fun profileAndNotesReadsPerformSurfaceStepsNotMusicSteps() = runBlocking {
        val calls = mutableListOf<String>()
        val logs = mutableListOf<WarmupLog>()
        runner(calls).prepare("profile.get") { logs += it }
        assertEquals(setOf("profile", "viewer"), calls.toSet())
        assertEquals(WarmupLogPolicy.triggerLine("profile.get"), logs.first().message)
        assertEquals("Profile ready.", logs.last().message)

        val noteCalls = mutableListOf<String>()
        val noteLogs = mutableListOf<WarmupLog>()
        runner(noteCalls).prepare(NotesActionRegistry.DELETE) { noteLogs += it }
        assertEquals(setOf("profile", "viewer"), noteCalls.toSet())
        assertEquals(WarmupLogPolicy.triggerLine(NotesActionRegistry.DELETE), noteLogs.first().message)
        assertEquals("Notes ready.", noteLogs.last().message)
    }

    @Test
    fun externalNetworkActionsHaveNoInstagramSteps() = runBlocking {
        val calls = mutableListOf<String>()
        val logs = mutableListOf<WarmupLog>()
        runner(calls).prepare("net.get_text") { logs += it }
        assertTrue(calls.isEmpty())
        assertTrue(logs.isEmpty())
    }
}
