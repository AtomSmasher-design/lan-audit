package com.lanaudit.app.ui.screens.v3

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidSecurityScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onToggleGuidedCheck: (String) -> Unit,
    onOpenSettingsAction: (String) -> Unit
) {
    val assessment = uiState.handsetAssessment

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Personal Android Security", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        if (assessment == null) {
            Column(Modifier.fillMaxSize().padding(innerPadding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("Loading handset assessment...", color = AuditColors.TextSecondary)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hs_score") {
                V3Card(title = "Handset Assessment (Separate From LAN Score)", borderColor = AuditColors.Emerald.copy(alpha = 0.45f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(Modifier.padding(12.dp)) {
                                Text("HANDSET SCORE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text("${assessment.score}/100", style = MaterialTheme.typography.titleLarge, color = AuditColors.Emerald)
                            }
                        }
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(Modifier.padding(12.dp)) {
                                Text("COVERAGE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text("${assessment.coveragePercent}%", style = MaterialTheme.typography.titleLarge, color = AuditColors.Cyan)
                            }
                        }
                    }
                    Text(
                        text = "Developer Options, USB Debugging, and Shizuku are never penalised — trade-offs are explained honestly below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                }
            }

            item(key = "hs_facts") {
                V3Card(title = "Observed Device Facts (Standard Android APIs)") {
                    V3KeyVal("Device", "${assessment.manufacturer} ${assessment.model}")
                    V3KeyVal("Android Version", "Android ${assessment.androidVersion} (API ${assessment.apiLevel})")
                    V3KeyVal("Security Patch Level", assessment.securityPatchDate)
                    V3KeyVal("Screen Lock", when (assessment.screenLockConfigured) { true -> "Configured"; false -> "Not Configured"; null -> "Unavailable" })
                    V3KeyVal("Biometrics", assessment.biometricStatusLabel)
                    V3KeyVal("Device Encryption", assessment.encryptionStatusLabel)
                    V3KeyVal("Device VPN Transport", if (assessment.vpnActive) "Active" else "Not active on handset")
                    V3KeyVal("Private DNS", assessment.privateDnsLabel)
                    V3KeyVal("Developer Options", when (assessment.developerOptionsEnabled) { true -> "Enabled (informational)"; false -> "Off"; null -> "Unavailable" })
                    V3KeyVal("USB Debugging (ADB)", when (assessment.usbDebuggingEnabled) { true -> "Enabled (informational)"; false -> "Off"; null -> "Unavailable" })
                    V3KeyVal("App Install Source", assessment.installSourceLabel)
                    assessment.lanAuditPermissionsSummary.forEach { (permName, granted) ->
                        V3KeyVal(permName, if (granted) "Granted" else "Not granted")
                    }
                }
            }

            item(key = "hs_obs") {
                V3Card(title = "Observations & Trade-Offs") {
                    assessment.observations.forEach { obs ->
                        Text("• $obs", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                }
            }

            item(key = "hs_guided_hdr") {
                Text("GUIDED ANDROID SECURITY CHECKLIST (${assessment.guidedChecks.count { it.verifiedByOwner }}/${assessment.guidedChecks.size})", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
            }

            items(assessment.guidedChecks, key = { it.id }) { item ->
                Surface(shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = item.verifiedByOwner, onCheckedChange = { onToggleGuidedCheck(item.id) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(item.guidance, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onOpenSettingsAction(item.settingsAction) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Android Settings")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VpnPrivacyCentreScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onSelectProfile: (VpnOperatingProfileType) -> Unit,
    onUpdateExpectation: (VpnProfileExpectation) -> Unit,
    onRunOnlineCheck: (String) -> Unit
) {
    val exp = uiState.vpnExpectation
    val eval = uiState.vpnEvaluation
    var subnetPrefix by remember(exp.expectedGatewaySubnetPrefix) { mutableStateOf(exp.expectedGatewaySubnetPrefix) }
    var pendingDisclosureCheck by remember { mutableStateOf<String?>(null) }
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.UK) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("VPN Privacy Centre", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "vpn_status") {
                V3Card(
                    title = "Live VPN & Network Privacy Posture",
                    borderColor = if (eval?.matchesExpectations == false) AuditColors.Amber.copy(alpha = 0.6f) else AuditColors.Purple.copy(alpha = 0.45f)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(exp.profileType.displayLabel, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                        StatusPill(
                            text = if (eval?.matchesExpectations != false) "Matches Profile" else "Deviation Observed",
                            fg = if (eval?.matchesExpectations != false) AuditColors.Emerald else AuditColors.Amber,
                            bg = if (eval?.matchesExpectations != false) AuditColors.EmeraldMuted else AuditColors.AmberMuted
                        )
                    }
                    V3KeyVal("Android VPN Transport", if (uiState.network.vpnActive) "Active on handset" else "Inactive on handset")
                    V3KeyVal("VPN Session Duration", eval?.currentSessionDurationMs?.let { OutageAnalyticsEngine.formatDurationHuman(it) } ?: "Not tracked")
                    V3KeyVal("VPN Drops (24h)", "${eval?.interruptionCount24h ?: 0}")
                    V3KeyVal("Active DNS", uiState.network.dnsServers.joinToString(", ").ifBlank { "Unavailable" })
                    V3KeyVal("Android Private DNS", "${uiState.network.privateDnsMode}${uiState.network.privateDnsHost?.let { " ($it)" }.orEmpty()}")
                    V3KeyVal("IPv4 / IPv6", "${if (uiState.network.ipv4Available) "IPv4 Ready" else "No IPv4"} • ${if (uiState.network.ipv6Available) "IPv6 Ready" else "No IPv6"}")
                    V3KeyVal("Transport / Gateway", "${uiState.network.transportLabel} • ${uiState.network.gatewayIp ?: "N/A"}")

                    eval?.let { e ->
                        Spacer(Modifier.height(4.dp))
                        Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.SurfaceElevated) {
                            Text(e.routerVpnExplanation, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, modifier = Modifier.padding(8.dp))
                        }
                        if (e.deviations.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            e.deviations.forEach { d ->
                                Text("⚠ $d", style = MaterialTheme.typography.bodySmall, color = AuditColors.Amber)
                            }
                        }
                        e.confirmations.forEach { c ->
                            Text("✓ $c", style = MaterialTheme.typography.bodySmall, color = AuditColors.Emerald)
                        }
                    }
                }
            }

            item(key = "vpn_profiles") {
                V3Card(title = "Operating Profile (Handset / Router VPN)") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        VpnOperatingProfileType.entries.forEach { prof ->
                            FilterChip(
                                selected = exp.profileType == prof,
                                onClick = { onSelectProfile(prof) },
                                label = { Text(prof.displayLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Text("These checks do not start a VPN. Android reports handset VPN status. Verify router VPNs in your router dashboard.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Check for active handset VPN", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Switch(checked = exp.expectDeviceVpn, onCheckedChange = { onUpdateExpectation(exp.copy(expectDeviceVpn = it, profileType = when {
                            exp.expectRouterLevelVpn -> VpnOperatingProfileType.MANGO_WIREGUARD
                            !it -> VpnOperatingProfileType.HOME_DIRECT
                            else -> VpnOperatingProfileType.HOME_DEVICE_VPN
                        })) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Expect router VPN", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Switch(checked = exp.expectRouterLevelVpn, onCheckedChange = { onUpdateExpectation(exp.copy(expectRouterLevelVpn = it, profileType = when {
                            it -> VpnOperatingProfileType.MANGO_WIREGUARD
                            exp.expectDeviceVpn -> VpnOperatingProfileType.HOME_DEVICE_VPN
                            else -> VpnOperatingProfileType.HOME_DIRECT
                        })) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Expect Android Private DNS active", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Switch(checked = exp.expectPrivateDns, onCheckedChange = { onUpdateExpectation(exp.copy(expectPrivateDns = it)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = subnetPrefix,
                            onValueChange = { subnetPrefix = it },
                            label = { Text("Expected Gateway Prefix (optional)") },
                            placeholder = { Text("e.g. 192.0.2.") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { onUpdateExpectation(exp.copy(expectedGatewaySubnetPrefix = subnetPrefix.trim())) }) {
                            Text("Save")
                        }
                    }
                    Text(
                        text = "LAN Audit never reads or stores VPN account numbers, WireGuard private keys, or authentication secrets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextMuted
                    )
                }
            }

            item(key = "vpn_online") {
                V3Card(title = "Optional Explicit External Checks (Off By Default)") {
                    Text(
                        text = if (uiState.privacySettings.onlineDiagnosticsEnabled) {
                            "Enabled by user. Every check discloses the destination first and never transmits local LAN inventory."
                        } else {
                            "Currently disabled in Privacy / Settings. Enable Optional Online Diagnostics in Settings to check egress IP or DNS."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    if (uiState.isRunningOnlineCheck) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AuditColors.Cyan)
                            Spacer(Modifier.width(8.dp))
                            Text("Running explicit external check...", style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { pendingDisclosureCheck = "public_ip" },
                                enabled = uiState.privacySettings.onlineDiagnosticsEnabled,
                                modifier = Modifier.weight(1f)
                            ) { Text("Egress IP", maxLines = 1) }
                            OutlinedButton(
                                onClick = { pendingDisclosureCheck = "dns" },
                                enabled = uiState.privacySettings.onlineDiagnosticsEnabled,
                                modifier = Modifier.weight(1f)
                            ) { Text("DNS Test", maxLines = 1) }
                            OutlinedButton(
                                onClick = { pendingDisclosureCheck = "connectivity" },
                                enabled = uiState.privacySettings.onlineDiagnosticsEnabled,
                                modifier = Modifier.weight(1f)
                            ) { Text("HTTPS 204", maxLines = 1) }
                        }
                    }
                    uiState.onlineDiagnosticResult?.let { res ->
                        Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text("${res.checkName} (${res.serviceContacted})", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                                Text(res.summary, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                Text(res.caveats, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                            }
                        }
                    }
                }
            }

            if (uiState.vpnEvents.isNotEmpty()) {
                item(key = "vpn_events") {
                    V3Card(title = "Recorded Handset VPN State Events (${uiState.vpnEvents.size})") {
                        uiState.vpnEvents.take(12).forEach { ev ->
                            Text(
                                text = "${fmt.format(Date(ev.timestampEpochMs))} • ${if (ev.connected) "Connected" else "Disconnected"} (${ev.transportLabel}) — ${ev.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ev.connected) AuditColors.Emerald else AuditColors.Amber
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDisclosureCheck?.let { kind ->
        val dest = when (kind) {
            "public_ip" -> "https://api.ipify.org (HTTPS) — receives your public egress IP and standard HTTP request headers only."
            "connectivity" -> "https://connectivitycheck.gstatic.com/generate_204 (HTTPS) — receives your public egress IP only."
            else -> "Your active DNS / Private DNS resolver — resolves example.com to test DNS reachability."
        }
        AlertDialog(
            onDismissRequest = { pendingDisclosureCheck = null },
            containerColor = AuditColors.Surface,
            title = { Text("Confirm Optional External Check", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    "Destination: $dest\n\nNo SSID, MAC addresses, device inventory, or personal notes are ever transmitted. Proceed?",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { val k = kind; pendingDisclosureCheck = null; onRunOnlineCheck(k) }) {
                    Text("Run Check", color = AuditColors.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDisclosureCheck = null }) { Text("Cancel") }
            }
        )
    }
}
