package com.lanaudit.app.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.MultiComparisonEngine
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaselineComparisonScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onReplaceBaseline: (String, String) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onResolveAmbiguous: (String, String) -> Unit,
    onMarkTrust: (DeviceInfo, TrustClassification) -> Unit,
    onOpenDevice: (DeviceInfo) -> Unit
) {
    val profile = uiState.activeProfile
    val comp = uiState.baselineComparison
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    var showReplaceConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
                        Text(profile?.name ?: "Trusted Baseline", style = MaterialTheme.typography.titleMedium)
                        profile?.baseline?.let {
                            Text("Saved ${dateFmt.format(Date(it.savedAtEpochMs))}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                        }
                    }
                },
                actions = {
                    if (profile != null) {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename network", tint = AuditColors.TextSecondary)
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete baseline", tint = AuditColors.Coral)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (profile == null || profile.baseline == null) {
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp)) {
                Text("No saved baseline selected. Run an audit and save a Trusted Baseline from the Dashboard.", color = AuditColors.TextSecondary)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Executive summary card
            item(key = "summary_box") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(profile.name.uppercase(), style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                        if (comp != null) {
                            Text("${comp.totalObserved} devices observed", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            Text("${comp.unchangedTrustedCount} trusted devices unchanged (${comp.unchangedOtherCount} other unchanged)", style = MaterialTheme.typography.bodySmall, color = AuditColors.Emerald)
                            Text("${comp.notCurrentlyVisible.size} previously observed device(s) not visible", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            Text("${comp.newlyObserved.size} newly observed device(s)", style = MaterialTheme.typography.bodySmall, color = if (comp.newlyObserved.isNotEmpty()) AuditColors.Amber else AuditColors.TextSecondary)
                            val gwChanged = comp.configChanges.any { it.label.startsWith("Gateway") }
                            val dnsChanged = comp.configChanges.any { it.label.contains("DNS") }
                            Text(if (gwChanged) "Gateway configuration changed" else "Gateway unchanged", style = MaterialTheme.typography.bodySmall, color = if (gwChanged) AuditColors.Coral else AuditColors.Emerald)
                            Text(if (dnsChanged) "DNS configuration changed" else "DNS unchanged", style = MaterialTheme.typography.bodySmall, color = if (dnsChanged) AuditColors.Amber else AuditColors.Emerald)
                        } else {
                            Text("Baseline holds ${profile.baseline.devices.size} devices. Run a fresh audit to compare against this baseline.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        }

                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { showReplaceConfirm = true },
                            enabled = uiState.canSaveBaseline,
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, AuditColors.Emerald.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (uiState.devices.isNotEmpty() && !uiState.canSaveBaseline) "Run Live Audit To Replace Baseline" else "Replace Baseline With Current Audit",
                                color = AuditColors.Emerald
                            )
                        }
                    }
                }
            }

            if (comp != null) {
                // Network Configuration Changes
                if (comp.configChanges.isNotEmpty()) {
                    item(key = "cfg_changes") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                            border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Network Configuration Differences", style = MaterialTheme.typography.titleMedium, color = AuditColors.Amber)
                                comp.configChanges.forEach { diff ->
                                    Column {
                                        Text(diff.label, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                        Text(
                                            text = "Before: ${diff.beforeValue}\nAfter:  ${diff.afterValue}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = AuditColors.TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Ambiguous Matches (Manual Resolution — never silently merged!)
                if (comp.ambiguousMatches.isNotEmpty()) {
                    item(key = "ambig_header") {
                        Text("Ambiguous Device Matches — Manual Resolution", style = MaterialTheme.typography.titleMedium, color = AuditColors.Amber)
                    }
                    itemsIndexed(
                        comp.ambiguousMatches,
                        key = { idx, cand -> "ambig_${idx}_${cand.candidateId}_${cand.currentDevice.ip}_${cand.baselineDevice.ip}" }
                    ) { _, cand ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                            border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "${cand.baselineDevice.displayName}  ↔  ${cand.currentDevice.displayName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AuditColors.TextPrimary
                                )
                                Text(cand.reason, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                Button(
                                    onClick = { onResolveAmbiguous("${cand.currentDevice.id}|${cand.currentDevice.ip}", "${cand.baselineDevice.id}|${cand.baselineDevice.ip}") },
                                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.CyanMuted, contentColor = AuditColors.Cyan),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Confirm Same Device")
                                }
                            }
                        }
                    }
                }

                // Newly Observed Devices
                if (comp.newlyObserved.isNotEmpty()) {
                    item(key = "new_header") {
                        Column {
                            Text("Newly Observed Devices (${comp.newlyObserved.size})", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            Text("Unfamiliar devices are not necessarily malicious; they may be guests, new devices, or rotated private MAC addresses.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                        }
                    }
                    itemsIndexed(
                        comp.newlyObserved,
                        key = { idx, dev -> "new_${idx}_${dev.id}_${dev.ip}" }
                    ) { _, dev ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                            border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${dev.displayName} (${dev.ip})", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(
                                    text = "MAC: ${dev.mac ?: "Unavailable"}  •  Vendor: ${dev.vendor ?: "Unknown"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuditColors.TextSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { onMarkTrust(dev, TrustClassification.TRUSTED) }) { Text("Trust", color = AuditColors.Emerald) }
                                    OutlinedButton(onClick = { onMarkTrust(dev, TrustClassification.GUEST) }) { Text("Guest", color = AuditColors.Cyan) }
                                    TextButton(onClick = { onOpenDevice(dev) }) { Text("Inspect") }
                                }
                            }
                        }
                    }
                }

                // Device Changes (IP/MAC/Name/Services)
                if (comp.deviceChanges.isNotEmpty()) {
                    item(key = "dev_changes_header") {
                        Text("Changed Attributes on Matched Devices (${comp.deviceChanges.size})", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    }
                    itemsIndexed(
                        comp.deviceChanges,
                        key = { idx, ch -> "chg_${idx}_${ch.deviceKey}_${ch.currentDevice.ip}_${ch.baselineDevice.ip}" }
                    ) { _, ch ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                            border = BorderStroke(1.dp, AuditColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(ch.displayName, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    StatusPill("${ch.confidence.name} MATCH", AuditColors.Cyan, AuditColors.CyanMuted)
                                }
                                ch.changes.forEach { d ->
                                    Text("${d.label}: ${d.beforeValue} -> ${d.afterValue}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                }
                            }
                        }
                    }
                }

                // Previously Observed Not Currently Visible
                if (comp.notCurrentlyVisible.isNotEmpty()) {
                    item(key = "missing_header") {
                        Column {
                            Text("Previously Observed — Not Currently Visible (${comp.notCurrentlyVisible.size})", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            Text("Not seeing a device in a single audit does not confirm it is offline or removed.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                        }
                    }
                    itemsIndexed(
                        comp.notCurrentlyVisible,
                        key = { idx, dev -> "miss_${idx}_${dev.id}_${dev.ip}" }
                    ) { _, dev ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = AuditColors.SurfaceElevated
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("${dev.displayName} (${dev.ip})", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text("MAC: ${dev.mac ?: "N/A"}  •  ${dev.category.displayLabel}  •  ${dev.trust.displayLabel}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }

                // Compare Two Saved Profiles (Section 4B)
                if (uiState.networkProfiles.size >= 2) {
                    item(key = "compare_two_profiles") {
                        val left = uiState.activeProfile ?: uiState.networkProfiles[0]
                        val right = uiState.networkProfiles.firstOrNull { it.id != left.id } ?: uiState.networkProfiles[1]
                        val report = remember(left, right) { MultiComparisonEngine.compareProfiles(left, right) }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                            border = BorderStroke(1.dp, AuditColors.Purple.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Profile-to-Profile Comparison", style = MaterialTheme.typography.titleSmall, color = AuditColors.Purple)
                                Text("${report.leftProfileName}  vs  ${report.rightProfileName}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                                report.missingBaselineNote?.let { note ->
                                    Text(note, style = MaterialTheme.typography.bodySmall, color = AuditColors.Amber)
                                } ?: run {
                                    Text("Shared devices: ${report.sharedDeviceCount} • Only in ${report.leftProfileName}: ${report.onlyInLeftNames.size} • Only in ${report.rightProfileName}: ${report.onlyInRightNames.size}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                    report.configDiffs.forEach { d ->
                                        Text("• ${d.label}: ${d.beforeValue}  vs  ${d.afterValue}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }

                // Coverage & Limitations
                if (comp.coverageNotes.isNotEmpty()) {
                    item(key = "coverage_notes") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AuditColors.Surface,
                            border = BorderStroke(1.dp, AuditColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Discovery Coverage & Limitations", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                }
                                comp.coverageNotes.forEach { note ->
                                    Text("• $note", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showReplaceConfirm && profile != null) {
        AlertDialog(
            onDismissRequest = { showReplaceConfirm = false },
            containerColor = AuditColors.Surface,
            title = { Text("Replace Trusted Baseline?", color = AuditColors.TextPrimary) },
            text = { Text("This will replace the saved baseline for '${profile.name}' with the ${uiState.devices.size} devices currently observed. Only replace a baseline once you trust the current network state.", color = AuditColors.TextSecondary) },
            confirmButton = {
                Button(onClick = {
                    onReplaceBaseline(profile.id, profile.name)
                    showReplaceConfirm = false
                }) { Text("Replace Baseline") }
            },
            dismissButton = { TextButton(onClick = { showReplaceConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showRenameDialog && profile != null) {
        var name by remember { mutableStateOf(profile.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Rename Network Profile", color = AuditColors.TextPrimary) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Profile Name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    onRenameProfile(profile.id, name)
                    showRenameDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteConfirm && profile != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = AuditColors.Surface,
            title = { Text("Delete Network Profile?", color = AuditColors.Coral) },
            text = { Text("Delete '${profile.name}' and its stored trusted baseline? This cannot be undone.", color = AuditColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProfile(profile.id)
                        showDeleteConfirm = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Coral, contentColor = Color.White)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
}
