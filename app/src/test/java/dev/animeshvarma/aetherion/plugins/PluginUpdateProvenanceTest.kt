package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginUpdateProvenanceTest {

    private class MemoryStore : PluginKeyValueStore {
        val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) { values[key] = value }
        override fun remove(key: String) { values.remove(key) }
        override fun allKeys(): Set<String> = values.keys.toSet()
    }

    @Test
    fun remembersHubInstalledIdentityAndLegacyConsentVersionHash() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        assertNull(persistence.hubInstalledVersionHash("euterpe"))
        assertNull(persistence.consentedVersionHash("euterpe"))

        persistence.saveHubInstalled("euterpe", "1.0.0", "old-hash")
        assertEquals("1.0.0" to "old-hash", persistence.hubInstalledVersionHash("euterpe"))

        persistence.saveConsent(
            pluginId = "euterpe",
            version = "1.0.0",
            hash = "old-hash",
            permissions = PluginPermissions(actions = listOf("media.read", "notes.create")),
            backgroundSyncSeconds = 300
        )
        assertEquals("1.0.0" to "old-hash", persistence.consentedVersionHash("euterpe"))

        persistence.saveHubInstalled("euterpe", "1.0.1", "new-hash")
        assertEquals("1.0.1" to "new-hash", persistence.hubInstalledVersionHash("euterpe"))

        persistence.clearPluginState("euterpe", "custom.euterpe")
        assertNull(persistence.hubInstalledVersionHash("euterpe"))
        assertNull(persistence.consentedVersionHash("euterpe"))
    }
}
