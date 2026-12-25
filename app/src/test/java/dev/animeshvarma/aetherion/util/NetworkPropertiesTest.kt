package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkPropertiesTest {

    @Test
    fun validatedWifiMatchesCapturedValue() {
        val value = NetworkProperties.format(
            NetworkProperties.CapabilityFlags(wifi = true, validated = true)
        )
        assertEquals("Wifi;Validated;", value)
    }

    @Test
    fun allFlagsUseExactFixedOrderAndTrailingSemicolon() {
        val value = NetworkProperties.format(
            NetworkProperties.CapabilityFlags(
                mobile = true,
                wifi = true,
                roaming = true,
                vpn = true,
                enterprise = true,
                metered = true,
                validated = true,
                captive = true,
                satellite = true
            )
        )
        assertEquals(
            "Mobile;Wifi;Roaming;VPN;Enterprise;Metered;Validated;Captive;Satellite;",
            value
        )
    }

    @Test
    fun noFlagsProducesEmptyValue() {
        assertEquals("", NetworkProperties.format(NetworkProperties.CapabilityFlags()))
    }
}
