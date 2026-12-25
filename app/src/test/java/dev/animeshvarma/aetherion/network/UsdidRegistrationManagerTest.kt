package dev.animeshvarma.aetherion.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class UsdidRegistrationManagerTest {

    private val urlDecoder = Base64.getUrlDecoder()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun decodeUrl(value: String): String =
        String(urlDecoder.decode(value), Charsets.UTF_8)

    @Test
    fun buildsVerifiableUsdidJwsToken() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val usdidId = "00000000-0000-4000-8000-000000000000"
        val appId = "567067343352427"
        val now = 1700000000L

        val token = UsdidRegistrationManager.buildRegistrationToken(
            usdidId = usdidId,
            publicKeyEncoded = pair.public.encoded,
            nowSeconds = now,
            ttlSeconds = 3600L,
            appId = appId,
            signer = { data ->
                Signature.getInstance("SHA256withECDSA").run {
                    initSign(pair.private)
                    update(data)
                    sign()
                }
            }
        )
        assertNotNull(token)
        assertFalse(token!!.contains('.'))

        val outer = json.parseToJsonElement(decodeUrl(token)).jsonObject
        assertTrue(outer.containsKey("payload"))
        val signatures = outer["signatures"]!!.jsonArray
        assertEquals(1, signatures.size)
        val protectedB64 = signatures[0].jsonObject["protected"]!!.jsonPrimitive.content
        val signatureB64 = signatures[0].jsonObject["signature"]!!.jsonPrimitive.content
        val payloadB64 = outer["payload"]!!.jsonPrimitive.content

        val header = json.parseToJsonElement(decodeUrl(protectedB64)).jsonObject
        assertEquals("JWT", header["typ"]!!.jsonPrimitive.content)
        assertEquals("ES256", header["alg"]!!.jsonPrimitive.content)
        assertEquals(appId, header["aid"]!!.jsonPrimitive.content)
        assertEquals("1", header["ver"]!!.jsonPrimitive.content)
        assertEquals(43, header["kid"]!!.jsonPrimitive.content.length)

        val payload = json.parseToJsonElement(decodeUrl(payloadB64)).jsonObject
        assertEquals(usdidId, payload["sub"]!!.jsonPrimitive.content)
        assertEquals(now, payload["iat"]!!.jsonPrimitive.content.toLong())
        assertEquals(now + 3600L, payload["exp"]!!.jsonPrimitive.content.toLong())
        assertEquals(appId, payload["aud"]!!.jsonPrimitive.content)
        assertEquals("ES256", payload["alg"]!!.jsonPrimitive.content)
        assertEquals(
            Base64.getEncoder().encodeToString(pair.public.encoded),
            payload["pub"]!!.jsonPrimitive.content
        )

        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(pair.public)
        verifier.update("$protectedB64.$payloadB64".toByteArray(Charsets.US_ASCII))
        assertTrue(verifier.verify(urlDecoder.decode(signatureB64)))
    }
}
