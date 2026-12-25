package dev.animeshvarma.aetherion.crypto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

class UsdidSignerTest {

    @Test
    fun emitsFourPartSignedPayloadAndVerifies() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val header = UsdidSigner.buildAndSignForTests(
            uuid = "00000000-0000-4000-8000-000000000000",
            expirySeconds = 1790000000L,
            keyPair = pair
        )
        val parts = header.split('.')
        assertTrue(parts.size == 4)
        assertTrue(parts[2].isNotBlank())
        assertTrue(parts[3].isNotBlank())
        assertTrue(UsdidSigner.verifyForTests(header, pair.public))
        val tampered = listOf("00000000-0000-4000-8000-000000000001") + parts.drop(1)
        assertFalse(UsdidSigner.verifyForTests(tampered.joinToString("."), pair.public))
    }
}
