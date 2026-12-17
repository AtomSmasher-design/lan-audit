package com.lanaudit.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.ShizukuState
import com.lanaudit.app.ui.theme.AuditColors

@Composable
fun ShizukuCard(
    state: ShizukuState,
    lookup: com.lanaudit.app.shizuku.MacLookup,
    onTestMac: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRequestPermission: () -> Unit,
    onRefreshStatus: () -> Unit,
    onImportRouterList: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state == ShizukuState.READY) {
        val accent = if (lookup.count > 0) AuditColors.Emerald else MaterialTheme.colorScheme.onSurface
        Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (lookup.busy) "Checking Shizuku access (up to 30 seconds)…" else lookup.message,
                    style = MaterialTheme.typography.bodySmall, color = accent)
                lookup.gatewayAddress?.let { address ->
                    var showAddress by remember(lookup) { mutableStateOf(false) }
                    if (showAddress) {
                        Text("Last gateway MAC: $address", style = MaterialTheme.typography.bodyMedium)
                    }
                    androidx.compose.material3.TextButton(onClick = { showAddress = !showAddress }) {
                        Text(if (showAddress) "Hide gateway MAC" else "Show gateway MAC")
                    }
                }
                OutlinedButton(onClick = onTestMac, enabled = !lookup.busy) { Text("Test MAC access") }
                Text("Reads the local neighbour table only. Run a scan to update inventory.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    var expandedInstructions by remember { mutableStateOf(false) }

    val (title, subtitle) = when (state) {
        ShizukuState.NOT_INSTALLED ->
            "Enable MAC & Vendor Lookup (Shizuku)" to
                "Android 10+ hides ARP MAC addresses from standard apps. Install Shizuku (no root needed) or paste your router's client list to identify device manufacturers."
        ShizukuState.NOT_RUNNING ->
            "Shizuku Installed — Service Stopped" to
                "Start Shizuku via Wireless Debugging so LAN Audit can read your local ARP table for MAC & vendor lookup."
        ShizukuState.PERMISSION_REQUIRED ->
            "Authorize Shizuku Access" to
                "Shizuku is running! Tap Authorize to allow read-only local neighbor table (ip neigh) lookups."
        ShizukuState.READY -> "" to ""
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = AuditColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefreshStatus, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Shizuku status",
                        tint = AuditColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AuditColors.TextSecondary
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (state) {
                    ShizukuState.NOT_INSTALLED -> {
                        Button(
                            onClick = onInstallShizuku,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuditColors.Emerald,
                                contentColor = Color(0xFF041A13)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Shop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play Store", maxLines = 1)
                        }
                    }
                    ShizukuState.NOT_RUNNING -> {
                        Button(
                            onClick = onOpenShizuku,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuditColors.Amber,
                                contentColor = Color(0xFF1F1604)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Shizuku", maxLines = 1)
                        }
                    }
                    ShizukuState.PERMISSION_REQUIRED -> {
                        Button(
                            onClick = onRequestPermission,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuditColors.Emerald,
                                contentColor = Color(0xFF041A13)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Authorize", maxLines = 1)
                        }
                    }
                    ShizukuState.READY -> Unit
                }

                OutlinedButton(
                    onClick = onImportRouterList,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, AuditColors.Border),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import List", maxLines = 1)
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedInstructions = !expandedInstructions }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Quick setup instructions (no root)",
                    style = MaterialTheme.typography.labelMedium,
                    color = AuditColors.Cyan
                )
                Icon(
                    imageVector = if (expandedInstructions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = AuditColors.Cyan,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expandedInstructions) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AuditColors.SurfaceElevated,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "1. Install Shizuku from Google Play.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextPrimary
                        )
                        Text(
                            text = "2. Enable Developer Options -> Wireless Debugging in Android Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextPrimary
                        )
                        Text(
                            text = "3. Open Shizuku -> Pairing -> enter the pairing code, then tap Start.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextPrimary
                        )
                        Text(
                            text = "4. Return to LAN Audit, tap Refresh -> Authorize, and run a scan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}
