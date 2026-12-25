package dev.animeshvarma.aetherion.network.interceptors

import io.airlift.compress.zstd.ZstdOutputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

class ZstdCompressionInterceptorTest {

    private val interceptor = ZstdCompressionInterceptor(
        ZstdDecoder { input -> io.airlift.compress.zstd.ZstdInputStream(input) }
    )

    private fun zstdCompress(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZstdOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun gzipCompress(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun response(
        url: String,
        body: ByteArray,
        contentEncoding: String,
        contentType: String = "application/json"
    ): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Content-Encoding", contentEncoding)
        .header("Content-Length", body.size.toString())
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun firstPartyRequestGetsZstdEncodingAndOtherHostsStayGzipFallback() {
        val firstParty = Request.Builder().url("https://i.instagram.com/api/v1/accounts/current_user/").build()
        assertEquals("zstd", interceptor.withAcceptEncoding(firstParty).header("Accept-Encoding"))
        val other = Request.Builder().url("https://cdn.example.test/image").build()
        assertNull(interceptor.withAcceptEncoding(other).header("Accept-Encoding"))
    }

    @Test
    fun decodesSyntheticZstdResponseAndRemovesEncodingHeaders() {
        val original = "{\"status\":\"ok\",\"items\":[1,2,3]}".toByteArray()
        val compressed = zstdCompress(original)
        val decoded = interceptor.decodeResponse(
            response("https://i.instagram.com/api/v1/accounts/current_user/", compressed, "zstd")
        )
        assertNull(decoded.header("Content-Encoding"))
        assertNull(decoded.header("Content-Length"))
        assertEquals(-1L, decoded.body!!.contentLength())
        assertEquals(String(original), decoded.body!!.string())
    }

    @Test
    fun decodesSyntheticGzipFallbackResponse() {
        val original = "{\"gzip\":true}".toByteArray()
        val compressed = gzipCompress(original)
        val decoded = interceptor.decodeResponse(
            response("https://i.instagram.com/api/v1/accounts/current_user/", compressed, "gzip")
        )
        assertNull(decoded.header("Content-Encoding"))
        assertEquals(String(original), decoded.body!!.string())
    }

    @Test
    fun leavesUnencodedResponseUntouched() {
        val original = "plain-response".toByteArray()
        val unencoded = Response.Builder()
            .request(Request.Builder().url("https://i.instagram.com/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(original.toResponseBody("text/plain".toMediaType()))
            .build()
        val decoded = interceptor.decodeResponse(unencoded)
        assertEquals(String(original), decoded.body!!.string())
    }

    @Test
    fun unknownEncodingIsNotDecodedOrStripped() {
        val original = "bright".toByteArray()
        val response = response("https://i.instagram.com/", original, "br")
        val decoded = interceptor.decodeResponse(response)
        assertEquals("br", decoded.header("Content-Encoding"))
        assertEquals(String(original), decoded.body!!.string())
    }

    @Test
    fun truncatedZstdPayloadFailsOnlyWhenBodyIsReadNotAtWrapTime() {
        val corrupted = byteArrayOf(0x28, 0xb5.toByte(), 0x2f, 0xfd.toByte())
        val decoded = interceptor.decodeResponse(
            response("https://i.instagram.com/", corrupted, "zstd")
        )
        try {
            decoded.body!!.string()
            throw AssertionError("expected decode failure")
        } catch (_: IOException) {
            // Expected synthetic corruption path.
        }
    }
}
