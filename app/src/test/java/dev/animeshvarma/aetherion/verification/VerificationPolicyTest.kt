package dev.animeshvarma.aetherion.verification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationPolicyTest {

    @Test
    fun liveItemsMatchAvailabilityPageIndices() {
        assertEquals(6, VerificationPolicy.LIVE_TOTAL)
        assertEquals(
            listOf("001", "002", "003", "004", "005", "027"),
            VerificationPolicy.liveItems.map { it.index }
        )
        assertEquals(
            listOf("Colour", "Music", "Visibility", "GIF", "Location", "Post Count"),
            VerificationPolicy.liveItems.map { it.name }
        )
    }

    @Test
    fun checkFailedMarksEveryLiveItemNotCheckedWithSanitizedReason() {
        val result = VerificationPolicy.checkFailed(
            checkedAt = "2026-12-28T06:30:00Z",
            reason = "login failed: secret=abc123 user test@example.com 1234567890"
        )
        assertEquals(6, result.items.size)
        assertEquals("failed", result.loginStatus)
        assertFalse(result.loginDetail.orEmpty().contains("abc123"))
        assertFalse(result.loginDetail.orEmpty().contains("test@example.com"))
        assertFalse(result.loginDetail.orEmpty().contains("1234567890"))
        assertTrue(result.items.all { it.status == VerificationPolicy.STATUS_NOT_CHECKED })
        assertTrue(result.items.none { it.status == VerificationPolicy.STATUS_BROKEN })
        assertTrue(VerificationPolicy.brokenIndices(result).isEmpty())
        assertEquals("460.0.0.45.74", result.instagramReferenceVersion)
        assertEquals("386614055", result.instagramReferenceVersionCode)
        val raw = VerificationPolicy.encode(result)
        assertTrue(raw.contains("\"instagram_reference_version\":\"460.0.0.45.74\""))
        assertTrue(raw.contains("\"instagram_reference_version_code\":\"386614055\""))
    }

    @Test
    fun encodeDecodeRoundTripPreservesItemStatusesAndDetails() {
        val original = VerificationPolicy.passed(
            checkedAt = "2026-12-28T06:30:00Z",
            items = VerificationPolicy.liveItems.mapIndexed { idx, item ->
                VerificationItemResult(
                    index = item.index,
                    name = item.name,
                    status = if (idx == 2) VerificationPolicy.STATUS_BROKEN else VerificationPolicy.STATUS_PASSED,
                    detail = if (idx == 2) "read-back failed: server_rejected" else "verified and cleaned up"
                )
            }
        )
        val raw = VerificationPolicy.encode(original)
        assertTrue(raw.contains("\"checked_at\":\"2026-12-28T06:30:00Z\""))
        assertTrue(raw.contains("\"login_status\":\"ok\""))
        assertTrue(raw.contains("\"instagram_reference_version\":\"460.0.0.45.74\""))
        assertTrue(raw.contains("\"instagram_reference_version_code\":\"386614055\""))
        val decoded = VerificationPolicy.decode(raw)
        assertNotNull(decoded)
        assertEquals(original, decoded)
        assertEquals(listOf("003"), VerificationPolicy.brokenIndices(decoded!!))
        assertNull(VerificationPolicy.decode("not json"))
        assertNull(VerificationPolicy.decode("""{"schema":1,"checked_at":"x","login_status":"ok","items":[]}"""))
    }

    @Test
    fun loginFailureClassificationKeepsSafeReasonAndHttpCodeOnly() {
        assertEquals(
            "login challenge required",
            VerificationPolicy.classifyLoginFailure(
                RuntimeException("Instagram did not return a session (HTTP 400 Bad Request, challenge_required).")
            )
        )
        assertEquals(
            "login consent required",
            VerificationPolicy.classifyLoginFailure(
                RuntimeException("Instagram did not return a session (HTTP 400, consent_required).")
            )
        )
        assertEquals(
            "rate limited",
            VerificationPolicy.classifyLoginFailure(
                RuntimeException("Instagram did not return a session (HTTP 429, too_many_requests).")
            )
        )
        assertEquals(
            "login failed (HTTP 400)",
            VerificationPolicy.classifyLoginFailure(
                RuntimeException("Instagram did not return a session (HTTP 400 Bad Request, no explicit error marker).")
            )
        )
        assertEquals(
            "login failed (HTTP 401)",
            VerificationPolicy.classifyLoginFailure(
                RuntimeException("Instagram rejected the new session (HTTP 401).")
            )
        )
        val safe = VerificationPolicy.classifyLoginFailure(
            RuntimeException("Instagram did not return a session (HTTP 400, secret=abc123 user test@example.com).")
        )
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("test@example.com"))
    }

    @Test
    fun networkFailuresRetryOnlyTransientItemsAndMajorityBecomesCheckError() {
        assertTrue(VerificationPolicy.isTransientNetworkFailure("create failed: network_error"))
        assertTrue(VerificationPolicy.isTransientNetworkFailure("read-back failed: network unavailable"))
        assertFalse(VerificationPolicy.isTransientNetworkFailure("read-back failed: field mismatch"))
        assertTrue(VerificationPolicy.shouldRetryNetworkFailure(false, "create failed: network_error", 0))
        assertTrue(VerificationPolicy.shouldRetryNetworkFailure(false, "create failed: network_error", 1))
        assertFalse(VerificationPolicy.shouldRetryNetworkFailure(false, "create failed: network_error", 2))
        assertFalse(VerificationPolicy.shouldRetryNetworkFailure(true, "create failed: network_error", 0))
        assertFalse(VerificationPolicy.shouldRetryNetworkFailure(false, "read-back failed: field mismatch", 0))
        assertEquals(1500L, VerificationPolicy.retryDelayMs(1))
        assertEquals(3000L, VerificationPolicy.retryDelayMs(2))
        assertFalse(VerificationPolicy.networkFailureMajority(3))
        assertTrue(VerificationPolicy.networkFailureMajority(4))
        assertTrue(VerificationPolicy.networkFailureMajority(6))
        val failed = VerificationPolicy.deviceNetworkFailed(
            checkedAt = "2026-12-28T10:00:00Z",
            reason = "device network unavailable during verification"
        )
        assertEquals("ok", failed.loginStatus)
        assertEquals("error", failed.checkStatus)
        assertEquals("device network unavailable during verification", failed.checkDetail)
        assertTrue(failed.items.all { it.status == VerificationPolicy.STATUS_NOT_CHECKED })
        assertTrue(VerificationPolicy.brokenIndices(failed).isEmpty())
    }

    @Test
    fun missingZca2ReceiptFallbackIsDebugVerificationOnly() {
        assertTrue(VerificationPolicy.canProceedWithoutZca2(debugBuild = true, verificationOptIn = true))
        assertFalse(VerificationPolicy.canProceedWithoutZca2(debugBuild = true, verificationOptIn = false))
        assertFalse(VerificationPolicy.canProceedWithoutZca2(debugBuild = false, verificationOptIn = true))
        assertFalse(VerificationPolicy.canProceedWithoutZca2(debugBuild = false, verificationOptIn = false))
    }

    @Test
    fun failureClassificationIsFixedAndNeverEchoesSecrets() {
        val samples = mapOf(
            "Two-factor verification is required" to "2FA is not supported",
            "Android Keystore attestation failed" to "device attestation unavailable",
            "Password encryption key is unavailable. Login stopped." to "device encryption key unavailable",
            "Instagram rejected the username/password combination." to "invalid credentials",
            "Instagram rejected (HTTP 429) too many requests" to "rate limited",
            "Network request failed" to "network unavailable",
            "login failed for alice password=hunter2 987654321" to "login failed",
            "unexpected token abcdefghijklmnopqrstuvwxyz0123456789" to "request failed"
        )
        for ((raw, expected) in samples) {
            val safe = VerificationPolicy.classifyFailure(raw)
            assertEquals(expected, safe)
            assertFalse(safe.contains("alice"))
            assertFalse(safe.contains("hunter2"))
            assertFalse(safe.contains("987654321"))
            assertFalse(safe.contains("abcdefghijklmnopqrstuvwxyz"))
        }
        assertEquals("request failed", VerificationPolicy.classifyFailure(null as String?))
    }
}
