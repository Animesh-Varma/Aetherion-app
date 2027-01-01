package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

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

    @Test
    fun nativeStepsVaryOrderAndTimingBetweenConsecutiveRunsWithinBounds() = runBlocking {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val stepRunner = NativeStepRunner(
            preWriteActivity = FakeActivity(calls),
            api = FakeApi(calls),
            delayMillis = { delays += it },
            random = Random(11),
            diagnosticLog = {}
        )
        val musicOrders = mutableListOf<List<String>>()
        repeat(4) {
            val beforeCalls = calls.size
            val beforeDelays = delays.size
            stepRunner.prepare("notes.find_music") {}
            val runCalls = calls.drop(beforeCalls)
            val runDelays = delays.drop(beforeDelays)
            assertEquals(setOf("listening", "shelf", "filters"), runCalls.toSet())
            assertEquals(3, runCalls.size)
            assertEquals(3, runDelays.size)
            assertTrue(runDelays.all { it in 150L..1400L })
            if (musicOrders.isNotEmpty()) {
                assertTrue("consecutive music warm-ups should differ in order", musicOrders.last() != runCalls)
            }
            musicOrders += runCalls
        }
        assertTrue(musicOrders.toSet().size > 1)
        assertTrue(delays.toSet().size > 1)

        val profileOrders = mutableListOf<List<String>>()
        repeat(4) {
            val beforeCalls = calls.size
            stepRunner.prepare("profile.get") {}
            val runCalls = calls.drop(beforeCalls)
            assertEquals(setOf("profile", "viewer"), runCalls.toSet())
            assertEquals(2, runCalls.size)
            if (profileOrders.isNotEmpty()) {
                assertTrue("consecutive profile warm-ups should differ in order", profileOrders.last() != runCalls)
            }
            profileOrders += runCalls
        }
        assertTrue(profileOrders.toSet().size == 2)
    }
}
