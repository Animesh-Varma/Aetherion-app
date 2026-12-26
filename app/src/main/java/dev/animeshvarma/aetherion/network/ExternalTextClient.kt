package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class ExternalTextResult(
    val ok: Boolean,
    val text: String? = null,
    val errorMessage: String? = null
)

/**
 * Small allowlisted external plain-text/XML client for plugins (e.g. public Last.fm RSS feeds).
 * Never logs URLs, query strings, credentials or response bodies; redirects and plain HTTP are
 * refused and responses are capped.
 */
class ExternalTextClient(
    private val transport: ExternalJsonTransport,
    private val allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS
) {
    suspend fun getText(rawUrl: String): ExternalTextResult {
        val trimmed = rawUrl.trim()
        val url = trimmed.toHttpUrlOrNull() ?: return failure(INVALID_URL)
        if (url.scheme != "https" || url.host.lowercase() !in allowedHosts) {
            return failure(NOT_ALLOWED)
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return failure(NOT_ALLOWED)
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
        val DEFAULT_ALLOWED_HOSTS = setOf("lfm.xiffy.nl")
    }
}
