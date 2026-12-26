package dev.animeshvarma.aetherion.plugins

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(plain: String): String?
    fun decrypt(encoded: String): String?
}

class AndroidKeystoreSecretCipher(
    private val alias: String = "aetherion_plugin_secrets"
) : SecretCipher {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun key(): SecretKey {
        val store = keyStore()
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }.getOrNull()

    override fun decrypt(encoded: String): String? = runCatching {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        if (bytes.size <= IV_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(128, bytes, 0, IV_BYTES)
        )
        val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        String(plain, Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
    }
}

/** Encrypted per-plugin secret storage (e.g. Last.fm API key for Euterpe). */
class PluginSecretStore(
    private val store: PluginKeyValueStore,
    private val cipher: SecretCipher
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Synchronized
    fun get(pluginId: String, key: String): String? = readMap(pluginId)[key]

    @Synchronized
    fun set(pluginId: String, key: String, value: String?) {
        val map = readMap(pluginId).toMutableMap()
        if (value.isNullOrBlank()) {
            map.remove(key)
        } else {
            map[key] = value
        }
        writeMap(pluginId, map)
    }

    @Synchronized
    fun removeAll(pluginId: String) {
        store.remove(storageKey(pluginId))
    }

    @Synchronized
    fun keys(pluginId: String): Set<String> = readMap(pluginId).keys

    /** Remove secrets that are no longer declared by the authoritative plugin manifest. */
    @Synchronized
    fun retainOnly(pluginId: String, allowed: Set<String>) {
        val map = readMap(pluginId)
        val stale = map.keys.filter { it !in allowed }
        if (stale.isEmpty()) return
        val kept = map.filterKeys { it in allowed }
        writeMap(pluginId, kept)
    }

    private fun readMap(pluginId: String): Map<String, String> {
        val encoded = store.getString(storageKey(pluginId)) ?: return emptyMap()
        val decoded = cipher.decrypt(encoded) ?: return emptyMap()
        val obj = runCatching { json.parseToJsonElement(decoded).jsonObject }.getOrNull()
            ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            key to text
        }.toMap()
    }

    private fun writeMap(pluginId: String, map: Map<String, String>) {
        if (map.isEmpty()) {
            store.remove(storageKey(pluginId))
            return
        }
        val plain = JsonObject(map.mapValues { (_, value) -> JsonPrimitive(value) }).toString()
        val encoded = cipher.encrypt(plain) ?: return
        store.putString(storageKey(pluginId), encoded)
    }

    companion object {
        fun storageKey(pluginId: String): String = "secrets.$pluginId"
    }
}
