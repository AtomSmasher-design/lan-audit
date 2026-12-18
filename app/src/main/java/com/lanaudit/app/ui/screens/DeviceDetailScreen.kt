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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DevicePulseProfile
import com.lanaudit.app.model.ExposureSeverity
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.components.trustColors
import com.lanaudit.app.ui.theme.AuditColors
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceDetailScreen(
    device: DeviceInfo,
    isInspecting: Boolean,
    isCheckingRtsp: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDeepInspect: () -> Unit,
    onCheckRtsp: (Int) -> Unit,
    onOpenRtspExternal: (String) -> Unit,
    onOpenWebUrl: (String) -> Unit,
    onUpdateTrust: (TrustClassification) -> Unit,
    onUpdateCategory: (DeviceCategory?) -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onSaveDeviceDetails: (String, String, String, String) -> Unit,
    onDeleteDeviceHistory: () -> Unit,
    devicePulse: DevicePulseProfile? = null
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    var customLabel by remember(device.id, device.customLabel) { mutableStateOf(device.customLabel) }
    var ownerLabel by remember(device.id, device.ownerLabel) { mutableStateOf(device.ownerLabel) }
    var locationRoom by remember(device.id, device.locationRoom) { mutableStateOf(device.locationRoom) }
    var userNotes by remember(device.id, device.userNotes) { mutableStateOf(device.userNotes) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val defaultRtspPort = remember(device.openPorts) {
        device.openPorts.firstOrNull { it.port == 554 || it.port == 8554 }?.port ?: 554
    }
    var rtspPortInput by remember(device.id, defaultRtspPort) { mutableStateOf(defaultRtspPort.toString()) }
    var rtspPathInput by remember(device.id) { mutableStateOf("/live") }
    var rtspUserInput by remember(device.id) { mutableStateOf("") }
    var rtspPassInput by remember(device.id) { mutableStateOf("") }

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
                        Text(device.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(device.ip, style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                    }
                },
                actions = {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (device.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                            contentDescription = "Watchlist",
                            tint = if (device.isFavorite) AuditColors.Amber else AuditColors.TextSecondary
                        )
                    }
                    IconButton(onClick = onDeepInspect, enabled = !isInspecting) {
                        if (isInspecting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AuditColors.Purple)
                        } else {
                            Icon(Icons.Rounded.TravelExplore, contentDescription = "Deep probe device", tint = AuditColors.Purple)
                        }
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
            // 1. Trust Classification & Category Override
            item(key = "device_name") {
                SectionCard(title = "Device name") {
                    Text(com.lanaudit.app.model.DeviceNames.reason(device), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = customLabel, onValueChange = { customLabel = it },
                        label = { Text("Name you recognise") }, placeholder = { Text("e.g. Hallway Wi-Fi extender") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp))
                    Button(onClick = { onSaveDeviceDetails(customLabel.trim(), ownerLabel, locationRoom, userNotes) },
                        enabled = customLabel.trim() != device.customLabel) { Text("Save name") }
                    Text("Naming a device leaves its trust setting unchanged.", style = MaterialTheme.typography.bodySmall)
                    if (com.lanaudit.app.model.DeviceNames.possibleCamera(device)) {
                        Text("This manufacturer also makes other products. Confirm only if you recognise this camera.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { onUpdateCategory(DeviceCategory.CAMERA) }) { Text("Confirm as camera") }
                    }
                    if (com.lanaudit.app.model.IdentityMemory.mac(device.mac) == null) {
                        Text("This name applies to this audit only. A device MAC address is needed to remember it across audits.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item(key = "trust_and_category") {
                SectionCard(title = "Trust & Classification") {
                    Text("Trust Status", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TrustClassification.entries.forEach { t ->
                            val (fg, bg) = trustColors(t)
                            FilterChip(
                                selected = device.trust == t,
                                onClick = { onUpdateTrust(t) },
                                label = { Text(t.displayLabel, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = bg,
                                    selectedLabelColor = fg,
                                    containerColor = AuditColors.SurfaceElevated,
                                    labelColor = AuditColors.TextSecondary
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Device Category", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                            Text(
                                text = "${device.category.displayLabel}${if (device.categoryManuallySet) " (Manual)" else " (Inferred)"}",
                                style = MaterialTheme.typography.titleSmall,
                                color = AuditColors.TextPrimary
                            )
                        }
                        OutlinedButton(onClick = { showCategoryPicker = true }, shape = RoundedCornerShape(10.dp)) {
                            Text("Change Category")
                        }
                    }
                }
            }

            // 2. Device Identity & Observation History
            item(key = "identity") {
                SectionCard(title = "Identity & Observation History") {
                    DetailRow("IP Address", device.ip)
                    DetailRow("MAC Address", device.mac ?: "Unavailable in this inventory. Test MAC access on Home, then run a new scan.")
                    DetailRow("Manufacturer", com.lanaudit.app.model.DeviceNames.manufacturer(device))
                    DetailRow("Adapter maker", com.lanaudit.app.model.DeviceNames.adapter(device) ?: "Not identifiable from this address")
                    com.lanaudit.app.data.OuiDatabase.onlineAnswer(device.mac)?.let { answer ->
                        DetailRow("Online MAC search", (answer.maker ?: "No public maker listed") +
                            " (checked ${dateFmt.format(Date(answer.checkedAtEpochMs))})")
                    }
                    device.hostname?.takeIf { it != device.ip }?.let { DetailRow("Hostname", it) }
                    device.netBiosName?.let { DetailRow("NetBIOS Name", it) }
                    if (device.mdnsNames.isNotEmpty()) DetailRow("mDNS Names", device.mdnsNames.joinToString(", "))
                    if (device.mdnsServices.isNotEmpty()) DetailRow("mDNS Services", device.mdnsServices.joinToString(", "))
                    device.ssdpInfo?.let { ssdp ->
                        com.lanaudit.app.model.InventoryNames.reportedManufacturer(ssdp)?.let { DetailRow("Reported Manufacturer", it) }
                        com.lanaudit.app.model.InventoryNames.reportedModel(ssdp)?.let { DetailRow("Reported Model", it) }
                        com.lanaudit.app.model.InventoryNames.reportedModelNumber(ssdp)?.let { DetailRow("Model Number", it) }
                        com.lanaudit.app.model.InventoryNames.reportedFriendlyName(ssdp)?.let { DetailRow("UPnP Friendly Name", it) }
                        ssdp.serverHeader?.let { DetailRow("SSDP Server", it) }
                    }
                    if (device.firstSeenEpochMs > 0L) DetailRow("First Observed", dateFmt.format(Date(device.firstSeenEpochMs)))
                    if (device.lastSeenEpochMs > 0L) DetailRow("Last Observed", dateFmt.format(Date(device.lastSeenEpochMs)))
                    if (device.ipHistory.size > 1) DetailRow("Previous IPs", device.ipHistory.joinToString(", "))
                    if (device.macHistory.size > 1) DetailRow("MAC History", device.macHistory.joinToString(", "))
                    device.latencyMs?.let { DetailRow("Latency", "${it} ms") }
                    if (device.discoverySources.isNotEmpty()) DetailRow("Discovered Via", device.discoverySources.joinToString(", "))

                    val webPort = device.openPorts.firstOrNull { it.port in setOf(443, 8443, 80, 8080, 8000) }
                    if (device.isGateway || webPort != null) {
                        Spacer(Modifier.height(10.dp))
                        val url = when {
                            webPort != null && webPort.isEncrypted ->
                                if (webPort.port == 443) "https://${device.ip}" else "https://${device.ip}:${webPort.port}"
                            webPort != null ->
                                if (webPort.port == 80) "http://${device.ip}" else "http://${device.ip}:${webPort.port}"
                            else -> "http://${device.ip}"
                        }
                        OutlinedButton(
                            onClick = { onOpenWebUrl(url) },
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (device.isGateway) "Open Router Admin ($url)" else "Open Web Interface ($url)", color = AuditColors.Cyan)
                        }
                    }
                }
            }

            // 2b. Device Pulse — Longitudinal Intelligence (v4.9.2)
            if (devicePulse != null) {
                item(key = "device_pulse") {
                    SectionCard(title = "Device Pulse — Longitudinal Intelligence") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(
                                    text = if (devicePulse.eligibleAudits == 0) "No comparable audits" else "Presence ${devicePulse.presencePercent}% (${devicePulse.observedAudits}/${devicePulse.eligibleAudits})",
                                    fg = AuditColors.Cyan,
                                    bg = AuditColors.CyanMuted
                                )
                                StatusPill(
                                    text = devicePulse.ipStabilityLabel,
                                    fg = if (devicePulse.ipChurnCount == 0) AuditColors.Emerald else AuditColors.Amber,
                                    bg = if (devicePulse.ipChurnCount == 0) AuditColors.EmeraldMuted else AuditColors.AmberMuted
                                )
                                if (devicePulse.macRandomisedOrRotating) {
                                    StatusPill("MAC Randomised / Rotating", AuditColors.Purple, AuditColors.PurpleMuted)
                                }
                            }
                            Text(devicePulse.macBehaviourNote, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            if (devicePulse.observedProfiles.isNotEmpty()) {
                                Text(
                                    "Observed on profiles: ${devicePulse.observedProfiles.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuditColors.TextSecondary
                                )
                            }
                            if (devicePulse.portDriftEvents.isNotEmpty()) {
                                Text("PORT & SERVICE DRIFT TIMELINE", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                                devicePulse.portDriftEvents.forEach { ev ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("TCP ${ev.port} (${ev.serviceName})", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary)
                                            Text(
                                                "First: ${dateFmt.format(Date(ev.firstSeenEpochMs))} • Seen ${ev.observationCount}x",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AuditColors.TextMuted
                                            )
                                        }
                                        StatusPill(
                                            text = if (ev.currentlyOpen) "Open Now" else "Closed Since",
                                            fg = if (ev.currentlyOpen) AuditColors.Emerald else AuditColors.TextSecondary,
                                            bg = if (ev.currentlyOpen) AuditColors.EmeraldMuted else AuditColors.SurfaceElevated
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Exposure & Configuration Review
            item(key = "exposure") {
                SectionCard(title = "Exposure & Configuration Review") {
                    if (device.exposureFlags.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "No obvious local exposure indicators (UPnP, Telnet, open RTSP) were observed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.Emerald
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            device.exposureFlags.forEach { flag ->
                                val (fg, bg) = when (flag.severity) {
                                    ExposureSeverity.WARNING -> AuditColors.Coral to AuditColors.CoralMuted
                                    ExposureSeverity.REVIEW -> AuditColors.Amber to AuditColors.AmberMuted
                                    else -> AuditColors.Cyan to AuditColors.CyanMuted
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = bg.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = if (flag.severity == ExposureSeverity.INFO) Icons.Rounded.Security else Icons.Rounded.WarningAmber,
                                                contentDescription = null,
                                                tint = fg,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(flag.title, style = MaterialTheme.typography.titleSmall, color = fg)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(flag.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                        Spacer(Modifier.height(4.dp))
                                        Text("Advice: ${flag.recommendation}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Open Ports & Passive Fingerprints
            item(key = "ports") {
                SectionCard(title = "Observed Services & Ports (${device.openPorts.size})") {
                    if (device.openPorts.isEmpty()) {
                        Text(
                            text = "No open ports observed in the last probe. Tap the Deep Probe icon in the top bar to check extended LAN ports.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            device.openPorts.forEach { pf ->
                                Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("TCP ${pf.port}  •  ${pf.serviceName}", style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace, color = AuditColors.Cyan)
                                            StatusPill(
                                                text = if (pf.isEncrypted) "TLS / Encrypted" else "Plaintext",
                                                fg = if (pf.isEncrypted) AuditColors.Emerald else AuditColors.TextSecondary,
                                                bg = if (pf.isEncrypted) AuditColors.EmeraldMuted else AuditColors.Surface
                                            )
                                        }
                                        pf.httpTitle?.let {
                                            Spacer(Modifier.height(4.dp))
                                            Text("Page Title: $it", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                        }
                                        pf.banner?.let {
                                            Spacer(Modifier.height(2.dp))
                                            Text("Banner: $it", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (device.onvifDetected) {
                        Spacer(Modifier.height(8.dp))
                        StatusPill("ONVIF /onvif/device_service responded", AuditColors.Purple, AuditColors.PurpleMuted)
                    }
                }
            }

            // 5. Camera / RTSP Read-Only Helper
            val showRtspCard = device.category == DeviceCategory.CAMERA ||
                device.openPorts.any { it.port == 554 || it.port == 8554 } ||
                device.rtspProbe != null

            if (showRtspCard) {
                item(key = "rtsp_helper") {
                    SectionCard(title = "RTSP Reachability & Stream Test") {
                        Text(
                            text = "Read-only check sends RTSP OPTIONS / unauthenticated DESCRIBE to see if the port responds and enforces 401 authentication. No credentials are tested automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))

                        device.rtspProbe?.let { probe ->
                            val (fg, bg) = when (probe.status) {
                                RtspCheckStatus.AUTH_REQUIRED -> AuditColors.Emerald to AuditColors.EmeraldMuted
                                RtspCheckStatus.OPEN_NO_AUTH -> AuditColors.Coral to AuditColors.CoralMuted
                                RtspCheckStatus.UNREACHABLE -> AuditColors.TextSecondary to AuditColors.SurfaceElevated
                                else -> AuditColors.Amber to AuditColors.AmberMuted
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = bg.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text(probe.summary, style = MaterialTheme.typography.bodySmall, color = fg)
                                    probe.serverHeader?.let { Text("RTSP Server: $it", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextPrimary) }
                                    if (probe.methods.isNotEmpty()) Text("Methods: ${probe.methods.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = rtspPortInput,
                                onValueChange = { rtspPortInput = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("Port") },
                                singleLine = true,
                                modifier = Modifier.width(100.dp),
                                shape = RoundedCornerShape(10.dp)
                            )
                            Button(
                                onClick = { onCheckRtsp(rtspPortInput.toIntOrNull()?.coerceIn(1, 65535) ?: 554) },
                                enabled = !isCheckingRtsp,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Purple, contentColor = Color(0xFF170B33)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                if (isCheckingRtsp) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Rounded.Sensors, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Check RTSP")
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = AuditColors.Border)
                        Text("Manual Stream Test (External Player e.g. VLC)", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text("Credentials entered here stay in memory only and are never saved or logged.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = rtspPathInput, onValueChange = { rtspPathInput = it }, label = { Text("Stream Path (e.g. /live)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp))
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = rtspUserInput, onValueChange = { rtspUserInput = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp))
                            OutlinedTextField(value = rtspPassInput, onValueChange = { rtspPassInput = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val p = rtspPortInput.toIntOrNull()?.coerceIn(1, 65535) ?: 554
                                val normalizedPath = if (rtspPathInput.startsWith("/")) rtspPathInput else "/$rtspPathInput"
                                val authPart = if (rtspUserInput.isNotBlank()) {
                                    val u = URLEncoder.encode(rtspUserInput.trim(), "UTF-8")
                                    val pw = URLEncoder.encode(rtspPassInput, "UTF-8")
                                    if (rtspPassInput.isNotEmpty()) "$u:$pw@" else "$u@"
                                } else ""
                                onOpenRtspExternal("rtsp://$authPart${device.ip}:$p$normalizedPath")
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Test Stream in External Player")
                        }
                    }
                }
            }

            // 6. Tailored Category Self-Audit Checklist
            item(key = "checklist") {
                val checklistTitle = when {
                    device.isGateway -> "Router Hardening Checklist"
                    device.cameraBrandHint != null -> "${device.cameraBrandHint} Security Checklist"
                    else -> "${device.category.displayLabel} Security Checklist"
                }
                SectionCard(title = checklistTitle) {
                    val total = device.checklist.size.coerceAtLeast(1)
                    val done = device.completedChecklistCount
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("$done of $total checks verified", style = MaterialTheme.typography.labelMedium, color = if (done == total) AuditColors.Emerald else AuditColors.TextSecondary)
                        Text("${(done * 100) / total}%", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total.toFloat() },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AuditColors.Emerald,
                        trackColor = AuditColors.SurfaceElevated
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        device.checklist.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (item.checked) AuditColors.EmeraldMuted.copy(alpha = 0.4f) else AuditColors.SurfaceElevated,
                                modifier = Modifier.fillMaxWidth().clickable { onToggleChecklistItem(item.id) }
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                                    Checkbox(
                                        checked = item.checked,
                                        onCheckedChange = { onToggleChecklistItem(item.id) },
                                        colors = CheckboxDefaults.colors(checkedColor = AuditColors.Emerald, uncheckedColor = AuditColors.TextMuted)
                                    )
                                    Column(modifier = Modifier.padding(top = 6.dp, end = 8.dp)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = if (item.checked) AuditColors.Emerald else AuditColors.TextPrimary)
                                        Spacer(Modifier.height(2.dp))
                                        Text(item.description, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 7. Device Alias, Owner, Room & Personal Notes
            item(key = "custom_notes") {
                SectionCard(title = "Owner, Room & Audit Notes") {
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = ownerLabel, onValueChange = { ownerLabel = it }, label = { Text("Owner") }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp))
                        OutlinedTextField(value = locationRoom, onValueChange = { locationRoom = it }, label = { Text("Room / Location") }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = userNotes, onValueChange = { userNotes = it }, label = { Text("Notes (firmware version, VLAN, etc.)") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveDeviceDetails(customLabel, ownerLabel, locationRoom, userNotes) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Offline")
                        }
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            border = BorderStroke(1.dp, AuditColors.Coral.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete device history", tint = AuditColors.Coral, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            containerColor = AuditColors.Surface,
            title = { Text("Select Device Category", color = AuditColors.TextPrimary) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        TextButton(
                            onClick = {
                                onUpdateCategory(null)
                                showCategoryPicker = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Reset to Automatic Detection", color = AuditColors.Cyan)
                        }
                    }
                    items(DeviceCategory.selectableCategories.size) { i ->
                        val cat = DeviceCategory.selectableCategories[i]
                        TextButton(
                            onClick = {
                                onUpdateCategory(cat)
                                showCategoryPicker = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (cat == device.category) "✓ ${cat.displayLabel}" else cat.displayLabel,
                                color = if (cat == device.category) AuditColors.Emerald else AuditColors.TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("Close") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = AuditColors.Surface,
            title = { Text("Delete Device History?", color = AuditColors.Coral) },
            text = { Text("Remove saved alias, trust label, checklist progress, IP/MAC history, and timeline notes for ${device.displayName}?", color = AuditColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDeviceHistory()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Coral, contentColor = Color.White)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted, modifier = Modifier.width(125.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
    }
}
