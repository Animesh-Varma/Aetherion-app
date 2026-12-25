package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandwidthTrackerTest {

    @Test
    fun initialSnapshotUsesValidPreSampleSentinel() {
        val tracker = BandwidthTracker()
        val snapshot = tracker.snapshot()
        assertEquals("-1.000", snapshot.speedKbps)
        assertEquals("0", snapshot.totalBytes)
        assertEquals("0", snapshot.totalTimeMs)
    }

    @Test
    fun samplesAccumulateMonotonicCountersAndFormatSpeed() {
        val tracker = BandwidthTracker()
        tracker.onSample(1000L, 1000L)
        val first = tracker.snapshot()
        assertEquals("8.000", first.speedKbps)
        assertEquals("1000", first.totalBytes)
        assertEquals("1000", first.totalTimeMs)

        tracker.onSample(2000L, 1000L)
        val second = tracker.snapshot()
        // 8 and 16 kbps blend to 9.6, emitted as whole kbps 10 -> 10.000.
        assertEquals("10.000", second.speedKbps)
        assertEquals("3000", second.totalBytes)
        assertEquals("2000", second.totalTimeMs)
        assertTrue(Regex("-1\\.000|\\d+\\.000").matches(first.speedKbps))
        assertTrue(Regex("\\d+\\.000").matches(second.speedKbps))
        assertTrue(
            second.totalBytes.toLong() >= first.totalBytes.toLong() &&
                second.totalTimeMs.toLong() >= first.totalTimeMs.toLong()
        )
    }

    @Test
    fun fractionalSampleRoundsToWholeKbpsAndFormatsThreeDecimals() {
        val tracker = BandwidthTracker()
        tracker.onSample(100L, 1000L) // 0.8 kbps -> rounded whole kbps 1
        assertEquals("1.000", tracker.snapshot().speedKbps)
    }

    @Test
    fun persistedEstimateSeedsSpeedAndPersistsWholeKbpsUpdates() {
        val persisted = mutableListOf<Long>()
        val tracker = BandwidthTracker(persistedEstimateKbps = 42L) { value ->
            persisted += value
        }
        assertEquals("42.000", tracker.snapshot().speedKbps)
        tracker.onSample(1000L, 1000L)
        val snapshot = tracker.snapshot()
        assertEquals("35.000", snapshot.speedKbps)
        assertEquals(listOf(35L), persisted)
        assertEquals("1000", snapshot.totalBytes)
        assertEquals("1000", snapshot.totalTimeMs)
    }

    @Test
    fun negativePersistedEstimateFallsBackToSentinel() {
        val tracker = BandwidthTracker(persistedEstimateKbps = -1L)
        assertEquals("-1.000", tracker.snapshot().speedKbps)
    }

    @Test
    fun zeroByteOrInvalidSamplesDoNotMoveCountersOrSentinel() {
        val tracker = BandwidthTracker()
        tracker.onSample(0L, 100L)
        tracker.onSample(-10L, 100L)
        val snapshot = tracker.snapshot()
        assertEquals("-1.000", snapshot.speedKbps)
        assertEquals("0", snapshot.totalBytes)
        assertEquals("0", snapshot.totalTimeMs)
    }

    @Test
    fun zeroElapsedIsTreatedAsOneMillisecondForSafeFormatting() {
        val tracker = BandwidthTracker()
        tracker.onSample(100L, 0L)
        val snapshot = tracker.snapshot()
        assertEquals("800.000", snapshot.speedKbps)
        assertEquals("100", snapshot.totalBytes)
        assertEquals("1", snapshot.totalTimeMs)
    }
}
