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
    fun allowlistRequiresHttpsDefaultPortKnownExactHostAndNoCredentials() = runBlocking {
        val transport = FakeTransport(
            ExternalJsonHttpResponse(200, """{"ok":true}""")
        )
        val client = ExternalJsonClient(
            transport,
            allowedHosts = setOf("ws.audioscrobbler.com")
        )
        val invalid = listOf(
            "http://ws.audioscrobbler.com/2.0/?method=ping",
            "https://example.com/data",
            "https://sub.ws.audioscrobbler.com/2.0/",
            "https://ws.audioscrobbler.com.evil.test/2.0/",
            "https://ws.audioscrobbler.com:8443/2.0/",
            "https://user:pass@ws.audioscrobbler.com/2.0/",
            "https://user@ws.audioscrobbler.com/2.0/",
            "not-a-url",
            ""
        )
        invalid.forEach { url ->
            val result = client.getJson(url)
            assertFalse(url, result.ok)
            assertTrue(url, result.errorMessage == ExternalJsonClient.NOT_ALLOWED ||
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

        // An empty constructor allowlist fails closed; hosts must be supplied per plugin/request.
        val emptyTransport = FakeTransport(ExternalJsonHttpResponse(200, """{"ok":true}"""))
        val denied = ExternalJsonClient(emptyTransport).getJson("https://ws.audioscrobbler.com/2.0/")
        assertFalse(denied.ok)
        assertEquals(ExternalJsonClient.NOT_ALLOWED, denied.errorMessage)
        assertTrue(emptyTransport.urls.isEmpty())

        // Per-request hosts are exact and cannot be widened by a wildcard-like prefix.
        val perRequest = FakeTransport(ExternalJsonHttpResponse(200, """{"ok":true}"""))
        val clientWithoutDefault = ExternalJsonClient(perRequest)
        assertTrue(
            clientWithoutDefault.getJson(
                "https://api.example.com/data",
                allowedHosts = setOf("api.example.com")
            ).ok
        )
        assertFalse(
            clientWithoutDefault.getJson(
                "https://sub.api.example.com/data",
                allowedHosts = setOf("api.example.com")
            ).ok
        )
        assertFalse(
            clientWithoutDefault.getJson(
                "https://api.example.com/data",
                allowedHosts = setOf("*.example.com")
            ).ok
        )
        assertEquals(1, perRequest.urls.size)
    }

    @Test
    fun redirectsAreRefusedWithoutFollowing() = runBlocking {
        val transport = FakeTransport(
            ExternalJsonHttpResponse(302, "", truncated = false)
        )
        val client = ExternalJsonClient(
            transport,
            allowedHosts = setOf("ws.audioscrobbler.com")
        )
        val result = client.getJson("https://ws.audioscrobbler.com/2.0/")
        assertFalse(result.ok)
        assertEquals(ExternalJsonClient.REQUEST_FAILED, result.errorMessage)
        assertEquals(1, transport.urls.size)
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
            val client = ExternalJsonClient(
                FakeTransport(response),
                allowedHosts = setOf("ws.audioscrobbler.com")
            )
            val result = client.getJson("https://ws.audioscrobbler.com/2.0/")
            assertFalse(result.ok)
            assertEquals(expected, result.errorMessage)
            assertFalse(result.toString().contains("synthetic"))
        }
        val tooBig = "{" + "x".repeat(OkHttpExternalJsonTransport.MAX_RESPONSE_BYTES + 1) + "}"
        val client = ExternalJsonClient(
            FakeTransport(ExternalJsonHttpResponse(200, tooBig)),
            allowedHosts = setOf("ws.audioscrobbler.com")
        )
        assertEquals(ExternalJsonClient.RESPONSE_TOO_LARGE, client.getJson("https://ws.audioscrobbler.com/2.0/").errorMessage)
    }
}
