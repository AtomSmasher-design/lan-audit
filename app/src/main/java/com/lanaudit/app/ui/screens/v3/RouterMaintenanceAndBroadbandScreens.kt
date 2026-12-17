package com.lanaudit.app.ui.screens.v3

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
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
import com.lanaudit.app.diagnostics.MultiComparisonEngine
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouterMaintenanceScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onOpenLiveRouterDashboard: () -> Unit,
    onSaveRecord: (RouterMaintenanceRecord) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onShareSummary: (String) -> Unit
) {
    var editingRecord by remember { mutableStateOf<RouterMaintenanceRecord?>(null) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Router Maintenance & History", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "rm_live_link") {
                V3Card(title = "Live Gateway Security Checklist", borderColor = AuditColors.Cyan.copy(alpha = 0.45f)) {
                    Text(
                        text = "Detected gateway: ${uiState.network.gatewayIp ?: "None detected"}. Manage your profile-scoped 15-point router security checklist and open the admin console.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Button(
                        onClick = onOpenLiveRouterDashboard,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                    ) {
                        Icon(Icons.Rounded.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Live Router Security Dashboard")
                    }
                }
            }

            item(key = "rm_add_bar") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("PRIVATE ROUTER LOGS (${uiState.routerMaintenanceRecords.size})", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                    OutlinedButton(onClick = {
                        editingRecord = RouterMaintenanceRecord(
                            id = UUID.randomUUID().toString(),
                            routerName = uiState.activeProfile?.name ?: "Home Router",
                            profileId = uiState.activeProfileId
                        )
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Router Log")
                    }
                }
                Text(
                    text = "Records maintenance dates & configuration notes ONLY — never stores actual administrator or Wi-Fi passwords.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextMuted
                )
            }

            if (uiState.routerMaintenanceRecords.size >= 2) {
                item(key = "rm_compare") {
                    val afterRec = uiState.routerMaintenanceRecords[0]
                    val beforeRec = uiState.routerMaintenanceRecords[1]
                    val diff = remember(beforeRec, afterRec) {
                        MultiComparisonEngine.compareMaintenanceRecords(beforeRec, afterRec)
                    }
                    V3Card(title = "Before vs After Maintenance Comparison") {
                        Text("${diff.beforeTitle} -> ${diff.afterTitle}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                        if (diff.changes.isEmpty()) {
                            Text("No recorded configuration differences between the two latest maintenance entries.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        } else {
                            diff.changes.forEach { ch ->
                                V3KeyVal(ch.label, "${ch.beforeValue} -> ${ch.afterValue}")
                            }
                        }
                    }
                }
            }

            items(uiState.routerMaintenanceRecords, key = { it.id }) { rec ->
                V3Card(title = "${rec.routerName} (${rec.manufacturer} ${rec.model})".trim()) {
                    V3KeyVal("Installed", rec.installDateIso.ifBlank { "Not recorded" })
                    V3KeyVal("Firmware / Last Review", "${rec.firmwareVersion.ifBlank { "?" }} • ${rec.firmwareReviewDateIso.ifBlank { "Unreviewed" }}")
                    V3KeyVal("Admin PW Changed Date", rec.adminPasswordChangedDateIso.ifBlank { "Not recorded" })
                    V3KeyVal("Wi-Fi PW Changed Date", rec.wifiPasswordChangedDateIso.ifBlank { "Not recorded" })
                    V3KeyVal("Config Backup Date", rec.configBackupDateIso.ifBlank { "Not recorded" })
                    V3KeyVal("Firewall / Guest / VPN Review", "${rec.firewallReviewDateIso.ifBlank { "-" }} / ${rec.guestNetworkReviewDateIso.ifBlank { "-" }} / ${rec.vpnReviewDateIso.ifBlank { "-" }}")
                    if (rec.ispName.isNotBlank() || rec.monthlyCostGbp != null) {
                        V3KeyVal("ISP / Package / Cost", "${rec.ispName} ${rec.broadbandPackage} ${rec.monthlyCostGbp?.let { "£%.2f/mo".format(it) }.orEmpty()}".trim())
                    }
                    if (rec.dnsConfigNotes.isNotBlank()) V3KeyVal("DNS Config Notes", rec.dnsConfigNotes)
                    if (rec.notes.isNotBlank()) Text("Notes: ${rec.notes}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)

                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editingRecord = rec }, modifier = Modifier.weight(1f)) { Text("Edit") }
                        OutlinedButton(
                            onClick = {
                                val summary = buildString {
                                    appendLine("=== ROUTER MAINTENANCE SUMMARY ===")
                                    appendLine("Router: ${rec.routerName} (${rec.manufacturer} ${rec.model})")
                                    appendLine("Firmware: ${rec.firmwareVersion} (Reviewed: ${rec.firmwareReviewDateIso})")
                                    appendLine("Admin Password Last Rotated: ${rec.adminPasswordChangedDateIso}")
                                    appendLine("Wi-Fi Password Last Rotated: ${rec.wifiPasswordChangedDateIso}")
                                    appendLine("Config Backup Date: ${rec.configBackupDateIso}")
                                    appendLine("DNS Config: ${rec.dnsConfigNotes}")
                                    appendLine("ISP / Contract Renewal: ${rec.ispName} ${rec.broadbandPackage} (Renews: ${rec.contractRenewalDateIso})")
                                    appendLine("Notes: ${rec.notes}")
                                }
                                onShareSummary(summary)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Summary")
                        }
                        IconButton(onClick = { onDeleteRecord(rec.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = AuditColors.Coral, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    editingRecord?.let { rec ->
        var name by remember { mutableStateOf(rec.routerName) }
        var mfr by remember { mutableStateOf(rec.manufacturer) }
        var model by remember { mutableStateOf(rec.model) }
        var installDate by remember { mutableStateOf(rec.installDateIso) }
        var fw by remember { mutableStateOf(rec.firmwareVersion) }
        var fwRev by remember { mutableStateOf(rec.firmwareReviewDateIso) }
        var adminPwDate by remember { mutableStateOf(rec.adminPasswordChangedDateIso) }
        var wifiPwDate by remember { mutableStateOf(rec.wifiPasswordChangedDateIso) }
        var backupDate by remember { mutableStateOf(rec.configBackupDateIso) }
        var fwRevDate by remember { mutableStateOf(rec.firewallReviewDateIso) }
        var guestRevDate by remember { mutableStateOf(rec.guestNetworkReviewDateIso) }
        var vpnRevDate by remember { mutableStateOf(rec.vpnReviewDateIso) }
        var dnsNotes by remember { mutableStateOf(rec.dnsConfigNotes) }
        var isp by remember { mutableStateOf(rec.ispName) }
        var notes by remember { mutableStateOf(rec.notes) }

        AlertDialog(
            onDismissRequest = { editingRecord = null },
            containerColor = AuditColors.Surface,
            title = { Text("Router Maintenance Record (Dates Only — No Passwords)", color = AuditColors.TextPrimary) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(420.dp)) {
                    item {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Router Name (e.g. Home / Travel Router)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = mfr, onValueChange = { mfr = it }, label = { Text("Manufacturer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = installDate, onValueChange = { installDate = it }, label = { Text("Install Date (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = fw, onValueChange = { fw = it }, label = { Text("Firmware Version") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = fwRev, onValueChange = { fwRev = it }, label = { Text("Firmware Last Reviewed Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = adminPwDate, onValueChange = { adminPwDate = it }, label = { Text("Admin Password Last Changed Date (NEVER enter password)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = wifiPwDate, onValueChange = { wifiPwDate = it }, label = { Text("Wi-Fi Password Last Changed Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = backupDate, onValueChange = { backupDate = it }, label = { Text("Config Backup Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = fwRevDate, onValueChange = { fwRevDate = it }, label = { Text("Firewall Review Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = guestRevDate, onValueChange = { guestRevDate = it }, label = { Text("Guest Network Review Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = vpnRevDate, onValueChange = { vpnRevDate = it }, label = { Text("VPN Review Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = dnsNotes, onValueChange = { dnsNotes = it }, label = { Text("DNS Configuration Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = isp, onValueChange = { isp = it }, label = { Text("ISP Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Maintenance Notes") }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onSaveRecord(
                            rec.copy(
                                routerName = name.trim(),
                                manufacturer = mfr.trim(),
                                model = model.trim(),
                                installDateIso = installDate.trim(),
                                firmwareVersion = fw.trim(),
                                firmwareReviewDateIso = fwRev.trim(),
                                adminPasswordChangedDateIso = adminPwDate.trim(),
                                wifiPasswordChangedDateIso = wifiPwDate.trim(),
                                configBackupDateIso = backupDate.trim(),
                                firewallReviewDateIso = fwRevDate.trim(),
                                guestNetworkReviewDateIso = guestRevDate.trim(),
                                vpnReviewDateIso = vpnRevDate.trim(),
                                dnsConfigNotes = dnsNotes.trim(),
                                ispName = isp.trim(),
                                notes = notes.trim()
                            )
                        )
                        editingRecord = null
                    }
                }) { Text("Save", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { editingRecord = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BroadbandTrackerScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onUpdateAccount: ((BroadbandAccount) -> BroadbandAccount) -> Unit,
    onAddSpeedSample: (Double, Double, Double?, String, String) -> Unit,
    onAddPriceChange: (String, Double, String) -> Unit,
    onShareSummary: () -> Unit,
    onExportIspDossierPdf: () -> Unit = {},
    onRunOptionalSpeedTest: (Boolean) -> Unit = {}
) {
    val acc = uiState.broadbandAccount
    val m = uiState.broadbandMetrics
    val stats = uiState.broadbandSpeedStats
    val c = uiState.dashboardPrefs.currencySymbol
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    var provider by remember(acc.provider) { mutableStateOf(acc.provider) }
    var pkg by remember(acc.packageName) { mutableStateOf(acc.packageName) }
    var advDown by remember(acc.advertisedDownloadMbps) { mutableStateOf(if (acc.advertisedDownloadMbps > 0) acc.advertisedDownloadMbps.toString() else "") }
    var advUp by remember(acc.advertisedUploadMbps) { mutableStateOf(if (acc.advertisedUploadMbps > 0) acc.advertisedUploadMbps.toString() else "") }
    var minGuar by remember(acc.minimumGuaranteedMbps) { mutableStateOf(acc.minimumGuaranteedMbps?.toString() ?: "") }
    var monthly by remember(acc.monthlyPriceGbp) { mutableStateOf(if (acc.monthlyPriceGbp > 0) acc.monthlyPriceGbp.toString() else "") }
    var startIso by remember(acc.contractStartIso) { mutableStateOf(acc.contractStartIso) }
    var endIso by remember(acc.contractEndIso) { mutableStateOf(acc.contractEndIso) }
    var renewal by remember(acc.renewalPriceGbp) { mutableStateOf(acc.renewalPriceGbp?.toString() ?: "") }

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showPriceDialog by remember { mutableStateOf(false) }
    var showSpeedProbeConfirm by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Broadband Cost & Value Tracker", style = MaterialTheme.typography.titleMedium) },
                actions = {
                    IconButton(onClick = onShareSummary) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share broadband summary", tint = AuditColors.Cyan)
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
            item(key = "bb_metrics") {
                V3Card(title = "Value & Contract Summary", borderColor = AuditColors.Amber.copy(alpha = 0.45f)) {
                    V3KeyVal("Annual Cost", "$c${"%.2f".format(Locale.UK, m.annualCostGbp)}/year")
                    V3KeyVal("Remaining Contract", "${m.remainingContractMonths} month(s) • ~$c${"%.2f".format(Locale.UK, m.remainingContractCostGbp)}")
                    V3KeyVal("Cost / Advertised Mbps", m.costPerAdvertisedMbpsGbp?.let { "$c${"%.3f".format(Locale.UK, it)}/Mbps" } ?: "Enter price & speed")
                    V3KeyVal("Avg Measured Download", m.averageMeasuredDownloadMbps?.let { "$it Mbps (${acc.speedSamples.size} entries)" } ?: "No manual entries yet")
                    V3KeyVal("Cost / Measured Mbps", m.costPerMeasuredMbpsGbp?.let { "$c${"%.3f".format(Locale.UK, it)}/Mbps" } ?: "N/A")
                    V3KeyVal(
                        "Minimum Guarantee",
                        when (m.meetsMinimumGuarantee) {
                            true -> "Met"
                            false -> "BELOW GUARANTEE"
                            null -> "Not set / no samples"
                        }
                    )
                    V3KeyVal("Observed Reliability", m.monitoredReliabilityPercent?.let { "$it% (monitored periods)" } ?: "Unmonitored")
                    if (stats.sampleCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        V3KeyVal("Download Median / Mean", "${stats.medianDownMbps} / ${stats.meanDownMbps} Mbps (±${stats.variationStdDevMbps} SD)")
                        V3KeyVal("Min – Max Download", "${stats.minDownMbps} – ${stats.maxDownMbps} Mbps")
                        V3KeyVal("Wired Ethernet Mean", stats.wiredMeanDownMbps?.let { "$it Mbps (${stats.wiredCount})" } ?: "No wired readings")
                        V3KeyVal("Wi-Fi Mean", stats.wifiMeanDownMbps?.let { "$it Mbps (${stats.wifiCount})" } ?: "No Wi-Fi readings")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onExportIspDossierPdf,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                    ) { Text("Export A4 ISP Evidence Dossier (PDF)") }
                }
            }

            item(key = "bb_form") {
                V3Card(title = "Package & Contract Details") {
                    OutlinedTextField(value = provider, onValueChange = { provider = it }, label = { Text("Broadband Provider (ISP)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pkg, onValueChange = { pkg = it }, label = { Text("Package Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = advDown, onValueChange = { advDown = it }, label = { Text("Down (Mbps)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = advUp, onValueChange = { advUp = it }, label = { Text("Up (Mbps)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = minGuar, onValueChange = { minGuar = it }, label = { Text("Min Guarantee (Mbps)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = monthly, onValueChange = { monthly = it }, label = { Text("Monthly ($c)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startIso, onValueChange = { startIso = it }, label = { Text("Start (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = endIso, onValueChange = { endIso = it }, label = { Text("End (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = renewal, onValueChange = { renewal = it }, label = { Text("Out-of-Contract Renewal Price ($c/mo)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            onUpdateAccount { current ->
                                current.copy(
                                    provider = provider.trim(),
                                    packageName = pkg.trim(),
                                    advertisedDownloadMbps = advDown.toDoubleOrNull() ?: 0.0,
                                    advertisedUploadMbps = advUp.toDoubleOrNull() ?: 0.0,
                                    minimumGuaranteedMbps = minGuar.toDoubleOrNull(),
                                    monthlyPriceGbp = monthly.toDoubleOrNull() ?: 0.0,
                                    contractStartIso = startIso.trim(),
                                    contractEndIso = endIso.trim(),
                                    renewalPriceGbp = renewal.toDoubleOrNull()
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                    ) { Text("Save Broadband Plan") }
                }
            }

            item(key = "bb_logs") {
                V3Card(title = "Manual Speed Log & Price Increase History") {
                    Text(
                        text = "Record independent speed measurements here without LAN Audit automatically consuming large mobile/broadband data allowances.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSpeedDialog = true }, modifier = Modifier.weight(1f)) { Text("+ Speed Entry") }
                        OutlinedButton(onClick = { showPriceDialog = true }, modifier = Modifier.weight(1f)) { Text("+ Price Change") }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showSpeedProbeConfirm = true },
                        enabled = !uiState.isRunningSpeedTest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (uiState.isRunningSpeedTest) "Running 2 MB External Probe..." else "Optional External 2 MB Download Probe")
                    }
                    acc.speedSamples.take(10).forEach { s ->
                        Text(
                            text = "${fmt.format(Date(s.recordedAtEpochMs))} [${s.connectionType}]: ↓ ${s.downloadMbps} / ↑ ${s.uploadMbps} Mbps${s.latencyMs?.let { " • ${it}ms" }.orEmpty()} (${s.sourceNote})",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextPrimary
                        )
                    }
                    acc.priceHistory.forEach { p ->
                        Text(
                            text = "Price change ${p.effectiveDateIso}: $c${"%.2f".format(Locale.UK, p.monthlyPriceGbp)}/mo ${p.note}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.Amber
                        )
                    }
                }
            }
        }
    }

    if (showSpeedDialog) {
        var down by remember { mutableStateOf("") }
        var up by remember { mutableStateOf("") }
        var lat by remember { mutableStateOf("") }
        var connType by remember { mutableStateOf("Wired Ethernet") }
        var note by remember { mutableStateOf("Independent Test") }
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Record Speed Measurement", color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Wired Ethernet", "Wi-Fi").forEach { mode ->
                            OutlinedButton(
                                onClick = { connType = mode },
                                border = BorderStroke(1.dp, if (connType == mode) AuditColors.Cyan else AuditColors.Border),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(mode, color = if (connType == mode) AuditColors.Cyan else AuditColors.TextSecondary, maxLines = 1)
                            }
                        }
                    }
                    OutlinedTextField(value = down, onValueChange = { down = it }, label = { Text("Download (Mbps)") }, singleLine = true)
                    OutlinedTextField(value = up, onValueChange = { up = it }, label = { Text("Upload (Mbps)") }, singleLine = true)
                    OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text("Latency ms (optional)") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Source") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val d = down.toDoubleOrNull()
                    val u = up.toDoubleOrNull()
                    if (d != null && u != null && d > 0) {
                        onAddSpeedSample(d, u, lat.toDoubleOrNull(), note, connType)
                        showSpeedDialog = false
                    }
                }) { Text("Save", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Cancel") } }
        )
    }

    if (showSpeedProbeConfirm) {
        AlertDialog(
            onDismissRequest = { showSpeedProbeConfirm = false },
            containerColor = AuditColors.Surface,
            title = { Text("Optional External Speed Probe", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    "Contacts https://speed.cloudflare.com/__down?bytes=2000000 (~2 MB download). Discloses your public egress IP to Cloudflare; zero LAN device inventory, SSIDs, or MACs are sent. Requires Master External Kill-Switch OFF and Optional Online Diagnostics ON. Never falls back silently to metered mobile data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSpeedProbeConfirm = false
                    onRunOptionalSpeedTest(false)
                }) { Text("Run on Wi-Fi (~2 MB)", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showSpeedProbeConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showPriceDialog) {
        var dateStr by remember { mutableStateOf("") }
        var newPrice by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("Annual CPI/RPI adjustment") }
        AlertDialog(
            onDismissRequest = { showPriceDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Record Price Change", color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dateStr, onValueChange = { dateStr = it }, label = { Text("Effective Date (DD/MM/YYYY)") }, singleLine = true)
                    OutlinedTextField(value = newPrice, onValueChange = { newPrice = it }, label = { Text("New Monthly Price ($c)") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason / Note") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val p = newPrice.toDoubleOrNull()
                    if (p != null && p > 0) {
                        onAddPriceChange(dateStr, p, note)
                        showPriceDialog = false
                    }
                }) { Text("Save", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showPriceDialog = false }) { Text("Cancel") } }
        )
    }
}
