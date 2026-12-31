package dev.animeshvarma.aetherion.verification

import dev.animeshvarma.aetherion.util.Constants
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VerificationLiveItem(
    val index: String,
    val name: String
)

@Serializable
data class VerificationItemResult(
    val index: String,
    val name: String,
    val status: String,
    val detail: String
)

@Serializable
data class VerificationRunResult(
    val schema: Int = 1,
    @SerialName("checked_at") val checkedAt: String,
    @SerialName("login_status") val loginStatus: String,
    @SerialName("login_detail") val loginDetail: String? = null,
    val items: List<VerificationItemResult>,
    @SerialName("check_status") val checkStatus: String? = null,
    @SerialName("check_detail") val checkDetail: String? = null,
    @SerialName("instagram_reference_version")
    val instagramReferenceVersion: String = Constants.IG_VERSION,
    @SerialName("instagram_reference_version_code")
    val instagramReferenceVersionCode: String = Constants.IG_VERSION_CODE
)

/** Pure report/policy model shared by the instrumentation harness and JVM tests. */
object VerificationPolicy {
    const val LIVE_TOTAL = 6
    const val STATUS_PASSED = "passed"
    const val STATUS_BROKEN = "broken"
    const val STATUS_NOT_CHECKED = "not_checked"

    val liveItems: List<VerificationLiveItem> = listOf(
        VerificationLiveItem("001", "Colour"),
        VerificationLiveItem("002", "Music"),
        VerificationLiveItem("003", "Visibility"),
        VerificationLiveItem("004", "GIF"),
        VerificationLiveItem("005", "Location"),
        VerificationLiveItem("027", "Post Count")
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun checkFailed(checkedAt: String, reason: String): VerificationRunResult {
        val detail = sanitizeReason(reason).ifBlank { "verification did not run" }
        return VerificationRunResult(
            checkedAt = checkedAt,
            loginStatus = "failed",
            loginDetail = detail,
            items = liveItems.map {
                VerificationItemResult(it.index, it.name, STATUS_NOT_CHECKED, detail)
            }
        )
    }

    fun passed(checkedAt: String, items: List<VerificationItemResult>): VerificationRunResult =
        VerificationRunResult(
            checkedAt = checkedAt,
            loginStatus = "ok",
            loginDetail = null,
            items = items
        )

    fun encode(result: VerificationRunResult): String = json.encodeToString(result)

    fun decode(raw: String): VerificationRunResult? =
        runCatching { json.decodeFromString<VerificationRunResult>(raw) }
            .getOrNull()
            ?.takeIf { it.items.isNotEmpty() }

    fun brokenIndices(result: VerificationRunResult): List<String> =
        result.items.filter { it.status == STATUS_BROKEN }.map { it.index }

    const val MAX_NETWORK_RETRIES = 2

    fun isTransientNetworkFailure(detail: String): Boolean {
        val text = detail.lowercase()
        return "network_error" in text ||
            "network unavailable" in text ||
            "network request failed" in text ||
            "timed out" in text ||
            "timeout" in text ||
            "failed to connect" in text ||
            "unreachable" in text
    }

    fun shouldRetryNetworkFailure(passed: Boolean, detail: String, retriesDone: Int): Boolean =
        !passed && retriesDone < MAX_NETWORK_RETRIES && isTransientNetworkFailure(detail)

    fun retryDelayMs(nextRetry: Int): Long = if (nextRetry <= 1) 1500L else 3000L

    /** True when network failures affect a majority of the six live items (4 or more). */
    fun networkFailureMajority(networkFailures: Int): Boolean =
        networkFailures > LIVE_TOTAL / 2

    /**
     * Device/network failure affecting most items is a check error, not six broken
     * items: keep items not_checked and surface check_status=error.
     */
    fun deviceNetworkFailed(checkedAt: String, reason: String): VerificationRunResult {
        val detail = sanitizeReason(reason).ifBlank { "device network unavailable" }
        return VerificationRunResult(
            checkedAt = checkedAt,
            loginStatus = "ok",
            loginDetail = null,
            items = liveItems.map {
                VerificationItemResult(it.index, it.name, STATUS_NOT_CHECKED, detail)
            },
            checkStatus = "error",
            checkDetail = detail
        )
    }

    /**
     * Emulators cannot mint a hardware-backed ZCA v2 receipt. Only the debug verification
     * harness may opt in to continue without `x-meta-zca2`; release builds and normal logins
     * always fail closed.
     */
    fun canProceedWithoutZca2(debugBuild: Boolean, verificationOptIn: Boolean): Boolean =
        debugBuild && verificationOptIn

    /** Maps failures to fixed, sanitized categories; never echoes raw exception details. */
    fun classifyFailure(raw: String?): String {
        val text = raw.orEmpty().lowercase()
        return when {
            "two-factor" in text || "2fa" in text -> "2FA is not supported"
            "username/password" in text || "wrong password" in text ||
                "invalid credentials" in text || "bad password" in text ||
                "incorrect password" in text -> "invalid credentials"
            "password encryption" in text || "password key" in text ->
                "device encryption key unavailable"
            "attestation" in text || "keystore" in text -> "device attestation unavailable"
            "rate limit" in text || "rate-limit" in text || "too many requests" in text || "429" in text ->
                "rate limited"
            "network" in text || "timeout" in text || "timed out" in text ||
                "unreachable" in text || "failed to connect" in text || "offline" in text ->
                "network unavailable"
            "login" in text || "session" in text || "auth" in text || "password" in text ->
                "login failed"
            else -> "request failed"
        }
    }

    fun classifyFailure(throwable: Throwable?): String =
        classifyFailure(throwable?.message ?: throwable?.javaClass?.simpleName)

    private val httpCodePattern = Regex("""\bhttp\s+(\d{3})\b""", RegexOption.IGNORE_CASE)

    /** Maps safe login failure markers to fixed categories without echoing server bodies. */
    fun classifyLoginFailure(throwable: Throwable?): String {
        val text = (throwable?.message ?: throwable?.javaClass?.simpleName).orEmpty().lowercase()
        val code = httpCodePattern.find(text)?.groupValues?.getOrNull(1)
        val fixed = when {
            "challenge_required" in text -> "login challenge required"
            "consent_required" in text -> "login consent required"
            "invalid_user" in text -> "invalid credentials"
            "rate_limit" in text || "too_many_requests" in text || "429" in text -> "rate limited"
            "sentry_block" in text -> "request blocked"
            "needs_upgrade" in text -> "app upgrade required"
            else -> null
        }
        if (fixed != null) return fixed
        return when {
            "did not return a session" in text || "rejected the new session" in text ->
                if (code != null) "login failed (HTTP $code)" else "login failed"
            else -> classifyFailure(throwable)
        }
    }

    fun sanitizeReason(raw: String): String {
        val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
        val scrubbed = singleLine
            .replace(
                Regex("(?i)\\b(password|passwd|secret|token|username|user|email|session|cookie|api_key|apikey)\\s*[=:]\\s*\\S+"),
                "$1=<redacted>"
            )
            .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "<email>")
            .replace(Regex("\\b\\d{6,}\\b"), "<id>")
            .replace(Regex("\\b[A-Za-z0-9_-]{24,}\\b"), "<redacted>")
        return scrubbed.take(180)
    }
}
