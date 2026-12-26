package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSecretStoreTest {

    private class MemoryStore : PluginKeyValueStore {
        val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }

        override fun allKeys(): Set<String> = values.keys.toSet()
    }

    /** Reversible fake cipher that never stores plaintext in the backing store. */
    private class FakeCipher : SecretCipher {
        var fail = false
        override fun encrypt(plain: String): String? {
            if (fail) return null
            val encoded = plain.toByteArray().joinToString(",") { (it.toInt() xor 0x5A).toString() }
            return "v1:$encoded"
        }

        override fun decrypt(encoded: String): String? {
            if (fail || !encoded.startsWith("v1:")) return null
            return runCatching {
                encoded.removePrefix("v1:").split(",").filter { it.isNotEmpty() }
                    .map { (it.toInt() xor 0x5A).toByte() }
                    .toByteArray().toString(Charsets.UTF_8)
            }.getOrNull()
        }
    }

    @Test
    fun secretsAreEncryptedPerPluginAndRemovedOnRevoke() {
        val backing = MemoryStore()
        val cipher = FakeCipher()
        val secrets = PluginSecretStore(backing, cipher)

        secrets.set("euterpe", "api_key", "synthetic_secret_value")
        assertNull(secrets.get("other", "api_key"))
        assertEquals("synthetic_secret_value", secrets.get("euterpe", "api_key"))
        assertFalse(backing.values.values.any { it.contains("synthetic_secret_value") })
        assertTrue(backing.values.containsKey("secrets.euterpe"))

        secrets.removeAll("euterpe")
        assertNull(secrets.get("euterpe", "api_key"))
        assertNull(backing.values["secrets.euterpe"])
    }

    @Test
    fun blankValueClearsSecretAndCipherFailureReadsEmpty() {
        val backing = MemoryStore()
        val cipher = FakeCipher()
        val secrets = PluginSecretStore(backing, cipher)

        secrets.set("p1", "api_key", "first")
        secrets.set("p1", "other_key", "second")
        assertEquals(setOf("api_key", "other_key"), secrets.keys("p1"))

        secrets.set("p1", "api_key", "")
        assertNull(secrets.get("p1", "api_key"))
        assertEquals("second", secrets.get("p1", "other_key"))

        cipher.fail = true
        assertNull(secrets.get("p1", "other_key"))
        secrets.set("p1", "api_key", "third")
        assertNull(secrets.get("p1", "api_key"))
    }

    @Test
    fun retainOnlyRemovesStaleSecretsWhenManifestStopsDeclaringThem() {
        val backing = MemoryStore()
        val secrets = PluginSecretStore(backing, FakeCipher())
        secrets.set("euterpe", "api_key", "old-secret")
        secrets.set("euterpe", "other", "keep-me")
        secrets.retainOnly("euterpe", emptySet())
        assertTrue(secrets.keys("euterpe").isEmpty())
        assertFalse(backing.values.values.any { it.contains("euterpe") && it.length > 5 })
        secrets.set("euterpe", "api_key", "new")
        secrets.retainOnly("euterpe", setOf("api_key"))
        assertEquals("new", secrets.get("euterpe", "api_key"))
        secrets.set("euterpe", "stale", "x")
        secrets.retainOnly("euterpe", setOf("api_key"))
        assertEquals(setOf("api_key"), secrets.keys("euterpe"))
    }

    @Test
    fun obviousCredentialKeysAreDetectedButOrdinaryFieldsAreNot() {
        listOf("api_key", "apikey", "API_KEY", "client_secret", "access_token", "password").forEach {
            assertTrue("expected sensitive: $it", PluginPersistenceCodec.isSensitiveKey(it))
        }
        listOf("username", "playing_text", "style", "attach_music", "author", "notes").forEach {
            assertFalse("expected ordinary: $it", PluginPersistenceCodec.isSensitiveKey(it))
        }
    }
}
