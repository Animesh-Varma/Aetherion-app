package dev.animeshvarma.aetherion.crypto

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.UUID

/**
 * Builds the four-part `x-meta-usdid` device identity header:
 *
 *   `<uuid-v4>.<expiry-unix-seconds>.<b64url(DER SPKI P-256 public key)>.<b64url(DER ECDSA-SHA256 signature)>`
 *
 * The signature covers the UTF-8 bytes of the first three dot-separated segments:
 * `<uuid>.<expiry>.<b64url(public-key)>`.
 *
 * The key pair lives in AndroidKeyStore under the same `USDID` alias used by the registration
 * JWS token, so header and registration share one device identity.
 */
class UsdidSigner(private val prefs: SharedPreferences) {

    private val lock = Any()
    private val urlEncoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val urlDecoder: Base64.Decoder = Base64.getUrlDecoder()

    @Volatile
    private var cachedHeader: String? = null

    @Volatile
    private var cachedExpiry: Long = 0L

    fun header(ttlSeconds: Long = 3600L): String? = synchronized(lock) {
        val nowSeconds = System.currentTimeMillis() / 1000L
        cachedHeader?.takeIf { nowSeconds < cachedExpiry - 30L }?.let { return it }

        val pair = keyPair() ?: return null
        val publicBytes = pair.public.encoded ?: return null
        val publicB64 = urlEncoder.encodeToString(publicBytes)
        val expiry = nowSeconds + ttlSeconds
        val payload = "${usdid()}.$expiry.$publicB64"
        val signatureBytes = sign(pair.private, payload.toByteArray(Charsets.UTF_8)) ?: return null
        val header = "$payload.${urlEncoder.encodeToString(signatureBytes)}"

        cachedHeader = header
        cachedExpiry = expiry
        header
    }

    fun currentId(): String = synchronized(lock) { usdid() }

    fun publicKeyEncoded(): ByteArray? = synchronized(lock) { keyPair()?.public?.encoded }

    fun signBytes(data: ByteArray): ByteArray? = synchronized(lock) {
        val pair = keyPair() ?: return null
        sign(pair.private, data)
    }

    private fun usdid(): String {
        val existing = prefs.getString(KEY_USDID, null)
        if (!existing.isNullOrBlank() && existing != "null") return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_USDID, created).apply()
        return created
    }

    private fun keyPair(): KeyPair? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(USDID_KEY_ALIAS)) {
            generateKeystoreKey()
        }
        val privateKey = keyStore.getKey(USDID_KEY_ALIAS, null) as? PrivateKey
            ?: return null
        val publicKey = keyStore.getCertificate(USDID_KEY_ALIAS)?.publicKey
            ?: return null
        KeyPair(publicKey, privateKey)
    }.getOrNull()

    private fun generateKeystoreKey() {
        val now = Date()
        val expires = Calendar.getInstance().apply {
            time = now
            add(Calendar.YEAR, 10)
        }.time
        val spec = KeyGenParameterSpec.Builder(
            USDID_KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setCertificateNotBefore(now)
            .setCertificateNotAfter(expires)
            .setUserAuthenticationRequired(false)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE
        )
        generator.initialize(spec)
        generator.generateKeyPair()
    }

    private fun sign(privateKey: PrivateKey, data: ByteArray): ByteArray? = runCatching {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(data)
        signer.sign()
    }.getOrNull()

    /** For tests / diagnostics only: clears the in-memory cached header. */
    fun resetCacheForTests() {
        synchronized(lock) {
            cachedHeader = null
            cachedExpiry = 0L
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val USDID_KEY_ALIAS = "USDID"
        private const val KEY_USDID = "usdid_uuid"

        internal fun buildAndSignForTests(
            uuid: String,
            expirySeconds: Long,
            keyPair: KeyPair
        ): String {
            val encoder = Base64.getUrlEncoder().withoutPadding()
            val pub = encoder.encodeToString(keyPair.public.encoded)
            val payload = "$uuid.$expirySeconds.$pub"
            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(keyPair.private)
            signer.update(payload.toByteArray(Charsets.UTF_8))
            return "$payload.${encoder.encodeToString(signer.sign())}"
        }

        internal fun verifyForTests(header: String, publicKey: PublicKey): Boolean {
            val parts = header.split('.')
            if (parts.size != 4) return false
            val decoder = Base64.getUrlDecoder()
            val payload = parts.take(3).joinToString(".")
            val sig = decoder.decode(parts[3])
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(payload.toByteArray(Charsets.UTF_8))
            return verifier.verify(sig)
        }
    }
}
