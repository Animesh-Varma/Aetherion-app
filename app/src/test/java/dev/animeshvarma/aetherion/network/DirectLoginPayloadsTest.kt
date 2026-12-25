package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.util.Constants
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectLoginPayloadsTest {

    private val ids = DirectLoginPayloads.DeviceIds(
        androidId = "android-test-device-id",
        familyDeviceId = "family-test-device-id",
        waterfallId = "waterfall-test-device-id",
        mid = "mid-test-device-id",
        qeDeviceId = "qe-test-device-id"
    )

    private fun parse(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject
    private fun JsonObject.client() = getValue("client_input_params").jsonObject
    private fun JsonObject.server() = getValue("server_params").jsonObject
    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun directStagesFollowCapturedOrder() {
        assertEquals(
            listOf(
                "oxygen_preloads_terms_of_service",
                "create_android_keystore",
                "process_client_data_and_redirect",
                "log_profiles_ats",
                "badge_fetch",
                "login_homepage",
                "oauth_token_fetch_async",
                "send_login_request"
            ),
            DirectLoginPayloads.DIRECT_FLOW_STAGES
        )
        assertEquals(44, DirectLoginPayloads.DIRECT_REG_FLOW_SOURCE.length)
        assertEquals("aymh_multi_profiles_native_integration_point", DirectLoginPayloads.DIRECT_REG_FLOW_SOURCE)
        assertEquals("https://i.instagram.com/api/v1/", Constants.BASE_URL)
        assertEquals("https://i.instagram.com/api/v1/", Constants.LOGIN_HOST_URL)
    }

    @Test
    fun oxygenPreloadsMatchesCapturedOrderAndLoggedOutValues() {
        val server = parse(DirectLoginPayloads.buildOxygenPreloadsParams(ids, "12345678901")).server()
        assertEquals(
            listOf(
                "is_from_logged_out",
                "logged_out_user",
                "family_device_id",
                "device_id",
                "offline_experiment_group",
                "waterfall_id",
                "logout_source",
                "show_internal_settings",
                "last_auto_login_time",
                "disable_auto_login",
                "qe_device_id"
            ),
            server.keys.toList()
        )
        assertTrue(server.getValue("is_from_logged_out").jsonPrimitive.boolean)
        assertEquals("12345678901", server.string("logged_out_user"))
        assertEquals("family-test-device-id", server.string("family_device_id"))
        assertEquals("android-test-device-id", server.string("device_id"))
        assertEquals("caa_iteration_v3_perf_ig_4", server.string("offline_experiment_group"))
        assertEquals("waterfall-test-device-id", server.string("waterfall_id"))
        assertEquals("MENU", server.string("logout_source"))
        assertFalse(server.getValue("show_internal_settings").jsonPrimitive.boolean)
        assertEquals(0, server.getValue("last_auto_login_time").jsonPrimitive.int)
        assertTrue(server.getValue("disable_auto_login").jsonPrimitive.boolean)
        assertEquals("qe-test-device-id", server.string("qe_device_id"))
    }

    @Test
    fun processClientDataMatchesCapturedOrderAndValues() {
        val root = parse(DirectLoginPayloads.buildProcessClientDataParams(ids))
        val client = root.client()
        val server = root.server()
        assertEquals(
            listOf(
                "si_device_param_network_info",
                "aac",
                "family_device_id",
                "device_emails",
                "device_id",
                "lois_settings",
                "cloud_trust_token",
                "zero_balance_state",
                "blocked_uid",
                "network_bssid",
                "machine_id",
                "account_list"
            ),
            client.keys.toList()
        )
        assertEquals("", client.string("aac"))
        assertEquals("family-test-device-id", client.string("family_device_id"))
        assertTrue(client.getValue("device_emails").jsonArray.isEmpty())
        assertEquals("android-test-device-id", client.string("device_id"))
        assertEquals("", client.getValue("lois_settings").jsonObject.string("lois_token"))
        assertTrue(client.getValue("cloud_trust_token") is JsonNull)
        assertEquals("", client.string("zero_balance_state"))
        assertTrue(client.getValue("blocked_uid").jsonArray.isEmpty())
        assertTrue(client.getValue("network_bssid") is JsonNull)
        assertEquals("mid-test-device-id", client.string("machine_id"))
        assertTrue(client.getValue("account_list").jsonArray.isEmpty())

        assertEquals(
            listOf(
                "is_from_logged_out",
                "layered_homepage_experiment_group",
                "device_id",
                "login_surface",
                "waterfall_id",
                "INTERNAL__latency_qpl_instance_id",
                "enable_debug_mode",
                "is_platform_login",
                "login_entry_point",
                "INTERNAL__latency_qpl_marker_id",
                "family_device_id",
                "is_from_pre_tos",
                "offline_experiment_group",
                "access_flow_version",
                "show_internal_settings",
                "disable_auto_login",
                "is_from_logged_in_switcher",
                "qe_device_id"
            ),
            server.keys.toList()
        )
        assertEquals(1, server.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("unknown", server.string("login_surface"))
        assertEquals("logged_out", server.string("login_entry_point"))
        assertEquals(36707139, server.getValue("INTERNAL__latency_qpl_marker_id").jsonPrimitive.int)
        assertEquals(1, server.getValue("is_from_pre_tos").jsonPrimitive.int)
        assertEquals("pre_mt_behavior", server.string("access_flow_version"))
        assertEquals(1, server.getValue("disable_auto_login").jsonPrimitive.int)
        assertEquals(0, server.getValue("is_from_logged_in_switcher").jsonPrimitive.int)
        assertEquals("qe-test-device-id", server.string("qe_device_id"))

        val network = client.getValue("si_device_param_network_info").jsonObject
        assertEquals(
            listOf(
                "active_subscriptions_info",
                "default_subscription_info",
                "active_data_subscription_info",
                "default_sms_subscription_info",
                "is_airplane_mode",
                "is_active_network_cellular",
                "is_device_sms_capable",
                "sim_count",
                "is_wifi"
            ),
            network.keys.toList()
        )
        val subscription = network.getValue("default_subscription_info").jsonObject
        assertEquals(
            listOf(
                "network_type",
                "is_data_roaming",
                "is_esim",
                "is_gsm_roaming",
                "is_sim_sms_capable",
                "is_mobile_data_enabled",
                "sim_carrier_id",
                "sim_carrier_id_name",
                "sim_state",
                "sim_operator",
                "sim_operator_name",
                "signal_strength",
                "group_id_level_1",
                "network_operator"
            ),
            subscription.keys.toList()
        )
        assertEquals(4, subscription.getValue("signal_strength").jsonPrimitive.int)
        assertEquals("", subscription.string("sim_operator"))
        assertEquals("", subscription.string("network_operator"))
        assertEquals("", subscription.string("sim_operator_name"))
        assertEquals(0, subscription.getValue("is_data_roaming").jsonPrimitive.int)
        assertEquals(0, subscription.getValue("is_mobile_data_enabled").jsonPrimitive.int)
        assertEquals(-1, subscription.getValue("sim_carrier_id").jsonPrimitive.int)
    }

    @Test
    fun logProfilesAndBadgeFetchMatchCapturedOrderAndValues() {
        val logRoot = parse(DirectLoginPayloads.buildLogProfilesAtsParams(ids, "test-aac", "test-impression"))
        val logClient = logRoot.client()
        val logServer = logRoot.server()
        assertEquals(
            listOf("aac", "lois_settings", "cloud_trust_token", "network_bssid", "account_list", "is_from_launched_url"),
            logClient.keys.toList()
        )
        assertEquals("test-aac", logClient.string("aac"))
        assertTrue(logClient.getValue("account_list").jsonArray.isEmpty())
        assertEquals(0, logClient.getValue("is_from_launched_url").jsonPrimitive.int)
        assertEquals(
            listOf(
                "is_from_logged_out",
                "impression_id",
                "layered_homepage_experiment_group",
                "device_id",
                "login_surface",
                "waterfall_id",
                "INTERNAL__latency_qpl_instance_id",
                "is_platform_login",
                "si_device_param_network_info",
                "login_entry_point",
                "INTERNAL__latency_qpl_marker_id",
                "family_device_id",
                "offline_experiment_group",
                "access_flow_version",
                "is_from_logged_in_switcher",
                "qe_device_id"
            ),
            logServer.keys.toList()
        )
        assertEquals(1, logServer.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("test-impression", logServer.string("impression_id"))
        assertEquals("aymh_one_tap", logServer.string("login_surface"))
        assertTrue(logServer.getValue("layered_homepage_experiment_group") is JsonNull)
        assertEquals(
            JsonNull,
            logServer.getValue("si_device_param_network_info")
                .jsonObject.getValue("default_subscription_info")
                .jsonObject.getValue("network_operator")
        )

        val badgeRoot = parse(DirectLoginPayloads.buildBadgeFetchParams(ids, "test-aac"))
        val badgeClient = badgeRoot.client()
        val badgeServer = badgeRoot.server()
        assertEquals(
            listOf("aac", "lois_settings", "cloud_trust_token", "zero_balance_state", "network_bssid", "account_list"),
            badgeClient.keys.toList()
        )
        assertEquals("", badgeClient.string("zero_balance_state"))
        assertTrue(badgeClient.getValue("account_list").jsonArray.isEmpty())
        assertEquals(
            listOf(
                "is_from_logged_out",
                "layered_homepage_experiment_group",
                "device_id",
                "login_surface",
                "waterfall_id",
                "INTERNAL__latency_qpl_instance_id",
                "is_platform_login",
                "si_device_param_network_info",
                "login_entry_point",
                "INTERNAL__latency_qpl_marker_id",
                "family_device_id",
                "offline_experiment_group",
                "access_flow_version",
                "is_from_logged_in_switcher",
                "qe_device_id"
            ),
            badgeServer.keys.toList()
        )
        assertEquals(1, badgeServer.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("aymh_one_tap", badgeServer.string("login_surface"))
    }

    @Test
    fun loginHomepageAndOauthMatchCapturedOrderAndValues() {
        val homepageRoot = parse(
            DirectLoginPayloads.buildLoginHomepageParams(ids, "test-aac", "test_username")
        )
        val homepageClient = homepageRoot.client()
        val homepageServer = homepageRoot.server()
        assertEquals(
            listOf(
                "should_show_nested_nta_from_aymh",
                "lois_settings",
                "sim_phone_numbers",
                "zero_balance_state",
                "prefilled_username",
                "show_internal_settings"
            ),
            homepageClient.keys.toList()
        )
        assertEquals(1, homepageClient.getValue("should_show_nested_nta_from_aymh").jsonPrimitive.int)
        assertTrue(homepageClient.getValue("sim_phone_numbers").jsonArray.isEmpty())
        assertEquals("test_username", homepageClient.string("prefilled_username"))
        assertEquals(0, homepageClient.getValue("show_internal_settings").jsonPrimitive.int)
        assertEquals(
            listOf(
                "is_from_logged_out",
                "show_qr_code_button",
                "aac",
                "device_id",
                "login_surface",
                "waterfall_id",
                "should_show_logged_in_aymh_ui",
                "is_platform_login",
                "is_caa_perf_enabled",
                "si_device_param_network_info",
                "login_entry_point",
                "family_device_id",
                "is_from_aymh",
                "offline_experiment_group",
                "INTERNAL_INFRA_screen_id",
                "left_nav_button_action",
                "hide_ig_logo",
                "access_flow_version",
                "qe_device_id",
                "flow_source"
            ),
            homepageServer.keys.toList()
        )
        assertEquals(1, homepageServer.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("test-aac", homepageServer.string("aac"))
        assertEquals("aymh_one_tap", homepageServer.string("login_surface"))
        assertEquals(1, homepageServer.getValue("is_caa_perf_enabled").jsonPrimitive.int)
        assertEquals("CAA_LOGIN_HOME_PAGE", homepageServer.string("INTERNAL_INFRA_screen_id"))
        assertEquals("BACK", homepageServer.string("left_nav_button_action"))
        assertEquals("aymh_multi_profiles_native_integration_point", homepageServer.string("flow_source"))
        assertEquals(44, homepageServer.string("flow_source").length)

        val oauthRoot = parse(
            DirectLoginPayloads.buildOauthTokenFetchParams(ids, "test-aac", "test_username")
        )
        val oauthClient = oauthRoot.client()
        val oauthServer = oauthRoot.server()
        assertEquals(
            listOf("username_input", "aac", "lois_settings", "cloud_trust_token", "zero_balance_state", "network_bssid"),
            oauthClient.keys.toList()
        )
        assertEquals("test_username", oauthClient.string("username_input"))
        assertEquals("test-aac", oauthClient.string("aac"))
        assertEquals("", oauthClient.string("zero_balance_state"))
        assertTrue(oauthClient.getValue("network_bssid") is JsonNull)
        assertEquals(
            listOf(
                "is_from_logged_out",
                "layered_homepage_experiment_group",
                "device_id",
                "login_surface",
                "waterfall_id",
                "INTERNAL__latency_qpl_instance_id",
                "is_platform_login",
                "si_device_param_network_info",
                "login_entry_point",
                "INTERNAL__latency_qpl_marker_id",
                "family_device_id",
                "offline_experiment_group",
                "access_flow_version",
                "is_from_logged_in_switcher",
                "qe_device_id"
            ),
            oauthServer.keys.toList()
        )
        assertEquals(1, oauthServer.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("login_home", oauthServer.string("login_surface"))
    }

    @Test
    fun directSendLoginUsesCapturedVariantsAndLeavesBlockedFieldsEmpty() {
        val root = parse(
            DirectLoginPayloads.buildSendLoginParams(
                ids = ids,
                aac = "test-aac",
                username = "test_username",
                encryptedPassword = "#PWD_INSTAGRAM:4:0:test-ciphertext",
                passwordContainsNonAscii = false,
                loginAttemptCount = 1,
                idSeed = "abcdig"
            )
        )
        val client = root.client()
        val server = root.server()
        assertEquals(
            listOf(
                "blocked_uids", "aac", "sim_phones", "aymh_accounts", "network_bssid",
                "secure_family_device_id", "has_granted_read_contacts_permissions",
                "auth_secure_device_id", "has_whatsapp_installed", "password",
                "sso_token_map_json_string", "block_store_machine_id", "ig_vetted_device_nonces",
                "cloud_trust_token", "event_flow", "password_contains_non_ascii",
                "client_known_key_hash", "sso_accounts_auth_data", "encrypted_msisdn",
                "has_granted_read_phone_permissions", "app_manager_id",
                "should_show_nested_nta_from_aymh", "device_id", "zero_balance_state",
                "login_attempt_count", "machine_id", "flash_call_permission_status",
                "accounts_list", "gms_incoming_call_retriever_eligibility", "family_device_id",
                "fb_ig_device_id", "device_emails", "try_num", "lois_settings", "event_step",
                "headers_infra_flow_id", "openid_tokens", "contact_point"
            ),
            client.keys.toList()
        )
        assertEquals("test-aac", client.string("aac"))
        assertTrue(client.getValue("sim_phones").jsonArray.isEmpty())
        assertTrue(client.getValue("aymh_accounts").jsonArray.isEmpty())
        assertTrue(client.getValue("accounts_list").jsonArray.isEmpty())
        assertTrue(client.getValue("device_emails").jsonArray.isEmpty())
        assertTrue(client.getValue("fb_ig_device_id").jsonArray.isEmpty())
        assertTrue(client.getValue("sso_accounts_auth_data").jsonArray.isEmpty())
        assertTrue(client.getValue("openid_tokens").jsonObject.isEmpty())
        assertEquals("", client.string("sso_token_map_json_string"))
        assertTrue(client.getValue("ig_vetted_device_nonces") is JsonNull)
        assertEquals("login_manual", client.string("event_flow"))
        assertEquals("false", client.string("password_contains_non_ascii"))
        assertEquals("home_page", client.string("event_step"))
        assertEquals("test_username", client.string("contact_point"))
        assertEquals(1, client.getValue("should_show_nested_nta_from_aymh").jsonPrimitive.int)
        assertEquals(1, client.getValue("login_attempt_count").jsonPrimitive.int)
        assertEquals(1, client.getValue("try_num").jsonPrimitive.int)
        assertEquals(
            listOf("READ_PHONE_STATE", "READ_CALL_LOG", "ANSWER_PHONE_CALLS"),
            client.getValue("flash_call_permission_status").jsonObject.keys.toList()
        )
        assertEquals(
            "DENIED",
            client.getValue("flash_call_permission_status").jsonObject.string("READ_PHONE_STATE")
        )
        assertEquals("eligible", client.string("gms_incoming_call_retriever_eligibility"))

        assertEquals(
            listOf(
                "should_trigger_override_login_2fa_action", "is_from_logged_out",
                "should_trigger_override_login_success_action", "login_credential_type",
                "server_login_source", "waterfall_id", "two_step_login_type", "login_source",
                "is_platform_login", "si_device_param_network_info", "login_entry_point",
                "INTERNAL__latency_qpl_marker_id", "is_from_aymh", "offline_experiment_group",
                "is_from_landing_page", "left_nav_button_action", "password_text_input_id",
                "is_from_empty_password", "is_from_msplit_fallback", "ar_event_source",
                "qe_device_id", "username_text_input_id", "layered_homepage_experiment_group",
                "device_id", "login_surface", "INTERNAL__latency_qpl_instance_id",
                "reg_flow_source", "is_caa_perf_enabled", "credential_type",
                "is_from_password_entry_page", "caller", "family_device_id",
                "is_from_assistive_id", "access_flow_version", "is_from_logged_in_switcher"
            ),
            server.keys.toList()
        )
        assertEquals(1, server.getValue("is_from_logged_out").jsonPrimitive.int)
        assertEquals("BACK", server.string("left_nav_button_action"))
        assertEquals("login_home", server.string("login_surface"))
        assertEquals("pre_mt_behavior", server.string("access_flow_version"))
        assertEquals("gslr", server.string("caller"))
        assertEquals("aymh_multi_profiles_native_integration_point", server.string("reg_flow_source"))
        assertEquals(44, server.string("reg_flow_source").length)
        assertEquals("abcdig:82", server.string("password_text_input_id"))
        assertEquals("abcdig:81", server.string("username_text_input_id"))
        assertEquals("login_home_page", server.string("ar_event_source"))
        assertEquals(1, server.getValue("is_caa_perf_enabled").jsonPrimitive.int)
        assertEquals(0, server.getValue("is_from_password_entry_page").jsonPrimitive.int)
        assertEquals(0, server.getValue("is_from_aymh").jsonPrimitive.int)
        assertEquals(0, server.getValue("is_from_logged_in_switcher").jsonPrimitive.int)

        // AYHM-only keys must never be added to the direct request.
        assertFalse(client.containsKey("ig_cuid"))
        assertFalse(client.containsKey("account_type_shown"))
        assertFalse(client.containsKey("access_flow_version_state"))
        assertFalse(server.containsKey("ig_cuid"))
        assertFalse(server.containsKey("should_show_nested_nta_from_aymh"))
        assertFalse(server.containsKey("account_type_shown"))
        assertFalse(server.containsKey("access_flow_version_state"))
    }
}
