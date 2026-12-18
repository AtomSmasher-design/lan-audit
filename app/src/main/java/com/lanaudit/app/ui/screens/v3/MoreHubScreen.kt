package com.lanaudit.app.ui.screens.v3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.SecondaryScreen
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@Composable
fun MoreHubScreen(
    uiState: LanAuditUiState,
    onNavigate: (SecondaryScreen) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "hub_banner") {
            Text(
                text = "Personal Network & Security Toolkit",
                style = MaterialTheme.typography.titleMedium,
                color = AuditColors.TextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "LAN Audit v${BuildConfig.VERSION_NAME} • Offline-first, encrypted on-device, zero telemetry.",
                style = MaterialTheme.typography.bodySmall,
                color = AuditColors.TextSecondary
            )
        }

        item(key = "sec_v492") { SectionHeading("Flagship Planning & Playbooks") }
        item(key = "tile_ipam") {
            HubTile(
                icon = Icons.Rounded.GridView,
                tint = AuditColors.Cyan,
                title = "Visual Subnet & IPAM Planner",
                subtitle = "254-host /24 visual map, multi-MAC collision alerts, static reservations & CSV plan",
                badge = uiState.subnetIpamReport?.let { "${it.liveCount} active • ${it.utilisationPercent}%" } ?: "/24 Map",
                onClick = { onNavigate(SecondaryScreen.SubnetIpam) }
            )
        }
        item(key = "tile_playbooks") {
            HubTile(
                icon = Icons.Rounded.Checklist,
                tint = AuditColors.Emerald,
                title = "Executable Network Playbooks",
                subtitle = "6 live state-aware runbooks for outage triage, router hardening, IoT isolation & drills",
                badge = "${uiState.playbooks.size} Runbooks",
                onClick = { onNavigate(SecondaryScreen.Playbooks) }
            )
        }
        item(key = "tile_travel") {
            HubTile(
                icon = Icons.Rounded.FlightTakeoff,
                tint = AuditColors.Purple,
                title = "Travel & Untrusted Wi-Fi Readiness",
                subtitle = "Offline checks for VPN, Private DNS, captive portals & app locks",
                badge = uiState.travelReadiness?.let { "${it.scorePercent}% Ready" } ?: "Check",
                onClick = { onNavigate(SecondaryScreen.TravelReadiness) }
            )
        }

        item(key = "sec_security") { SectionHeading("Security & Privacy") }
        item(key = "tile_router") {
            HubTile(
                icon = Icons.Rounded.Router,
                tint = AuditColors.Cyan,
                title = "Router Security & Maintenance",
                subtitle = "Router checklist, firmware history, password rotation dates (${uiState.routerMaintenanceRecords.size} logs)",
                badge = uiState.network.gatewayIp ?: "No Gateway",
                onClick = { onNavigate(SecondaryScreen.RouterMaintenance) }
            )
        }
        item(key = "tile_vpn") {
            HubTile(
                icon = Icons.Rounded.VpnLock,
                tint = AuditColors.Purple,
                title = "VPN Privacy Centre",
                subtitle = "Handset VPN, router VPN profiles & deviations",
                badge = if (uiState.network.vpnActive) "Device VPN On" else uiState.vpnExpectation.profileType.displayLabel.take(18),
                onClick = { onNavigate(SecondaryScreen.VpnPrivacyCentre) }
            )
        }
        item(key = "tile_handset") {
            HubTile(
                icon = Icons.Rounded.PhoneAndroid,
                tint = AuditColors.Emerald,
                title = "Personal Android Security",
                subtitle = "Handset posture, patch level & 12 guided Android Settings reviews",
                badge = uiState.handsetAssessment?.let { "${it.score}/100 (${it.coveragePercent}%)" } ?: "Review",
                onClick = { onNavigate(SecondaryScreen.AndroidSecurity) }
            )
        }
        item(key = "tile_privacy") {
            HubTile(
                icon = Icons.Rounded.PrivacyTip,
                tint = AuditColors.Emerald,
                title = "Personal Privacy Centre",
                subtitle = "Encryption health, storage breakdown, permissions guide & granular deletion",
                badge = if (uiState.persistenceBlocked || uiState.memoryOnlyMode) "Attention" else "Encrypted",
                onClick = { onNavigate(SecondaryScreen.PrivacyCentre) }
            )
        }

        item(key = "sec_inventory") { SectionHeading("Equipment, Surveys & Utilities") }
        item(key = "tile_assets") {
            HubTile(
                icon = Icons.Rounded.Inventory2,
                tint = AuditColors.Cyan,
                title = "Personal Asset Register & QR",
                subtitle = "Equipment inventory, warranties, encrypted receipts & opaque QR labels",
                badge = "${uiState.personalAssets.size} items",
                onClick = { onNavigate(SecondaryScreen.AssetRegister()) }
            )
        }
        item(key = "tile_heatmap") {
            HubTile(
                icon = Icons.Rounded.Map,
                tint = AuditColors.Purple,
                title = "Wi-Fi Survey & Signal Heatmap",
                subtitle = "Properties, encrypted floor plans, room measurements, IDW map & RF AP Simulator",
                badge = "${uiState.heatmapPoints.size} pins",
                onClick = { onNavigate(SecondaryScreen.WifiSurveyHeatmap) }
            )
        }
        item(key = "tile_broadband") {
            HubTile(
                icon = Icons.Rounded.Payments,
                tint = AuditColors.Amber,
                title = "Broadband Cost & Value Tracker",
                subtitle = "Contract dates, £/Mbps value, price increases & manual speed log",
                badge = if (uiState.broadbandAccount.monthlyPriceGbp > 0) "${uiState.dashboardPrefs.currencySymbol}${"%.2f".format(uiState.broadbandAccount.monthlyPriceGbp)}/mo" else "Set up",
                onClick = { onNavigate(SecondaryScreen.BroadbandTracker) }
            )
        }
        item(key = "tile_power") {
            HubTile(
                icon = Icons.Rounded.BatteryChargingFull,
                tint = AuditColors.Emerald,
                title = "Power & Connectivity Resilience",
                subtitle = "Router/ONT/travel router backup runtime calculator (mAh/Wh) & recovery checklist",
                badge = if (uiState.powerRuntime.typicalHours > 0) "~${uiState.powerRuntime.typicalHours}h typ." else "Calculator",
                onClick = { onNavigate(SecondaryScreen.PowerResilience) }
            )
        }

        item(key = "sec_reports") { SectionHeading("Reports, Backups & Reference") }
        item(key = "tile_reports_qr") {
            HubTile(
                icon = Icons.Rounded.Description,
                tint = AuditColors.Cyan,
                title = "Reports, Redaction & Guest Wi-Fi QR",
                subtitle = "A4 PDF / Redacted PDF / CSV / JSON exports & transient Guest Wi-Fi QR cards",
                badge = "SAF Export",
                onClick = { onNavigate(SecondaryScreen.ReportsAndGuestQr) }
            )
        }
        item(key = "tile_backups") {
            HubTile(
                icon = Icons.Rounded.CloudDone,
                tint = AuditColors.Emerald,
                title = "Encrypted Backups & Recovery",
                subtitle = "Portable LAB4 passphrase backups with attachments & merge restore",
                badge = "LAB4 Portable",
                onClick = { onNavigate(SecondaryScreen.BackupsRecovery) }
            )
        }
        item(key = "tile_incidents") {
            HubTile(
                icon = Icons.Rounded.PrivacyTip,
                tint = AuditColors.Amber,
                title = "Incident Recorder (Opt-In)",
                subtitle = "Encrypted troubleshooting snapshots with redacted JSON export",
                badge = "${uiState.incidentRecords.size} saved",
                onClick = { onNavigate(SecondaryScreen.IncidentRecorder) }
            )
        }
        item(key = "tile_help") {
            HubTile(
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                tint = AuditColors.Cyan,
                title = "Offline Troubleshooting Library",
                subtitle = "26 searchable defensive guides covering Wi-Fi, DNS, VPN, Shizuku & recovery",
                badge = "26 Guides",
                onClick = { onNavigate(SecondaryScreen.OfflineHelp()) }
            )
        }
        item(key = "tile_health") {
            HubTile(
                icon = Icons.Rounded.HealthAndSafety,
                tint = AuditColors.Amber,
                title = "Application Health & Self-Test",
                subtitle = "Verify local crypto, DB, redaction, QR & math on isolated temporary fixtures",
                badge = uiState.selfTestReport?.let {
                    val p = it.results.count { r -> r.passed }
                    if (it.allPassed) "$p/${it.results.size} Passed" else "$p/${it.results.size} Check"
                } ?: "Self-Test",
                onClick = { onNavigate(SecondaryScreen.AppHealth) }
            )
        }
        item(key = "tile_settings") {
            HubTile(
                icon = Icons.Rounded.Settings,
                tint = AuditColors.TextSecondary,
                title = "Settings & Dashboard Customisation",
                subtitle = "Dashboard card layout, app lock, monitoring alerts, retention & OUI attribution",
                badge = "Configure",
                onClick = { onNavigate(SecondaryScreen.Settings) }
            )
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = AuditColors.Cyan,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun HubTile(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = AuditColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(badge, tint, AuditColors.SurfaceElevated)
                }
                Spacer(Modifier.height(3.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
            }
        }
    }
}
