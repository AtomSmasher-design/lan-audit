package com.lanaudit.app.diagnostics

import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.export.PdfBlueprint
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.PdfSectionBlock
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.OutageReliabilitySummary
import com.lanaudit.app.model.PersistedAuditStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure deterministic honest outage & reliability calculator (F6 fix & Section 05).
 *
 * Key integrity invariants:
 * - Strictly separates outage start, last observation, monitoring end, and confirmed recovery.
 * - Stopping a service, losing permission, switching networks, or rebooting NEVER fabricates recovery.
 * - Uses monotonic boot elapsed time within the same boot session (immune to wall-clock jumps / NTP / DST)
 *   and wall UTC epoch time for display and cross-reboot intervals.
 * - Deduplicates overlapping spans and outages, clips precisely to any `[windowStartMs, windowEndMs]`.
 * - Excludes unknown/unmonitored time from BOTH uptime and downtime!
 *   Example: 10m observation = 8m healthy + 2m down, followed by 60m unmonitored ->
 *   `totalMonitoredMs = 10m`, `totalObservedDowntimeMs = 2m`, `totalUnknownOrUnmonitoredMs = 60m`,
 *   `reliabilityPercent = 80.0%`, `observationCoveragePercent = 14.3%`.
 * - A session cut short by a reboot, an update or a closed app has no recorded end. It counts only up to the last
 *   moment it was known to be working, and never up to now unless monitoring is running.
 */
object OutageAnalyticsEngine {

    private val NON_DOWNTIME_CATEGORIES = setOf(
        OutageCategory.MONITORING_UNAVAILABLE,
        OutageCategory.PHONE_SWITCHED_OFF,
        OutageCategory.APP_STOPPED
    )

    fun summarise(
        events: List<OutageEvent>,
        spans: List<MonitoringSessionSpan>,
        nowEpochMs: Long = System.currentTimeMillis(),
        profileFilter: String? = null,
        windowStartMs: Long? = null,
        windowEndMs: Long = nowEpochMs,
        currentElapsedRealtimeMs: Long? = null,
        currentBootId: String? = null,
        monitoringNow: Boolean = false
    ): OutageReliabilitySummary {
        val effectiveEnd = windowEndMs.coerceAtMost(nowEpochMs)
        val filteredEvents = events
            .filter { profileFilter == null || it.networkProfileName.equals(profileFilter, ignoreCase = true) }
            .filter { it.category !in NON_DOWNTIME_CATEGORIES }

        val filteredSpans = spans
            .filter { profileFilter == null || it.networkProfileName.equals(profileFilter, ignoreCase = true) }

        val dayCutoff = effectiveEnd - 24L * 60L * 60L * 1000L
        val weekCutoff = effectiveEnd - 7L * 24L * 60L * 60L * 1000L
        val monthCutoff = effectiveEnd - 30L * 24L * 60L * 60L * 1000L

        val dailyCount = filteredEvents.count { it.startedAtEpochMs in dayCutoff..effectiveEnd }
        val weeklyCount = filteredEvents.count { it.startedAtEpochMs in weekCutoff..effectiveEnd }
        val monthlyCount = filteredEvents.count { it.startedAtEpochMs in monthCutoff..effectiveEnd }

        // Convert spans using boot-monotonic duration when available (protects against wall-clock jumps)
        val runningId = if (monitoringNow) spans.filter { it.endedAtEpochMs == null }.maxByOrNull { it.startedAtEpochMs }?.id else null
        val rawSpanIntervals = filteredSpans.mapNotNull { span ->
            val resolvedEnd = if (span.endedAtEpochMs == null && span.id != runningId) {
                lastKnownWorkingEpoch(span, spans, events)
            } else {
                resolveSpanEndEpoch(span, effectiveEnd, currentElapsedRealtimeMs, currentBootId)
            }
            val clippedStart = if (windowStartMs != null) max(span.startedAtEpochMs, windowStartMs) else span.startedAtEpochMs
            val clippedEnd = min(resolvedEnd, effectiveEnd)
            if (clippedEnd > clippedStart) clippedStart to clippedEnd else null
        }
        val mergedSpans = mergeIntervals(rawSpanIntervals)
        val totalMonitoredMs = mergedSpans.sumOf { (s, e) -> e - s }

        // Convert outages using boot-monotonic duration when same boot, strictly stopping at monitoringEnded/lastObserved
        val clippedEventsAndDurations = mutableListOf<Pair<Pair<Long, Long>, Long>>()
        for (ev in filteredEvents) {
            val resolvedEnd = resolveOutageEndEpoch(ev, effectiveEnd, currentElapsedRealtimeMs, currentBootId)
            val clippedStart = if (windowStartMs != null) max(ev.startedAtEpochMs, windowStartMs) else ev.startedAtEpochMs
            val clippedEnd = min(resolvedEnd, effectiveEnd)
            if (clippedEnd > clippedStart) {
                val interval = clippedStart to clippedEnd
                clippedEventsAndDurations += interval to (clippedEnd - clippedStart)
            }
        }

        val mergedOutages = mergeIntervals(clippedEventsAndDurations.map { it.first })

        // Strictly intersect confirmed downtime with active monitored observation spans!
        val effectiveDowntimeMs = if (mergedSpans.isNotEmpty()) {
            intersectIntervalsDuration(mergedSpans, mergedOutages)
        } else {
            mergedOutages.sumOf { (s, e) -> e - s }
        }

        val durations = clippedEventsAndDurations.map { it.second }
        val longestInterruptionMs = durations.maxOrNull() ?: 0L
        val averageInterruptionMs = if (durations.isNotEmpty()) durations.sum() / durations.size else 0L
        val longestStableRunMs = computeLongestStableRun(mergedSpans, mergedOutages)

        val windowDurationMs = if (windowStartMs != null && effectiveEnd > windowStartMs) {
            effectiveEnd - windowStartMs
        } else if (mergedSpans.isNotEmpty()) {
            (effectiveEnd - mergedSpans.first().first).coerceAtLeast(totalMonitoredMs)
        } else {
            0L
        }

        val unknownOrUnmonitoredMs = (windowDurationMs - totalMonitoredMs).coerceAtLeast(0L)
        val coveragePercent = if (windowDurationMs > 0L) {
            ((totalMonitoredMs.toDouble() / windowDurationMs.toDouble()) * 1000.0).roundToInt() / 10.0
        } else null

        val reliabilityPercent = if (totalMonitoredMs > 0L) {
            val observedHealthy = (totalMonitoredMs - effectiveDowntimeMs).coerceAtLeast(0L)
            val rawPct = (observedHealthy.toDouble() / totalMonitoredMs.toDouble()) * 100.0
            ((rawPct * 100.0).roundToInt() / 100.0).coerceIn(0.0, 100.0)
        } else null

        return OutageReliabilitySummary(
            dailyCount = dailyCount,
            weeklyCount = weeklyCount,
            monthlyCount = monthlyCount,
            totalMonitoredMs = totalMonitoredMs,
            totalObservedDowntimeMs = effectiveDowntimeMs,
            totalUnknownOrUnmonitoredMs = unknownOrUnmonitoredMs,
            windowDurationMs = windowDurationMs,
            observationCoveragePercent = coveragePercent,
            sampleCount = clippedEventsAndDurations.size,
            longestInterruptionMs = longestInterruptionMs,
            averageInterruptionMs = averageInterruptionMs,
            longestStableRunMs = longestStableRunMs,
            reliabilityPercent = reliabilityPercent
        )
    }

    /** When a session without a recorded end was last known to be working. The time after that was not monitored. */
    fun lastKnownWorkingEpoch(
        span: MonitoringSessionSpan,
        spans: List<MonitoringSessionSpan>,
        events: List<OutageEvent>
    ): Long {
        // The phone's uptime is not affected by clock changes, so it decides whenever both readings have it.
        fun at(wall: Long, elapsed: Long?): Long {
            val start = span.startedElapsedRealtimeMs
            return if (start != null && elapsed != null && elapsed >= start) span.startedAtEpochMs + (elapsed - start) else wall
        }
        val nextStart = spans.filter { it.startedAtEpochMs > span.startedAtEpochMs }.minOfOrNull { it.startedAtEpochMs } ?: Long.MAX_VALUE
        val outages = events
            .filter { it.startedAtEpochMs >= span.startedAtEpochMs && it.startedAtEpochMs < nextStart && it.bootId == span.bootId }
            .map { ev ->
                if (ev.lastObservedAtEpochMs != null) at(ev.lastObservedAtEpochMs, ev.lastObservedElapsedRealtimeMs)
                else at(ev.startedAtEpochMs, ev.startedElapsedRealtimeMs)
            }
        val seen = span.lastObservedAtEpochMs?.let { at(it, span.lastObservedElapsedRealtimeMs) }
        return (outages + listOfNotNull(seen, span.startedAtEpochMs)).max().coerceAtMost(nextStart)
    }

    /** True when a reboot, an update or a closed app left an outage or a monitoring session without an end. */
    fun wasInterrupted(store: PersistedAuditStore): Boolean =
        store.outageEvents.any { it.outcome == OutageOutcome.ONGOING } || store.monitoringSpans.any { it.endedAtEpochMs == null }

    /**
     * Ends every outage and session that was left open, at the last moment it was observed. Recovery is never claimed.
     * Call this only while monitoring is not running.
     */
    fun closeInterrupted(store: PersistedAuditStore, currentBootId: String): PersistedAuditStore = store.copy(
        outageEvents = store.outageEvents.map { open ->
            if (open.outcome != OutageOutcome.ONGOING) open else open.copy(
                monitoringEndedAtEpochMs = open.lastObservedAtEpochMs ?: open.startedAtEpochMs,
                monitoringEndedElapsedRealtimeMs = open.lastObservedElapsedRealtimeMs ?: open.startedElapsedRealtimeMs,
                outcome = if (open.bootId != null && open.bootId != currentBootId) OutageOutcome.REBOOT_INTERRUPTED
                else OutageOutcome.PERMISSION_OR_SYSTEM_INTERRUPTED
            )
        },
        monitoringSpans = store.monitoringSpans.map { span ->
            if (span.endedAtEpochMs != null) span
            else span.copy(endedAtEpochMs = lastKnownWorkingEpoch(span, store.monitoringSpans, store.outageEvents))
        }
    )

    private fun resolveSpanEndEpoch(
        span: MonitoringSessionSpan,
        effectiveEnd: Long,
        currentElapsedRealtimeMs: Long?,
        currentBootId: String?
    ): Long {
        val startEl = span.startedElapsedRealtimeMs
        val endEl = span.endedElapsedRealtimeMs
            ?: if (span.endedAtEpochMs == null && currentBootId != null && currentBootId == span.bootId) currentElapsedRealtimeMs else null
        if (startEl != null && endEl != null && endEl >= startEl) {
            return span.startedAtEpochMs + (endEl - startEl)
        }
        return (span.endedAtEpochMs ?: effectiveEnd).coerceAtLeast(span.startedAtEpochMs)
    }

    private fun resolveOutageEndEpoch(
        ev: OutageEvent,
        effectiveEnd: Long,
        currentElapsedRealtimeMs: Long?,
        currentBootId: String?
    ): Long {
        val startEl = ev.startedElapsedRealtimeMs
        val endEl = ev.confirmedRecoveredElapsedRealtimeMs
            ?: ev.monitoringEndedElapsedRealtimeMs
            ?: ev.lastObservedElapsedRealtimeMs
            ?: if (ev.outcome == OutageOutcome.ONGOING && currentBootId != null && currentBootId == ev.bootId) currentElapsedRealtimeMs else null
        if (startEl != null && endEl != null && endEl >= startEl) {
            return ev.startedAtEpochMs + (endEl - startEl)
        }
        return ev.effectiveObservedEndEpochMs(effectiveEnd).coerceAtLeast(ev.startedAtEpochMs)
    }

    fun formatDurationHuman(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            days > 0 -> "${days}d ${hours}h ${mins}m"
            hours > 0 -> "${hours}h ${mins}m ${secs}s"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun toIspReliabilityCsv(
        events: List<OutageEvent>,
        summary: OutageReliabilitySummary,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.UK)
        return buildString {
            appendLine("# LAN Audit Broadband & Connection Reliability Log")
            appendLine("# Generated: ${fmt.format(Date(nowEpochMs))}")
            appendLine("# Total Monitored Time: ${formatDurationHuman(summary.totalMonitoredMs)}")
            appendLine("# Observed Downtime: ${formatDurationHuman(summary.totalObservedDowntimeMs)}")
            appendLine("# Unmonitored / Unknown Time (Excluded): ${formatDurationHuman(summary.totalUnknownOrUnmonitoredMs)}")
            appendLine("# Observation Coverage: ${summary.observationCoveragePercent?.let { "$it%" } ?: "N/A"}")
            appendLine("# Observed Availability (Monitored Periods Only): ${summary.reliabilityPercent?.let { "$it%" } ?: "Unmonitored"}")
            appendLine("# Note: Stopping monitoring, switching networks, or rebooting does NOT claim recovery; unmonitored time is excluded from both uptime and downtime.")
            appendLine("Started (UK),Last Observed / Ended (UK),Confirmed Recovery (UK),Outcome,Observed Duration,Category,Network Profile,Wi-Fi Connected,Gateway IP,VPN Active,Android Validated,Signal (dBm),Notes")
            events.sortedByDescending { it.startedAtEpochMs }.forEach { ev ->
                val startStr = fmt.format(Date(ev.startedAtEpochMs))
                val obsEndStr = (ev.monitoringEndedAtEpochMs ?: ev.lastObservedAtEpochMs ?: ev.confirmedRecoveredAtEpochMs ?: ev.restoredAtEpochMs)
                    ?.let { fmt.format(Date(it)) } ?: "Ongoing"
                val recStr = if (ev.isRecoveryConfirmed) {
                    (ev.confirmedRecoveredAtEpochMs ?: ev.restoredAtEpochMs)?.let { fmt.format(Date(it)) } ?: ""
                } else "Unconfirmed"
                val durStr = formatDurationHuman(ev.durationMs(nowEpochMs))
                val row = listOf(
                    startStr,
                    obsEndStr,
                    recStr,
                    ev.outcome.displayLabel,
                    durStr,
                    ev.category.displayLabel,
                    ev.networkProfileName.orEmpty(),
                    if (ev.wifiConnectedAtStart) "Yes" else "No",
                    ev.gatewayIpAtStart.orEmpty(),
                    if (ev.vpnActiveAtStart) "Yes" else "No",
                    if (ev.validatedAtStart) "Yes" else "No",
                    ev.rssiDbmAtStart?.toString().orEmpty(),
                    ev.note
                ).joinToString(",") { ExportFormatter.csvEscape(it) }
                appendLine(row)
            }
        }
    }

    fun toIspReliabilityPdfBytes(
        events: List<OutageEvent>,
        summary: OutageReliabilitySummary,
        networkLabel: String,
        ispName: String,
        packageName: String,
        appVersion: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): ByteArray {
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        val blueprint = PdfBlueprint(
            bannerTitle = "LAN AUDIT — BROADBAND & CONNECTION RELIABILITY REPORT",
            bannerSubtitle = "Generated: ${fmt.format(Date(nowEpochMs))} • Application Version: $appVersion",
            footerTag = "LAN Audit v$appVersion (Reliability Report)",
            sections = listOf(
                PdfSectionBlock(
                    title = "Network & Service Details",
                    lines = listOf(
                        "Network: $networkLabel • ISP: ${ispName.ifBlank { "Not specified" }} • Package: ${packageName.ifBlank { "Not specified" }}"
                    )
                ),
                PdfSectionBlock(
                    title = "1. Honest Monitoring Summary (Unknown / Unmonitored Time Excluded)",
                    lines = listOf(
                        "Observed Availability: ${summary.reliabilityPercent?.let { "$it%" } ?: "Insufficient monitoring time"}",
                        "Observation Coverage: ${summary.observationCoveragePercent?.let { "$it%" } ?: "N/A"} (${summary.sampleCount} outage event(s) in window)",
                        "Total Monitored Time: ${formatDurationHuman(summary.totalMonitoredMs)}",
                        "Confirmed Observed Downtime: ${formatDurationHuman(summary.totalObservedDowntimeMs)}",
                        "Excluded Unmonitored / Unknown Time: ${formatDurationHuman(summary.totalUnknownOrUnmonitoredMs)}",
                        "Interruptions (24h / 7d / 30d): ${summary.dailyCount} / ${summary.weeklyCount} / ${summary.monthlyCount}",
                        "Longest Interruption: ${formatDurationHuman(summary.longestInterruptionMs)}",
                        "Average Interruption: ${formatDurationHuman(summary.averageInterruptionMs)}",
                        "Longest Stable Period: ${formatDurationHuman(summary.longestStableRunMs)}"
                    )
                ),
                PdfSectionBlock(
                    title = "2. Recorded Interruptions (${events.size} Events)",
                    lines = if (events.isEmpty()) {
                        listOf("No connection interruptions were recorded during monitored periods.")
                    } else {
                        events.sortedByDescending { it.startedAtEpochMs }.take(80).flatMap { ev ->
                            val startStr = fmt.format(Date(ev.startedAtEpochMs))
                            val durStr = formatDurationHuman(ev.durationMs(nowEpochMs))
                            val recLabel = if (ev.isRecoveryConfirmed) {
                                "Recovered ${(ev.confirmedRecoveredAtEpochMs ?: ev.restoredAtEpochMs)?.let { fmt.format(Date(it)) } ?: ""}"
                            } else {
                                ev.outcome.displayLabel
                            }
                            buildList {
                                add("- $startStr | Observed Down: $durStr | ${ev.category.displayLabel} | $recLabel")
                                add("  Wi-Fi: ${if (ev.wifiConnectedAtStart) "Connected" else "Disconnected"} | VPN: ${if (ev.vpnActiveAtStart) "Active" else "Off"} | Signal: ${ev.rssiDbmAtStart?.let { "$it dBm" } ?: "N/A"}")
                                if (ev.note.isNotBlank()) add("  Note: ${ev.note}")
                            }
                        }
                    }
                ),
                PdfSectionBlock(
                    title = "3. Methodology & Honest Limitations",
                    lines = listOf(
                        "Measurements are recorded passively via Android ConnectivityManager callbacks while monitoring is enabled.",
                        "Durations within a boot use monotonic elapsedRealtime clocks to remain immune to wall-clock adjustments or DST shifts.",
                        "Unmonitored periods (monitoring stopped, phone off, permission revoked, or network switched) are excluded from both uptime and downtime and NEVER reported as recovery.",
                        "Events distinguish local handset Wi-Fi/VPN drops from Android validation losses and do not claim definitive proof of an upstream ISP fault without router/modem/ONT logs."
                    )
                )
            )
        )
        return PdfReportGenerator.generateStandardPdfBytesFromBlueprint(blueprint)
    }

    private fun mergeIntervals(intervals: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals.sortedBy { it.first }
        val result = mutableListOf<Pair<Long, Long>>()
        var curStart = sorted[0].first
        var curEnd = sorted[0].second
        for (i in 1 until sorted.size) {
            val (s, e) = sorted[i]
            if (s <= curEnd) curEnd = max(curEnd, e)
            else {
                result += curStart to curEnd
                curStart = s
                curEnd = e
            }
        }
        result += curStart to curEnd
        return result
    }

    private fun intersectIntervalsDuration(
        spans: List<Pair<Long, Long>>,
        outages: List<Pair<Long, Long>>
    ): Long {
        var total = 0L
        for ((s1, e1) in spans) {
            for ((s2, e2) in outages) {
                val overlapStart = max(s1, s2)
                val overlapEnd = min(e1, e2)
                if (overlapEnd > overlapStart) total += (overlapEnd - overlapStart)
            }
        }
        return total
    }

    private fun computeLongestStableRun(
        spans: List<Pair<Long, Long>>,
        outages: List<Pair<Long, Long>>
    ): Long {
        if (spans.isEmpty()) return 0L
        var best = 0L
        for ((spanStart, spanEnd) in spans) {
            var cursor = spanStart
            for ((oStart, oEnd) in outages) {
                if (oEnd <= spanStart) continue
                if (oStart >= spanEnd) break
                val clippedStart = max(oStart, spanStart)
                val clippedEnd = min(oEnd, spanEnd)
                if (clippedStart > cursor) best = max(best, clippedStart - cursor)
                cursor = max(cursor, clippedEnd)
            }
            if (spanEnd > cursor) best = max(best, spanEnd - cursor)
        }
        return best
    }
}
