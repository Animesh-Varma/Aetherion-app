package dev.animeshvarma.aetherion.network

import android.content.Context
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.NetworkException
import org.chromium.net.UploadDataProvider
import org.chromium.net.UploadDataSink
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

interface CronetRequestExecutor {
    fun execute(
        request: Request,
        timeoutMillis: Long,
        isCanceled: () -> Boolean
    ): Response
}

class CronetUnavailableException : IOException(CronetErrorMessages.UNAVAILABLE)

internal class CronetTransportException(message: String) : IOException(message)

internal object CronetErrorMessages {
    const val CANCELED = "Network request canceled."
    const val TIMED_OUT = "Network request timed out."
    const val UNAVAILABLE = "Secure transport unavailable."
    const val SETUP_FAILED = "Network request failed to start."
    const val REQUEST_FAILED = "Network request failed."
    const val RESPONSE_TOO_LARGE = "Network response too large."
    const val UPLOAD_FAILED = "Network upload failed."
    const val HOST_LOOKUP_FAILED = "Network host lookup failed."
    const val NETWORK_UNAVAILABLE = "Network unavailable."
    const val CONNECTION_CLOSED = "Network connection closed."
    const val CONNECTION_REFUSED = "Network connection refused."

    fun messageFor(error: Throwable): String = when (error) {
        is CronetTransportException -> error.message ?: REQUEST_FAILED
        is NetworkException -> messageForNetworkErrorCode(error.errorCode)
        else -> REQUEST_FAILED
    }

    fun messageForNetworkErrorCode(code: Int): String = when (code) {
        NetworkException.ERROR_TIMED_OUT,
        NetworkException.ERROR_CONNECTION_TIMED_OUT -> TIMED_OUT
        NetworkException.ERROR_HOSTNAME_NOT_RESOLVED -> HOST_LOOKUP_FAILED
        NetworkException.ERROR_INTERNET_DISCONNECTED,
        NetworkException.ERROR_ADDRESS_UNREACHABLE -> NETWORK_UNAVAILABLE
        NetworkException.ERROR_CONNECTION_CLOSED,
        NetworkException.ERROR_CONNECTION_RESET -> CONNECTION_CLOSED
        NetworkException.ERROR_CONNECTION_REFUSED -> CONNECTION_REFUSED
        else -> REQUEST_FAILED
    }
}

internal object CronetHeaderCodec {
    private val FORBIDDEN_REQUEST_HEADERS = setOf(
        "accept-encoding", "content-length", "host", "connection", "upgrade",
        "proxy-connection", "transfer-encoding", "keep-alive", "te"
    )

    fun requestHeaders(headers: Headers): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>(headers.size)
        for (index in 0 until headers.size) {
            val name = headers.name(index)
            if (name.lowercase(Locale.ROOT) in FORBIDDEN_REQUEST_HEADERS) continue
            result += name to headers.value(index)
        }
        return result
    }

    fun responseHeaders(entries: List<Pair<String, String>>): Headers {
        val hasContentEncoding = entries.any { (name, _) ->
            name.equals("content-encoding", ignoreCase = true)
        }
        val builder = Headers.Builder()
        for ((name, value) in entries) {
            if (name.isBlank() || name.startsWith(":")) continue
            val lower = name.lowercase(Locale.ROOT)
            if (hasContentEncoding && (lower == "content-encoding" || lower == "content-length")) {
                continue
            }
            builder.add(name, value)
        }
        return builder.build()
    }
}

internal class CronetUploadDataProvider(private val bytes: ByteArray) : UploadDataProvider() {
    private var offset = 0

    override fun getLength(): Long = bytes.size.toLong()

    @Synchronized
    override fun read(sink: UploadDataSink, buffer: ByteBuffer) {
        try {
            val remaining = (bytes.size - offset).coerceAtLeast(0)
            val count = minOf(buffer.remaining(), remaining).coerceAtLeast(0)
            if (count > 0) {
                buffer.put(bytes, offset, count)
                offset += count
            }
            // Known-length uploads must always report finalChunk=false; Cronet completes the
            // upload after getLength() bytes have been supplied.
            sink.onReadSucceeded(false)
        } catch (_: Throwable) {
            runCatching { sink.onReadError(IOException(CronetErrorMessages.UPLOAD_FAILED)) }
        }
    }

    @Synchronized
    override fun rewind(sink: UploadDataSink) {
        try {
            offset = 0
            sink.onRewindSucceeded()
        } catch (_: Throwable) {
            runCatching { sink.onRewindError(IOException(CronetErrorMessages.UPLOAD_FAILED)) }
        }
    }
}

internal fun mapCronetProtocol(negotiatedProtocol: String?): Protocol =
    when (negotiatedProtocol?.lowercase(Locale.ROOT)) {
        "h2" -> Protocol.HTTP_2
        "h3", "quic" -> Protocol.QUIC
        "http/1.1" -> Protocol.HTTP_1_1
        "http/1.0" -> Protocol.HTTP_1_0
        else -> Protocol.HTTP_1_1
    }

class CronetTransport(
    context: Context,
    private val userAgent: String
) : CronetRequestExecutor, AutoCloseable {
    private val appContext = context.applicationContext
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aetherion-cronet").apply { isDaemon = true }
    }

    @Volatile
    private var engine: CronetEngine? = null
    @Volatile
    private var closed = false
    @Volatile
    private var unavailableLogged = false

    private fun engineOrNull(): CronetEngine? {
        if (closed) return null
        engine?.let { return it }
        synchronized(this) {
            if (closed) return null
            engine?.let { return it }
            return try {
                val built = CronetEngine.Builder(appContext)
                    .setUserAgent(userAgent)
                    .enableHttp2(true)
                    .enableQuic(true)
                    .enableBrotli(true)
                    .enableHttpCache(CronetEngine.Builder.HTTP_CACHE_DISABLED, 0)
                    .build()
                engine = built
                LoggingInterceptor.logInfo("CRONET", "engine ready http2=true quic=true")
                built
            } catch (_: Throwable) {
                if (!unavailableLogged) {
                    unavailableLogged = true
                    LoggingInterceptor.logInfo("CRONET", "engine unavailable fallback=okhttp")
                }
                null
            }
        }
    }

    override fun execute(
        request: Request,
        timeoutMillis: Long,
        isCanceled: () -> Boolean
    ): Response {
        val cronet = engineOrNull() ?: throw CronetUnavailableException()
        val bodyBytes = try {
            request.body?.let { body ->
                val buffer = Buffer()
                body.writeTo(buffer)
                buffer.readByteArray()
            } ?: ByteArray(0)
        } catch (_: Throwable) {
            throw CronetTransportException(CronetErrorMessages.REQUEST_FAILED)
        }

        val sentAtMillis = System.currentTimeMillis()
        val callback = CronetCallback()
        val urlRequest: UrlRequest = try {
            val builder = cronet.newUrlRequestBuilder(
                request.url.toString(),
                callback,
                executor
            )
                .setHttpMethod(request.method)
                .disableCache()
            CronetHeaderCodec.requestHeaders(request.headers).forEach { (name, value) ->
                builder.addHeader(name, value)
            }
            if (request.body != null) {
                builder.setUploadDataProvider(CronetUploadDataProvider(bodyBytes), executor)
            }
            builder.build().also {
                callback.request = it
                it.start()
            }
        } catch (_: Throwable) {
            throw CronetTransportException(CronetErrorMessages.SETUP_FAILED)
        }

        val deadlineNanos = System.nanoTime() + timeoutMillis.coerceAtLeast(1L) * 1_000_000L
        while (true) {
            if (isCanceled()) {
                runCatching { urlRequest.cancel() }
                throw CronetTransportException(CronetErrorMessages.CANCELED)
            }
            val remainingNanos = deadlineNanos - System.nanoTime()
            if (remainingNanos <= 0L) {
                runCatching { urlRequest.cancel() }
                throw SocketTimeoutException(CronetErrorMessages.TIMED_OUT)
            }
            val waitMillis = minOf(100L, TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(1L))
            if (callback.latch.await(waitMillis, TimeUnit.MILLISECONDS)) break
        }

        callback.error?.let { error ->
            throw when (error) {
                is CronetTransportException -> error
                else -> CronetTransportException(CronetErrorMessages.messageFor(error))
            }
        }
        val info = callback.responseInfo ?: throw CronetTransportException(CronetErrorMessages.REQUEST_FAILED)
        val headers = CronetHeaderCodec.responseHeaders(
            info.allHeadersAsList.map { it.key to it.value }
        )
        val contentType = headers["content-type"]?.toMediaTypeOrNull()
        return Response.Builder()
            .request(request)
            .protocol(mapCronetProtocol(info.negotiatedProtocol))
            .code(info.httpStatusCode)
            .message(info.httpStatusText)
            .headers(headers)
            .body(callback.body.toResponseBody(contentType))
            .sentRequestAtMillis(sentAtMillis)
            .receivedResponseAtMillis(System.currentTimeMillis())
            .build()
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            runCatching { engine?.shutdown() }
            engine = null
            executor.shutdownNow()
        }
    }

    private class CronetCallback : UrlRequest.Callback() {
        val latch = CountDownLatch(1)

        @Volatile
        var request: UrlRequest? = null

        @Volatile
        var responseInfo: UrlResponseInfo? = null

        @Volatile
        var body: ByteArray = ByteArray(0)

        @Volatile
        var error: Throwable? = null

        private val bodyOut = ByteArrayOutputStream()
        private val completed = AtomicBoolean(false)
        private var redirectCount = 0

        private fun fail(request: UrlRequest?, failure: Throwable) {
            if (completed.compareAndSet(false, true)) {
                error = failure
                runCatching { request?.cancel() }
                latch.countDown()
            }
        }

        override fun onRedirectReceived(
            request: UrlRequest,
            info: UrlResponseInfo,
            newLocationUrl: String
        ) {
            try {
                redirectCount++
                if (redirectCount > MAX_REDIRECTS) {
                    fail(request, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
                    return
                }
                request.followRedirect()
            } catch (_: Throwable) {
                fail(request, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }

        override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
            try {
                responseInfo = info
                request.read(ByteBuffer.allocateDirect(READ_BUFFER_BYTES))
            } catch (_: Throwable) {
                fail(request, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }

        override fun onReadCompleted(
            request: UrlRequest,
            info: UrlResponseInfo,
            byteBuffer: ByteBuffer
        ) {
            try {
                byteBuffer.flip()
                val count = byteBuffer.remaining()
                if (count > 0) {
                    if (bodyOut.size() + count > MAX_RESPONSE_BYTES) {
                        fail(request, CronetTransportException(CronetErrorMessages.RESPONSE_TOO_LARGE))
                        return
                    }
                    val chunk = ByteArray(count)
                    byteBuffer.get(chunk)
                    bodyOut.write(chunk)
                }
                byteBuffer.clear()
                request.read(byteBuffer)
            } catch (_: Throwable) {
                fail(request, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }

        override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
            try {
                responseInfo = info
                body = bodyOut.toByteArray()
                if (completed.compareAndSet(false, true)) latch.countDown()
            } catch (_: Throwable) {
                fail(null, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }

        override fun onFailed(
            request: UrlRequest,
            info: UrlResponseInfo?,
            error: CronetException
        ) {
            try {
                responseInfo = info
                this.error = CronetTransportException(CronetErrorMessages.messageFor(error))
                if (completed.compareAndSet(false, true)) latch.countDown()
            } catch (_: Throwable) {
                fail(null, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }

        override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
            try {
                responseInfo = info
                error = CronetTransportException(CronetErrorMessages.CANCELED)
                if (completed.compareAndSet(false, true)) latch.countDown()
            } catch (_: Throwable) {
                fail(null, CronetTransportException(CronetErrorMessages.REQUEST_FAILED))
            }
        }
    }

    companion object {
        private const val READ_BUFFER_BYTES = 64 * 1024
        private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
        private const val MAX_REDIRECTS = 5
    }
}
