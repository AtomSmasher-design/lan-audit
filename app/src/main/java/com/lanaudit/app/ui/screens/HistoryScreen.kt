package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.MultiComparisonEngine
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.export.AnalyticsChartPoint
import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.ui.AnalyticsExportRequest
import com.lanaudit.app.ui.ExportKind
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(
    uiState: LanAuditUiState,
    modifier: Modifier = Modifier,
    initialSubTab: Int = 0,
    onLoadSnapshot: (ScanHistoryEntry) -> Unit,
    onExportSnapshot: (ScanHistoryEntry) -> Unit,
    onCompareTwoAudits: (String, String) -> Unit,
    onDeleteSnapshot: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRequestExport: (ExportKind) -> Unit,
    onPrepareAnalyticsExport: (AnalyticsExportRequest, ExportKind) -> Unit,
    onMarkNotificationReviewed: (String) -> Unit,
    onDismissNotification: (String) -> Unit,
    onSnoozeNotifications: (Int) -> Unit,
    onClearNotifications: () -> Unit
) {
    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }

    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            listOf("Audits", "Outages", "Analytics", "Events").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = AuditColors.CyanMuted,
                        activeContentColor = AuditColors.Cyan,
                        inactiveContainerColor = AuditColors.Surface,
                        inactiveContentColor = AuditColors.TextSecondary
                    )
                ) {
                    Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        when (subTab) {
            0 -> AuditsListTab(
                history = uiState.history,
                onLoadSnapshot = onLoadSnapshot,
                onExportSnapshot = onExportSnapshot,
                onCompareTwoAudits = onCompareTwoAudits,
                onDeleteSnapshot = onDeleteSnapshot,
                onClearHistory = onClearHistory
            )
            1 -> OutageRecorderTab(
                uiState = uiState,
                onRequestExport = onRequestExport
            )
            2 -> HistoricalAnalyticsTab(
                uiState = uiState,
                onPrepareAnalyticsExport = onPrepareAnalyticsExport
            )
            3 -> EventsAndInboxTab(
                uiState = uiState,
                onMarkReviewed = onMarkNotificationReviewed,
                onDismiss = onDismissNotification,
                onSnooze = onSnoozeNotifications,
                onClearNotifications = onClearNotifications
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuditsListTab(
    history: List<ScanHistoryEntry>,
    onLoadSnapshot: (ScanHistoryEntry) -> Unit,
    onExportSnapshot: (ScanHistoryEntry) -> Unit,
    onCompareTwoAudits: (String, String) -> Unit,
    onDeleteSnapshot: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.UK) }
    var selectedForCompare by remember { mutableStateOf(listOf<String>()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (history.isEmpty()) {
            item(key = "empty_history") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = AuditColors.TextMuted, modifier = Modifier.size(38.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("No Local Audit History Yet", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text("Completed audits are stored locally in encrypted app storage so you can compare snapshots and track trends over time.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                }
            }
        } else {
            item(key = "history_actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    if (selectedForCompare.size == 2) {
                        Button(
                            onClick = { onCompareTwoAudits(selectedForCompare[0], selectedForCompare[1]) },
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Compare 2 Audits")
                        }
                    } else {
                        Text("Tick any 2 audits to compare (${selectedForCompare.size}/2)", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                    TextButton(onClick = onClearHistory) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = AuditColors.Coral, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear All", color = AuditColors.Coral)
                    }
                }
            }

            items(items = history, key = { it.id }) { entry ->
                val isSelected = entry.id in selectedForCompare
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, if (isSelected) AuditColors.Cyan else AuditColors.Border)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    selectedForCompare = if (checked) (selectedForCompare + entry.id).takeLast(2) else selectedForCompare - entry.id
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(formatter.format(Date(entry.timestampEpochMs)), style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(
                                    text = listOfNotNull(entry.networkProfileName ?: entry.wifiSsid, entry.subnetCidr).joinToString("  •  "),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = AuditColors.Cyan
                                )
                            }
                            IconButton(onClick = { onDeleteSnapshot(entry.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete audit", tint = AuditColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill("${entry.deviceCount} devices", AuditColors.TextPrimary, AuditColors.SurfaceElevated)
                            StatusPill("${entry.trustedCount} trusted", AuditColors.Emerald, AuditColors.EmeraldMuted)
                            if (entry.unknownCount > 0) StatusPill("${entry.unknownCount} unknown", AuditColors.Amber, AuditColors.AmberMuted)
                            entry.securityScore?.let { StatusPill("Score $it/100 (${entry.coveragePercent ?: 0}%)", AuditColors.Cyan, AuditColors.CyanMuted) }
                            if (entry.isDeepScan) StatusPill("Deep Scan", AuditColors.Purple, AuditColors.PurpleMuted)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onLoadSnapshot(entry) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.CyanMuted, contentColor = AuditColors.Cyan),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Load")
                            }
                            OutlinedButton(onClick = { onExportSnapshot(entry) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Summary")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutageRecorderTab(
    uiState: LanAuditUiState,
    onRequestExport: (ExportKind) -> Unit
) {
    val s = uiState.outageSummary
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.UK) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "out_summary") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Internet Outage & Reliability Recorder", style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
                        StatusPill(
                            text = s.reliabilityPercent?.let { "$it%" } ?: "Unmonitored",
                            fg = if ((s.reliabilityPercent ?: 100.0) >= 99.0) AuditColors.Emerald else AuditColors.Amber,
                            bg = AuditColors.SurfaceElevated
                        )
                    }
                    Text("Unmonitored periods (monitoring off, phone switched off, app stopped) are strictly excluded from availability percentages.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    MetricRow("Interruptions (24h / 7d / 30d)", "${s.dailyCount} / ${s.weeklyCount} / ${s.monthlyCount}")
                    MetricRow("Total Monitored Time", OutageAnalyticsEngine.formatDurationHuman(s.totalMonitoredMs))
                    MetricRow("Confirmed Observed Downtime", OutageAnalyticsEngine.formatDurationHuman(s.totalObservedDowntimeMs))
                    MetricRow("Unmonitored / Unknown (Excluded)", OutageAnalyticsEngine.formatDurationHuman(s.totalUnknownOrUnmonitoredMs))
                    MetricRow("Observation Coverage", s.observationCoveragePercent?.let { "$it% (${s.sampleCount} events)" } ?: "N/A")
                    MetricRow("Longest Interruption", OutageAnalyticsEngine.formatDurationHuman(s.longestInterruptionMs))
                    MetricRow("Average Interruption", OutageAnalyticsEngine.formatDurationHuman(s.averageInterruptionMs))
                    MetricRow("Longest Stable Period", OutageAnalyticsEngine.formatDurationHuman(s.longestStableRunMs))
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onRequestExport(ExportKind.ISP_RELIABILITY_PDF) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("ISP PDF Report", maxLines = 1) }
                        OutlinedButton(onClick = { onRequestExport(ExportKind.ISP_RELIABILITY_CSV) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                            Text("Export CSV", maxLines = 1)
                        }
                    }
                }
            }
        }

        if (uiState.outageEvents.isEmpty()) {
            item(key = "out_empty") {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                    Text(
                        text = "No connection interruptions recorded yet. Enable Passive Network Monitoring in Settings -> Monitoring to log Wi-Fi drops, VPN drops, and Android validation losses automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(uiState.outageEvents, key = { it.id }) { ev ->
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ev.category.displayLabel, style = MaterialTheme.typography.titleSmall, color = AuditColors.Amber)
                            Text(OutageAnalyticsEngine.formatDurationHuman(ev.durationMs()), style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        }
                        Text("Started: ${fmt.format(Date(ev.startedAtEpochMs))}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                        if (ev.isRecoveryConfirmed) {
                            (ev.confirmedRecoveredAtEpochMs ?: ev.restoredAtEpochMs)?.let {
                                Text("Confirmed recovery: ${fmt.format(Date(it))}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Emerald)
                            }
                        } else {
                            val endStr = (ev.monitoringEndedAtEpochMs ?: ev.lastObservedAtEpochMs)?.let { fmt.format(Date(it)) } ?: "Ongoing"
                            Text("${ev.outcome.displayLabel} ($endStr)", style = MaterialTheme.typography.labelSmall, color = AuditColors.Amber)
                        }
                        Text(
                            text = "Wi-Fi: ${if (ev.wifiConnectedAtStart) "Connected" else "Lost"} • VPN: ${if (ev.vpnActiveAtStart) "Active" else "Off"} • Signal: ${ev.rssiDbmAtStart?.let { "$it dBm" } ?: "N/A"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

private enum class AnalyticsMetricSeries(val label: String, val unit: String) {
    SECURITY_SCORE("Security Score", "pts"),
    COVERAGE("Assessment Coverage", "%"),
    DEVICES_TOTAL("Observed Devices", "dev"),
    DEVICES_TRUSTED("Trusted Devices", "dev"),
    DEVICES_UNKNOWN("Unknown Devices", "dev"),
    WIFI_RSSI("Wi-Fi Signal", "dBm"),
    GATEWAY_LATENCY("Gateway Latency", "ms"),
    PACKET_LOSS("Packet Loss", "%"),
    JITTER("Gateway Jitter", "ms"),
    BROADBAND_SPEED("Measured Download", "Mbps")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoricalAnalyticsTab(
    uiState: LanAuditUiState,
    onPrepareAnalyticsExport: (AnalyticsExportRequest, ExportKind) -> Unit
) {
    var metric by remember { mutableStateOf(AnalyticsMetricSeries.SECURITY_SCORE) }
    var period by remember { mutableStateOf(GraphPeriod.THIRTY_DAYS) }
    var zoomFraction by remember { mutableFloatStateOf(1f) }
    var inspectedIndex by remember { mutableStateOf<Int?>(null) }
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.UK) }

    val now = remember { System.currentTimeMillis() }
    val cutoff = now - period.windowMs

    val allPoints: List<AnalyticsChartPoint> = remember(uiState, metric, period) {
        val raw = when (metric) {
            AnalyticsMetricSeries.SECURITY_SCORE -> uiState.history.mapNotNull { h -> h.securityScore?.let { AnalyticsChartPoint(h.timestampEpochMs, it.toDouble(), h.networkProfileName ?: "") } }
            AnalyticsMetricSeries.COVERAGE -> uiState.history.mapNotNull { h -> h.coveragePercent?.let { AnalyticsChartPoint(h.timestampEpochMs, it.toDouble()) } }
            AnalyticsMetricSeries.DEVICES_TOTAL -> uiState.history.map { AnalyticsChartPoint(it.timestampEpochMs, it.deviceCount.toDouble()) }
            AnalyticsMetricSeries.DEVICES_TRUSTED -> uiState.history.map { AnalyticsChartPoint(it.timestampEpochMs, it.trustedCount.toDouble()) }
            AnalyticsMetricSeries.DEVICES_UNKNOWN -> uiState.history.map { AnalyticsChartPoint(it.timestampEpochMs, it.unknownCount.toDouble()) }
            AnalyticsMetricSeries.WIFI_RSSI -> uiState.wifiSamples.map { AnalyticsChartPoint(it.timestampEpochMs, it.rssiDbm.toDouble()) }
            AnalyticsMetricSeries.GATEWAY_LATENCY -> uiState.latencyHistory.mapNotNull { l -> l.avgMs?.let { AnalyticsChartPoint(l.measuredAtEpochMs, it) } }
            AnalyticsMetricSeries.PACKET_LOSS -> uiState.latencyHistory.map { AnalyticsChartPoint(it.measuredAtEpochMs, it.packetLossPercent) }
            AnalyticsMetricSeries.JITTER -> uiState.latencyHistory.mapNotNull { l -> l.jitterMs?.let { AnalyticsChartPoint(l.measuredAtEpochMs, it) } }
            AnalyticsMetricSeries.BROADBAND_SPEED -> uiState.broadbandAccount.speedSamples.map { AnalyticsChartPoint(it.recordedAtEpochMs, it.downloadMbps, it.sourceNote) }
        }
        raw.filter { it.timestampEpochMs >= cutoff }.sortedBy { it.timestampEpochMs }
    }

    val visiblePoints = remember(allPoints, zoomFraction) {
        if (allPoints.size <= 2) allPoints
        else {
            val count = (allPoints.size * zoomFraction).roundToInt().coerceIn(2, allPoints.size)
            allPoints.takeLast(count)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "an_pick") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Local Historical Analytics (Real Recorded Data Only)", style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AnalyticsMetricSeries.entries.forEach { m ->
                            FilterChip(
                                selected = metric == m,
                                onClick = { metric = m; inspectedIndex = null },
                                label = { Text(m.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            GraphPeriod.ONE_HOUR,
                            GraphPeriod.TWENTY_FOUR_HOURS,
                            GraphPeriod.SEVEN_DAYS,
                            GraphPeriod.THIRTY_DAYS,
                            GraphPeriod.NINETY_DAYS,
                            GraphPeriod.SIX_MONTHS,
                            GraphPeriod.TWELVE_MONTHS
                        ).forEach { p ->
                            FilterChip(selected = period == p, onClick = { period = p; inspectedIndex = null }, label = { Text(p.displayLabel) })
                        }
                    }
                }
            }
        }

        item(key = "an_prev_period") {
            val deltas = remember(uiState.wifiSamples, uiState.history, period) {
                MultiComparisonEngine.computePreviousPeriodDeltas(
                    wifiSamples = uiState.wifiSamples,
                    scanHistory = uiState.history,
                    windowMs = period.windowMs
                )
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Previous-Period Comparison (${period.displayLabel} vs prior ${period.displayLabel})", style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
                    deltas.forEach { d ->
                        val cur = d.currentPeriodAvg?.let { "$it ${d.unit} (n=${d.currentSampleCount})" } ?: "No samples"
                        val prev = d.previousPeriodAvg?.let { "$it ${d.unit} (n=${d.previousSampleCount})" } ?: "No prior samples"
                        val deltaTxt = d.delta?.let { if (it >= 0) "+$it" else "$it" } ?: "N/A"
                        Text("${d.metricLabel}: $cur • Prior: $prev • Delta: $deltaTxt", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                }
            }
        }

        item(key = "an_chart") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${metric.label} (${metric.unit})", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                        Text("${visiblePoints.size} sample(s)", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                    }

                    if (visiblePoints.size < 2) {
                        Text(
                            text = "At least 2 recorded observations in the last ${period.displayLabel} are required to plot ${metric.label}. LAN Audit never plots simulated values.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                    } else {
                        val minV = visiblePoints.minOf { it.value }
                        val maxV = visiblePoints.maxOf { it.value }
                        val span = (maxV - minV).let { if (it < 0.01) 1.0 else it }

                        Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.Background) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .padding(12.dp)
                                    .pointerInput(visiblePoints) {
                                        detectTapGestures { offset ->
                                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            inspectedIndex = (frac * (visiblePoints.size - 1)).roundToInt().coerceIn(0, visiblePoints.lastIndex)
                                        }
                                    }
                            ) {
                                val stepX = size.width / (visiblePoints.size - 1).coerceAtLeast(1)
                                for (i in 0..3) {
                                    val y = size.height * i / 3f
                                    drawLine(AuditColors.Border.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                                }
                                val path = Path()
                                visiblePoints.forEachIndexed { idx, pt ->
                                    val x = idx * stepX
                                    val norm = ((pt.value - minV) / span).toFloat().coerceIn(0f, 1f)
                                    val y = size.height * (1f - norm)
                                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                }
                                drawPath(path, color = AuditColors.Cyan, style = Stroke(width = 3.5f))
                                visiblePoints.forEachIndexed { idx, pt ->
                                    val x = idx * stepX
                                    val norm = ((pt.value - minV) / span).toFloat().coerceIn(0f, 1f)
                                    val y = size.height * (1f - norm)
                                    val selected = inspectedIndex == idx
                                    drawCircle(
                                        color = if (selected) AuditColors.Amber else AuditColors.Emerald,
                                        radius = if (selected) 7f else 4f,
                                        center = Offset(x, y)
                                    )
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Min: ${"%.1f".format(minV)} ${metric.unit}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                            Text("Avg: ${"%.1f".format(visiblePoints.map { it.value }.average())} ${metric.unit}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                            Text("Max: ${"%.1f".format(maxV)} ${metric.unit}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Emerald)
                        }

                        inspectedIndex?.let { idx ->
                            visiblePoints.getOrNull(idx)?.let { pt ->
                                Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.SurfaceElevated) {
                                    Text(
                                        text = "Inspected sample: ${fmt.format(Date(pt.timestampEpochMs))} -> ${"%.2f".format(pt.value)} ${metric.unit} ${pt.label}".trim(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AuditColors.Amber,
                                        modifier = Modifier.fillMaxWidth().padding(8.dp)
                                    )
                                }
                            }
                        } ?: Text("Tap chart to inspect an individual recorded sample.", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)

                        Text("Zoom Window (${(zoomFraction * 100).roundToInt()}% of ${period.displayLabel} samples)", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                        Slider(value = zoomFraction, onValueChange = { zoomFraction = it; inspectedIndex = null }, valueRange = 0.25f..1f)

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onPrepareAnalyticsExport(
                                        AnalyticsExportRequest(metric.label, "Window: ${period.displayLabel} (${visiblePoints.size} samples)", metric.unit, visiblePoints),
                                        ExportKind.ANALYTICS_CHART_PNG
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Export PNG", maxLines = 1) }
                            OutlinedButton(
                                onClick = {
                                    onPrepareAnalyticsExport(
                                        AnalyticsExportRequest(metric.label, "Window: ${period.displayLabel}", metric.unit, visiblePoints),
                                        ExportKind.ANALYTICS_CSV
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Export CSV", maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventsAndInboxTab(
    uiState: LanAuditUiState,
    onMarkReviewed: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onSnooze: (Int) -> Unit,
    onClearNotifications: () -> Unit
) {
    var selectedType by remember { mutableStateOf<TimelineEventType?>(null) }
    var query by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.UK) }
    val activeAlerts = remember(uiState.notificationEvents) { uiState.notificationEvents.filterNot { it.dismissed } }

    val filteredTimeline = remember(uiState.timelineEvents, selectedType, query) {
        val q = query.trim().lowercase()
        uiState.timelineEvents.filter { ev ->
            val typeOk = selectedType == null || ev.type == selectedType
            val qOk = q.isEmpty() || ev.title.lowercase().contains(q) || ev.detail.lowercase().contains(q) || (ev.networkName?.lowercase()?.contains(q) == true)
            typeOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "inbox_hdr") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Local Alert Inbox (${activeAlerts.size})", style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
                        if (uiState.notificationEvents.isNotEmpty()) {
                            TextButton(onClick = onClearNotifications) { Text("Clear", color = AuditColors.Coral) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onSnooze(2) }, modifier = Modifier.weight(1f)) { Text("Snooze 2h", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { onSnooze(8) }, modifier = Modifier.weight(1f)) { Text("Snooze 8h", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { onSnooze(0) }, modifier = Modifier.weight(1f)) { Text("Unsnooze", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                    }
                    if (activeAlerts.isEmpty()) {
                        Text("No active notification events.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    }
                }
            }
        }

        items(activeAlerts.take(20), key = { "al_${it.id}" }) { item ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AuditColors.Surface,
                border = BorderStroke(1.dp, if (item.reviewed) AuditColors.Border else AuditColors.Amber.copy(alpha = 0.5f))
            ) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(item.category, AuditColors.Cyan, AuditColors.SurfaceElevated)
                            Text(fmt.format(Date(item.timestampEpochMs)), style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                        Text(item.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                    if (!item.reviewed) {
                        IconButton(onClick = { onMarkReviewed(item.id) }) {
                            Icon(Icons.Rounded.Check, contentDescription = "Mark reviewed", tint = AuditColors.Emerald)
                        }
                    }
                    IconButton(onClick = { onDismiss(item.id) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = AuditColors.TextMuted)
                    }
                }
            }
        }

        item(key = "tl_filter") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CHRONOLOGICAL AUDIT TIMELINE (${filteredTimeline.size})", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted) },
                    placeholder = { Text("Search timeline events...", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted) }
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = selectedType == null, onClick = { selectedType = null }, label = { Text("All") })
                    listOf(
                        TimelineEventType.AUDIT_COMPLETED,
                        TimelineEventType.NEW_DEVICE,
                        TimelineEventType.GATEWAY_CHANGED,
                        TimelineEventType.DNS_CHANGED,
                        TimelineEventType.MONITORING_ALERT
                    ).forEach { t ->
                        FilterChip(selected = selectedType == t, onClick = { selectedType = t }, label = { Text(t.displayLabel) })
                    }
                }
            }
        }

        items(filteredTimeline.take(100), key = { "tl_${it.id}" }) { ev ->
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatusPill(ev.type.displayLabel, AuditColors.Cyan, AuditColors.SurfaceElevated)
                        Text(fmt.format(Date(ev.timestampEpochMs)), style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                    }
                    Text(ev.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                    Text(ev.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditCompareScreen(
    auditA: ScanHistoryEntry?,
    auditB: ScanHistoryEntry?,
    onBack: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Compare Two Audits", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        if (auditA == null || auditB == null) {
            Column(Modifier.fillMaxSize().padding(innerPadding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("Select two saved audits from History to compare.", color = AuditColors.TextSecondary)
            }
            return@Scaffold
        }

        val (older, newer) = if (auditA.timestampEpochMs <= auditB.timestampEpochMs) auditA to auditB else auditB to auditA
        val olderKeys = older.devices.associateBy { it.mac?.uppercase() ?: it.ip }
        val newerKeys = newer.devices.associateBy { it.mac?.uppercase() ?: it.ip }
        val added = newerKeys.filterKeys { it !in olderKeys }.values.toList()
        val absent = olderKeys.filterKeys { it !in newerKeys }.values.toList()

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "cmp_hdr") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Older: ${fmt.format(Date(older.timestampEpochMs))} (${older.deviceCount} devices, Score ${older.securityScore ?: "-"})", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        Text("Newer: ${fmt.format(Date(newer.timestampEpochMs))} (${newer.deviceCount} devices, Score ${newer.securityScore ?: "-"})", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Text("Added: ${added.size} • Absent in newer: ${absent.size}", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                    }
                }
            }
            if (added.isNotEmpty()) {
                item(key = "cmp_added_hdr") { Text("NEWLY PRESENT IN NEWER AUDIT (${added.size})", style = MaterialTheme.typography.labelMedium, color = AuditColors.Amber) }
                items(added, key = { "add_${it.id}_${it.ip}" }) { d ->
                    Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                        Text("${d.displayName} • ${d.ip} • ${d.mac ?: "No MAC"}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.fillMaxWidth().padding(10.dp))
                    }
                }
            }
            if (absent.isNotEmpty()) {
                item(key = "cmp_absent_hdr") { Text("NOT PRESENT IN NEWER AUDIT (${absent.size})", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary) }
                items(absent, key = { "abs_${it.id}_${it.ip}" }) { d ->
                    Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                        Text("${d.displayName} • ${d.ip} • ${d.mac ?: "No MAC"}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, modifier = Modifier.fillMaxWidth().padding(10.dp))
                    }
                }
            }
        }
    }
}
