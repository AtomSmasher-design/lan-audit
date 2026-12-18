package com.lanaudit.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.ExposureSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GatewayCard(
    gateway: DeviceInfo,
    network: NetworkContextInfo,
    onOpenRouterAdmin: (String) -> Unit,
    onOpenGatewayAudit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val webTitle = gateway.openPorts.firstNotNullOfOrNull { it.httpTitle }
    val httpBanner = gateway.openPorts.firstNotNullOfOrNull { it.banner }
    val hardware = com.lanaudit.app.model.InventoryNames.gatewayHardwareSummary(gateway)

    val preferredAdminUrl = buildString {
        val openPorts = gateway.openPorts.map { it.port }.toSet()
        when {
            443 in openPorts -> append("https://${gateway.ip}")
            8443 in openPorts -> append("https://${gateway.ip}:8443")
            8080 in openPorts -> append("http://${gateway.ip}:8080")
            else -> append("http://${gateway.ip}")
        }
    }

    val oneLineRecommendation = when {
        gateway.exposureFlags.any { it.severity == ExposureSeverity.WARNING } ->
            gateway.exposureFlags.first { it.severity == ExposureSeverity.WARNING }.recommendation
        gateway.ssdpInfo != null ->
            "UPnP/SSDP responded on your gateway — review UPnP & port-forwarding rules in the router admin page."
        else ->
            "Verify your router admin password is unique, firmware is current, and IoT cameras use Guest Wi-Fi / VLAN."
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AuditColors.CyanMuted
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Router,
                            contentDescription = "Gateway",
                            tint = AuditColors.Cyan,
                            modifier = Modifier.padding(8.dp).size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Gateway / Router",
                            style = MaterialTheme.typography.titleMedium,
                            color = AuditColors.TextPrimary
                        )
                        Text(
                            text = gateway.ip,
                            style = MaterialTheme.typography.labelSmall,
                            color = AuditColors.Cyan
                        )
                    }
                }

                StatusPill(
                    text = "${gateway.completedChecklistCount}/${gateway.checklist.size} Audited",
                    fg = if (gateway.completedChecklistCount == gateway.checklist.size && gateway.checklist.isNotEmpty()) {
                        AuditColors.Emerald
                    } else {
                        AuditColors.Cyan
                    },
                    bg = if (gateway.completedChecklistCount == gateway.checklist.size && gateway.checklist.isNotEmpty()) {
                        AuditColors.EmeraldMuted
                    } else {
                        AuditColors.CyanMuted
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = hardware.headline,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = AuditColors.TextPrimary
            )

            val secondaryLines = listOfNotNull(
                hardware.friendlyName?.let { "UPnP name: $it" },
                webTitle?.takeIf { it.length <= 48 }?.let { "Web UI: $it" }
            )
            if (secondaryLines.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = secondaryLines.joinToString("  •  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            }

            val metaParts = listOfNotNull(
                gateway.mac?.let { "MAC $it" },
                gateway.hostname?.takeIf { it != gateway.ip }?.let { "Host $it" },
                httpBanner?.let { "Server: $it" }
            )
            if (metaParts.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = metaParts.joinToString("  •  "),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = AuditColors.TextSecondary
                )
            }

            Spacer(Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                network.wifiSecurityLabel?.let { sec ->
                    val weak = (sec.contains("Open", true) && !sec.contains("Enhanced", true)) || sec.contains("WEP", true)
                    StatusPill(
                        text = "Wi-Fi: $sec",
                        fg = if (weak) AuditColors.Coral else AuditColors.Emerald,
                        bg = if (weak) AuditColors.CoralMuted else AuditColors.EmeraldMuted
                    )
                }
                if (gateway.ssdpInfo != null) {
                    StatusPill(
                        text = "UPnP / SSDP Active",
                        fg = AuditColors.Amber,
                        bg = AuditColors.AmberMuted
                    )
                }
                gateway.openPorts.take(6).forEach { pf ->
                    StatusPill(
                        text = "${pf.port}/${pf.serviceName}",
                        fg = AuditColors.TextPrimary,
                        bg = AuditColors.SurfaceElevated
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = AuditColors.SurfaceElevated
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (gateway.needsReview) Icons.Rounded.WarningAmber else Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (gateway.needsReview) AuditColors.Amber else AuditColors.Emerald,
                        modifier = Modifier.size(16.dp).padding(top = 1.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = oneLineRecommendation,
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onOpenRouterAdmin(preferredAdminUrl) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuditColors.Cyan,
                        contentColor = Color(0xFF041420)
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Admin Page", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onOpenGatewayAudit,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, AuditColors.Border),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Router Audit", maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bg
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
