package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.CancellationException

data class ExternalTextResult(
    val ok: Boolean,
    val text: String? = null,
    val errorMessage: String? = null
)

/**
 * Small exact-host plain-text/XML client for plugins (e.g. public Last.fm RSS feeds). Never logs
 * URLs, query strings, credentials or response bodies; redirects, plain HTTP, non-default ports
 * and host mismatches are refused and responses are capped. Plugins pass their granted exact
 * hosts per request; no global allowlist is baked in.
 */
class ExternalTextClient(
    private val transport: ExternalJsonTransport,
    private val allowedHosts: Set<String> = emptySet()
) {
    suspend fun getText(
        rawUrl: String,
        allowedHosts: Set<String> = this.allowedHosts
    ): ExternalTextResult {
        val (url, error) = ExternalUrlPolicy.validate(rawUrl, allowedHosts)
        if (url == null) {
            return failure(error ?: INVALID_URL)
        }
        val response = try {
            transport.get(url.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return failure(REQUEST_FAILED)
        }
        if (response.truncated || response.body.length > OkHttpExternalJsonTransport.MAX_RESPONSE_BYTES) {
            return failure(RESPONSE_TOO_LARGE)
        }
        if (response.httpCode !in 200..299) {
            return failure(REQUEST_FAILED)
        }
        if (response.body.isBlank()) {
            return failure(INVALID_RESPONSE)
        }
        return ExternalTextResult(ok = true, text = response.body)
    }

    private fun failure(message: String) = ExternalTextResult(ok = false, errorMessage = message)

    companion object {
        const val INVALID_URL = "Invalid URL."
        const val NOT_ALLOWED = "URL is not allowed."
        const val REQUEST_FAILED = "External request failed."
        const val RESPONSE_TOO_LARGE = "External response was too large."
        const val INVALID_RESPONSE = "External response was empty."
    }
}
