package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.model.WifiSamplePoint
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class WifiPeriodSummary(
    val period: GraphPeriod,
    val samples: List<WifiSamplePoint>,
    val sampleCount: Int,
    val minRssiDbm: Int?,
    val avgRssiDbm: Int?,
    val maxRssiDbm: Int?,
    val fluctuationStdDevDb: Double?,
    val stabilityLabel: String,
    val coverageNote: String
)

/**
 * Pure Wi-Fi Performance Lab engine (Section 06).
 * Computes period-filtered series across all 8 selectable windows (1m..12m),
 * real signal fluctuation (population standard deviation in dB), and honest coverage notes
 * without ever fabricating missing historical points.
 */
object WifiPerformanceEngine {

    fun summariseForPeriod(
        allSamples: List<WifiSamplePoint>,
        period: GraphPeriod,
        nowEpochMs: Long = System.currentTimeMillis(),
        profileIdFilter: String? = null
    ): WifiPeriodSummary {
        val cutoff = nowEpochMs - period.windowMs
        val filtered = allSamples
            .filter { it.timestampEpochMs in cutoff..nowEpochMs }
            .filter { profileIdFilter == null || it.networkProfileId == null || it.networkProfileId == profileIdFilter }
            .sortedBy { it.timestampEpochMs }

        if (filtered.isEmpty()) {
            return WifiPeriodSummary(
                period = period,
                samples = emptyList(),
                sampleCount = 0,
                minRssiDbm = null,
                avgRssiDbm = null,
                maxRssiDbm = null,
                fluctuationStdDevDb = null,
                stabilityLabel = "No samples recorded",
                coverageNote = "No Wi-Fi signal samples recorded within the last ${period.displayLabel}. Start a diagnostic session or keep Wi-Fi Lab open to capture live readings."
            )
        }

        val rssiValues = filtered.map { it.rssiDbm }
        val mean = rssiValues.average()
        val variance = rssiValues.map { val d = it - mean; d * d }.average()
        val stdDev = ((sqrt(variance) * 10.0).roundToInt() / 10.0)

        val stability = when {
            filtered.size < 3 -> "Collecting samples"
            stdDev <= 2.5 -> "Very Stable (±${stdDev} dB)"
            stdDev <= 5.0 -> "Stable (±${stdDev} dB)"
            stdDev <= 9.0 -> "Moderate Fluctuation (±${stdDev} dB)"
            else -> "Unstable (±${stdDev} dB)"
        }

        val spanCoveredMs = (filtered.last().timestampEpochMs - filtered.first().timestampEpochMs).coerceAtLeast(0L)
        val coverageNote = if (filtered.size == 1) {
            "1 recorded sample in the last ${period.displayLabel}. Gaps between samples represent unmonitored intervals."
        } else {
            val pct = ((spanCoveredMs.toDouble() / period.windowMs.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            "${filtered.size} recorded samples spanning ${OutageAnalyticsEngine.formatDurationHuman(spanCoveredMs)} (~$pct% of ${period.displayLabel} window). Unrecorded intervals are left blank, never fabricated."
        }

        return WifiPeriodSummary(
            period = period,
            samples = filtered,
            sampleCount = filtered.size,
            minRssiDbm = rssiValues.minOrNull(),
            avgRssiDbm = mean.roundToInt(),
            maxRssiDbm = rssiValues.maxOrNull(),
            fluctuationStdDevDb = stdDev,
            stabilityLabel = stability,
            coverageNote = coverageNote
        )
    }

    /**
     * Downsamples dense sample series into at most [maxBuckets] evenly spaced time buckets
     * for smooth Canvas rendering on mid-range Android handsets without distorting peaks.
     */
    fun downsampleForChart(
        samples: List<WifiSamplePoint>,
        maxBuckets: Int = 90
    ): List<WifiSamplePoint> {
        if (samples.size <= maxBuckets || maxBuckets <= 2) return samples
        val step = samples.size.toDouble() / maxBuckets.toDouble()
        val result = ArrayList<WifiSamplePoint>(maxBuckets)
        for (i in 0 until maxBuckets) {
            val start = (i * step).toInt().coerceIn(0, samples.lastIndex)
            val end = (((i + 1) * step).toInt()).coerceIn(start + 1, samples.size)
            val slice = samples.subList(start, end)
            val avgRssi = slice.map { it.rssiDbm }.average().roundToInt()
            val mid = slice[slice.size / 2]
            result += mid.copy(rssiDbm = avgRssi)
        }
        return result
    }
}
