package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class VendoredSdkSyncTest {

    @Test
    fun vendoredSdkMatchesRecordedCommitAndDigest() {
        val root = pythonRoot()
        val manifest = File(root, "VENDORED_SDK.txt").readLines()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
            .toMap()
        assertEquals("Animesh-Varma/Aetherion-SDK", manifest["source"])
        assertEquals("a4dbf53", manifest["commit"])

        val allTreeFiles = ((File(root, "aetherion").walkTopDown().toList() +
            File(root, "plugins").walkTopDown().toList()))
            .filter { it.isFile }
            .filterNot { it.path.contains("__pycache__") }
        assertFalse(
            "Vendored SDK tree must not contain bytecode",
            allTreeFiles.any { it.extension == "pyc" }
        )
        assertFalse(
            "Vendored SDK tree must not contain __pycache__",
            (File(root, "aetherion").walkTopDown().toList() +
                File(root, "plugins").walkTopDown().toList())
                .any { it.isDirectory && it.name == "__pycache__" }
        )

        val files = allTreeFiles
            .filter { it.extension == "py" }
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }

        assertEquals(34, files.size)
        assertEquals(files.size.toString(), manifest["files"])
        assertTrue(files.any { it.relativeTo(root).invariantSeparatorsPath == "plugins/profile_viewer.py" })
        assertTrue(files.any { it.relativeTo(root).invariantSeparatorsPath == "plugins/set_note.py" })
        assertTrue(files.any { it.relativeTo(root).invariantSeparatorsPath == "plugins/euterpe.py" })
        assertTrue(files.any { it.relativeTo(root).invariantSeparatorsPath == "aetherion/modules/media.py" })

        val digest = MessageDigest.getInstance("SHA-256")
        for (file in files) {
            val rel = file.relativeTo(root).invariantSeparatorsPath
            digest.update((rel + "\n").encodeToByteArray())
            val fileHash = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }
            digest.update((fileHash + "\n").encodeToByteArray())
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        assertEquals(manifest["digest"], actual)
        assertTrue(actual.length == 64)
    }

    private fun pythonRoot(): File {
        val candidates = listOf(
            File("src/main/python"),
            File("app/src/main/python"),
            File("../app/src/main/python")
        )
        return candidates.firstOrNull {
            File(it, "aetherion").isDirectory && File(it, "VENDORED_SDK.txt").isFile
        } ?: error("Could not locate app/src/main/python for vendored SDK check")
    }
}
