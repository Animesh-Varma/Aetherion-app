package dev.animeshvarma.aetherion.util

import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-local correlation IDs for the captured v460 header family.
 *
 * Values are locally generated random identifiers, never server-issued secrets. They are
 * intentionally ephemeral (not persisted across app processes). The network tag and per-host
 * connection IDs are cached so a request never aliases another host's connection ID.
 */
class TigonHeaderState(
    private val randomBytes: (Int) -> ByteArray = { size ->
        ByteArray(size).also(secureRandom::nextBytes)
    },
    private val networkTagProvider: () -> String = { "Wifi" }
) {
    private val connUuidByHost = ConcurrentHashMap<String, String>()

    private var appNetSessionSidValue: String? = null
    private var appNetSessionNidValue: String? = null
    private var appNetSessionTag: String? = null
    private var sessionInnerNid: String? = null
    private var sessionPrivateValue: String? = null
    private var networkCount = 0
    private var foregroundCount = 0
    private var backgroundCount = 0

    @Synchronized
    fun appNetSessionSid(): String {
        appNetSessionSidValue?.let { return it }
        return randomHex(16).also { appNetSessionSidValue = it }
    }

    @Synchronized
    fun appNetSessionNid(): String {
        val tag = networkTagProvider().trim().ifBlank { "Wifi" }
        if (appNetSessionNidValue != null && appNetSessionTag == tag) {
            return appNetSessionNidValue!!
        }
        val value = randomHex(16) + "," + tag
        appNetSessionNidValue = value
        appNetSessionTag = tag
        return value
    }

    @Synchronized
    fun fbSessionId(): String {
        val inner = sessionInnerNid ?: randomBase64(9).also { sessionInnerNid = it }
        return "nid=$inner;nc=$networkCount;fc=$foregroundCount;bc=$backgroundCount;"
    }

    @Synchronized
    fun fbSessionPrivate(): String {
        return sessionPrivateValue ?: randomBase64(9).also { sessionPrivateValue = it }
    }

    /** Advances lifecycle counters while keeping each value a single digit. */
    @Synchronized
    fun onNetworkChange() {
        networkCount = nextCounter(networkCount)
        sessionInnerNid = randomBase64(9)
        appNetSessionNidValue = null
        appNetSessionTag = null
    }

    @Synchronized
    fun onForeground() {
        foregroundCount = nextCounter(foregroundCount)
    }

    @Synchronized
    fun onBackground() {
        backgroundCount = nextCounter(backgroundCount)
    }

    fun connUuidForHost(host: String): String {
        val key = host.trim().lowercase(Locale.ROOT)
        return connUuidByHost.computeIfAbsent(key) { randomHex(16) }
    }

    private fun randomHex(byteCount: Int): String {
        val bytes = randomBytes(byteCount)
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
        }
    }

    private fun randomBase64(byteCount: Int): String =
        Base64.getEncoder().withoutPadding()
            .encodeToString(randomBytes(byteCount))
            .take(12)

    private fun nextCounter(current: Int): Int = (current + 1).coerceAtMost(9)

    companion object {
        private val secureRandom = SecureRandom()
        private const val HEX = "0123456789abcdef"

        internal fun isFirstPartyHost(host: String): Boolean {
            val normalized = host.trim().lowercase(Locale.ROOT)
            return normalized == "instagram.com" ||
                normalized.endsWith(".instagram.com") ||
                normalized == "facebook.com" ||
                normalized.endsWith(".facebook.com")
        }
    }
}
