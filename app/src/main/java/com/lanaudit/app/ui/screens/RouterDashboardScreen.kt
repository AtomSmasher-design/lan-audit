package com.lanaudit.app.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.data.RouterIdentityMatchState
import com.lanaudit.app.model.VerificationState
import com.lanaudit.app.network.DeviceClassifier
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouterDashboardScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onOpenRouterAdmin: (String) -> Unit,
    onToggleRouterCheck: (String, Boolean) -> Unit,
    onConfirmRouterIdentity: () -> Unit
) {
    // The router of the device list, so checks saved for one router never appear beside another network's details.
    val net = uiState.listNetwork
    val isRecorded = !uiState.isOnListNetwork && uiState.inventoryNetwork != null
    val seenState = if (isRecorded) VerificationState.PREVIOUSLY_OBSERVED else VerificationState.CONFIRMED
    val gateway = uiState.gatewayDevice
    val currentGatewayMatches = !isRecorded && gateway != null && net.gatewayIp != null && gateway.ip == net.gatewayIp
    val resolution = uiState.routerResolution
    val checkedSet = resolution.activeCheckedIds
    val templates = DeviceClassifier.routerChecklistTemplates
    val completedCount = templates.count { it.id in checkedSet }

    val preferredAdminUrl = (net.gatewayIp ?: gateway?.ip)?.let { ip ->
        val ports = gateway?.openPorts?.map { it.port }?.toSet().orEmpty()
        when {
            443 in ports -> "https://$ip"
            8443 in ports -> "https://$ip:8443"
            8080 in ports -> "http://$ip:8080"
            else -> "http://$ip"
        }
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AuditColors.Background,
                    titleContentColor = AuditColors.TextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Router Security Dashboard", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${uiState.activeProfile?.name ?: "No Profile"} • ${net.gatewayIp ?: gateway?.ip ?: "No gateway"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AuditColors.Cyan
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Router Identity Isolation Status Banner (DEFECT 004 fix)
            item(key = "router_identity_isolation") {
                val (fg, bg) = when (resolution.matchState) {
                    RouterIdentityMatchState.EXACT_MATCH -> AuditColors.Emerald to AuditColors.EmeraldMuted
                    RouterIdentityMatchState.HARDWARE_CHANGED,
                    RouterIdentityMatchState.DIFFERENT_NETWORK -> AuditColors.Coral to AuditColors.CoralMuted
                    else -> AuditColors.Amber to AuditColors.AmberMuted
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (resolution.matchState == RouterIdentityMatchState.EXACT_MATCH) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(resolution.matchState.displayLabel, style = MaterialTheme.typography.titleSmall, color = fg)
                        }
                        Text(resolution.explanation, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        if (resolution.matchState == RouterIdentityMatchState.IP_ONLY_UNCERTAIN ||
                            resolution.matchState == RouterIdentityMatchState.MIGRATED_REQUIRES_REVIEW
                        ) {
                            OutlinedButton(
                                onClick = onConfirmRouterIdentity,
                                border = BorderStroke(1.dp, fg),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Confirm This Router Matches Profile", color = fg)
                            }
                        }
                    }
                }
            }

            if (!currentGatewayMatches) {
                item(key = "gw_mismatch_warn") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AuditColors.AmberMuted,
                        border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.5f))
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AuditColors.Amber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    uiState.isViewingPastAudit -> "These are the router details from the past audit you opened, not from the network you are on now."
                                    isRecorded -> "You are not on this router's network right now. These are the details from your last audit there. Connect to it and run an audit to refresh them."
                                    else -> "The stored gateway record does not match an active local gateway on this connection. Connect to your Wi-Fi network and run an audit to refresh observed router data."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextPrimary
                            )
                        }
                    }
                }
            }

            item(key = "router_attributes") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Router, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Gateway Information & Verification States", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                        }

                        RouterAttrRow("Gateway IP", net.gatewayIp ?: gateway?.ip ?: "Unavailable", if (net.gatewayIp != null) seenState else VerificationState.PREVIOUSLY_OBSERVED)
                        val hardware = gateway?.let { com.lanaudit.app.model.InventoryNames.gatewayHardwareSummary(it) }
                        val reportedMaker = hardware?.reportedManufacturer
                        val inferredBrand = gateway?.let { com.lanaudit.app.model.DeviceNames.gatewayBrand(it) }
                        RouterAttrRow(
                            label = "Manufacturer",
                            value = reportedMaker ?: inferredBrand ?: "Not identified",
                            state = when {
                                reportedMaker != null -> VerificationState.OBSERVED
                                inferredBrand != null -> VerificationState.INFERRED
                                else -> VerificationState.UNKNOWN
                            }
                        )
                        RouterAttrRow(
                            label = "Reported Model",
                            value = hardware?.reportedModel ?: "Unknown (not reported — check router label/UI)",
                            state = if (hardware?.hasObservedModel == true) VerificationState.OBSERVED else VerificationState.UNKNOWN
                        )
                        hardware?.reportedModelNumber?.let { modelNum ->
                            RouterAttrRow("Model Number", modelNum, VerificationState.OBSERVED)
                        }
                        hardware?.adapterVendor?.let { adapter ->
                            RouterAttrRow("Adapter Registration (MAC OUI)", "$adapter (adapter vendor only — does not confirm exact model)", VerificationState.INFERRED)
                        }
                        hardware?.friendlyName?.let { friendly ->
                            RouterAttrRow("UPnP Friendly Name", "$friendly (advertised name, not hardware model)", VerificationState.OBSERVED)
                        }
                        RouterAttrRow("Gateway MAC", gateway?.mac ?: "Unavailable in this inventory. Test MAC access on Home, then run a new scan.", if (gateway?.mac != null) VerificationState.OBSERVED else VerificationState.UNAVAILABLE)
                        RouterAttrRow("Hostname", gateway?.hostname?.takeIf { it != gateway.ip } ?: "Unavailable", if (!gateway?.hostname.isNullOrBlank() && gateway?.hostname != gateway?.ip) VerificationState.OBSERVED else VerificationState.UNAVAILABLE)
                        val title = gateway?.openPorts?.firstNotNullOfOrNull { it.httpTitle }
                        RouterAttrRow("HTTP Page Title", title ?: "Not observed", if (title != null) VerificationState.OBSERVED else VerificationState.UNAVAILABLE)
                        RouterAttrRow("UPnP / SSDP", gateway?.ssdpInfo?.serverHeader ?: if (gateway?.ssdpInfo != null) "Advertised" else "Not observed", if (gateway?.ssdpInfo != null) VerificationState.OBSERVED else VerificationState.UNKNOWN)
                        RouterAttrRow("Firmware Version", if ("gw_firmware" in checkedSet) "Reviewed manually by owner" else "Cannot be read by Android — verify in router UI", if ("gw_firmware" in checkedSet) VerificationState.USER_VERIFIED else VerificationState.UNKNOWN)
                        RouterAttrRow("Wi-Fi Network (SSID)", net.wifiSsid?.let { "$it (wireless network name — separate from router hardware)" } ?: "Unavailable", if (net.wifiSsid != null) seenState else VerificationState.UNAVAILABLE)
                        RouterAttrRow("Wi-Fi Security", net.wifiSecurityLabel ?: "Unavailable (Android 12+ required)", if (net.wifiSecurityLabel != null) seenState else VerificationState.UNAVAILABLE)
                        RouterAttrRow("Frequency / Band", net.wifiFrequencyMhz?.let { "$it MHz" } ?: "Unavailable", if (net.wifiFrequencyMhz != null) seenState else VerificationState.UNAVAILABLE)
                        RouterAttrRow("DNS Servers", net.dnsServers.joinToString(", ").ifBlank { "Unavailable" }, if (net.dnsServers.isNotEmpty()) seenState else VerificationState.UNAVAILABLE)
                        RouterAttrRow("IPv4 / IPv6", "IPv4: ${net.subnetCidr ?: "No"} • IPv6: ${if (net.ipv6Available) "Available (${net.ipv6Addresses.size})" else "Not observed"}", if (net.ipv4Available || net.ipv6Available) seenState else VerificationState.UNAVAILABLE)
                        val adminPorts = gateway?.openPorts?.joinToString(", ") {
                            val cert = if (it.tlsVerified == false) " [Unverified TLS]" else ""
                            "${it.port}/${it.serviceName}$cert"
                        }.orEmpty()
                        RouterAttrRow("Admin Interfaces", adminPorts.ifBlank { "None observed in last scan" }, if (adminPorts.isNotBlank()) VerificationState.OBSERVED else VerificationState.UNKNOWN)

                        if (preferredAdminUrl != null) {
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { onOpenRouterAdmin(preferredAdminUrl) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Open Router Admin Page ($preferredAdminUrl)")
                            }
                            Text(
                                text = "LAN Audit never stores, collects, or tests router passwords.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextMuted
                            )
                        }
                    }
                }
            }

            item(key = "router_checklist") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Router Hardening Checklist", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            StatusPill("$completedCount/${templates.size} Verified", AuditColors.Emerald, AuditColors.EmeraldMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Verifications are bound strictly to this network profile and router identity — never shared across unrelated routers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { completedCount.toFloat() / templates.size.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = AuditColors.Emerald,
                            trackColor = AuditColors.SurfaceElevated
                        )
                        Spacer(Modifier.height(10.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            templates.forEach { item ->
                                val isChecked = item.id in checkedSet
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isChecked) AuditColors.EmeraldMuted.copy(alpha = 0.4f) else AuditColors.SurfaceElevated,
                                    modifier = Modifier.fillMaxWidth().clickable { onToggleRouterCheck(item.id, !isChecked) }
                                ) {
                                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { onToggleRouterCheck(item.id, it) },
                                            colors = CheckboxDefaults.colors(checkedColor = AuditColors.Emerald, uncheckedColor = AuditColors.TextMuted)
                                        )
                                        Column(modifier = Modifier.padding(top = 6.dp, end = 8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = if (isChecked) AuditColors.Emerald else AuditColors.TextPrimary, modifier = Modifier.weight(1f))
                                                Spacer(Modifier.width(6.dp))
                                                StatusPill(
                                                    text = if (isChecked) "User Verified" else "Unknown",
                                                    fg = if (isChecked) AuditColors.Emerald else AuditColors.TextMuted,
                                                    bg = if (isChecked) AuditColors.EmeraldMuted else AuditColors.Surface
                                                )
                                            }
                                            Spacer(Modifier.height(3.dp))
                                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun RouterAttrRow(label: String, value: String, state: VerificationState) {
    val (fg, bg) = when (state) {
        VerificationState.CONFIRMED, VerificationState.USER_VERIFIED -> AuditColors.Emerald to AuditColors.EmeraldMuted
        VerificationState.OBSERVED -> AuditColors.Cyan to AuditColors.CyanMuted
        VerificationState.INFERRED, VerificationState.PREVIOUSLY_OBSERVED -> AuditColors.Amber to AuditColors.AmberMuted
        else -> AuditColors.TextMuted to AuditColors.SurfaceElevated
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
            StatusPill(state.displayLabel, fg, bg)
        }
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary)
    }
}
