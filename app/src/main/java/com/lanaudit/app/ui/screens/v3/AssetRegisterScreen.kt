package com.lanaudit.app.ui.screens.v3

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.ui.ExportKind
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AssetRegisterScreen(
    uiState: LanAuditUiState,
    highlightedAssetId: String?,
    onBack: () -> Unit,
    onSaveAsset: (PersonalAsset) -> Unit,
    onDeleteAsset: (String) -> Unit,
    onRegenerateQr: (String) -> Unit,
    onPickAssetImage: (assetId: String, isReceipt: Boolean) -> Unit,
    onLoadAttachmentBytes: suspend (String) -> ByteArray?,
    onExportA4Labels: () -> Unit,
    onScanQrCamera: () -> Unit,
    onScanQrImage: () -> Unit,
    onManualQrLookup: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<AssetCategory?>(null) }
    var showRetired by remember { mutableStateOf(false) }
    var editingAsset by remember { mutableStateOf<PersonalAsset?>(null) }
    var viewingAsset by remember(highlightedAssetId, uiState.personalAssets) {
        mutableStateOf(highlightedAssetId?.let { id -> uiState.personalAssets.firstOrNull { it.id == id } })
    }
    var showManualLookupDialog by remember { mutableStateOf(false) }

    val currency = uiState.dashboardPrefs.currencySymbol
    val activeAssets = remember(uiState.personalAssets) { uiState.personalAssets.filter { !it.retired } }
    val totalValue = remember(activeAssets) { activeAssets.mapNotNull { it.purchasePriceGbp }.sum() }

    val filtered = remember(uiState.personalAssets, search, selectedCategory, showRetired) {
        val q = search.trim().lowercase()
        uiState.personalAssets.filter { a ->
            val retOk = if (showRetired) a.retired else !a.retired
            val catOk = selectedCategory == null || a.category == selectedCategory
            val qOk = q.isEmpty() ||
                a.name.lowercase().contains(q) ||
                a.manufacturer.lowercase().contains(q) ||
                a.model.lowercase().contains(q) ||
                a.room.lowercase().contains(q) ||
                a.qrOpaqueId.lowercase().contains(q)
            retOk && catOk && qOk
        }
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary) }
                },
                title = { Text("Personal Asset Register & QR", style = MaterialTheme.typography.titleMedium) },
                actions = {
                    IconButton(onClick = onExportA4Labels) {
                        Icon(Icons.Rounded.Print, contentDescription = "Export A4 QR label sheet", tint = AuditColors.Cyan)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingAsset = PersonalAsset(
                        id = UUID.randomUUID().toString(),
                        qrOpaqueId = QrCodeEngine.generateOpaqueAssetId(),
                        name = "",
                        createdAtEpochMs = System.currentTimeMillis()
                    )
                },
                containerColor = AuditColors.Cyan,
                contentColor = Color(0xFF041420)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add personal asset")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "asset_summary") {
                V3Card(title = "Equipment Overview (Private — Excluded From Network Reports)", borderColor = AuditColors.Cyan.copy(alpha = 0.4f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(Modifier.padding(10.dp)) {
                                Text("ACTIVE ITEMS", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text("${activeAssets.size}", style = MaterialTheme.typography.titleLarge, color = AuditColors.Cyan)
                            }
                        }
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = AuditColors.SurfaceElevated) {
                            Column(Modifier.padding(10.dp)) {
                                Text("RECORDED VALUE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text("$currency${"%.2f".format(Locale.UK, totalValue)}", style = MaterialTheme.typography.titleLarge, color = AuditColors.Emerald)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onScanQrCamera, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan QR", maxLines = 1)
                        }
                        OutlinedButton(onClick = onScanQrImage, modifier = Modifier.weight(1f)) {
                            Text("QR Photo", maxLines = 1)
                        }
                        OutlinedButton(onClick = { showManualLookupDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Type ID", maxLines = 1)
                        }
                    }
                    Text(
                        text = "QR labels encode ONLY a random opaque ID (LA-ASSET-...) — zero MACs, IPs, serials, passwords, or personal notes. Scanned URLs/commands are strictly blocked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuditColors.TextMuted
                    )
                }
            }

            item(key = "asset_filter") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AuditColors.TextMuted) },
                        placeholder = { Text("Search assets by name, model, room, or QR ID...", style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(10.dp)
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = !showRetired && selectedCategory == null, onClick = { showRetired = false; selectedCategory = null }, label = { Text("Active") })
                        FilterChip(selected = showRetired, onClick = { showRetired = !showRetired }, label = { Text("Retired (${uiState.personalAssets.count { it.retired }})") })
                        listOf(AssetCategory.ROUTER, AssetCategory.TRAVEL_ROUTER, AssetCategory.LAPTOP, AssetCategory.SMARTPHONE, AssetCategory.CCTV_CAMERA, AssetCategory.POWER_BANK).forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                label = { Text(cat.displayLabel) }
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item(key = "asset_empty") {
                    V3Card("No Equipment Recorded Yet") {
                        Text(
                            text = "Tap + to register personal equipment such as your router, travel router, smartphone, laptop, security cameras, NAS, or power banks. Serial numbers, photos, and receipts stay encrypted locally and are never included in LAN audit exports.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                    }
                }
            } else {
                items(filtered, key = { it.id }) { asset ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { viewingAsset = asset },
                        shape = RoundedCornerShape(12.dp),
                        color = AuditColors.Surface,
                        border = BorderStroke(1.dp, if (asset.id == highlightedAssetId) AuditColors.Cyan else AuditColors.Border)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(asset.name.ifBlank { "Unnamed Asset" }, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                StatusPill(asset.category.displayLabel, AuditColors.Cyan, AuditColors.SurfaceElevated)
                            }
                            Text(
                                text = listOfNotNull(
                                    asset.manufacturer.takeIf { it.isNotBlank() },
                                    asset.model.takeIf { it.isNotBlank() },
                                    asset.room.takeIf { it.isNotBlank() }
                                ).joinToString(" • ").ifBlank { asset.qrOpaqueId },
                                style = MaterialTheme.typography.bodySmall,
                                color = AuditColors.TextSecondary
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(asset.qrOpaqueId, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = AuditColors.TextMuted)
                                asset.purchasePriceGbp?.let {
                                    Text("$currency${"%.2f".format(Locale.UK, it)}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Emerald)
                                }
                            }
                            if (asset.warrantyExpiryIso.isNotBlank()) {
                                Text("Warranty until: ${asset.warrantyExpiryIso}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Amber)
                            }
                        }
                    }
                }
            }
        }
    }

    viewingAsset?.let { asset ->
        val freshAsset = uiState.personalAssets.firstOrNull { it.id == asset.id } ?: asset
        AssetDetailQrDialog(
            asset = freshAsset,
            currency = currency,
            onDismiss = { viewingAsset = null },
            onEdit = { viewingAsset = null; editingAsset = freshAsset },
            onDelete = { viewingAsset = null; onDeleteAsset(freshAsset.id) },
            onRegenerateQr = { onRegenerateQr(freshAsset.id) },
            onAttachPhoto = { onPickAssetImage(freshAsset.id, false) },
            onAttachReceipt = { onPickAssetImage(freshAsset.id, true) },
            onLoadAttachmentBytes = onLoadAttachmentBytes
        )
    }

    editingAsset?.let { asset ->
        AssetEditorDialog(
            initial = asset,
            onDismiss = { editingAsset = null },
            onSave = { updated -> onSaveAsset(updated); editingAsset = null }
        )
    }

    if (showManualLookupDialog) {
        var typed by remember { mutableStateOf("LA-ASSET-") }
        AlertDialog(
            onDismissRequest = { showManualLookupDialog = false },
            containerColor = AuditColors.Surface,
            title = { Text("Manual Opaque QR ID Lookup", color = AuditColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text("Opaque Asset ID") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { showManualLookupDialog = false; onManualQrLookup(typed) }) {
                    Text("Find Asset", color = AuditColors.Cyan)
                }
            },
            dismissButton = { TextButton(onClick = { showManualLookupDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AssetDetailQrDialog(
    asset: PersonalAsset,
    currency: String,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRegenerateQr: () -> Unit,
    onAttachPhoto: () -> Unit,
    onAttachReceipt: () -> Unit,
    onLoadAttachmentBytes: suspend (String) -> ByteArray?
) {
    val qrBitmap = remember(asset.qrOpaqueId) {
        runCatching { QrCodeEngine.renderQrBitmap(asset.qrOpaqueId, 320) }.getOrNull()
    }
    var photoBitmap by remember(asset.photoAttachmentId) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(asset.photoAttachmentId) {
        val id = asset.photoAttachmentId
        if (id != null) {
            val bytes = onLoadAttachmentBytes(id)
            photoBitmap = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        } else {
            photoBitmap = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuditColors.Surface,
        title = { Text(asset.name, color = AuditColors.TextPrimary) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(420.dp)) {
                item {
                    qrBitmap?.let { bmp ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(color = Color.White, shape = RoundedCornerShape(10.dp)) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Opaque Asset QR Code",
                                    modifier = Modifier.size(168.dp).padding(8.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = asset.qrOpaqueId,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = AuditColors.Cyan
                    )
                }
                item {
                    V3KeyVal("Category", asset.category.displayLabel)
                    if (asset.manufacturer.isNotBlank()) V3KeyVal("Manufacturer", asset.manufacturer)
                    if (asset.model.isNotBlank()) V3KeyVal("Model", asset.model)
                    if (asset.serialNumber.isNotBlank()) V3KeyVal("Serial Number", asset.serialNumber)
                    if (asset.purchaseDateIso.isNotBlank()) V3KeyVal("Purchase Date", asset.purchaseDateIso)
                    asset.purchasePriceGbp?.let { V3KeyVal("Price", "$currency${"%.2f".format(Locale.UK, it)}") }
                    if (asset.retailer.isNotBlank()) V3KeyVal("Retailer", asset.retailer)
                    if (asset.warrantyExpiryIso.isNotBlank()) V3KeyVal("Warranty Expiry", asset.warrantyExpiryIso)
                    if (asset.firmwareVersion.isNotBlank()) V3KeyVal("Firmware / OS", "${asset.firmwareVersion} ${asset.operatingSystem}".trim())
                    if (asset.room.isNotBlank()) V3KeyVal("Room / Owner", "${asset.room} ${asset.owner}".trim())
                    if (asset.notes.isNotBlank()) Text("Notes: ${asset.notes}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                }
                photoBitmap?.let { pBmp ->
                    item {
                        Text("Encrypted Equipment Photograph:", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                        Image(
                            bitmap = pBmp.asImageBitmap(),
                            contentDescription = "Equipment Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(120.dp)
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onAttachPhoto, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (asset.photoAttachmentId != null) "Replace Photo" else "Add Photo", maxLines = 1)
                        }
                        OutlinedButton(onClick = onAttachReceipt, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (asset.receiptAttachmentId != null) "Receipt ✓" else "Add Receipt", maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = onRegenerateQr, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Regenerate Opaque QR ID")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text("Edit", color = AuditColors.Cyan) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Delete", color = AuditColors.Coral) }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssetEditorDialog(
    initial: PersonalAsset,
    onDismiss: () -> Unit,
    onSave: (PersonalAsset) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var category by remember { mutableStateOf(initial.category) }
    var manufacturer by remember { mutableStateOf(initial.manufacturer) }
    var model by remember { mutableStateOf(initial.model) }
    var serial by remember { mutableStateOf(initial.serialNumber) }
    var purchaseDate by remember { mutableStateOf(initial.purchaseDateIso) }
    var price by remember { mutableStateOf(initial.purchasePriceGbp?.toString() ?: "") }
    var retailer by remember { mutableStateOf(initial.retailer) }
    var warranty by remember { mutableStateOf(initial.warrantyExpiryIso) }
    var firmware by remember { mutableStateOf(initial.firmwareVersion) }
    var room by remember { mutableStateOf(initial.room) }
    var notes by remember { mutableStateOf(initial.notes) }
    var retired by remember { mutableStateOf(initial.retired) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuditColors.Surface,
        title = { Text(if (initial.name.isBlank()) "Register Equipment" else "Edit Asset", color = AuditColors.TextPrimary) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(420.dp)) {
                item {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Equipment Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AssetCategory.entries.forEach { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.displayLabel, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    OutlinedTextField(value = manufacturer, onValueChange = { manufacturer = it }, label = { Text("Manufacturer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = serial, onValueChange = { serial = it }, label = { Text("Serial Number (private)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = purchaseDate, onValueChange = { purchaseDate = it }, label = { Text("Purchase Date (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Purchase Price (£)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = retailer, onValueChange = { retailer = it }, label = { Text("Retailer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = warranty, onValueChange = { warranty = it }, label = { Text("Warranty Expiry (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = firmware, onValueChange = { firmware = it }, label = { Text("Firmware / OS Version") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Room / Location") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Private Notes") }, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Retired equipment", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = retired, onCheckedChange = { retired = it })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank()) {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            category = category,
                            manufacturer = manufacturer.trim(),
                            model = model.trim(),
                            serialNumber = serial.trim(),
                            purchaseDateIso = purchaseDate.trim(),
                            purchasePriceGbp = price.toDoubleOrNull(),
                            retailer = retailer.trim(),
                            warrantyExpiryIso = warranty.trim(),
                            firmwareVersion = firmware.trim(),
                            room = room.trim(),
                            notes = notes.trim(),
                            retired = retired
                        )
                    )
                }
            }) { Text("Save", color = AuditColors.Cyan) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
