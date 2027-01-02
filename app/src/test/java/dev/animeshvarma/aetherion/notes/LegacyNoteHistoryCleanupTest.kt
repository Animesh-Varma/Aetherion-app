package dev.animeshvarma.aetherion.notes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LegacyNoteHistoryCleanupTest {

    @Test
    fun removesLegacyNoteHistoryAndTemporaryFileButKeepsUnrelatedFiles() {
        val dir = Files.createTempDirectory("legacy-note-history").toFile()
        try {
            val history = File(dir, LegacyNoteHistoryCleanup.FILE_NAME)
            val temp = File(dir, LegacyNoteHistoryCleanup.FILE_NAME + ".tmp")
            val unrelated = File(dir, "keep.json")
            history.writeText("""[{"newText":"legacy note"}]""")
            temp.writeText("[]")
            unrelated.writeText("{}")

            assertTrue(LegacyNoteHistoryCleanup.clear(dir))
            assertFalse(history.exists())
            assertFalse(temp.exists())
            assertTrue(unrelated.isFile)
            assertFalse("second launch is a no-op", LegacyNoteHistoryCleanup.clear(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
