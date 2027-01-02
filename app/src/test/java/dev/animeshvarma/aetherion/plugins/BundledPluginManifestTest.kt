package dev.animeshvarma.aetherion.plugins

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledPluginManifestTest {

    @Test
    fun appShipsNoIncludedPluginsInV001() {
        val raw = File("src/main/assets/plugins_manifest.json").readText()
        val manifest = PluginJson.parseManifestFile(raw)
        assertEquals(1, manifest.version)
        assertTrue("no app-owned plugins ship in v0.0.1", manifest.plugins.isEmpty())
        val pluginsDir = File("src/main/python/plugins")
        val bundledPython = pluginsDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "py" && it.name != "__init__.py" }
        assertTrue("no bundled plugin Python files in app", bundledPython.isEmpty())
    }

    @Test
    fun allThreeV001PluginsAreAvailableFromTheHubSnapshotOnly() {
        val snapshot = HubSnapshotPolicy.parseSnapshot(
            File("src/main/assets/hub_snapshot.json").readText()
        )!!
        assertEquals(listOf("profile_viewer", "set_note", "euterpe"), snapshot.plugins.map { it.id })
        for (entry in snapshot.plugins) {
            assertTrue("hub source", entry.manifest.source == "hub")
            assertTrue("reviewed manifest", entry.manifest.hubReviewed)
            assertEquals("custom.${entry.id}", entry.manifest.module)
            assertEquals(
                if (entry.id == "euterpe") "1.0.0" else "0.0.1",
                entry.manifest.version
            )
            assertEquals("animesh_varma@protonmail.com", entry.manifest.developerEmail)
            assertTrue("README present", entry.readme.isNotBlank())
        }
        val raw = File("src/main/assets/hub_snapshot.json").readText()
        assertFalse("snapshot never contains plugin code", raw.contains("PLUGIN_PERMISSIONS"))
    }
}
