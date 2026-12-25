package dev.animeshvarma.aetherion.network.interceptors

import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalHeaderOrderTest {

    @Test
    fun capturedHeaderBlocksHaveExpectedSizesAndBoundaries() {
        assertEquals(48, CanonicalHeaderOrder.APP_HEADERS.size)
        assertEquals(13, CanonicalHeaderOrder.TRANSPORT_HEADERS.size)
        assertEquals("accept-language", CanonicalHeaderOrder.APP_HEADERS.first())
        assertEquals("x-tigon-is-retry", CanonicalHeaderOrder.APP_HEADERS.last())
        assertEquals("accept-encoding", CanonicalHeaderOrder.TRANSPORT_HEADERS.first())
        assertEquals("x-meta-tasos-radio-metrics", CanonicalHeaderOrder.TRANSPORT_HEADERS.last())
    }

    @Test
    fun canonicalizeOrdersAppBlockThenTransportBlockThenUnknownHeaders() {
        val names = listOf(
            "x-fb-http-engine",
            "x-meta-tasos-dcc-constraint",
            "user-agent",
            "x-tigon-is-retry",
            "x-fb-appnetsession-sid",
            "content-length",
            "accept-language",
            "accept-encoding",
            "x-fb-appnetsession-nid",
            "x-ig-nav-chain",
            "x-fb-conn-uuid-client",
            "x-fb-session-private",
            "x-fb-session-id",
            "host",
            "x-fb-tasos-td-v2-config",
            "x-meta-tasos-congestion-config",
            "x-meta-tasos-radio-metrics"
        )
        val builder = Headers.Builder()
        names.forEachIndexed { index, name -> builder.add(name, "v$index") }
        val canonical = CanonicalHeaderOrder.canonicalize(builder.build())
        val resultNames = (0 until canonical.size).map { canonical.name(it).lowercase() }

        val expected = CanonicalHeaderOrder.APP_HEADERS.filter { it in names } +
            CanonicalHeaderOrder.TRANSPORT_HEADERS.filter { it in names } +
            listOf("host")
        assertEquals(expected, resultNames)

        // App block precedes transport block; transport block is alphabetically ordered.
        val transportStart = expected.indexOf("accept-encoding")
        val appEnd = expected.take(transportStart)
        assertEquals(
            CanonicalHeaderOrder.APP_HEADERS.filter { it in names },
            appEnd
        )
        val transport = resultNames.subList(transportStart, expected.lastIndex)
        assertEquals(transport.sorted(), transport)
    }

    @Test
    fun canonicalizePreservesAbsentOpaqueConfigHeadersAsAbsent() {
        val headers = Headers.Builder()
            .add("user-agent", "test")
            .add("x-fb-session-id", "nid=AAAAAAAAAAAA;nc=0;fc=0;bc=0;")
            .add("x-fb-http-engine", "Tigon/MNS/TCP")
            .build()
        val result = CanonicalHeaderOrder.canonicalize(headers)
        val names = (0 until result.size).map { result.name(it).lowercase() }
        assertEquals(listOf("user-agent", "x-fb-http-engine", "x-fb-session-id"), names)
        assertTrue(result["x-fb-tasos-td-v2-config"] == null)
        assertTrue(result["x-meta-tasos-congestion-config"] == null)
        assertTrue(result["x-meta-tasos-radio-metrics"] == null)
    }

    @Test
    fun canonicalizeKeepsRepeatedHeaderValuesInOrder() {
        val headers = Headers.Builder()
            .add("x-pigeon-session-id", "second")
            .add("accept-language", "en-US")
            .add("x-pigeon-session-id", "first")
            .build()
        val result = CanonicalHeaderOrder.canonicalize(headers)
        assertEquals(listOf("second", "first"), result.values("x-pigeon-session-id"))
    }
}
