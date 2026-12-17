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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.PowerResilienceCalculator
import com.lanaudit.app.library.OfflineTroubleshootingLibrary
import com.lanaudit.app.library.TroubleshootingArticle
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerResilienceScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onSaveEquipment: (PowerEquipmentItem) -> Unit,
    onDeleteEquipment: (String) -> Unit,
    onSaveBattery: (BatterySourceItem) -> Unit,
    onDeleteBattery: (String) -> Unit,
    onToggleChecklist: (String) -> Unit,
    onLoadStarterKit: () -> Unit
) {
    var showAddEquipment by remember { mutableStateOf(false) }
    var showAddBattery by remember { mutableStateOf(false) }
    val rt = uiState.powerRuntime

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Power & Connectivity Resilience", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "pwr_summary") {
                V3Card(title = "Estimated Backup Runtime Ranges", borderColor = AuditColors.Emerald.copy(alpha = 0.5f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RuntimeChip("Conservative", "${rt.conservativeHours}h", AuditColors.Amber, Modifier.weight(1f))
                        RuntimeChip("Typical", "${rt.typicalHours}h", AuditColors.Emerald, Modifier.weight(1f))
                        RuntimeChip("Optimistic", "${rt.optimisticHours}h", AuditColors.Cyan, Modifier.weight(1f))
                    }
                    V3KeyVal("Essential Load", "${rt.totalEssentialLoadWatts} W")
                    V3KeyVal("Total Nominal Energy", "${rt.totalBatteryEnergyWh} Wh")
                    Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.SurfaceElevated) {
                        Text(rt.assumptionsNote, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, modifier = Modifier.padding(8.dp))
                    }
                    if (uiState.powerEquipment.isEmpty() && uiState.batterySources.isEmpty()) {
                        OutlinedButton(onClick = onLoadStarterKit, modifier = Modifier.fillMaxWidth()) {
                            Text("Load Generic Starter Estimates (Router, ONT, Travel Router, 20k mAh)")
                        }
                    }
                }
            }

            item(key = "pwr_equip") {
                V3Card(title = "Networking Equipment Loads (${uiState.powerEquipment.size})") {
                    uiState.powerEquipment.forEach { eq ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(eq.name, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(
                                    text = "${eq.effectiveWatts} W (${if (eq.measuredWatts != null) "measured" else "estimated"}) • ${if (eq.essential) "Essential" else "Optional"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AuditColors.TextSecondary
                                )
                            }
                            IconButton(onClick = { onDeleteEquipment(eq.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = AuditColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    OutlinedButton(onClick = { showAddEquipment = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Equipment Load (W)")
                    }
                }
            }

            item(key = "pwr_bat") {
                V3Card(title = "Power Banks & UPS Batteries (${uiState.batterySources.size})") {
                    uiState.batterySources.forEach { bat ->
                        val wh = PowerResilienceCalculator.effectiveEnergyWh(bat)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bat.name, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(
                                    text = "$wh Wh nominal${bat.ratedMah?.let { " ($it mAh @ ${bat.cellVoltageV}V)" }.orEmpty()} • ~${bat.typicalEfficiencyPercent.toInt()}% eff.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AuditColors.TextSecondary
                                )
                            }
                            IconButton(onClick = { onDeleteBattery(bat.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = AuditColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    OutlinedButton(onClick = { showAddBattery = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Power Bank / UPS (mAh or Wh)")
                    }
                }
            }

            item(key = "pwr_check") {
                V3Card(title = "Offline Connectivity Recovery Checklist") {
                    PowerResilienceCalculator.recoveryChecklist.forEach { step ->
                        val checked = step.id in uiState.resilienceChecklistIds
                        Row(verticalAlignment = Alignment.Top) {
                            Checkbox(checked = checked, onCheckedChange = { onToggleChecklist(step.id) })
                            Column(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                                Text(step.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Text(step.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddEquipment) {
        var name by remember { mutableStateOf("") }
        var estW by remember { mutableStateOf("10") }
        var measW by remember { mutableStateOf("") }
        var essential by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showAddEquipment = false },
            containerColor = AuditColors.Surface,
            title = { Text("Add Networking Equipment Load", color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Device Name") }, singleLine = true)
                    OutlinedTextField(value = estW, onValueChange = { estW = it }, label = { Text("Estimated Watts (W)") }, singleLine = true)
                    OutlinedTextField(value = measW, onValueChange = { measW = it }, label = { Text("Measured Watts (optional, overrides estimate)") }, singleLine = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Essential during outage", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = essential, onCheckedChange = { essential = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val w = estW.toDoubleOrNull() ?: 0.0
                    if (name.isNotBlank() && w > 0) {
                        onSaveEquipment(PowerEquipmentItem(UUID.randomUUID().toString(), name.trim(), w, measW.toDoubleOrNull(), essential))
                        showAddEquipment = false
                    }
                }) { Text("Save", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAddEquipment = false }) { Text("Cancel") } }
        )
    }

    if (showAddBattery) {
        var name by remember { mutableStateOf("") }
        var whText by remember { mutableStateOf("") }
        var mahText by remember { mutableStateOf("20000") }
        var cellV by remember { mutableStateOf("3.7") }
        var effText by remember { mutableStateOf("82") }
        var isUps by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddBattery = false },
            containerColor = AuditColors.Surface,
            title = { Text("Add Battery / UPS Source", color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Battery Name") }, singleLine = true)
                    OutlinedTextField(value = whText, onValueChange = { whText = it }, label = { Text("Rated Wh (preferred if printed)") }, singleLine = true)
                    OutlinedTextField(value = mahText, onValueChange = { mahText = it }, label = { Text("OR Rated mAh (cell rating)") }, singleLine = true)
                    OutlinedTextField(value = cellV, onValueChange = { cellV = it }, label = { Text("Cell Voltage (V, usually 3.7V)") }, singleLine = true)
                    OutlinedTextField(value = effText, onValueChange = { effText = it }, label = { Text("Conversion Efficiency (%, e.g. 82)") }, singleLine = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Dedicated UPS unit", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = isUps, onCheckedChange = { isUps = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onSaveBattery(
                            BatterySourceItem(
                                id = UUID.randomUUID().toString(),
                                name = name.trim(),
                                ratedMah = mahText.toIntOrNull(),
                                cellVoltageV = cellV.toDoubleOrNull() ?: 3.7,
                                ratedWh = whText.toDoubleOrNull(),
                                typicalEfficiencyPercent = effText.toDoubleOrNull() ?: 82.0,
                                isUps = isUps
                            )
                        )
                        showAddBattery = false
                    }
                }) { Text("Save", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAddBattery = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RuntimeChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineHelpLibraryScreen(
    bookmarkedIds: Set<String>,
    initialArticleId: String?,
    onBack: () -> Unit,
    onToggleBookmark: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var bookmarkedOnly by remember { mutableStateOf(false) }
    var openArticle by remember(initialArticleId) {
        mutableStateOf(initialArticleId?.let { OfflineTroubleshootingLibrary.findById(it) })
    }

    val filtered = remember(query, bookmarkedOnly, bookmarkedIds) {
        OfflineTroubleshootingLibrary.search(query, bookmarkedOnly, bookmarkedIds)
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = { if (openArticle != null) openArticle = null else onBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary)
                    }
                },
                title = { Text(openArticle?.title ?: "Offline Troubleshooting Library", style = MaterialTheme.typography.titleMedium, maxLines = 1) },
                actions = {
                    openArticle?.let { art ->
                        val isBm = art.id in bookmarkedIds
                        IconButton(onClick = { onToggleBookmark(art.id) }) {
                            Icon(
                                imageVector = if (isBm) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = "Bookmark",
                                tint = if (isBm) AuditColors.Amber else AuditColors.TextSecondary
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        val selected = openArticle
        if (selected != null) {
            ArticleDetailBody(selected, Modifier.fillMaxSize().padding(innerPadding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "help_search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted) },
                        placeholder = { Text("Search 26 offline guides (Wi-Fi, DNS, VPN, Shizuku, Recovery)...", style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !bookmarkedOnly, onClick = { bookmarkedOnly = false }, label = { Text("All (${OfflineTroubleshootingLibrary.articles.size})") })
                        FilterChip(selected = bookmarkedOnly, onClick = { bookmarkedOnly = true }, label = { Text("Bookmarked (${bookmarkedIds.size})") })
                    }
                }
                items(filtered, key = { it.id }) { art ->
                    val bm = art.id in bookmarkedIds
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { openArticle = art },
                        shape = RoundedCornerShape(12.dp),
                        color = AuditColors.Surface,
                        border = BorderStroke(1.dp, AuditColors.Border)
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(art.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                Spacer(Modifier.height(2.dp))
                                Text(art.symptoms.firstOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary, maxLines = 2)
                                Spacer(Modifier.height(4.dp))
                                StatusPill(art.category, AuditColors.Cyan, AuditColors.SurfaceElevated)
                            }
                            IconButton(onClick = { onToggleBookmark(art.id) }) {
                                Icon(
                                    imageVector = if (bm) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = "Bookmark",
                                    tint = if (bm) AuditColors.Amber else AuditColors.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleDetailBody(article: TroubleshootingArticle, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { StatusPill("${article.category} • 100% Offline Guide", AuditColors.Cyan, AuditColors.CyanMuted) }
        item { V3Card("Symptoms") { article.symptoms.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary) } } }
        item { V3Card("Probable Causes") { article.probableCauses.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary) } } }
        item { V3Card("Simple Verification Steps") { article.verificationSteps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary) } } }
        item { V3Card("Safe Corrective Actions") { article.safeCorrectiveActions.forEach { Text("✓ $it", style = MaterialTheme.typography.bodySmall, color = AuditColors.Emerald) } } }
        item { V3Card("When to Contact Manufacturer or ISP") { Text(article.whenToContactSupport, style = MaterialTheme.typography.bodySmall, color = AuditColors.Amber) } }
    }
}
