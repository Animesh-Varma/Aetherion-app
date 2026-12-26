package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.util.Constants
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.util.Locale
import java.util.UUID

/**
 * Dev diagnostics interceptor. Normal request/response logs record only method, host/path shape,
 * status and timing. Headers and bodies (auth tokens, cookies, attestation blobs, IDs and
 * credentials) are never persisted or printed.
 *
 * Separately, strict allowlisted structural diagnostics are emitted for login requests and HTTP
 * 429 responses. Those helpers never include sensitive header values, cookies, bodies, tokens,
 * challenge/signature/key-hash values or internal IDs. Opaque headers such as
 * `x-meta-zca2-verdict`, `proxy-status` (including any `e_proxy=...` segment) and `x-fb-rd` are
 * logged as presence/length booleans only; `proxy-status` additionally gets a boolean
 * categorical-prefix marker without logging the prefix or full value.
 */
class LoggingInterceptor : Interceptor {

    companion object {
        private val logEntries = mutableListOf<LogEntry>()
        private const val MAX_ENTRIES = 500

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        private val sensitiveLongToken = Regex("[A-Za-z0-9_\\-+/=]{24,}")
        private val longDigits = Regex("\\b\\d{6,}\\b")
        private val bearerPattern = Regex("(?i)Bearer\\s+[^\\s]+")
        private val emailPattern = Regex("(?i)[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        private val safeName = Regex("[A-Za-z0-9_-]{1,60}")
        private val safeHeaderValue = Regex("[A-Za-z0-9 .,:/=_;()\\-+]{1,220}")
        private val safeTraceValue = Regex("[A-Za-z0-9_.:-]{1,160}")
        private val integerValue = Regex("\\d{1,12}")
        private val igtTokenPattern = Regex("(?i)(?:Bearer\\s+)?IGT:2:[A-Za-z0-9+/=_\\-]+")
        private val cookieHeaderPattern = Regex("(?i)\\b(Cookie|Set-Cookie)\\s*:\\s*[^\\r\\n]+")
        private val cookieParamPattern = Regex(
            "(?i)\\b(sessionid|ds_user_id|csrftoken|rur|mid|ig_did|datr|ig_nrcb|shbid|shbts)\\s*=\\s*[^;\\s&]+"
        )

        // In-memory only: allows a boolean structural comparison between the challenge request
        // key_hash and the x-ig-attest-params key_hash. Values are never logged.
        @Volatile
        var lastCreateKeyHash: String? = null

        @Volatile
        var lastCreateChallengeNonce: String? = null

        private val responseAllowlist = listOf(
            "accept-encoding",
            "cache-control",
            "connection",
            "date",
            "retry-after",
            "server",
            "x-stack",
            "x-fb-connection-quality",
            "x-ig-cache-control",
            "x-ig-capacity-level",
            "x-ig-origin-region",
            "x-ig-peak-time",
            "x-ig-peak-v2",
            "x-ig-push-state",
            "x-ig-request-elapsed-time-ms",
            "x-ig-server-region",
            "x-ig-www-egress-tier"
        )

        private val traceHeaders = listOf(
            "x-fb-trace-id",
            "x-ig-trace-id",
            "x-request-id",
            "x-ig-request-id",
            "x-fb-error-code",
            "x-ig-error-code",
            "x-error-code",
            "x-ig-error"
        )

        fun getLogs(): List<LogEntry> = synchronized(logEntries) { logEntries.toList() }
        fun clearLogs() = synchronized(logEntries) { logEntries.clear() }

        fun redact(text: String): String {
            var out = text
            out = bearerPattern.replace(out, "Bearer <redacted>")
            out = igtTokenPattern.replace(out, "IGT:2:<redacted>")
            out = cookieHeaderPattern.replace(out) { match ->
                "${match.groupValues[1]}: <redacted>"
            }
            out = cookieParamPattern.replace(out) { match ->
                "${match.groupValues[1]}=<redacted>"
            }
            out = emailPattern.replace(out, "<email>")
            out = out.replace(Regex("#PWD_INSTAGRAM:\\d+:[^\\s]+"), "#PWD_INSTAGRAM:<redacted>")
            out = sensitiveLongToken.replace(out, "<redacted>")
            out = longDigits.replace(out, "<id>")
            return out
        }

        private fun safePath(path: String): String {
            val cleaned = path
                .replace(
                    Regex("(?i)(/users/)[^/]+(/usernameinfo(?:_stream)?/)"),
                    "$1<user>$2"
                )
                .replace(Regex("/android-[0-9a-fA-F]{8,}"), "/<device>")
                .replace(Regex("/[0-9]{5,}"), "/<id>")
                .replace(Regex("/[A-Za-z0-9_\\-]{20,}={0,2}"), "/<id>")
            return redact(cleaned)
        }

        private fun safeTarget(url: okhttp3.HttpUrl): String =
            "${url.host}${safePath(url.encodedPath)}"

        fun logNetwork(tag: String, message: String) {
            val safe = redact(message)
            addEntry(LogEntry(System.currentTimeMillis(), tag, safe, LogType.NETWORK))
            android.util.Log.d(tag, safe)
        }

        fun logInfo(tag: String, message: String) {
            val safe = redact(message)
            addEntry(LogEntry(System.currentTimeMillis(), tag, safe, LogType.INFO))
            android.util.Log.i(tag, safe)
        }

        /**
         * Writes an already allowlist-sanitized diagnostic line. Only call with outputs of
         * [buildResponseDiagnostic] / [buildOutgoingStructuralSummary], which never include raw
         * headers, bodies, tokens, cookies, signatures, key hashes or internal IDs.
         */
        private fun logDiagnostic(tag: String, sanitized: String) {
            addEntry(LogEntry(System.currentTimeMillis(), tag, sanitized, LogType.INFO))
            android.util.Log.i(tag, sanitized)
        }

        internal fun logSanitizedDiagnostic(tag: String, sanitized: String) {
            logDiagnostic(tag, sanitized)
        }

        /**
         * Allowlisted profile-request header state diagnostic: only presence/format/counter
         * booleans, never raw header values or identifiers.
         */
        internal fun buildHeaderStateDiagnostic(headers: Headers): String {
            val sessionId = headers["x-fb-session-id"].orEmpty()
            val sessionPrivate = headers["x-fb-session-private"].orEmpty()
            val appNetNid = headers["x-fb-appnetsession-nid"].orEmpty()
            val appNetSid = headers["x-fb-appnetsession-sid"].orEmpty()
            val speed = headers["x-ig-bandwidth-speed-kbps"].orEmpty()
            val fbConnection = headers["x-fb-connection-type"].orEmpty()
            val igConnection = headers["x-ig-connection-type"].orEmpty()

            val sessionMatch = Regex("nid=[A-Za-z0-9+/]{12};nc=(\\d);fc=(\\d);bc=(\\d);")
                .matchEntire(sessionId)
            val nidMatch = Regex("([0-9a-f]{32}),([A-Za-z]+)").matchEntire(appNetNid)
            val nidTag = nidMatch?.groupValues?.get(2).orEmpty()
            val wholeSpeed = Regex("-1\\.000|\\d+\\.000")
            val positiveWholeSpeed = Regex("\\d+\\.000")
            val wifiBoth = fbConnection == "WIFI" && igConnection == "WIFI"
            val noneBoth = fbConnection == "None" && igConnection == "None"

            val parts = listOf(
                "session_present=${sessionId.isNotBlank()}",
                "session_format=${sessionMatch != null}",
                "session_counters_110=${sessionMatch?.let {
                    it.groupValues[1] == "1" &&
                        it.groupValues[2] == "1" &&
                        it.groupValues[3] == "0"
                } == true}",
                "session_private_present=${sessionPrivate.isNotBlank()}",
                "session_private_format=${Regex("[A-Za-z0-9+/]{12}").matches(sessionPrivate)}",
                "bandwidth_present=${speed.isNotBlank()}",
                "bandwidth_whole_kbps_000=${wholeSpeed.matches(speed)}",
                "bandwidth_positive_whole_000=${positiveWholeSpeed.matches(speed)}",
                "bandwidth_sentinel=${speed == "-1.000"}",
                "fb_connection_present=${fbConnection.isNotBlank()}",
                "ig_connection_present=${igConnection.isNotBlank()}",
                "fb_ig_connection_equal=${fbConnection == igConnection}",
                "connections_wifi=$wifiBoth",
                "connections_none=$noneBoth",
                "fb_connection_mobile_dot=${Regex("MOBILE\\.[A-Z0-9_]+").matches(fbConnection)}",
                "ig_connection_mobile_paren=${Regex("MOBILE\\([A-Z0-9_]+\\)").matches(igConnection)}",
                "appnet_nid_present=${appNetNid.isNotBlank()}",
                "appnet_nid_format=${nidMatch != null}",
                "appnet_nid_tag_wifi=${nidTag == "Wifi"}",
                "appnet_nid_tag_cell=${nidTag == "Cell"}",
                "appnet_nid_tag_unknown=${nidTag == "Unknown"}",
                "appnet_sid_format=${Regex("[0-9a-f]{32}").matches(appNetSid)}"
            )
            return "header_state " + parts.joinToString(" ")
        }

        internal fun proxyStatusCategory(value: String?): String {
            if (value.isNullOrBlank()) return "other"
            val cuts = listOf(value.indexOf(';'), value.indexOf("e_proxy=")).filter { it >= 0 }
            val end = cuts.minOrNull() ?: value.length
            val prefix = value.substring(0, end).trim().lowercase(Locale.ROOT)
            return when (prefix) {
                "http_response_ok" -> "http_response_ok"
                "http_request_error" -> "http_request_error"
                else -> "other"
            }
        }

        internal fun buildResponseDiagnostic(
            code: Int,
            protocol: String,
            headers: okhttp3.Headers,
            bodyLength: Long
        ): String {
            val lowerNames = headers.names().map { it.lowercase(Locale.ROOT) }
            val safeNames = lowerNames.filter { safeName.matches(it) }.sorted()
            val parts = mutableListOf<String>()
            parts += "status=$code"
            parts += "protocol=" + (protocol.takeIf { it.length <= 20 && safeHeaderValue.matches(it) } ?: "unknown")
            val contentType = headers["content-type"]
            parts += "content_type=" + when {
                contentType == null -> "absent"
                safeHeaderValue.matches(contentType) -> contentType
                else -> "unparsed_len=${contentType.length}"
            }
            val contentLengthHeader = headers["content-length"]
            parts += "content_length=" + when {
                contentLengthHeader == null -> "absent"
                integerValue.matches(contentLengthHeader) -> contentLengthHeader
                else -> "unparsed_len=${contentLengthHeader.length}"
            }
            parts += "body_content_length=${if (bodyLength >= 0) bodyLength else "unknown"}"
            for (name in responseAllowlist) {
                val value = headers[name] ?: continue
                val safe = when {
                    name == "retry-after" -> value.matches(integerValue) || safeHeaderValue.matches(value)
                    else -> safeHeaderValue.matches(value)
                }
                parts += if (safe) "$name=$value" else "$name=unparsed_len=${value.length}"
            }
            for (name in traceHeaders) {
                val value = headers[name] ?: continue
                parts += "trace_${name}_present=true"
                parts += "trace_${name}_len=${value.length}"
            }
            val igSetNames = lowerNames.filter { it.startsWith("ig-set-") || it.startsWith("x-ig-set-") }
            val authValues = headers.values("ig-set-authorization")
            val wwwClaimValues = headers.values("x-ig-set-www-claim") + headers.values("ig-set-www-claim")
            parts += "header_count=${lowerNames.size}"
            parts += "header_names=[${safeNames.joinToString(",")}]"
            parts += "ig_set_header_count=${igSetNames.size}"
            parts += "ig_set_auth_present=${authValues.isNotEmpty()}"
            parts += "ig_set_auth_len=${authValues.sumOf { it.length }}"
            parts += "ig_set_www_claim_present=${wwwClaimValues.isNotEmpty()}"
            parts += "ig_set_www_claim_len=${wwwClaimValues.sumOf { it.length }}"
            parts += "set_cookie_count=${headers.values("set-cookie").size}"

            // Opaque per-response headers: presence/length only, never values.
            val proxyStatus = headers["proxy-status"]
            val metaVerdict = headers["x-meta-zca2-verdict"]
            val fbRd = headers["x-fb-rd"]
            parts += "proxy_status_present=${proxyStatus != null}"
            parts += "proxy_status_len=${proxyStatus?.length ?: 0}"
            // Only the allowlisted categorical prefix class is logged, never the raw value.
            parts += "proxy_status_prefix=${proxyStatusCategory(proxyStatus)}"
            parts += "x_meta_zca2_verdict_present=${metaVerdict != null}"
            parts += "x_meta_zca2_verdict_len=${metaVerdict?.length ?: 0}"
            parts += "x_fb_rd_present=${fbRd != null}"
            parts += "x_fb_rd_len=${fbRd?.length ?: 0}"
            val safeFbRd = fbRd?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,4}")) }
            if (safeFbRd != null) {
                parts += "x_fb_rd_safe=$safeFbRd"
            }
            return "429_diag " + parts.joinToString(" ")
        }

        internal fun buildOutgoingStructuralSummary(
            request: Request,
            createKeyHash: String? = lastCreateKeyHash,
            createChallengeNonce: String? = lastCreateChallengeNonce
        ): String {
            val headers = request.headers
            val lowerNames = headers.names().map { it.lowercase(Locale.ROOT) }
            val safeNames = lowerNames.filter { safeName.matches(it) }.sorted()
            val parts = mutableListOf<String>()
            parts += "method=${request.method}"
            parts += "host=${request.url.host}"
            val rawPath = request.url.encodedPath
            val pathLabel = if (rawPath.matches(
                    Regex("^/api/v1/(bloks/(apps|async_action)/[A-Za-z0-9_.]+/|attestation/[a-z_]+/|graphql_www|launcher/(?:sync|mobileconfig)/)$")
                )
            ) rawPath else safePath(rawPath)
            parts += "path=$pathLabel"
            parts += "header_count=${lowerNames.size}"
            parts += "header_names=[${safeNames.joinToString(",")}]"

            fun safeHeader(name: String): String? = headers[name]?.takeIf { safeHeaderValue.matches(it) }
            safeHeader("content-type")?.let { parts += "content_type=$it" }
            safeHeader("priority")?.let { parts += "priority=$it" }
            safeHeader("x-ig-client-endpoint")?.let { parts += "x_ig_client_endpoint=$it" }
            safeHeader("x-fb-friendly-name")?.let { parts += "x_fb_friendly_name=$it" }
            safeHeader("x-fb-http-engine")?.let { parts += "x_fb_http_engine=$it" }
            safeHeader("x-ig-capabilities")?.let { parts += "x_ig_capabilities=$it" }
            safeHeader("x-bloks-prism-button-version")?.let { parts += "prism_button=$it" }
            safeHeader("x-bloks-prism-colors-enabled")?.let { parts += "prism_colors=$it" }
            safeHeader("x-bloks-prism-extended-palette-gray")?.let { parts += "prism_gray=$it" }
            safeHeader("x-bloks-prism-extended-palette-polish-enabled")?.let { parts += "prism_polish=$it" }
            safeHeader("accept-encoding")?.let { parts += "accept_encoding=$it" }
            val ua = headers["user-agent"].orEmpty()
            parts += "ua_present=${ua.isNotBlank()}"
            parts += "ua_len=${ua.length}"
            parts += "ua_version_match=${ua.contains(Constants.IG_VERSION)}"
            parts += "ua_build_tail_match=${ua.endsWith("; ${Constants.IG_UA_BUILD})")}"

            val authorization = headers["authorization"].orEmpty()
            val cookie = headers["cookie"].orEmpty()
            val csrf = headers["x-csrftoken"].orEmpty()
            val intended = headers["ig-intended-user-id"].orEmpty()
            val wwwClaim = headers["x-ig-www-claim"].orEmpty()
            val usdid = headers["x-meta-usdid"].orEmpty()
            val zca = headers["x-meta-zca"].orEmpty()
            val zca2 = headers["x-meta-zca2"].orEmpty()
            parts += "has_authorization=${authorization.isNotBlank()} authorization_len=${authorization.length}"
            parts += "has_cookie=${cookie.isNotBlank()} has_csrftoken=${csrf.isNotBlank()}"
            parts += "ig_intended_user_id=" + when {
                intended == "0" -> "0"
                intended.isBlank() -> "absent"
                else -> "len=${intended.length}"
            }
            parts += "x_ig_www_claim=" + when {
                wwwClaim == "0" -> "0"
                wwwClaim.isBlank() -> "absent"
                else -> "len=${wwwClaim.length}"
            }
            parts += "has_x_meta_usdid=${usdid.isNotBlank()} usdid_len=${usdid.length}"
            parts += "has_x_meta_zca=${zca.isNotBlank()} zca_len=${zca.length}"
            parts += "has_x_meta_zca2=${zca2.isNotBlank()} zca2_len=${zca2.length}"
            parts += "has_x_mid=${headers["x-mid"] != null} x_mid_len=${headers["x-mid"]?.length ?: 0}"
            parts += "has_x_pigeon_session_id=${headers["x-pigeon-session-id"] != null}"
            parts += "has_x_ig_validate_null_legacy=${headers["x-ig-validate-null-in-legacy-dict"] != null}"

            val appNetNid = headers["x-fb-appnetsession-nid"].orEmpty()
            val appNetSid = headers["x-fb-appnetsession-sid"].orEmpty()
            val sessionId = headers["x-fb-session-id"].orEmpty()
            val sessionPrivate = headers["x-fb-session-private"].orEmpty()
            val navChain = headers["x-ig-nav-chain"].orEmpty()
            val networkProperties = headers["x-fb-network-properties"].orEmpty()
            parts += "has_fb_appnetsession_nid=${appNetNid.isNotBlank()} " +
                "fb_appnetsession_nid_format=${Regex("[0-9a-f]{32},[A-Za-z]+").matches(appNetNid)}"
            parts += "has_fb_appnetsession_sid=${appNetSid.isNotBlank()} " +
                "fb_appnetsession_sid_format=${Regex("[0-9a-f]{32}").matches(appNetSid)}"
            parts += "has_fb_session_id=${sessionId.isNotBlank()} " +
                "fb_session_id_format=${Regex("nid=[A-Za-z0-9+/]{12};nc=\\d;fc=\\d;bc=\\d;").matches(sessionId)}"
            parts += "has_fb_session_private=${sessionPrivate.isNotBlank()} " +
                "fb_session_private_format=${Regex("[A-Za-z0-9+/]{12}").matches(sessionPrivate)}"
            parts += "has_ig_nav_chain=${navChain.isNotBlank()} " +
                "ig_nav_chain_entries=${if (navChain.isBlank()) 0 else navChain.count { it == ',' } + 1}"
            parts += "has_fb_network_properties=${networkProperties.isNotBlank()} " +
                "fb_network_properties_format=${Regex("[A-Za-z]+(?:;[A-Za-z]+)*;").matches(networkProperties)}"
            parts += "has_tasos_dcc_constraint=${headers["x-meta-tasos-dcc-constraint"] != null}"
            val radioMetrics = headers["x-meta-tasos-radio-metrics"].orEmpty()
            val radioPattern = Regex(
                "(?:conn:wifi(?:;lq:(?:good|moderate|minimal))?" +
                    "(?:;(?:rssi:-?\\d+\\.\\d|tx:-?\\d+\\.\\d|rx:-?\\d+\\.\\d|freq:\\d+))+" +
                    "|conn:cell(?:;lq:(?:good|moderate|minimal))?" +
                    "(?:;(?:rsrp:-?\\d+\\.\\d|rsrq:-?\\d+\\.\\d|sinr:-?\\d+\\.\\d))+)"
            )
            parts += "has_tasos_radio_metrics=${radioMetrics.isNotBlank()} " +
                "tasos_radio_metrics_format=${radioPattern.matches(radioMetrics)}"
            val tdV2Config = headers["x-fb-tasos-td-v2-config"].orEmpty()
            val congestionConfig = headers["x-meta-tasos-congestion-config"].orEmpty()
            parts += "has_td_v2_config=${tdV2Config.isNotBlank()} " +
                "td_v2_config_len=${tdV2Config.length} " +
                "has_congestion_config=${congestionConfig.isNotBlank()} " +
                "congestion_config_len=${congestionConfig.length}"

            val attestHeader = headers["x-ig-attest-params"]
            if (attestHeader.isNullOrBlank()) {
                parts += "attest_params=absent"
            } else {
                val root = runCatching { json.parseToJsonElement(attestHeader).jsonObject }.getOrNull()
                val entry = ((root?.get("attestation") as? JsonArray)?.firstOrNull() as? JsonObject)
                if (entry == null) {
                    parts += "attest_params=unparseable len=${attestHeader.length}"
                } else {
                    val version = (entry["version"] as? JsonPrimitive)?.contentOrNull
                    val type = (entry["type"] as? JsonPrimitive)?.contentOrNull
                    val challenge = (entry["challenge_nonce"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val signed = (entry["signed_nonce"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val keyHash = (entry["key_hash"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val errors = (entry["errors"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        ?.joinToString(",")
                        .orEmpty()
                    parts += "attest_header_len=${attestHeader.length}"
                    parts += "attest_version=${version?.takeIf { integerValue.matches(it) } ?: "unknown"}"
                    parts += "attest_type=${if (type == "keystore") "keystore" else "other"}"
                    parts += "attest_errors_0=${errors == "0"}"
                    parts += "attest_challenge_len=${challenge.length}"
                    parts += "attest_signed_len=${signed.length}"
                    parts += "attest_key_hash_len=${keyHash.length}"
                    parts += "attest_challenge_matches_response=${createChallengeNonce != null && challenge == createChallengeNonce}"
                    parts += "attest_key_hash_matches_create=${createKeyHash != null && keyHash == createKeyHash}"
                }
            }

            val body = request.body
            val bodyLen = body?.contentLength() ?: -1L
            parts += "body_len=${if (bodyLen >= 0) bodyLen else "unknown"}"
            if (body is FormBody) {
                val formParts = (0 until body.size).map { index ->
                    val rawName = body.name(index)
                    val fieldName = rawName.takeIf { safeName.matches(it) } ?: "<field>"
                    val value = body.value(index)
                    if (rawName == "params") {
                        val paramsObj = runCatching {
                            json.parseToJsonElement(value).jsonObject
                        }.getOrNull()
                        if (paramsObj == null) {
                            "$fieldName(len=${value.length},unparseable)"
                        } else {
                            val topKeys = paramsObj.keys
                                .filter { it == "client_input_params" || it == "server_params" }
                                .joinToString("+")
                            val clientCount = (paramsObj["client_input_params"] as? JsonObject)?.size ?: 0
                            val serverCount = (paramsObj["server_params"] as? JsonObject)?.size ?: 0
                            "$fieldName(len=${value.length},top=$topKeys,client_n=$clientCount,server_n=$serverCount)"
                        }
                    } else {
                        "$fieldName(len=${value.length})"
                    }
                }
                parts += "form_fields=[${formParts.joinToString(" ")}]"
            }
            return "outgoing_struct " + parts.joinToString(" ")
        }

        fun logRequest(request: Request, requestId: String) {
            val msg = "→ [${requestId.take(8)}] ${request.method} ${safeTarget(request.url)}"
            addEntry(LogEntry(System.currentTimeMillis(), "REQUEST", msg, LogType.REQUEST, requestId))
        }

        fun logResponse(response: Response, requestId: String, tookMs: Long) {
            val target = safeTarget(response.request.url)
            val msg = "← [${requestId.take(8)}] ${response.code} ${response.request.method} $target (${tookMs}ms)"
            addEntry(LogEntry(System.currentTimeMillis(), "RESPONSE", msg, LogType.RESPONSE, requestId))
        }

        private fun addEntry(entry: LogEntry) {
            synchronized(logEntries) {
                logEntries.add(0, entry)
                if (logEntries.size > MAX_ENTRIES) logEntries.removeAt(logEntries.lastIndex)
            }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val requestId = UUID.randomUUID().toString().substring(0, 8)
        val startTime = System.currentTimeMillis()

        logRequest(request, requestId)
        val path = request.url.encodedPath
        if (path.contains("send_login_request") ||
            path.contains("oxygen_preloads_terms_of_service") ||
            path.contains("create_android_keystore") ||
            path.contains("process_client_data_and_redirect") ||
            path.contains("log_profiles_ats") ||
            path.contains("badge_fetch") ||
            path.contains("login_homepage") ||
            path.contains("oauth.token.fetch") ||
            path.contains("upload_android_keystore_key") ||
            path.contains("launcher/mobileconfig") ||
            path.endsWith("/graphql_www")
        ) {
            logDiagnostic("OUTGOING", buildOutgoingStructuralSummary(request))
        }
        if (path.startsWith("/api/v1/users/") ||
            path.startsWith("/api/v1/feed/user/") ||
            path.startsWith("/api/v1/highlights/") ||
            path.startsWith("/api/v1/multiple_accounts/")
        ) {
            logDiagnostic("HEADERS", buildHeaderStateDiagnostic(request.headers))
        }

        try {
            val response = chain.proceed(request)
            logResponse(response, requestId, System.currentTimeMillis() - startTime)
            if (response.code == 429) {
                val diag = buildResponseDiagnostic(
                    code = response.code,
                    protocol = response.protocol.toString(),
                    headers = response.headers,
                    bodyLength = response.body?.contentLength() ?: -1L
                )
                logDiagnostic("HTTP429", diag)
            }
            return response
        } catch (e: Exception) {
            val msg = "✕ [${requestId.take(8)}] request failed: ${e.javaClass.simpleName}"
            addEntry(LogEntry(System.currentTimeMillis(), "ERROR", msg, LogType.ERROR, requestId))
            throw e
        }
    }
}

data class LogEntry(
    val timestamp: Long,
    val tag: String,
    val message: String,
    val type: LogType,
    val requestId: String = ""
)

enum class LogType { NETWORK, REQUEST, RESPONSE, ERROR, INFO }
