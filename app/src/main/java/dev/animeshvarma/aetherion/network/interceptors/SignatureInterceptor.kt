package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.crypto.PasswordEncryptor
import dev.animeshvarma.aetherion.crypto.UsdidSigner
import dev.animeshvarma.aetherion.network.MobileConfigConstants
import dev.animeshvarma.aetherion.network.MobileConfigStore
import dev.animeshvarma.aetherion.util.BandwidthTracker
import dev.animeshvarma.aetherion.util.ConnectionInfo
import dev.animeshvarma.aetherion.util.Constants
import dev.animeshvarma.aetherion.util.CookieParser
import dev.animeshvarma.aetherion.util.DeviceFingerprint
import dev.animeshvarma.aetherion.util.DeviceProfile
import dev.animeshvarma.aetherion.util.NavChainTracker
import dev.animeshvarma.aetherion.util.ServerClock
import dev.animeshvarma.aetherion.util.TigonHeaderState
import okhttp3.Interceptor
import java.util.Locale

class SignatureInterceptor(
    private val deviceFingerprint: DeviceFingerprint,
    private val deviceProfile: DeviceProfile,
    private val connectionInfo: ConnectionInfo,
    private val usdidSigner: UsdidSigner,
    private val tigonHeaderState: TigonHeaderState,
    private val bandwidthTracker: BandwidthTracker,
    private val navChainTracker: NavChainTracker,
    private val mobileConfigStore: MobileConfigStore
) : Interceptor {

    companion object {
        const val FORM = "application/x-www-form-urlencoded; charset=UTF-8"

        private val PRE_SESSION_MARKERS = listOf(
            "/attestation/",
            "/qe/sync/",
            "/launcher/sync/",
            "/launcher/mobileconfig/",
            "/accounts/login/",
            "/accounts/two_factor_login/",
            "/bloks/"
        )

        internal fun isInstagramApiHost(host: String): Boolean {
            val normalized = host.trim().lowercase(Locale.ROOT)
            return normalized == "i.instagram.com" ||
                normalized == "b.i.instagram.com" ||
                normalized == "graph.instagram.com" ||
                normalized == "www.instagram.com"
        }

        internal fun prismHeaderValues(): Map<String, String> = linkedMapOf(
            "x-bloks-prism-button-version" to "INDIGO_PRIMARY_BORDERED_SECONDARY",
            "x-bloks-prism-colors-enabled" to "true",
            "x-bloks-prism-extended-palette-gray" to "true",
            "x-bloks-prism-extended-palette-indigo" to "true",
            "x-bloks-prism-extended-palette-polish-enabled" to "true",
            "x-bloks-prism-extended-palette-red" to "true",
            "x-bloks-prism-extended-palette-rest-of-colors" to "true",
            "x-bloks-prism-font-enabled" to "true",
            "x-bloks-prism-indigo-link-version" to "1"
        )

        internal fun clientEndpointFor(path: String): String? = when {
            // Captured direct flow: oxygen preloads inherited Settings (logout tap); keystore and
            // the post-logout Bloks bootstrap steps use oxygen; login_homepage onward uses the
            // login_homepage endpoint.
            path.contains("oxygen_preloads_terms_of_service") ->
                Constants.SETTINGS_CLIENT_ENDPOINT
            path.contains("create_android_keystore") ||
                path.contains("process_client_data_and_redirect") ||
                path.contains("log_profiles_ats") ||
                path.contains("badge_fetch") -> Constants.OXYGEN_CLIENT_ENDPOINT
            path.contains("login_homepage") ||
                path.contains("oauth.token.fetch") ||
                path.contains("send_login_request") -> Constants.LOGIN_HOMEPAGE_CLIENT_ENDPOINT
            path.contains("verify_code") || path.contains("enter_totp_code") ||
                path.contains("has_been_allowed") ->
                "IgCdsScreenNavigationLoggerModule:com.bloks.www.two_factor_login.enter_totp_code"
            path.contains("method_picker") ->
                "IgCdsScreenNavigationLoggerModule:com.bloks.www.two_step_verification.method_picker"
            path.contains("two_step_verification.entrypoint") ->
                "IgCdsScreenNavigationLoggerModule:com.bloks.www.two_step_verification.entrypoint"
            path.contains("/attestation/") -> "unknown"
            path.contains("/qe/sync/") || path.contains("/launcher/sync/") ||
                path.contains("/launcher/mobileconfig/") || path.contains("/accounts/") -> null
            path.contains("feed/get_latest_reel_media") ->
                Constants.DIRECT_INBOX_CLIENT_ENDPOINT
            path.contains("music/notes_audio_browser") ->
                Constants.NOTES_CREATION_CLIENT_ENDPOINT
            path.contains("creatives/story_media_search_keyed_format") ->
                Constants.GIF_PICKER_CLIENT_ENDPOINT
            path.contains("stories/private_stories/members") ->
                Constants.NOTES_CREATION_CLIENT_ENDPOINT
            path.contains("/feed/reels_tray/") || path.contains("/feed/timeline/") -> "unknown"
            else -> Constants.FEED_CLIENT_ENDPOINT
        }

        /**
         * Retrofit's @FormUrlEncoded sets a bare `application/x-www-form-urlencoded`
         * content-type before interceptors run. Real v460 REST/Bloks form POSTs carry
         * `; charset=UTF-8`; GraphQL form POSTs keep the bare value.
         */
        internal fun formContentTypeFor(path: String, existing: String?): String? {
            if (existing == null) return FORM
            if (!existing.equals("application/x-www-form-urlencoded", ignoreCase = true)) {
                return null
            }
            if (path.contains("graphql")) return null
            return FORM
        }

        /** Captured post-session GraphQL Notes calls never carry x-ig-www-claim. */
        internal fun shouldSendWwwClaim(isGraphQl: Boolean): Boolean = !isGraphQl

        internal fun friendlyNameFor(path: String): String = when {
            path.contains("/launcher/mobileconfig/") ->
                "IgApi: launcher/mobileconfig/sessionless"
            path.contains("/bloks/async_action/") ->
                "IgApi: bloks/async_action/${path.substringAfter("/bloks/async_action/")}"
            path.contains("/bloks/apps/") ->
                "IgApi: bloks/apps/${path.substringAfter("/bloks/apps/")}"
            path.contains("upload_android_keystore_key") ->
                "IgApi: attestation/upload_android_keystore_key/"
            path.contains("/attestation/") ->
                "IgApi: attestation/create_android_keystore/"
            path.contains("/qe/sync/") -> "IgApi: qe/sync/"
            path.contains("/launcher/sync/") -> "IgApi: launcher/sync/"
            else -> "IgApi: ${path.removePrefix("/api/v1/")}"
        }
    }

    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val original = chain.request()
        val host = original.url.host
        // Never release session/auth/attestation/device-identity headers to CDN or
        // non-Instagram hosts (avatars, media, future third-party URLs).
        if (!isInstagramApiHost(host)) {
            return chain.proceed(original)
        }
        val path = original.url.encodedPath
        val hasSession = deviceFingerprint.sessionId.isNotBlank() &&
            deviceFingerprint.dsUserId.isNotBlank()
        val isPreSessionPath = PRE_SESSION_MARKERS.any { path.contains(it) }
        // Bloks calls made after login are post-session. With no session yet, no request carries
        // Authorization / IG-U-* values.
        val isPreSession = (isPreSessionPath && !hasSession) || !hasSession
        val isPostSession = hasSession && !isPreSession
        val isGraphQl = path.contains("graphql")
        val firstPartyHost = true
        val networkProperties = if (firstPartyHost) connectionInfo.networkProperties() else ""
        val radioMetrics = if (firstPartyHost) connectionInfo.radioMetrics() else ""
        val bandwidth = bandwidthTracker.snapshot()
        val connectionTypes = connectionInfo.connectionTypeHeaders()
        val connUuid = tigonHeaderState.connUuidForHost(host)
        val locale = deviceProfile.locale
        val builder = original.newBuilder()
            .header("accept-language", deviceProfile.acceptLanguage)
            .header("user-agent", deviceProfile.userAgent)
            .header("x-ig-app-id", Constants.FB_ANALYTICS_APP_ID)
            .header("x-ig-device-id", deviceFingerprint.deviceId)
            .header("x-ig-family-device-id", deviceFingerprint.familyDeviceId)
            .header("x-ig-android-id", deviceFingerprint.androidId)
            .header("x-ig-app-locale", locale)
            .header("x-ig-device-locale", locale)
            .header("x-ig-mapped-locale", locale)
            .header("x-ig-timezone-offset", deviceProfile.timeZoneOffsetSeconds.toString())
            .header("x-ig-capabilities", Constants.X_IG_CAPABILITIES)
            .header("x-bloks-version-id", Constants.BLOKS_VERSION)
            .header("x-bloks-is-layout-rtl", deviceProfile.isLayoutRtl.toString())
            .header("x-ig-bloks-serialize-payload", "true")
            .header("x-ig-is-adaptive-ui", "false")
            .header("x-ig-is-foldable", "false")
            .header("x-pigeon-session-id", deviceFingerprint.pigeonSessionId)
            .header("x-pigeon-rawclienttime", String.format(Locale.US, "%.3f", ServerClock.nowMillis() / 1000.0))
            .header("x-tigon-is-retry", "False")
            .header("x-fb-conn-uuid-client", connUuid)
            .header("x-fb-http-engine", Constants.HTTP_ENGINE)
            .header("x-fb-client-ip", "True")
            .header("x-fb-server-cluster", "True")
            .header("x-fb-connection-type", connectionTypes.facebook)
            .header("x-ig-connection-type", connectionTypes.instagram)
            .header("x-ig-bandwidth-speed-kbps", bandwidth.speedKbps)
            .header("x-ig-bandwidth-totalbytes-b", bandwidth.totalBytes)
            .header("x-ig-bandwidth-totaltime-ms", bandwidth.totalTimeMs)
            .header(
                "x-fb-request-analytics-tags",
                "{\"network_tags\":{\"product\":\"${Constants.FB_ANALYTICS_APP_ID}\"," +
                    "\"surface\":\"undefined\",\"request_category\":\"api\"," +
                    "\"purpose\":\"fetch\",\"retry_attempt\":\"0\"}}"
            )

        if (networkProperties.isNotBlank()) {
            builder.header("x-fb-network-properties", networkProperties)
        }
        if (firstPartyHost) {
            builder.header("x-fb-appnetsession-nid", tigonHeaderState.appNetSessionNid())
            builder.header("x-fb-appnetsession-sid", tigonHeaderState.appNetSessionSid())
            builder.header("x-fb-session-id", tigonHeaderState.fbSessionId())
            builder.header("x-fb-session-private", tigonHeaderState.fbSessionPrivate())
            builder.header("x-meta-tasos-dcc-constraint", Constants.TASOS_DCC_IDLE_BASELINE)
            mobileConfigStore.tdV2Config()?.let {
                builder.header(MobileConfigConstants.TD_V2_HEADER, it)
            }
            mobileConfigStore.congestionHeader()?.let { (name, value) ->
                builder.header(name, value)
            }
            if (radioMetrics.isNotBlank()) {
                builder.header("x-meta-tasos-radio-metrics", radioMetrics)
            }
            builder.header("x-ig-nav-chain", navChainTracker.currentChain())
        }

        prismHeaderValues().forEach { (name, value) -> builder.header(name, value) }
        if (!(isGraphQl && isPreSession)) {
            builder.header("x-mid", deviceFingerprint.mid)
        }
        if (original.header("priority") == null) {
            builder.header("priority", if (isGraphQl) "u=3, i" else "u=3")
        }
        if (isGraphQl && original.header("x-ig-validate-null-in-legacy-dict") == null) {
            builder.header("x-ig-validate-null-in-legacy-dict", "true")
        }

        usdidSigner.header()?.takeIf { it.isNotBlank() }?.let {
            builder.header("x-meta-usdid", it)
        }
        deviceFingerprint.metaZca.takeIf { it.isNotBlank() }?.let {
            builder.header("x-meta-zca", it)
        }
        deviceFingerprint.metaZca2.takeIf { it.isNotBlank() }?.let {
            builder.header("x-meta-zca2", it)
        }

        if (original.header("x-fb-friendly-name") == null) {
            builder.header("x-fb-friendly-name", friendlyNameFor(path))
        }

        if (original.header("x-ig-client-endpoint") == null) {
            clientEndpointFor(path)?.let { builder.header("x-ig-client-endpoint", it) }
        }

        if (isPreSession) {
            if (!isGraphQl) {
                builder.header("ig-intended-user-id", "0")
                builder.header("x-ig-www-claim", "0")
            }
        } else if (isPostSession) {
            builder.header("x-ig-device-timezone", deviceProfile.timeZoneName)
            builder.header("x-ig-device-languages", deviceProfile.deviceLanguagesJson)
            if (shouldSendWwwClaim(isGraphQl)) {
                builder.header("x-ig-www-claim", deviceFingerprint.wwwClaim)
            }
            if (deviceFingerprint.igAuth.isNotBlank()) {
                builder.header("authorization", deviceFingerprint.igAuth)
            }
            builder.header(
                "ig-intended-user-id",
                deviceFingerprint.dsUserId.ifBlank { "0" }
            )
            if (deviceFingerprint.dsUserId.isNotBlank()) {
                builder.header("ig-u-ds-user-id", deviceFingerprint.dsUserId)
            }
            if (deviceFingerprint.rur.isNotBlank()) {
                builder.header("ig-u-rur", deviceFingerprint.rur)
            }
            if (deviceFingerprint.igUShbid.isNotBlank()) {
                builder.header("ig-u-shbid", deviceFingerprint.igUShbid)
            }
            if (deviceFingerprint.igUShbts.isNotBlank()) {
                builder.header("ig-u-shbts", deviceFingerprint.igUShbts)
            }
            if (deviceFingerprint.igUDirectRegionHint.isNotBlank()) {
                builder.header("ig-u-ig-direct-region-hint", deviceFingerprint.igUDirectRegionHint)
                if (path.contains("direct_v2")) {
                    builder.header("x-msgr-region", deviceFingerprint.igUDirectRegionHint)
                }
            }
        }

        if (original.method == "POST") {
            formContentTypeFor(path, original.header("content-type"))?.let {
                builder.header("content-type", it)
            }
        }
        // No Cookie / X-CSRFToken request headers are added: real API traffic uses
        // Authorization + IG-U-* headers and carries neither on these requests.

        val response = chain.proceed(builder.build())

        ServerClock.sync(response.header("Date"))
        PasswordEncryptor.syncFromHeaders(
            response.header("ig-set-password-encryption-key-id"),
            response.header("ig-set-password-encryption-pub-key"),
            deviceFingerprint
        )
        response.header("ig-set-authorization")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.igAuth = it
        }
        response.header("ig-set-ig-u-rur")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.rur = it.trim('"')
        }
        response.header("ig-set-ig-u-ds-user-id")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.dsUserId = it
        }
        response.header("ig-set-ig-u-shbid")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.igUShbid = it
        }
        response.header("ig-set-ig-u-shbts")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.igUShbts = it
        }
        response.header("ig-set-ig-u-ig-direct-region-hint")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.igUDirectRegionHint = it
        }
        response.header("ig-set-x-mid")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.mid = it
        }
        response.header("x-ig-set-www-claim")?.takeIf { it.isNotBlank() }?.let {
            deviceFingerprint.serverWwwClaim = it
        }

        val cookies = CookieParser.extract(response.headers)
        if (cookies.sessionId.isNotBlank()) deviceFingerprint.sessionId = cookies.sessionId
        if (cookies.dsUserId.isNotBlank()) deviceFingerprint.dsUserId = cookies.dsUserId
        if (cookies.rur.isNotBlank()) deviceFingerprint.rur = cookies.rur
        if (cookies.mid.isNotBlank()) deviceFingerprint.mid = cookies.mid
        if (cookies.csrfToken.isNotBlank()) deviceFingerprint.csrfToken = cookies.csrfToken
        if (cookies.igDid.isNotBlank()) deviceFingerprint.igDid = cookies.igDid

        return response
    }

    private fun friendlyNameFor(path: String): String = Companion.friendlyNameFor(path)
}
