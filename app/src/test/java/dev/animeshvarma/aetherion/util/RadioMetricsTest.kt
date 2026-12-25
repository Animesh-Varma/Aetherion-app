package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioMetricsTest {

    @Test
    fun wifiFormatsRealFieldsInCapturedOrderAndOneDecimal() {
        assertEquals(
            "conn:wifi;rssi:-52.0;tx:433.0;rx:390.0;freq:5180",
            RadioMetrics.fromWifiInfo(
                rssi = -52,
                txLinkSpeedMbps = 433,
                rxLinkSpeedMbps = 390,
                frequencyMhz = 5180
            )
        )
        assertEquals(
            "conn:wifi;lq:good;rssi:-52.0;freq:2412",
            RadioMetrics.fromWifiInfo(
                rssi = -52,
                txLinkSpeedMbps = 0,
                rxLinkSpeedMbps = 0,
                frequencyMhz = 2412,
                linkQuality = "good"
            )
        )
        assertEquals(
            "conn:wifi;rssi:-48.5;tx:433.5;rx:390.5",
            RadioMetrics.formatWifi(
                RadioMetrics.WifiFields(
                    rssiDbm = -48.5,
                    txMbps = 433.5,
                    rxMbps = 390.5
                )
            )
        )
    }

    @Test
    fun wifiOmitsInvalidSentinelsAndUnavailableMetrics() {
        assertEquals(
            "conn:wifi;rssi:-45.0",
            RadioMetrics.fromWifiInfo(-45, 0, 0, 0)
        )
        assertNull(RadioMetrics.fromWifiInfo(-127, 0, 0, 0))
        assertNull(RadioMetrics.fromWifiInfo(0, 0, 0, 0))
        assertEquals(
            "conn:wifi;rssi:-50.0",
            RadioMetrics.fromWifiInfo(-50, 0, 0, 0, linkQuality = "bogus")
        )
        assertNull(RadioMetrics.fromWifiInfo(-127, 0, 0, 0, linkQuality = "good"))
    }

    @Test
    fun cellularFormatsRealLteAndNrMetricsWithOptionalLinkQuality() {
        assertEquals(
            "conn:cell;rsrp:-91.0;rsrq:-9.0;sinr:12.0",
            RadioMetrics.fromLte(rsrp = -91, rsrq = -9, rssnr = 12)
        )
        assertEquals(
            "conn:cell;lq:moderate;rsrp:-88.0;rsrq:-10.0;sinr:9.0",
            RadioMetrics.fromNr(ssRsrp = -88, ssRsrq = -10, ssSinr = 9, linkQuality = "moderate")
        )
        assertNull(
            RadioMetrics.fromLte(
                rsrp = Int.MAX_VALUE,
                rsrq = Int.MAX_VALUE,
                rssnr = Int.MAX_VALUE
            )
        )
        assertNull(
            RadioMetrics.fromNr(
                ssRsrp = Int.MIN_VALUE,
                ssRsrq = Int.MAX_VALUE,
                ssSinr = Int.MAX_VALUE
            )
        )
    }
}
