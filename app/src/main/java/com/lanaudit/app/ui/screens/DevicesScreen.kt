package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.DeviceFilter
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceSortOption
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.DeviceCard
import com.lanaudit.app.ui.theme.AuditColors

@Composable
fun DevicesScreen(
    uiState: LanAuditUiState,
    onSelectFilter: (DeviceFilter) -> Unit,
    onSelectSort: (DeviceSortOption) -> Unit,
    onSearchChange: (String) -> Unit,
    onDeviceClick: (DeviceInfo) -> Unit,
    onToggleFavorite: (DeviceInfo) -> Unit,
    onStartScan: () -> Unit,
    onOpenImportDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = AuditColors.TextMuted)
                            }
                        }
                    },
                    placeholder = {
                        Text("Search IP, name, room, owner, vendor...", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted)
                    }
                )

                Box {
                    OutlinedButton(
                        onClick = { sortMenuExpanded = true },
                        border = BorderStroke(1.dp, AuditColors.Border),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", tint = AuditColors.Cyan, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                        DeviceSortOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (opt == uiState.sortOption) "✓ ${opt.label}" else opt.label,
                                        color = if (opt == uiState.sortOption) AuditColors.Cyan else AuditColors.TextPrimary
                                    )
                                },
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSort(opt)
                                }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DeviceFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        DeviceFilter.ALL -> uiState.devices.count { it.trust != com.lanaudit.app.model.TrustClassification.RETIRED }
                        DeviceFilter.TRUSTED -> uiState.trustedCount
                        DeviceFilter.UNKNOWN -> uiState.unknownCount
                        DeviceFilter.CAMERAS -> uiState.cameraCount
                        DeviceFilter.POSSIBLE_CAMERAS -> uiState.devices.count { com.lanaudit.app.model.DeviceNames.possibleCamera(it) }
                        DeviceFilter.WATCHLIST -> uiState.watchlistCount
                        DeviceFilter.REVIEW -> uiState.reviewCount
                        DeviceFilter.RETIRED -> uiState.retiredCount
                    }
                    FilterChip(
                        selected = uiState.selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text("${filter.label} ($count)", style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AuditColors.CyanMuted,
                            selectedLabelColor = AuditColors.Cyan,
                            containerColor = AuditColors.Surface,
                            labelColor = AuditColors.TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = uiState.selectedFilter == filter,
                            borderColor = AuditColors.Border,
                            selectedBorderColor = AuditColors.Cyan.copy(alpha = 0.6f)
                        )
                    )
                }
            }
        }

        val filtered = uiState.filteredDevices
        val previous = remember(uiState.devices, uiState.history, uiState.listNetwork) {
            com.lanaudit.app.model.InventoryNames.previous(uiState.devices, uiState.history, uiState.listNetwork)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (uiState.devices.isEmpty()) {
                item(key = "empty_devices") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, AuditColors.Border)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("No Devices Audited Yet", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Run a local network audit or import your router's attached devices table to build your offline inventory.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onStartScan,
                                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Start Audit") }
                                OutlinedButton(
                                    onClick = onOpenImportDialog,
                                    border = BorderStroke(1.dp, AuditColors.Border),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Import List")
                                }
                            }
                        }
                    }
                }
            } else if (filtered.isEmpty()) {
                item(key = "empty_filter") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = AuditColors.Surface,
                        border = BorderStroke(1.dp, AuditColors.Border)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No matching devices", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                            TextButton(onClick = {
                                onSelectFilter(DeviceFilter.ALL)
                                onSearchChange("")
                            }) {
                                Text("Reset filters", color = AuditColors.Cyan)
                            }
                        }
                    }
                }
            } else {
                items(filtered, key = { "${it.id}_${it.ip}" }) { device ->
                    DeviceCard(
                        device = device,
                        onClick = { onDeviceClick(device) },
                        onToggleFavorite = { onToggleFavorite(device) }
                    )
                }
            }
            if (uiState.selectedFilter == DeviceFilter.ALL && uiState.searchQuery.isBlank() && uiState.devices.isNotEmpty()) {
                item(key = "coverage") {
                    Column(Modifier.fillMaxWidth().padding(8.dp)) {
                        Text("What this phone can see", style = MaterialTheme.typography.titleSmall)
                        Text("Some devices only appear in the router’s connected list. Import that list to compare names. Older entries are not proof of a current connection.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onOpenImportDialog) { Text("Import router list") }
                        if (previous.isNotEmpty()) {
                            Text("Not seen in this audit", style = MaterialTheme.typography.titleSmall)
                            previous.forEach { entry ->
                                Spacer(Modifier.height(8.dp))
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                                val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,
                                    java.text.DateFormat.SHORT).format(java.util.Date(entry.lastSeen))
                                Text("Last seen: $time", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                if (entry.ambiguous) Text("Identity unconfirmed: something is using the same IP, but there is no MAC to confirm what it is.",
                                    style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}
