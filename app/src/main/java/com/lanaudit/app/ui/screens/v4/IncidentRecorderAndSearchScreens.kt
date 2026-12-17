package com.lanaudit.app.ui.screens.v4

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lanaudit.app.library.OfflineTroubleshootingLibrary
import com.lanaudit.app.model.IncidentRecord
import com.lanaudit.app.ui.ExportKind
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.SecondaryScreen
import com.lanaudit.app.ui.screens.v3.V3Card
import com.lanaudit.app.ui.screens.v3.V3KeyVal
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncidentRecorderScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onCaptureSnapshot: (title: String, notes: String, recoveryEvidence: String) -> Unit,
    onDeleteIncident: (String) -> Unit,
    onClearAll: () -> Unit,
    onExportRedactedJson: () -> Unit
) {
    var showCaptureDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val enabled = uiState.privacySettings.incidentRecorderEnabled
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    Scaffold(
        containerColor = AuditColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AuditColors.Background,
                    titleContentColor = AuditColors.TextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary)
                    }
                },
                title = { Text("Incident Recorder", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (uiState.incidentRecords.isNotEmpty()) {
                        IconButton(onClick = onExportRedactedJson) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = "Export redacted incidents", tint = AuditColors.Cyan)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                V3Card(title = "Opt-In Encrypted Incident Recorder") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Enable Incident Recorder",
                                style = MaterialTheme.typography.titleSmall,
                                color = AuditColors.TextPrimary
                            )
                            Text(
                                "Saves bounded, encrypted before/after network state, signal, battery, gateway latency, and recovery notes. Never captures packets, browsing activity, or other apps' data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                        }
                        Switch(checked = enabled, onCheckedChange = onToggleEnabled)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showCaptureDialog = true },
                            enabled = enabled,
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 3.dp))
                            Text("Capture Snapshot")
                        }
                        if (uiState.incidentRecords.isNotEmpty()) {
                            OutlinedButton(onClick = onExportRedactedJson) {
                                Text("Redacted JSON")
                            }
                        }
                    }
                }
            }

            if (uiState.incidentRecords.isEmpty()) {
                item {
                    V3Card(title = "Recorded Incidents (0)") {
                        Text(
                            if (enabled) "No incident snapshots saved yet. Tap 'Capture Snapshot' or save directly from Connection Fault Finder."
                            else "Incident Recorder is turned off by default. Enable it above when you wish to log troubleshooting snapshots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Recorded Incidents (${uiState.incidentRecords.size} / 100 max)",
                            style = MaterialTheme.typography.titleSmall,
                            color = AuditColors.TextSecondary
                        )
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text("Clear All", color = AuditColors.Coral)
                        }
                    }
                }
                items(uiState.incidentRecords, key = { it.id }) { rec ->
                    IncidentRecordCard(
                        record = rec,
                        formattedDate = fmt.format(Date(rec.capturedAtEpochMs)),
                        onDelete = { onDeleteIncident(rec.id) }
                    )
                }
            }
        }
    }

    if (showCaptureDialog) {
        var title by remember { mutableStateOf(uiState.latestFaultReport?.classification?.displayLabel ?: "Connectivity Drop") }
        var recovery by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCaptureDialog = false },
            title = { Text("Capture Incident Snapshot") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Records current transport, gateway, DNS, Private DNS, VPN, Wi-Fi RSSI, battery level, and latest gateway probe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Incident title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = recovery,
                        onValueChange = { recovery = it },
                        label = { Text("Recovery evidence (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Private notes (redacted on export)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCaptureSnapshot(title, notes, recovery)
                    showCaptureDialog = false
                }) { Text("Save Encrypted") }
            },
            dismissButton = {
                TextButton(onClick = { showCaptureDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all incident records?") },
            text = { Text("Permanently removes all saved local incident snapshots from the encrypted database.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAll()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Coral, contentColor = Color.White)
                ) { Text("Clear All") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun IncidentRecordCard(
    record: IncidentRecord,
    formattedDate: String,
    onDelete: () -> Unit
) {
    V3Card(title = record.title) {
        V3KeyVal("Captured", formattedDate)
        V3KeyVal("Classification", record.faultClassificationLabel)
        V3KeyVal("Transport", "${record.transportBefore} -> ${record.transportAfter}")
        V3KeyVal("Profile / Gateway", "${record.networkProfileName ?: "Unassigned"} • ${record.gatewayIp ?: "None"}")
        V3KeyVal("DNS / Private DNS", "${record.dnsServers.joinToString(", ").ifBlank { "None" }} • ${record.privateDnsMode}")
        V3KeyVal("VPN / Signal", "${if (record.vpnActive) "Handset VPN Active" else "No Handset VPN"} • ${record.rssiDbm?.let { "$it dBm" } ?: "N/A"}")
        record.batteryPercent?.let { pct ->
            V3KeyVal("Battery", "$pct%${if (record.isCharging == true) " (Charging)" else ""}")
        }
        record.gatewayAvgLatencyMs?.let { avg ->
            V3KeyVal("Gateway Probe", "${avg} ms avg • Loss ${record.gatewayPacketLossPercent ?: 0.0}%")
        }
        if (record.recoveryEvidence.isNotBlank()) {
            V3KeyVal("Recovery", record.recoveryEvidence)
        }
        if (record.notes.isNotBlank()) {
            V3KeyVal("Notes", record.notes)
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = AuditColors.Coral)
                Spacer(Modifier.padding(horizontal = 2.dp))
                Text("Delete", color = AuditColors.Coral)
            }
        }
    }
}

private data class GlobalSearchHit(
    val category: String,
    val title: String,
    val subtitle: String,
    val onOpen: () -> Unit
)

/**
 * Local-only search across tools, offline help guides, registered personal assets,
 * and discovered network devices (Section 4A). Search text is cleared automatically on lock.
 */
@Composable
fun GlobalSearchDialog(
    uiState: LanAuditUiState,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenSecondary: (SecondaryScreen) -> Unit,
    onSelectMainTab: (Int) -> Unit
) {
    val q = uiState.globalSearchQuery.trim().lowercase()

    val toolEntries = remember {
        listOf(
            Triple("Tool", "Diagnose Connection", "Run 4-phase local fault finder") to { onSelectMainTab(2) },
            Triple("Tool", "Compare Network / Baselines", "Compare against trusted network baseline or another profile") to { onOpenSecondary(SecondaryScreen.BaselineComparison) },
            Triple("Tool", "Router Security Audit", "Manual router checklist & hardware identity check") to { onOpenSecondary(SecondaryScreen.RouterDashboard) },
            Triple("Tool", "Incident Recorder", "Opt-in encrypted troubleshooting snapshots") to { onOpenSecondary(SecondaryScreen.IncidentRecorder) },
            Triple("Tool", "VPN Privacy Centre", "Handset vs upstream router VPN expectations") to { onOpenSecondary(SecondaryScreen.VpnPrivacyCentre) },
            Triple("Tool", "Wi-Fi Survey & Floor Plan Heatmap", "Room-by-room RSSI pins and dB comparison") to { onOpenSecondary(SecondaryScreen.WifiSurveyHeatmap) },
            Triple("Tool", "Broadband Cost & ISP Dossier", "Value tracker, Wired vs Wi-Fi stats, A4 PDF dossier") to { onOpenSecondary(SecondaryScreen.BroadbandTracker) },
            Triple("Tool", "Personal Asset Register & QR", "Equipment inventory, warranties & opaque QR labels") to { onOpenSecondary(SecondaryScreen.AssetRegister()) },
            Triple("Tool", "Router Maintenance Log", "Firmware, password rotation dates & maintenance diff") to { onOpenSecondary(SecondaryScreen.RouterMaintenance) },
            Triple("Tool", "Android Handset Security", "Patch age, lock, encryption & guided checks") to { onOpenSecondary(SecondaryScreen.AndroidSecurity) },
            Triple("Tool", "Power & Connectivity Resilience", "Battery mAh/Wh runtime calculator & recovery checklist") to { onOpenSecondary(SecondaryScreen.PowerResilience) },
            Triple("Tool", "Reports & Guest Wi-Fi QR", "Full/redacted PDF, CSV, JSON & offline Guest QR card") to { onOpenSecondary(SecondaryScreen.ReportsAndGuestQr) },
            Triple("Tool", "Encrypted Backups & Recovery", "Portable LAB4 passphrase backups & selective merge restore") to { onOpenSecondary(SecondaryScreen.BackupsRecovery) },
            Triple("Tool", "Privacy Centre", "Encryption state, master external switch & granular delete") to { onOpenSecondary(SecondaryScreen.PrivacyCentre) },
            Triple("Tool", "App Health & Isolated Self-Test", "${com.lanaudit.app.diagnostics.AppSelfTestRunner.CHECK_COUNT} isolated local self-tests & signing fingerprint") to { onOpenSecondary(SecondaryScreen.AppHealth) },
            Triple("Tool", "Settings & Dashboard Layout", "Card order, battery mode, auto-lock & accessibility") to { onOpenSecondary(SecondaryScreen.Settings) }
        )
    }

    val hits = remember(q, uiState.devices, uiState.personalAssets) {
        val out = mutableListOf<GlobalSearchHit>()
        toolEntries.forEach { (meta, action) ->
            if (q.isEmpty() || meta.second.lowercase().contains(q) || meta.third.lowercase().contains(q)) {
                out += GlobalSearchHit(meta.first, meta.second, meta.third, action)
            }
        }
        if (q.isNotEmpty()) {
            uiState.devices.filter { d ->
                d.displayName.lowercase().contains(q) ||
                    d.ip.lowercase().contains(q) ||
                    (d.vendor?.lowercase()?.contains(q) == true) ||
                    d.locationRoom.lowercase().contains(q)
            }.take(8).forEach { d ->
                out += GlobalSearchHit("Device", d.displayName, "${d.ip} • ${d.category.displayLabel} • ${d.trust.displayLabel}") {
                    onOpenSecondary(SecondaryScreen.DeviceDetail(d.id))
                }
            }
            uiState.personalAssets.filter { a ->
                a.name.lowercase().contains(q) ||
                    a.manufacturer.lowercase().contains(q) ||
                    a.model.lowercase().contains(q) ||
                    a.room.lowercase().contains(q)
            }.take(8).forEach { a ->
                out += GlobalSearchHit("Asset", a.name, "${a.category.displayLabel}${if (a.room.isNotBlank()) " • ${a.room}" else ""}") {
                    onOpenSecondary(SecondaryScreen.AssetRegister(highlightedAssetId = a.id))
                }
            }
            OfflineTroubleshootingLibrary.search(q).take(8).forEach { art ->
                out += GlobalSearchHit("Help Guide", art.title, art.category) {
                    onOpenSecondary(SecondaryScreen.OfflineHelp(initialArticleId = art.id))
                }
            }
        }
        out
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search LAN Audit (Local Only)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = uiState.globalSearchQuery,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Search tools, 26 help guides, devices, assets...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (uiState.globalSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hits.isEmpty()) {
                        item {
                            Text("No local matches found.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        }
                    } else {
                        items(hits) { hit ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = AuditColors.SurfaceElevated,
                                border = BorderStroke(1.dp, AuditColors.Border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onDismiss()
                                        hit.onOpen()
                                    }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        "${hit.category.uppercase()} • ${hit.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AuditColors.TextPrimary
                                    )
                                    Text(hit.subtitle, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
