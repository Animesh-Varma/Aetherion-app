package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.network.models.AccountFamilyResponse
import dev.animeshvarma.aetherion.network.models.AttestationResponse
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import dev.animeshvarma.aetherion.network.models.MsisdnResponse
import dev.animeshvarma.aetherion.network.models.QeSyncResponse
import dev.animeshvarma.aetherion.network.models.ReelsTrayResponse
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

interface InstagramApiService {

    // ---- Keystore attestation ----
    @FormUrlEncoded
    @POST("attestation/create_android_keystore/")
    suspend fun createAndroidKeystore(
        @HeaderMap extraHeaders: Map<String, String> = emptyMap(),
        @Field("app_scoped_device_id") appScopedDeviceId: String,
        @Field("key_hash") keyHash: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("attestation/upload_android_keystore_key/")
    suspend fun uploadAndroidKeystoreKey(
        @Field("app_scoped_device_id") appScopedDeviceId: String,
        @Field("key_hash") keyHash: String,
        @Field("certificate_chain") certificateChain: String
    ): Response<ResponseBody>

    // ---- Bootstrap ----
    @GET("qe/sync/")
    suspend fun qeSync(@Query("id") deviceId: String): Response<ResponseBody>

    @FormUrlEncoded
    @POST("accounts/read_msisdn_header/")
    suspend fun readMsisdnHeader(
        @Field("device_id") deviceId: String,
        @Field("mobile_subno_usage") usage: String = "ig_select_app"
    ): Response<MsisdnResponse>

    @FormUrlEncoded
    @POST("launcher/sync/")
    suspend fun launcherSync(
        @Field("id") id: String,
        @Field("server_config_retrieval") config: String = "1"
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("launcher/mobileconfig/")
    suspend fun mobileConfigProbe(
        @Field("signed_body") signedBody: String
    ): Response<ResponseBody>

    // ---- Session probe ----
    @GET("accounts/current_user/")
    suspend fun currentUserRaw(
        @Query("edit") edit: String = "true"
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/apps/com.bloks.www.caa.login.oxygen_preloads_terms_of_service/")
    suspend fun oxygenPreloads(
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    // ---- CAA (Bloks) login ----
    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.bloks.caa.login.process_client_data_and_redirect/")
    suspend fun caaProcessClientData(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.bloks.caa.login.log_profiles_ats/")
    suspend fun caaLogProfilesAts(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.bloks.caa.login.badge_fetch/")
    suspend fun caaBadgeFetch(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/apps/com.bloks.www.caa.login.login_homepage/")
    suspend fun caaLoginHomepage(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.caa.login.oauth.token.fetch.async/")
    suspend fun caaOauthTokenFetch(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/")
    suspend fun sendLoginRequest(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    // ---- Bloks 2FA screens/actions ----
    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.two_step_verification.entrypoint/")
    suspend fun twoStepEntrypoint(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/apps/com.bloks.www.two_step_verification.method_picker/")
    suspend fun twoStepMethodPicker(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.two_step_verification.method_picker.navigation.async/")
    suspend fun twoStepSelectMethod(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/apps/com.bloks.www.two_factor_login.enter_totp_code/")
    suspend fun twoStepEnterTotpCode(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.two_step_verification.verify_code.async/")
    suspend fun twoStepVerifyCode(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.two_step_verification.has_been_allowed.async/")
    suspend fun twoStepHasBeenAllowed(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("bloks/async_action/com.bloks.www.caa.notif_status.async/")
    suspend fun caaNotifStatus(
        @HeaderMap extraHeaders: Map<String, String>,
        @Field("params") params: String,
        @Field("bk_client_context") bkClientContext: String,
        @Field("bloks_versioning_id") bloksVersioningId: String
    ): Response<ResponseBody>

    // ---- GraphQL / feed endpoints retained for later read-only flow work ----
    @FormUrlEncoded
    @POST
    suspend fun postGraphQlQuery(
        @Url url: String,
        @HeaderMap extraHeaders: Map<String, String>,
        @FieldMap fields: Map<String, String>
    ): Response<JsonElement>

    @FormUrlEncoded
    @POST
    suspend fun postGraphQlRaw(
        @Url url: String,
        @HeaderMap extraHeaders: Map<String, String>,
        @FieldMap fields: Map<String, String>
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("feed/timeline/")
    suspend fun postFeedTimeline(
        @HeaderMap extraHeaders: Map<String, String>,
        @FieldMap fields: Map<String, String>
    ): Response<JsonElement>

    @FormUrlEncoded
    @POST("feed/reels_tray/")
    suspend fun postReelsTray(
        @Field("_uuid") uuid: String
    ): Response<ReelsTrayResponse>

    @FormUrlEncoded
    @POST("feed/reels_media_stream/")
    suspend fun postReelsMediaStream(
        @Field("reel_ids") reelIdsJson: String
    ): Response<JsonElement>

    // ---- Account / profile ----
    @GET("multiple_accounts/get_account_family/")
    suspend fun getAccountFamily(
        @Query("request_source") requestSource: String? = null
    ): Response<AccountFamilyResponse>

    @GET(ProfileEndpointPaths.USER_INFO)
    suspend fun getUserInfo(
        @Path("user_id") userId: String
    ): Response<UserProfileResponse>

    @FormUrlEncoded
    @POST(ProfileEndpointPaths.USER_INFO_STREAM)
    suspend fun postUserInfoStream(
        @Path("user_id") userId: String,
        @Field("entry_point") entryPoint: String = "self_profile",
        @Field("from_module") fromModule: String = "self_profile",
        @Field("_uuid") uuid: String
    ): Response<ResponseBody>

    @GET(ProfileEndpointPaths.HIGHLIGHTS_TRAY)
    suspend fun getHighlightsTray(
        @Path("user_id") userId: String
    ): Response<HighlightsTrayResponse>

    @GET(ProfileEndpointPaths.USER_FEED)
    suspend fun getUserFeed(
        @Path("user_id") userId: String
    ): Response<UserFeedResponse>
}
