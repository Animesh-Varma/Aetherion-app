package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor

data class MobileConfigProbeResult(
    val statusCode: Int,
    val bodyKind: String,
    val bodyLength: Int,
    val headersReady: Boolean,
    val transportError: Boolean = false,
    val outcome: String
)

/**
 * Debug-only, single read-only POST to `/api/v1/launcher/mobileconfig/`.
 * Never logs raw response bodies, config values, tokens or cookies.
 */
class MobileConfigProbeClient(
    private val apiClient: InstagramApiClient,
    private val mobileConfigStore: MobileConfigStore
) {
    suspend fun runProbe(): MobileConfigProbeResult {
        LoggingInterceptor.logInfo("MOBILECONFIG", "debug_probe_started=true")
        val response = runCatching { apiClient.probeMobileConfig() }.getOrElse { error ->
            LoggingInterceptor.logInfo(
                "MOBILECONFIG",
                "probe_transport_error=${error.javaClass.simpleName}"
            )
            return MobileConfigProbeResult(
                statusCode = 0,
                bodyKind = "none",
                bodyLength = 0,
                headersReady = false,
                transportError = true,
                outcome = "transport_error"
            )
        }
        val code = response.code()
        val contentType = response.headers()["content-type"]
        val body = apiClient.readRawBytes(response)
        val inspection = MobileConfigParser.inspect(body, contentType)
        val headersReady = if (code in 200..299 && inspection.bodyKind == "json") {
            mobileConfigStore.update(inspection.values)
            mobileConfigStore.tdV2Config() != null || mobileConfigStore.congestionHeader() != null
        } else {
            false
        }
        val outcome = when {
            code in 200..299 && headersReady -> "headers_ready"
            code in 200..299 -> "parsed_no_plain_target_values"
            code == 429 -> "http_429_stop"
            code == 401 || code == 403 -> "auth_or_forbidden_stop"
            else -> "http_status_$code"
        }
        LoggingInterceptor.logSanitizedDiagnostic(
            "MOBILECONFIG",
            inspection.sanitizedSummary(code, headersReady) + " outcome=$outcome"
        )
        return MobileConfigProbeResult(
            statusCode = code,
            bodyKind = inspection.bodyKind,
            bodyLength = inspection.bodyLength,
            headersReady = headersReady,
            outcome = outcome
        )
    }
}
