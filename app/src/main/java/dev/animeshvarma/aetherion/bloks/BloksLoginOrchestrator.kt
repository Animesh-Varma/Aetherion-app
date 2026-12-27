package dev.animeshvarma.aetherion.bloks

import dev.animeshvarma.aetherion.BuildConfig
import dev.animeshvarma.aetherion.verification.VerificationPolicy
import dev.animeshvarma.aetherion.auth.LoginObserver
import dev.animeshvarma.aetherion.auth.LoginStep
import dev.animeshvarma.aetherion.auth.NoopLoginObserver
import dev.animeshvarma.aetherion.auth.StepStatus
import dev.animeshvarma.aetherion.auth.TerminalLevel
import dev.animeshvarma.aetherion.crypto.PasswordEncryptor
import dev.animeshvarma.aetherion.crypto.ZcaAttestationManager
import dev.animeshvarma.aetherion.network.BloksLoginParser
import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.ProfileEndpointPaths
import dev.animeshvarma.aetherion.network.UsdidRegistrationManager
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.network.models.HighlightReelItem
import dev.animeshvarma.aetherion.network.models.MediaFeedItem
import dev.animeshvarma.aetherion.network.models.OwnProfileData
import dev.animeshvarma.aetherion.network.models.ProfileUserDetail
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.ResponseBody
import retrofit2.Response

class TwoFactorRequiredException(
    val twoFactorIdentifier: String,
    message: String = "Two-factor authentication is enabled on this account"
) : Exception(message)

class AuthFailedException(message: String) : Exception(message)

data class LoginResult(
    val success: Boolean,
    val sessionId: String,
    val userId: String,
    val username: String,
    val was2faFlow: Boolean = false
)

/**
 * CAA/Bloks direct ("Use another profile") password login flow, aligned to the captured v460
 * direct sequence:
 *
 *  1. prepare attestation headers (ZCA/USDID) and pre-login oxygen preloads
 *  2. bootstrap the password-encryption key only when the cached key is unavailable (fresh state)
 *  3. request an Android Keystore challenge (`attestation/create_android_keystore/`) and sign it
 *  4. mint the CAA account access context (`process_client_data_and_redirect/`)
 *  5. log profiles + fetch badges (`log_profiles_ats/`, `badge_fetch/`)
 *  6. load `login_homepage/` then `oauth.token.fetch.async/`
 *  7. submit credentials via Bloks `send_login_request` with `X-IG-Attest-Params`
 *  8. apply the session returned inside the Bloks layout / auth headers
 *  9. probe the session and load the signed-in profile (read-only)
 *
 * The direct flow does not call AYHM-only `zr/dual_tokens` or `auth_login_request`.
 */
class BloksLoginOrchestrator(
    private val apiClient: InstagramApiClient,
    private val deviceFingerprint: DeviceFingerprint,
    private val zcaAttestationManager: ZcaAttestationManager,
    private val usdidRegistrationManager: UsdidRegistrationManager
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val executedSteps = mutableListOf<String>()

    private suspend fun runPreLoginBloksStep(
        stepName: String,
        observer: LoginObserver,
        call: suspend () -> Response<ResponseBody>?
    ): Int {
        val response = runCatching { call() }.getOrNull()
        val code = response?.code() ?: 0
        if (code == 429) {
            observer.step(LoginStep.DEVICE, StepStatus.FAILED, "pre-login HTTP 429")
            throw AuthFailedException("Instagram rejected pre-login step $stepName (HTTP 429).")
        }
        if (response?.isSuccessful == true) {
            observer.log(TerminalLevel.GOOD, "$stepName HTTP $code")
        } else {
            observer.log(TerminalLevel.WARN, "$stepName HTTP $code")
        }
        return code
    }

    suspend fun login(
        username: String,
        password: String,
        observer: LoginObserver = NoopLoginObserver,
        verificationAllowMissingZca2Receipt: Boolean = false
    ): LoginResult {
        executedSteps.clear()
        deviceFingerprint.clearSession()
        apiClient.recordNavigation("MainActivity", "login_home", "login_tap")
        val cleanUsername = username.trim()

        // ---- 0. Attestation headers (x-meta-zca, USDID registration, x-meta-zca2) ----
        observer.step(LoginStep.DEVICE, StepStatus.RUNNING, "preparing attestation")
        if (!prepareAttestation(observer, verificationAllowMissingZca2Receipt)) {
            observer.step(LoginStep.DEVICE, StepStatus.FAILED, "attestation unavailable")
            throw AuthFailedException(
                "Attestation headers are unavailable. Login cannot proceed."
            )
        }
        observer.step(LoginStep.DEVICE, StepStatus.DONE, "attestation ready")
        executedSteps += "0. attestation headers prepared"
        delay(100)

        // ---- 0b. Pre-login oxygen preloads Bloks screen ----------------
        observer.log(TerminalLevel.INFO, "POST /api/v1/bloks/apps/...oxygen_preloads_terms_of_service/")
        val oxygenResponse = runCatching { apiClient.oxygenPreloads() }.getOrNull()
        val oxygenCode = oxygenResponse?.code() ?: 0
        LoggingInterceptor.logInfo("CAA", "oxygen_preloads HTTP $oxygenCode")
        if (oxygenCode == 429) {
            observer.step(LoginStep.DEVICE, StepStatus.FAILED, "pre-login HTTP 429")
            throw AuthFailedException("Instagram rejected pre-login bootstrap (HTTP 429).")
        }
        if (oxygenResponse?.isSuccessful == true) {
            observer.log(TerminalLevel.GOOD, "pre-login bootstrap HTTP $oxygenCode")
        } else {
            observer.log(TerminalLevel.WARN, "pre-login bootstrap HTTP $oxygenCode")
        }
        executedSteps += "0b. oxygen_preloads (HTTP $oxygenCode)"
        delay(120)

        // ---- 1. Fresh-install password key bootstrap (skipped when cached) ----
        observer.step(LoginStep.DEVICE, StepStatus.RUNNING, "preparing device")
        val keyCached = PasswordEncryptor.isAvailable()
        if (keyCached) {
            observer.log(TerminalLevel.GOOD, "password encryption key cached (warm state)")
            observer.step(LoginStep.DEVICE, StepStatus.DONE, "key cached")
            executedSteps += "1. device bootstrap (key cached)"
        } else {
            observer.log(TerminalLevel.INFO, "GET /api/v1/qe/sync/")
            val keyReady = runCatching { apiClient.syncPasswordKey() }.getOrDefault(false)
            if (keyReady) {
                observer.log(TerminalLevel.GOOD, "password encryption key ready")
                observer.step(LoginStep.DEVICE, StepStatus.DONE, "key ready")
                executedSteps += "1. device bootstrap (key ready)"
            } else {
                observer.log(
                    TerminalLevel.WARN,
                    "password encryption key unavailable — cannot build #PWD_INSTAGRAM:4"
                )
                observer.step(LoginStep.DEVICE, StepStatus.DONE, "key unavailable")
                executedSteps += "1. device bootstrap (key unavailable)"
            }
            // Fresh-install fallback only: the captured warm direct flow has no qe/launcher calls.
            runCatching { apiClient.launcherSync() }
        }
        if (!PasswordEncryptor.isAvailable()) {
            observer.step(LoginStep.DEVICE, StepStatus.FAILED, "password key unavailable")
            throw AuthFailedException(
                "Password encryption key is unavailable, so login was stopped. No credentials were sent."
            )
        }
        delay(150)

        // ---- 2. Keystore attestation ------------------------------------
        if (!apiClient.isKeystoreAvailable()) {
            observer.step(LoginStep.ATTEST, StepStatus.FAILED, "keystore unavailable")
            throw AuthFailedException(
                "Android Keystore is unavailable, so login was stopped. No fallback auth key was used."
            )
        }
        observer.step(LoginStep.ATTEST, StepStatus.RUNNING, "requesting challenge")
        observer.log(TerminalLevel.INFO, "POST /api/v1/attestation/create_android_keystore/")
        val keystoreResponse = runCatching { apiClient.createAndroidKeystore() }.getOrNull()
        val nonce = deviceFingerprint.challengeNonce
        var attestHeader: String? = null
        if (nonce.isNotBlank()) {
            attestHeader = try {
                apiClient.buildAttestHeader(nonce)
            } catch (_: Exception) {
                observer.step(LoginStep.ATTEST, StepStatus.FAILED, "attestation signing failed")
                throw AuthFailedException(
                    "Android Keystore attestation signing failed, so login was stopped."
                )
            }
        }
        if (attestHeader != null) {
            observer.log(TerminalLevel.GOOD, "attestation header generated")
            observer.step(
                LoginStep.ATTEST, StepStatus.DONE,
                "HTTP ${keystoreResponse?.code() ?: 0} · signed"
            )
            executedSteps += "2. attestation (signed)"
        } else {
            observer.log(TerminalLevel.WARN, "attestation header unavailable")
            observer.step(
                LoginStep.ATTEST, StepStatus.DONE,
                "HTTP ${keystoreResponse?.code() ?: 0} · unattested"
            )
            executedSteps += "2. attestation (unattested)"
        }
        delay(150)

        // ---- 3. CAA context + credential submission ---------------------
        observer.step(LoginStep.SUBMIT, StepStatus.RUNNING, "preparing login request")
        observer.log(TerminalLevel.INFO, "POST /api/v1/bloks/async_action/...process_client_data_and_redirect/")
        val aac = runCatching { apiClient.fetchCaaAccessContext() }.getOrDefault("")
        if (aac.isBlank()) {
            observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "no CAA context")
            throw AuthFailedException(
                "Could not obtain the CAA account access context. Login cannot proceed."
            )
        }
        observer.log(TerminalLevel.GOOD, "CAA account access context acquired")

        // ---- 3a. Logged-out welcome prefetches + direct login homepage ----
        val logProfilesCode = runPreLoginBloksStep("log_profiles_ats", observer) {
            apiClient.logProfilesAts()
        }
        executedSteps += "3a. log_profiles_ats (HTTP $logProfilesCode)"
        delay(80)

        val badgeCode = runPreLoginBloksStep("badge_fetch", observer) {
            apiClient.badgeFetch()
        }
        executedSteps += "3b. badge_fetch (HTTP $badgeCode)"
        delay(120)

        val homepageCode = runPreLoginBloksStep("login_homepage", observer) {
            apiClient.loginHomepage(cleanUsername)
        }
        executedSteps += "3c. login_homepage (HTTP $homepageCode)"
        delay(120)

        val oauthCode = runPreLoginBloksStep("oauth.token.fetch", observer) {
            apiClient.caaOauthTokenFetch(cleanUsername)
        }
        executedSteps += "3d. oauth.token.fetch (HTTP $oauthCode)"
        delay(120)

        observer.log(
            TerminalLevel.INFO,
            "POST /api/v1/bloks/async_action/...send_login_request/ " +
                "(encrypted=${PasswordEncryptor.isAvailable()})"
        )
        val response = try {
            apiClient.sendLoginRequest(cleanUsername, password, attestHeader = attestHeader)
        } catch (error: PasswordEncryptor.UnavailableException) {
            observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "password encryption unavailable")
            throw AuthFailedException(
                "Password encryption is unavailable, so login was stopped. No credentials were sent."
            )
        } catch (_: Exception) {
            observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "network error")
            throw AuthFailedException("Network request failed while submitting login.")
        }
        val body = apiClient.readRaw(response)
        val reason = BloksLoginParser.describeFailure(body)
        val wrongPassword = BloksLoginParser.hasWrongPassword(body)
        val needsTwoStep = BloksLoginParser.needsTwoStep(body)
        observer.log(
            TerminalLevel.INFO,
            "login response HTTP ${response.code()} · wrong-password=$wrongPassword · 2fa=$needsTwoStep · $reason"
        )
        LoggingInterceptor.logInfo(
            "AUTH",
            "send_login_request HTTP ${response.code()} ${response.message().trim()} · " +
                "wrong-password=$wrongPassword · 2fa=$needsTwoStep · $reason · " +
                BloksLoginParser.safeErrorSummary(body)
        )
        if (response.code() >= 400 || reason == "no explicit error marker") {
            observer.log(
                TerminalLevel.INFO,
                "login response summary: ${BloksLoginParser.safeErrorSummary(body)}"
            )
        }

        if (response.code() == 0) {
            observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "network error")
            throw AuthFailedException("Network unreachable during login.")
        }

        if (wrongPassword) {
            observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "wrong password")
            throw AuthFailedException("Instagram rejected the username/password combination.")
        }

        val payload = BloksLoginParser.parse(body)
        if (payload != null && payload.isSuccess) {
            applySession(payload)
            LoggingInterceptor.logInfo("AUTH", "login session acquired (layout)")
            executedSteps += "3e. send_login_request (session minted)"
            observer.log(TerminalLevel.GOOD, "session acquired")
            observer.step(LoginStep.SUBMIT, StepStatus.DONE, "HTTP ${response.code()} · session")
            delay(150)
            finishSession(observer)
            return sessionResult(cleanUsername, was2fa = false)
        }

        if (deviceFingerprint.sessionId.isNotBlank() && deviceFingerprint.dsUserId.isNotBlank()) {
            LoggingInterceptor.logInfo("AUTH", "login session acquired (headers/cookies)")
            executedSteps += "3e. send_login_request (cookies)"
            observer.log(TerminalLevel.GOOD, "session acquired")
            observer.step(LoginStep.SUBMIT, StepStatus.DONE, "HTTP ${response.code()} · session")
            delay(150)
            finishSession(observer)
            return sessionResult(cleanUsername, was2fa = false)
        }

        val twoStepContext = BloksLoginParser.extractTwoStepContext(body)
        if (twoStepContext.isNotBlank() || needsTwoStep) {
            deviceFingerprint.twoFactorContext = twoStepContext
            deviceFingerprint.selfUsername = cleanUsername
            executedSteps += "3e. send_login_request (two-factor required)"
            observer.log(TerminalLevel.WARN, "two-factor verification required")
            observer.step(LoginStep.SUBMIT, StepStatus.DONE, "two-factor required")
            throw TwoFactorRequiredException(
                twoStepContext,
                "Two-factor verification is required for this account."
            )
        }

        observer.step(LoginStep.SUBMIT, StepStatus.FAILED, "no session")
        val httpLabel = listOf(response.code().toString(), response.message().trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        throw AuthFailedException(
            "Instagram did not return a session (HTTP $httpLabel, $reason)."
        )
    }

    // ---------------------------------------------------------------- session

    private fun applySession(payload: BloksLoginParser.Payload) {
        deviceFingerprint.igAuth = payload.authorization
        deviceFingerprint.sessionId = payload.sessionId
        deviceFingerprint.dsUserId = payload.dsUserId
        deviceFingerprint.selfUserId = payload.dsUserId
        payload.rur?.takeIf { it.isNotBlank() }?.let { deviceFingerprint.rur = it.trim('"') }
        payload.wwwClaim?.takeIf { it.isNotBlank() }?.let { deviceFingerprint.serverWwwClaim = it }
        payload.username?.takeIf { it.isNotBlank() }?.let { deviceFingerprint.selfUsername = it }
    }

    private suspend fun finishSession(observer: LoginObserver) {
        observer.step(LoginStep.SESSION, StepStatus.RUNNING, "verifying session")
        observer.log(TerminalLevel.INFO, "GET /api/v1/accounts/current_user/")
        val probe = runCatching { apiClient.currentUser() }.getOrNull()
        val code = probe?.code() ?: 0
        if (code == 401 || code == 403) {
            observer.step(LoginStep.SESSION, StepStatus.FAILED, "HTTP $code")
            throw AuthFailedException("Instagram rejected the new session (HTTP $code).")
        }
        if (probe != null && probe.isSuccessful) {
            runCatching {
                val raw = apiClient.readRaw(probe)
                val root = json.parseToJsonElement(raw).jsonObject
                val user = root["user"] as? JsonObject
                (user?.get("pk") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }?.let {
                    deviceFingerprint.selfUserId = it
                }
                (user?.get("username") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }?.let {
                    deviceFingerprint.selfUsername = it
                }
            }
        }
        observer.log(
            if (probe != null && probe.isSuccessful) TerminalLevel.GOOD else TerminalLevel.WARN,
            "session probe HTTP $code"
        )
        LoggingInterceptor.logInfo(
            "AUTH",
            "session probe HTTP $code ${if (probe != null && probe.isSuccessful) "ok" else "unconfirmed"}"
        )
        observer.step(
            LoginStep.SESSION, StepStatus.DONE,
            if (probe != null && probe.isSuccessful) "verified" else "HTTP $code"
        )
        deviceFingerprint.selfUsername = deviceFingerprint.selfUsername.ifBlank { "account" }
    }

    private fun sessionResult(username: String, was2fa: Boolean) = LoginResult(
        success = true,
        sessionId = deviceFingerprint.sessionId,
        userId = deviceFingerprint.selfUserId.ifBlank { deviceFingerprint.dsUserId },
        username = deviceFingerprint.selfUsername.ifBlank { username },
        was2faFlow = was2fa
    )

    // ---------------------------------------------------------------- pre-login structural check

    suspend fun runPreloginStructuralCheck(
        observer: LoginObserver = NoopLoginObserver,
        username: String = ""
    ): Boolean {
        executedSteps.clear()
        deviceFingerprint.clearSession()
        observer.step(LoginStep.DEVICE, StepStatus.RUNNING, "structural pre-login check")
        if (!prepareAttestation(observer)) {
            LoggingInterceptor.logInfo("ATTEST", "prelogin_check result=failed reason=attestation")
            return false
        }

        val oxygenResponse = runCatching { apiClient.oxygenPreloads() }.getOrNull()
        val oxygenCode = oxygenResponse?.code() ?: 0
        LoggingInterceptor.logInfo("CAA", "prelogin oxygen_preloads HTTP $oxygenCode")
        if (oxygenCode == 429) {
            LoggingInterceptor.logInfo("ATTEST", "prelogin_check result=failed reason=oxygen_429")
            return false
        }

        val keyCached = PasswordEncryptor.isAvailable()
        val keyReady = keyCached ||
            runCatching { apiClient.syncPasswordKey() }.getOrDefault(false)
        if (!keyCached) {
            runCatching { apiClient.launcherSync() }
        }

        val keystoreResponse = runCatching { apiClient.createAndroidKeystore() }.getOrNull()
        val nonce = deviceFingerprint.challengeNonce
        val attestHeader = if (nonce.isNotBlank()) {
            runCatching { apiClient.buildAttestHeader(nonce) }.getOrNull()
        } else {
            null
        }
        val aac = runCatching { apiClient.fetchCaaAccessContext() }.getOrDefault("")
        val logProfiles = if (aac.isNotBlank()) {
            runCatching { apiClient.logProfilesAts() }.getOrNull()
        } else {
            null
        }
        val badge = if (aac.isNotBlank()) {
            runCatching { apiClient.badgeFetch() }.getOrNull()
        } else {
            null
        }
        val homepage = if (aac.isNotBlank()) {
            runCatching { apiClient.loginHomepage(username) }.getOrNull()
        } else {
            null
        }
        val oauth = if (aac.isNotBlank()) {
            runCatching { apiClient.caaOauthTokenFetch(username) }.getOrNull()
        } else {
            null
        }
        val logProfilesCode = logProfiles?.code() ?: 0
        val badgeCode = badge?.code() ?: 0
        val homepageCode = homepage?.code() ?: 0
        val oauthCode = oauth?.code() ?: 0
        val homeOk = username.isBlank() || homepage?.isSuccessful == true
        val oauthOk = username.isBlank() || oauth?.isSuccessful == true
        val ok = oxygenResponse?.isSuccessful == true && keyReady &&
            attestHeader != null && aac.isNotBlank() &&
            logProfiles?.isSuccessful == true && badge?.isSuccessful == true &&
            homeOk && oauthOk
        LoggingInterceptor.logInfo(
            "ATTEST",
            "prelogin_check result=${if (ok) "ready" else "failed"} " +
                "oxygen_http=$oxygenCode key_ready=$keyReady " +
                "key_cached=$keyCached " +
                "create_ks_http=${keystoreResponse?.code() ?: 0} " +
                "attest_header=${attestHeader != null} aac=${aac.isNotBlank()} " +
                "log_profiles_http=$logProfilesCode badge_http=$badgeCode " +
                "login_homepage_http=$homepageCode oauth_http=$oauthCode"
        )
        return ok
    }

    // ---------------------------------------------------------------- attestation

    suspend fun prepareAttestation(
        observer: LoginObserver = NoopLoginObserver,
        verificationAllowMissingZca2Receipt: Boolean = false
    ): Boolean {
        observer.log(TerminalLevel.INFO, "preparing ZCA v1 AKA proof")
        val zcaV1 = runCatching { zcaAttestationManager.ensureZcaV1Header() }.getOrDefault(false)
        if (!zcaV1) {
            observer.log(TerminalLevel.ERROR, "ZCA v1 AKA proof unavailable")
            return false
        }
        observer.log(TerminalLevel.GOOD, "ZCA v1 AKA proof ready")

        observer.log(TerminalLevel.INFO, "registering USDID identity")
        val usdid = runCatching { usdidRegistrationManager.ensureRegistered() }.getOrNull()
        if (usdid == null || !usdid.success) {
            observer.log(
                TerminalLevel.ERROR,
                "USDID registration failed: ${usdid?.summary ?: "exception"}"
            )
            return false
        }
        observer.log(TerminalLevel.GOOD, "USDID identity registered")

        observer.log(TerminalLevel.INFO, "fetching ZCA v2 receipt")
        val zcaV2 = runCatching { zcaAttestationManager.ensureZca2Receipt() }.getOrDefault(false)
        if (!zcaV2) {
            if (VerificationPolicy.canProceedWithoutZca2(BuildConfig.DEBUG, verificationAllowMissingZca2Receipt)) {
                observer.log(
                    TerminalLevel.WARN,
                    "ZCA v2 receipt unavailable on emulator; debug verification continues without x-meta-zca2"
                )
                return true
            }
            observer.log(TerminalLevel.ERROR, "ZCA v2 receipt unavailable")
            return false
        }
        observer.log(TerminalLevel.GOOD, "ZCA v2 receipt ready")
        return true
    }

    // ---------------------------------------------------------------- profile

    private data class ProfileCall<T>(
        val response: Response<T>?,
        val status: String
    )

    private suspend fun <T> profileCall(
        label: String,
        observer: LoginObserver,
        call: suspend () -> Response<T>
    ): ProfileCall<T> {
        val result = runCatching { call() }
        val response = result.getOrNull()
        val status = when {
            result.isFailure ->
                "error ${result.exceptionOrNull()?.javaClass?.simpleName ?: "unknown"}"
            response == null -> "no response"
            else -> "HTTP ${response.code()}"
        }
        if (response?.isSuccessful != true) {
            observer.log(TerminalLevel.WARN, "$label $status")
        }
        LoggingInterceptor.logInfo("PROFILE", "$label $status")
        return ProfileCall(response, status)
    }

    suspend fun fetchProfile(
        observer: LoginObserver = NoopLoginObserver
    ): OwnProfileData {
        val steps = executedSteps.toMutableList()

        observer.step(LoginStep.PROFILE, StepStatus.RUNNING, "loading account")
        observer.log(TerminalLevel.INFO, "GET /api/v1/multiple_accounts/get_account_family/")
        val familyCall = profileCall("account_family", observer) { apiClient.getAccountFamily() }
        val family = familyCall.response?.body()
        val account = family?.current_account
            ?: family?.main_accounts?.firstOrNull()
            ?: family?.child_accounts?.firstOrNull()
        val rawUserId = account?.user_id
            ?: account?.pk
            ?: deviceFingerprint.selfUserId.ifBlank { deviceFingerprint.dsUserId }
        if (rawUserId.isBlank()) {
            observer.step(LoginStep.PROFILE, StepStatus.FAILED, "account unresolved")
            throw AuthFailedException("Could not resolve your account id.")
        }
        val userId = runCatching {
            ProfileEndpointPaths.requireNumericUserId(rawUserId)
        }.getOrElse {
            observer.step(LoginStep.PROFILE, StepStatus.FAILED, "account id is not numeric")
            throw AuthFailedException("Could not resolve your account id.")
        }
        deviceFingerprint.selfUserId = userId
        account?.username?.takeIf { it.isNotBlank() }?.let { deviceFingerprint.selfUsername = it }
        val avatarFallback = account?.profile_pic_url.orEmpty()
        steps += "P1. account_family (${familyCall.status})"
        delay(120)

        observer.log(TerminalLevel.INFO, "GET /api/v1/users/{id}/info/")
        val infoCall = profileCall("users/{id}/info", observer) { apiClient.getUserInfo(userId) }
        var detail: ProfileUserDetail? = infoCall.response?.body()?.user
        steps += "P2. users/{id}/info (${infoCall.status})"
        delay(100)

        val streamCall = profileCall("users/{id}/info_stream", observer) {
            apiClient.postUserInfoStream(userId)
        }
        val streamUser = extractUser(apiClient.readRaw(streamCall.response))
        if (detail == null) {
            detail = streamUser
        } else if (streamUser != null) {
            detail = detail.copy(
                biography = detail.biography?.takeIf { it.isNotBlank() } ?: streamUser.biography,
                bio_links = detail.bio_links?.takeIf { it.isNotEmpty() } ?: streamUser.bio_links,
                external_url = detail.external_url?.takeIf { it.isNotBlank() } ?: streamUser.external_url,
                hd_profile_pic_url_info = detail.hd_profile_pic_url_info ?: streamUser.hd_profile_pic_url_info
            )
        }
        steps += "P3. users/{id}/info_stream (${streamCall.status})"
        delay(100)

        val highlightsCall = profileCall("highlights_tray", observer) {
            apiClient.getHighlightsTray(userId)
        }
        val highlights: List<HighlightReelItem> = highlightsCall.response?.body()?.tray.orEmpty()
        steps += "P4. highlights_tray (${highlightsCall.status}, ${highlights.size})"
        delay(100)

        // v460 only proves /api/v1/text_feed/ig_text_post_app_new_activity_feed_count/
        // (a fixed Threads activity-count action), not a per-user profile text-post count.
        // Keep this N/A instead of calling a fabricated route or reporting a false zero.
        steps += "P5. text_feed N/A (no verified profile endpoint)"
        LoggingInterceptor.logInfo("PROFILE", "text_feed N/A (no verified profile endpoint)")

        observer.step(LoginStep.MEDIA, StepStatus.RUNNING, "loading posts")
        observer.log(TerminalLevel.INFO, "GET /api/v1/feed/user/{id}/")
        val feedCall = profileCall("feed/user", observer) { apiClient.getUserFeed(userId) }
        val posts: List<MediaFeedItem> = feedCall.response?.body()?.items.orEmpty()
        steps += "P6. feed/user (${feedCall.status}, ${posts.size} posts)"

        val finalUsername = detail?.username?.takeIf { it.isNotBlank() }
            ?: deviceFingerprint.selfUsername
        deviceFingerprint.selfUsername = finalUsername
        observer.log(
            TerminalLevel.GOOD,
            "${posts.size} posts · ${highlights.size} highlights · text N/A"
        )
        LoggingInterceptor.logInfo(
            "PROFILE",
            "profile loaded posts=${posts.size} highlights=${highlights.size} text=N/A"
        )
        observer.step(LoginStep.PROFILE, StepStatus.DONE, "profile loaded")
        observer.step(
            LoginStep.MEDIA, StepStatus.DONE,
            "${posts.size} posts · ${highlights.size} highlights"
        )

        return OwnProfileData(
            userId = userId,
            username = finalUsername,
            fullName = detail?.full_name.orEmpty(),
            biography = detail?.biography.orEmpty(),
            avatarUrl = detail?.bestAvatarUrl?.takeIf { it.isNotBlank() } ?: avatarFallback,
            mediaCount = detail?.media_count ?: posts.size,
            followerCount = detail?.follower_count ?: 0,
            followingCount = detail?.following_count ?: 0,
            isPrivate = detail?.is_private ?: false,
            isVerified = detail?.is_verified ?: false,
            is2faEnabled = deviceFingerprint.is2faEnabled,
            category = detail?.category,
            pronouns = detail?.pronouns.orEmpty(),
            externalUrl = detail?.external_url,
            bioLinks = detail?.bio_links.orEmpty(),
            highlights = highlights,
            posts = posts,
            textFeedCount = null,
            executedFlowName = "Password login → profile",
            executedSteps = steps
        )
    }

    private fun extractUser(raw: String): ProfileUserDetail? {
        if (raw.isBlank()) return null
        return runCatching {
            val obj = json.parseToJsonElement(raw) as? JsonObject ?: return@runCatching null
            val user = obj["user"] as? JsonObject ?: return@runCatching null
            json.decodeFromJsonElement(ProfileUserDetail.serializer(), user)
        }.getOrNull()
    }
}
