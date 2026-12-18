package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.components.trustColors
import com.lanaudit.app.ui.theme.AuditColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class MapNode(
    val device: DeviceInfo,
    val position: Offset, // Logical coordinates centred around (0, 0)
    val isPreviouslyObservedOnly: Boolean
)

@Composable
fun NetworkMapView(
    uiState: LanAuditUiState,
    onOpenDevice: (DeviceInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var selectedCategory by remember { mutableStateOf<DeviceCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showPreviouslyObserved by remember { mutableStateOf(false) }
    var groupByCategory by remember { mutableStateOf(true) }
    var selectedNode by remember { mutableStateOf<MapNode?>(null) }

    // Combine currently observed devices with optional previously observed baseline devices
    val combinedDevices = remember(uiState.devices, uiState.baselineComparison, showPreviouslyObserved, selectedCategory, searchQuery) {
        val currentPairs = uiState.devices.map { it to false }
        val historicalPairs = if (showPreviouslyObserved) {
            uiState.baselineComparison?.notCurrentlyVisible.orEmpty().map { it to true }
        } else {
            emptyList()
        }
        val all = currentPairs + historicalPairs
        val q = searchQuery.trim().lowercase()
        all.filter { (d, _) ->
            val catOk = selectedCategory == null || d.isGateway || d.category == selectedCategory
            val qOk = q.isEmpty() || d.isGateway ||
                d.displayName.lowercase().contains(q) ||
                d.ip.contains(q) ||
                (d.vendor?.lowercase()?.contains(q) == true)
            catOk && qOk
        }
    }

    // Scalable deterministic layout supporting 5 to 100+ devices without overlapping labels
    val nodes = remember(combinedDevices, groupByCategory) {
        computeLogicalLayout(combinedDevices, groupByCategory)
    }

    val availableCategories = remember(uiState.devices) {
        uiState.devices.map { it.category }.distinct().sortedBy { it.displayLabel }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Honest topology disclosure banner
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = AuditColors.Surface,
            border = BorderStroke(1.dp, AuditColors.Border)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = AuditColors.Cyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Logical inventory map — dashed lines indicate inferred local subnet association, not verified physical cabling or mesh hops.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
            }
        }

        // Search & quick map toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = AuditColors.TextMuted)
                        }
                    }
                },
                placeholder = { Text("Highlight device...", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextMuted) }
            )
            IconButton(
                onClick = {
                    val maxRadius = nodes.maxOfOrNull { hypot(it.position.x, it.position.y) }?.coerceAtLeast(180f) ?: 180f
                    val minDim = minOf(canvasSize.width, canvasSize.height).toFloat().coerceAtLeast(300f)
                    scale = ((minDim * 0.43f) / maxRadius).coerceIn(0.35f, 1.4f)
                    pan = Offset.Zero
                }
            ) {
                Icon(Icons.Rounded.FitScreen, contentDescription = "Fit to screen", tint = AuditColors.Cyan)
            }
            IconButton(
                onClick = {
                    scale = 1f
                    pan = Offset.Zero
                }
            ) {
                Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Reset view", tint = AuditColors.TextSecondary)
            }
        }

        // Controls row: Group by Category, Previously Observed, Category Filters
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = groupByCategory,
                onClick = { groupByCategory = !groupByCategory },
                label = { Text("Group by Category", style = MaterialTheme.typography.labelMedium) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AuditColors.PurpleMuted,
                    selectedLabelColor = AuditColors.Purple,
                    containerColor = AuditColors.Surface,
                    labelColor = AuditColors.TextSecondary
                )
            )
            FilterChip(
                selected = showPreviouslyObserved,
                onClick = { showPreviouslyObserved = !showPreviouslyObserved },
                label = { Text("Previously Observed", style = MaterialTheme.typography.labelMedium) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AuditColors.AmberMuted,
                    selectedLabelColor = AuditColors.Amber,
                    containerColor = AuditColors.Surface,
                    labelColor = AuditColors.TextSecondary
                )
            )
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All (${uiState.devices.size})", style = MaterialTheme.typography.labelMedium) }
            )
            availableCategories.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    label = { Text(cat.displayLabel, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        // Interactive Map Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(AuditColors.Surface)
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        scale = (scale * zoomChange).coerceIn(0.3f, 3.2f)
                        pan += panChange
                    }
                }
                .pointerInput(nodes, scale, pan, canvasSize) {
                    detectTapGestures { tapOffset ->
                        val centre = Offset(canvasSize.width / 2f, canvasSize.height / 2f) + pan
                        val hit = nodes.minByOrNull { node ->
                            val screenPos = centre + node.position * scale
                            hypot(tapOffset.x - screenPos.x, tapOffset.y - screenPos.y)
                        }
                        if (hit != null) {
                            val screenPos = centre + hit.position * scale
                            val dist = hypot(tapOffset.x - screenPos.x, tapOffset.y - screenPos.y)
                            selectedNode = if (dist <= 54f) hit else null
                        } else {
                            selectedNode = null
                        }
                    }
                }
        ) {
            if (nodes.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No devices to display on map", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("Run a local network audit from Dashboard to populate the logical map.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                }
            } else {
                val labelPaint = remember {
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.rgb(226, 232, 240)
                        textSize = 24f
                        textAlign = android.graphics.Paint.Align.CENTER
                        isAntiAlias = true
                    }
                }
                val glyphPaint = remember {
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.WHITE
                        textSize = 24f
                        isFakeBoldText = true
                        textAlign = android.graphics.Paint.Align.CENTER
                        isAntiAlias = true
                    }
                }
                val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centre = Offset(size.width / 2f, size.height / 2f) + pan
                    val gwNode = nodes.firstOrNull { it.device.isGateway }
                    val gwScreen = gwNode?.let { centre + it.position * scale } ?: centre

                    // Draw subtle logical range rings
                    for (ringR in listOf(195f, 325f, 455f)) {
                        drawCircle(
                            color = AuditColors.Border.copy(alpha = 0.35f),
                            radius = ringR * scale,
                            center = gwScreen,
                            style = Stroke(width = 1f)
                        )
                    }

                    // Draw dashed inferred logical links from gateway to each device
                    for (node in nodes) {
                        if (node.device.isGateway) continue
                        val pos = centre + node.position * scale
                        val lineColor = if (node.isPreviouslyObservedOnly) {
                            AuditColors.TextMuted.copy(alpha = 0.35f)
                        } else {
                            AuditColors.Border.copy(alpha = 0.85f)
                        }
                        drawLine(
                            color = lineColor,
                            start = gwScreen,
                            end = pos,
                            strokeWidth = if (selectedNode?.device?.id == node.device.id) 3f else 1.5f,
                            pathEffect = dashEffect
                        )
                    }

                    // Draw nodes & smart non-cluttered labels
                    val showAllLabels = nodes.size <= 24 || scale >= 1.15f
                    for (node in nodes) {
                        val pos = centre + node.position * scale
                        val isGw = node.device.isGateway
                        val isSelected = selectedNode?.device?.id == node.device.id
                        val radius = (if (isGw) 28f else 20f) * scale.coerceIn(0.65f, 1.45f)

                        val fillColor = when {
                            isGw -> AuditColors.Cyan
                            node.isPreviouslyObservedOnly -> AuditColors.TextMuted
                            node.device.trust == TrustClassification.TRUSTED -> AuditColors.Emerald
                            node.device.trust == TrustClassification.GUEST -> AuditColors.Cyan
                            node.device.trust == TrustClassification.REQUIRES_REVIEW -> AuditColors.Amber
                            else -> AuditColors.Purple
                        }

                        if (isSelected) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.25f),
                                radius = radius + 9f,
                                center = pos
                            )
                        }

                        drawCircle(
                            color = fillColor.copy(alpha = if (node.isPreviouslyObservedOnly) 0.45f else 0.92f),
                            radius = radius,
                            center = pos
                        )
                        drawCircle(
                            color = AuditColors.Background,
                            radius = radius,
                            center = pos,
                            style = Stroke(width = 2.5f)
                        )

                        // Short category code inside node
                        val code = categoryShortCode(node.device.category)
                        glyphPaint.textSize = (if (isGw) 22f else 18f) * scale.coerceIn(0.7f, 1.3f)
                        drawContext.canvas.nativeCanvas.drawText(code, pos.x, pos.y + (glyphPaint.textSize * 0.34f), glyphPaint)

                        if (showAllLabels || isGw || isSelected || node.device.isFavorite) {
                            labelPaint.textSize = (20f * scale.coerceIn(0.72f, 1.15f))
                            val raw = node.device.displayName
                            val label = if (raw.length > 18) raw.take(17).trimEnd() + "…" else raw
                            drawContext.canvas.nativeCanvas.drawText(label, pos.x, pos.y + radius + labelPaint.textSize + 4f, labelPaint)
                        }
                    }
                }

                // Legend overlay (top-left)
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = AuditColors.Background.copy(alpha = 0.82f)
                ) {
                    Text(
                        text = "Pinch to zoom • Drag to pan • Tap node  (${nodes.size} shown)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AuditColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                // Selected node detail card overlay (bottom)
                selectedNode?.let { sel ->
                    val d = sel.device
                    val (tFg, tBg) = trustColors(d.trust)
                    Card(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Background.copy(alpha = 0.96f)),
                        border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(d.displayName, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    StatusPill(if (sel.isPreviouslyObservedOnly) "Previously Observed" else d.trust.displayLabel, tFg, tBg)
                                }
                                Text(
                                    text = "${d.ip}  •  ${d.category.displayLabel}  •  ${d.vendor ?: "Unknown"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuditColors.TextSecondary
                                )
                            }
                            if (!sel.isPreviouslyObservedOnly) {
                                Button(
                                    onClick = { onOpenDevice(d) },
                                    colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420)),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Inspect")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeLogicalLayout(
    items: List<Pair<DeviceInfo, Boolean>>,
    groupByCategory: Boolean
): List<MapNode> {
    if (items.isEmpty()) return emptyList()
    val result = mutableListOf<MapNode>()
    val gatewayPair = items.firstOrNull { it.first.isGateway }
    if (gatewayPair != null) {
        result.add(MapNode(gatewayPair.first, Offset.Zero, gatewayPair.second))
    }

    val others = items.filterNot { it.first.isGateway }
        .let { list ->
            if (groupByCategory) list.sortedBy { it.first.category.ordinal } else list
        }

    // Distribute across concentric rings so 5, 15, 30, 50, or 100 devices remain cleanly spaced
    var index = 0
    var ring = 1
    while (index < others.size) {
        val radius = 195f + (ring - 1) * 130f
        val capacity = (ring * 10).coerceAtMost(32)
        val countOnRing = minOf(capacity, others.size - index)
        val angleOffset = if (ring % 2 == 0) (PI / countOnRing) else 0.0
        for (slot in 0 until countOnRing) {
            val (device, isOld) = others[index++]
            val angle = angleOffset + (2.0 * PI * slot / countOnRing) - (PI / 2.0)
            val x = (radius * cos(angle)).toFloat()
            val y = (radius * sin(angle)).toFloat()
            result.add(MapNode(device, Offset(x, y), isOld))
        }
        ring++
    }
    return result
}

private fun categoryShortCode(cat: DeviceCategory): String = when (cat) {
    DeviceCategory.ROUTER -> "GW"
    DeviceCategory.ACCESS_POINT -> "AP"
    DeviceCategory.MESH_NODE -> "MSH"
    DeviceCategory.CAMERA -> "CAM"
    DeviceCategory.SMARTPHONE, DeviceCategory.PHONE_OR_TABLET -> "PHN"
    DeviceCategory.TABLET -> "TAB"
    DeviceCategory.LAPTOP -> "LAP"
    DeviceCategory.DESKTOP, DeviceCategory.COMPUTER -> "PC"
    DeviceCategory.SMART_TV, DeviceCategory.MEDIA -> "TV"
    DeviceCategory.SMART_SPEAKER -> "SPK"
    DeviceCategory.GAMES_CONSOLE -> "GAM"
    DeviceCategory.PRINTER -> "PRT"
    DeviceCategory.NAS_OR_SERVER -> "NAS"
    DeviceCategory.IOT -> "IOT"
    DeviceCategory.SMART_APPLIANCE -> "APP"
    DeviceCategory.UNKNOWN -> "?"
}
