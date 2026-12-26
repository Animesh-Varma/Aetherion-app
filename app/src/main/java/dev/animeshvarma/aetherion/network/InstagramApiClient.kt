package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.crypto.KeystoreManager
import dev.animeshvarma.aetherion.crypto.PasswordEncryptor
import dev.animeshvarma.aetherion.crypto.UsdidSigner
import dev.animeshvarma.aetherion.network.interceptors.CanonicalHeaderInterceptor
import dev.animeshvarma.aetherion.network.interceptors.CronetRoutingInterceptor
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import dev.animeshvarma.aetherion.network.interceptors.SignatureInterceptor
import dev.animeshvarma.aetherion.network.interceptors.ZstdCompressionInterceptor
import dev.animeshvarma.aetherion.network.models.AccountFamilyResponse
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import dev.animeshvarma.aetherion.network.models.ReelsTrayResponse
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import dev.animeshvarma.aetherion.notes.NotesApi
import dev.animeshvarma.aetherion.util.BandwidthTracker
import dev.animeshvarma.aetherion.util.ConnectionInfo
import dev.animeshvarma.aetherion.util.Constants
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import dev.animeshvarma.aetherion.util.DeviceProfile
import dev.animeshvarma.aetherion.util.NavChainTracker
import dev.animeshvarma.aetherion.util.ServerClock
import dev.animeshvarma.aetherion.util.TigonHeaderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.UUID
import java.util.concurrent.TimeUnit

class InstagramApiClient(
    private val deviceFingerprint: DeviceFingerprint,
    private val deviceProfile: DeviceProfile,
    private val connectionInfo: ConnectionInfo,
    private val bandwidthTracker: BandwidthTracker,
    private val cronetTransport: CronetTransport,
    private val keystoreManager: KeystoreManager,
    private val usdidSigner: UsdidSigner,
    private val mobileConfigStore: MobileConfigStore,
    private val scope: CoroutineScope
) {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    init {
        PasswordEncryptor.restoreFromDeviceFingerprint(deviceFingerprint)
    }

    private val navChainTracker = NavChainTracker()
    private val tigonHeaderState = TigonHeaderState(
        networkTagProvider = { connectionInfo.appNetSessionNetworkTag() }
    )

    /** Process-start network binding: first direct-flow request carries nc=1/fc=1/bc=0. */
    fun onInitialNetworkBinding() {
        tigonHeaderState.onNetworkChange()
    }

    fun onAppForeground() {
        tigonHeaderState.onForeground()
    }

    fun onAppBackground() {
        tigonHeaderState.onBackground()
    }

    fun onNetworkChanged() {
        tigonHeaderState.onNetworkChange()
    }

    fun recordNavigation(screenClass: String, moduleName: String, source: String) {
        navChainTracker.record(screenClass, moduleName, source)
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(
                SignatureInterceptor(
                    deviceFingerprint,
                    deviceProfile,
                    connectionInfo,
                    usdidSigner,
                    tigonHeaderState,
                    bandwidthTracker,
                    navChainTracker,
                    mobileConfigStore
                )
            )
            .addInterceptor(LoggingInterceptor())
            .addInterceptor(CronetRoutingInterceptor(cronetTransport, bandwidthTracker))
            // OkHttp network path remains for non-first-party hosts (and Cronet-unavailable
            // fallback); the Cronet path owns Accept-Encoding/decompression itself.
            .addNetworkInterceptor(ZstdCompressionInterceptor())
            .addNetworkInterceptor(CanonicalHeaderInterceptor(bandwidthTracker))
            .connectTimeout(Constants.REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(Constants.REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(Constants.REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(Constants.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    private val api = retrofit.create(InstagramApiService::class.java)
    private var lastBuiltAttestHeader: String? = null
    private var lastBuiltAttestNonce: String? = null

    private val bkClientContext: String
        get() = buildJsonObject {
            put("bloks_version", Constants.BLOKS_VERSION)
            put("styles_id", "instagram")
            putJsonArray("theme_params") {
                add(
                    buildJsonObject {
                        putJsonArray("value") { add(JsonPrimitive("three_neutral_gray")) }
                        put("design_system_name", "XMDS")
                    }
                )
            }
        }.toString()

    // ================================================================
    // Bootstrap: password encryption key
    // ================================================================

    suspend fun syncPasswordKey(): Boolean {
        val qe = runCatching { api.qeSync(deviceFingerprint.deviceId) }.getOrNull()
        if (qe != null) {
            PasswordEncryptor.syncFromHeaders(
                qe.headers()["ig-set-password-encryption-key-id"],
                qe.headers()["ig-set-password-encryption-pub-key"],
                deviceFingerprint
            )
            LoggingInterceptor.logInfo(
                "PWD",
                "qe/sync HTTP ${qe.code()} key=${if (PasswordEncryptor.isAvailable()) "ready" else "missing"}"
            )
        } else {
            LoggingInterceptor.logInfo("PWD", "qe/sync request failed")
        }
        if (PasswordEncryptor.isAvailable()) return true

        // Some builds expose the same response headers on launcher/sync; try it before fallback.
        val launcher = runCatching { api.launcherSync(deviceFingerprint.deviceId) }.getOrNull()
        if (launcher != null) {
            PasswordEncryptor.syncFromHeaders(
                launcher.headers()["ig-set-password-encryption-key-id"],
                launcher.headers()["ig-set-password-encryption-pub-key"],
                deviceFingerprint
            )
            LoggingInterceptor.logInfo(
                "PWD",
                "launcher/sync HTTP ${launcher.code()} key=${if (PasswordEncryptor.isAvailable()) "ready" else "missing"}"
            )
        }
        return PasswordEncryptor.isAvailable()
    }

    suspend fun launcherSync() {
        runCatching { api.launcherSync(deviceFingerprint.deviceId) }
            .onSuccess { LoggingInterceptor.logInfo("API", "launcher/sync HTTP ${it.code()}") }
            .onFailure { LoggingInterceptor.logInfo("API", "launcher/sync failed") }
    }

    suspend fun probeMobileConfig(): Response<ResponseBody> =
        api.mobileConfigProbe(
            MobileConfigConstants.signedBody(
                deviceId = deviceFingerprint.deviceId,
                familyDeviceId = deviceFingerprint.familyDeviceId
            )
        )

    private fun directDeviceIds() = DirectLoginPayloads.DeviceIds(
        androidId = deviceFingerprint.androidId,
        familyDeviceId = deviceFingerprint.familyDeviceId,
        waterfallId = deviceFingerprint.waterfallId,
        mid = deviceFingerprint.mid,
        qeDeviceId = deviceFingerprint.deviceId
    )

    suspend fun oxygenPreloads(loggedOutUser: String = ""): Response<ResponseBody> {
        val params = DirectLoginPayloads.buildOxygenPreloadsParams(
            ids = directDeviceIds(),
            loggedOutUser = loggedOutUser
        )
        return api.oxygenPreloads(
            params = params,
            bkClientContext = bkClientContext,
            bloksVersioningId = Constants.BLOKS_VERSION
        )
    }

    // ================================================================
    // Attestation
    // ================================================================

    suspend fun createAndroidKeystore(): Response<ResponseBody>? {
        // Keep one stable AndroidKeyStore attestation key across challenge request, header and sessions.
        val requestKeyHash = keystoreManager.getKeyHash()
        LoggingInterceptor.lastCreateKeyHash = requestKeyHash
        LoggingInterceptor.lastCreateChallengeNonce = null
        val response = runCatching {
            api.createAndroidKeystore(
                appScopedDeviceId = deviceFingerprint.deviceId,
                keyHash = requestKeyHash
            )
        }.getOrNull() ?: return null
        val body = readRaw(response)
        val nonce = runCatching {
            json.parseToJsonElement(body).jsonObject["challenge_nonce"]
                ?.let { (it as? JsonPrimitive)?.content }
                .orEmpty()
        }.getOrDefault("")
        if (nonce.isNotBlank()) {
            deviceFingerprint.challengeNonce = nonce
            LoggingInterceptor.lastCreateChallengeNonce = nonce
        }
        LoggingInterceptor.logInfo(
            "ATTEST",
            "create_android_keystore HTTP ${response.code()} " +
                "nonce=${if (nonce.isNotBlank()) "acquired" else "missing"} " +
                "nonce_len=${nonce.length} key_hash_len=${requestKeyHash.length}"
        )
        return response
    }

    fun buildAttestHeader(challengeNonce: String): String {
        require(challengeNonce.isNotBlank()) { "challengeNonce must not be blank" }
        // Never regenerate the key here: the header must sign with the same key/hash sent to
        // attestation/create_android_keystore/.
        val header = keystoreManager.buildAttestParamsHeader(challengeNonce)
        val currentKeyHash = keystoreManager.getKeyHash()
        val keyMatches = LoggingInterceptor.lastCreateKeyHash != null &&
            LoggingInterceptor.lastCreateKeyHash == currentKeyHash
        val nonceMatches = LoggingInterceptor.lastCreateChallengeNonce == challengeNonce
        LoggingInterceptor.logInfo(
            "ATTEST",
            "attest header built len=${header.length} " +
                "key_hash_matches_create = $keyMatches nonce_matches_response = $nonceMatches " +
                "challenge_len=${challengeNonce.length}"
        )
        lastBuiltAttestHeader = header
        lastBuiltAttestNonce = challengeNonce
        return header
    }

    // ================================================================
    // CAA client data / access context
    // ================================================================

    suspend fun fetchCaaAccessContext(): String {
        // Captured direct flow sends an empty AAC on this call; the response mints the new AAC.
        val params = DirectLoginPayloads.buildProcessClientDataParams(
            ids = directDeviceIds(),
            aac = ""
        )

        val response = runCatching {
            api.caaProcessClientData(
                extraHeaders = emptyMap(),
                params = params,
                bkClientContext = bkClientContext,
                bloksVersioningId = Constants.BLOKS_VERSION
            )
        }.getOrNull()
        val body = readRaw(response)
        val aac = extractAac(body)
        if (aac.isNotBlank()) {
            deviceFingerprint.caaAccessContext = aac
            LoggingInterceptor.logInfo("CAA", "process_client_data HTTP ${response?.code() ?: 0} aac=acquired")
        } else {
            LoggingInterceptor.logInfo("CAA", "process_client_data HTTP ${response?.code() ?: 0} aac=missing")
        }
        return aac
    }

    suspend fun logProfilesAts(
        impressionId: String = UUID.randomUUID().toString()
    ): Response<ResponseBody>? {
        val params = DirectLoginPayloads.buildLogProfilesAtsParams(
            ids = directDeviceIds(),
            aac = deviceFingerprint.caaAccessContext,
            impressionId = impressionId
        )
        return runCatching {
            api.caaLogProfilesAts(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
        }
            .onSuccess { LoggingInterceptor.logInfo("CAA", "log_profiles_ats HTTP ${it.code()}") }
            .onFailure { LoggingInterceptor.logInfo("CAA", "log_profiles_ats request failed") }
            .getOrNull()
    }

    suspend fun badgeFetch(): Response<ResponseBody>? {
        val params = DirectLoginPayloads.buildBadgeFetchParams(
            ids = directDeviceIds(),
            aac = deviceFingerprint.caaAccessContext
        )
        return runCatching {
            api.caaBadgeFetch(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
        }
            .onSuccess { LoggingInterceptor.logInfo("CAA", "badge_fetch HTTP ${it.code()}") }
            .onFailure { LoggingInterceptor.logInfo("CAA", "badge_fetch request failed") }
            .getOrNull()
    }

    suspend fun loginHomepage(username: String): Response<ResponseBody>? {
        val params = DirectLoginPayloads.buildLoginHomepageParams(
            ids = directDeviceIds(),
            aac = deviceFingerprint.caaAccessContext,
            username = username
        )
        return runCatching {
            api.caaLoginHomepage(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
        }
            .onSuccess { LoggingInterceptor.logInfo("CAA", "login_homepage HTTP ${it.code()}") }
            .onFailure { LoggingInterceptor.logInfo("CAA", "login_homepage request failed") }
            .getOrNull()
    }

    suspend fun caaOauthTokenFetch(username: String): Response<ResponseBody>? {
        val params = DirectLoginPayloads.buildOauthTokenFetchParams(
            ids = directDeviceIds(),
            aac = deviceFingerprint.caaAccessContext,
            username = username
        )
        return runCatching {
            api.caaOauthTokenFetch(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
        }
            .onSuccess { LoggingInterceptor.logInfo("CAA", "oauth.token.fetch HTTP ${it.code()}") }
            .onFailure { LoggingInterceptor.logInfo("CAA", "oauth.token.fetch request failed") }
            .getOrNull()
    }

    // ================================================================
    // Login request
    // ================================================================

    suspend fun sendLoginRequest(
        username: String,
        password: String,
        loginAttemptCount: Int = 1,
        attestHeader: String? = null
    ): Response<ResponseBody> {
        val timestamp = ServerClock.epochSeconds().toString()
        val encryptedPassword = buildEncryptedPassword(password, timestamp)
        val idSeed = DeviceFingerprint.randomHex(4) + "ig"

        val params = DirectLoginPayloads.buildSendLoginParams(
            ids = directDeviceIds(),
            aac = deviceFingerprint.caaAccessContext,
            username = username,
            encryptedPassword = encryptedPassword,
            passwordContainsNonAscii = !password.all { it.code < 128 },
            loginAttemptCount = loginAttemptCount,
            idSeed = idSeed
        )

        val attestParams = when {
            !attestHeader.isNullOrBlank() -> attestHeader
            deviceFingerprint.challengeNonce.isNotBlank() -> {
                val nonce = deviceFingerprint.challengeNonce
                lastBuiltAttestHeader?.takeIf { lastBuiltAttestNonce == nonce } ?: runCatching {
                    buildAttestHeader(nonce)
                }.getOrDefault("")
            }
            else -> ""
        }
        val headers = if (attestParams.isNotBlank()) {
            mapOf("X-IG-Attest-Params" to attestParams)
        } else {
            emptyMap()
        }
        LoggingInterceptor.logInfo(
            "AUTH",
            "send_login_request aac=${if (deviceFingerprint.caaAccessContext.isNotBlank()) "acquired" else "missing"} " +
                "attestation=${if (attestParams.isNotBlank()) "present" else "missing"} " +
                "attest_header_len=${attestParams.length}"
        )

        return api.sendLoginRequest(
            extraHeaders = headers,
            params = params,
            bkClientContext = bkClientContext,
            bloksVersioningId = Constants.BLOKS_VERSION
        )
    }

    // ================================================================
    // 2FA screens/actions
    // ================================================================

    suspend fun twoStepEntrypoint(context: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") {
                put("device_id", deviceFingerprint.androidId)
                put("is_whatsapp_installed", JsonPrimitive(0))
                put("cloud_trust_token", JsonNull)
                put("machine_id", deviceFingerprint.mid)
            }
            putJsonObject("server_params") {
                put("should_fallback_to_sms", JsonPrimitive(0))
                put("family_device_id", deviceFingerprint.familyDeviceId)
                put("device_id", deviceFingerprint.androidId)
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepEntrypoint(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    suspend fun twoStepMethodPicker(context: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") {
                put("is_whatsapp_installed", JsonPrimitive(0))
                put("cloud_trust_token", JsonNull)
            }
            putJsonObject("server_params") {
                put("should_fallback_to_sms", JsonPrimitive(0))
                put("device_id", deviceFingerprint.androidId)
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepMethodPicker(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    suspend fun twoStepSelectTotp(context: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") {
                put("family_device_id", deviceFingerprint.familyDeviceId)
                put("selected_method", "totp")
                put("cloud_trust_token", JsonNull)
                put("network_bssid", JsonNull)
            }
            putJsonObject("server_params") {
                put("should_fallback_to_sms", JsonPrimitive(0))
                put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(36707139))
                put("device_id", deviceFingerprint.androidId)
                put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepSelectMethod(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    suspend fun twoStepEnterTotpScreen(context: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") { put("cloud_trust_token", JsonNull) }
            putJsonObject("server_params") {
                put("device_id", deviceFingerprint.androidId)
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepEnterTotpCode(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    suspend fun twoStepVerifyCode(context: String, code: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") {
                put("auth_secure_device_id", JsonPrimitive(""))
                put("block_store_machine_id", JsonPrimitive(""))
                put("code", code)
                put("should_trust_device", JsonPrimitive(0))
                put("family_device_id", deviceFingerprint.familyDeviceId)
                put("device_id", deviceFingerprint.androidId)
                put("cloud_trust_token", JsonNull)
                put("network_bssid", JsonNull)
                put("machine_id", deviceFingerprint.mid)
            }
            putJsonObject("server_params") {
                put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(36707139))
                put("device_id", deviceFingerprint.androidId)
                put("spectra_reg_login_data", JsonNull)
                put("challenge", "totp")
                put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepVerifyCode(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    suspend fun twoStepHasBeenAllowed(context: String): Response<ResponseBody> {
        val params = buildJsonObject {
            putJsonObject("client_input_params") {
                put("auth_secure_device_id", JsonPrimitive(""))
                put("block_store_machine_id", JsonPrimitive(""))
                put("family_device_id", deviceFingerprint.familyDeviceId)
                put("should_trust_device", JsonPrimitive(0))
                put("device_id", deviceFingerprint.androidId)
                put("cloud_trust_token", JsonNull)
                put("network_bssid", JsonNull)
                put("machine_id", deviceFingerprint.mid)
            }
            putJsonObject("server_params") {
                put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(36707139))
                put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
                put("device_id", deviceFingerprint.androidId)
                put("two_step_verification_context", context)
            }
        }.toString()
        return api.twoStepHasBeenAllowed(emptyMap(), params, bkClientContext, Constants.BLOKS_VERSION)
    }

    // ================================================================
    // GraphQL / upload helpers for attestation identity
    // ================================================================

    suspend fun uploadAndroidKeystoreKey(
        appScopedDeviceId: String,
        keyHash: String,
        certificateChain: String
    ): Response<ResponseBody> = api.uploadAndroidKeystoreKey(
        appScopedDeviceId = appScopedDeviceId,
        keyHash = keyHash,
        certificateChain = certificateChain
    )

    suspend fun postAttestationGraphQl(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        endpoint: String = Constants.GRAPHQL_WWW_URL
    ): Response<ResponseBody> {
        val fields = mapOf(
            "method" to "post",
            "format" to "json",
            "server_timestamps" to "true",
            "locale" to "user",
            "fb_api_req_friendly_name" to friendlyName,
            "client_doc_id" to docId,
            "variables" to variablesJson
        )
        val headers = mapOf(
            "x-fb-friendly-name" to friendlyName,
            "x-root-field-name" to rootField,
            "x-client-doc-id" to docId,
            "x-graphql-client-library" to Constants.GRAPHQL_CLIENT_LIBRARY,
            "x-ig-client-endpoint" to Constants.OXYGEN_CLIENT_ENDPOINT,
            "priority" to "u=3, i"
        )
        return api.postGraphQlRaw(endpoint, headers, fields)
    }

    /**
     * Post-session Notes GraphQL call. Auth/attestation/device headers remain owned by
     * SignatureInterceptor and Cronet; this helper supplies only the captured Notes envelope
     * headers (including the per-screen x-ig-client-endpoint and never x-ig-www-claim).
     */
    suspend fun postNotesGraphQl(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String? = null,
        endpoint: String = Constants.GRAPHQL_WWW_URL
    ): Response<ResponseBody> {
        val headers = NotesApi.Form.headers(
            friendlyName = friendlyName,
            rootField = rootField,
            docId = docId,
            clientEndpoint = clientEndpoint
        )
        return api.postNotesGraphQlRaw(
            url = endpoint,
            extraHeaders = headers,
            method = NotesApi.Form.METHOD,
            format = NotesApi.Form.FORMAT,
            serverTimestamps = NotesApi.Form.SERVER_TIMESTAMPS,
            locale = NotesApi.Form.LOCALE,
            friendlyName = friendlyName,
            docId = docId,
            variables = variablesJson
        )
    }

    // ================================================================
    // Read-only post-session endpoints
    // ================================================================

    suspend fun currentUser(): Response<ResponseBody> = api.currentUserRaw()

    suspend fun getAccountFamily(): Response<AccountFamilyResponse> = api.getAccountFamily()

    suspend fun getUsernameProfile(username: String): Response<UserProfileResponse> =
        api.getUsernameInfo(username)

    suspend fun getUserInfo(userId: String): Response<UserProfileResponse> =
        api.getUserInfo(ProfileEndpointPaths.requireNumericUserId(userId))

    suspend fun postUserInfoStream(userId: String): Response<ResponseBody> =
        api.postUserInfoStream(
            userId = ProfileEndpointPaths.requireNumericUserId(userId),
            uuid = deviceFingerprint.deviceId
        )

    suspend fun getHighlightsTray(userId: String): Response<HighlightsTrayResponse> =
        api.getHighlightsTray(ProfileEndpointPaths.requireNumericUserId(userId))

    suspend fun getUserFeed(userId: String): Response<UserFeedResponse> =
        api.getUserFeed(ProfileEndpointPaths.requireNumericUserId(userId))

    suspend fun postReelsTray(): Response<ReelsTrayResponse> = api.postReelsTray(deviceFingerprint.deviceId)

    // ---- Normal read-only warm-up traffic ----
    suspend fun postWarmUpReelsTray(
        reason: String,
        timezoneOffset: String,
        traySessionId: String,
        requestId: String,
        uuid: String,
        pageSize: String
    ): Response<ResponseBody> = api.postReelsTrayWarmUp(
        reason = reason,
        timezoneOffset = timezoneOffset,
        traySessionId = traySessionId,
        requestId = requestId,
        uuid = uuid,
        pageSize = pageSize
    )

    suspend fun postWarmUpFeedTimeline(fields: Map<String, String>): Response<ResponseBody> =
        api.postFeedTimelineWarmUp(
            hasCameraPermission = fields.getValue("has_camera_permission"),
            clientSeenStoreMediaList = fields.getValue("client_seen_store_media_list"),
            feedViewInfo = fields.getValue("feed_view_info"),
            phoneId = fields.getValue("phone_id"),
            reason = fields.getValue("reason"),
            batteryLevel = fields.getValue("battery_level"),
            timezoneOffset = fields.getValue("timezone_offset"),
            clientRecordedRequestTimeMs = fields.getValue("client_recorded_request_time_ms"),
            deviceTimezoneName = fields.getValue("device_timezone_name"),
            deviceId = fields.getValue("device_id"),
            requestId = fields.getValue("request_id"),
            isPullToRefresh = fields.getValue("is_pull_to_refresh"),
            uuid = fields.getValue("_uuid"),
            pushDisabled = fields.getValue("push_disabled"),
            includeAttributionUiData = fields.getValue("include_attribution_ui_data"),
            isCharging = fields.getValue("is_charging"),
            isNonFeedSurface = fields.getValue("is_non_feed_surface"),
            isDarkMode = fields.getValue("is_dark_mode"),
            willSoundOn = fields.getValue("will_sound_on"),
            sessionId = fields.getValue("session_id"),
            bloksVersioningId = fields.getValue("bloks_versioning_id")
        )

    suspend fun postLatestReelMedia(
        userIdsJson: String,
        uuid: String
    ): Response<ResponseBody> = api.postLatestReelMedia(userIdsJson, uuid)

    suspend fun getIcebreakers(): Response<ResponseBody> = api.getIcebreakers()

    suspend fun getPendingRequestsPreview(
        pendingInboxFilters: String = "[]"
    ): Response<ResponseBody> = api.getPendingRequestsPreview(pendingInboxFilters)

    suspend fun getNewsInbox(
        timezoneOffset: String,
        timezoneName: String
    ): Response<ResponseBody> = api.getNewsInbox(
        timezoneOffset = timezoneOffset,
        timezoneName = timezoneName
    )

    // ---- Captured Notes composer picker helpers ----
    suspend fun postMusicNotesAudioBrowser(
        product: String,
        uuid: String,
        browseSessionId: String
    ): Response<ResponseBody> = api.postMusicNotesAudioBrowser(
        product = product,
        uuid = uuid,
        browseSessionId = browseSessionId
    )

    suspend fun postMusicSearchV2(
        product: String,
        uuid: String,
        browseSessionId: String,
        query: String,
        searchSessionId: String
    ): Response<ResponseBody> = api.postMusicSearchV2(
        mapOf(
            "product" to product,
            "browse_session_id" to browseSessionId,
            "q" to query,
            "search_session_id" to searchSessionId,
            "from_typeahead" to "false",
            "from_search" to "true",
            "from_typing_page" to "false"
        )
    )

    suspend fun getStoryMediaSearchKeyedFormat(
        requestSurface: String,
        query: String,
        mediaTypes: String
    ): Response<ResponseBody> = api.getStoryMediaSearchKeyedFormat(
        requestSurface = requestSurface,
        query = query,
        mediaTypes = mediaTypes
    )

    suspend fun getPrivateStoriesMembers(
        isListCreation: String,
        paginationEnabled: String,
        pageSize: String
    ): Response<ResponseBody> = api.getPrivateStoriesMembers(
        isListCreation = isListCreation,
        paginationEnabled = paginationEnabled,
        pageSize = pageSize
    )

    fun fetchImageBytes(url: String): ByteArray? {
        if (url.isBlank()) return null
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", deviceProfile.userAgent)
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    // ================================================================
    // Parsing/formatting helpers
    // ================================================================

    fun readRaw(response: Response<ResponseBody>?): String {
        if (response == null) return ""
        return try {
            response.body()?.string() ?: response.errorBody()?.string() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun readRawBytes(response: Response<ResponseBody>?): ByteArray {
        if (response == null) return ByteArray(0)
        return try {
            response.body()?.bytes() ?: response.errorBody()?.bytes() ?: ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    fun extractAac(body: String): String {
        if (body.isBlank()) return ""
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ""
        val nodes = root["layout"]?.jsonObject
            ?.get("bloks_payload")?.jsonObject
            ?.get("data") as? JsonArray
            ?: return ""
        for (node in nodes) {
            val data = node.jsonObject["data"] as? JsonObject ?: continue
            val key = (data["key"] as? JsonPrimitive)?.content ?: continue
            if (key != "CAA_ACCOUNT_ACCESS_CONTEXT:aac") continue
            (data["initial"] as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() && it != "null" }
                ?.let { return it }
            (data["initial_lispy"] as? JsonPrimitive)?.content?.let { lispy ->
                Regex("\"([A-Za-z0-9_\\-]{40,})\"").find(lispy)?.groupValues?.getOrNull(1)
                    ?.let { return it }
            }
        }
        Regex("fhy\\s+\"([A-Za-z0-9_\\-]{60,})\"").find(body)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("\"aac\"\\s*:\\s*\"([A-Za-z0-9_\\-]{60,})\"").find(body)?.groupValues?.getOrNull(1)?.let { return it }
        return ""
    }

    private fun buildEncryptedPassword(password: String, timestamp: String): String {
        if (PasswordEncryptor.isAvailable()) {
            runCatching { PasswordEncryptor.encryptPassword(password, timestamp) }
                .onSuccess {
                    LoggingInterceptor.logNetwork("PWD", "#PWD_INSTAGRAM:4 built")
                    return it
                }
                .onFailure {
                    LoggingInterceptor.logNetwork("PWD", "v4 encryption failed")
                }
        } else {
            LoggingInterceptor.logNetwork("PWD", "key unavailable")
        }
        LoggingInterceptor.logNetwork("PWD", "falling back to #PWD_INSTAGRAM:0")
        return PasswordEncryptor.plaintextPassword(password, timestamp)
    }
}
