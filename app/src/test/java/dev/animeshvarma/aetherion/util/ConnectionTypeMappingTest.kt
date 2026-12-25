package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ConnectionTypeMappingTest {

    @Test
    fun wifiAndUnknownRemainSameForBothHeaders() {
        val wifi = ConnectionTypeMapping.fromNetworkInfo("WIFI", null, nrNsaOverride = false)
        assertEquals("WIFI", wifi.facebook)
        assertEquals("WIFI", wifi.instagram)

        val wifiEmptySubtype = ConnectionTypeMapping.fromNetworkInfo("WIFI", "", nrNsaOverride = false)
        assertEquals("WIFI", wifiEmptySubtype.facebook)
        assertEquals("WIFI", wifiEmptySubtype.instagram)

        val none = ConnectionTypeMapping.fromNetworkInfo(null, null, nrNsaOverride = false)
        assertEquals("None", none.facebook)
        assertEquals("None", none.instagram)
    }

    @Test
    fun cellularSplitsFacebookAndInstagramConnectionTypeFormats() {
        val lte = ConnectionTypeMapping.fromNetworkInfo("MOBILE", "LTE", nrNsaOverride = false)
        assertEquals("MOBILE.LTE", lte.facebook)
        assertEquals("MOBILE(LTE)", lte.instagram)
        assertFalse(lte.facebook == lte.instagram)

        val nrNsa = ConnectionTypeMapping.fromNetworkInfo("MOBILE", "LTE", nrNsaOverride = true)
        assertEquals("MOBILE.NRNSA", nrNsa.facebook)
        assertEquals("MOBILE(NRNSA)", nrNsa.instagram)
        assertFalse(nrNsa.facebook == nrNsa.instagram)

        val hsdpa = ConnectionTypeMapping.fromNetworkInfo("MOBILE", "HSDPA", nrNsaOverride = false)
        assertEquals("MOBILE.HSDPA", hsdpa.facebook)
        assertEquals("MOBILE(HSDPA)", hsdpa.instagram)

        val nr = ConnectionTypeMapping.fromNetworkInfo("MOBILE", "NR", nrNsaOverride = true)
        assertEquals("MOBILE.NR", nr.facebook)
        assertEquals("MOBILE(NR)", nr.instagram)
    }

    @Test
    fun facebookSubtypeSanitizesDotsAndSpacesLikeNative() {
        val sanitized = ConnectionTypeMapping.fromNetworkInfo("MOBILE", "LTE-A.B C", nrNsaOverride = false)
        assertEquals("MOBILE.LTE-A_B_C", sanitized.facebook)
        assertEquals("MOBILE(LTE-A.B C)", sanitized.instagram)
    }

    @Test
    fun appNetSessionNetworkTagUsesWifiCellUnknownVocabulary() {
        assertEquals("Wifi", ConnectionTypeMapping.appNetSessionTag(wifi = true, cellular = false))
        assertEquals("Wifi", ConnectionTypeMapping.appNetSessionTag(wifi = true, cellular = true))
        assertEquals("Cell", ConnectionTypeMapping.appNetSessionTag(wifi = false, cellular = true))
        assertEquals("Unknown", ConnectionTypeMapping.appNetSessionTag(wifi = false, cellular = false))
    }
}
