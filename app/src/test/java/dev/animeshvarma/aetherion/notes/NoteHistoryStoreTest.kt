package dev.animeshvarma.aetherion.notes

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteHistoryStoreTest {
    @Test
    fun recordsBoundedSanitizedHistoryWithPreviousTextAndReloads() {
        val dir = Files.createTempDirectory("note-history-test").toFile()
        val file = File(dir, "note_history.json")
        var now = 1000L
        val store = NoteHistoryStore(file, clock = { now }, maxEntries = 3)
        val first = store.record(
            NoteHistoryEntry(
                action = "notes.create",
                plugin = "euterpe",
                newText = "First note",
                noteStyle = 0,
                audience = 0,
                hasMusic = true
            )
        )
        assertNull(first.previousText)
        assertEquals(1000L, first.timestamp)
        now = 2000L
        val second = store.record(
            NoteHistoryEntry(
                action = "notes.create",
                plugin = "euterpe",
                newText = "Second note"
            )
        )
        assertEquals("First note", second.previousText)
        store.record(NoteHistoryEntry(action = "notes.create", plugin = "euterpe", newText = "Third note"))
        store.record(NoteHistoryEntry(action = "notes.create", plugin = "set_note", newText = "Fourth note"))
        val reloaded = NoteHistoryStore(file).load()
        assertEquals(3, reloaded.size)
        assertEquals(listOf("Second note", "Third note", "Fourth note"), reloaded.map { it.newText })
        assertEquals("Third note", reloaded.last().previousText)
        val exported = NoteHistoryStore(file).exportJson()
        assertTrue(exported.contains("Fourth note"))
        assertFalse(exported.contains("password", ignoreCase = true))
        assertFalse(exported.contains("token", ignoreCase = true))
        dir.deleteRecursively()
    }
}
