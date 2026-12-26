package dev.animeshvarma.aetherion.util

object Constants {
    const val APP_NAME = "Aetherion"
    const val APP_VERSION = "v0.0.2-poc"
    const val IG_VERSION = "460.0.0.45.74"
    const val IG_VERSION_CODE = "386614055"
    const val IG_UA_BUILD = "1144793459"
    const val IG_PACKAGE_NAME = "com.instagram.android"

    const val BASE_URL = "https://i.instagram.com/api/v1/"
    // Captured direct flow uses i.instagram.com for every login/auth call (zero b.i.instagram.com).
    const val LOGIN_HOST_URL = "https://i.instagram.com/api/v1/"
    const val GRAPHQL_URL = "https://i.instagram.com/graphql/query"
    const val GRAPHQL_WWW_URL = "https://i.instagram.com/graphql_www"
    const val REQUEST_TIMEOUT_SECONDS = 30L

    const val FB_ANALYTICS_APP_ID = "567067343352427"
    // Observed runtime Bloks versioning id for the current Instagram Android client.
    const val BLOKS_VERSION = "0f17aad0ab9ebf2e5ec66e1c2c92a45cf3966d5604cf15636c0826d23c1b500f"
    const val X_IG_CAPABILITIES = "3brTv10i"
    const val HTTP_ENGINE = "Tigon/MNS/TCP"
    const val TASOS_DCC_IDLE_BASELINE =
        "active=0;dcc=0;mit=0;alw=0;level=none;mode=0"
    const val SETTINGS_CLIENT_ENDPOINT = "SettingsScreenFragment:main_settings_screen"
    const val OXYGEN_CLIENT_ENDPOINT =
        "com.bloks.www.caa.login.oxygen_preloads_terms_of_service:" +
            "com.bloks.www.caa.login.oxygen_preloads_terms_of_service"
    const val LOGIN_HOMEPAGE_CLIENT_ENDPOINT =
        "com.bloks.www.caa.login.login_homepage:com.bloks.www.caa.login.login_homepage"

    const val ZCA_CHALLENGE_DOC_ID = "12244755433842839578122148009"
    const val ZCA_CHALLENGE_FRIENDLY_NAME = "IGAttestationReceiptChallengeCreate"
    const val ZCA_CHALLENGE_ROOT_FIELD = "app_attestation_receipt_challenge_create"
    const val ZCA_GENERATION_DOC_ID = "23425194614712641405003638598"
    const val ZCA_GENERATION_FRIENDLY_NAME = "IGAttestationReceiptGeneration"
    const val ZCA_GENERATION_ROOT_FIELD = "attestation_receipt_create"
    const val USDID_REGISTRATION_DOC_ID = "35882970877475797300129583592"
    const val USDID_REGISTRATION_FRIENDLY_NAME = "IGFamilyUSDIDRegistrationMutation"
    const val USDID_REGISTRATION_ROOT_FIELD = "usdid_registration"
    const val ATTESTATION_DOC_ID = ZCA_GENERATION_DOC_ID
    const val ATTESTATION_FRIENDLY_NAME = ZCA_GENERATION_FRIENDLY_NAME
    const val ATTESTATION_ROOT_FIELD = ZCA_GENERATION_ROOT_FIELD

    const val TRANSLATIONS_DOC_ID = "156105369516447605998684255875"
    const val TRANSLATIONS_ROOT_FIELD = "fetch__XDTUserDict"
    const val TRANSLATIONS_FRIENDLY_NAME = "TranslationsUserQuery"
    const val GRAPHQL_CLIENT_LIBRARY = "pando"

    const val FEED_CLIENT_ENDPOINT = "MainFeedFragment:feed_timeline"
    const val PROFILE_CLIENT_ENDPOINT = "ProfileMediaTabFragment:self_profile"
    const val DIRECT_INBOX_CLIENT_ENDPOINT = "DirectInboxFragment:direct_inbox"
    const val NOTES_CREATION_CLIENT_ENDPOINT = "IgNotesCreationFragment:notes_creation_sheet"
    const val GIF_PICKER_CLIENT_ENDPOINT =
        "DirectThreadGifsTabFragment:direct_gif_tray_fragment"

    const val IG_SIGNATURE_KEY_VERSION = "4"
    const val SIGNATURE_VERSION_LABEL = "SIGNATURE"
}