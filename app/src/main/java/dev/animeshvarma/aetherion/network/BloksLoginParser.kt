package dev.animeshvarma.aetherion.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.util.Base64

/**
 * Extracts the session out of a CAA/Bloks login response.
 *
 * A successful login can embed the session inside `layout.bloks_payload.action` as a Bloks VM
 * structure with an embedded `login_response` containing headers/cookies. That embedded text can
 * contain unescaped inner quotes after several escaping levels, so the reliable session artifact
 * is the `Bearer IGT:2:` token. The token body is base64url(JSON) containing `ds_user_id` and a
 * percent-encoded `sessionid`.
 */
object BloksLoginParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class Payload(
        val authorization: String,
        val dsUserId: String,
        val sessionId: String,
        val rur: String?,
        val wwwClaim: String?,
        val pk: String?,
        val username: String?
    ) {
        val isSuccess: Boolean
            get() = dsUserId.isNotBlank() && sessionId.isNotBlank()
    }

    /** Collapses the multi-level JSON escaping into one readable string. */
    fun normalize(body: String): String {
        var current = body
        repeat(6) {
            val next = current
                .replace("\\\\\"", "\"")
                .replace("\\\"", "\"")
                .replace("\\\\/", "/")
                .replace("\\/", "/")
                .replace("\\\\", "\\")
            if (next == current) return current
            current = next
        }
        return current
    }

    fun parse(body: String): Payload? {
        if (body.isBlank()) return null
        val text = normalize(body)
        val authorization = extractToken(text) ?: return null
        val ids = decodeToken(authorization) ?: return null
        if (ids.first.isBlank() || ids.second.isBlank()) return null

        return Payload(
            authorization = authorization,
            dsUserId = ids.first,
            sessionId = ids.second,
            rur = firstGroup(text, RUR_PATTERN),
            wwwClaim = firstGroup(text, WWW_CLAIM_PATTERN),
            pk = firstGroup(text, PK_PATTERN),
            username = firstGroup(text, USERNAME_PATTERN)
        )
    }

    private fun extractToken(text: String): String? {
        val match = TOKEN_PATTERN.find(text) ?: return null
        val raw = match.groupValues[1].trim().trimEnd('\\', '"').trim()
        if (raw.isEmpty()) return null
        return "Bearer IGT:2:$raw"
    }

    /** @return ds_user_id to percent-decoded sessionid, or null. */
    private fun decodeToken(bearer: String): Pair<String, String>? {
        val marker = "IGT:2:"
        val index = bearer.indexOf(marker)
        if (index < 0) return null
        val encoded = bearer.substring(index + marker.length).trim()
        if (encoded.isEmpty()) return null

        val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
        val bytes = runCatching { Base64.getUrlDecoder().decode(padded) }
            .getOrElse { runCatching { Base64.getDecoder().decode(padded) }.getOrNull() }
            ?: return null
        val text = String(bytes, Charsets.UTF_8)
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val ds = (obj["ds_user_id"] as? JsonPrimitive)?.content.orEmpty()
        val rawSession = (obj["sessionid"] as? JsonPrimitive)?.content.orEmpty()
        if (ds.isBlank() || rawSession.isBlank()) return null
        val session = runCatching { URLDecoder.decode(rawSession, "UTF-8") }.getOrDefault(rawSession)
        return ds to session
    }

    /**
     * Extracts `two_step_verification_context` from either JSON-shaped text or the positional
     * Bloks `(dkc ...)` key/value list.
     */
    fun extractTwoStepContext(body: String): String {
        val text = normalize(body)
        CONTEXT_JSON_PATTERN.find(text)?.groupValues?.getOrNull(1)
            ?.takeIf { it.length >= 40 }
            ?.let { return it }
        CONTEXT_BLOKS_PATTERN.find(text)?.groupValues?.getOrNull(1)
            ?.takeIf { it.length >= 40 }
            ?.let { return it }
        return ""
    }

    /** Reliable wrong-password signal; rejected passwords can return HTTP 200. */
    fun hasWrongPassword(body: String): Boolean {
        val text = normalize(body)
        return text.contains("login_wrong_password", true) ||
            text.contains("bad_password", true) ||
            text.contains("password you entered is incorrect", true) ||
            text.contains("password_incorrect", true)
    }

    /** True only when the response routes to a two-step verification screen/context. */
    fun needsTwoStep(body: String): Boolean {
        val text = normalize(body)
        return text.contains("com.bloks.www.two_step_verification.entrypoint", true) ||
            text.contains("two_factor_required", true) ||
            text.contains("AP_2SV_ENTRYPOINT", true) ||
            CONTEXT_BLOKS_PATTERN.containsMatchIn(text)
    }

    fun describeFailure(body: String): String {
        val text = normalize(body)
        return when {
            text.contains("login_wrong_password", true) -> "wrong password dialog"
            text.contains("bad_password", true) -> "bad_password"
            text.contains("challenge_required", true) -> "challenge_required"
            text.contains("consent_required", true) -> "consent_required"
            text.contains("invalid_user", true) -> "invalid_user"
            text.contains("rate_limit", true) -> "rate_limit"
            text.contains("too many requests", true) -> "too_many_requests"
            text.contains("sentry", true) -> "sentry_block"
            text.contains("needs_upgrade", true) -> "needs_upgrade"
            CONTEXT_BLOKS_PATTERN.containsMatchIn(text) -> "two_step_verification challenge"
            else -> "no explicit error marker"
        }
    }

    /**
     * Builds a redacted, short summary of a non-session response for diagnostics.
     * Returns field names and only a sanitized human-readable message; never raw bodies.
     */
    fun safeErrorSummary(body: String): String {
        if (body.isBlank()) return "empty-body len=${body.length}"
        val text = normalize(body)
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return "non-json bodyLen=${body.length}"
        val keys = root.keys
            .filter { it.matches(Regex("[A-Za-z0-9_]{1,32}")) }
            .take(12)
            .joinToString(",")
        fun safeToken(name: String): String {
            val value = (root[name] as? JsonPrimitive)?.content.orEmpty()
            return if (value.matches(Regex("[A-Za-z0-9_ .-]{1,24}"))) value else ""
        }
        val status = safeToken("status")
        val error = safeToken("error_type").ifBlank { safeToken("error") }
        val message = (root["message"] as? JsonPrimitive)?.content
            ?.replace(Regex("https?://\\S+"), "<url>")
            ?.replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "<email>")
            ?.let { dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor.redact(it) }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(140)
            .orEmpty()
        return buildString {
            append("keys=").append(keys)
            if (status.isNotBlank()) append(" status=").append(status)
            if (error.isNotBlank()) append(" error=").append(error)
            if (message.isNotBlank()) append(" message=").append(message)
        }
    }

    private fun firstGroup(text: String, pattern: Regex): String? =
        pattern.find(text)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trim('"', '\\', ',')
            ?.takeIf { it.isNotBlank() }

    private val TOKEN_PATTERN = Regex("""Bearer\s+IGT:2:([A-Za-z0-9+/=_\-]+)""")
    private val RUR_PATTERN = Regex("""IG-Set-IG-U-RUR\\?"\s*:\s*\\?"?([A-Za-z0-9,%:_\-]{8,})""")
    private val WWW_CLAIM_PATTERN = Regex(
        """X-IG-Set-WWW-Claim\\?"\s*:\s*\\?"?([A-Za-z0-9._\-]{8,})""",
        RegexOption.IGNORE_CASE
    )
    private val PK_PATTERN = Regex("""\"pk\"\s*:\s*(\d{4,})""")
    private val USERNAME_PATTERN = Regex("""\"username\"\s*:\s*\"([A-Za-z0-9._]{1,60})\"""")
    private val CONTEXT_JSON_PATTERN = Regex(
        """two_step_verification_context\\?"\s*:\s*\\?"([A-Za-z0-9_\-]{40,})"""
    )
    private val CONTEXT_BLOKS_PATTERN = Regex(
        """two_step_verification_context\\?"(?:(?!\(dkc ).)*?\(dkc\s+\\?"([A-Za-z0-9_\-]{40,})""",
        RegexOption.DOT_MATCHES_ALL
    )
}
