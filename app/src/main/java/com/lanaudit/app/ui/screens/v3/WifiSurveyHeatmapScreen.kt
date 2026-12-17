package com.lanaudit.app.ui.screens.v3

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.HeatmapEngine
import com.lanaudit.app.diagnostics.RfCoverageSimulator
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.VirtualFloorWall
import com.lanaudit.app.model.WallMaterial
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WifiSurveyHeatmapScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onCreateProperty: (String, String) -> Unit,
    onAddFloor: (String, String) -> Unit,
    onDeleteProperty: (String) -> Unit,
    onAttachFloorPlan: (propertyId: String, floorId: String) -> Unit,
    onLoadAttachmentBytes: suspend (String) -> ByteArray?,
    onRecordPin: (propertyId: String, floorId: String, room: String, routerPos: String, xNorm: Float, yNorm: Float) -> Unit,
    onDeletePin: (String) -> Unit,
    onSaveVirtualWall: (VirtualFloorWall) -> Unit = {},
    onSaveProposedAp: (ProposedApNode) -> Unit = {},
    onClearFloorSimulation: (propertyId: String, floorId: String) -> Unit = { _, _ -> }
) {
    var selectedPropertyId by remember(uiState.surveyProperties) {
        mutableStateOf(uiState.surveyProperties.firstOrNull()?.id)
    }
    val selectedProperty = uiState.surveyProperties.firstOrNull { it.id == selectedPropertyId }
        ?: uiState.surveyProperties.firstOrNull()

    var selectedFloorId by remember(selectedProperty) {
        mutableStateOf(selectedProperty?.floors?.firstOrNull()?.id)
    }
    val selectedFloor = selectedProperty?.floors?.firstOrNull { it.id == selectedFloorId }
        ?: selectedProperty?.floors?.firstOrNull()

    var roomName by remember { mutableStateOf("") }
    var routerPosition by remember { mutableStateOf("Current Position") }
    var tapX by remember { mutableFloatStateOf(0.5f) }
    var tapY by remember { mutableFloatStateOf(0.5f) }
    var showCreatePropDialog by remember { mutableStateOf(false) }
    var showAddFloorDialog by remember { mutableStateOf(false) }
    var floorBitmap by remember(selectedFloor?.floorPlanAttachmentId) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(selectedFloor?.floorPlanAttachmentId) {
        val attId = selectedFloor?.floorPlanAttachmentId
        if (attId != null) {
            val bytes = onLoadAttachmentBytes(attId)
            floorBitmap = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        } else {
            floorBitmap = null
        }
    }

    val floorPoints = remember(uiState.heatmapPoints, selectedProperty?.id, selectedFloor?.id) {
        if (selectedProperty == null || selectedFloor == null) emptyList()
        else uiState.heatmapPoints.filter { it.propertyId == selectedProperty.id && it.floorId == selectedFloor.id }
    }
    val floorWalls = remember(uiState.virtualFloorWalls, selectedProperty?.id, selectedFloor?.id) {
        if (selectedProperty == null || selectedFloor == null) emptyList()
        else uiState.virtualFloorWalls.filter { it.propertyId == selectedProperty.id && it.floorId == selectedFloor.id }
    }
    val floorProposedAps = remember(uiState.proposedApNodes, selectedProperty?.id, selectedFloor?.id) {
        if (selectedProperty == null || selectedFloor == null) emptyList()
        else uiState.proposedApNodes.filter { it.propertyId == selectedProperty.id && it.floorId == selectedFloor.id }
    }

    var simulatorMode by remember { mutableStateOf(false) }
    var simToolMode by remember { mutableStateOf("AP") } // "AP" or "WALL"
    var selectedWallMaterial by remember { mutableStateOf(WallMaterial.BRICK_MASONRY) }
    var selectedBandLabel by remember { mutableStateOf("5 GHz") }
    var floorWidthMetres by remember { mutableFloatStateOf(12f) }
    var wallStartPt by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    val idwGrid = remember(floorPoints) { HeatmapEngine.generateIdwGrid(floorPoints, cols = 22, rows = 16) }
    val simResult = remember(floorProposedAps, floorWalls, floorPoints, floorWidthMetres) {
        RfCoverageSimulator.simulateFloor(
            proposedAps = floorProposedAps,
            walls = floorWalls,
            measuredPoints = floorPoints,
            floorWidthMetres = floorWidthMetres,
            cols = 22,
            rows = 16
        )
    }
    val roomRows = remember(floorPoints) { HeatmapEngine.buildRoomComparison(floorPoints) }
    val posRows = remember(floorPoints) { HeatmapEngine.compareRouterPositions(floorPoints) }
    val recs = remember(roomRows) { HeatmapEngine.generatePracticalRecommendations(roomRows) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Wi-Fi Survey & Signal Heatmap", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hm_props") {
                V3Card(title = "Property & Floor Selection") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        uiState.surveyProperties.forEach { prop ->
                            FilterChip(
                                selected = prop.id == selectedProperty?.id,
                                onClick = { selectedPropertyId = prop.id },
                                label = { Text(prop.name) }
                            )
                        }
                        OutlinedButton(onClick = { showCreatePropDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text("Property")
                        }
                    }

                    if (selectedProperty != null) {
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            selectedProperty.floors.forEach { fl ->
                                FilterChip(
                                    selected = fl.id == selectedFloor?.id,
                                    onClick = { selectedFloorId = fl.id },
                                    label = { Text(fl.name) }
                                )
                            }
                            OutlinedButton(onClick = { showAddFloorDialog = true }) { Text("+ Floor") }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (selectedFloor != null) {
                                OutlinedButton(
                                    onClick = { onAttachFloorPlan(selectedProperty.id, selectedFloor.id) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (selectedFloor.floorPlanAttachmentId != null) "Replace Floor Plan" else "Attach Encrypted Floor Plan", maxLines = 1)
                                }
                            }
                            TextButton(onClick = { onDeleteProperty(selectedProperty.id) }) {
                                Text("Delete", color = AuditColors.Coral)
                            }
                        }
                    }
                }
            }

            if (selectedProperty != null && selectedFloor != null) {
                item(key = "hm_mode_toggle") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !simulatorMode,
                            onClick = { simulatorMode = false; wallStartPt = null },
                            label = { Text("Measured Heatmap") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = simulatorMode,
                            onClick = { simulatorMode = true },
                            label = { Text("RF AP Simulator (Modelled)") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item(key = "hm_canvas") {
                    V3Card(
                        title = if (simulatorMode) {
                            "Offline RF Attenuation & AP Placement Simulator"
                        } else {
                            "Interactive Approximate Heatmap — Tap to Place Pin"
                        }
                    ) {
                        if (simulatorMode) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = AuditColors.AmberMuted,
                                border = BorderStroke(1.dp, AuditColors.Amber.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = simResult.disclaimer,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuditColors.TextPrimary,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilterChip(
                                    selected = simToolMode == "AP",
                                    onClick = { simToolMode = "AP"; wallStartPt = null },
                                    label = { Text("Tap: Place AP (${floorProposedAps.size})") }
                                )
                                FilterChip(
                                    selected = simToolMode == "WALL",
                                    onClick = { simToolMode = "WALL"; wallStartPt = null },
                                    label = { Text("2-Tap: Draw Wall (${floorWalls.size})") }
                                )
                                listOf(8f, 12f, 18f).forEach { w ->
                                    FilterChip(
                                        selected = floorWidthMetres == w,
                                        onClick = { floorWidthMetres = w },
                                        label = { Text("${w.toInt()}m wide") }
                                    )
                                }
                            }
                            if (simToolMode == "WALL") {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    WallMaterial.entries.forEach { mat ->
                                        FilterChip(
                                            selected = selectedWallMaterial == mat,
                                            onClick = { selectedWallMaterial = mat },
                                            label = { Text(mat.displayLabel) }
                                        )
                                    }
                                }
                                Text(
                                    text = if (wallStartPt == null) "Tap wall start point on floor plan." else "Now tap wall end point to place ${selectedWallMaterial.displayLabel}.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuditColors.Cyan
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("5 GHz", "2.4 GHz").forEach { band ->
                                        FilterChip(
                                            selected = selectedBandLabel == band,
                                            onClick = { selectedBandLabel = band },
                                            label = { Text(band) }
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Solid circles mark actual measured locations. Translucent shaded cells are approximate IDW interpolations only — unmeasured areas stay unshaded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextMuted
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .background(AuditColors.SurfaceElevated, RoundedCornerShape(12.dp))
                                .pointerInput(simulatorMode, simToolMode, selectedWallMaterial, selectedBandLabel, selectedProperty.id, selectedFloor.id) {
                                    detectTapGestures { offset ->
                                        val nx = (offset.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                                        val ny = (offset.y / size.height.toFloat()).coerceIn(0.03f, 0.97f)
                                        if (!simulatorMode) {
                                            tapX = nx
                                            tapY = ny
                                        } else if (simToolMode == "AP") {
                                            onSaveProposedAp(
                                                ProposedApNode(
                                                    id = "ap_${UUID.randomUUID().toString().take(8)}",
                                                    propertyId = selectedProperty.id,
                                                    floorId = selectedFloor.id,
                                                    label = "AP-${floorProposedAps.size + 1}",
                                                    xNorm = nx,
                                                    yNorm = ny,
                                                    bandLabel = selectedBandLabel
                                                )
                                            )
                                        } else {
                                            val start = wallStartPt
                                            if (start == null) {
                                                wallStartPt = nx to ny
                                            } else {
                                                onSaveVirtualWall(
                                                    VirtualFloorWall(
                                                        id = "wall_${UUID.randomUUID().toString().take(8)}",
                                                        propertyId = selectedProperty.id,
                                                        floorId = selectedFloor.id,
                                                        x1Norm = start.first,
                                                        y1Norm = start.second,
                                                        x2Norm = nx,
                                                        y2Norm = ny,
                                                        material = selectedWallMaterial
                                                    )
                                                )
                                                wallStartPt = null
                                            }
                                        }
                                    }
                                }
                        ) {
                            floorBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Encrypted Floor Plan",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize(),
                                    alpha = 0.72f
                                )
                            }
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                if (simulatorMode && simResult.gridDbm.isNotEmpty()) {
                                    val cols = simResult.cols
                                    val rows = simResult.rows
                                    val cellW = size.width / cols
                                    val cellH = size.height / rows
                                    for (r in 0 until rows) {
                                        for (c in 0 until cols) {
                                            val rssi = simResult.gridDbm[r][c].roundToInt()
                                            drawRect(
                                                color = rssiToHeatColor(rssi).copy(alpha = 0.38f),
                                                topLeft = Offset(c * cellW, r * cellH),
                                                size = Size(cellW + 1f, cellH + 1f)
                                            )
                                        }
                                    }
                                    // Draw virtual walls
                                    floorWalls.forEach { w ->
                                        val wallColor = when (w.material) {
                                            WallMaterial.REINFORCED_CONCRETE -> Color(0xFFF43F5E)
                                            WallMaterial.BRICK_MASONRY -> Color(0xFFF59E0B)
                                            else -> Color(0xFF94A3B8)
                                        }
                                        drawLine(
                                            color = wallColor,
                                            start = Offset(w.x1Norm * size.width, w.y1Norm * size.height),
                                            end = Offset(w.x2Norm * size.width, w.y2Norm * size.height),
                                            strokeWidth = 7f
                                        )
                                    }
                                    wallStartPt?.let { (sx, sy) ->
                                        drawCircle(AuditColors.Amber, radius = 9f, center = Offset(sx * size.width, sy * size.height))
                                    }
                                    // Draw proposed AP markers
                                    floorProposedAps.forEach { ap ->
                                        val cx = ap.xNorm * size.width
                                        val cy = ap.yNorm * size.height
                                        drawCircle(AuditColors.Cyan.copy(alpha = 0.28f), radius = 22f, center = Offset(cx, cy))
                                        drawCircle(Color.White, radius = 10f, center = Offset(cx, cy))
                                        drawCircle(AuditColors.Cyan, radius = 7f, center = Offset(cx, cy))
                                    }
                                } else {
                                    val cols = idwGrid.firstOrNull()?.size ?: 0
                                    val rows = idwGrid.size
                                    if (cols > 0 && rows > 0) {
                                        val cellW = size.width / cols
                                        val cellH = size.height / rows
                                        for (r in 0 until rows) {
                                            for (c in 0 until cols) {
                                                val rssi = idwGrid[r][c] ?: continue
                                                drawRect(
                                                    color = rssiToHeatColor(rssi).copy(alpha = 0.34f),
                                                    topLeft = Offset(c * cellW, r * cellH),
                                                    size = Size(cellW + 1f, cellH + 1f)
                                                )
                                            }
                                        }
                                    }
                                    // Measured pins (distinct opaque markers with crisp ring)
                                    floorPoints.forEach { pt ->
                                        val cx = pt.xNorm * size.width
                                        val cy = pt.yNorm * size.height
                                        drawCircle(Color.Black.copy(alpha = 0.7f), radius = 11f, center = Offset(cx, cy))
                                        drawCircle(rssiToHeatColor(pt.avgRssiDbm), radius = 8f, center = Offset(cx, cy))
                                    }
                                    // Crosshair for next pin placement
                                    val tx = tapX * size.width
                                    val ty = tapY * size.height
                                    drawCircle(AuditColors.Cyan, radius = 12f, center = Offset(tx, ty), alpha = 0.35f)
                                    drawCircle(AuditColors.Cyan, radius = 4f, center = Offset(tx, ty))
                                }
                            }
                        }

                        if (simulatorMode) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (floorProposedAps.isEmpty()) {
                                        "Tap the floor plan to place 1 or more proposed AP / Mesh nodes."
                                    } else {
                                        "Modelled avg: ${simResult.averageSimulatedDbm} dBm • Path loss n=${"%.2f".format(simResult.pathLossExponent)} (${if (simResult.calibratedFromMeasurements) "calibrated" else "default"})"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AuditColors.TextSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (floorProposedAps.isNotEmpty() || floorWalls.isNotEmpty()) {
                                    TextButton(onClick = {
                                        wallStartPt = null
                                        onClearFloorSimulation(selectedProperty.id, selectedFloor.id)
                                    }) {
                                        Text("Reset Model", color = AuditColors.Coral)
                                    }
                                }
                            }
                            if (simResult.roomComparisons.isNotEmpty()) {
                                Text(
                                    text = "Modelled vs Measured Rooms (Dead zones: ${simResult.measuredDeadZoneRooms} -> ${simResult.simulatedDeadZoneRooms}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AuditColors.Cyan
                                )
                                simResult.roomComparisons.forEach { rc ->
                                    val deltaStr = "${if (rc.deltaDb >= 0) "+" else ""}${rc.deltaDb} dB"
                                    V3KeyVal(
                                        rc.roomName,
                                        "${rc.measuredAvgDbm} -> ${rc.simulatedDbm} dBm ($deltaStr, ${rc.crossedWallsCount} wall(s))"
                                    )
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = roomName,
                                    onValueChange = { roomName = it },
                                    label = { Text("Room Name") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = routerPosition,
                                    onValueChange = { routerPosition = it },
                                    label = { Text("Router Position") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    onRecordPin(selectedProperty.id, selectedFloor.id, roomName, routerPosition, tapX, tapY)
                                    roomName = ""
                                },
                                enabled = !uiState.isRecordingSurvey && uiState.wifiLiveMetrics.isConnected,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = AuditColors.Cyan, contentColor = Color(0xFF041420))
                            ) {
                                Text(if (uiState.isRecordingSurvey) "Sampling 5 Wi-Fi Readings..." else "Measure & Pin Here (${uiState.wifiLiveMetrics.rssiDbm ?: "--"} dBm)")
                            }
                        }
                    }
                }

                item(key = "hm_rooms") {
                    V3Card(title = "Room Comparison Report (${roomRows.size} Rooms)") {
                        if (roomRows.isEmpty()) {
                            Text("Tap a spot on the map above and record room readings to compare rooms.", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        } else {
                            roomRows.forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.roomName, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                        Text("${row.sampleCount} pin(s) • Range ${row.minRssiDbm} to ${row.maxRssiDbm} dBm (±${row.variationDb} dB) • ${row.bandsObserved.joinToString("/").ifBlank { "Wi-Fi" }}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                                    }
                                    StatusPill("${row.avgRssiDbm} dBm", rssiToHeatColor(row.avgRssiDbm), AuditColors.SurfaceElevated)
                                }
                            }
                        }
                    }
                }

                if (posRows.size >= 2) {
                    item(key = "hm_positions") {
                        val posA = posRows[0].positionLabel
                        val posB = posRows[1].positionLabel
                        val dbDeltas = remember(floorPoints, posA, posB) {
                            HeatmapEngine.compareSurveysDeltaDb(
                                beforePoints = floorPoints.filter { it.routerPositionLabel == posB },
                                afterPoints = floorPoints.filter { it.routerPositionLabel == posA }
                            )
                        }
                        V3Card(title = "Router Position Comparison (Linear dB Delta)") {
                            posRows.forEach { pos ->
                                V3KeyVal(pos.positionLabel, "Avg ${pos.overallAvgRssiDbm} dBm (${pos.pointCount} pins • weakest: ${pos.weakestRoom} ${pos.weakestRssiDbm} dBm)")
                            }
                            if (dbDeltas.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("Room-by-Room Change ($posB -> $posA, strictly in dB):", style = MaterialTheme.typography.labelMedium, color = AuditColors.Cyan)
                                dbDeltas.forEach { d ->
                                    V3KeyVal(d.roomName, "${d.beforeAvgDbm} -> ${d.afterAvgDbm} dBm (${if (d.deltaDb >= 0) "+" else ""}${d.deltaDb} dB • ${d.interpretation})")
                                }
                            }
                        }
                    }
                }

                item(key = "hm_recs") {
                    V3Card(title = "Measurement-Supported Recommendations") {
                        recs.forEach { r ->
                            Text("• $r", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                        }
                    }
                }

                if (floorPoints.isNotEmpty()) {
                    item(key = "hm_pins") {
                        V3Card(title = "Recorded Measurement Pins (${floorPoints.size})") {
                            floorPoints.forEach { pt ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${pt.roomName} (${pt.routerPositionLabel}): ${pt.avgRssiDbm} dBm", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onDeletePin(pt.id) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete pin", tint = AuditColors.TextMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePropDialog) {
        var pName by remember { mutableStateOf("Home") }
        var fName by remember { mutableStateOf("Ground Floor") }
        AlertDialog(
            onDismissRequest = { showCreatePropDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Create Property Survey", color = AuditColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pName, onValueChange = { pName = it }, label = { Text("Property Name") }, singleLine = true)
                    OutlinedTextField(value = fName, onValueChange = { fName = it }, label = { Text("First Floor Name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { onCreateProperty(pName, fName); showCreatePropDialog = false }) { Text("Create", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showCreatePropDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddFloorDialog && selectedProperty != null) {
        var fName by remember { mutableStateOf("First Floor") }
        AlertDialog(
            onDismissRequest = { showAddFloorDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Add Floor to ${selectedProperty.name}", color = AuditColors.TextPrimary) },
            text = { OutlinedTextField(value = fName, onValueChange = { fName = it }, label = { Text("Floor Name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { onAddFloor(selectedProperty.id, fName); showAddFloorDialog = false }) { Text("Add", color = AuditColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAddFloorDialog = false }) { Text("Cancel") } }
        )
    }
}

private fun rssiToHeatColor(rssiDbm: Int): Color = when {
    rssiDbm >= -55 -> AuditColors.Emerald
    rssiDbm >= -67 -> AuditColors.Cyan
    rssiDbm >= -76 -> AuditColors.Amber
    else -> AuditColors.Coral
}
