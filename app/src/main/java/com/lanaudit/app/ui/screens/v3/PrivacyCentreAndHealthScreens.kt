package com.lanaudit.app.ui.screens.v3

import android.os.Build
import android.os.StatFs
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import com.lanaudit.app.ui.theme.LocalReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PermissionExplainer(
    val permission: String,
    val scope: String,
    val whyNeeded: String
)

private val LAN_AUDIT_PERMISSIONS = listOf(
    PermissionExplainer("INTERNET", "Core", "Used strictly for local private-LAN port/banner/mDNS/SSDP inspection, the manufacturer search you can switch off in Settings, and opt-in external diagnostics (disabled by default). Zero telemetry."),
    PermissionExplainer("ACCESS_NETWORK_STATE", "Core", "Reads active transport (Wi-Fi/Cellular/VPN), IPv4/IPv6 routes, gateway IP, DNS servers, Private DNS, and Android validation state."),
    PermissionExplainer("ACCESS_WIFI_STATE", "Core", "Reads local Wi-Fi signal strength (RSSI), frequency, link speed, and security mode."),
    PermissionExplainer("CHANGE_WIFI_MULTICAST_STATE", "Core", "Allows receiving local mDNS and SSDP discovery replies on your own LAN during an active audit."),
    PermissionExplainer("ACCESS_FINE_LOCATION / COARSE", "Optional", "Required by Android 10+ ONLY if you want to display your Wi-Fi SSID/BSSID or nearby Wi-Fi channel congestion. Never transmits GPS coordinates."),
    PermissionExplainer("POST_NOTIFICATIONS", "Optional", "Only requested on Android 13+ if you turn on optional Passive Network Change Monitoring."),
    PermissionExplainer("FOREGROUND_SERVICE / SPECIAL_USE", "Optional", "Only active while you explicitly run Passive Network Change Monitoring via Android NetworkCallback. Stops completely when disabled.")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyCentreScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onLockNow: () -> Unit,
    onClearTempDiagnostics: () -> Unit,
    onClearExportCache: () -> Unit,
    onClearNotificationHistory: () -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDeleteAllData: () -> Unit,
    onOpenPrivacyInfo: () -> Unit,
    onEnableMemoryOnlyMode: () -> Unit,
    onRetryEncryptedPersistence: () -> Unit
) {
    var permQuery by remember { mutableStateOf("") }
    var showConfirmDeleteAll by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    val filteredPerms = remember(permQuery) {
        val q = permQuery.trim().lowercase()
        if (q.isEmpty()) LAN_AUDIT_PERMISSIONS else LAN_AUDIT_PERMISSIONS.filter {
            it.permission.lowercase().contains(q) || it.whyNeeded.lowercase().contains(q) || it.scope.lowercase().contains(q)
        }
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Personal Privacy Centre", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "priv_posture") {
                V3Card(title = "Privacy & Encryption Posture", borderColor = AuditColors.Emerald.copy(alpha = 0.45f)) {
                    V3KeyVal("Database Encryption", uiState.storageSummary)
                    V3KeyVal("Android Keystore", if (EncryptedStoreCipher.isKeystoreAvailable()) "Available (Hardware/TEE backed)" else "Unavailable")
                    V3KeyVal("Biometric / Device Lock", if (uiState.privacySettings.biometricLockEnabled) "Enabled (${uiState.privacySettings.autoLockTimeout.displayLabel})" else "Disabled")
                    V3KeyVal("Screenshot Protection", if (uiState.privacySettings.screenshotProtectionEnabled) "Active (FLAG_SECURE)" else "Off")
                    V3KeyVal("Android Cloud / Device Backup", "Explicitly Excluded (allowBackup=false)")
                    V3KeyVal("Passive Monitoring", if (uiState.isMonitoringRunning) "Active (User Enabled)" else "Stopped (Off by default)")
                    V3KeyVal("Lock-Screen Notifications", "Privacy-safe generic text only")
                    V3KeyVal("Optional Internet Checks", if (uiState.privacySettings.masterBlockAllExternalChecks) "Blocked by Master Kill-Switch (Strict Offline)" else if (uiState.privacySettings.onlineDiagnosticsEnabled) "Opted in by user (Explicit action only)" else "Disabled (Offline mode)")
                    V3KeyVal("Online Manufacturer Search", if (uiState.privacySettings.manufacturerSearchActive) "On (MAC prefix only, maclookup.app)" else "Off")
                    V3KeyVal("Last Verified Backup", uiState.lastBackupVerifiedEpochMs?.let { fmt.format(Date(it)) } ?: uiState.lastBackupDeliveryState.displayLabel)
                    V3KeyVal("Last Written Backup", uiState.lastBackupWrittenEpochMs?.let { fmt.format(Date(it)) } ?: "Never")
                    V3KeyVal("Last Verified DB Write", uiState.lastSuccessfulSaveEpochMs?.let { fmt.format(Date(it)) } ?: "Not recorded yet")

                    if (uiState.persistenceBlocked || uiState.memoryOnlyMode) {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetryEncryptedPersistence, modifier = Modifier.weight(1f)) { Text("Retry Keystore") }
                            if (!uiState.memoryOnlyMode) {
                                OutlinedButton(onClick = onEnableMemoryOnlyMode, modifier = Modifier.weight(1f)) { Text("Memory-Only") }
                            }
                        }
                    }
                    if (uiState.privacySettings.biometricLockEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onLockNow,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Amber, contentColor = Color(0xFF1F1400))
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lock LAN Audit Now")
                        }
                    }
                }
            }

            item(key = "priv_storage") {
                V3Card(title = "Stored Private Data Breakdown") {
                    V3KeyVal("Private Storage Used", "%.1f KB".format(uiState.totalStorageBytes / 1024.0))
                    V3KeyVal("Saved Network Profiles", "${uiState.networkProfiles.size}")
                    V3KeyVal("Known Device Prefs / Active", "${uiState.devices.size} in view")
                    V3KeyVal("Historical Audits", "${uiState.history.size}")
                    V3KeyVal("Personal Assets / Encrypted Files", "${uiState.personalAssets.size} assets • ${uiState.attachmentCount} encrypted files")
                    V3KeyVal("Outage Events / Wi-Fi Samples", "${uiState.outageEvents.size} outages • ${uiState.wifiSamples.size} samples")
                    V3KeyVal("Notification Inbox Records", "${uiState.notificationEvents.size}")

                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onClearTempDiagnostics, modifier = Modifier.weight(1f)) { Text("Clear Temp Diag", maxLines = 1) }
                        OutlinedButton(onClick = onClearExportCache, modifier = Modifier.weight(1f)) { Text("Clear Cache", maxLines = 1) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onClearNotificationHistory, modifier = Modifier.weight(1f)) { Text("Clear Alerts", maxLines = 1) }
                        OutlinedButton(onClick = onOpenPrivacyInfo, modifier = Modifier.weight(1f)) { Text("What Is Stored", maxLines = 1) }
                    }

                    if (uiState.networkProfiles.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Delete Individual Network Profile:", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                        uiState.networkProfiles.forEach { prof ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(prof.name, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                TextButton(onClick = { onDeleteProfile(prof.id) }) { Text("Delete", color = AuditColors.Coral) }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Note: Deleting records below removes data stored inside LAN Audit's private encrypted app storage only. Any PDF, CSV, JSON, or .labak files you previously exported via Android's file picker remain in the external folders you chose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showConfirmDeleteAll = true },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, AuditColors.Coral.copy(alpha = 0.7f))
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = AuditColors.Coral, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete All Application Data & Attachments", color = AuditColors.Coral)
                    }
                }
            }

            item(key = "priv_perms_hdr") {
                V3Card(title = "Permission Explainer (Zero Unnecessary Privileges)") {
                    OutlinedTextField(
                        value = permQuery,
                        onValueChange = { permQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted) },
                        placeholder = { Text("Search permissions...", style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    filteredPerms.forEach { p ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = AuditColors.SurfaceElevated
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.permission, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = AuditColors.Cyan)
                                    StatusPill(p.scope, if (p.scope == "Core") AuditColors.Emerald else AuditColors.Amber, AuditColors.Surface)
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(p.whyNeeded, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { showConfirmDeleteAll = false },
            containerColor = AuditColors.Surface,
            title = { Text("Delete All Application Data?", color = AuditColors.Coral) },
            text = {
                Text(
                    "This permanently erases all profiles, baselines, audit history, personal assets, encrypted photos/receipts/floor plans, outage logs, and resets the Android Keystore encryption key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showConfirmDeleteAll = false; onDeleteAllData() }) {
                    Text("Delete Everything", color = AuditColors.Coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDeleteAll = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppHealthSelfTestScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onRunSelfTest: () -> Unit,
    onShareDiagnosticReport: (String) -> Unit,
    onExportRedactedBundle: () -> Unit = {},
    buildReportText: () -> String
) {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }
    val pkgInfo = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    }
    val freeMb = remember {
        runCatching {
            val sf = StatFs(context.filesDir.absolutePath)
            sf.availableBytes / (1024L * 1024L)
        }.getOrNull()
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Application Health & Self-Test", style = MaterialTheme.typography.titleMedium) },
                actions = {
                    IconButton(onClick = { onShareDiagnosticReport(buildReportText()) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share privacy-safe diagnostics", tint = AuditColors.Cyan)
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
            item(key = "health_meta") {
                V3Card(title = "Internal Runtime Diagnostics") {
                    V3KeyVal("Application Version", "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
                    V3KeyVal("Build Type / Package", "${BuildConfig.BUILD_TYPE} • ${context.packageName}")
                    V3KeyVal("Installation Source", uiState.installSourceLabel)
                    V3KeyVal("Signing SHA-256", uiState.signingSha256Fingerprint.take(35) + if (uiState.signingSha256Fingerprint.length > 35) "…" else "")
                    V3KeyVal("First Installed", pkgInfo?.firstInstallTime?.let { fmt.format(Date(it)) } ?: "Unavailable")
                    V3KeyVal("Last Updated", pkgInfo?.lastUpdateTime?.let { fmt.format(Date(it)) } ?: "Unavailable")
                    V3KeyVal("Android Runtime", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    V3KeyVal("Database Schema / Integrity", "Schema v${com.lanaudit.app.data.BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION} • ${uiState.storageHealth.name}")
                    V3KeyVal("Backup Format Compatibility", "Reads LAB2, LAB3 & Portable LAB4 (with attachments)")
                    V3KeyVal("Last Verified Backup", uiState.lastBackupVerifiedEpochMs?.let { fmt.format(Date(it)) } ?: uiState.lastBackupDeliveryState.displayLabel)
                    V3KeyVal("External Diagnostics Policy", if (uiState.privacySettings.masterBlockAllExternalChecks) "Master Blocked (Offline-Only)" else if (uiState.privacySettings.onlineDiagnosticsEnabled) "User Opt-In Active" else "Off by Default")
                    V3KeyVal("Offline OUI Database", "${OuiDatabase.metadata.version} (${OuiDatabase.metadata.entryCount} prefixes)")
                    V3KeyVal("App Storage / Free Space", "%.1f KB used • %s MB free".format(uiState.totalStorageBytes / 1024.0, freeMb?.toString() ?: "?"))
                    V3KeyVal("Shizuku Bridge State", uiState.shizukuState.name)
                    V3KeyVal("Passive Monitoring", if (uiState.isMonitoringRunning) "Running (${uiState.monitoringSettings.batteryMode.displayLabel})" else "Stopped")
                    V3KeyVal("Last Verified DB Write", uiState.lastSuccessfulSaveEpochMs?.let { fmt.format(Date(it)) } ?: "None yet")
                }
            }

            item(key = "selftest_ctrl") {
                V3Card(title = "Isolated Live Self-Test Suite (${com.lanaudit.app.diagnostics.AppSelfTestRunner.CHECK_COUNT} Checks)") {
                    Text(
                        text = "Runs live verification of ephemeral AES-256-GCM crypto, atomic persistence, portable LAB4 backup + fresh-key restore, attachment stage/rollback recovery, baseline matching, security scoring, redaction canaries, QR round-trip, honest 80% outage maths, diagnostic and power maths, subnet planning and Wi-Fi signal modelling inside an isolated temporary cache folder. Never touches production keys or live records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRunSelfTest,
                        enabled = !uiState.isRunningSelfTest,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                    ) {
                        if (uiState.isRunningSelfTest) {
                            if (!LocalReducedMotion.current) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF041420))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Running Isolated Self-Tests...")
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run ${com.lanaudit.app.diagnostics.AppSelfTestRunner.CHECK_COUNT} Isolated Self-Tests")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onExportRedactedBundle, modifier = Modifier.fillMaxWidth()) {
                        Text("Export Redacted Diagnostics Bundle (.txt)")
                    }
                }
            }

            uiState.selfTestReport?.let { report ->
                item(key = "st_hdr") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Executed ${fmt.format(Date(report.executedAtEpochMs))}",
                            style = MaterialTheme.typography.labelMedium,
                            color = AuditColors.TextSecondary
                        )
                        StatusPill(
                            text = if (report.allPassed) "ALL ${report.results.size} PASSED" else "ISSUES DETECTED",
                            fg = if (report.allPassed) AuditColors.Emerald else AuditColors.Coral,
                            bg = if (report.allPassed) AuditColors.EmeraldMuted else AuditColors.CoralMuted
                        )
                    }
                }
                items(report.results, key = { it.name }) { check ->
                    Surface(shape = RoundedCornerShape(12.dp), color = AuditColors.Surface, border = BorderStroke(1.dp, AuditColors.Border)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(
                                imageVector = if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (check.passed) AuditColors.Emerald else AuditColors.Coral,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(check.name, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Text("${check.durationMs} ms", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted, maxLines = 1, softWrap = false)
                                }
                                Text(check.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun V3Card(
    title: String,
    borderColor: Color = AuditColors.Border,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
            content()
        }
    }
}

@Composable
internal fun V3KeyVal(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(0.55f))
    }
}
