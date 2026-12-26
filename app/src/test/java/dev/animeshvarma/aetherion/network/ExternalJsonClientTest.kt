package dev.animeshvarma.aetherion.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalJsonClientTest {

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
    fun allowlistRequiresHttpsAndKnownHost() = runBlocking {
        val transport = FakeTransport(
            ExternalJsonHttpResponse(200, """{"ok":true}""")
        )
        val client = ExternalJsonClient(transport)
        val invalid = listOf(
            "http://ws.audioscrobbler.com/2.0/?method=ping",
            "https://example.com/data",
            "https://ws.audioscrobbler.com.evil.test/2.0/",
            "https://user:pass@ws.audioscrobbler.com/2.0/",
            "not-a-url",
            ""
        )
        invalid.forEach { url ->
            val result = client.getJson(url)
            assertFalse(result.ok)
            assertTrue(result.errorMessage == ExternalJsonClient.NOT_ALLOWED ||
                result.errorMessage == ExternalJsonClient.INVALID_URL)
        }
        assertTrue(transport.urls.isEmpty())

        val ok = client.getJson(
            "https://ws.audioscrobbler.com/2.0/?method=user.getrecenttracks&api_key=synthetic"
        )
        assertTrue(ok.ok)
        assertEquals(1, transport.urls.size)
        val json = ok.json as JsonObject
        assertTrue(json.getValue("ok").jsonPrimitive.content == "true")
    }

    @Test
    fun mapsHttpTruncatedAndMalformedResponsesToFixedErrors() = runBlocking {
        val cases = listOf(
            ExternalJsonHttpResponse(500, """{"error":true}""") to ExternalJsonClient.REQUEST_FAILED,
            ExternalJsonHttpResponse(302, "") to ExternalJsonClient.REQUEST_FAILED,
            ExternalJsonHttpResponse(200, "", truncated = true) to ExternalJsonClient.RESPONSE_TOO_LARGE,
            ExternalJsonHttpResponse(200, "not-json") to ExternalJsonClient.INVALID_RESPONSE
        )
        cases.forEach { (response, expected) ->
            val client = ExternalJsonClient(FakeTransport(response))
            val result = client.getJson("https://ws.audioscrobbler.com/2.0/")
            assertFalse(result.ok)
            assertEquals(expected, result.errorMessage)
            assertFalse(result.toString().contains("synthetic"))
        }
        val tooBig = "{" + "x".repeat(OkHttpExternalJsonTransport.MAX_RESPONSE_BYTES + 1) + "}"
        val client = ExternalJsonClient(FakeTransport(ExternalJsonHttpResponse(200, tooBig)))
        assertEquals(ExternalJsonClient.RESPONSE_TOO_LARGE, client.getJson("https://ws.audioscrobbler.com/2.0/").errorMessage)
    }
}
