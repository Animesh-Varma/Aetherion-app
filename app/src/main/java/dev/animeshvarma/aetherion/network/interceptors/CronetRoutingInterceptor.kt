package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.network.CronetRequestExecutor
import dev.animeshvarma.aetherion.network.CronetUnavailableException
import dev.animeshvarma.aetherion.util.BandwidthTracker
import dev.animeshvarma.aetherion.util.Constants
import dev.animeshvarma.aetherion.util.TigonHeaderState
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Routes first-party Instagram/Facebook API requests through Cronet and keeps non-first-party
 * hosts (for example image CDNs) on the OkHttp network path. If the Cronet engine is
 * unavailable before a request is sent, falls back to the existing OkHttp path once.
 */
internal class CronetRoutingInterceptor(
    private val transport: CronetRequestExecutor,
    private val bandwidthTracker: BandwidthTracker
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!shouldUseCronet(request.url.host)) {
            return chain.proceed(request)
        }
        val canonicalRequest = request.newBuilder()
            .headers(CanonicalHeaderOrder.canonicalize(request.headers))
            .build()
        val startNs = System.nanoTime()
        val response = try {
            transport.execute(
                request = canonicalRequest,
                timeoutMillis = timeoutMillis(chain),
                isCanceled = { chain.call().isCanceled() }
            )
        } catch (_: CronetUnavailableException) {
            return chain.proceed(request)
        }
        val contentLength = response.header("content-length")?.toLongOrNull()
            ?: response.body?.contentLength()?.takeIf { it >= 0L }
            ?: 0L
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        if (contentLength > 0L) {
            bandwidthTracker.onSample(contentLength, elapsedMs)
        }
        return response
    }

    internal fun timeoutMillis(chain: Interceptor.Chain): Long {
        val timeoutMillis = maxOf(
            chain.connectTimeoutMillis(),
            chain.readTimeoutMillis(),
            chain.writeTimeoutMillis()
        ).toLong()
        if (timeoutMillis > 0L) return timeoutMillis
        return TimeUnit.SECONDS.toMillis(Constants.REQUEST_TIMEOUT_SECONDS)
    }

    companion object {
        internal fun shouldUseCronet(host: String): Boolean =
            TigonHeaderState.isFirstPartyHost(host)
    }
}
