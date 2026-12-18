package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.WifiPerformanceEngine
import com.lanaudit.app.library.OfflineTroubleshootingLibrary
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.FaultClassification
import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.network.SignalDiagnosticsMath
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import com.lanaudit.app.ui.theme.LocalReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    uiState: LanAuditUiState,
    onStartLiveWifi: () -> Unit,
    onStopLiveWifi: () -> Unit,
    onStartTimedWifiSession: (Int) -> Unit,
    onStopTimedWifiSession: () -> Unit,
    onRunFaultFinder: (Boolean) -> Unit,
    onCancelFaultFinder: () -> Unit,
    onRunGatewayLatency: () -> Unit,
    onCancelGatewayLatency: () -> Unit,
    onRecordRoomSample: (String, String) -> Unit,
    onDeleteRoomSample: (String) -> Unit,
    onRunOnlineCheck: (String) -> Unit,
    onOpenDevice: (DeviceInfo) -> Unit,
    onOpenWifiHeatmap: () -> Unit,
    onOpenVpnCentre: () -> Unit,
    onOpenHelpArticle: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSaveIncidentFromFault: (String) -> Unit = {},
    onOpenIncidentRecorder: () -> Unit = {},
    onBeforeExternalLaunch: () -> Unit = {},
    initialSubTab: Int = 0,
    onSearchMakers: (List<String>) -> Unit = {}
) {
    var selectedSubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }

    DisposableEffect(selectedSubTab) {
        if (selectedSubTab == 1) onStartLiveWifi() else onStopLiveWifi()
        onDispose { onStopLiveWifi() }
    }

    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            listOf("Faults", "Wi-Fi Lab", "Privacy", "Map").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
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

        when (selectedSubTab) {
            0 -> FaultFinderTab(
                uiState = uiState,
                onRunFaultFinder = onRunFaultFinder,
                onCancelFaultFinder = onCancelFaultFinder,
                onOpenHelpArticle = onOpenHelpArticle,
                onSaveIncidentFromFault = onSaveIncidentFromFault,
                onOpenIncidentRecorder = onOpenIncidentRecorder
            )
            1 -> WifiDiagnosticsTab(
                hasLocationPermission = hasLocationPermission,
                onRequestLocationPermission = onRequestLocationPermission,
                uiState = uiState,
                onStartTimedWifiSession = onStartTimedWifiSession,
                onStopTimedWifiSession = onStopTimedWifiSession,
                onRunGatewayLatency = onRunGatewayLatency,
                onCancelGatewayLatency = onCancelGatewayLatency,
                onRecordRoomSample = onRecordRoomSample,
                onDeleteRoomSample = onDeleteRoomSample,
                onOpenWifiHeatmap = onOpenWifiHeatmap,
                onBeforeExternalLaunch = onBeforeExternalLaunch,
                onSearchMakers = onSearchMakers
            )
            2 -> PrivacyDnsTab(
                uiState = uiState,
                onRunOnlineCheck = onRunOnlineCheck,
                onOpenVpnCentre = onOpenVpnCentre
            )
            3 -> NetworkMapView(
                uiState = uiState,
                onOpenDevice = onOpenDevice
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FaultFinderTab(
    uiState: LanAuditUiState,
    onRunFaultFinder: (Boolean) -> Unit,
    onCancelFaultFinder: () -> Unit,
    onOpenHelpArticle: (String) -> Unit,
    onSaveIncidentFromFault: (String) -> Unit,
    onOpenIncidentRecorder: () -> Unit
) {
    var includeOnline by remember { mutableStateOf(false) }
    var showOnlineDisclosure by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "ff_ctrl") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.45f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Automated Internet Fault Finder", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    }
                    Text(
                        text = "Runs a structured 4-phase assessment (Device -> Local Gateway -> DNS & VPN -> Optional Internet) without modifying any Android, router, or VPN settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    val externalAllowed = uiState.privacySettings.onlineDiagnosticsEnabled &&
                        !uiState.privacySettings.masterBlockAllExternalChecks
                    if (externalAllowed) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Include Phase D internet reachability check", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
                            Switch(checked = includeOnline, onCheckedChange = { includeOnline = it })
                        }
                    } else {
                        Text(
                            text = if (uiState.privacySettings.masterBlockAllExternalChecks) {
                                "Master External Diagnostics Kill-Switch is active. Phases A–C run 100% locally."
                            } else {
                                "Phase D optional internet checks are off by default (enable in Settings if desired). Phases A–C run 100% locally."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextMuted
                        )
                    }
                    if (uiState.isRunningFaultFinder) {
                        val reducedMotion = LocalReducedMotion.current
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!reducedMotion) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AuditColors.Cyan)
                            }
                            Text("Running structured connection diagnosis...", style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = onCancelFaultFinder) { Text("Stop", color = AuditColors.Coral) }
                        }
                    } else {
                        Button(
                            onClick = {
                                if (includeOnline && uiState.privacySettings.onlineDiagnosticsEnabled) {
                                    showOnlineDisclosure = true
                                } else {
                                    onRunFaultFinder(false)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (uiState.latestFaultReport == null) "DIAGNOSE MY CONNECTION" else "RETEST MY CONNECTION")
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onOpenIncidentRecorder,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Incident Recorder (${uiState.incidentRecords.size} saved)")
                        }
                    }
                }
            }
        }

        uiState.latestFaultReport?.let { rep ->
            val okState = rep.classification == FaultClassification.OPERATING_NORMALLY
            item(key = "ff_result") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, if (okState) AuditColors.Emerald.copy(alpha = 0.5f) else AuditColors.Amber.copy(alpha = 0.6f))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(rep.classification.displayLabel, style = MaterialTheme.typography.titleMedium, color = if (okState) AuditColors.Emerald else AuditColors.Amber, modifier = Modifier.weight(1f))
                            StatusPill("${rep.confidence.displayLabel} Confidence", AuditColors.Cyan, AuditColors.SurfaceElevated)
                        }
                        Text("Assessed ${fmt.format(Date(rep.timestampEpochMs))}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                        Text("Most Likely Explanation", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        Text(rep.mostLikelyExplanation, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)

                        if (rep.alternativeExplanations.isNotEmpty()) {
                            Text("Alternative Explanations", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                            rep.alternativeExplanations.forEach { alt ->
                                Text("• $alt", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }

                        Text("Recommended Corrective Actions", style = MaterialTheme.typography.labelMedium, color = AuditColors.Emerald)
                        rep.recommendedActions.forEachIndexed { idx, act ->
                            Text("${idx + 1}. $act", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        }

                        if (rep.relatedArticleIds.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Related Offline Troubleshooting Guides", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rep.relatedArticleIds.forEach { artId ->
                                    val art = OfflineTroubleshootingLibrary.findById(artId)
                                    if (art != null) {
                                        OutlinedButton(onClick = { onOpenHelpArticle(art.id) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                            Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(art.title, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onSaveIncidentFromFault(rep.classification.displayLabel) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (uiState.privacySettings.incidentRecorderEnabled) "Save Encrypted Incident Snapshot" else "Enable Incident Recorder & Save")
                        }
                    }
                }
            }

            item(key = "ff_obs") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Recorded Observations (${rep.observations.size})", style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
                        rep.observations.forEach { obs ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                val icon = when (obs.ok) {
                                    true -> Icons.Rounded.CheckCircle
                                    false -> Icons.Rounded.ErrorOutline
                                    null -> Icons.Rounded.Dns
                                }
                                val tint = when (obs.ok) {
                                    true -> AuditColors.Emerald
                                    false -> AuditColors.Amber
                                    null -> AuditColors.TextMuted
                                }
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${obs.phase} • ${obs.label}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                    Text(obs.value, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOnlineDisclosure) {
        AlertDialog(
            onDismissRequest = { showOnlineDisclosure = false },
            containerColor = AuditColors.Surface,
            title = { Text("Confirm Phase D Optional Internet Check", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    "Will contact https://connectivitycheck.gstatic.com/generate_204 and query example.com via your active DNS resolver. Never sends SSID, MAC addresses, or device inventory.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showOnlineDisclosure = false; onRunFaultFinder(true) }) {
                    Text("Run With Phase D", color = AuditColors.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOnlineDisclosure = false; onRunFaultFinder(false) }) {
                    Text("Run Offline Only")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WifiDiagnosticsTab(
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    uiState: LanAuditUiState,
    onStartTimedWifiSession: (Int) -> Unit,
    onStopTimedWifiSession: () -> Unit,
    onRunGatewayLatency: () -> Unit,
    onCancelGatewayLatency: () -> Unit,
    onRecordRoomSample: (String, String) -> Unit,
    onDeleteRoomSample: (String) -> Unit,
    onOpenWifiHeatmap: () -> Unit,
    onBeforeExternalLaunch: () -> Unit = {},
    onSearchMakers: (List<String>) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val locationToggleOn = remember(hasLocationPermission, uiState.network.wifiSsid) {
        com.lanaudit.app.network.NetworkInfoProvider.isSystemLocationEnabled(context)
    }
    val w = uiState.wifiLiveMetrics
    var selectedPeriod by remember { mutableStateOf(GraphPeriod.FIVE_MIN) }
    var surveyName by remember { mutableStateOf("Home Signal Survey") }
    var roomName by remember { mutableStateOf("") }

    val periodSummary = remember(uiState.wifiSamples, selectedPeriod) {
        WifiPerformanceEngine.summariseForPeriod(uiState.wifiSamples, selectedPeriod)
    }
    val chartSamples = remember(periodSummary.samples, uiState.liveRssiSamples, selectedPeriod) {
        if (periodSummary.samples.size >= 2) {
            WifiPerformanceEngine.downsampleForChart(periodSummary.samples, 60).map { it.rssiDbm }
        } else {
            uiState.liveRssiSamples
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "nearby_wifi") {
            NearbyWifiCard(hasLocationPermission, uiState.network.wifiBssid, onRequestLocationPermission, onBeforeExternalLaunch,
                uiState.makerRevision, onSearchMakers)
        }
        // Wi-Fi Performance Lab Card
        item(key = "wifi_live") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Wi-Fi Performance Lab", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                        }
                        StatusPill(
                            text = w.rssiDbm?.let { "$it dBm • ${w.signalQualityLabel}" } ?: "Unavailable",
                            fg = when {
                                (w.rssiDbm ?: -100) >= -65 -> AuditColors.Emerald
                                (w.rssiDbm ?: -100) >= -75 -> AuditColors.Amber
                                else -> AuditColors.Coral
                            },
                            bg = AuditColors.SurfaceElevated
                        )
                    }

                    // 8 selectable graph periods (1m..12m)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        GraphPeriod.entries.forEach { p ->
                            FilterChip(
                                selected = selectedPeriod == p,
                                onClick = { selectedPeriod = p },
                                label = { Text(p.displayLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    RssiLineChart(samples = chartSamples, modifier = Modifier.fillMaxWidth().height(115.dp))

                    Text(
                        text = "${periodSummary.stabilityLabel} • ${periodSummary.coverageNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )

                    // Controlled Timed Diagnostic Session
                    if (uiState.wifiSessionActive) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AuditColors.Emerald)
                            Text("Recording timed Wi-Fi session (${uiState.wifiSessionRemainingSec}s left)...", style = MaterialTheme.typography.bodySmall, color = AuditColors.Emerald, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = onStopTimedWifiSession) { Text("Stop", color = AuditColors.Coral) }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { onStartTimedWifiSession(30) }, enabled = w.isConnected, modifier = Modifier.weight(1f)) { Text("30s Log", maxLines = 1) }
                            OutlinedButton(onClick = { onStartTimedWifiSession(60) }, enabled = w.isConnected, modifier = Modifier.weight(1f)) { Text("60s Log", maxLines = 1) }
                            OutlinedButton(onClick = { onStartTimedWifiSession(180) }, enabled = w.isConnected, modifier = Modifier.weight(1f)) { Text("3m Log", maxLines = 1) }
                        }
                    }

                    val ssidFallback = when {
                        !hasLocationPermission -> "Unavailable (location permission)"
                        !locationToggleOn -> "Unavailable (enable Location switch)"
                        else -> "Not supplied by Android"
                    }
                    DiagRow("SSID / BSSID", "${w.ssid ?: ssidFallback}  •  ${w.bssid ?: "N/A"}")
                    DiagRow("Band / Channel", "${w.bandLabel} • Ch ${w.channel ?: "?"} (${w.frequencyMhz ?: 0} MHz)${w.channelWidthMhz?.let { " • ${it} MHz width" } ?: ""}")
                    DiagRow("Wi-Fi Generation", w.wifiStandardLabel)
                    DiagRow("Security Type", w.securityLabel ?: "Unavailable")
                    DiagRow("Negotiated Link Speed", w.linkSpeedMbps?.let { "$it Mbps (Rx ${w.rxLinkSpeedMbps ?: "-"} / Tx ${w.txLinkSpeedMbps ?: "-"} Mbps)" } ?: "Unavailable")
                    Text(
                        text = "Note: Negotiated Wi-Fi link speed reflects local wireless PHY rate, not internet download speed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextMuted
                    )
                    DiagRow("IP / Gateway / Subnet", "${w.localIp ?: "N/A"} • GW ${w.gatewayIp ?: "N/A"} • ${w.subnetCidr ?: "N/A"}")
                    DiagRow("DNS Servers", w.dnsServers.joinToString(", ").ifBlank { "Unavailable" })
                    w.nearbyChannelCongestionNote?.let {
                        Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.SurfaceElevated) {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, modifier = Modifier.padding(8.dp))
                        }
                    }
                    if (uiState.roamingEvents.isNotEmpty()) {
                        Text("Recent Roaming Events (${uiState.roamingEvents.size}): last -> ${uiState.roamingEvents.first().toBssid ?: "?"} (Ch ${uiState.roamingEvents.first().toChannel ?: "?"})", style = MaterialTheme.typography.labelSmall, color = AuditColors.Purple)
                    }
                }
            }
        }

        // Local Gateway Latency, Jitter & Packet Loss Diagnostic
        item(key = "gw_latency") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NetworkPing, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Local Gateway Latency & Jitter", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    }
                    Text(
                        text = "Runs 8 rate-limited probes (250 ms spacing) strictly against your current local gateway (${w.gatewayIp ?: "none"}). Non-disruptive and cancellable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )

                    if (uiState.isMeasuringLatency) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AuditColors.Cyan)
                            Text(uiState.latencyProgressText, style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = onCancelGatewayLatency) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = AuditColors.Coral, modifier = Modifier.size(16.dp))
                                Text("Cancel", color = AuditColors.Coral)
                            }
                        }
                    } else {
                        Button(
                            onClick = onRunGatewayLatency,
                            enabled = !w.gatewayIp.isNullOrBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Test Local Gateway Latency") }
                    }

                    uiState.latestLatency?.let { res ->
                        Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                DiagRow("Gateway", res.gatewayIp)
                                DiagRow("Replies", "${res.receivedCount} / ${res.sentCount} (${res.packetLossPercent}% loss)")
                                DiagRow("Min / Avg / Max", "${res.minMs ?: "-"} / ${res.avgMs ?: "-"} / ${res.maxMs ?: "-"} ms")
                                DiagRow("Jitter (mean delta)", res.jitterMs?.let { "$it ms" } ?: "Insufficient replies")
                                Text(res.methodNote, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                            }
                        }
                    }
                }
            }
        }

        // Room Survey + Link to Full Interactive Floor-Plan Heatmap
        item(key = "room_survey_form") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, tint = AuditColors.Purple, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Room-by-Room Survey", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                        }
                        OutlinedButton(onClick = onOpenWifiHeatmap) {
                            Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Heatmap")
                        }
                    }
                    OutlinedTextField(value = surveyName, onValueChange = { surveyName = it }, label = { Text("Survey Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = roomName, onValueChange = { roomName = it }, label = { Text("Room (e.g. Living Room, Garden)") }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp))
                        Button(
                            onClick = { onRecordRoomSample(surveyName, roomName); roomName = "" },
                            enabled = !uiState.isRecordingSurvey && w.isConnected,
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Purple, contentColor = Color(0xFF170B33)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (uiState.isRecordingSurvey) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Sample")
                        }
                    }
                }
            }
        }

        val sortedSurveys = uiState.signalSurveys.sortedByDescending { it.avgRssiDbm }
        items(sortedSurveys, key = { it.id }) { s ->
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.roomName, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                        Text("${s.surveyName} • Ch ${s.channel ?: "?"} • Range ${s.minRssiDbm} to ${s.maxRssiDbm} dBm", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                    }
                    StatusPill(
                        text = "${s.avgRssiDbm} dBm",
                        fg = when { s.avgRssiDbm >= -60 -> AuditColors.Emerald; s.avgRssiDbm >= -72 -> AuditColors.Amber; else -> AuditColors.Coral },
                        bg = AuditColors.SurfaceElevated
                    )
                    IconButton(onClick = { onDeleteRoomSample(s.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete room sample", tint = AuditColors.TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun PrivacyDnsTab(
    uiState: LanAuditUiState,
    onRunOnlineCheck: (String) -> Unit,
    onOpenVpnCentre: () -> Unit
) {
    val net = uiState.network
    val baseline = uiState.connectedProfile?.baseline
    var pendingDisclosureCheck by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "vpn_centre_cta") {
            Button(
                onClick = onOpenVpnCentre,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Purple, contentColor = Color(0xFF170B33)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open VPN Privacy Centre")
            }
        }

        item(key = "dns_local") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("DNS, VPN & Network Transport", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    }

                    DiagRow("Current DNS Servers", net.dnsServers.joinToString(", ").ifBlank { "Unavailable" })
                    DiagRow("Android Private DNS", net.privateDnsMode)
                    net.privateDnsHost?.let { DiagRow("Private DNS Host", it) }
                    DiagRow("Device-Level VPN", if (net.vpnActive) "Active (Android VPN transport observed)" else "Not detected on Android device")
                    Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.SurfaceElevated) {
                        Text(
                            text = "Device VPN vs Router VPN: Android only exposes VPN interfaces running on this handset. A router-level VPN (e.g. a WireGuard travel router) protects traffic upstream without showing a device VPN transport here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    DiagRow("IPv4 / IPv6", "IPv4: ${if (net.ipv4Available) net.localIp ?: "Yes" else "No"} • IPv6: ${if (net.ipv6Available) "${net.ipv6Addresses.size} addr" else "None"}")
                    DiagRow("Validation / Captive Portal", "${if (net.isValidated) "Validated" else "Unvalidated"} • Captive portal: ${if (net.isCaptivePortal) "Detected" else "None"}")
                    DiagRow("Active Transport", net.transportLabel)

                    if (baseline != null) {
                        val baseDns = baseline.dnsServers.sorted().joinToString(", ").ifBlank { "None" }
                        val currDns = net.dnsServers.sorted().joinToString(", ").ifBlank { "None" }
                        val dnsChanged = baseline.dnsServers.isNotEmpty() && net.dnsServers.isNotEmpty() && baseDns != currDns
                        StatusPill(
                            text = if (dnsChanged) "DNS differs from '${uiState.connectedProfile?.name}' baseline" else "DNS matches trusted baseline",
                            fg = if (dnsChanged) AuditColors.Amber else AuditColors.Emerald,
                            bg = if (dnsChanged) AuditColors.AmberMuted else AuditColors.EmeraldMuted
                        )
                    }
                }
            }
        }

        item(key = "online_diag") {
            val enabled = uiState.privacySettings.onlineDiagnosticsEnabled
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                border = BorderStroke(1.dp, AuditColors.Border)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Public, contentDescription = null, tint = AuditColors.Purple, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Optional External Diagnostics", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    }
                    Text(
                        text = if (enabled) {
                            "Enabled by user. Each check asks for confirmation and discloses the destination first."
                        } else {
                            "Disabled by default for strict offline privacy. Enable 'Optional Online Diagnostics' in Settings -> Privacy to use these checks."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { pendingDisclosureCheck = "public_ip" }, enabled = enabled && !uiState.isRunningOnlineCheck, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) { Text("Public IP", maxLines = 1) }
                        OutlinedButton(onClick = { pendingDisclosureCheck = "connectivity" }, enabled = enabled && !uiState.isRunningOnlineCheck, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) { Text("Internet", maxLines = 1) }
                        OutlinedButton(onClick = { pendingDisclosureCheck = "dns" }, enabled = enabled && !uiState.isRunningOnlineCheck, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) { Text("DNS Test", maxLines = 1) }
                    }

                    if (uiState.isRunningOnlineCheck) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Running user-initiated check...", style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan)
                        }
                    }

                    uiState.onlineDiagnosticResult?.let { res ->
                        Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(res.checkName, style = MaterialTheme.typography.titleSmall, color = if (res.success) AuditColors.Emerald else AuditColors.Amber)
                                Text("Endpoint: ${res.serviceContacted}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text(res.summary, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                Text(res.caveats, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    pendingDisclosureCheck?.let { checkKind ->
        val (title, endpoint, disclosed, purpose, limits) = when (checkKind) {
            "public_ip" -> listOf(
                "Confirm Public IP Check",
                "https://api.ipify.org?format=text",
                "Your outbound public IP address and minimal HTTP User-Agent only.",
                "Shows your external egress IP (useful to verify device or router VPN egress).",
                "Does not prove absence of DNS leaks."
            )
            "connectivity" -> listOf(
                "Confirm Internet Connectivity Check",
                "https://connectivitycheck.gstatic.com/generate_204",
                "Standard HTTPS request from your public IP (zero app data sent).",
                "Confirms outbound HTTPS reaches the internet without captive-portal interception.",
                "Does not measure broadband speed."
            )
            else -> listOf(
                "Confirm DNS Resolution Diagnostic",
                "Your active DNS / Private DNS resolver (resolving example.com)",
                "A single standard DNS lookup for example.com.",
                "Verifies working DNS resolution.",
                "Cannot definitively confirm upstream router DNS redirection."
            )
        }
        AlertDialog(
            onDismissRequest = { pendingDisclosureCheck = null },
            containerColor = AuditColors.Surface,
            title = { Text(title, color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Service Contacted: $endpoint", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                    Text("Information Disclosed: $disclosed", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                    Text("Why Needed: $purpose", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    Text("Limitations: $limits", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                }
            },
            confirmButton = {
                Button(
                    onClick = { onRunOnlineCheck(checkKind); pendingDisclosureCheck = null },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                ) { Text("Proceed") }
            },
            dismissButton = { TextButton(onClick = { pendingDisclosureCheck = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RssiLineChart(samples: List<Int>, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(10.dp), color = AuditColors.Background) {
        if (samples.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Waiting for real Wi-Fi signal readings...", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val minDbm = -95f
                val maxDbm = -35f
                for (ref in listOf(-50f, -70f, -85f)) {
                    val y = size.height * (1f - ((ref - minDbm) / (maxDbm - minDbm)).coerceIn(0f, 1f))
                    drawLine(AuditColors.Border.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                if (samples.size == 1) {
                    val norm = ((samples[0].toFloat() - minDbm) / (maxDbm - minDbm)).coerceIn(0f, 1f)
                    val y = size.height * (1f - norm)
                    drawCircle(AuditColors.Cyan.copy(alpha = 0.25f), radius = 14f, center = Offset(size.width / 2f, y))
                    drawCircle(AuditColors.Cyan, radius = 6f, center = Offset(size.width / 2f, y))
                } else {
                    val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
                    val path = Path()
                    samples.forEachIndexed { idx, rssi ->
                        val x = idx * stepX
                        val norm = ((rssi.toFloat() - minDbm) / (maxDbm - minDbm)).coerceIn(0f, 1f)
                        val y = size.height * (1f - norm)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = AuditColors.Cyan, style = Stroke(width = 3f))
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary)
    }
}
