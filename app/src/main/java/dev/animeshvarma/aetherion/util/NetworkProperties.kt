package dev.animeshvarma.aetherion.util

import android.annotation.SuppressLint
import android.net.NetworkCapabilities
import android.os.Build

/**
 * Mirrors the v460 Instagram network-properties capability derivation:
 * fixed token order, trailing semicolons, token emitted only when the corresponding flag is true.
 */
object NetworkProperties {

    data class CapabilityFlags(
        val mobile: Boolean = false,
        val wifi: Boolean = false,
        val roaming: Boolean = false,
        val vpn: Boolean = false,
        val enterprise: Boolean = false,
        val metered: Boolean = false,
        val validated: Boolean = false,
        val captive: Boolean = false,
        val satellite: Boolean = false
    )

    fun format(flags: CapabilityFlags): String = buildString {
        if (flags.mobile) append("Mobile;")
        if (flags.wifi) append("Wifi;")
        if (flags.roaming) append("Roaming;")
        if (flags.vpn) append("VPN;")
        if (flags.enterprise) append("Enterprise;")
        if (flags.metered) append("Metered;")
        if (flags.validated) append("Validated;")
        if (flags.captive) append("Captive;")
        if (flags.satellite) append("Satellite;")
    }

    @SuppressLint("WrongConstant")
    fun fromCapabilities(
        capabilities: NetworkCapabilities?,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): String {
        if (capabilities == null) return ""
        val mobile = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val roaming = !capabilities.hasCapability(18) // NET_CAPABILITY_NOT_ROAMING
        val vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val enterprise = apiLevel >= 31 && capabilities.hasCapability(29)
        val metered = !capabilities.hasCapability(11) // NET_CAPABILITY_NOT_METERED
        val validated = capabilities.hasCapability(16) // NET_CAPABILITY_VALIDATED
        val captive = capabilities.hasCapability(17) // NET_CAPABILITY_CAPTIVE_PORTAL
        val satellite = apiLevel >= 36 &&
            !capabilities.hasCapability(37) &&
            capabilities.hasTransport(10)
        return format(
            CapabilityFlags(
                mobile = mobile,
                wifi = wifi,
                roaming = roaming,
                vpn = vpn,
                enterprise = enterprise,
                metered = metered,
                validated = validated,
                captive = captive,
                satellite = satellite
            )
        )
    }
}
