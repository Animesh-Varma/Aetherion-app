package dev.animeshvarma.aetherion.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeystoreManagerTest {

    @Test
    fun attestParamsJsonMatchesCapturedKeyOrderAndShape() {
        val challenge = "CHALLENGE12345678"
        val signed = "S".repeat(96)
        val keyHash = "a".repeat(64)
        val json = KeystoreManager.buildAttestParamsJson(challenge, signed, keyHash)
        assertEquals(
            "{\"attestation\":[{\"version\":2,\"type\":\"keystore\",\"errors\":[0]," +
                "\"challenge_nonce\":\"$challenge\",\"signed_nonce\":\"$signed\"," +
                "\"key_hash\":\"$keyHash\"}]}",
            json
        )
    }

    @Test
    fun attestParamsJsonRejectsBlankChallengeNonce() {
        val failed = runCatching {
            KeystoreManager.buildAttestParamsJson("", "S".repeat(96), "a".repeat(64))
        }.isFailure
        assertTrue(failed)
    }
}
