package dev.animeshvarma.aetherion.network

import android.content.Context
import dev.animeshvarma.aetherion.crypto.UsdidSigner
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.util.Constants
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.ResponseBody
import retrofit2.Response
import java.security.MessageDigest
import java.util.Base64

/**
 * Builds and registers the USDID JWS token (`IGFamilyUSDIDRegistrationMutation`) using the
 * AndroidKeyStore `USDID` key shared with the `x-meta-usdid` four-part header.
 */
class UsdidRegistrationManager(
    context: Context,
    private val apiClient: InstagramApiClient,
    private val usdidSigner: UsdidSigner
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class RegistrationResult(val success: Boolean, val summary: String)

    suspend fun ensureRegistered(forceRefresh: Boolean = false): RegistrationResult {
        val nowMs = System.currentTimeMillis()
        val registeredAt = prefs.getLong(KEY_REGISTERED_MS, 0L)
        if (!forceRefresh && registeredAt > 0L && nowMs - registeredAt < REGISTRATION_TTL_MS) {
            LoggingInterceptor.logInfo(
                "USDID",
                "registration cache hit age_s=${(nowMs - registeredAt) / 1000}"
            )
            return RegistrationResult(true, "cached")
        }

        val usdidId = usdidSigner.currentId()
        val publicKey = usdidSigner.publicKeyEncoded()
            ?: return RegistrationResult(false, "usdid_public_key_unavailable")
        val iat = nowMs / 1000L
        val token = buildRegistrationToken(
            usdidId = usdidId,
            publicKeyEncoded = publicKey,
            nowSeconds = iat,
            ttlSeconds = TOKEN_TTL_SECONDS,
            appId = Constants.FB_ANALYTICS_APP_ID,
            signer = { data -> usdidSigner.signBytes(data) }
        ) ?: return RegistrationResult(false, "token_build_failed")
        LoggingInterceptor.logInfo(
            "USDID",
            "registration token built len=${token.length} iat=$iat exp=${iat + TOKEN_TTL_SECONDS}"
        )

        val variables = buildJsonObject {
            putJsonObject("input") {
                putJsonObject("usdid_token") {
                    put("sensitive_string_value", token)
                }
            }
        }.toString()
        val response = runCatching {
            apiClient.postAttestationGraphQl(
                friendlyName = Constants.USDID_REGISTRATION_FRIENDLY_NAME,
                rootField = Constants.USDID_REGISTRATION_ROOT_FIELD,
                docId = Constants.USDID_REGISTRATION_DOC_ID,
                variablesJson = variables
            )
        }.getOrElse { error ->
            val safe = safeException(error)
            LoggingInterceptor.logInfo("USDID", "registration network_error=$safe")
            return RegistrationResult(false, "network_error=$safe")
        }
        val body = readBody(response)
        val summary = summarizeResponse(body)
        val success = parseSuccess(body)
        LoggingInterceptor.logInfo(
            "USDID",
            "registration HTTP ${response.code()} success=$success $summary"
        )
        if (response.code() in 200..299 && success) {
            prefs.edit().putLong(KEY_REGISTERED_MS, System.currentTimeMillis()).apply()
            LoggingInterceptor.logInfo("USDID", "registration complete")
            return RegistrationResult(true, "registered")
        }
        return RegistrationResult(false, "http=${response.code()} success=$success $summary")
    }

    private fun readBody(response: Response<ResponseBody>): String = runCatching {
        response.body()?.string() ?: response.errorBody()?.string() ?: ""
    }.getOrDefault("")

    private fun parseSuccess(body: String): Boolean {
        val root = parseObject(body) ?: return false
        val data = root["data"] as? JsonObject ?: return false
        val entry = data.entries.firstOrNull { it.key.contains("usdid_registration") }
            ?.value as? JsonObject ?: return false
        return (entry["success"] as? JsonPrimitive)?.contentOrNull?.equals("true", true) == true
    }

    private fun summarizeResponse(body: String): String {
        if (body.isBlank()) return "body=empty"
        val root = parseObject(body) ?: return "body=non-json len=${body.length}"
        val parts = mutableListOf<String>()
        val data = root["data"] as? JsonObject
        if (data != null) {
            val keys = data.keys.joinToString(",") { key ->
                if (key.length <= 100 && key.matches(Regex("[A-Za-z0-9_$().:\\[\\]-]+"))) key else "<field>"
            }
            parts += "data_keys=[$keys]"
            val entry = data.entries.firstOrNull { it.key.contains("usdid_registration") }
                ?.value as? JsonObject
            if (entry != null) {
                val success = (entry["success"] as? JsonPrimitive)?.contentOrNull
                val error = (entry["error_message"] as? JsonPrimitive)?.contentOrNull
                val entId = (entry["usdid_ent_id"] as? JsonPrimitive)?.contentOrNull
                val jti = (entry["jti"] as? JsonPrimitive)?.contentOrNull
                parts += "success=$success"
                if (!error.isNullOrBlank()) {
                    parts += "error_message=${LoggingInterceptor.redact(error).replace(Regex("\\s+"), " ").take(240)}"
                }
                parts += "usdid_ent_id_len=${entId?.length ?: 0}"
                parts += "jti_present=${!jti.isNullOrBlank()}"
            }
        } else {
            parts += "data=absent"
        }
        val errors = root["errors"] as? JsonArray
        if (errors != null && errors.isNotEmpty()) {
            val messages = errors.take(3).map { element ->
                val obj = element as? JsonObject
                val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull ?: "unknown_error"
                val code = ((obj?.get("extensions") as? JsonObject)?.get("code") as? JsonPrimitive)
                    ?.contentOrNull
                val safe = LoggingInterceptor.redact(message)
                    .replace(Regex("\\s+"), " ").trim().take(280)
                if (code != null && code.matches(Regex("[A-Za-z0-9_.-]{1,40}"))) {
                    "code=$code message=$safe"
                } else {
                    "message=$safe"
                }
            }
            parts += "errors(${errors.size})=[${messages.joinToString(" | ")}]"
        } else {
            parts += "errors=none"
        }
        return parts.joinToString(" ")
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun safeException(error: Throwable): String =
        LoggingInterceptor.redact("${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            .replace(Regex("\\s+"), " ").take(220)

    companion object {
        private const val PREFS_NAME = "aetherion_zca"
        private const val KEY_REGISTERED_MS = "usdid_registered_ms"
        private const val REGISTRATION_TTL_MS = 7L * 24 * 60 * 60 * 1000
        private const val TOKEN_TTL_SECONDS = 3600L

        internal fun buildRegistrationToken(
            usdidId: String,
            publicKeyEncoded: ByteArray,
            nowSeconds: Long,
            ttlSeconds: Long,
            appId: String,
            signer: (ByteArray) -> ByteArray?
        ): String? {
            val stdPub = Base64.getEncoder().encodeToString(publicKeyEncoded)
            val kid = encodeB64UrlNoPad(
                MessageDigest.getInstance("SHA-256").digest(stdPub.toByteArray(Charsets.UTF_8))
            )
            val protectedJson = buildJsonObject {
                put("typ", "JWT")
                put("alg", "ES256")
                put("kid", kid)
                put("aid", appId)
                put("ver", "1")
            }.toString()
            val payloadJson = buildJsonObject {
                put("sub", usdidId)
                put("iat", nowSeconds)
                put("aud", appId)
                put("exp", nowSeconds + ttlSeconds)
                put("pub", stdPub)
                put("alg", "ES256")
            }.toString()
            val protectedB64 = encodeB64UrlNoPad(protectedJson.toByteArray(Charsets.UTF_8))
            val payloadB64 = encodeB64UrlNoPad(payloadJson.toByteArray(Charsets.UTF_8))
            val signatureBytes = signer("$protectedB64.$payloadB64".toByteArray(Charsets.US_ASCII))
                ?: return null
            val signatureB64 = encodeB64UrlNoPad(signatureBytes)
            val jws = buildJsonObject {
                put("payload", payloadB64)
                putJsonArray("signatures") {
                    add(
                        buildJsonObject {
                            put("protected", protectedB64)
                            put("signature", signatureB64)
                        }
                    )
                }
            }.toString()
            return encodeB64UrlNoPad(jws.toByteArray(Charsets.UTF_8))
        }

        private fun encodeB64UrlNoPad(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
