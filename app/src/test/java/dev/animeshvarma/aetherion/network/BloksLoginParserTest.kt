package dev.animeshvarma.aetherion.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BloksLoginParserTest {

    private fun encodeToken(payloadJson: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))

    @Test
    fun parsesBearerTokenAndSessionShape() {
        val token = encodeToken(
            """{"ds_user_id":"1000001","sessionid":"session%2Fvalue"}"""
        )
        val body = """{"layout":{"bloks_payload":{"action":"Bearer IGT:2:$token"}}}"""
        val payload = BloksLoginParser.parse(body)
        assertNotNull(payload)
        assertEquals("1000001", payload!!.dsUserId)
        assertEquals("session/value", payload.sessionId)
        assertTrue(payload.isSuccess)
    }

    @Test
    fun parsesTwoStepContextFromJsonAndPositionalShapes() {
        val token = "a".repeat(48)
        assertTrue(
            BloksLoginParser.extractTwoStepContext(
                """{"two_step_verification_context":"$token"}"""
            ).isNotEmpty()
        )
        assertTrue(
            BloksLoginParser.extractTwoStepContext(
                """(dkc "two_step_verification_context" "flow_source" "device_id") (dkc "$token" "x" "y")"""
            ).isNotEmpty()
        )
    }

    @Test
    fun detectsFailureMarkers() {
        assertTrue(BloksLoginParser.hasWrongPassword("""{"error":"login_wrong_password"}"""))
        assertTrue(BloksLoginParser.needsTwoStep("""{"two_factor_required":true}"""))
        assertFalse(BloksLoginParser.needsTwoStep("""{"layout":{"status":"ok"}}"""))
        assertEquals("bad_password", BloksLoginParser.describeFailure("""{"error_type":"bad_password"}"""))
        assertEquals("too_many_requests", BloksLoginParser.describeFailure("Please wait: too many requests"))
    }

    @Test
    fun safeErrorSummaryNeverReturnsRawBodyOrSecrets() {
        val body = """{"status":"fail","error_type":"rate_limit","message":"Wait for a@b.com token abcdefghijklmnopqrstuvwxyz123"}"""
        val summary = BloksLoginParser.safeErrorSummary(body)
        assertTrue(summary.contains("status=fail"))
        assertTrue(summary.contains("error=rate_limit"))
        assertFalse(summary.contains("a@b.com"))
        assertFalse(summary.contains("abcdefghijklmnopqrstuvwxyz123"))
        assertEquals("non-json bodyLen=15", BloksLoginParser.safeErrorSummary("hidden raw body"))
    }
}
