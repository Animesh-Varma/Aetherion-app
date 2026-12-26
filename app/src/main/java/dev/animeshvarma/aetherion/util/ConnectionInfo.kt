package dev.animeshvarma.aetherion.util

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager

data class ConnectionTypeHeaders(
    val facebook: String,
    val instagram: String
)

/** Pure mapping helpers matching native v460 connection-type / app-net-session tag behavior. */
object ConnectionTypeMapping {

    fun fromNetworkInfo(
        typeName: String?,
        subtypeName: String?,
        nrNsaOverride: Boolean
    ): ConnectionTypeHeaders {
        if (typeName.isNullOrBlank()) return ConnectionTypeHeaders("None", "None")
        val subtype = subtypeName.orEmpty()
        val instagram = if (subtype.isBlank()) typeName else "$typeName($subtype)"
        if (instagram == "MOBILE(LTE)" && nrNsaOverride) {
            return ConnectionTypeHeaders("MOBILE.NRNSA", "MOBILE(NRNSA)")
        }
        val facebookSubtype = subtype.replace(".", "_").replace(" ", "_")
        val facebook = if (facebookSubtype.isBlank()) typeName else "$typeName.$facebookSubtype"
        return ConnectionTypeHeaders(facebook, instagram)
    }

    fun appNetSessionTag(wifi: Boolean, cellular: Boolean): String = when {
        wifi -> "Wifi"
        cellular -> "Cell"
        else -> "Unknown"
    }
}

class ConnectionInfo(private val context: Context) {

    private val connectivityManager: ConnectivityManager?
        get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val telephonyManager: TelephonyManager?
        get() = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private fun activeCapabilities(): NetworkCapabilities? {
        val cm = connectivityManager ?: return null
        val net = cm.activeNetwork ?: return null
        return cm.getNetworkCapabilities(net)
    }

    @Suppress("DEPRECATION")
    private fun activeNetworkInfo(): NetworkInfo? =
        runCatching { connectivityManager?.activeNetworkInfo }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun isNrNsaOverride(): Boolean =
        runCatching { telephonyManager?.dataNetworkType }.getOrNull() ==
            TelephonyManager.NETWORK_TYPE_NR

    @SuppressLint("MissingPermission")
    private fun cellularSubtypeName(): String {
        val dataType = runCatching { telephonyManager?.dataNetworkType }.getOrNull() ?: return ""
        return when (dataType) {
            TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
            TelephonyManager.NETWORK_TYPE_NR -> "NR"
            TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
            TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA"
            TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA"
            TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
            TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
            TelephonyManager.NETWORK_TYPE_1xRTT -> "1xRTT"
            TelephonyManager.NETWORK_TYPE_EVDO_0 -> "EVDO_0"
            TelephonyManager.NETWORK_TYPE_EVDO_A -> "EVDO_A"
            TelephonyManager.NETWORK_TYPE_EVDO_B -> "EVDO_B"
            TelephonyManager.NETWORK_TYPE_EHRPD -> "EHRPD"
            TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPAP"
            else -> ""
        }
    }

    fun connectionTypeHeaders(): ConnectionTypeHeaders {
        val info = activeNetworkInfo()
        var typeName = info?.typeName
        var subtypeName = info?.subtypeName
        if (typeName.isNullOrBlank()) {
            val caps = activeCapabilities()
            when {
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> {
                    typeName = "WIFI"
                    subtypeName = ""
                }
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> {
                    typeName = "MOBILE"
                    subtypeName = cellularSubtypeName()
                }
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> {
                    typeName = "ETHERNET"
                    subtypeName = ""
                }
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> {
                    typeName = "VPN"
                    subtypeName = ""
                }
            }
        }
        return ConnectionTypeMapping.fromNetworkInfo(typeName, subtypeName, isNrNsaOverride())
    }

    fun facebookConnectionType(): String = connectionTypeHeaders().facebook

    fun instagramConnectionType(): String = connectionTypeHeaders().instagram

    fun networkOperator(): String {
        val tm = telephonyManager ?: return ""
        return tm.networkOperator?.takeIf { it.isNotBlank() }
            ?: tm.simOperator?.takeIf { it.isNotBlank() }
            ?: ""
    }

    fun networkProperties(): String =
        NetworkProperties.fromCapabilities(activeCapabilities(), Build.VERSION.SDK_INT)

    fun radioMetrics(): String {
        val caps = activeCapabilities() ?: return ""
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> wifiRadioMetrics()
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> cellularRadioMetrics()
            else -> ""
        }
    }

    @Suppress("DEPRECATION")
    private fun wifiRadioMetrics(): String {
        val wifiManager =
            context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return ""
        val info = runCatching { wifiManager.connectionInfo }.getOrNull() ?: return ""
        val txMbps = if (Build.VERSION.SDK_INT >= 29) {
            runCatching { info.txLinkSpeedMbps }.getOrDefault(0)
        } else {
            0
        }
        val rxMbps = if (Build.VERSION.SDK_INT >= 29) {
            runCatching { info.rxLinkSpeedMbps }.getOrDefault(0)
        } else {
            0
        }
        return RadioMetrics.fromWifiInfo(
            rssi = runCatching { info.rssi }.getOrDefault(-127),
            txLinkSpeedMbps = txMbps,
            rxLinkSpeedMbps = rxMbps,
            frequencyMhz = runCatching { info.frequency }.getOrDefault(0)
        ) ?: ""
    }

    private fun cellularRadioMetrics(): String {
        val telephony = telephonyManager ?: return ""
        val signal = runCatching { telephony.signalStrength }.getOrNull() ?: return ""
        val strengths = runCatching { signal.cellSignalStrengths }.getOrNull().orEmpty()
        for (strength in strengths) {
            val formatted = when (strength) {
                is CellSignalStrengthNr -> RadioMetrics.fromNr(
                    ssRsrp = runCatching { strength.ssRsrp }.getOrDefault(Int.MAX_VALUE),
                    ssRsrq = runCatching { strength.ssRsrq }.getOrDefault(Int.MAX_VALUE),
                    ssSinr = runCatching { strength.ssSinr }.getOrDefault(Int.MAX_VALUE)
                )
                is CellSignalStrengthLte -> RadioMetrics.fromLte(
                    rsrp = runCatching { strength.rsrp }.getOrDefault(Int.MAX_VALUE),
                    rsrq = runCatching { strength.rsrq }.getOrDefault(Int.MAX_VALUE),
                    rssnr = runCatching { strength.rssnr }.getOrDefault(Int.MAX_VALUE)
                )
                else -> null
            }
            if (!formatted.isNullOrBlank()) return formatted
        }
        return ""
    }

    fun appNetSessionNetworkTag(): String {
        val caps = activeCapabilities()
        return ConnectionTypeMapping.appNetSessionTag(
            wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
            cellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        )
    }

    /**
     * Dynamically classifies link bandwidth from Android NetworkCapabilities.linkDownstreamBandwidthKbps
     */
    fun connectionQuality(): String {
        val kbps = bandwidthKbps()
        return when {
            kbps <= 0 -> "UNKNOWN"
            kbps < 150 -> "POOR"
            kbps < 550 -> "MODERATE"
            kbps < 2000 -> "GOOD"
            else -> "EXCELLENT"
        }
    }

    /**
     * Reads real downstream bandwidth from the Android kernel network capabilities.
     */
    fun bandwidthKbps(): Int {
        return activeCapabilities()?.linkDownstreamBandwidthKbps ?: 0
    }
}