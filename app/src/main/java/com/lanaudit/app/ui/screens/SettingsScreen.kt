package com.lanaudit.app.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.DashboardCardId
import com.lanaudit.app.model.MonitoringBatteryMode
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.security.AutoLockTimeout
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: LanAuditUiState,
    canAuthenticateDevice: Boolean,
    onBack: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onOpenBaselineComparison: () -> Unit,
    onToggleDashboardCard: (DashboardCardId) -> Unit,
    onMoveDashboardCard: (DashboardCardId, Boolean) -> Unit,
    onResetDashboardPrefs: () -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onUpdateMonitoringSettings: ((MonitoringSettings) -> MonitoringSettings) -> Unit,
    onUpdatePrivacySettings: ((AppPrivacySettings) -> AppPrivacySettings) -> Unit,
    onSetManufacturerSearch: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onEnableMemoryOnlyMode: () -> Unit,
    onRetryEncryptedPersistence: () -> Unit,
    onOpenPrivacyInfo: () -> Unit,
    onDeleteAllData: () -> Unit
) {
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var showEnableLockWarning by remember { mutableStateOf(false) }

    val privacy = uiState.privacySettings
    val mon = uiState.monitoringSettings
    val dash = uiState.dashboardPrefs
    val orderedDashCards = remember(dash.cardOrder) { (dash.cardOrder + DashboardCardId.entries).distinct() }
    val ouiMeta = OuiDatabase.metadata

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Settings & Dashboard Customisation", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Customisable Personal Dashboard Cards
            item(key = "dash_customise") {
                SettingsCard(title = "Customise Home Dashboard Cards", icon = Icons.Rounded.Tune, iconTint = AuditColors.Cyan) {
                    Text(
                        text = "Toggle cards on/off or reorder them to suit your workflow. Preferences are saved locally in encrypted storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    orderedDashCards.forEachIndexed { idx, cardId ->
                        val enabled = cardId !in dash.disabledCards
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onMoveDashboardCard(cardId, true) },
                                enabled = idx > 0,
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = if (idx > 0) AuditColors.TextPrimary else AuditColors.TextMuted, modifier = Modifier.size(16.dp)) }
                            IconButton(
                                onClick = { onMoveDashboardCard(cardId, false) },
                                enabled = idx < orderedDashCards.lastIndex,
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = if (idx < orderedDashCards.lastIndex) AuditColors.TextPrimary else AuditColors.TextMuted, modifier = Modifier.size(16.dp)) }
                            Text(cardId.displayLabel, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                            Switch(checked = enabled, onCheckedChange = { onToggleDashboardCard(cardId) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onResetDashboardPrefs, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                        Text("Reset Dashboard Layout to Defaults")
                    }
                }
            }

            // 2. Network Profiles
            item(key = "profiles_section") {
                SettingsCard(title = "Saved Network Profiles (${uiState.networkProfiles.size})", icon = Icons.Rounded.Security, iconTint = AuditColors.Emerald) {
                    if (uiState.networkProfiles.isEmpty()) {
                        Text("No trusted network profiles saved yet. Complete an audit and tap Save Baseline on Home.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            uiState.networkProfiles.forEach { prof ->
                                FilterChip(
                                    selected = prof.id == uiState.activeProfileId,
                                    onClick = { onSelectProfile(prof.id) },
                                    label = { Text("${prof.name} (${prof.baseline?.devices?.size ?: 0})") }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenBaselineComparison, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                            Text("Manage & Compare Active Profile")
                        }
                    }
                }
            }

            // 3. Optional Passive Network Change Monitoring (All 16 Alert Categories)
            item(key = "monitoring_section") {
                SettingsCard(title = "Optional Network Change Monitoring", icon = Icons.Rounded.NotificationsActive, iconTint = AuditColors.Purple) {
                    StatusPill(
                        text = if (uiState.isMonitoringRunning) "Active (Passive Callbacks)" else "Stopped (Disabled by default)",
                        fg = if (uiState.isMonitoringRunning) AuditColors.Emerald else AuditColors.TextSecondary,
                        bg = if (uiState.isMonitoringRunning) AuditColors.EmeraldMuted else AuditColors.SurfaceElevated
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Uses Android ConnectivityManager callbacks only — no continuous LAN scanning. Will never silently restart after you stop it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStartMonitoring,
                            enabled = !uiState.isMonitoringRunning,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Emerald, contentColor = Color(0xFF041A13)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Start Monitoring") }
                        OutlinedButton(
                            onClick = onStopMonitoring,
                            enabled = uiState.isMonitoringRunning,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, AuditColors.Coral.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Stop", color = AuditColors.Coral) }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("Battery Mode (Passive Callbacks Only)", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MonitoringBatteryMode.entries.forEach { mode ->
                            FilterChip(
                                selected = mon.batteryMode == mode,
                                onClick = { onUpdateMonitoringSettings { it.copy(batteryMode = mode) } },
                                label = { Text(mode.displayLabel) }
                            )
                        }
                    }
                    Text(mon.batteryMode.description, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Text("Low-Battery Alert Pause Threshold", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 15, 20, 30).forEach { pct ->
                            FilterChip(
                                selected = mon.lowBatteryPausePercent == pct,
                                onClick = { onUpdateMonitoringSettings { it.copy(lowBatteryPausePercent = pct) } },
                                label = { Text("$pct%") }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow("Wi-Fi disconnected", mon.alertWifiLoss) { v -> onUpdateMonitoringSettings { it.copy(alertWifiLoss = v) } }
                    ToggleRow("Wi-Fi restored", mon.alertWifiRestored) { v -> onUpdateMonitoringSettings { it.copy(alertWifiRestored = v) } }
                    ToggleRow("Device VPN disconnected", mon.alertVpnDisconnect) { v -> onUpdateMonitoringSettings { it.copy(alertVpnDisconnect = v) } }
                    ToggleRow("Device VPN restored", mon.alertVpnRestored) { v -> onUpdateMonitoringSettings { it.copy(alertVpnRestored = v) } }
                    ToggleRow("DNS configuration changed", mon.alertDnsChange) { v -> onUpdateMonitoringSettings { it.copy(alertDnsChange = v) } }
                    ToggleRow("Gateway changed", mon.alertGatewayChange) { v -> onUpdateMonitoringSettings { it.copy(alertGatewayChange = v) } }
                    ToggleRow("Default network / profile changed", mon.alertDefaultNetworkChange) { v -> onUpdateMonitoringSettings { it.copy(alertDefaultNetworkChange = v) } }
                    ToggleRow("Unfamiliar Wi-Fi network joined", mon.alertUnfamiliarNetwork) { v -> onUpdateMonitoringSettings { it.copy(alertUnfamiliarNetwork = v) } }
                    ToggleRow("Wi-Fi security mode changed", mon.alertWifiSecurityChange) { v -> onUpdateMonitoringSettings { it.copy(alertWifiSecurityChange = v) } }
                    ToggleRow("Security score deteriorated", mon.alertSecurityDeteriorated) { v -> onUpdateMonitoringSettings { it.copy(alertSecurityDeteriorated = v) } }
                    ToggleRow("Newly observed devices during audit", mon.alertNewAuditDevices) { v -> onUpdateMonitoringSettings { it.copy(alertNewAuditDevices = v) } }
                    ToggleRow("Trusted device review reminders", mon.alertTrustedDeviceReview) { v -> onUpdateMonitoringSettings { it.copy(alertTrustedDeviceReview = v) } }
                    ToggleRow("Router maintenance due reminders", mon.alertRouterMaintenanceDue) { v -> onUpdateMonitoringSettings { it.copy(alertRouterMaintenanceDue = v) } }
                    ToggleRow("Equipment warranty expiry reminders", mon.alertWarrantyExpiring) { v -> onUpdateMonitoringSettings { it.copy(alertWarrantyExpiring = v) } }
                    ToggleRow("Encrypted backup overdue reminders", mon.alertBackupOverdue) { v -> onUpdateMonitoringSettings { it.copy(alertBackupOverdue = v) } }
                    ToggleRow("Storage encryption failure alerts", mon.alertStorageEncryptionFailure) { v -> onUpdateMonitoringSettings { it.copy(alertStorageEncryptionFailure = v) } }
                    ToggleRow("Quiet hours (22:00–07:00)", mon.quietHoursEnabled) { v -> onUpdateMonitoringSettings { it.copy(quietHoursEnabled = v) } }
                }
            }

            // 4. Privacy & Application Lock
            item(key = "privacy_section") {
                SettingsCard(title = "Privacy, App Lock & Retention", icon = Icons.Rounded.EnhancedEncryption, iconTint = AuditColors.Emerald) {
                    Surface(shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                        Text(
                            text = uiState.storageSummary.ifBlank { "Encrypted local storage (Android Keystore AES-256-GCM)" },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.persistenceBlocked || uiState.memoryOnlyMode) AuditColors.Amber else AuditColors.Emerald,
                            modifier = Modifier.fillMaxWidth().padding(10.dp)
                        )
                    }

                    if (uiState.persistenceBlocked || uiState.memoryOnlyMode) {
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetryEncryptedPersistence, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) { Text("Retry Encryption", maxLines = 1) }
                            if (!uiState.memoryOnlyMode) {
                                OutlinedButton(onClick = onEnableMemoryOnlyMode, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) { Text("Memory-Only", maxLines = 1) }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    ToggleRow("Biometric / device lock on app launch", privacy.biometricLockEnabled) { desired ->
                        if (desired) showEnableLockWarning = true else onUpdatePrivacySettings { it.copy(biometricLockEnabled = false) }
                    }

                    if (privacy.biometricLockEnabled) {
                        Spacer(Modifier.height(4.dp))
                        Text("Auto-Lock After Background Inactivity", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AutoLockTimeout.entries.forEach { t ->
                                FilterChip(selected = privacy.autoLockTimeout == t, onClick = { onUpdatePrivacySettings { it.copy(autoLockTimeout = t) } }, label = { Text(t.displayLabel) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = onLockNow, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lock Now")
                        }
                    }

                    ToggleRow("Screenshot protection (FLAG_SECURE)", privacy.screenshotProtectionEnabled) { v ->
                        onUpdatePrivacySettings { it.copy(screenshotProtectionEnabled = v) }
                    }
                    ToggleRow("Master switch: Block ALL optional external checks", privacy.masterBlockAllExternalChecks) { v ->
                        onUpdatePrivacySettings {
                            it.copy(
                                masterBlockAllExternalChecks = v,
                                onlineDiagnosticsEnabled = if (v) false else it.onlineDiagnosticsEnabled,
                                manufacturerSearch = if (v) false else it.manufacturerSearch
                            )
                        }
                    }
                    ToggleRow("Search every MAC's manufacturer online", privacy.manufacturerSearchActive) { v ->
                        onSetManufacturerSearch(v)
                    }
                    Text(
                        "Automatic. Sends only the first 6 to 9 characters of each MAC to maclookup.app, never the full address (nearby Wi-Fi: missing makers only). " +
                            "Saved answers: ${uiState.makerCount}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextMuted
                    )
                    ToggleRow("Enable optional online diagnostics (off by default)", privacy.onlineDiagnosticsEnabled && !privacy.masterBlockAllExternalChecks) { v ->
                        onUpdatePrivacySettings {
                            it.copy(
                                onlineDiagnosticsEnabled = v,
                                masterBlockAllExternalChecks = if (v) false else it.masterBlockAllExternalChecks
                            )
                        }
                    }
                    ToggleRow("Opt-in Incident Recorder (encrypted snapshots)", privacy.incidentRecorderEnabled) { v ->
                        onUpdatePrivacySettings { it.copy(incidentRecorderEnabled = v) }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Accessibility & Display", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                    ToggleRow("High contrast dark theme", privacy.accessibilityPrefs.highContrastMode) { v ->
                        onUpdatePrivacySettings { it.copy(accessibilityPrefs = it.accessibilityPrefs.copy(highContrastMode = v)) }
                    }
                    ToggleRow("Reduced motion", privacy.accessibilityPrefs.reducedMotion) { v ->
                        onUpdatePrivacySettings { it.copy(accessibilityPrefs = it.accessibilityPrefs.copy(reducedMotion = v)) }
                    }
                    ToggleRow("Larger touch targets", privacy.accessibilityPrefs.largeTargetsEnabled) { v ->
                        onUpdatePrivacySettings { it.copy(accessibilityPrefs = it.accessibilityPrefs.copy(largeTargetsEnabled = v)) }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Automatic History Retention", style = MaterialTheme.typography.labelMedium, color = AuditColors.TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30 to "30 days", 90 to "90 days", 180 to "180 days", 365 to "1 year", 0 to "Unlimited").forEach { (days, label) ->
                            FilterChip(selected = privacy.historyRetentionDays == days, onClick = { onUpdatePrivacySettings { it.copy(historyRetentionDays = days) } }, label = { Text(label) })
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenPrivacyInfo, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Rounded.Policy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Privacy Information — What Is Stored")
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showDeleteAllDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, AuditColors.Coral.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = AuditColors.Coral, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete All Application Data", color = AuditColors.Coral)
                    }
                }
            }

            // 5. About & OUI Attribution
            item(key = "about_oui") {
                SettingsCard(title = "Offline Manufacturer Database & About", icon = Icons.Rounded.Info, iconTint = AuditColors.Cyan) {
                    Text("LAN Audit v${BuildConfig.VERSION_NAME} (${if (BuildConfig.IS_PUBLIC_EDITION) "Public" else "Personal"} Edition)", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("OUI Source: ${ouiMeta.source}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    Text("Version: ${ouiMeta.version} (${ouiMeta.date}) • ${ouiMeta.entryCount} bundled prefixes", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    Text("Licence: ${ouiMeta.licence}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    Spacer(Modifier.height(4.dp))
                    Text(ouiMeta.attribution, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    Spacer(Modifier.height(4.dp))
                    Text("QR Engine: ZXing Core 3.5.3 (Apache Licence 2.0) — 100% local offline generation & decoding.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showEnableLockWarning) {
        AlertDialog(
            onDismissRequest = { showEnableLockWarning = false },
            containerColor = AuditColors.Surface,
            title = { Text("Enable Application Lock?", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    text = if (canAuthenticateDevice) {
                        "LAN Audit will require Android biometrics or your device PIN/pattern/password to unlock. It never auto-unlocks if your device screen lock is later removed."
                    } else {
                        "No Android screen lock (PIN, pattern, password, or biometric) is currently configured on this handset. Configure a screen lock in Android Security Settings before enabling App Lock."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                if (canAuthenticateDevice) {
                    Button(onClick = { onUpdatePrivacySettings { it.copy(biometricLockEnabled = true) }; showEnableLockWarning = false }) { Text("Enable Lock") }
                }
            },
            dismissButton = { TextButton(onClick = { showEnableLockWarning = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Delete All Local Data?", color = AuditColors.Coral) },
            text = { Text("This permanently deletes all saved audits, baselines, device aliases, personal assets, encrypted attachments, outage logs, and resets the local encryption key.", color = AuditColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = { onDeleteAllData(); showDeleteAllDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Coral, contentColor = Color.White)
                ) { Text("Delete Everything") }
            },
            dismissButton = { TextButton(onClick = { showDeleteAllDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
