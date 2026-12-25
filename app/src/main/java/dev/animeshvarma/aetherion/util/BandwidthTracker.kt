package dev.animeshvarma.aetherion.util

import java.util.Locale
import kotlin.math.roundToLong

/**
 * Cumulative download telemetry for the x-ig-bandwidth-* headers.
 *
 * Native `BandwidthEstimatorUtil.getDownloadBandwidthEstimate()` returns whole kbps (`long`) and
 * formats it with `%.3f`, so normal samples emit `<integer>.000`. Before the first download
 * sample with no persisted estimate the speed header uses the valid sentinel `-1.000` while both
 * cumulative counters remain `0`.
 *
 * The last estimate can be persisted by the owner (`last_measured_bandwidth` equivalent) so a new
 * process starts from the previous numeric estimate like the native recorder.
 */
class BandwidthTracker(
    persistedEstimateKbps: Long? = null,
    private val onEstimateChanged: (Long) -> Unit = {}
) {
    data class Snapshot(
        val speedKbps: String,
        val totalBytes: String,
        val totalTimeMs: String
    )

    private var totalBytes = 0L
    private var totalTimeMs = 0L
    private var speedKbps: Long? = persistedEstimateKbps?.takeIf { it >= 0L }

    @Synchronized
    fun onSample(bytes: Long, elapsedMs: Long) {
        if (bytes <= 0L) return
        val duration = elapsedMs.coerceAtLeast(1L)
        totalBytes += bytes
        totalTimeMs += duration
        val sampleKbps = (bytes.toDouble() * 8.0 / duration.toDouble()).roundToLong()
        val previous = speedKbps
        val updated = if (previous == null) {
            sampleKbps
        } else {
            (previous * (1.0 - EWMA_ALPHA) + sampleKbps * EWMA_ALPHA).roundToLong()
        }
        speedKbps = updated
        onEstimateChanged(updated)
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val estimate = speedKbps
        val speed = if (estimate == null) {
            "-1.000"
        } else {
            String.format(Locale.US, "%.3f", estimate.toDouble())
        }
        return Snapshot(
            speedKbps = speed,
            totalBytes = totalBytes.toString(),
            totalTimeMs = totalTimeMs.toString()
        )
    }

    companion object {
        const val PREF_KEY_LAST_MEASURED = "last_measured_bandwidth"
        private const val EWMA_ALPHA = 0.2
    }
}
