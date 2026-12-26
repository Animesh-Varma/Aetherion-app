package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubBundlePolicyTest {

    private fun manifest(
        id: String = "hub_tool",
        module: String = "custom.hub_tool",
        bytes: ByteArray = "print('ok')\n".toByteArray(),
        hash: String = HubSnapshotPolicy.sha256(bytes),
        source: String = "hub",
        reviewed: Boolean = true
    ): Pair<PluginManifest, ByteArray> = PluginManifest(
        id = id,
        module = module,
        title = "Hub Tool",
        version = "0.0.1",
        publisher = "Animesh Varma",
        source = source,
        hubReviewed = reviewed,
        hash = hash
    ) to bytes

    @Test
    fun bundleValidationRequiresHubCustomManifestSizeAndExactHash() {
        val (good, bytes) = manifest()
        assertNull(HubSnapshotPolicy.validateBundle(good, bytes))
        assertNotNull(HubSnapshotPolicy.validateBundle(good.copy(hash = "0".repeat(64)), bytes))
        assertNotNull(HubSnapshotPolicy.validateBundle(good.copy(source = "included"), bytes))
        assertNotNull(HubSnapshotPolicy.validateBundle(good.copy(hubReviewed = false), bytes))
        assertNotNull(HubSnapshotPolicy.validateBundle(good.copy(module = "plugins.hub_tool"), bytes))
        assertNotNull(HubSnapshotPolicy.validateBundle(good, ByteArray(0)))
        assertNotNull(HubSnapshotPolicy.validateBundle(good, ByteArray(PluginFiles.MAX_PLUGIN_BYTES + 1)))
    }

    @Test
    fun bundlePathUsesSinglePluginFolderAndRejectsTraversal() {
        assertEquals("plugins/euterpe/euterpe.py", HubSnapshotPolicy.bundlePath("euterpe"))
        assertEquals("plugins/set_note/set_note.py", HubSnapshotPolicy.bundlePath("set_note"))
        assertNull(HubSnapshotPolicy.bundlePath("../secrets"))
        assertNull(HubSnapshotPolicy.bundlePath("euterpe/../../x"))
        assertNull(HubSnapshotPolicy.bundlePath("euterpe.py"))
        assertTrue(HubSnapshotPolicy.safePluginFolder("profile_viewer"))
    }

    @Test
    fun metadataSyncPathsNeverAcceptBundleCodeFiles() {
        assertTrue(HubSnapshotPolicy.safeManifestPath("plugins/euterpe/manifest.json"))
        assertTrue(HubSnapshotPolicy.safeReadmePath("plugins/euterpe/README.md"))
        assertTrue(!HubSnapshotPolicy.safeManifestPath("plugins/euterpe/euterpe.py"))
        assertTrue(!HubSnapshotPolicy.safeReadmePath("plugins/euterpe/euterpe.py"))
        assertTrue(!HubSnapshotPolicy.safeManifestPath("plugins/../euterpe.py"))
    }
}
