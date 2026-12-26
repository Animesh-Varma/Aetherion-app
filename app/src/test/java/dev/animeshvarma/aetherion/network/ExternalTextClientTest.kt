package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun allowlistRequiresHttpsAllowlistedHostAndNoCredentials() = runBlocking {
        val transport = FakeTransport(ExternalJsonHttpResponse(200, "<rss/>"))
        val client = ExternalTextClient(transport)
        listOf(
            "http://lfm.xiffy.nl/user",
            "https://ws.audioscrobbler.com/2.0/",
            "https://lfm.xiffy.nl.evil.test/user",
            "https://user:pass@lfm.xiffy.nl/user",
            "not-a-url",
            ""
        ).forEach { url ->
            val result = client.getText(url)
            assertFalse(result.ok)
        }
        assertTrue(transport.urls.isEmpty())
        val ok = client.getText("https://lfm.xiffy.nl/synthetic_user")
        assertTrue(ok.ok)
        assertEquals("<rss/>", ok.text)
    }

    @Test
    fun mapsHttpTruncatedAndEmptyResponsesToFixedErrors() = runBlocking {
        val cases = listOf(
            ExternalJsonHttpResponse(404, "not found") to ExternalTextClient.REQUEST_FAILED,
            ExternalJsonHttpResponse(200, "", truncated = true) to ExternalTextClient.RESPONSE_TOO_LARGE,
            ExternalJsonHttpResponse(200, "   ") to ExternalTextClient.INVALID_RESPONSE
        )
        cases.forEach { (response, expected) ->
            val client = ExternalTextClient(FakeTransport(response))
            val result = client.getText("https://lfm.xiffy.nl/synthetic_user")
            assertFalse(result.ok)
            assertEquals(expected, result.errorMessage)
        }
    }
}
