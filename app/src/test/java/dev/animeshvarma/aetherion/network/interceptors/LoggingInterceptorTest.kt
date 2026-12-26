package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.crypto.KeystoreManager
import dev.animeshvarma.aetherion.util.Constants
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoggingInterceptorTest {

    @Test
    fun redactsTokensPasswordsAndLongIdentifiers() {
        val sample = "Bearer IGT:2:abcdefghijklmnopqrstuvwxyz password #PWD_INSTAGRAM:4:123:xyz user 123456789012345"
        val redacted = LoggingInterceptor.redact(sample)
        assertFalse(redacted.contains("IGT:2:abcdefghijklmnopqrstuvwxyz"))
        assertFalse(redacted.contains("#PWD_INSTAGRAM:4:123:xyz"))
        assertFalse(redacted.contains("123456789012345"))
        assertTrue(redacted.contains("<redacted>"))
        assertTrue(redacted.contains("<id>"))
    }

    @Test
    fun requestAndResponseLogsRedactUsernameProfileLookupPaths() {
        val usernames = listOf(
            "first.last",
            "first_last",
            "short",
            "synthetic_user",
            "a".repeat(19),
            "mixed.Case_123"
        )
        usernames.forEach { username ->
            LoggingInterceptor.clearLogs()
            val request = Request.Builder()
                .url("https://i.instagram.com/api/v1/users/$username/usernameinfo/")
                .build()
            LoggingInterceptor.logRequest(request, "req-user")
            val response = Response.Builder()
                .request(request)
                .protocol(okhttp3.Protocol.HTTP_2)
                .code(200)
                .message("OK")
                .body(ByteArray(0).toResponseBody(null))
                .build()
            LoggingInterceptor.logResponse(response, "req-user", 42L)
            val logs = LoggingInterceptor.getLogs()
            assertTrue(logs.isNotEmpty())
            logs.forEach { entry ->
                assertFalse(entry.message.contains(username))
                assertFalse(entry.message.contains("usernameinfo") && entry.message.contains("/users/$username"))
            }
            assertTrue(logs.any { it.message.contains("/users/<user>/usernameinfo/") })
        }
        LoggingInterceptor.clearLogs()
    }

    @Test
    fun redactsWebViewAndProbeCookieHeaderAndIgtTokens() {
        val sample = "Cookie: sessionid=syntheticSessionValue; ds_user_id=12345678901; csrftoken=syntheticCsrf\n" +
            "Authorization: Bearer IGT:2:syntheticIgtPayloadNoEquals\n" +
            "probe igt=IGT:2:anotherSyntheticPayload"
        val redacted = LoggingInterceptor.redact(sample)
        assertFalse(redacted.contains("syntheticSessionValue"))
        assertFalse(redacted.contains("12345678901"))
        assertFalse(redacted.contains("syntheticCsrf"))
        assertFalse(redacted.contains("syntheticIgtPayloadNoEquals"))
        assertFalse(redacted.contains("anotherSyntheticPayload"))
        assertTrue(redacted.contains("Cookie: <redacted>"))
        assertTrue(redacted.contains("IGT:2:<redacted>"))
    }

    @Test
    fun response429DiagnosticIsAllowlistedAndNeverLogsSensitiveValues() {
        val headers = Headers.Builder()
            .add("content-type", "application/x-www-form-urlencoded; charset=UTF-8")
            .add("content-length", "0")
            .add("retry-after", "120")
            .add("date", "Fri, 25 Dec 2026 14:00:00 GMT")
            .add("x-ig-request-elapsed-time-ms", "42")
            .add("x-ig-capacity-level", "high")
            .add("x-stack", "stackA")
            .add("x-fb-trace-id", "TRACE123")
            .add("set-cookie", "sessionid=SECRETCOOKIE; Path=/")
            .add("ig-set-authorization", "Bearer IGT:2:SECRETTOKEN")
            .add("x-ig-set-www-claim", "hmac.SECRETCLAIM")
            .add("x-meta-zca", "SECRETZCA")
            .add("proxy-status", "proxygen_category_ok; e_proxy=OPAQUE_PROXY_TOKEN_123; detail=SECRET")
            .add("x-meta-zca2-verdict", "OPAQUE_VERDICT_TOKEN_456")
            .add("x-fb-rd", "OPAQUE_RD_TOKEN_789")
            .build()

        val diag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", headers, 0L)
        assertTrue(diag.contains("status=429"))
        assertTrue(diag.contains("content_type=application/x-www-form-urlencoded; charset=UTF-8"))
        assertTrue(diag.contains("retry-after=120"))
        assertTrue(diag.contains("x-ig-request-elapsed-time-ms=42"))
        assertTrue(diag.contains("trace_x-fb-trace-id_present=true"))
        assertTrue(diag.contains("trace_x-fb-trace-id_len=8"))
        assertFalse(diag.contains("TRACE123"))
        assertTrue(diag.contains("ig_set_auth_present=true"))
        assertTrue(diag.contains("ig_set_auth_len="))
        assertTrue(diag.contains("ig_set_www_claim_present=true"))
        assertTrue(diag.contains("ig_set_www_claim_len="))
        assertTrue(diag.contains("set_cookie_count=1"))
        assertTrue(diag.contains("header_names=["))
        assertTrue(diag.contains("proxy_status_present=true"))
        assertTrue(diag.contains("proxy_status_len="))
        assertTrue(diag.contains("proxy_status_prefix=other"))
        assertTrue(diag.contains("x_meta_zca2_verdict_present=true"))
        assertTrue(diag.contains("x_meta_zca2_verdict_len="))
        assertTrue(diag.contains("x_fb_rd_present=true"))
        assertTrue(diag.contains("x_fb_rd_len="))
        assertFalse(diag.contains("SECRETCOOKIE"))
        assertFalse(diag.contains("SECRETTOKEN"))
        assertFalse(diag.contains("SECRETCLAIM"))
        assertFalse(diag.contains("SECRETZCA"))
        assertFalse(diag.contains("e_proxy="))
        assertFalse(diag.contains("OPAQUE_PROXY_TOKEN_123"))
        assertFalse(diag.contains("OPAQUE_VERDICT_TOKEN_456"))
        assertFalse(diag.contains("OPAQUE_RD_TOKEN_789"))
        assertFalse(diag.contains("x_fb_rd_safe="))
        assertFalse(diag.contains("proxygen_category_ok"))
    }

    @Test
    fun safeXfbRdIsLoggedOnlyForShortAlphanumericValue() {
        val safeHeaders = Headers.Builder()
            .add("x-fb-rd", "a9Z0")
            .build()
        val safeDiag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", safeHeaders, 0L)
        assertTrue(safeDiag.contains("x_fb_rd_safe=a9Z0"))

        val unsafeHeaders = Headers.Builder()
            .add("x-fb-rd", "OPAQUE_RD_TOKEN_789")
            .build()
        val unsafeDiag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", unsafeHeaders, 0L)
        assertFalse(unsafeDiag.contains("OPAQUE_RD_TOKEN_789"))
        assertFalse(unsafeDiag.contains("x_fb_rd_safe="))

        val longAlnum = Headers.Builder().add("x-fb-rd", "a9Z0X").build()
        val longDiag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", longAlnum, 0L)
        assertFalse(longDiag.contains("x_fb_rd_safe="))
        assertFalse(longDiag.contains("a9Z0X"))
    }

    @Test
    fun proxyStatusPrefixMarkerNeverLeaksOpaqueValue() {
        val withPrefix = Headers.Builder()
            .add("proxy-status", "proxygen_bolt; e_proxy=OPAQUE_PROXY_TOKEN_999")
            .build()
        val prefixDiag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", withPrefix, 0L)
        assertTrue(prefixDiag.contains("proxy_status_prefix=other"))
        assertFalse(prefixDiag.contains("proxygen_bolt"))
        assertFalse(prefixDiag.contains("e_proxy="))
        assertFalse(prefixDiag.contains("OPAQUE_PROXY_TOKEN_999"))
        assertFalse(prefixDiag.contains("proxygen"))

        val noPrefix = Headers.Builder()
            .add("proxy-status", "e_proxy=OPAQUE_PROXY_TOKEN_999")
            .build()
        val noPrefixDiag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", noPrefix, 0L)
        assertTrue(noPrefixDiag.contains("proxy_status_prefix=other"))
        assertFalse(noPrefixDiag.contains("e_proxy="))
        assertFalse(noPrefixDiag.contains("OPAQUE_PROXY_TOKEN_999"))
        assertFalse(noPrefixDiag.contains("proxy-status="))
    }

    @Test
    fun proxyStatusPrefixOnlyLogsAllowlistedCategories() {
        for ((raw, expected) in listOf(
            "http_response_ok; e_proxy=SECRET_TOKEN" to "http_response_ok",
            "http_request_error; e_proxy=SECRET_TOKEN" to "http_request_error",
            "unknown_category; e_proxy=SECRET_TOKEN" to "other"
        )) {
            val headers = Headers.Builder().add("proxy-status", raw).build()
            val diag = LoggingInterceptor.buildResponseDiagnostic(429, "h2", headers, 0L)
            assertTrue(diag.contains("proxy_status_prefix=$expected"))
            assertFalse(diag.contains("SECRET_TOKEN"))
            assertFalse(diag.contains("e_proxy="))
            assertFalse(diag.contains("unknown_category"))
        }
    }

    @Test
    fun headerStateDiagnosticIsBooleanOnlyForWifiAndCellularProfiles() {
        val cellularHeaders = Headers.Builder()
            .add("x-fb-session-id", "nid=ABCDEFGHIJKL;nc=1;fc=1;bc=0;")
            .add("x-fb-session-private", "MNOPQRSTUVWX")
            .add("x-ig-bandwidth-speed-kbps", "10.000")
            .add("x-fb-connection-type", "MOBILE.LTE")
            .add("x-ig-connection-type", "MOBILE(LTE)")
            .add("x-fb-appnetsession-nid", "a".repeat(32) + ",Cell")
            .add("x-fb-appnetsession-sid", "b".repeat(32))
            .build()
        val cellular = LoggingInterceptor.buildHeaderStateDiagnostic(cellularHeaders)
        assertTrue(cellular.contains("session_format=true"))
        assertTrue(cellular.contains("session_counters_110=true"))
        assertTrue(cellular.contains("session_private_format=true"))
        assertTrue(cellular.contains("bandwidth_whole_kbps_000=true"))
        assertTrue(cellular.contains("bandwidth_positive_whole_000=true"))
        assertTrue(cellular.contains("fb_ig_connection_equal=false"))
        assertTrue(cellular.contains("fb_connection_mobile_dot=true"))
        assertTrue(cellular.contains("ig_connection_mobile_paren=true"))
        assertTrue(cellular.contains("appnet_nid_format=true"))
        assertTrue(cellular.contains("appnet_nid_tag_cell=true"))
        assertFalse(cellular.contains("ABCDEFGHIJKL"))
        assertFalse(cellular.contains("MNOPQRSTUVWX"))
        assertFalse(cellular.contains("a".repeat(32)))
        assertFalse(cellular.contains("b".repeat(32)))
        assertFalse(cellular.contains("MOBILE.LTE"))
        assertFalse(cellular.contains("MOBILE(LTE)"))
        assertFalse(cellular.contains("Cell"))

        val wifiHeaders = Headers.Builder()
            .add("x-fb-session-id", "nid=ABCDEFGHIJKL;nc=1;fc=1;bc=0;")
            .add("x-fb-session-private", "MNOPQRSTUVWX")
            .add("x-ig-bandwidth-speed-kbps", "-1.000")
            .add("x-fb-connection-type", "WIFI")
            .add("x-ig-connection-type", "WIFI")
            .add("x-fb-appnetsession-nid", "c".repeat(32) + ",Wifi")
            .add("x-fb-appnetsession-sid", "d".repeat(32))
            .build()
        val wifi = LoggingInterceptor.buildHeaderStateDiagnostic(wifiHeaders)
        assertTrue(wifi.contains("bandwidth_whole_kbps_000=true"))
        assertTrue(wifi.contains("bandwidth_sentinel=true"))
        assertTrue(wifi.contains("fb_ig_connection_equal=true"))
        assertTrue(wifi.contains("connections_wifi=true"))
        assertTrue(wifi.contains("appnet_nid_tag_wifi=true"))
        assertFalse(wifi.contains("WIFI"))
        assertFalse(wifi.contains("Wifi"))
    }

    @Test
    fun outgoingStructuralSummaryIsSanitizedAndChecksAttestationConsistency() {
        val challenge = "CHALLENGE1234567"
        val signed = "S".repeat(96)
        val keyHash = "K".repeat(64)
        val attest = KeystoreManager.buildAttestParamsJson(challenge, signed, keyHash)
        val userAgent = "Instagram 460.0.0.45.74 Android (30/11; 420dpi; 720x1280; " +
            "example; MODEL_A; DEVICE_B; hardware_c; en_US; 1144793459)"
        val form = FormBody.Builder()
            .add("params", """{"client_input_params":{},"server_params":{}}""")
            .add("bk_client_context", "{}")
            .add("bloks_versioning_id", "0".repeat(64))
            .build()
        val usdid = "U".repeat(200)
        val zca = "Z".repeat(300)
        val zca2 = "R".repeat(114)
        val request = Request.Builder()
            .url(
                "https://i.instagram.com/api/v1/bloks/async_action/" +
                    "com.bloks.www.bloks.caa.login.async.send_login_request/"
            )
            .header("content-type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("priority", "u=3")
            .header("x-ig-client-endpoint", Constants.OXYGEN_CLIENT_ENDPOINT)
            .header(
                "x-fb-friendly-name",
                "IgApi: bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/"
            )
            .header("x-fb-http-engine", Constants.HTTP_ENGINE)
            .header("x-ig-capabilities", Constants.X_IG_CAPABILITIES)
            .header("x-bloks-prism-button-version", "INDIGO_PRIMARY_BORDERED_SECONDARY")
            .header("x-bloks-prism-colors-enabled", "true")
            .header("x-bloks-prism-extended-palette-gray", "true")
            .header("x-bloks-prism-extended-palette-polish-enabled", "true")
            .header("user-agent", userAgent)
            .header("ig-intended-user-id", "0")
            .header("x-ig-www-claim", "0")
            .header("x-meta-usdid", usdid)
            .header("x-meta-zca", zca)
            .header("x-meta-zca2", zca2)
            .header("x-ig-attest-params", attest)
            .header("x-pigeon-session-id", "UFS-redacted")
            .header("x-mid", "M".repeat(28))
            .header("x-fb-appnetsession-nid", "a".repeat(32) + ",Wifi")
            .header("x-fb-appnetsession-sid", "b".repeat(32))
            .header("x-fb-session-id", "nid=ABCDEFGHIJKL;nc=0;fc=0;bc=0;")
            .header("x-fb-session-private", "MNOPQRSTUVWX")
            .header("x-ig-nav-chain", "MainActivity:aetherion_login:1:login_tap:1.0:::1.0")
            .header("x-fb-network-properties", "Wifi;Validated;")
            .header("x-meta-tasos-dcc-constraint", Constants.TASOS_DCC_IDLE_BASELINE)
            .header(
                "x-meta-tasos-radio-metrics",
                "conn:wifi;rssi:-52.0;tx:433.0;rx:390.0;freq:5180"
            )
            .post(form)
            .build()

        val summary = LoggingInterceptor.buildOutgoingStructuralSummary(
            request = request,
            createKeyHash = keyHash,
            createChallengeNonce = challenge
        )
        assertTrue(summary.contains("ua_version_match=true"))
        assertTrue(summary.contains("ua_build_tail_match=true"))
        assertTrue(summary.contains("x_ig_capabilities=3brTv10i"))
        assertTrue(summary.contains("prism_button=INDIGO_PRIMARY_BORDERED_SECONDARY"))
        assertTrue(summary.contains("prism_colors=true"))
        assertTrue(summary.contains("prism_gray=true"))
        assertTrue(summary.contains("prism_polish=true"))
        assertTrue(summary.contains("attest_key_hash_matches_create=true"))
        assertTrue(summary.contains("attest_challenge_matches_response=true"))
        assertTrue(summary.contains("attest_challenge_len=16"))
        assertTrue(summary.contains("attest_signed_len=96"))
        assertTrue(summary.contains("attest_key_hash_len=64"))
        assertTrue(summary.contains("attest_errors_0=true"))
        assertTrue(summary.contains("attest_type=keystore"))
        assertTrue(summary.contains("attest_version=2"))
        assertTrue(summary.contains("has_x_meta_zca=true zca_len=300"))
        assertTrue(summary.contains("has_x_meta_zca2=true zca2_len=114"))
        assertTrue(summary.contains("has_x_meta_usdid=true usdid_len=200"))
        assertTrue(summary.contains("has_cookie=false has_csrftoken=false"))
        assertTrue(summary.contains("has_authorization=false"))
        assertTrue(summary.contains("ig_intended_user_id=0"))
        assertTrue(summary.contains("x_ig_www_claim=0"))
        assertTrue(summary.contains("has_fb_appnetsession_nid=true fb_appnetsession_nid_format=true"))
        assertTrue(summary.contains("has_fb_appnetsession_sid=true fb_appnetsession_sid_format=true"))
        assertTrue(summary.contains("has_fb_session_id=true fb_session_id_format=true"))
        assertTrue(summary.contains("has_fb_session_private=true fb_session_private_format=true"))
        assertTrue(summary.contains("has_ig_nav_chain=true ig_nav_chain_entries=1"))
        assertTrue(summary.contains("has_fb_network_properties=true fb_network_properties_format=true"))
        assertTrue(summary.contains("has_tasos_dcc_constraint=true"))
        assertTrue(summary.contains("has_tasos_radio_metrics=true tasos_radio_metrics_format=true"))
        assertTrue(summary.contains("has_td_v2_config=false td_v2_config_len=0"))
        assertTrue(summary.contains("has_congestion_config=false congestion_config_len=0"))
        assertTrue(summary.contains("top=client_input_params+server_params,client_n=0,server_n=0"))
        assertTrue(summary.contains("form_fields=[params("))
        assertFalse(summary.contains(challenge))
        assertFalse(summary.contains(signed))
        assertFalse(summary.contains(keyHash))
        assertFalse(summary.contains(usdid))
        assertFalse(summary.contains(zca))
        assertFalse(summary.contains(zca2))
        assertFalse(summary.contains("M".repeat(28)))
        assertFalse(summary.contains("IgT:2"))
        assertFalse(summary.contains("a".repeat(32)))
        assertFalse(summary.contains("b".repeat(32)))
        assertFalse(summary.contains("nid=ABCDEFGHIJKL"))
        assertFalse(summary.contains("MNOPQRSTUVWX"))
        assertFalse(summary.contains("MainActivity:aetherion_login"))
        assertFalse(summary.contains("Wifi;Validated;"))
    }
}
