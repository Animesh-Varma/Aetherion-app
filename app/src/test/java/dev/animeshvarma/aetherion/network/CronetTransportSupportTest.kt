package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.interceptors.CronetRoutingInterceptor
import okhttp3.Headers
import okhttp3.Protocol
import org.chromium.net.NetworkException
import org.chromium.net.UploadDataSink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer

class CronetTransportSupportTest {

    @Test
    fun requestHeaderTranslationSkipsForbiddenTransportHeadersAndPreservesOrder() {
        val headers = Headers.Builder()
            .add("content-type", "application/x-www-form-urlencoded; charset=UTF-8")
            .add("authorization", "Bearer synthetic")
            .add("host", "i.instagram.com")
            .add("content-length", "321")
            .add("connection", "keep-alive")
            .add("accept-encoding", "zstd")
            .add("accept-language", "en-GB")
            .add("x-fb-session-id", "synthetic-session")
            .add("x-pigeon-session-id", "first")
            .add("x-pigeon-session-id", "second")
            .build()

        assertEquals(
            listOf(
                "content-type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "authorization" to "Bearer synthetic",
                "accept-language" to "en-GB",
                "x-fb-session-id" to "synthetic-session",
                "x-pigeon-session-id" to "first",
                "x-pigeon-session-id" to "second"
            ),
            CronetHeaderCodec.requestHeaders(headers)
        )
    }

    @Test
    fun responseHeaderNormalizationStripsStaleEncodingHeadersAfterCronetDecode() {
        val entries = listOf(
            ":status" to "200",
            "content-type" to "application/json; charset=utf-8",
            "content-encoding" to "gzip",
            "content-length" to "123",
            "x-ig-set-www-claim" to "synthetic-claim",
            "set-cookie" to "a=1",
            "set-cookie" to "b=2"
        )
        val headers = CronetHeaderCodec.responseHeaders(entries)
        assertNull(headers["content-encoding"])
        assertNull(headers["content-length"])
        assertEquals("application/json; charset=utf-8", headers["content-type"])
        assertEquals("synthetic-claim", headers["x-ig-set-www-claim"])
        assertEquals(listOf("a=1", "b=2"), headers.values("set-cookie"))
        assertEquals(
            listOf("content-type", "x-ig-set-www-claim", "set-cookie", "set-cookie"),
            (0 until headers.size).map { headers.name(it) }
        )

        val identity = CronetHeaderCodec.responseHeaders(
            listOf("content-type" to "text/plain", "content-length" to "5")
        )
        assertEquals("5", identity["content-length"])
        assertEquals("text/plain", identity["content-type"])
    }

    @Test
    fun uploadProviderUsesKnownLengthReadsAndSupportsRewind() {
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        val provider = CronetUploadDataProvider(payload)
        assertEquals(5L, provider.getLength())

        val sink = RecordingUploadSink()
        val collected = ArrayList<Byte>()
        for (capacity in listOf(2, 2, 2)) {
            val buffer = ByteBuffer.allocate(capacity)
            provider.read(sink, buffer)
            buffer.flip()
            while (buffer.hasRemaining()) collected += buffer.get()
        }
        assertArrayEquals(payload, collected.toByteArray())
        assertEquals(listOf(false, false, false), sink.readFinalChunks)
        assertNull(sink.readError)
        assertNull(sink.rewindError)

        provider.rewind(sink)
        assertTrue(sink.rewindSucceeded)
        val rewound = ByteBuffer.allocate(16)
        provider.read(sink, rewound)
        assertEquals(5, rewound.position())
        assertFalse(sink.readFinalChunks.last())
        val bytes = ByteArray(rewound.position())
        rewound.flip()
        rewound.get(bytes)
        assertArrayEquals(payload, bytes)
    }

    @Test
    fun sanitizedErrorMessagesMapNetworkFailuresWithoutRawMessages() {
        assertEquals(
            CronetErrorMessages.TIMED_OUT,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_TIMED_OUT)
        )
        assertEquals(
            CronetErrorMessages.TIMED_OUT,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_CONNECTION_TIMED_OUT)
        )
        assertEquals(
            CronetErrorMessages.HOST_LOOKUP_FAILED,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_HOSTNAME_NOT_RESOLVED)
        )
        assertEquals(
            CronetErrorMessages.NETWORK_UNAVAILABLE,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_INTERNET_DISCONNECTED)
        )
        assertEquals(
            CronetErrorMessages.CONNECTION_CLOSED,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_CONNECTION_CLOSED)
        )
        assertEquals(
            CronetErrorMessages.CONNECTION_REFUSED,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_CONNECTION_REFUSED)
        )
        assertEquals(
            CronetErrorMessages.REQUEST_FAILED,
            CronetErrorMessages.messageForNetworkErrorCode(NetworkException.ERROR_OTHER)
        )

        val secretLeak = IOException("https://i.instagram.com/secret?token=abc123")
        assertEquals(CronetErrorMessages.REQUEST_FAILED, CronetErrorMessages.messageFor(secretLeak))
        assertFalse(CronetErrorMessages.messageFor(secretLeak).contains("token"))
        assertFalse(CronetErrorMessages.messageFor(secretLeak).contains("instagram"))
    }

    @Test
    fun routingPolicyRoutesOnlyFirstPartyHostsThroughCronet() {
        assertTrue(CronetRoutingInterceptor.shouldUseCronet("i.instagram.com"))
        assertTrue(CronetRoutingInterceptor.shouldUseCronet("graph.instagram.com"))
        assertTrue(CronetRoutingInterceptor.shouldUseCronet("instagram.com"))
        assertTrue(CronetRoutingInterceptor.shouldUseCronet("www.facebook.com"))
        assertFalse(CronetRoutingInterceptor.shouldUseCronet("scontent.cdninstagram.com"))
        assertFalse(CronetRoutingInterceptor.shouldUseCronet("instagram.fbho1-2.fna.fbcdn.net"))
        assertFalse(CronetRoutingInterceptor.shouldUseCronet("example.com"))
    }

    @Test
    fun protocolMappingHandlesCronetNegotiatedProtocols() {
        assertEquals(Protocol.HTTP_2, mapCronetProtocol("h2"))
        assertEquals(Protocol.QUIC, mapCronetProtocol("h3"))
        assertEquals(Protocol.QUIC, mapCronetProtocol("quic"))
        assertEquals(Protocol.HTTP_1_1, mapCronetProtocol("http/1.1"))
        assertEquals(Protocol.HTTP_1_0, mapCronetProtocol("http/1.0"))
        assertEquals(Protocol.HTTP_1_1, mapCronetProtocol(null))
    }

    private class RecordingUploadSink : UploadDataSink() {
        val readFinalChunks = ArrayList<Boolean>()
        var readError: Exception? = null
        var rewindSucceeded = false
        var rewindError: Exception? = null

        override fun onReadSucceeded(finalChunk: Boolean) {
            readFinalChunks += finalChunk
        }

        override fun onReadError(e: Exception) {
            readError = e
        }

        override fun onRewindSucceeded() {
            rewindSucceeded = true
        }

        override fun onRewindError(e: Exception) {
            rewindError = e
        }
    }
}
