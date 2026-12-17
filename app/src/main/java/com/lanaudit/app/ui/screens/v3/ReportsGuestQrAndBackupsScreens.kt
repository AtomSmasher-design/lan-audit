package com.lanaudit.app.ui.screens.v3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.os.StatFs
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.security.CategoryExportStatus
import com.lanaudit.app.export.RedactedReportModel
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.inventory.WifiQrSecurityType
import com.lanaudit.app.ui.ExportKind
import com.lanaudit.app.ui.GuestWifiExportPayload
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportsAndGuestQrScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onRequestExport: (ExportKind) -> Unit,
    onBuildRedactionPreview: () -> RedactedReportModel,
    onRequestGuestWifiPdfExport: (GuestWifiExportPayload) -> Unit
) {
    var pendingRedactedKind by remember { mutableStateOf<ExportKind?>(null) }

    // Transient in-memory state ONLY for Guest Wi-Fi QR (never persisted, cleared on exit or Clear button)
    var guestTitle by remember { mutableStateOf("Guest Wi-Fi Access") }
    var guestSsid by remember { mutableStateOf("") }
    var guestPassword by remember { mutableStateOf("") }
    var guestSecurity by remember { mutableStateOf(WifiQrSecurityType.WPA) }
    var guestHidden by remember { mutableStateOf(false) }
    var guestExpiryNote by remember { mutableStateOf("") }
    var showExportCredentialWarn by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            guestSsid = ""
            guestPassword = ""
        }
    }

    val previewQrBitmap = remember(guestSsid, guestPassword, guestSecurity, guestHidden) {
        val payload = QrCodeEngine.buildGuestWifiQrPayload(guestSsid, guestPassword, guestSecurity, guestHidden).getOrNull()
        payload?.let { runCatching { QrCodeEngine.renderQrBitmap(it, 340) }.getOrNull() }
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Reports, Redaction & Guest Wi-Fi QR", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "rep_audit") {
                V3Card(title = "Network Security Audit Exports (Storage Access Framework)") {
                    Text(
                        text = "Redacted reports use an allow-listed schema removing SSIDs, BSSIDs, MACs, IPs, hostnames, banners, owners, and notes. Personal Asset Register items are NEVER included in network audit reports.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onRequestExport(ExportKind.PDF_FULL) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                        ) { Text("A4 PDF Report", maxLines = 1) }
                        OutlinedButton(
                            onClick = { pendingRedactedKind = ExportKind.PDF_REDACTED },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, AuditColors.Emerald.copy(alpha = 0.6f))
                        ) { Text("Redacted PDF", color = AuditColors.Emerald, maxLines = 1) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRequestExport(ExportKind.CSV_FULL) }, modifier = Modifier.weight(1f)) { Text("CSV", maxLines = 1) }
                        OutlinedButton(onClick = { pendingRedactedKind = ExportKind.CSV_REDACTED }, modifier = Modifier.weight(1f)) { Text("Redacted CSV", maxLines = 1) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRequestExport(ExportKind.JSON_FULL) }, modifier = Modifier.weight(1f)) { Text("Full JSON", maxLines = 1) }
                        OutlinedButton(onClick = { pendingRedactedKind = ExportKind.JSON_REDACTED }, modifier = Modifier.weight(1f)) { Text("Redacted JSON", maxLines = 1) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRequestExport(ExportKind.ISP_RELIABILITY_PDF) }, modifier = Modifier.weight(1f)) { Text("ISP Outage PDF", maxLines = 1) }
                        OutlinedButton(onClick = { onRequestExport(ExportKind.ISP_RELIABILITY_CSV) }, modifier = Modifier.weight(1f)) { Text("ISP Outage CSV", maxLines = 1) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRequestExport(ExportKind.ISP_DOSSIER_PDF) }, modifier = Modifier.weight(1f)) { Text("ISP Dossier PDF", maxLines = 1) }
                        OutlinedButton(onClick = { onRequestExport(ExportKind.INCIDENT_REDACTED_JSON) }, modifier = Modifier.weight(1f)) { Text("Redacted Incidents", maxLines = 1) }
                    }
                    OutlinedButton(onClick = { onRequestExport(ExportKind.REDACTED_DIAGNOSTICS_BUNDLE) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Redacted Diagnostics & Health Bundle (.txt)")
                    }
                }
            }

            item(key = "guest_wifi_qr") {
                V3Card(title = "Local Guest Wi-Fi QR Generator (Transient Memory Only)", borderColor = AuditColors.Purple.copy(alpha = 0.45f)) {
                    Text(
                        text = "Generates a standards-compliant Wi-Fi QR entirely offline in temporary memory. Passwords are NEVER saved to disk, logged, or uploaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    OutlinedTextField(value = guestTitle, onValueChange = { guestTitle = it }, label = { Text("Card Display Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = guestSsid, onValueChange = { guestSsid = it }, label = { Text("Guest Network SSID*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WifiQrSecurityType.entries.forEach { sec ->
                            FilterChip(selected = guestSecurity == sec, onClick = { guestSecurity = sec }, label = { Text(sec.displayLabel, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    if (guestSecurity != WifiQrSecurityType.NOPASS) {
                        OutlinedTextField(
                            value = guestPassword,
                            onValueChange = { guestPassword = it },
                            label = { Text("Guest Wi-Fi Password*") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Hidden SSID", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Switch(checked = guestHidden, onCheckedChange = { guestHidden = it })
                    }
                    OutlinedTextField(
                        value = guestExpiryNote,
                        onValueChange = { guestExpiryNote = it },
                        label = { Text("Optional Rotation Reminder (e.g. Rotate Sunday)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (guestExpiryNote.isNotBlank()) {
                        Text(
                            text = "Reminder notice: Printing a date reminder does NOT automatically revoke guest Wi-Fi access — change the passphrase on your router when guests leave.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.Amber
                        )
                    }

                    previewQrBitmap?.let { bmp ->
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Guest Wi-Fi QR Preview",
                                    modifier = Modifier.size(196.dp).padding(10.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showExportCredentialWarn = true },
                            enabled = previewQrBitmap != null,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Purple, contentColor = Color(0xFF170B33))
                        ) {
                            Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export A4 Card", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                guestSsid = ""
                                guestPassword = ""
                                guestExpiryNote = ""
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear Secrets", maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    pendingRedactedKind?.let { kind ->
        val preview = remember(kind) { onBuildRedactionPreview() }
        AlertDialog(
            onDismissRequest = { pendingRedactedKind = null },
            containerColor = AuditColors.Surface,
            title = { Text("Redaction Preview (Strict Allow-List)", color = AuditColors.Emerald) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Pseudonymised identifiers only — zero raw SSIDs, BSSIDs, IPs, MACs, or notes:", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    preview.previewSummaryLines.forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { val k = kind; pendingRedactedKind = null; onRequestExport(k) }) {
                    Text("Export Redacted File", color = AuditColors.Emerald)
                }
            },
            dismissButton = { TextButton(onClick = { pendingRedactedKind = null }) { Text("Cancel") } }
        )
    }

    if (showExportCredentialWarn) {
        AlertDialog(
            onDismissRequest = { showExportCredentialWarn = false },
            containerColor = AuditColors.Surface,
            title = { Text("Security Warning — Export Contains Wi-Fi Password", color = AuditColors.Amber) },
            text = {
                Text(
                    "The exported Guest Wi-Fi Access Card PDF embeds your guest SSID and password in both readable text and QR format. Store or share it strictly with trusted guests and rotate your guest passphrase afterwards.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showExportCredentialWarn = false
                    onRequestGuestWifiPdfExport(
                        GuestWifiExportPayload(
                            displayTitle = guestTitle,
                            ssid = guestSsid,
                            password = guestPassword.toCharArray(),
                            security = guestSecurity,
                            hidden = guestHidden,
                            expiryReminderNote = guestExpiryNote
                        )
                    )
                }) { Text("Save A4 Card PDF", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showExportCredentialWarn = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupsRecoveryScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onEstimateBackupBytes: suspend (SelectiveBackupOptions) -> Long,
    onExportEncryptedBackup: (CharArray, SelectiveBackupOptions) -> Unit,
    onCancelBackup: () -> Unit,
    onRequestBackupPreview: (CharArray) -> Unit,
    onConfirmPendingRestore: (RestoreMode) -> Unit,
    onCancelPendingRestore: () -> Unit
) {
    val context = LocalContext.current
    var incProfiles by remember { mutableStateOf(true) }
    var incDevices by remember { mutableStateOf(true) }
    var incHistory by remember { mutableStateOf(true) }
    var incOutages by remember { mutableStateOf(true) }
    var incSurveys by remember { mutableStateOf(true) }
    var incAssets by remember { mutableStateOf(true) }
    var incMaint by remember { mutableStateOf(true) }
    var incPower by remember { mutableStateOf(true) }
    var backupPass by remember { mutableStateOf("") }
    var backupConfirm by remember { mutableStateOf("") }
    var restorePass by remember { mutableStateOf("") }
    var estimatedBytes by remember { mutableStateOf<Long?>(null) }
    var selectedRestoreMode by remember(uiState.pendingBackupPreview) { mutableStateOf(RestoreMode.MERGE_KEEP_LOCAL) }
    var showFullReplaceConfirm by remember { mutableStateOf(false) }

    val currentOptions = SelectiveBackupOptions(
        includeProfilesAndBaselines = incProfiles,
        includeDevicePrefs = incDevices,
        includeHistoryAndTimeline = incHistory,
        includeOutagesAndVpn = incOutages,
        includeSurveysAndWifi = incSurveys,
        includeAssets = incAssets,
        includeMaintenanceAndBroadband = incMaint,
        includePowerAndPrefs = incPower
    )
    LaunchedEffect(currentOptions, uiState.totalStorageBytes) {
        estimatedBytes = runCatching { onEstimateBackupBytes(currentOptions) }.getOrNull()
    }
    val freeMb = remember {
        runCatching { StatFs(context.filesDir.absolutePath).availableBytes / (1024L * 1024L) }.getOrNull()
    }
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Portable Backups & Safe Recovery", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "bak_status") {
                V3Card(title = "Portable Container & Delivery Status", borderColor = AuditColors.Emerald.copy(alpha = 0.45f)) {
                    V3KeyVal("Container Format", "LAB4 • PBKDF2-SHA256 (210k) + Chunked AES-256-GCM + SHA-256")
                    V3KeyVal("Includes Attachments", "Yes — referenced photos, receipts & floor plans re-encrypted on restore")
                    V3KeyVal("Compatibility", "Reads LAB2 (v2.0.0), LAB3 (v2.0.1/v3.0.0) & LAB4 (v3.0.1+)")
                    V3KeyVal("Delivery State", uiState.lastBackupDeliveryState.displayLabel)
                    V3KeyVal("Last Written", uiState.lastBackupWrittenEpochMs?.let { fmt.format(Date(it)) } ?: "Never written")
                    V3KeyVal("Last Verified Read-Back", uiState.lastBackupVerifiedEpochMs?.let { fmt.format(Date(it)) } ?: "Not verified yet")
                    if (uiState.lastBackupStatusNote.isNotBlank()) {
                        Text(uiState.lastBackupStatusNote, style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan)
                    }
                    Text(
                        text = "Success is recorded ONLY after write, flush, close, and read-back verification succeed. Saved strictly to the destination you manually select via SAF.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                }
            }

            if (uiState.backupInProgress) {
                item(key = "bak_progress") {
                    V3Card(title = "Backup / Verification In Progress", borderColor = AuditColors.Cyan) {
                        LinearProgressIndicator(
                            progress = { uiState.backupProgressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = onCancelBackup, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancel Operation", color = AuditColors.Coral)
                        }
                    }
                }
            }

            item(key = "bak_create") {
                V3Card(title = "Create Full or Selective Portable Backup (LAB4)") {
                    BackupCheckRow("Network Profiles, Baselines & Router Checks", incProfiles) { incProfiles = it }
                    BackupCheckRow("Device Aliases, Trust, Notes & Checklists", incDevices) { incDevices = it }
                    BackupCheckRow("Audit History, Timeline, Faults & Alerts", incHistory) { incHistory = it }
                    BackupCheckRow("Outage History, Monitoring Spans & VPN Logs", incOutages) { incOutages = it }
                    BackupCheckRow("Wi-Fi Surveys, Heatmaps, Floor Plans & Samples", incSurveys) { incSurveys = it }
                    BackupCheckRow("Personal Assets, Encrypted Photos & Receipts", incAssets) { incAssets = it }
                    BackupCheckRow("Router Maintenance & Broadband Plan", incMaint) { incMaint = it }
                    BackupCheckRow("Power Resilience & App Preferences", incPower) { incPower = it }

                    estimatedBytes?.let { est ->
                        Text(
                            text = "Estimated size: %.1f KB • Free device storage: %s MB • %s".format(
                                est / 1024.0,
                                freeMb?.toString() ?: "?",
                                if (currentOptions.isSelective) "Selective backup" else "Complete backup"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = AuditColors.Cyan
                        )
                    }

                    OutlinedTextField(
                        value = backupPass,
                        onValueChange = { backupPass = it },
                        label = { Text("Passphrase (min 8 characters)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = backupConfirm,
                        onValueChange = { backupConfirm = it },
                        label = { Text("Confirm Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val pw = backupPass.toCharArray()
                            backupPass = ""
                            backupConfirm = ""
                            onExportEncryptedBackup(pw, currentOptions)
                        },
                        enabled = !uiState.backupInProgress && backupPass.length >= 8 && backupPass == backupConfirm,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Emerald, contentColor = Color(0xFF041A13))
                    ) { Text("Create Portable Backup (.labak)") }
                }
            }

            item(key = "bak_restore") {
                V3Card(title = "Verify & Preview Before Restore (Merge By Default)") {
                    Text(
                        text = "Restores default to safe Merge so excluded local categories are never wiped and existing records are preserved unless explicitly resolved. Local biometric lock and offline privacy guards are never weakened.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = restorePass,
                        onValueChange = { restorePass = it },
                        label = { Text("Backup Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            val pw = restorePass.toCharArray()
                            restorePass = ""
                            onRequestBackupPreview(pw)
                        },
                        enabled = !uiState.backupInProgress && restorePass.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Select .labak File & Verify Preview") }
                }
            }
        }
    }

    uiState.pendingBackupPreview?.let { preview ->
        val allowFullReplace = preview.isCompleteBackup && !preview.hasMissingAttachments
        LaunchedEffect(preview.inputSha256, allowFullReplace) {
            if (!allowFullReplace && selectedRestoreMode == RestoreMode.FULL_REPLACE) {
                selectedRestoreMode = RestoreMode.MERGE_KEEP_LOCAL
            }
        }
        AlertDialog(
            onDismissRequest = onCancelPendingRestore,
            containerColor = AuditColors.Surface,
            title = { Text("Verified Backup Preview (LAB${preview.formatVersion})", color = AuditColors.Emerald) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.height(380.dp)) {
                    item {
                        Text(
                            text = "AES-256-GCM & SHA-256 verified • Created by v${preview.appVersionName} on ${if (preview.createdAtEpochMs > 0) fmt.format(Date(preview.createdAtEpochMs)) else "Unknown"} • Schema v${preview.schemaVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.Emerald
                        )
                        Text(
                            text = "Attachments bundled: ${preview.attachmentsInArchiveCount}" +
                                if (preview.missingLegacyAttachmentIds.isNotEmpty()) " • Missing legacy attachments: ${preview.missingLegacyAttachmentIds.size}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (preview.missingLegacyAttachmentIds.isNotEmpty()) AuditColors.Amber else AuditColors.Cyan
                        )
                        Text(
                            text = "Summary: +${preview.totalAdditions} additions • ${preview.totalConflicts} conflicts • ${preview.totalPreservedLocal} local-only preserved",
                            style = MaterialTheme.typography.labelSmall,
                            color = AuditColors.TextPrimary
                        )
                    }
                    item {
                        Text("Category Breakdown:", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        preview.categoryDiffs.forEach { d ->
                            val statusTag = when (d.status) {
                                CategoryExportStatus.INCLUDED -> "+${d.additions} new, ${d.conflictsOrUpdates} overlap, ${d.preservedLocalOnly} kept"
                                CategoryExportStatus.EXCLUDED -> "EXCLUDED (local ${d.preservedLocalOnly} preserved)"
                                CategoryExportStatus.EMPTY -> "EMPTY in backup (local ${d.preservedLocalOnly} preserved on merge)"
                                CategoryExportStatus.LEGACY_UNKNOWN -> "LEGACY UNKNOWN (local ${d.preservedLocalOnly} preserved)"
                            }
                            Text("• ${d.category.displayLabel}: $statusTag", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        }
                    }
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("Restore Mode:", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        val availableModes = if (allowFullReplace) {
                            listOf(RestoreMode.MERGE_KEEP_LOCAL, RestoreMode.MERGE_PREFER_BACKUP, RestoreMode.FULL_REPLACE)
                        } else {
                            listOf(RestoreMode.MERGE_KEEP_LOCAL, RestoreMode.MERGE_PREFER_BACKUP)
                        }
                        availableModes.forEach { m ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedRestoreMode == m, onClick = { selectedRestoreMode = m })
                                Text(
                                    text = m.displayLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (m == RestoreMode.FULL_REPLACE) AuditColors.Coral else AuditColors.TextPrimary
                                )
                            }
                        }
                        if (!allowFullReplace) {
                            Text(
                                text = preview.incompleteReason
                                    ?: "Full replacement disabled: this backup is selective, legacy, or missing referenced attachments. Safe Merge preserves valid local data and omits dangling links.",
                                style = MaterialTheme.typography.labelSmall,
                                color = AuditColors.Amber
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (selectedRestoreMode == RestoreMode.FULL_REPLACE) {
                        showFullReplaceConfirm = true
                    } else {
                        onConfirmPendingRestore(selectedRestoreMode)
                    }
                }) { Text(if (selectedRestoreMode == RestoreMode.FULL_REPLACE) "Full Replace..." else "Confirm Merge", color = AuditColors.Emerald) }
            },
            dismissButton = {
                TextButton(onClick = onCancelPendingRestore) { Text("Cancel (Keep Current Data)") }
            }
        )
    }

    if (showFullReplaceConfirm) {
        AlertDialog(
            onDismissRequest = { showFullReplaceConfirm = false },
            containerColor = AuditColors.Surface,
            title = { Text("Confirm Full Database Replacement?", color = AuditColors.Coral) },
            text = {
                Text(
                    "Full replacement replaces local categories with this complete LAB4 backup. An encrypted pre-restore rollback copy will be saved first, and local biometric lock / offline privacy settings remain protected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showFullReplaceConfirm = false
                    onConfirmPendingRestore(RestoreMode.FULL_REPLACE)
                }) { Text("Replace Now", color = AuditColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showFullReplaceConfirm = false }) { Text("Back to Merge") }
            }
        )
    }
}

@Composable
private fun BackupCheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
    }
}
