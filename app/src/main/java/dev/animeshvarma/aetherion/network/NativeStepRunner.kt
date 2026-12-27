package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Host-side automatic preparation run before plugin SDK actions (unless the plugin sets no_step). */
interface NativeSteps {
    suspend fun prepare(action: String, log: (WarmupLog) -> Unit)
}

/**
 * Performs the same read-only in-app preparation a native user's flow performs before a surface
 * action, so plugin developers do not have to script those steps themselves.
 */
class NativeStepRunner(
    private val preWriteActivity: PreWriteActivity,
    private val api: ComposerActivityApi,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    private val jitterMillis: () -> Long = { Random.nextLong(180L, 1150L) },
    private val random: Random = Random.Default,
    private val diagnosticLog: (String) -> Unit = { message ->
        LoggingInterceptor.logSanitizedDiagnostic("NATIVE_STEPS", message)
    }
) : NativeSteps {
    private data class Step(
        val label: String,
        val call: suspend () -> NotesOutcome<Boolean>
    )

    override suspend fun prepare(action: String, log: (WarmupLog) -> Unit) {
        when (action) {
            NotesActionRegistry.CREATE -> preWriteActivity.run(action, log)
            "profile.get", "info.get_profile_id" -> {
                runSteps(action, log, profileSteps(), "Profile ready.")
            }
            "notes.parse", NotesActionRegistry.DELETE -> {
                runSteps(action, log, notesReadSteps(), "Notes ready.")
            }
            "notes.find_music" -> {
                runSteps(action, log, musicSteps(), "Music search ready.")
            }
            else -> Unit
        }
    }

    private fun musicSteps(): List<Step> =
        listOf(
            Step("Checked listening activity", api::listeningNow),
            Step("Loaded music shelf", api::preloadMusicShelf),
            Step("Loaded music filters", api::audioSearchFilters)
        ).shuffled(random)

    private fun profileSteps(): List<Step> =
        listOf(
            Step("Refreshed profile details", api::profileInfo),
            Step("Refreshed viewer details", api::madridViewer)
        ).shuffled(random)

    private fun notesReadSteps(): List<Step> =
        listOf(
            Step("Refreshed viewer details", api::madridViewer),
            Step("Refreshed profile details", api::profileInfo)
        ).shuffled(random)

    private suspend fun runSteps(
        action: String,
        log: (WarmupLog) -> Unit,
        steps: List<Step>,
        readyLabel: String
    ) {
        log(WarmupLog(action, WarmupLogPolicy.triggerLine(action)))
        for (step in steps) {
            val outcome = try {
                step.call()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val ok = (outcome as? NotesOutcome.Success)?.value == true
            val line = if (ok) step.label else "${step.label} (unavailable)"
            log(WarmupLog(action, line))
            diagnosticLog("action_step=$line")
            if (ok) {
                delayMillis(jitterMillis().coerceIn(150L, 1400L))
            }
        }
        log(WarmupLog(action, readyLabel))
        diagnosticLog("action_step=$readyLabel")
    }
}
