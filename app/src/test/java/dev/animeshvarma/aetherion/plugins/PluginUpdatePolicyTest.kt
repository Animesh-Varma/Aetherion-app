package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginUpdatePolicyTest {

    private fun descriptor(version: String = "0.0.1", hash: String = "hash-old", source: String = "hub") =
        PluginDescriptor(
            module = "custom.euterpe",
            id = "euterpe",
            title = "Euterpe",
            description = "desc",
            version = version,
            publisher = "Animesh Varma",
            source = source,
            hubReviewed = source == "hub",
            hash = hash
        )

    private fun manifest(version: String = "0.0.1", hash: String = "hash-new") = PluginManifest(
        id = "euterpe",
        module = "custom.euterpe",
        title = "Euterpe",
        version = version,
        publisher = "Animesh Varma",
        source = "hub",
        hubReviewed = true,
        hash = hash
    )

    private fun entry(manifest: PluginManifest) = HubPluginEntry(
        id = manifest.id,
        manifest = manifest
    )

    @Test
    fun detectsChangedHashSameVersionAndNewVersion() {
        val hashUpdate = PluginUpdatePolicy.updateInfo(descriptor(hash = "hash-old"), entry(manifest(hash = "hash-new")))
        assertNotNull(hashUpdate)
        assertTrue(hashUpdate!!.available())
        assertFalse(hashUpdate.versionChanged)
        assertTrue(hashUpdate.hashChanged)
        assertTrue(PluginUpdatePolicy.summary(hashUpdate).contains("bundle changed"))

        val versionUpdate = PluginUpdatePolicy.updateInfo(
            descriptor(version = "0.0.1", hash = "hash-old"),
            entry(manifest(version = "0.0.2", hash = "hash-new"))
        )
        assertNotNull(versionUpdate)
        assertTrue(versionUpdate!!.versionChanged)
        assertEquals("0.0.1", versionUpdate.installedVersion)
        assertEquals("0.0.2", versionUpdate.latestVersion)
        assertTrue(PluginUpdatePolicy.summary(versionUpdate).contains("Update available"))
        assertTrue(PluginUpdatePolicy.summary(versionUpdate).contains("0.0.2"))
    }

    @Test
    fun currentInstallAndUnofficialOrInvalidEntriesHaveNoUpdate() {
        assertNull(
            PluginUpdatePolicy.updateInfo(
                descriptor(version = "0.0.1", hash = "same"),
                entry(manifest(version = "0.0.1", hash = "same"))
            )
        )
        assertNull(
            PluginUpdatePolicy.updateInfo(
                descriptor(source = "unofficial", hash = "old"),
                entry(manifest(hash = "new"))
            )
        )
        assertNull(
            PluginUpdatePolicy.updateInfo(
                descriptor(hash = "old"),
                entry(manifest(hash = "new").copy(id = "other"))
            )
        )
        assertNull(
            PluginUpdatePolicy.updateInfo(
                descriptor(hash = "old"),
                entry(manifest(hash = "new").copy(hubReviewed = false))
            )
        )
    }

    @Test
    fun versionOnlyUpdateWithSameHashIsDetected() {
        val info = PluginUpdatePolicy.updateInfo(
            descriptor(version = "0.0.1", hash = "same-hash"),
            entry(manifest(version = "0.0.2", hash = "same-hash"))
        )
        assertNotNull(info)
        assertTrue(info!!.versionChanged)
        assertFalse(info.hashChanged)
        assertTrue(PluginUpdatePolicy.summary(info).contains("0.0.2"))
    }

    @Test
    fun legacyWave1HubBundleHashIsRecognizedAgainstWave2Manifest() {
        val oldHash = "648af1f5b87a05c586b9f1eb9c2e947e8e7b0997130973cff3ba2a2604367c40"
        val newManifest = manifest(hash = "087846f55ec7f7c6b007c0b9f6679b68f3389c803347424fd2ed9a4f01b85261")
        assertTrue(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = oldHash,
                manifest = newManifest,
                storedVersionHash = "0.0.1" to oldHash,
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        val outdated = descriptor(version = "0.0.1", hash = oldHash)
        val info = PluginUpdatePolicy.updateInfo(outdated, entry(newManifest))
        assertNotNull(info)
        assertTrue(info!!.hashChanged)
        assertTrue(PluginUpdatePolicy.summary(info).contains("Update available"))
    }

    @Test
    fun provenancePolicyRecognizesOnlyMatchingHubInstalledBundle() {
        val manifest = manifest(hash = "latest-hash")
        assertTrue(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "old-hash",
                manifest = manifest,
                storedVersionHash = "0.0.1" to "old-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        assertFalse(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "tampered-hash",
                manifest = manifest,
                storedVersionHash = "0.0.1" to "old-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        assertFalse(
            PluginHubInstallProvenance.matches(
                module = "custom.other",
                bundleHash = "old-hash",
                manifest = manifest,
                storedVersionHash = "0.0.1" to "old-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        assertFalse(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "old-hash",
                manifest = manifest.copy(hubReviewed = false),
                storedVersionHash = "0.0.1" to "old-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
    }


    @Test
    fun currentHubInstallRequiresMatchingStoredProvenanceLikeLocalAddsDoNotHave() {
        val current = manifest(hash = "current-hash")
        assertTrue(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "current-hash",
                manifest = current,
                storedVersionHash = "0.0.1" to "current-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        assertFalse(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "current-hash",
                manifest = current,
                storedVersionHash = null,
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
        assertFalse(
            PluginHubInstallProvenance.matches(
                module = "custom.euterpe",
                bundleHash = "current-hash",
                manifest = current,
                storedVersionHash = "0.0.1" to "different-hash",
                reservedIds = emptySet(),
                usedIds = emptySet()
            )
        )
    }

    private fun PluginUpdateInfo.available(): Boolean =
        versionChanged || hashChanged
}
