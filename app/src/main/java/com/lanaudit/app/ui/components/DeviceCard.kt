package com.lanaudit.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.ExposureSeverity
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceCard(
    device: DeviceInfo,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = categoryAccentColor(device.category)
    val accentBg = categoryAccentBg(device.category)
    val borderColor = when {
        device.maxExposureSeverity == ExposureSeverity.WARNING -> AuditColors.Coral.copy(alpha = 0.5f)
        device.trust == TrustClassification.REQUIRES_REVIEW -> AuditColors.Amber.copy(alpha = 0.55f)
        device.isFavorite -> AuditColors.Amber.copy(alpha = 0.45f)
        device.trust == TrustClassification.TRUSTED -> AuditColors.Emerald.copy(alpha = 0.3f)
        device.category == DeviceCategory.CAMERA -> AuditColors.Purple.copy(alpha = 0.4f)
        else -> AuditColors.Border
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accentBg
                ) {
                    Icon(
                        imageVector = categoryIcon(device.category),
                        contentDescription = device.category.displayLabel,
                        tint = accent,
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = device.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = AuditColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(6.dp))
                        val (trustFg, trustBg) = trustColors(device.trust)
                        StatusPill(if (device.trust == TrustClassification.UNKNOWN) "Unreviewed" else device.trust.displayLabel, trustFg, trustBg)
                    }

                    Spacer(Modifier.height(2.dp))

                    val subLine = buildString {
                        append(device.ip)
                        if (!device.mac.isNullOrBlank()) {
                            append("  •  ")
                            append(device.mac)
                        }
                    }
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = AuditColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (device.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (device.isFavorite) "Remove from watchlist" else "Pin to watchlist",
                        tint = if (device.isFavorite) AuditColors.Amber else AuditColors.TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(com.lanaudit.app.model.DeviceNames.reason(device),
                style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
            val metaBits = listOfNotNull(
                com.lanaudit.app.model.DeviceNames.adapter(device)?.takeUnless {
                    device.displayName.contains(it, true) || com.lanaudit.app.model.DeviceNames.reason(device).contains(it, true)
                }?.let { "Adapter: $it" },
                device.category.displayLabel.takeUnless { device.category == DeviceCategory.UNKNOWN || device.displayName == device.category.displayLabel },
                device.ownerLabel.takeIf { it.isNotBlank() }?.let { "Owner: $it" },
                device.locationRoom.takeIf { it.isNotBlank() }
            )
            if (metaBits.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = metaBits.joinToString("  •  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (device.notes.isNotEmpty() || device.openPorts.isNotEmpty() || device.needsReview) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (device.isGateway) {
                        StatusPill("GATEWAY", AuditColors.Cyan, AuditColors.CyanMuted)
                    }
                    when (device.maxExposureSeverity) {
                        ExposureSeverity.WARNING -> StatusPill("Warning", AuditColors.Coral, AuditColors.CoralMuted)
                        ExposureSeverity.REVIEW -> StatusPill("Review", AuditColors.Amber, AuditColors.AmberMuted)
                        else -> Unit
                    }

                    device.notes.take(2).forEach { note ->
                        StatusPill(note, AuditColors.TextPrimary, AuditColors.SurfaceElevated)
                    }

                    if (device.openPorts.isNotEmpty()) {
                        val portSummary = device.openPorts.take(4).joinToString(",") { it.port.toString() } +
                            if (device.openPorts.size > 4) "+${device.openPorts.size - 4}" else ""
                        StatusPill("Ports: $portSummary", AuditColors.Cyan, AuditColors.CyanMuted)
                    }
                }
            }
        }
    }
}

fun trustColors(trust: TrustClassification): Pair<Color, Color> = when (trust) {
    TrustClassification.TRUSTED -> AuditColors.Emerald to AuditColors.EmeraldMuted
    TrustClassification.GUEST -> AuditColors.Cyan to AuditColors.CyanMuted
    TrustClassification.UNKNOWN -> AuditColors.TextSecondary to AuditColors.SurfaceElevated
    TrustClassification.REQUIRES_REVIEW -> AuditColors.Amber to AuditColors.AmberMuted
    TrustClassification.RETIRED -> AuditColors.TextMuted to AuditColors.SurfaceElevated
}

fun categoryIcon(category: DeviceCategory): ImageVector = when (category) {
    DeviceCategory.ROUTER -> Icons.Rounded.Router
    DeviceCategory.ACCESS_POINT -> Icons.Rounded.WifiTethering
    DeviceCategory.MESH_NODE -> Icons.Rounded.Hub
    DeviceCategory.CAMERA -> Icons.Rounded.Videocam
    DeviceCategory.IOT -> Icons.Rounded.Sensors
    DeviceCategory.SMART_APPLIANCE -> Icons.Rounded.Kitchen
    DeviceCategory.SMART_SPEAKER -> Icons.Rounded.Speaker
    DeviceCategory.SMART_TV, DeviceCategory.MEDIA -> Icons.Rounded.Tv
    DeviceCategory.GAMES_CONSOLE -> Icons.Rounded.SportsEsports
    DeviceCategory.SMARTPHONE, DeviceCategory.PHONE_OR_TABLET -> Icons.Rounded.Smartphone
    DeviceCategory.TABLET -> Icons.Rounded.TabletAndroid
    DeviceCategory.LAPTOP -> Icons.Rounded.Laptop
    DeviceCategory.DESKTOP -> Icons.Rounded.DesktopWindows
    DeviceCategory.COMPUTER -> Icons.Rounded.Computer
    DeviceCategory.NAS_OR_SERVER -> Icons.Rounded.Storage
    DeviceCategory.PRINTER -> Icons.Rounded.Print
    DeviceCategory.UNKNOWN -> Icons.Rounded.DevicesOther
}

fun categoryAccentColor(category: DeviceCategory): Color = when (category) {
    DeviceCategory.ROUTER, DeviceCategory.ACCESS_POINT, DeviceCategory.MESH_NODE -> AuditColors.Cyan
    DeviceCategory.CAMERA -> AuditColors.Purple
    DeviceCategory.IOT, DeviceCategory.SMART_APPLIANCE, DeviceCategory.SMART_SPEAKER -> AuditColors.Amber
    DeviceCategory.NAS_OR_SERVER -> AuditColors.Emerald
    else -> AuditColors.TextSecondary
}

fun categoryAccentBg(category: DeviceCategory): Color = when (category) {
    DeviceCategory.ROUTER, DeviceCategory.ACCESS_POINT, DeviceCategory.MESH_NODE -> AuditColors.CyanMuted
    DeviceCategory.CAMERA -> AuditColors.PurpleMuted
    DeviceCategory.IOT, DeviceCategory.SMART_APPLIANCE, DeviceCategory.SMART_SPEAKER -> AuditColors.AmberMuted
    DeviceCategory.NAS_OR_SERVER -> AuditColors.EmeraldMuted
    else -> AuditColors.SurfaceElevated
}
