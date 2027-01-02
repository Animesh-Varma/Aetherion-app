package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ExternalJsonHttpResponse(
    val httpCode: Int,
    val body: String,
    val truncated: Boolean = false
)

interface ExternalJsonTransport {
    suspend fun get(url: String): ExternalJsonHttpResponse
}

class OkHttpExternalJsonTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : ExternalJsonTransport {
    override suspend fun get(url: String): ExternalJsonHttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (body == null) {
                ExternalJsonHttpResponse(response.code, "")
            } else {
                val bytes = body.bytes()
                if (bytes.size > MAX_RESPONSE_BYTES) {
                    ExternalJsonHttpResponse(response.code, "", truncated = true)
                } else {
                    ExternalJsonHttpResponse(response.code, bytes.toString(Charsets.UTF_8))
                }
            }
        }
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 256 * 1024
    }
}

data class ExternalJsonResult(
    val ok: Boolean,
    val json: JsonElement? = null,
    val errorMessage: String? = null
)

/**
 * Exact-host URL validation shared by plugin external clients. Only HTTPS on the default port
 * 443, no userinfo, and an exact lowercase host match are accepted. Redirects are refused by
 * the transport and non-2xx responses are rejected by the callers.
 */
internal object ExternalUrlPolicy {
    fun validate(rawUrl: String, allowedHosts: Set<String>): Pair<HttpUrl?, String?> {
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return null to "Invalid URL."
        if (url.scheme != "https" || url.port != 443) {
            return null to "URL is not allowed."
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return null to "URL is not allowed."
        }
        val normalizedAllowed = allowedHosts.map { it.lowercase(Locale.ROOT) }.toSet()
        val host = url.host.lowercase(Locale.ROOT)
        if (host !in normalizedAllowed) {
            return null to "URL is not allowed."
        }
        return url to null
    }
}

/**
 * Small host-allowlisted external JSON client for plugins. Never logs URLs, query strings, API
 * keys or response bodies; redirects, plain HTTP, non-default ports and host mismatches are
 * refused. Plugins pass their granted exact hosts per request; no global allowlist is baked in.
 */
class ExternalJsonClient(
    private val transport: ExternalJsonTransport,
    private val allowedHosts: Set<String> = emptySet()
) {
    private val json = Json

    suspend fun getJson(
        rawUrl: String,
        allowedHosts: Set<String> = this.allowedHosts
    ): ExternalJsonResult {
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
        val parsedElement = runCatching { json.parseToJsonElement(response.body) }.getOrNull()
            ?: return failure(INVALID_RESPONSE)
        if (parsedElement !is kotlinx.serialization.json.JsonObject &&
            parsedElement !is kotlinx.serialization.json.JsonArray
        ) {
            return failure(INVALID_RESPONSE)
        }
        return ExternalJsonResult(ok = true, json = parsedElement)
    }

    private fun failure(message: String) = ExternalJsonResult(ok = false, errorMessage = message)

    companion object {
        const val INVALID_URL = "Invalid URL."
        const val NOT_ALLOWED = "URL is not allowed."
        const val REQUEST_FAILED = "External request failed."
        const val RESPONSE_TOO_LARGE = "External response was too large."
        const val INVALID_RESPONSE = "External response was not valid JSON."
    }
}
