package dev.animeshvarma.aetherion.network.interceptors

import com.github.luben.zstd.ZstdInputStream
import dev.animeshvarma.aetherion.util.TigonHeaderState
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream

fun interface ZstdDecoder {
    fun decode(input: InputStream): InputStream
}

class ZstdJniDecoder : ZstdDecoder {
    override fun decode(input: InputStream): InputStream = ZstdInputStream(input)
}

/**
 * Adds `Accept-Encoding: zstd` for first-party Instagram requests and decodes zstd responses
 * (gzip responses remain supported as fallback). Other hosts keep OkHttp's normal gzip path.
 */
class ZstdCompressionInterceptor(
    private val zstdDecoder: ZstdDecoder = ZstdJniDecoder()
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = withAcceptEncoding(chain.request())
        val response = chain.proceed(request)
        return decodeResponse(response)
    }

    internal fun withAcceptEncoding(request: Request): Request {
        if (!TigonHeaderState.isFirstPartyHost(request.url.host)) return request
        return request.newBuilder().header("Accept-Encoding", "zstd").build()
    }

    internal fun decodeResponse(response: Response): Response {
        val encoding = response.header("Content-Encoding")
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?: return response
        val body = response.body ?: return response
        if (body.contentLength() == 0L) return response
        val decodedBody = when (encoding) {
            "zstd" -> wrapBody(body) { zstdDecoder.decode(it) }
            "gzip" -> wrapBody(body) { GZIPInputStream(it) }
            else -> return response
        } ?: return response
        val headers = response.headers.newBuilder()
            .removeAll("Content-Encoding")
            .removeAll("Content-Length")
            .build()
        return response.newBuilder()
            .headers(headers)
            .body(decodedBody)
            .build()
    }

    private fun wrapBody(
        body: ResponseBody,
        decoder: (InputStream) -> InputStream
    ): ResponseBody? = runCatching {
        DecodedResponseBody(body, decoder(body.source().inputStream()))
    }.getOrNull()

    private class DecodedResponseBody(
        private val delegate: ResponseBody,
        private val input: InputStream
    ) : ResponseBody() {
        private val decodedSource: BufferedSource by lazy { input.source().buffer() }

        override fun contentType() = delegate.contentType()
        override fun contentLength(): Long = -1L
        override fun source(): BufferedSource = decodedSource

        override fun close() {
            runCatching { decodedSource.close() }
            runCatching { input.close() }
            runCatching { delegate.close() }
        }
    }
}
