package com.lanaudit.app

import com.lanaudit.app.diagnostics.HeatmapEngine
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.diagnostics.WifiPerformanceEngine
import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.WifiSamplePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V3OutageAndWifiAnalyticsTest {

    @Test
    fun outageReliabilityExcludesUnmonitoredTimeAndHandlesMidnightSpanning() {
        // 2 hours monitored spanning midnight (23:00 to 01:00 UTC)
        val start = 1_735_686_000_000L // 2024-12-31 23:00:00 UTC
        val end = start + 2L * 3600_000L // 2025-01-01 01:00:00 UTC
        val spans = listOf(
            MonitoringSessionSpan("s1", startedAtEpochMs = start, endedAtEpochMs = end, networkProfileName = "Home")
        )
        // 12-minute interruption crossing midnight (23:55 -> 00:07) => 10% downtime of 120 mins => 90.0% reliability
        val outage = OutageEvent(
            id = "o1",
            startedAtEpochMs = start + 55L * 60_000L,
            restoredAtEpochMs = start + 67L * 60_000L,
            category = OutageCategory.POSSIBLE_UPSTREAM_INTERRUPTION,
            networkProfileName = "Home",
            wifiConnectedAtStart = true
        )
        // Plus an APP_STOPPED marker which MUST NOT count as downtime
        val appStopped = OutageEvent(
            id = "o2",
            startedAtEpochMs = start + 80L * 60_000L,
            restoredAtEpochMs = start + 90L * 60_000L,
            category = OutageCategory.APP_STOPPED,
            networkProfileName = "Home"
        )

        val summary = OutageAnalyticsEngine.summarise(
            events = listOf(outage, appStopped),
            spans = spans,
            nowEpochMs = end + 10_000L
        )
        assertEquals(1, summary.dailyCount)
        assertEquals(2L * 3600_000L, summary.totalMonitoredMs)
        assertEquals(12L * 60_000L, summary.totalObservedDowntimeMs)
        assertEquals(90.0, summary.reliabilityPercent!!, 0.01)
        assertEquals(55L * 60_000L, summary.longestStableRunMs)

        // ISP CSV and PDF generation
        val csv = OutageAnalyticsEngine.toIspReliabilityCsv(listOf(outage), summary, end)
        assertTrue(csv.contains("Possible Upstream Interruption"))
        assertTrue(csv.contains("90.0%"))

        val pdf = OutageAnalyticsEngine.toIspReliabilityPdfBytes(
            events = listOf(outage),
            summary = summary,
            networkLabel = "Home",
            ispName = "Openreach Fibre",
            packageName = "Fibre 150",
            appVersion = "3.0.0-personal",
            nowEpochMs = end
        )
        val pdfHeader = String(pdf.copyOfRange(0, 5), Charsets.US_ASCII)
        assertEquals("%PDF-", pdfHeader)
    }

    @Test
    fun unmonitoredZeroSpansReturnsNullReliabilityNeverFabricated100() {
        val summary = OutageAnalyticsEngine.summarise(emptyList(), emptyList(), nowEpochMs = 1_000_000L)
        assertNull(summary.reliabilityPercent)
        assertEquals(0L, summary.totalMonitoredMs)
    }

    @Test
    fun wifiPerformanceEngineFiltersPeriodsAndComputesFluctuationWithoutFabricating() {
        val now = 10_000_000L
        val samples = listOf(
            WifiSamplePoint(now - 30_000L, rssiDbm = -50),
            WifiSamplePoint(now - 20_000L, rssiDbm = -54),
            WifiSamplePoint(now - 10_000L, rssiDbm = -52),
            WifiSamplePoint(now - 400_000L, rssiDbm = -70) // older than 1m & 5m
        )
        val oneMin = WifiPerformanceEngine.summariseForPeriod(samples, GraphPeriod.ONE_MIN, nowEpochMs = now)
        assertEquals(3, oneMin.sampleCount)
        assertEquals(-54, oneMin.minRssiDbm)
        assertEquals(-52, oneMin.avgRssiDbm)
        assertEquals(-50, oneMin.maxRssiDbm)
        assertTrue(oneMin.fluctuationStdDevDb!! > 1.0)

        val fifteenMin = WifiPerformanceEngine.summariseForPeriod(samples, GraphPeriod.FIFTEEN_MIN, nowEpochMs = now)
        assertEquals(4, fifteenMin.sampleCount)

        // Downsampling caps dense input cleanly
        val dense = (0 until 500).map { WifiSamplePoint(now - it * 1000L, rssiDbm = -55) }
        assertEquals(90, WifiPerformanceEngine.downsampleForChart(dense, maxBuckets = 90).size)
    }

    @Test
    fun heatmapIdwLeavesFarCellsNullAndComparesRoomsAndPositions() {
        val points = listOf(
            HeatmapPoint("1", "prop1", "fl1", "Living Room", "Hallway", 0.2f, 0.2f, -44, -46, -42, 5180, 36, 1000L),
            HeatmapPoint("2", "prop1", "fl1", "Bedroom", "Hallway", 0.8f, 0.8f, -76, -80, -72, 5180, 36, 1000L),
            HeatmapPoint("3", "prop1", "fl1", "Bedroom", "Landing", 0.8f, 0.8f, -60, -62, -58, 5180, 36, 2000L)
        )
        val grid = HeatmapEngine.generateIdwGrid(points.take(1), cols = 20, rows = 20, maxInfluenceRadius = 0.25f)
        assertNotNull("Cell near measured pin must be interpolated", grid[4][4])
        assertNull("Cell far from all pins must stay null (unmeasured)", grid[19][19])

        val roomRows = HeatmapEngine.buildRoomComparison(points)
        assertEquals(2, roomRows.size)
        assertEquals("Living Room", roomRows.first().roomName)

        val posRows = HeatmapEngine.compareRouterPositions(points)
        assertEquals(2, posRows.size)
        assertEquals("Hallway", posRows.first().positionLabel)

        val recs = HeatmapEngine.generatePracticalRecommendations(roomRows)
        assertTrue(recs.isNotEmpty())
    }
}
