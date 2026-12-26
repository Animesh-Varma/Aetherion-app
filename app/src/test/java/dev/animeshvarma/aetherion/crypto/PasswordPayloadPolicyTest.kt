package dev.animeshvarma.aetherion.crypto

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordPayloadPolicyTest {

    @Test
    fun missingKeyFailsClosedWithClearError() {
        val error = assertThrows(PasswordEncryptor.UnavailableException::class.java) {
            PasswordPayloadPolicy.encryptOrThrow(isAvailable = false) {
                error("must not encrypt without key")
            }
        }
        assertTrue(error.message!!.contains("unavailable", ignoreCase = true))
        assertTrue(error.message!!.contains("login was stopped", ignoreCase = true))
    }

    @Test
    fun encryptionFailureFailsClosedWithoutFallback() {
        val error = assertThrows(PasswordEncryptor.UnavailableException::class.java) {
            PasswordPayloadPolicy.encryptOrThrow(isAvailable = true) {
                throw IllegalStateException("cipher failed")
            }
        }
        assertTrue(error.message!!.contains("encryption failed", ignoreCase = true))
        assertTrue(error.message!!.contains("No credentials were sent", ignoreCase = true))
    }

    @Test
    fun onlyV4EncryptedCredentialsAreAccepted() {
        val ok = PasswordPayloadPolicy.encryptOrThrow(isAvailable = true) {
            "#PWD_INSTAGRAM:4:0:synthetic"
        }
        assertTrue(ok.startsWith("#PWD_INSTAGRAM:4:"))

        val plaintext = assertThrows(PasswordEncryptor.UnavailableException::class.java) {
            PasswordPayloadPolicy.encryptOrThrow(isAvailable = true) {
                "synthetic-prefix-" + "0:0:secret"
            }
        }
        assertTrue(plaintext.message!!.contains("unsupported credential format", ignoreCase = true))
    }

    @Test
    fun sourceHasNoPlaintextPasswordFallbackOrSoftwareKeystoreKey() {
        val forbiddenPlain = "PWD_INSTAGRAM:" + "0"
        val forbiddenMethod = "plaintext" + "Password"
        val passwordSource = File("src/main/java/dev/animeshvarma/aetherion/crypto/PasswordEncryptor.kt").readText()
        assertFalse(passwordSource.contains(forbiddenPlain))
        assertFalse(passwordSource.contains(forbiddenMethod))
        val clientSource = File("src/main/java/dev/animeshvarma/aetherion/network/InstagramApiClient.kt").readText()
        assertFalse(clientSource.contains(forbiddenPlain))
        assertFalse(clientSource.contains(forbiddenMethod))
        val keystoreSource = File("src/main/java/dev/animeshvarma/aetherion/crypto/KeystoreManager.kt").readText()
        assertFalse(keystoreSource.contains("generateSoftwareFallbackKeyPair"))
        assertFalse(keystoreSource.contains("fallbackKeyPair"))
        assertFalse(keystoreSource.contains("KeyPairGenerator.getInstance(\"EC\")"))
    }
}
