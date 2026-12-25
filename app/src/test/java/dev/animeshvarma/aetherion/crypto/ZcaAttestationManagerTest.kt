package dev.animeshvarma.aetherion.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class ZcaAttestationManagerTest {

    @Test
    fun timeHashAndAkaDataMatchObservedShape() {
        val time = "1700000000000"
        val expectedHash = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(time.toByteArray()))
        val hash = ZcaAttestationManager.buildTimeHash(time)
        assertEquals(expectedHash, hash)
        assertEquals(43, hash.length)
        assertFalse(hash.contains('='))

        val challengeJson = ZcaAttestationManager.buildAttestationChallengeJson(time, hash)
        assertEquals("{\"time\":\"$time\",\"hash\":\"$hash\"}", challengeJson)

        val aka = ZcaAttestationManager.buildAkaDataJson(
            time = time,
            hash = hash,
            challenge = "ABCDEFGHIJKLMNOP",
            appId = "567067343352427"
        )
        assertEquals(
            "{\"time\":\"$time\",\"hash\":\"$hash\",\"challenge\":\"ABCDEFGHIJKLMNOP\",\"app_id\":\"567067343352427\"}",
            aka
        )
    }

    @Test
    fun pemChainWrapsAt76AndJoinsWithoutTrailingNewline() {
        val der1 = ByteArray(100) { it.toByte() }
        val der2 = ByteArray(12) { (it + 1).toByte() }
        val pem = ZcaAttestationManager.buildPemChainFromEncoded(listOf(der1, der2))
        val lines = pem.split("\n")
        assertEquals(7, lines.size)
        assertEquals("-----BEGIN CERTIFICATE-----", lines[0])
        assertEquals(76, lines[1].length)
        assertEquals(60, lines[2].length)
        assertEquals("-----END CERTIFICATE-----", lines[3])
        assertEquals("-----BEGIN CERTIFICATE-----", lines[4])
        assertEquals(16, lines[5].length)
        assertEquals("-----END CERTIFICATE-----", lines[6])
        assertFalse(pem.endsWith("\n"))
        assertFalse(pem.contains("\n\n"))
    }
}
