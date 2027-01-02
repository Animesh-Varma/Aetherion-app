package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.plugins.RawGithubTextFetcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalTextClientTest {

    private class FakeTransport(
        private val response: ExternalJsonHttpResponse
    ) : ExternalJsonTransport {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String): ExternalJsonHttpResponse {
            urls += url
            return response
        }
    }

    @Test
    fun allowlistRequiresHttpsDefaultPortExactHostAndNoCredentials() = runBlocking {
        val transport = FakeTransport(ExternalJsonHttpResponse(200, "<rss/>"))
        val client = ExternalTextClient(transport, allowedHosts = setOf("lfm.xiffy.nl"))
        listOf(
            "http://lfm.xiffy.nl/user",
            "https://ws.audioscrobbler.com/2.0/",
            "https://sub.lfm.xiffy.nl/user",
            "https://lfm.xiffy.nl.evil.test/user",
            "https://lfm.xiffy.nl:8443/user",
            "https://user:pass@lfm.xiffy.nl/user",
            "https://user@lfm.xiffy.nl/user",
            "not-a-url",
            ""
        ).forEach { url ->
            val result = client.getText(url)
            assertFalse(url, result.ok)
        }
        assertTrue(transport.urls.isEmpty())
        val ok = client.getText("https://lfm.xiffy.nl/synthetic_user")
        assertTrue(ok.ok)
        assertEquals("<rss/>", ok.text)

        val emptyTransport = FakeTransport(ExternalJsonHttpResponse(200, "<rss/>"))
        val denied = ExternalTextClient(emptyTransport).getText("https://lfm.xiffy.nl/synthetic_user")
        assertFalse(denied.ok)
        assertEquals(ExternalTextClient.NOT_ALLOWED, denied.errorMessage)
        assertTrue(emptyTransport.urls.isEmpty())

        // App-internal Hub fetch keeps its own explicit host and is unaffected by plugin hosts.
        val hubTransport = FakeTransport(ExternalJsonHttpResponse(200, "<xml/>"))
        val hubFetcher = RawGithubTextFetcher(
            ExternalTextClient(hubTransport, allowedHosts = setOf("raw.githubusercontent.com"))
        )
        assertEquals(
            "<xml/>",
            hubFetcher.get("https://raw.githubusercontent.com/Animesh-Varma/Aetherion-hub/master/plugins/index.json")
        )
        assertNull(hubFetcher.get("https://lfm.xiffy.nl/synthetic_user"))
        assertEquals(1, hubTransport.urls.size)
    }

    @Test
    fun redirectsAreRefusedForTextWithoutFollowing() = runBlocking {
        val transport = FakeTransport(ExternalJsonHttpResponse(302, ""))
        val client = ExternalTextClient(transport, allowedHosts = setOf("lfm.xiffy.nl"))
        val result = client.getText("https://lfm.xiffy.nl/synthetic_user")
        assertFalse(result.ok)
        assertEquals(ExternalTextClient.REQUEST_FAILED, result.errorMessage)
        assertEquals(1, transport.urls.size)
    }

    @Test
    fun mapsHttpTruncatedEmptyAndOversizedResponsesToFixedErrors() = runBlocking {
        val cases = listOf(
            ExternalJsonHttpResponse(404, "not found") to ExternalTextClient.REQUEST_FAILED,
            ExternalJsonHttpResponse(200, "", truncated = true) to ExternalTextClient.RESPONSE_TOO_LARGE,
            ExternalJsonHttpResponse(200, "   ") to ExternalTextClient.INVALID_RESPONSE
        )
        cases.forEach { (response, expected) ->
            val client = ExternalTextClient(
                FakeTransport(response),
                allowedHosts = setOf("lfm.xiffy.nl")
            )
            val result = client.getText("https://lfm.xiffy.nl/synthetic_user")
            assertFalse(result.ok)
            assertEquals(expected, result.errorMessage)
        }
        val tooBig = "x".repeat(OkHttpExternalJsonTransport.MAX_RESPONSE_BYTES + 1)
        val oversized = ExternalTextClient(
            FakeTransport(ExternalJsonHttpResponse(200, tooBig)),
            allowedHosts = setOf("lfm.xiffy.nl")
        )
        assertEquals(
            ExternalTextClient.RESPONSE_TOO_LARGE,
            oversized.getText("https://lfm.xiffy.nl/synthetic_user").errorMessage
        )
    }
}
