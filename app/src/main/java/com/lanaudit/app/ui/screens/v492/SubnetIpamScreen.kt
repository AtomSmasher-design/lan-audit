package com.lanaudit.app.ui.screens.v492

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lanaudit.app.diagnostics.IpSlotState
import com.lanaudit.app.diagnostics.SubnetIpamEngine
import com.lanaudit.app.diagnostics.SubnetSlot
import com.lanaudit.app.model.IpAllocationNote
import com.lanaudit.app.model.SubnetZone
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SubnetIpamScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onSaveAllocation: (IpAllocationNote) -> Unit,
    onDeleteAllocation: (String) -> Unit,
    onSharePlan: (String) -> Unit
) {
    val report = uiState.subnetIpamReport
    if (report == null) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Subnet planner unavailable", color = AuditColors.TextPrimary)
            Text("This view requires a connected IPv4 /24 network. Other network sizes and unknown addresses are not shown.", color = AuditColors.TextSecondary)
            TextButton(onClick = onBack) { Text("Back") }
        }
        return
    }
    var selectedSlot by remember(uiState.network.wifiSsid, report.subnetCidr, uiState.activeProfileId) { mutableStateOf<SubnetSlot?>(null) }
    var filterOccupiedOnly by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Subnet & IPAM Planner", color = AuditColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = { onSharePlan(SubnetIpamEngine.exportPlanCsv(report, redacted = false)) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share IP Plan CSV", tint = AuditColors.Cyan)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background)
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "plan_notice") { Text("Reservations are local notes shared by IP address across networks. Review before sharing. No router settings are changed.", color = AuditColors.TextSecondary) }
            item(key = "ipam_summary") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.GridView, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(report.subnetCidr, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary)
                            }
                            StatusPill("${report.utilisationPercent}% Allocated", AuditColors.Cyan, AuditColors.CyanMuted)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill("Last audit: ${report.liveCount}", AuditColors.Emerald, AuditColors.EmeraldMuted)
                            StatusPill("Reserved: ${report.reservedCount}", AuditColors.Purple, AuditColors.PurpleMuted)
                            StatusPill("Historical: ${report.historicalOnlyCount}", AuditColors.Amber, AuditColors.AmberMuted)
                            StatusPill("Unobserved: ${report.freeCount}", AuditColors.TextSecondary, AuditColors.SurfaceElevated)
                        }
                        Text(
                            text = "Largest unobserved range (availability unverified): ${report.largestContiguousFreeBlock}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onSharePlan(SubnetIpamEngine.exportPlanCsv(report, redacted = false)) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Share CSV Plan")
                            }
                            OutlinedButton(
                                onClick = { onSharePlan(SubnetIpamEngine.exportPlanCsv(report, redacted = true)) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Share Redacted")
                            }
                        }
                    }
                }
            }

            if (report.collisionAlerts.isNotEmpty()) {
                item(key = "ipam_collisions") {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.AmberMuted),
                        border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.55f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AuditColors.Amber, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${report.collisionAlerts.size} Multi-MAC IP Overlap(s) Observed", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                            }
                            report.collisionAlerts.take(5).forEach { alert ->
                                Text("• ${alert.summary}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }

            item(key = "ipam_legend") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("VISUAL /24 ADDRESS MAP (TAP ANY HOST)", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        FilterChip(
                            selected = filterOccupiedOnly,
                            onClick = { filterOccupiedOnly = !filterOccupiedOnly },
                            label = { Text(if (filterOccupiedOnly) "Occupied Only" else "All 254 Hosts", fontSize = 11.sp) }
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LegendChip("Gateway", AuditColors.Cyan)
                        LegendChip("Handset", AuditColors.Purple)
                        LegendChip("Trusted", AuditColors.Emerald)
                        LegendChip("Camera/IoT", AuditColors.Amber)
                        LegendChip("Unknown", AuditColors.Coral)
                        LegendChip("Reserved", Color(0xFF6366F1))
                        LegendChip("History", Color(0xFF475569))
                    }
                }
            }

            item(key = "ipam_grid") {
                val displaySlots = remember(report.slots, filterOccupiedOnly) {
                    if (filterOccupiedOnly) report.slots.filter { it.state != IpSlotState.FREE } else report.slots
                }
                val chunked = remember(displaySlots) { displaySlots.chunked(16) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    chunked.forEach { rowSlots ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            rowSlots.forEach { slot ->
                                val bg = slotColor(slot.state)
                                val borderCol = if (slot.hasCollisionWarning) AuditColors.Amber else Color.Transparent
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(bg)
                                        .border(if (slot.hasCollisionWarning) 1.5.dp else 0.dp, borderCol, RoundedCornerShape(4.dp))
                                        .clickable { selectedSlot = slot },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = slot.hostOctet.toString(),
                                        fontSize = 7.sp,
                                        fontWeight = if (slot.state != IpSlotState.FREE) FontWeight.Bold else FontWeight.Normal,
                                        color = if (slot.state == IpSlotState.FREE) AuditColors.TextMuted else Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (rowSlots.size < 16) {
                                repeat(16 - rowSlots.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "ipam_zones") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("RECOMMENDED SUBNET ALLOCATION ZONES", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                        SubnetZone.entries.filter { it != SubnetZone.UNALLOCATED }.forEach { z ->
                            val count = report.zoneBreakdown[z] ?: 0
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${z.displayLabel} (${z.rangeHint})", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                                Text("$count used", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    selectedSlot?.let { slot ->
        var labelInput by remember(slot.ipAddress) {
            mutableStateOf(slot.reservation?.label ?: slot.liveDevice?.displayName ?: slot.historicalNames.firstOrNull() ?: "")
        }
        var notesInput by remember(slot.ipAddress) { mutableStateOf(slot.reservation?.notes ?: "") }
        var zoneInput by remember(slot.ipAddress) { mutableStateOf(slot.recommendedZone) }

        AlertDialog(
            onDismissRequest = { selectedSlot = null },
            containerColor = AuditColors.SurfaceElevated,
            title = {
                Text(slot.ipAddress, fontFamily = FontFamily.Monospace, color = AuditColors.TextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(slot.state.displayLabel, AuditColors.Cyan, AuditColors.CyanMuted)
                    if (slot.liveDevice != null) {
                        Text("Last matching audit: ${slot.liveDevice.displayName} (${slot.liveDevice.category.displayLabel})", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        slot.liveDevice.mac?.let { Text("MAC: $it", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextSecondary) }
                    }
                    if (slot.historicalMacs.isNotEmpty()) {
                        Text("Observed MACs (${slot.historicalMacs.size}): ${slot.historicalMacs.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
                    }
                    if (slot.hasCollisionWarning) {
                        Text("Warning: Multiple MAC addresses observed on this IP across local audits.", style = MaterialTheme.typography.bodySmall, color = AuditColors.Amber)
                    }
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Reservation / Device Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notesInput,
                        onValueChange = { notesInput = it },
                        label = { Text("Static DHCP / VLAN Notes") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            SubnetZone.INFRASTRUCTURE,
                            SubnetZone.SERVERS_PRINTERS,
                            SubnetZone.CAMERAS_IOT,
                            SubnetZone.CLIENT_DHCP,
                            SubnetZone.RESERVED_STATIC
                        ).forEach { z ->
                            FilterChip(
                                selected = zoneInput == z,
                                onClick = { zoneInput = z },
                                label = { Text(z.displayLabel.take(14), fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveAllocation(
                            IpAllocationNote(
                                ipAddress = slot.ipAddress,
                                label = labelInput.trim().ifBlank { "Reserved ${slot.ipAddress}" },
                                zone = zoneInput,
                                notes = notesInput.trim(),
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                        )
                        selectedSlot = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = AuditColors.Background)
                ) { Text("Save Reservation") }
            },
            dismissButton = {
                Row {
                    if (slot.reservation != null) {
                        IconButton(onClick = {
                            onDeleteAllocation(slot.ipAddress)
                            selectedSlot = null
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete reservation", tint = AuditColors.Coral)
                        }
                    }
                    TextButton(onClick = { selectedSlot = null }) { Text("Close") }
                }
            }
        )
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = AuditColors.TextSecondary)
    }
}

private fun slotColor(state: IpSlotState): Color = when (state) {
    IpSlotState.GATEWAY -> AuditColors.Cyan
    IpSlotState.THIS_HANDSET -> AuditColors.Purple
    IpSlotState.LIVE_TRUSTED -> AuditColors.Emerald
    IpSlotState.LIVE_IOT_CAMERA -> AuditColors.Amber
    IpSlotState.LIVE_UNKNOWN_REVIEW -> AuditColors.Coral
    IpSlotState.RESERVED_OFFLINE -> Color(0xFF6366F1)
    IpSlotState.HISTORICAL_ONLY -> Color(0xFF475569)
    IpSlotState.FREE -> Color(0xFF172030)
}
