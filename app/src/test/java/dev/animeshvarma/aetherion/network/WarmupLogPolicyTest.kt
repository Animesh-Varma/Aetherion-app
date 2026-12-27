package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmupLogPolicyTest {

    @Test
    fun triggerLinesExplainSdkActionAndNativePreparation() {
        assertEquals(
            "Triggered by SDK call notes.create — Aetherion warmed up the native composer with read-only steps before running it",
            WarmupLogPolicy.triggerLine(NotesActionRegistry.CREATE)
        )
        assertEquals(
            "Triggered by SDK call profile.get — Aetherion refreshed profile and viewer details.",
            WarmupLogPolicy.triggerLine("profile.get")
        )
        assertEquals(
            "Triggered by SDK call notes.find_music — Aetherion checked listening activity and loaded music shelf/filters.",
            WarmupLogPolicy.triggerLine("notes.find_music")
        )
        assertEquals(
            "Triggered by SDK call notes.delete — Aetherion refreshed notes/viewer details.",
            WarmupLogPolicy.triggerLine(NotesActionRegistry.DELETE)
        )
        assertEquals(
            "Triggered by SDK call info.get_profile_id — Aetherion refreshed profile and viewer details.",
            WarmupLogPolicy.triggerLine("info.get_profile_id")
        )
    }

    @Test
    fun headerNamesTriggerActionOrFallsBack() {
        assertEquals("Aetherion warm up", WarmupLogPolicy.header(null))
        assertEquals("Aetherion warm up", WarmupLogPolicy.header(""))
        assertEquals(
            "Aetherion warm up · for notes.create (SDK call)",
            WarmupLogPolicy.header("notes.create")
        )
        assertTrue(WarmupLogPolicy.header("notes.find_music").contains("notes.find_music"))
    }
}
