package dev.animeshvarma.aetherion.crypto

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.util.Constants
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.ResponseBody
import retrofit2.Response
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Calendar
import java.util.Date

/**
 * ZCA attestation support for Aetherion.
 *
 * - `x-meta-zca2`: real hardware Keystore receipt generated via
 *   IGAttestationReceiptChallengeCreate -> IGAttestationReceiptGeneration.
 * - `x-meta-zca`: v1 AKA proof JSON (base64url) matching the observed wire shape, using a real
 *   hardware AndroidKeyStore AKA key uploaded through `attestation/upload_android_keystore_key/`.
 *
 * Diagnostics never log token, receipt, certificate, key or signature values.
 */
class ZcaAttestationManager(
    context: Context,
    private val apiClient: InstagramApiClient,
    private val deviceFingerprint: DeviceFingerprint
) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()

    data class ProbeResult(
        val challengeHttp: Int,
        val challengeAcquired: Boolean,
        val challengeLength: Int,
        val generationHttp: Int,
        val receiptAcquired: Boolean,
        val receiptLength: Int,
        val ipVersion: Int?,
        val chainCount: Int,
        val errors: String
    ) {
        val success: Boolean get() = challengeAcquired && receiptAcquired

        val summary: String
            get() = "challenge_http=$challengeHttp challenge_acquired=$challengeAcquired " +
                "challenge_len=$challengeLength generation_http=$generationHttp " +
                "receipt_acquired=$receiptAcquired receipt_len=$receiptLength " +
                "ip_version=${ipVersion ?: 0} chain_certs=$chainCount errors=$errors"
    }

    private data class AkaProof(
        val dataB64: String,
        val signatureB64: String,
        val certificateChainPem: String,
        val chainCount: Int
    )

    private data class V2Outcome(
        val challengeHttp: Int,
        val challengeAcquired: Boolean,
        val challengeLength: Int,
        val generationHttp: Int,
        val receipt: String,
        val ipVersion: Int?,
        val chainCount: Int,
        val errors: String
    ) {
        val receiptAcquired: Boolean get() = receipt.isNotBlank()
    }

    private data class UploadOutcome(val ok: Boolean, val message: String)

    // ---------------------------------------------------------------- v2 receipt

    suspend fun probeReceiptGeneration(): ProbeResult = mutex.withLock {
        probeReceiptGenerationUnlocked()
    }

    private suspend fun probeReceiptGenerationUnlocked(): ProbeResult {
        val out = generateV2Receipt()
        return ProbeResult(
            challengeHttp = out.challengeHttp,
            challengeAcquired = out.challengeAcquired,
            challengeLength = out.challengeLength,
            generationHttp = out.generationHttp,
            receiptAcquired = out.receiptAcquired,
            receiptLength = out.receipt.length,
            ipVersion = out.ipVersion,
            chainCount = out.chainCount,
            errors = out.errors
        )
    }

    suspend fun ensureZca2Receipt(forceRefresh: Boolean = false): Boolean = mutex.withLock {
        ensureZca2ReceiptUnlocked(forceRefresh)
    }

    private suspend fun ensureZca2ReceiptUnlocked(forceRefresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        val cached = prefs.getString(KEY_RECEIPT, "").orEmpty()
        val cachedAt = prefs.getLong(KEY_RECEIPT_MS, 0L)
        val age = now - cachedAt
        if (!forceRefresh && cached.isNotBlank() && cachedAt > 0L && age in 0..RECEIPT_TTL_MS) {
            deviceFingerprint.metaZca2 = cached
            LoggingInterceptor.logInfo(
                "ZCA",
                "receipt cache hit age_s=${age / 1000} len=${cached.length}"
            )
            return true
        }
        // Do not send a known-stale receipt while minting the replacement.
        deviceFingerprint.clearMetaZca2()
        val out = generateV2Receipt()
        if (!out.receiptAcquired) {
            LoggingInterceptor.logInfo("ZCA", "receipt unavailable: ${out.errors}")
            return false
        }
        prefs.edit()
            .putString(KEY_RECEIPT, out.receipt)
            .putLong(KEY_RECEIPT_MS, System.currentTimeMillis())
            .apply()
        deviceFingerprint.metaZca2 = out.receipt
        LoggingInterceptor.logInfo("ZCA", "receipt cached len=${out.receipt.length}")
        return true
    }

    private suspend fun generateV2Receipt(): V2Outcome {
        LoggingInterceptor.logInfo("ZCA", "v2 receipt start (ChallengeCreate)")
        val challengeVariables = buildJsonObject {
            putJsonObject("request") {
                put("app_id_str", Constants.FB_ANALYTICS_APP_ID)
                put("device_id", deviceFingerprint.deviceId)
            }
        }.toString()

        val challengeResponse = runCatching {
            apiClient.postAttestationGraphQl(
                friendlyName = Constants.ZCA_CHALLENGE_FRIENDLY_NAME,
                rootField = Constants.ZCA_CHALLENGE_ROOT_FIELD,
                docId = Constants.ZCA_CHALLENGE_DOC_ID,
                variablesJson = challengeVariables
            )
        }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v2 ChallengeCreate network_error=$safe")
            return V2Outcome(0, false, 0, 0, "", null, 0, "challenge_network_error=$safe")
        }

        val challengeBody = readBody(challengeResponse)
        val challengeSummary = summarizeGraphQl(challengeBody)
        LoggingInterceptor.logInfo(
            "ZCA",
            "v2 ChallengeCreate HTTP ${challengeResponse.code()} $challengeSummary"
        )
        val challenge = extractChallenge(challengeBody).orEmpty()
        if (challenge.isBlank()) {
            return V2Outcome(
                challengeHttp = challengeResponse.code(),
                challengeAcquired = false,
                challengeLength = 0,
                generationHttp = 0,
                receipt = "",
                ipVersion = null,
                chainCount = 0,
                errors = "challenge_missing $challengeSummary"
            )
        }
        LoggingInterceptor.logInfo(
            "ZCA",
            "v2 ChallengeCreate challenge_len=${challenge.length}"
        )

        val proof = runCatching { buildAkaProof(challenge) }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v2 keystore_proof_error=$safe")
            return V2Outcome(
                challengeHttp = challengeResponse.code(),
                challengeAcquired = true,
                challengeLength = challenge.length,
                generationHttp = 0,
                receipt = "",
                ipVersion = null,
                chainCount = 0,
                errors = "keystore_proof_error=$safe"
            )
        }
        LoggingInterceptor.logInfo(
            "ZCA",
            "v2 Keystore proof built chain_certs=${proof.chainCount} pem_len=${proof.certificateChainPem.length}"
        )

        val generationVariables = buildJsonObject {
            putJsonObject("input") {
                put("device_id", deviceFingerprint.deviceId)
                putJsonObject("aka") {
                    put("signature", proof.signatureB64)
                    put("data", proof.dataB64)
                    put("certificate_chain", proof.certificateChainPem)
                }
            }
        }.toString()

        val generationResponse = runCatching {
            apiClient.postAttestationGraphQl(
                friendlyName = Constants.ZCA_GENERATION_FRIENDLY_NAME,
                rootField = Constants.ZCA_GENERATION_ROOT_FIELD,
                docId = Constants.ZCA_GENERATION_DOC_ID,
                variablesJson = generationVariables
            )
        }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v2 Generation network_error=$safe")
            return V2Outcome(
                challengeHttp = challengeResponse.code(),
                challengeAcquired = true,
                challengeLength = challenge.length,
                generationHttp = 0,
                receipt = "",
                ipVersion = null,
                chainCount = proof.chainCount,
                errors = "generation_network_error=$safe"
            )
        }

        val generationBody = readBody(generationResponse)
        val generationSummary = summarizeGraphQl(generationBody)
        LoggingInterceptor.logInfo(
            "ZCA",
            "v2 Generation HTTP ${generationResponse.code()} $generationSummary"
        )
        val receipt = extractReceipt(generationBody).orEmpty()
        val outcome = V2Outcome(
            challengeHttp = challengeResponse.code(),
            challengeAcquired = true,
            challengeLength = challenge.length,
            generationHttp = generationResponse.code(),
            receipt = receipt,
            ipVersion = extractIpVersion(generationBody),
            chainCount = proof.chainCount,
            errors = generationSummary
        )
        LoggingInterceptor.logInfo(
            "ZCA",
            "v2 receipt result challenge_http=${outcome.challengeHttp} " +
                "generation_http=${outcome.generationHttp} receipt_acquired=${outcome.receiptAcquired} " +
                "receipt_len=${outcome.receipt.length} ip_version=${outcome.ipVersion ?: 0} " +
                "chain_certs=${outcome.chainCount} errors=${outcome.errors}"
        )
        return outcome
    }

    private fun buildAkaProof(challenge: String): AkaProof {
        val time = System.currentTimeMillis().toString()
        val timeHash = buildTimeHash(time)
        val attestChallenge = buildAttestationChallengeJson(time, timeHash)
        val akaData = buildAkaDataJson(time, timeHash, challenge, Constants.FB_ANALYTICS_APP_ID)

        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(ZCA_KEY_ALIAS)) {
            keyStore.deleteEntry(ZCA_KEY_ALIAS)
        }
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            ZCA_KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .setAttestationChallenge(attestChallenge.toByteArray(Charsets.UTF_8))
            .build()
        generator.initialize(spec)
        generator.generateKeyPair()

        val privateKey = keyStore.getKey(ZCA_KEY_ALIAS, null) as? PrivateKey
            ?: error("keystore private key unavailable")
        val chain = keyStore.getCertificateChain(ZCA_KEY_ALIAS)
            ?.filterNotNull()
            ?: emptyList()
        if (chain.isEmpty()) error("keystore certificate chain unavailable")

        val dataBytes = akaData.toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(dataBytes)
        val signatureDer = signer.sign()

        return AkaProof(
            dataB64 = encodeBase64UrlNoPad(dataBytes),
            signatureB64 = encodeBase64UrlNoPad(signatureDer),
            certificateChainPem = buildPemChain(chain),
            chainCount = chain.size
        )
    }

    // ---------------------------------------------------------------- v1 AKA header

    suspend fun ensureZcaV1Header(): Boolean = mutex.withLock {
        ensureZcaV1HeaderUnlocked()
    }

    private suspend fun ensureZcaV1HeaderUnlocked(): Boolean {
        val existing = loadAkaKeyPair()
        val uploadMs = prefs.getLong(KEY_UPLOAD_MS, 0L)
        val stale = System.currentTimeMillis() - uploadMs > AKA_UPLOAD_TTL_MS
        if (existing == null || uploadMs <= 0L || stale) {
            val upload = uploadAkaKeyFlow()
            if (!upload.ok) {
                LoggingInterceptor.logInfo("ZCA", "v1 key upload failed: ${upload.message}")
                return false
            }
        }
        val keyPair = loadAkaKeyPair() ?: run {
            LoggingInterceptor.logInfo("ZCA", "v1 key unavailable after upload")
            return false
        }
        val lastUploaded = prefs.getLong(KEY_UPLOAD_MS, 0L)
        if (lastUploaded <= 0L) {
            LoggingInterceptor.logInfo("ZCA", "v1 upload time missing")
            return false
        }
        val header = runCatching { buildV1Header(keyPair, lastUploaded) }.getOrElse { error ->
            LoggingInterceptor.logInfo("ZCA", "v1 header error=${safeException(error)}")
            return false
        } ?: return false
        deviceFingerprint.metaZca = header
        LoggingInterceptor.logInfo(
            "ZCA",
            "v1 header ready len=${header.length} key_upload_age_s=${(System.currentTimeMillis() - lastUploaded) / 1000}"
        )
        return true
    }

    private suspend fun uploadAkaKeyFlow(): UploadOutcome {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = loadAkaKeyPairWithChain(keyStore)
        val existingHash: String
        val existingChain: String
        if (existing != null) {
            existingHash = sha256Hex(existing.first.public.encoded)
            existingChain = buildPemChain(existing.second)
        } else {
            existingHash = ""
            existingChain = ""
        }

        val firstResponse = runCatching {
            apiClient.uploadAndroidKeystoreKey(
                appScopedDeviceId = deviceFingerprint.deviceId,
                keyHash = existingHash,
                certificateChain = existingChain
            )
        }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v1 upload initial network_error=$safe")
            return UploadOutcome(false, "upload_network_error=$safe")
        }
        val firstBody = readBody(firstResponse)
        val firstSummary = summarizeRest(firstBody)
        val firstNonce = extractKeyNonce(firstBody).orEmpty()
        LoggingInterceptor.logInfo(
            "ZCA",
            "v1 upload initial HTTP ${firstResponse.code()} key_nonce=${if (firstNonce.isNotBlank()) "acquired" else "absent"} $firstSummary"
        )
        if (existing != null && existingChain.isNotEmpty() && firstNonce.isBlank()) {
            if (firstResponse.code() in 200..299) {
                prefs.edit().putLong(KEY_UPLOAD_MS, System.currentTimeMillis()).apply()
                LoggingInterceptor.logInfo("ZCA", "v1 upload existing key accepted")
                return UploadOutcome(true, "existing_accepted")
            }
            return UploadOutcome(false, "upload_failed_http_${firstResponse.code()}")
        }
        if (firstNonce.isBlank()) {
            return UploadOutcome(false, "key_nonce_missing http=${firstResponse.code()} $firstSummary")
        }

        val challengeBytes = firstNonce.toByteArray(Charsets.UTF_8)
        runCatching { generateAkaKey(challengeBytes) }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v1 key generation error=$safe")
            return UploadOutcome(false, "key_generation_error=$safe")
        }
        val generated = loadAkaKeyPairWithChain(keyStore)
            ?: return UploadOutcome(false, "generated_key_unavailable")
        val newHash = sha256Hex(generated.first.public.encoded)
        val newChain = buildPemChain(generated.second)
        val secondResponse = runCatching {
            apiClient.uploadAndroidKeystoreKey(
                appScopedDeviceId = deviceFingerprint.deviceId,
                keyHash = newHash,
                certificateChain = newChain
            )
        }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("ZCA", "v1 upload final network_error=$safe")
            return UploadOutcome(false, "final_upload_network_error=$safe")
        }
        val secondBody = readBody(secondResponse)
        val secondSummary = summarizeRest(secondBody)
        val secondNonce = extractKeyNonce(secondBody).orEmpty()
        LoggingInterceptor.logInfo(
            "ZCA",
            "v1 upload final HTTP ${secondResponse.code()} key_nonce=${if (secondNonce.isNotBlank()) "present" else "absent"} $secondSummary certs=${generated.second.size}"
        )
        if (secondResponse.code() !in 200..299) {
            return UploadOutcome(false, "final_upload_failed_http_${secondResponse.code()} $secondSummary")
        }
        if (secondNonce.isNotBlank()) {
            return UploadOutcome(false, "final_upload_rejected_nonce_present $secondSummary")
        }
        prefs.edit().putLong(KEY_UPLOAD_MS, System.currentTimeMillis()).apply()
        LoggingInterceptor.logInfo("ZCA", "v1 key upload complete")
        return UploadOutcome(true, "uploaded")
    }

    private fun loadAkaKeyPairWithChain(keyStore: KeyStore): Pair<KeyPair, List<Certificate>>? {
        return runCatching {
            val privateKey = keyStore.getKey(AKA_KEY_ALIAS, null) as? PrivateKey ?: return null
            val cert = keyStore.getCertificate(AKA_KEY_ALIAS) ?: return null
            val chain = keyStore.getCertificateChain(AKA_KEY_ALIAS)?.filterNotNull().orEmpty()
            if (chain.isEmpty()) return null
            KeyPair(cert.publicKey, privateKey) to chain
        }.getOrNull()
    }

    private fun loadAkaKeyPair(): KeyPair? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val privateKey = keyStore.getKey(AKA_KEY_ALIAS, null) as? PrivateKey ?: return null
            val cert = keyStore.getCertificate(AKA_KEY_ALIAS) ?: return null
            KeyPair(cert.publicKey, privateKey)
        }.getOrNull()
    }

    private fun generateAkaKey(challengeBytes: ByteArray) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(AKA_KEY_ALIAS)) keyStore.deleteEntry(AKA_KEY_ALIAS)
        val now = Date()
        val expires = Calendar.getInstance().apply {
            time = now
            add(Calendar.YEAR, 10)
        }.time
        val builder = KeyGenParameterSpec.Builder(
            AKA_KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .setCertificateNotBefore(now)
            .setCertificateNotAfter(expires)
            .setAttestationChallenge(challengeBytes)
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE
        )
        try {
            generator.initialize(builder.setIsStrongBoxBacked(true).build())
            generator.generateKeyPair()
        } catch (_: Exception) {
            generator.initialize(builder.setIsStrongBoxBacked(false).build())
            generator.generateKeyPair()
        }
    }

    private fun buildV1Header(keyPair: KeyPair, lastUploadedKeyTimeMs: Long): String? {
        val time = System.currentTimeMillis().toString()
        val timeHash = buildTimeHash(time)
        val dataToSign = buildAttestationChallengeJson(time, timeHash)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private)
        signer.update(dataToSign.toByteArray(Charsets.UTF_8))
        val signedData = encodeBase64UrlNoPad(signer.sign())
        val keyHash = sha256Hex(keyPair.public.encoded)
        val payload = buildJsonObject {
            putJsonObject("android") {
                putJsonObject("aka") {
                    put("dataToSign", dataToSign)
                    put("signedData", signedData)
                    put("keyHash", keyHash)
                    put("lastUploadedKeyTimeMs", lastUploadedKeyTimeMs)
                }
                putJsonObject("gpia") {
                    put("token", "")
                    putJsonArray("errors") { add(JsonPrimitive("PLAY_INTEGRITY_DISABLED_BY_CONFIG")) }
                }
                putJsonObject("payload") {
                    putJsonObject("plugins") {
                        put("bat", batteryPlugin())
                        put("sct", buildJsonObject {})
                        put("adb", adbPlugin())
                    }
                }
            }
        }.toString()
        return encodeBase64UrlNoPad(payload.toByteArray(Charsets.UTF_8))
    }

    private fun batteryPlugin(): JsonObject {
        val intent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val sta = when (status) {
            2 -> "Charging"
            3 -> "Unplugged"
            5 -> "Full"
            4 -> if (level != scale) {
                if (plugged > 0) "Charging" else "Unplugged"
            } else {
                "Full"
            }
            else -> "Unknown"
        }
        val lvl = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else 0
        return buildJsonObject {
            put("lvl", lvl)
            put("sta", sta)
        }
    }

    private fun adbPlugin(): JsonObject {
        val intent = runCatching {
            appContext.registerReceiver(
                null,
                IntentFilter("android.hardware.usb.action.USB_STATE")
            )
        }.getOrNull()
        val extras = intent?.extras
        val connected = if (extras != null && extras.containsKey("connected")) {
            extras.getBoolean("connected")
        } else {
            null
        }
        val usb = when (connected) {
            true -> 1
            false -> 0
            null -> -1
        }
        val usbAdbBool = if (extras != null && extras.containsKey("adb")) {
            extras.getBoolean("adb")
        } else {
            null
        }
        val adb = when (usbAdbBool) {
            true -> 1
            false -> 0
            null -> -1
        }
        val setting = runCatching {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.ADB_ENABLED, -1)
        }.getOrDefault(-1)
        val usbAdb = when (setting) {
            1 -> 1
            0 -> 0
            else -> -1
        }
        return buildJsonObject {
            put("usb", usb)
            put("adb", adb)
            put("usb_adb", usbAdb)
        }
    }

    // ---------------------------------------------------------------- parsing helpers

    private fun readBody(response: Response<ResponseBody>?): String {
        if (response == null) return ""
        return runCatching {
            response.body()?.string() ?: response.errorBody()?.string() ?: ""
        }.getOrDefault("")
    }

    private fun extractChallenge(body: String): String? {
        val root = parseObject(body) ?: return null
        val data = root["data"] as? JsonObject ?: return null
        val entry = data.entries.firstOrNull {
            it.key.contains("app_attestation_receipt_challenge_create")
        }?.value as? JsonObject ?: return null
        return (entry["challenge"] as? JsonPrimitive)?.contentOrNull
    }

    private fun extractReceipt(body: String): String? {
        val root = parseObject(body) ?: return null
        val data = root["data"] as? JsonObject ?: return null
        val entry = data.entries.firstOrNull {
            it.key.contains("attestation_receipt_create")
        }?.value as? JsonObject ?: return null
        return (entry["receipt"] as? JsonPrimitive)?.contentOrNull
    }

    private fun extractIpVersion(body: String): Int? {
        val root = parseObject(body) ?: return null
        val data = root["data"] as? JsonObject ?: return null
        val entry = data.entries.firstOrNull {
            it.key.contains("attestation_receipt_create")
        }?.value as? JsonObject ?: return null
        return (entry["ip_version"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
    }

    private fun extractKeyNonce(body: String): String? {
        val root = parseObject(body) ?: return null
        return (root["key_nonce"] as? JsonPrimitive)?.contentOrNull
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun summarizeGraphQl(body: String): String {
        if (body.isBlank()) return "body=empty"
        val root = parseObject(body) ?: return "body=non-json len=${body.length}"
        val parts = mutableListOf<String>()
        val data = root["data"] as? JsonObject
        if (data != null) {
            val keys = data.keys.joinToString(",") { key ->
                if (key.length <= 100 && key.matches(Regex("[A-Za-z0-9_$().:\\[\\]-]+"))) key else "<field>"
            }
            parts += "data_keys=[$keys]"
        } else {
            parts += "data=absent"
        }
        val errors = root["errors"] as? JsonArray
        if (errors != null && errors.isNotEmpty()) {
            val messages = errors.take(3).map { element ->
                val obj = element as? JsonObject
                val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull
                    ?: "unknown_error"
                val extensions = obj?.get("extensions") as? JsonObject
                val code = (extensions?.get("code") as? JsonPrimitive)?.contentOrNull
                    ?: (extensions?.get("api_error_code") as? JsonPrimitive)?.contentOrNull
                    ?: (obj?.get("code") as? JsonPrimitive)?.contentOrNull
                val safeMessage = LoggingInterceptor.redact(message)
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(300)
                if (code != null && code.matches(Regex("[A-Za-z0-9_.-]{1,40}"))) {
                    "code=$code message=$safeMessage"
                } else {
                    "message=$safeMessage"
                }
            }
            parts += "errors(${errors.size})=[${messages.joinToString(" | ")}]"
        } else {
            parts += "errors=none"
        }
        return parts.joinToString(" ")
    }

    private fun summarizeRest(body: String): String {
        if (body.isBlank()) return "body=empty"
        val root = parseObject(body) ?: return "body=non-json len=${body.length}"
        val keys = root.keys.joinToString(",") { key ->
            if (key.length <= 60 && key.matches(Regex("[A-Za-z0-9_.-]+"))) key else "<field>"
        }
        val errors = root.entries
            .filter { it.key in setOf("error", "message", "error_message", "error_type", "errors") }
            .mapNotNull { (key, value) ->
                val text = (value as? JsonPrimitive)?.contentOrNull
                    ?: if (value is JsonArray) "array(${value.size})" else null
                text?.takeIf { it.isNotBlank() }?.let {
                    "$key=${LoggingInterceptor.redact(it).replace(Regex("\\s+"), " ").take(200)}"
                }
            }
            .joinToString(" ")
        return "keys=[$keys]" + if (errors.isNotBlank()) " $errors" else ""
    }

    private fun safeException(error: Throwable): String =
        LoggingInterceptor.redact("${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            .replace(Regex("\\s+"), " ")
            .take(220)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val PREFS_NAME = "aetherion_zca"
        private const val KEY_UPLOAD_MS = "aka_upload_ms"
        private const val KEY_RECEIPT = "zca2_receipt"
        private const val KEY_RECEIPT_MS = "zca2_receipt_ms"
        private const val RECEIPT_TTL_MS = 240_000L
        private const val AKA_UPLOAD_TTL_MS = 7L * 24 * 60 * 60 * 1000

        const val ZCA_KEY_ALIAS = "zca_v2_attestation_receipt"
        const val AKA_KEY_ALIAS = "w6CmevIyM/PL6Q5uUDw="

        internal fun buildTimeHash(time: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(time.toByteArray(Charsets.UTF_8))
            return encodeBase64UrlNoPad(digest)
        }

        internal fun buildAttestationChallengeJson(time: String, hash: String): String =
            "{\"time\":\"$time\",\"hash\":\"$hash\"}"

        internal fun buildAkaDataJson(
            time: String,
            hash: String,
            challenge: String,
            appId: String
        ): String = "{\"time\":\"$time\",\"hash\":\"$hash\",\"challenge\":\"$challenge\",\"app_id\":\"$appId\"}"

        internal fun encodeBase64UrlNoPad(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        internal fun buildPemChainFromEncoded(encodedCerts: List<ByteArray>): String =
            encodedCerts.joinToString("\n") { der ->
                val b64 = Base64.getEncoder().encodeToString(der)
                "-----BEGIN CERTIFICATE-----\n" +
                    b64.chunked(76).joinToString("\n") +
                    "\n-----END CERTIFICATE-----"
            }

        internal fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }

        private fun buildPemChain(chain: List<Certificate>): String =
            buildPemChainFromEncoded(chain.map { it.encoded })
    }
}
