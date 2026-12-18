package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.BriefingPriority
import com.lanaudit.app.model.DashboardCardId
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.DeviceCard
import com.lanaudit.app.ui.components.GatewayCard
import com.lanaudit.app.ui.components.ShizukuCard
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: LanAuditUiState,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onStartScan: (Boolean) -> Unit,
    onCancelScan: () -> Unit,
    onDiagnoseConnection: () -> Unit,
    onOpenRouterDashboard: () -> Unit,
    onOpenSecurityScore: () -> Unit,
    onOpenBaselineComparison: () -> Unit,
    onSaveBaseline: (String) -> Unit,
    onOpenDevicesTab: () -> Unit,
    onOpenNetworkMap: () -> Unit,
    onOpenPrivacyCheck: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenOutages: () -> Unit,
    onOpenCustomiseDashboard: () -> Unit,
    onToggleCardCollapsed: (DashboardCardId) -> Unit,
    onDeviceClick: (DeviceInfo) -> Unit,
    onToggleFavorite: (DeviceInfo) -> Unit,
    onOpenRouterAdmin: (String) -> Unit,
    onTestMac: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onRefreshEnvironment: () -> Unit,
    onOpenImportDialog: () -> Unit,
    modifier: Modifier = Modifier,
    onBriefingDestination: (BriefingDestination) -> Unit = {}
) {
    var showSaveBaselineDialog by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.UK) }
    val prefs = uiState.dashboardPrefs
    val orderedCards = remember(prefs.cardOrder, prefs.disabledCards) {
        (prefs.cardOrder + DashboardCardId.entries).distinct().filterNot { it in prefs.disabledCards }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.storageWarning.isNullOrBlank()) {
            item(key = "storage_warning") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AuditColors.AmberMuted,
                    border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.5f))
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AuditColors.Amber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiState.storageWarning, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                    }
                }
            }
        }

            item(key = "last_backup_row") {
                val backupText = uiState.lastBackupVerifiedEpochMs?.let {
                    "Verified backup: ${dateFmt.format(Date(it))}"
                } ?: uiState.lastBackupWrittenEpochMs?.let {
                    "Backup written (unverified): ${dateFmt.format(Date(it))}"
                } ?: "No verified encrypted backup yet"
                val backupColor = if (uiState.lastBackupVerifiedEpochMs != null) AuditColors.Emerald else AuditColors.TextMuted
                Text(
                    text = backupText,
                    style = MaterialTheme.typography.labelSmall,
                    color = backupColor,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // v4.9.2 Situational Network Health Briefing + Quick Flagship Launchers
            uiState.networkBriefing?.let { briefing ->
                item(key = "v492_briefing") {
                    val accent = when {
                        briefing.actionCount > 0 -> AuditColors.Amber
                        briefing.watchCount > 0 -> AuditColors.Cyan
                        else -> AuditColors.Emerald
                    }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("SITUATIONAL BRIEFING", style = MaterialTheme.typography.labelSmall, color = accent)
                                    Text(briefing.headline, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    Text(briefing.subheadline, style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                                }
                                StatusPill(
                                    text = if (briefing.actionCount > 0) "${briefing.actionCount} Action" else "${briefing.watchCount} Watch",
                                    fg = accent,
                                    bg = AuditColors.SurfaceElevated
                                )
                            }
                            briefing.items.take(3).forEach { bItem ->
                                val itemTint = when (bItem.priority) {
                                    BriefingPriority.ACTION_REQUIRED -> AuditColors.Amber
                                    BriefingPriority.WATCH -> AuditColors.Cyan
                                    BriefingPriority.ALL_CLEAR -> AuditColors.Emerald
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth().clickable { onBriefingDestination(bItem.destination) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = AuditColors.SurfaceElevated
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(bItem.title, style = MaterialTheme.typography.bodyMedium, color = AuditColors.TextPrimary)
                                            Text(bItem.summary, style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary, maxLines = 2)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        StatusPill(bItem.metricBadge, itemTint, AuditColors.Surface)
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { onBriefingDestination(BriefingDestination.SUBNET_IPAM) }) {
                                    Text("Subnet IPAM")
                                }
                                OutlinedButton(onClick = { onBriefingDestination(BriefingDestination.PLAYBOOKS) }) {
                                    Text("Playbooks")
                                }
                                OutlinedButton(onClick = { onBriefingDestination(BriefingDestination.TRAVEL_READINESS) }) {
                                    Text("Travel Guard")
                                }
                            }
                        }
                    }
                }
            }

            orderedCards.forEach { cardId ->
            val collapsed = cardId in prefs.collapsedCards
            when (cardId) {
                DashboardCardId.CONNECTION_STATUS -> item(key = "card_conn") {
                    NetworkControlCard(
                        uiState = uiState,
                        hasLocationPermission = hasLocationPermission,
                        onRequestLocationPermission = onRequestLocationPermission,
                        onStartScan = onStartScan,
                        onCancelScan = onCancelScan,
                        onDiagnoseConnection = onDiagnoseConnection,
                        onOpenRouterDashboard = onOpenRouterDashboard,
                        onOpenPrivacyCheck = onOpenPrivacyCheck,
                        onOpenReports = onOpenReports,
                        lastAuditText = uiState.lastCompletedAuditEpochMs?.let { "Last audit: ${dateFmt.format(Date(it))}" }
                    )
                }

                DashboardCardId.SECURITY_SCORE -> uiState.securityAssessment?.let { assessment ->
                    item(key = "card_score") {
                        CollapsibleDashboardCard(
                            title = "Security Assessment",
                            trailingBadge = if (assessment.insufficientData) "Limited" else "${assessment.score}/100",
                            collapsed = collapsed,
                            borderColor = when {
                                assessment.insufficientData -> AuditColors.Border
                                assessment.highSeverityCount > 0 -> AuditColors.Coral.copy(alpha = 0.5f)
                                assessment.score >= 80 -> AuditColors.Emerald.copy(alpha = 0.45f)
                                else -> AuditColors.Amber.copy(alpha = 0.45f)
                            },
                            onToggleCollapse = { onToggleCardCollapsed(cardId) },
                            onCardClick = onOpenSecurityScore
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = AuditColors.SurfaceElevated) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("SECURITY SCORE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                        Text(
                                            text = if (assessment.insufficientData) "Limited Data" else "${assessment.score}/100",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = when {
                                                assessment.insufficientData -> AuditColors.TextSecondary
                                                assessment.score >= 80 -> AuditColors.Emerald
                                                assessment.score >= 60 -> AuditColors.Amber
                                                else -> AuditColors.Coral
                                            }
                                        )
                                    }
                                }
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = AuditColors.SurfaceElevated) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("COVERAGE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                        Text("${assessment.coveragePercent}%", style = MaterialTheme.typography.titleLarge, color = AuditColors.Cyan)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill("${assessment.recommendationCount} recommendations", AuditColors.TextPrimary, AuditColors.SurfaceElevated)
                                StatusPill("${assessment.manualVerificationPendingCount} manual checks", AuditColors.Amber, AuditColors.AmberMuted)
                                if (assessment.highSeverityCount > 0) {
                                    StatusPill("${assessment.highSeverityCount} high", AuditColors.Coral, AuditColors.CoralMuted)
                                } else {
                                    StatusPill("No high confirmed", AuditColors.Emerald, AuditColors.EmeraldMuted)
                                }
                            }
                        }
                    }
                }

                DashboardCardId.TRUSTED_BASELINE -> item(key = "card_baseline") {
                    val activeProfile = uiState.activeProfile
                    val comp = uiState.baselineComparison
                    CollapsibleDashboardCard(
                        title = activeProfile?.name ?: "Trusted Network Baseline",
                        trailingBadge = if (activeProfile?.baseline != null) "Active" else "Not Saved",
                        collapsed = collapsed,
                        onToggleCollapse = { onToggleCardCollapsed(cardId) }
                    ) {
                        if (comp != null) {
                            Text(
                                text = "${comp.totalObserved} observed • ${comp.unchangedTrustedCount} trusted unchanged • ${comp.newlyObserved.size} newly observed • ${comp.notCurrentlyVisible.size} not visible",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                        } else if (activeProfile?.baseline != null) {
                            Text(
                                text = "Baseline saved with ${activeProfile.baseline.devices.size} devices. Run an audit to compare against this baseline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                        } else {
                            Text(
                                text = "Save a trusted baseline after auditing your home network to detect newly observed devices, gateway shifts, and DNS changes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showSaveBaselineDialog = true },
                                enabled = uiState.canSaveBaseline,
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, AuditColors.Emerald.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp)
                            ) { Text(
                                when {
                                    uiState.isViewingPastAudit -> "Past Audit"
                                    uiState.devices.isNotEmpty() && !uiState.canSaveBaseline -> "Audit First"
                                    activeProfile?.baseline != null -> "Save New"
                                    else -> "Save Baseline"
                                },
                                color = AuditColors.Emerald, maxLines = 1
                            ) }
                            Button(
                                onClick = onOpenBaselineComparison,
                                enabled = activeProfile?.baseline != null,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.CyanMuted, contentColor = AuditColors.Cyan),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Compare", maxLines = 1)
                            }
                        }
                    }
                }

                DashboardCardId.GATEWAY_ROUTER -> uiState.gatewayDevice?.let { gateway ->
                    item(key = "card_gateway") {
                        GatewayCard(
                            gateway = gateway,
                            network = uiState.listNetwork,
                            onOpenRouterAdmin = onOpenRouterAdmin,
                            onOpenGatewayAudit = onOpenRouterDashboard
                        )
                    }
                }

                DashboardCardId.RELIABILITY_OUTAGES -> item(key = "card_reliability") {
                    val out = uiState.outageSummary
                    CollapsibleDashboardCard(
                        title = "Connection Reliability & Monitoring",
                        trailingBadge = out.reliabilityPercent?.let { "$it%" } ?: if (uiState.isMonitoringRunning) "Watching" else "Off",
                        collapsed = collapsed,
                        onToggleCollapse = { onToggleCardCollapsed(cardId) },
                        onCardClick = onOpenOutages
                    ) {
                        Text(
                            text = "24h / 7d / 30d outages: ${out.dailyCount} / ${out.weeklyCount} / ${out.monthlyCount} • Monitored: ${OutageAnalyticsEngine.formatDurationHuman(out.totalMonitoredMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(
                                text = if (uiState.isMonitoringRunning) "Passive Monitor Active" else "Monitoring Off",
                                fg = if (uiState.isMonitoringRunning) AuditColors.Emerald else AuditColors.TextSecondary,
                                bg = if (uiState.isMonitoringRunning) AuditColors.EmeraldMuted else AuditColors.SurfaceElevated
                            )
                            uiState.wifiLiveMetrics.rssiDbm?.let {
                                StatusPill("Wi-Fi: $it dBm (${uiState.wifiLiveMetrics.signalQualityLabel})", AuditColors.Cyan, AuditColors.SurfaceElevated)
                            }
                            StatusPill(
                                text = if (uiState.persistenceBlocked) "Storage Paused" else "DB Encrypted",
                                fg = if (uiState.persistenceBlocked) AuditColors.Amber else AuditColors.Emerald,
                                bg = AuditColors.SurfaceElevated
                            )
                        }
                    }
                }

                DashboardCardId.VPN_PRIVACY_SUMMARY -> item(key = "card_vpn_priv") {
                    val eval = uiState.vpnEvaluation
                    CollapsibleDashboardCard(
                        title = "VPN, DNS & Privacy Status",
                        trailingBadge = if (uiState.network.vpnActive) "VPN On" else if (eval?.matchesExpectations == false) "Check" else "OK",
                        collapsed = collapsed,
                        onToggleCollapse = { onToggleCardCollapsed(cardId) },
                        onCardClick = onOpenPrivacyCheck
                    ) {
                        Text(
                            text = "Profile: ${uiState.vpnExpectation.profileType.displayLabel} • Private DNS: ${uiState.network.privateDnsMode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                        if (eval != null && eval.deviations.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("⚠ ${eval.deviations.first()}", style = MaterialTheme.typography.bodySmall, color = AuditColors.Amber)
                        }
                    }
                }

                DashboardCardId.INVENTORY_SUMMARY -> item(key = "card_inv") {
                    CollapsibleDashboardCard(
                        title = "Device Inventory (${uiState.devices.size})",
                        trailingBadge = "${uiState.trustedCount} Trusted",
                        collapsed = collapsed,
                        onToggleCollapse = { onToggleCardCollapsed(cardId) }
                    ) {
                        val possibleCamCount = uiState.devices.count { com.lanaudit.app.model.DeviceNames.possibleCamera(it) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill("${uiState.trustedCount} Trusted", AuditColors.Emerald, AuditColors.EmeraldMuted)
                            StatusPill("${uiState.unknownCount} Unreviewed", AuditColors.TextSecondary, AuditColors.SurfaceElevated)
                            StatusPill("${uiState.cameraCount} Cameras", AuditColors.Purple, AuditColors.PurpleMuted)
                            if (possibleCamCount > 0) {
                                StatusPill("$possibleCamCount Possible Camera${if (possibleCamCount == 1) "" else "s"}", AuditColors.Cyan, AuditColors.CyanMuted)
                            }
                            if (uiState.reviewCount > 0) StatusPill("${uiState.reviewCount} Review", AuditColors.Amber, AuditColors.AmberMuted)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onOpenDevicesTab, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Text("Devices", maxLines = 1)
                            }
                            OutlinedButton(onClick = onOpenNetworkMap, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Map", maxLines = 1)
                            }
                        }
                    }
                }

                DashboardCardId.SHIZUKU_HELPER -> item(key = "card_shizuku") {
                    ShizukuCard(
                        state = uiState.shizukuState,
                        lookup = uiState.macLookup, onTestMac = onTestMac,
                        onInstallShizuku = onInstallShizuku,
                        onOpenShizuku = onOpenShizuku,
                        onRequestPermission = onRequestShizukuPermission,
                        onRefreshStatus = onRefreshEnvironment,
                        onImportRouterList = onOpenImportDialog
                    )
                }

                DashboardCardId.WATCHLIST_PREVIEW -> {
                    val pinned = uiState.devices.filter { it.isFavorite }.take(5)
                    if (pinned.isNotEmpty()) {
                        item(key = "watchlist_title") {
                            Text("Pinned Watchlist", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextSecondary)
                        }
                        items(pinned, key = { "pin_${it.id}_${it.ip}" }) { device ->
                            DeviceCard(
                                device = device,
                                onClick = { onDeviceClick(device) },
                                onToggleFavorite = { onToggleFavorite(device) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "customise_btn") {
            TextButton(onClick = onOpenCustomiseDashboard, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = AuditColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Customise Dashboard Cards & Order", color = AuditColors.TextSecondary)
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showSaveBaselineDialog) {
        var profileName by remember { mutableStateOf(uiState.activeProfile?.name ?: uiState.network.wifiSsid ?: "Home") }
        AlertDialog(
            onDismissRequest = { showSaveBaselineDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Save Trusted Network Baseline", color = AuditColors.TextPrimary) },
            text = {
                Column {
                    Text(
                        text = "Name this network profile (e.g. Home, Home Guest, Office, Travel Router). Existing baselines are never overwritten automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = profileName,
                        onValueChange = { profileName = it },
                        label = { Text("Network Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onSaveBaseline(profileName); showSaveBaselineDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Emerald, contentColor = Color(0xFF041A13))
                ) { Text("Save Baseline") }
            },
            dismissButton = { TextButton(onClick = { showSaveBaselineDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun CollapsibleDashboardCard(
    title: String,
    trailingBadge: String,
    collapsed: Boolean,
    borderColor: Color = AuditColors.Border,
    onToggleCollapse: () -> Unit,
    onCardClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().let { if (onCardClick != null) it.clickable(onClick = onCardClick) else it },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
                StatusPill(trailingBadge, AuditColors.Cyan, AuditColors.SurfaceElevated)
                IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                        contentDescription = if (collapsed) "Expand" else "Collapse",
                        tint = AuditColors.TextMuted
                    )
                }
            }
            if (!collapsed) {
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkControlCard(
    uiState: LanAuditUiState,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onStartScan: (Boolean) -> Unit,
    onCancelScan: () -> Unit,
    onDiagnoseConnection: () -> Unit,
    onOpenRouterDashboard: () -> Unit,
    onOpenPrivacyCheck: () -> Unit,
    onOpenReports: () -> Unit,
    lastAuditText: String?
) {
    val net = uiState.network
    val progress = uiState.scanProgress

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (net.isWifiConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = if (net.isWifiConnected) AuditColors.Emerald else AuditColors.Coral,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = net.wifiSsid ?: if (net.isWifiConnected) "Local Wi-Fi / LAN" else "Offline / ${net.transportLabel}",
                            style = MaterialTheme.typography.titleMedium,
                            color = AuditColors.TextPrimary
                        )
                        Text(
                            text = buildString {
                                append(net.subnetCidr ?: net.transportLabel)
                                net.localIp?.let { append("  •  $it") }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = AuditColors.TextSecondary
                        )
                    }
                }
            }
            if (net.wifiSsid == null && net.isWifiConnected && net.transportLabel != "Ethernet") {
                if (!hasLocationPermission) {
                    Text("Android hides the Wi-Fi name without precise location permission. Access is optional.",
                        style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    TextButton(onClick = onRequestLocationPermission) {
                        Text("Show Wi-Fi name", color = AuditColors.Cyan)
                    }
                } else {
                    Text("Waiting for Android to supply the Wi-Fi name. If it stays blank, check Location is on and reconnect.",
                        style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                net.gatewayIp?.let { StatusPill("GW: $it", AuditColors.Cyan, AuditColors.CyanMuted) }
                net.wifiSecurityLabel?.let { sec ->
                    val weak = (sec.contains("Open", true) && !sec.contains("Enhanced", true)) || sec.contains("WEP", true)
                    StatusPill(sec, if (weak) AuditColors.Coral else AuditColors.Emerald, if (weak) AuditColors.CoralMuted else AuditColors.EmeraldMuted)
                }
                if (net.vpnActive) StatusPill("Device VPN On", AuditColors.Purple, AuditColors.PurpleMuted)
                lastAuditText?.let { StatusPill(it, AuditColors.TextSecondary, AuditColors.SurfaceElevated) }
            }

            Spacer(Modifier.height(12.dp))
            if (progress.isScanning) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(progress.phase.ifBlank { "Auditing local network..." }, style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan)
                        Text("${(progress.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                    }
                    LinearProgressIndicator(
                        progress = { progress.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (progress.isDeepScan) AuditColors.Purple else AuditColors.Cyan,
                        trackColor = AuditColors.SurfaceElevated
                    )
                    OutlinedButton(
                        onClick = onCancelScan,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, AuditColors.Coral.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, tint = AuditColors.Coral, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Cancel Audit", color = AuditColors.Coral)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onStartScan(false) },
                        enabled = net.isWifiConnected,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Start Audit", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onStartScan(true) },
                        enabled = net.isWifiConnected,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, AuditColors.Purple.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.TravelExplore, contentDescription = null, tint = AuditColors.Purple, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Deep Scan", color = AuditColors.Purple, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(8.dp))
                // Prominent Personal Control Centre shortcuts
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onDiagnoseConnection, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Faults", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onOpenRouterDashboard, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.Router, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Router", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onOpenPrivacyCheck, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.VpnLock, contentDescription = null, tint = AuditColors.Purple, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Privacy", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onOpenReports, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = AuditColors.Amber, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reports", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
