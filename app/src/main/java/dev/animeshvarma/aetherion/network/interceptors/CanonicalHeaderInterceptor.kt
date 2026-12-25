package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.util.BandwidthTracker
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale

/**
 * Canonical v460 wire header order:
 * 48 application-layer headers in captured insertion order, then the transport headers
 * alphabetically. Headers outside those known sets (for example Host/Connection added by OkHttp)
 * are preserved after the canonical blocks.
 */
internal object CanonicalHeaderOrder {
    val APP_HEADERS: List<String> = listOf(
        "accept-language",
        "content-type",
        "ig-intended-user-id",
        "priority",
        "x-bloks-is-layout-rtl",
        "x-bloks-prism-button-version",
        "x-bloks-prism-colors-enabled",
        "x-bloks-prism-extended-palette-gray",
        "x-bloks-prism-extended-palette-indigo",
        "x-bloks-prism-extended-palette-polish-enabled",
        "x-bloks-prism-extended-palette-red",
        "x-bloks-prism-extended-palette-rest-of-colors",
        "x-bloks-prism-font-enabled",
        "x-bloks-prism-indigo-link-version",
        "x-bloks-version-id",
        "x-fb-client-ip",
        "x-fb-connection-type",
        "x-fb-friendly-name",
        "x-fb-network-properties",
        "x-fb-request-analytics-tags",
        "x-fb-server-cluster",
        "x-ig-android-id",
        "x-ig-app-id",
        "x-ig-app-locale",
        "x-ig-attest-params",
        "x-ig-bloks-serialize-payload",
        "x-ig-bandwidth-speed-kbps",
        "x-ig-bandwidth-totalbytes-b",
        "x-ig-bandwidth-totaltime-ms",
        "x-ig-client-endpoint",
        "x-ig-capabilities",
        "x-ig-connection-type",
        "x-ig-device-id",
        "x-ig-device-locale",
        "x-ig-family-device-id",
        "x-ig-is-adaptive-ui",
        "x-ig-is-foldable",
        "x-ig-mapped-locale",
        "x-ig-nav-chain",
        "x-ig-timezone-offset",
        "x-ig-www-claim",
        "x-mid",
        "x-meta-usdid",
        "x-meta-zca",
        "x-meta-zca2",
        "x-pigeon-rawclienttime",
        "x-pigeon-session-id",
        "x-tigon-is-retry"
    )

    val TRANSPORT_HEADERS: List<String> = listOf(
        "accept-encoding",
        "content-length",
        "user-agent",
        "x-fb-appnetsession-nid",
        "x-fb-appnetsession-sid",
        "x-fb-conn-uuid-client",
        "x-fb-http-engine",
        "x-fb-session-id",
        "x-fb-session-private",
        "x-fb-tasos-td-v2-config",
        "x-meta-tasos-congestion-config",
        "x-meta-tasos-dcc-constraint",
        "x-meta-tasos-radio-metrics"
    )

    fun canonicalize(headers: Headers): Headers {
        val grouped = LinkedHashMap<String, MutableList<String>>()
        for (index in 0 until headers.size) {
            val name = headers.name(index)
            val key = name.lowercase(Locale.ROOT)
            grouped.getOrPut(key) { mutableListOf() }.add(headers.value(index))
        }

        val builder = Headers.Builder()
        val emitted = mutableSetOf<String>()

        fun emit(name: String, lowerName: String) {
            grouped[lowerName]?.forEach { value -> builder.add(name, value) }
            emitted += lowerName
        }

        APP_HEADERS.forEach { emit(it, it) }
        TRANSPORT_HEADERS.forEach { emit(it, it) }
        grouped.forEach { (lowerName, values) ->
            if (lowerName !in emitted) {
                values.forEach { builder.add(lowerName, it) }
            }
        }
        return builder.build()
    }
}

class CanonicalHeaderInterceptor(
    private val bandwidthTracker: BandwidthTracker
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val canonicalRequest = request.newBuilder()
            .headers(CanonicalHeaderOrder.canonicalize(request.headers))
            .build()
        val startNs = System.nanoTime()
        val response = chain.proceed(canonicalRequest)
        val contentLength = response.header("content-length")?.toLongOrNull()
            ?: response.body?.contentLength()?.takeIf { it >= 0L }
            ?: 0L
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        if (contentLength > 0L) {
            bandwidthTracker.onSample(contentLength, elapsedMs)
        }
        return response
    }
}
