package dev.animeshvarma.aetherion.util

import java.util.Locale

/**
 * Formats the v460 `x-meta-tasos-radio-metrics` serializer grammar from real Android
 * measurement values. Unavailable/invalid fields are omitted; null means the header is omitted.
 */
object RadioMetrics {

    data class WifiFields(
        val rssiDbm: Double? = null,
        val txMbps: Double? = null,
        val rxMbps: Double? = null,
        val freqMhz: Int? = null,
        val linkQuality: String? = null
    )

    data class CellFields(
        val rsrpDbm: Double? = null,
        val rsrqDb: Double? = null,
        val sinrDb: Double? = null,
        val linkQuality: String? = null
    )

    private val VALID_LQ = setOf("good", "moderate", "minimal")

    fun formatWifi(fields: WifiFields): String? {
        val hasMetric = fields.rssiDbm != null || fields.txMbps != null ||
            fields.rxMbps != null || (fields.freqMhz ?: 0) > 0
        if (!hasMetric) return null
        val parts = mutableListOf("conn:wifi")
        fields.linkQuality?.takeIf { it in VALID_LQ }?.let { parts += "lq:$it" }
        fields.rssiDbm?.let { parts += "rssi:" + oneDecimal(it) }
        fields.txMbps?.let { parts += "tx:" + oneDecimal(it) }
        fields.rxMbps?.let { parts += "rx:" + oneDecimal(it) }
        fields.freqMhz?.takeIf { it > 0 }?.let { parts += "freq:$it" }
        return parts.joinToString(";")
    }

    fun formatCell(fields: CellFields): String? {
        val hasMetric = fields.rsrpDbm != null || fields.rsrqDb != null || fields.sinrDb != null
        if (!hasMetric) return null
        val parts = mutableListOf("conn:cell")
        fields.linkQuality?.takeIf { it in VALID_LQ }?.let { parts += "lq:$it" }
        fields.rsrpDbm?.let { parts += "rsrp:" + oneDecimal(it) }
        fields.rsrqDb?.let { parts += "rsrq:" + oneDecimal(it) }
        fields.sinrDb?.let { parts += "sinr:" + oneDecimal(it) }
        return parts.joinToString(";")
    }

    /** Builds from raw WifiInfo values; filters invalid sentinels and non-positive speeds/freq. */
    fun fromWifiInfo(
        rssi: Int,
        txLinkSpeedMbps: Int,
        rxLinkSpeedMbps: Int,
        frequencyMhz: Int,
        linkQuality: String? = null
    ): String? = formatWifi(
        WifiFields(
            rssiDbm = rssi.takeIf { it != -127 && it in -126..-1 }?.toDouble(),
            txMbps = txLinkSpeedMbps.takeIf { it > 0 }?.toDouble(),
            rxMbps = rxLinkSpeedMbps.takeIf { it > 0 }?.toDouble(),
            freqMhz = frequencyMhz.takeIf { it > 0 },
            linkQuality = linkQuality
        )
    )

    fun fromLte(
        rsrp: Int,
        rsrq: Int,
        rssnr: Int,
        linkQuality: String? = null
    ): String? = formatCell(
        CellFields(
            rsrpDbm = validCellValue(rsrp)?.toDouble(),
            rsrqDb = validCellValue(rsrq)?.toDouble(),
            sinrDb = validCellValue(rssnr)?.toDouble(),
            linkQuality = linkQuality
        )
    )

    fun fromNr(
        ssRsrp: Int,
        ssRsrq: Int,
        ssSinr: Int,
        linkQuality: String? = null
    ): String? = formatCell(
        CellFields(
            rsrpDbm = validCellValue(ssRsrp)?.toDouble(),
            rsrqDb = validCellValue(ssRsrq)?.toDouble(),
            sinrDb = validCellValue(ssSinr)?.toDouble(),
            linkQuality = linkQuality
        )
    )

    private fun validCellValue(value: Int): Int? =
        value.takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }

    private fun oneDecimal(value: Double): String =
        String.format(Locale.US, "%.1f", value)
}
