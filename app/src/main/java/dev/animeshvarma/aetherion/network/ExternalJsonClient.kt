package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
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
 * Small allowlisted external JSON client for plugins. Never logs URLs, query strings, API keys
 * or response bodies; redirects and plain HTTP are refused.
 */
class ExternalJsonClient(
    private val transport: ExternalJsonTransport,
    private val allowedHosts: Set<String> = DEFAULT_ALLOWED_HOSTS
) {
    private val json = Json

    suspend fun getJson(rawUrl: String): ExternalJsonResult {
        val trimmed = rawUrl.trim()
        val url = trimmed.toHttpUrlOrNull()
            ?: return failure(INVALID_URL)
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
        val DEFAULT_ALLOWED_HOSTS = setOf("ws.audioscrobbler.com")
    }
}
