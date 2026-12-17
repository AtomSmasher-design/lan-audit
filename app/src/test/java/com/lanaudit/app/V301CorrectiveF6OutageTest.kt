package com.lanaudit.app

import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V301CorrectiveF6OutageTest {

    @Test
    fun f6ExactSpecificationScenario_10MinObservedWith2MinDownFollowedBy60MinUnknownIs80Percent() {
        val min = 60_000L
        val t0 = 1_760_000_000_000L
        val e0 = 100_000L

        // Monitored for 10 minutes: 8 minutes healthy + 2 minutes confirmed down, then monitoring STOPPED for 60 minutes!
        val span = MonitoringSessionSpan(
            id = "s1",
            startedAtEpochMs = t0,
            endedAtEpochMs = t0 + 10 * min,
            startedElapsedRealtimeMs = e0,
            endedElapsedRealtimeMs = e0 + 10 * min,
            bootId = "boot_1"
        )
        val outage = OutageEvent(
            id = "o1",
            startedAtEpochMs = t0 + 8 * min,
            startedElapsedRealtimeMs = e0 + 8 * min,
            bootId = "boot_1",
            lastObservedAtEpochMs = t0 + 10 * min,
            lastObservedElapsedRealtimeMs = e0 + 10 * min,
            monitoringEndedAtEpochMs = t0 + 10 * min,
            monitoringEndedElapsedRealtimeMs = e0 + 10 * min,
            confirmedRecoveredAtEpochMs = null, // Recovery NOT confirmed because monitoring stopped!
            outcome = OutageOutcome.MONITORING_ENDED,
            category = OutageCategory.POSSIBLE_UPSTREAM_INTERRUPTION
        )

        assertFalse("Stopping monitoring MUST NEVER mark recovery as confirmed", outage.isRecoveryConfirmed)

        val nowAfter60MinGap = t0 + 70 * min
        val summary = OutageAnalyticsEngine.summarise(
            events = listOf(outage),
            spans = listOf(span),
            nowEpochMs = nowAfter60MinGap,
            windowStartMs = t0,
            windowEndMs = nowAfter60MinGap
        )

        assertEquals(10 * min, summary.totalMonitoredMs)
        assertEquals(2 * min, summary.totalObservedDowntimeMs)
        assertEquals(60 * min, summary.totalUnknownOrUnmonitoredMs)
        assertEquals(80.0, summary.reliabilityPercent!!, 0.01)
        assertEquals(14.3, summary.observationCoveragePercent!!, 0.1)

        val csv = OutageAnalyticsEngine.toIspReliabilityCsv(listOf(outage), summary, nowAfter60MinGap)
        assertTrue(csv.contains("Unconfirmed"))
        assertTrue(csv.contains("Monitoring Ended"))
        assertTrue(csv.contains("80.0%"))
    }

    @Test
    fun f6WallClockJumpDoesNotCorruptMonotonicBootElapsedDuration() {
        val min = 60_000L
        val t0 = 1_760_000_000_000L
        val e0 = 500_000L

        // Wall clock jumped +3 hours mid-outage, while monotonic boot clock only advanced 2 minutes!
        val outage = OutageEvent(
            id = "clock_jump",
            startedAtEpochMs = t0,
            startedElapsedRealtimeMs = e0,
            bootId = "boot_42",
            confirmedRecoveredAtEpochMs = t0 + 182 * min, // Wall clock jumped +3h!
            confirmedRecoveredElapsedRealtimeMs = e0 + 2 * min, // True monotonic elapsed = 2m
            outcome = OutageOutcome.CONFIRMED_RECOVERY,
            category = OutageCategory.WIFI_INTERRUPTION
        )
        assertEquals(2 * min, outage.durationMs())
    }

    @Test
    fun f6OverlappingOutagesDeduplicatedAndClippedAccuratelyToSelectedWindow() {
        val min = 60_000L
        val t0 = 1_760_000_000_000L

        // Monitored across [t0, t0 + 60m]
        val span = MonitoringSessionSpan("s1", t0, t0 + 60 * min)
        // Two overlapping outages: [t0+10m, t0+25m] and [t0+20m, t0+35m] => union is [t0+10m, t0+35m] (25m)
        val o1 = OutageEvent("o1", t0 + 10 * min, confirmedRecoveredAtEpochMs = t0 + 25 * min, outcome = OutageOutcome.CONFIRMED_RECOVERY, category = OutageCategory.WIFI_INTERRUPTION)
        val o2 = OutageEvent("o2", t0 + 20 * min, confirmedRecoveredAtEpochMs = t0 + 35 * min, outcome = OutageOutcome.CONFIRMED_RECOVERY, category = OutageCategory.VPN_INTERRUPTION)

        // Query ONLY the 30-minute window [t0+15m, t0+45m]:
        // Clipped outage union in window = [t0+15m, t0+35m] = 20m out of 30m monitored -> 33.33% availability!
        val summary = OutageAnalyticsEngine.summarise(
            events = listOf(o1, o2),
            spans = listOf(span),
            nowEpochMs = t0 + 60 * min,
            windowStartMs = t0 + 15 * min,
            windowEndMs = t0 + 45 * min
        )
        assertEquals(30 * min, summary.totalMonitoredMs)
        assertEquals(20 * min, summary.totalObservedDowntimeMs)
        assertEquals(33.33, summary.reliabilityPercent!!, 0.02)
    }

    @Test
    fun f6NetworkHandoverAndRebootDoNotClaimConfirmedRecovery() {
        val t0 = 1_760_000_000_000L
        val handover = OutageEvent(
            id = "h1",
            startedAtEpochMs = t0,
            monitoringEndedAtEpochMs = t0 + 90_000L,
            outcome = OutageOutcome.NETWORK_SWITCHED,
            category = OutageCategory.WIFI_INTERRUPTION
        )
        val rebooted = OutageEvent(
            id = "r1",
            startedAtEpochMs = t0,
            monitoringEndedAtEpochMs = t0 + 60_000L,
            outcome = OutageOutcome.REBOOT_INTERRUPTED,
            category = OutageCategory.ANDROID_VALIDATION_FAILURE
        )
        assertFalse(handover.isRecoveryConfirmed)
        assertFalse(rebooted.isRecoveryConfirmed)
        assertEquals(90_000L, handover.durationMs())
        assertEquals(60_000L, rebooted.durationMs())
    }
}
