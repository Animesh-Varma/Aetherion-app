package dev.animeshvarma.aetherion.crypto

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import dev.animeshvarma.aetherion.network.interceptors.LoggingInterceptor
import java.security.KeyStore

/**
 * Clears any legacy app-owned WebView/login-session artifacts on app start and logout.
 *
 * The native-only client does not create WebView sessions anymore; this cleanup removes data
 * left by earlier web-login builds (encrypted prefs blob, Keystore key, WebView cookies and
 * WebStorage). It never reads or logs cookie values.
 */
object LegacyWebSessionCleanup {
    private const val PREFS_NAME = "aetherion_web_session"
    private const val KEY_ALIAS = "aetherion_web_session_aes"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    fun clearAll(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        }
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies(null)
            cookies.flush()
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
        LoggingInterceptor.logInfo("WEBSESSION", "legacy_web_session_cleared=true")
    }
}
