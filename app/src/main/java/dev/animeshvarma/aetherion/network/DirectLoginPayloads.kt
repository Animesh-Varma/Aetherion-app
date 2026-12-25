package dev.animeshvarma.aetherion.network

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Deterministic request payloads for the captured v460 DIRECT ("Use another profile") login flow.
 *
 * Only protocol constants, app/device-derived values and empty placeholders for unavailable
 * server/account data are included here. Never place real account tokens, identifiers, emails,
 * saved-account entries, nonces/tokens or opaque blobs in this file.
 *
 * Blocked server/account-derived fields intentionally stay empty/absent until a captured response
 * or app state establishes a safe derivation: `logged_out_user`, `device_emails`, `account_list`,
 * `aymh_accounts`, `accounts_list`, `sso_token_map_json_string` and `ig_vetted_device_nonces`.
 */
internal object DirectLoginPayloads {

    data class DeviceIds(
        val androidId: String,
        val familyDeviceId: String,
        val waterfallId: String,
        val mid: String,
        val qeDeviceId: String
    )

    const val OFFLINE_EXPERIMENT_GROUP = "caa_iteration_v3_perf_ig_4"
    const val ACCESS_FLOW_VERSION = "pre_mt_behavior"
    const val LOGIN_SURFACE_AYMH = "aymh_one_tap"
    const val LOGIN_SURFACE_LOGIN_HOME = "login_home"
    const val DIRECT_FLOW_SOURCE = "aymh_multi_profiles_native_integration_point"
    const val DIRECT_REG_FLOW_SOURCE = DIRECT_FLOW_SOURCE
    const val INTERNAL_INFRA_SCREEN_ID = "CAA_LOGIN_HOME_PAGE"
    const val LOGOUT_SOURCE_MENU = "MENU"
    const val LEFT_NAV_ACTION_BACK = "BACK"
    const val QPL_MARKER_ID = 36707139

    val DIRECT_FLOW_STAGES: List<String> = listOf(
        "oxygen_preloads_terms_of_service",
        "create_android_keystore",
        "process_client_data_and_redirect",
        "log_profiles_ats",
        "badge_fetch",
        "login_homepage",
        "oauth_token_fetch_async",
        "send_login_request"
    )

    internal fun deviceNetworkInfo(nullOperators: Boolean): JsonObject = buildJsonObject {
        val operator: JsonPrimitive? = if (nullOperators) null else JsonPrimitive("")
        put("active_subscriptions_info", JsonNull)
        putJsonObject("default_subscription_info") {
            put("network_type", JsonNull)
            put("is_data_roaming", JsonPrimitive(0))
            put("is_esim", JsonNull)
            put("is_gsm_roaming", JsonPrimitive(0))
            put("is_sim_sms_capable", JsonNull)
            put("is_mobile_data_enabled", JsonPrimitive(0))
            put("sim_carrier_id", JsonPrimitive(-1))
            put("sim_carrier_id_name", JsonNull)
            put("sim_state", JsonPrimitive(1))
            put("sim_operator", operator ?: JsonNull)
            put("sim_operator_name", JsonPrimitive(""))
            put("signal_strength", JsonPrimitive(4))
            put("group_id_level_1", JsonNull)
            put("network_operator", operator ?: JsonNull)
        }
        put("active_data_subscription_info", JsonNull)
        put("default_sms_subscription_info", JsonNull)
        put("is_airplane_mode", JsonPrimitive(0))
        put("is_active_network_cellular", JsonPrimitive(0))
        put("is_device_sms_capable", JsonPrimitive(1))
        put("sim_count", JsonPrimitive(2))
        put("is_wifi", JsonPrimitive(1))
    }

    fun buildOxygenPreloadsParams(
        ids: DeviceIds,
        loggedOutUser: String = ""
    ): String = buildJsonObject {
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(true))
            put("logged_out_user", loggedOutUser)
            put("family_device_id", ids.familyDeviceId)
            put("device_id", ids.androidId)
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("waterfall_id", ids.waterfallId)
            put("logout_source", LOGOUT_SOURCE_MENU)
            put("show_internal_settings", JsonPrimitive(false))
            put("last_auto_login_time", JsonPrimitive(0))
            put("disable_auto_login", JsonPrimitive(true))
            put("qe_device_id", ids.qeDeviceId)
        }
    }.toString()

    fun buildProcessClientDataParams(
        ids: DeviceIds,
        aac: String = ""
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = false))
            put("aac", aac)
            put("family_device_id", ids.familyDeviceId)
            // Blocked: captured flow had saved account emails; no safe derivation exists yet.
            putJsonArray("device_emails") {}
            put("device_id", ids.androidId)
            putJsonObject("lois_settings") { put("lois_token", "") }
            put("cloud_trust_token", JsonNull)
            put("zero_balance_state", JsonPrimitive(""))
            putJsonArray("blocked_uid") {}
            put("network_bssid", JsonNull)
            put("machine_id", ids.mid)
            // Blocked: captured flow had saved account entries; leave structurally empty.
            putJsonArray("account_list") {}
        }
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(1))
            put("layered_homepage_experiment_group", JsonNull)
            put("device_id", ids.androidId)
            put("login_surface", "unknown")
            put("waterfall_id", ids.waterfallId)
            put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
            put("enable_debug_mode", JsonPrimitive(0))
            put("is_platform_login", JsonPrimitive(0))
            put("login_entry_point", "logged_out")
            put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(QPL_MARKER_ID))
            put("family_device_id", ids.familyDeviceId)
            put("is_from_pre_tos", JsonPrimitive(1))
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("show_internal_settings", JsonPrimitive(0))
            put("disable_auto_login", JsonPrimitive(1))
            put("is_from_logged_in_switcher", JsonPrimitive(0))
            put("qe_device_id", ids.qeDeviceId)
        }
    }.toString()

    fun buildLogProfilesAtsParams(
        ids: DeviceIds,
        aac: String,
        impressionId: String
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            put("aac", aac)
            putJsonObject("lois_settings") { put("lois_token", "") }
            put("cloud_trust_token", JsonNull)
            put("network_bssid", JsonNull)
            putJsonArray("account_list") {}
            put("is_from_launched_url", JsonPrimitive(0))
        }
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(1))
            put("impression_id", impressionId)
            put("layered_homepage_experiment_group", JsonNull)
            put("device_id", ids.androidId)
            put("login_surface", LOGIN_SURFACE_AYMH)
            put("waterfall_id", ids.waterfallId)
            put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
            put("is_platform_login", JsonPrimitive(0))
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = true))
            put("login_entry_point", "logged_out")
            put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(QPL_MARKER_ID))
            put("family_device_id", ids.familyDeviceId)
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("is_from_logged_in_switcher", JsonPrimitive(0))
            put("qe_device_id", ids.qeDeviceId)
        }
    }.toString()

    fun buildBadgeFetchParams(
        ids: DeviceIds,
        aac: String
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            put("aac", aac)
            putJsonObject("lois_settings") { put("lois_token", "") }
            put("cloud_trust_token", JsonNull)
            put("zero_balance_state", JsonPrimitive(""))
            put("network_bssid", JsonNull)
            putJsonArray("account_list") {}
        }
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(1))
            put("layered_homepage_experiment_group", JsonNull)
            put("device_id", ids.androidId)
            put("login_surface", LOGIN_SURFACE_AYMH)
            put("waterfall_id", ids.waterfallId)
            put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
            put("is_platform_login", JsonPrimitive(0))
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = true))
            put("login_entry_point", "logged_out")
            put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(QPL_MARKER_ID))
            put("family_device_id", ids.familyDeviceId)
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("is_from_logged_in_switcher", JsonPrimitive(0))
            put("qe_device_id", ids.qeDeviceId)
        }
    }.toString()

    fun buildLoginHomepageParams(
        ids: DeviceIds,
        aac: String,
        username: String
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            put("should_show_nested_nta_from_aymh", JsonPrimitive(1))
            putJsonObject("lois_settings") { put("lois_token", "") }
            putJsonArray("sim_phone_numbers") {}
            put("zero_balance_state", JsonPrimitive(""))
            put("prefilled_username", username)
            put("show_internal_settings", JsonPrimitive(0))
        }
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(1))
            put("show_qr_code_button", JsonPrimitive(0))
            put("aac", aac)
            put("device_id", ids.androidId)
            put("login_surface", LOGIN_SURFACE_AYMH)
            put("waterfall_id", ids.waterfallId)
            put("should_show_logged_in_aymh_ui", JsonPrimitive(0))
            put("is_platform_login", JsonPrimitive(0))
            put("is_caa_perf_enabled", JsonPrimitive(1))
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = true))
            put("login_entry_point", "logged_out")
            put("family_device_id", ids.familyDeviceId)
            put("is_from_aymh", JsonPrimitive(1))
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("INTERNAL_INFRA_screen_id", INTERNAL_INFRA_SCREEN_ID)
            put("left_nav_button_action", LEFT_NAV_ACTION_BACK)
            put("hide_ig_logo", JsonPrimitive(0))
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("qe_device_id", ids.qeDeviceId)
            put("flow_source", DIRECT_FLOW_SOURCE)
        }
    }.toString()

    fun buildOauthTokenFetchParams(
        ids: DeviceIds,
        aac: String,
        username: String
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            put("username_input", username)
            put("aac", aac)
            putJsonObject("lois_settings") { put("lois_token", "") }
            put("cloud_trust_token", JsonNull)
            put("zero_balance_state", JsonPrimitive(""))
            put("network_bssid", JsonNull)
        }
        putJsonObject("server_params") {
            put("is_from_logged_out", JsonPrimitive(1))
            put("layered_homepage_experiment_group", JsonNull)
            put("device_id", ids.androidId)
            put("login_surface", LOGIN_SURFACE_LOGIN_HOME)
            put("waterfall_id", ids.waterfallId)
            put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
            put("is_platform_login", JsonPrimitive(0))
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = true))
            put("login_entry_point", "logged_out")
            put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(QPL_MARKER_ID))
            put("family_device_id", ids.familyDeviceId)
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("is_from_logged_in_switcher", JsonPrimitive(0))
            put("qe_device_id", ids.qeDeviceId)
        }
    }.toString()

    fun buildSendLoginParams(
        ids: DeviceIds,
        aac: String,
        username: String,
        encryptedPassword: String,
        passwordContainsNonAscii: Boolean,
        loginAttemptCount: Int,
        idSeed: String
    ): String = buildJsonObject {
        putJsonObject("client_input_params") {
            putJsonArray("blocked_uids") {}
            put("aac", aac)
            putJsonArray("sim_phones") {}
            // Blocked: saved-profile entries from the captured response are not reconstructed.
            putJsonArray("aymh_accounts") {}
            put("network_bssid", JsonNull)
            put("secure_family_device_id", JsonPrimitive(""))
            put("has_granted_read_contacts_permissions", JsonPrimitive(0))
            put("auth_secure_device_id", JsonPrimitive(""))
            put("has_whatsapp_installed", JsonPrimitive(0))
            put("password", encryptedPassword)
            // Blocked opaque server value: keep structurally empty, never copy capture values.
            put("sso_token_map_json_string", JsonPrimitive(""))
            put("block_store_machine_id", JsonPrimitive(""))
            put("ig_vetted_device_nonces", JsonNull)
            put("cloud_trust_token", JsonNull)
            put("event_flow", "login_manual")
            put("password_contains_non_ascii", passwordContainsNonAscii.toString())
            put("client_known_key_hash", JsonPrimitive(""))
            putJsonArray("sso_accounts_auth_data") {}
            put("encrypted_msisdn", JsonPrimitive(""))
            put("has_granted_read_phone_permissions", JsonPrimitive(0))
            put("app_manager_id", JsonPrimitive(""))
            put("should_show_nested_nta_from_aymh", JsonPrimitive(1))
            put("device_id", ids.androidId)
            put("zero_balance_state", JsonPrimitive(""))
            put("login_attempt_count", JsonPrimitive(loginAttemptCount))
            put("machine_id", ids.mid)
            putJsonObject("flash_call_permission_status") {
                put("READ_PHONE_STATE", "DENIED")
                put("READ_CALL_LOG", "DENIED")
                put("ANSWER_PHONE_CALLS", "DENIED")
            }
            // Blocked: captured flow had saved account entries; leave structurally empty.
            putJsonArray("accounts_list") {}
            put("gms_incoming_call_retriever_eligibility", "eligible")
            put("family_device_id", ids.familyDeviceId)
            putJsonArray("fb_ig_device_id") {}
            // Blocked: captured flow had a saved account email; leave structurally empty.
            putJsonArray("device_emails") {}
            put("try_num", JsonPrimitive(1))
            putJsonObject("lois_settings") { put("lois_token", "") }
            put("event_step", "home_page")
            put("headers_infra_flow_id", JsonPrimitive(""))
            putJsonObject("openid_tokens") {}
            put("contact_point", username)
        }
        putJsonObject("server_params") {
            put("should_trigger_override_login_2fa_action", JsonPrimitive(0))
            put("is_from_logged_out", JsonPrimitive(1))
            put("should_trigger_override_login_success_action", JsonPrimitive(0))
            put("login_credential_type", "none")
            put("server_login_source", "login")
            put("waterfall_id", ids.waterfallId)
            put("two_step_login_type", "one_step_login")
            put("login_source", "Login")
            put("is_platform_login", JsonPrimitive(0))
            put("si_device_param_network_info", deviceNetworkInfo(nullOperators = true))
            put("login_entry_point", "logged_out")
            put("INTERNAL__latency_qpl_marker_id", JsonPrimitive(QPL_MARKER_ID))
            put("is_from_aymh", JsonPrimitive(0))
            put("offline_experiment_group", OFFLINE_EXPERIMENT_GROUP)
            put("is_from_landing_page", JsonPrimitive(0))
            put("left_nav_button_action", LEFT_NAV_ACTION_BACK)
            put("password_text_input_id", "$idSeed:82")
            put("is_from_empty_password", JsonPrimitive(0))
            put("is_from_msplit_fallback", JsonPrimitive(0))
            put("ar_event_source", "login_home_page")
            put("qe_device_id", ids.qeDeviceId)
            put("username_text_input_id", "$idSeed:81")
            put("layered_homepage_experiment_group", JsonNull)
            put("device_id", ids.androidId)
            put("login_surface", LOGIN_SURFACE_LOGIN_HOME)
            put("INTERNAL__latency_qpl_instance_id", JsonPrimitive(System.nanoTime()))
            put("reg_flow_source", DIRECT_REG_FLOW_SOURCE)
            put("is_caa_perf_enabled", JsonPrimitive(1))
            put("credential_type", "password")
            put("is_from_password_entry_page", JsonPrimitive(0))
            put("caller", "gslr")
            put("family_device_id", ids.familyDeviceId)
            put("is_from_assistive_id", JsonPrimitive(0))
            put("access_flow_version", ACCESS_FLOW_VERSION)
            put("is_from_logged_in_switcher", JsonPrimitive(0))
        }
    }.toString()
}
