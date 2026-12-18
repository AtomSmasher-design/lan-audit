package com.lanaudit.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.ui.components.ImportClientListDialog
import com.lanaudit.app.ui.screens.AuditCompareScreen
import com.lanaudit.app.ui.screens.BaselineComparisonScreen
import com.lanaudit.app.ui.screens.DashboardScreen
import com.lanaudit.app.ui.screens.DeviceDetailScreen
import com.lanaudit.app.ui.screens.DevicesScreen
import com.lanaudit.app.ui.screens.DiagnosticsScreen
import com.lanaudit.app.ui.screens.HistoryScreen
import com.lanaudit.app.ui.screens.PrivacyInfoScreen
import com.lanaudit.app.ui.screens.RouterDashboardScreen
import com.lanaudit.app.ui.screens.SecurityScoreDetailScreen
import com.lanaudit.app.ui.screens.SettingsScreen
import com.lanaudit.app.ui.screens.v3.AndroidSecurityScreen
import com.lanaudit.app.ui.screens.v3.AppHealthSelfTestScreen
import com.lanaudit.app.ui.screens.v3.AssetRegisterScreen
import com.lanaudit.app.ui.screens.v3.BackupsRecoveryScreen
import com.lanaudit.app.ui.screens.v3.BroadbandTrackerScreen
import com.lanaudit.app.ui.screens.v3.MoreHubScreen
import com.lanaudit.app.ui.screens.v3.OfflineHelpLibraryScreen
import com.lanaudit.app.ui.screens.v3.PowerResilienceScreen
import com.lanaudit.app.ui.screens.v3.PrivacyCentreScreen
import com.lanaudit.app.ui.screens.v3.ReportsAndGuestQrScreen
import com.lanaudit.app.ui.screens.v3.RouterMaintenanceScreen
import com.lanaudit.app.ui.screens.v3.VpnPrivacyCentreScreen
import com.lanaudit.app.ui.screens.v3.WifiSurveyHeatmapScreen
import com.lanaudit.app.ui.screens.v4.GlobalSearchDialog
import com.lanaudit.app.ui.screens.v4.IncidentRecorderScreen
import com.lanaudit.app.ui.screens.v492.PlaybooksScreen
import com.lanaudit.app.ui.screens.v492.SubnetIpamScreen
import com.lanaudit.app.ui.screens.v492.TravelReadinessScreen
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanAuditNavApp(
    viewModel: LanAuditViewModel,
    hasLocationPermission: Boolean,
    canAuthenticateDevice: Boolean,
    onRequestLocationPermission: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenRtspExternal: (String) -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onShareSummary: (String) -> Unit,
    onRequestExport: (ExportKind) -> Unit,
    onRequestEncryptedBackupExport: (CharArray, SelectiveBackupOptions) -> Unit,
    onRequestEncryptedBackupRestorePreview: (CharArray) -> Unit,
    onRequestGuestWifiPdfExport: (GuestWifiExportPayload) -> Unit,
    onPickImageBytes: ((ByteArray) -> Unit) -> Unit,
    onScanQrFromCamera: () -> Unit,
    onScanQrFromImage: () -> Unit,
    onOpenAndroidSettings: (String) -> Unit,
    onStartMonitoringRequest: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var diagnosticsInitialSubTab by rememberSaveable { mutableIntStateOf(0) }
    var historyInitialSubTab by rememberSaveable { mutableIntStateOf(0) }

    fun navigateBriefingDestination(dest: BriefingDestination) {
        when (dest) {
            BriefingDestination.BASELINE -> viewModel.openSecondaryScreen(SecondaryScreen.BaselineComparison)
            BriefingDestination.ROUTER -> viewModel.openSecondaryScreen(SecondaryScreen.RouterDashboard)
            BriefingDestination.SECURITY_SCORE -> viewModel.openSecondaryScreen(SecondaryScreen.SecurityScoreDetail)
            BriefingDestination.DEVICES -> {
                viewModel.closeSecondaryScreen()
                currentTab = 1
            }
            BriefingDestination.WIFI_DIAGNOSTICS -> {
                viewModel.closeSecondaryScreen()
                diagnosticsInitialSubTab = 1
                currentTab = 2
            }
            BriefingDestination.VPN_PRIVACY -> viewModel.openSecondaryScreen(SecondaryScreen.VpnPrivacyCentre)
            BriefingDestination.BACKUPS -> viewModel.openSecondaryScreen(SecondaryScreen.BackupsRecovery)
            BriefingDestination.ASSETS -> viewModel.openSecondaryScreen(SecondaryScreen.AssetRegister())
            BriefingDestination.PRIVACY_CENTRE -> viewModel.openSecondaryScreen(SecondaryScreen.PrivacyCentre)
            BriefingDestination.PLAYBOOKS -> viewModel.openSecondaryScreen(SecondaryScreen.Playbooks)
            BriefingDestination.SUBNET_IPAM -> viewModel.openSecondaryScreen(SecondaryScreen.SubnetIpam)
            BriefingDestination.TRAVEL_READINESS -> viewModel.openSecondaryScreen(SecondaryScreen.TravelReadiness)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    if (uiState.askManufacturerSearch && !uiState.scanProgress.isScanning) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.setManufacturerSearch(false) },
            containerColor = AuditColors.Surface,
            title = { Text("Search manufacturers online?", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    "LAN Audit can look up who made each device automatically, using maclookup.app. It sends only the maker part " +
                        "of each MAC address (the first 6 to 9 of 12 characters). That site also sees your internet address, as any " +
                        "website does. Full MAC addresses, device names and Wi-Fi names are never sent.\n\n" +
                        "Turning this on lifts the master block in Settings. Other online checks stay off. Without it, the built-in " +
                        "manufacturer list is still used.",
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.setManufacturerSearch(true) }) { Text("Turn on") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.setManufacturerSearch(false) }) {
                    Text("No thanks", color = AuditColors.TextSecondary)
                }
            }
        )
    }

    when (val sec = uiState.secondaryScreen) {
        is SecondaryScreen.DeviceDetail -> {
            val device = uiState.selectedDevice
            if (device != null) {
                BackHandler { viewModel.closeSecondaryScreen() }
                DeviceDetailScreen(
                    device = device,
                    isInspecting = uiState.isInspectingSingleDevice,
                    isCheckingRtsp = uiState.isCheckingRtsp,
                    onBack = { viewModel.closeSecondaryScreen() },
                    onToggleFavorite = { viewModel.toggleFavorite(device) },
                    onDeepInspect = { viewModel.deepInspectSelectedDevice() },
                    onCheckRtsp = { port -> viewModel.checkRtspForSelectedDevice(port) },
                    onOpenRtspExternal = onOpenRtspExternal,
                    onOpenWebUrl = onOpenUrl,
                    onUpdateTrust = { trust -> viewModel.updateDeviceTrust(device, trust) },
                    onUpdateCategory = { cat -> viewModel.updateDeviceCategory(device, cat) },
                    onToggleChecklistItem = { itemId -> viewModel.toggleChecklistItem(device, itemId) },
                    onSaveDeviceDetails = { label, owner, room, notes ->
                        viewModel.updateDeviceProfileDetails(device, label, owner, room, notes)
                    },
                    onDeleteDeviceHistory = { viewModel.deleteDeviceHistory(device) },
                    devicePulse = remember(device, uiState.history, uiState.listNetwork, uiState.activeProfile) { viewModel.computeDevicePulse(device) }
                )
                return
            }
        }
        SecondaryScreen.RouterDashboard -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            RouterDashboardScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onOpenRouterAdmin = onOpenUrl,
                onToggleRouterCheck = { id, checked -> viewModel.toggleRouterVerification(id, checked) },
                onConfirmRouterIdentity = { viewModel.confirmRouterIdentityManually() }
            )
            return
        }
        SecondaryScreen.SecurityScoreDetail -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            SecurityScoreDetailScreen(
                assessment = uiState.securityAssessment,
                onBack = { viewModel.closeSecondaryScreen() }
            )
            return
        }
        SecondaryScreen.BaselineComparison -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            BaselineComparisonScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onReplaceBaseline = { id, name -> viewModel.createOrSaveBaselineProfile(name, replaceProfileId = id) },
                onRenameProfile = { id, newName -> viewModel.renameProfile(id, newName) },
                onDeleteProfile = { id -> viewModel.deleteProfile(id) },
                onResolveAmbiguous = { currId, baseId -> viewModel.resolveAmbiguousMatch(currId, baseId) },
                onMarkTrust = { dev, trust -> viewModel.updateDeviceTrust(dev, trust) },
                onOpenDevice = { dev -> viewModel.openDeviceDetail(dev) }
            )
            return
        }
        SecondaryScreen.PrivacyInfo -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            PrivacyInfoScreen(
                storageSummary = uiState.storageSummary,
                onBack = { viewModel.closeSecondaryScreen() }
            )
            return
        }
        is SecondaryScreen.AuditCompare -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            AuditCompareScreen(
                auditA = uiState.history.firstOrNull { it.id == sec.auditAId },
                auditB = uiState.history.firstOrNull { it.id == sec.auditBId },
                onBack = { viewModel.closeSecondaryScreen() }
            )
            return
        }
        SecondaryScreen.RouterMaintenance -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            RouterMaintenanceScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onOpenLiveRouterDashboard = { viewModel.openSecondaryScreen(SecondaryScreen.RouterDashboard) },
                onSaveRecord = { viewModel.saveRouterMaintenance(it) },
                onDeleteRecord = { viewModel.deleteRouterMaintenance(it) },
                onShareSummary = onShareSummary
            )
            return
        }
        SecondaryScreen.PrivacyCentre -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            PrivacyCentreScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onLockNow = { viewModel.lockNow() },
                onClearTempDiagnostics = { viewModel.clearTemporaryDiagnosticData() },
                onClearExportCache = { viewModel.clearTemporaryExportCache() },
                onClearNotificationHistory = { viewModel.clearNotificationHistory() },
                onDeleteProfile = { viewModel.deleteProfile(it) },
                onDeleteAllData = { viewModel.deleteAllData() },
                onOpenPrivacyInfo = { viewModel.openSecondaryScreen(SecondaryScreen.PrivacyInfo) },
                onEnableMemoryOnlyMode = { viewModel.enableTemporaryMemoryOnlyMode() },
                onRetryEncryptedPersistence = { viewModel.retryEncryptedPersistence() }
            )
            return
        }
        SecondaryScreen.AndroidSecurity -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            AndroidSecurityScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onToggleGuidedCheck = { viewModel.toggleHandsetGuidedCheck(it) },
                onOpenSettingsAction = onOpenAndroidSettings
            )
            return
        }
        is SecondaryScreen.AssetRegister -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            AssetRegisterScreen(
                uiState = uiState,
                highlightedAssetId = sec.highlightedAssetId,
                onBack = { viewModel.closeSecondaryScreen() },
                onSaveAsset = { viewModel.savePersonalAsset(it) },
                onDeleteAsset = { viewModel.deletePersonalAsset(it) },
                onRegenerateQr = { viewModel.regenerateAssetQrId(it) },
                onPickAssetImage = { assetId, isReceipt ->
                    onPickImageBytes { bytes -> viewModel.attachAssetImageBytes(assetId, isReceipt, bytes) }
                },
                onLoadAttachmentBytes = { id -> viewModel.loadDecryptedAttachmentBytes(id) },
                onExportA4Labels = { onRequestExport(ExportKind.ASSET_QR_LABELS_PDF) },
                onScanQrCamera = onScanQrFromCamera,
                onScanQrImage = onScanQrFromImage,
                onManualQrLookup = { viewModel.resolveScannedAssetQrPayload(it) }
            )
            return
        }
        SecondaryScreen.WifiSurveyHeatmap -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            WifiSurveyHeatmapScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onCreateProperty = { prop, floor -> viewModel.createSurveyProperty(prop, floor) },
                onAddFloor = { propId, fl -> viewModel.addFloorToProperty(propId, fl) },
                onDeleteProperty = { viewModel.deleteSurveyProperty(it) },
                onAttachFloorPlan = { propId, flId ->
                    onPickImageBytes { bytes -> viewModel.attachFloorPlanBytes(propId, flId, bytes) }
                },
                onLoadAttachmentBytes = { id -> viewModel.loadDecryptedAttachmentBytes(id) },
                onRecordPin = { propId, flId, room, pos, x, y ->
                    viewModel.recordHeatmapPoint(propId, flId, room, pos, x, y)
                },
                onDeletePin = { viewModel.deleteHeatmapPoint(it) },
                onSaveVirtualWall = { viewModel.saveVirtualFloorWall(it) },
                onSaveProposedAp = { viewModel.saveProposedApNode(it) },
                onClearFloorSimulation = { propId, flId -> viewModel.clearFloorSimulation(propId, flId) }
            )
            return
        }
        SecondaryScreen.VpnPrivacyCentre -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            VpnPrivacyCentreScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onSelectProfile = { viewModel.selectVpnOperatingProfile(it) },
                onUpdateExpectation = { viewModel.updateVpnExpectation(it) },
                onRunOnlineCheck = { viewModel.runOptionalOnlineDiagnostic(it) }
            )
            return
        }
        SecondaryScreen.BroadbandTracker -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            BroadbandTrackerScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onUpdateAccount = { viewModel.updateBroadbandAccount(it) },
                onAddSpeedSample = { d, u, l, n, connType -> viewModel.addBroadbandSpeedSample(d, u, l, n, connType) },
                onAddPriceChange = { dt, p, n -> viewModel.addBroadbandPriceChange(dt, p, n) },
                onShareSummary = { onShareSummary(viewModel.buildBroadbandSummaryText()) },
                onExportIspDossierPdf = { onRequestExport(ExportKind.ISP_DOSSIER_PDF) },
                onRunOptionalSpeedTest = { allowCell -> viewModel.runOptionalBroadbandSpeedTest(allowCell) }
            )
            return
        }
        SecondaryScreen.PowerResilience -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            PowerResilienceScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onSaveEquipment = { viewModel.savePowerEquipment(it) },
                onDeleteEquipment = { viewModel.deletePowerEquipment(it) },
                onSaveBattery = { viewModel.saveBatterySource(it) },
                onDeleteBattery = { viewModel.deleteBatterySource(it) },
                onToggleChecklist = { viewModel.toggleResilienceChecklistStep(it) },
                onLoadStarterKit = { viewModel.loadDefaultResilienceStarterKit() }
            )
            return
        }
        SecondaryScreen.ReportsAndGuestQr -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            ReportsAndGuestQrScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onRequestExport = onRequestExport,
                onBuildRedactionPreview = { viewModel.buildRedactionPreview() },
                onRequestGuestWifiPdfExport = onRequestGuestWifiPdfExport
            )
            return
        }
        SecondaryScreen.BackupsRecovery -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            BackupsRecoveryScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onEstimateBackupBytes = { opts -> viewModel.estimateBackupSizeBytes(opts) },
                onExportEncryptedBackup = onRequestEncryptedBackupExport,
                onCancelBackup = { viewModel.cancelActiveBackupOperation() },
                onRequestBackupPreview = onRequestEncryptedBackupRestorePreview,
                onConfirmPendingRestore = { mode -> viewModel.confirmPendingBackupRestore(mode) },
                onCancelPendingRestore = { viewModel.cancelPendingBackupRestore() }
            )
            return
        }
        is SecondaryScreen.OfflineHelp -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            OfflineHelpLibraryScreen(
                bookmarkedIds = uiState.bookmarkedArticleIds,
                initialArticleId = sec.initialArticleId,
                onBack = { viewModel.closeSecondaryScreen() },
                onToggleBookmark = { viewModel.toggleArticleBookmark(it) }
            )
            return
        }
        SecondaryScreen.AppHealth -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            AppHealthSelfTestScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onRunSelfTest = { viewModel.runAppSelfTest() },
                onShareDiagnosticReport = onShareSummary,
                onExportRedactedBundle = { onRequestExport(ExportKind.REDACTED_DIAGNOSTICS_BUNDLE) },
                buildReportText = { viewModel.buildPrivacySafeDiagnosticReport() }
            )
            return
        }
        SecondaryScreen.IncidentRecorder -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            IncidentRecorderScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onToggleEnabled = { en -> viewModel.updatePrivacySettings { it.copy(incidentRecorderEnabled = en) } },
                onCaptureSnapshot = { title, notes, recovery -> viewModel.captureIncidentSnapshot(title, notes, recovery) },
                onDeleteIncident = { viewModel.deleteIncidentRecord(it) },
                onClearAll = { viewModel.clearIncidentRecords() },
                onExportRedactedJson = { onRequestExport(ExportKind.INCIDENT_REDACTED_JSON) }
            )
            return
        }
        SecondaryScreen.SubnetIpam -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            SubnetIpamScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onSaveAllocation = { viewModel.saveIpAllocation(it) },
                onDeleteAllocation = { viewModel.deleteIpAllocation(it) },
                onSharePlan = onShareSummary
            )
            return
        }
        SecondaryScreen.Playbooks -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            PlaybooksScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onToggleStep = { viewModel.togglePlaybookStep(it) },
                onNavigateDestination = { navigateBriefingDestination(it) },
                onShareSummary = onShareSummary
            )
            return
        }
        SecondaryScreen.TravelReadiness -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            TravelReadinessScreen(
                uiState = uiState,
                onBack = { viewModel.closeSecondaryScreen() },
                onNavigateDestination = { navigateBriefingDestination(it) }
            )
            return
        }
        SecondaryScreen.Settings -> {
            BackHandler { viewModel.closeSecondaryScreen() }
            SettingsScreen(
                uiState = uiState,
                canAuthenticateDevice = canAuthenticateDevice,
                onBack = { viewModel.closeSecondaryScreen() },
                onSelectProfile = { viewModel.selectActiveProfile(it) },
                onOpenBaselineComparison = { viewModel.openSecondaryScreen(SecondaryScreen.BaselineComparison) },
                onToggleDashboardCard = { viewModel.toggleDashboardCard(it) },
                onMoveDashboardCard = { id, up -> viewModel.moveDashboardCard(id, up) },
                onResetDashboardPrefs = { viewModel.resetDashboardPrefs() },
                onStartMonitoring = onStartMonitoringRequest,
                onStopMonitoring = { viewModel.stopMonitoring() },
                onUpdateMonitoringSettings = { viewModel.updateMonitoringSettings(it) },
                onUpdatePrivacySettings = { viewModel.updatePrivacySettings(it) },
                onSetManufacturerSearch = { viewModel.setManufacturerSearch(it) },
                onLockNow = { viewModel.lockNow() },
                onEnableMemoryOnlyMode = { viewModel.enableTemporaryMemoryOnlyMode() },
                onRetryEncryptedPersistence = { viewModel.retryEncryptedPersistence() },
                onOpenPrivacyInfo = { viewModel.openSecondaryScreen(SecondaryScreen.PrivacyInfo) },
                onDeleteAllData = { viewModel.deleteAllData() }
            )
            return
        }
        null -> Unit
    }

    var shareChoice by remember { mutableStateOf<ShareChoice?>(null) }
    shareChoice?.let { choice ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { shareChoice = null },
            containerColor = AuditColors.Surface,
            title = { Text("Share summary", color = AuditColors.TextPrimary) },
            text = {
                Text(
                    "Redacted hides addresses, names and your Wi-Fi name, so it is the one to post publicly. Full includes them.",
                    color = AuditColors.TextSecondary
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    shareChoice = null
                    onShareSummary(viewModel.buildRedactedSummary(choice.historyEntry))
                }) { Text("Share redacted") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    shareChoice = null
                    onShareSummary(viewModel.buildSummaryReport(choice.historyEntry))
                }) { Text("Share full", color = AuditColors.TextSecondary) }
            }
        )
    }

    val tabTitles = listOf("LAN Audit", "Devices", "Diagnostics", "History", "More")

    Scaffold(
        containerColor = AuditColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AuditColors.Background,
                    titleContentColor = AuditColors.TextPrimary
                ),
                title = { Text(text = tabTitles[currentTab], style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = { viewModel.setShowGlobalSearch(true) }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search tools, help, assets and devices", tint = AuditColors.TextSecondary)
                    }
                    if (uiState.privacySettings.biometricLockEnabled) {
                        IconButton(onClick = { viewModel.lockNow() }) {
                            Icon(Icons.Rounded.Lock, contentDescription = "Lock now", tint = AuditColors.Amber)
                        }
                    }
                    IconButton(onClick = { viewModel.setShowImportDialog(true) }) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = "Import router client list", tint = AuditColors.TextSecondary)
                    }
                    IconButton(
                        onClick = {
                            if (uiState.devices.isEmpty()) {
                                viewModel.showMessage("Run an audit or import a client list first to share a summary.")
                            } else {
                                shareChoice = ShareChoice(uiState.loadedHistoryEntry)
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share summary", tint = AuditColors.Cyan)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = AuditColors.Surface, contentColor = AuditColors.TextPrimary) {
                val items = listOf(
                    Triple(0, "Home", Icons.Rounded.Home),
                    Triple(1, "Devices", Icons.Rounded.Devices),
                    Triple(2, "Diagnose", Icons.Rounded.NetworkCheck),
                    Triple(3, "History", Icons.Rounded.History),
                    Triple(4, "More", Icons.Rounded.Apps)
                )
                items.forEach { (idx, label, icon) ->
                    NavigationBarItem(
                        selected = currentTab == idx,
                        onClick = { currentTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AuditColors.Cyan,
                            selectedTextColor = AuditColors.Cyan,
                            indicatorColor = AuditColors.CyanMuted,
                            unselectedIconColor = AuditColors.TextMuted,
                            unselectedTextColor = AuditColors.TextMuted
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        when (currentTab) {
            0 -> DashboardScreen(
                uiState = uiState,
                hasLocationPermission = hasLocationPermission,
                onRequestLocationPermission = onRequestLocationPermission,
                onStartScan = { deep -> viewModel.startScan(deep) },
                onCancelScan = { viewModel.cancelScan() },
                onDiagnoseConnection = {
                    diagnosticsInitialSubTab = 0
                    currentTab = 2
                },
                onOpenRouterDashboard = { viewModel.openSecondaryScreen(SecondaryScreen.RouterDashboard) },
                onOpenSecurityScore = { viewModel.openSecondaryScreen(SecondaryScreen.SecurityScoreDetail) },
                onOpenBaselineComparison = { viewModel.openSecondaryScreen(SecondaryScreen.BaselineComparison) },
                onSaveBaseline = { name -> viewModel.createOrSaveBaselineProfile(name) },
                onOpenDevicesTab = { currentTab = 1 },
                onOpenNetworkMap = {
                    diagnosticsInitialSubTab = 3
                    currentTab = 2
                },
                onOpenPrivacyCheck = { viewModel.openSecondaryScreen(SecondaryScreen.VpnPrivacyCentre) },
                onOpenReports = { viewModel.openSecondaryScreen(SecondaryScreen.ReportsAndGuestQr) },
                onOpenOutages = {
                    historyInitialSubTab = 1
                    currentTab = 3
                },
                onOpenCustomiseDashboard = { viewModel.openSecondaryScreen(SecondaryScreen.Settings) },
                onToggleCardCollapsed = { viewModel.toggleDashboardCardCollapsed(it) },
                onDeviceClick = { viewModel.openDeviceDetail(it) },
                onToggleFavorite = { viewModel.toggleFavorite(it) },
                onOpenRouterAdmin = onOpenUrl,
                onTestMac = viewModel::testShizukuLookup,
                onInstallShizuku = onInstallShizuku,
                onOpenShizuku = onOpenShizuku,
                onRequestShizukuPermission = { viewModel.requestShizukuPermission() },
                onRefreshEnvironment = { viewModel.refreshEnvironment() },
                onOpenImportDialog = { viewModel.setShowImportDialog(true) },
                onBriefingDestination = { navigateBriefingDestination(it) },
                modifier = Modifier.padding(innerPadding)
            )
            1 -> DevicesScreen(
                uiState = uiState,
                onSelectFilter = { viewModel.selectFilter(it) },
                onSelectSort = { viewModel.selectSortOption(it) },
                onSearchChange = { viewModel.updateSearchQuery(it) },
                onDeviceClick = { viewModel.openDeviceDetail(it) },
                onToggleFavorite = { viewModel.toggleFavorite(it) },
                onStartScan = { viewModel.startScan(false) },
                onOpenImportDialog = { viewModel.setShowImportDialog(true) },
                modifier = Modifier.padding(innerPadding)
            )
            2 -> DiagnosticsScreen(
                hasLocationPermission = hasLocationPermission,
                onRequestLocationPermission = onRequestLocationPermission,
                uiState = uiState,
                onStartLiveWifi = { viewModel.startLiveWifiSampling() },
                onStopLiveWifi = { viewModel.stopLiveWifiSampling() },
                onStartTimedWifiSession = { sec -> viewModel.startTimedWifiDiagnosticSession(sec) },
                onStopTimedWifiSession = { viewModel.stopTimedWifiDiagnosticSession() },
                onRunFaultFinder = { online -> viewModel.runConnectionFaultFinder(online) },
                onCancelFaultFinder = { viewModel.cancelConnectionFaultFinder() },
                onRunGatewayLatency = { viewModel.runGatewayLatencyDiagnostic() },
                onCancelGatewayLatency = { viewModel.cancelGatewayLatencyDiagnostic() },
                onRecordRoomSample = { survey, room -> viewModel.recordRoomSignalSample(survey, room) },
                onDeleteRoomSample = { viewModel.deleteSignalSurvey(it) },
                onRunOnlineCheck = { viewModel.runOptionalOnlineDiagnostic(it) },
                onOpenDevice = { viewModel.openDeviceDetail(it) },
                onOpenWifiHeatmap = { viewModel.openSecondaryScreen(SecondaryScreen.WifiSurveyHeatmap) },
                onOpenVpnCentre = { viewModel.openSecondaryScreen(SecondaryScreen.VpnPrivacyCentre) },
                onOpenHelpArticle = { artId -> viewModel.openSecondaryScreen(SecondaryScreen.OfflineHelp(artId)) },
                onSaveIncidentFromFault = { label ->
                    if (!uiState.privacySettings.incidentRecorderEnabled) {
                        viewModel.openSecondaryScreen(SecondaryScreen.IncidentRecorder)
                    } else {
                        viewModel.captureIncidentSnapshot(title = label, faultLabelOverride = label)
                    }
                },
                onOpenIncidentRecorder = { viewModel.openSecondaryScreen(SecondaryScreen.IncidentRecorder) },
                onBeforeExternalLaunch = { viewModel.markLaunchingExternalPicker() },
                modifier = Modifier.padding(innerPadding),
                initialSubTab = diagnosticsInitialSubTab,
                onSearchMakers = { viewModel.searchNearbyManufacturers(it) }
            )
            3 -> HistoryScreen(
                uiState = uiState,
                initialSubTab = historyInitialSubTab,
                onLoadSnapshot = { entry ->
                    viewModel.loadHistorySnapshot(entry)
                    currentTab = 1
                },
                onExportSnapshot = { entry -> shareChoice = ShareChoice(entry) },
                onCompareTwoAudits = { idA, idB -> viewModel.openSecondaryScreen(SecondaryScreen.AuditCompare(idA, idB)) },
                onDeleteSnapshot = { viewModel.deleteHistoryEntry(it) },
                onClearHistory = { viewModel.clearHistory() },
                onRequestExport = onRequestExport,
                onPrepareAnalyticsExport = { req, kind ->
                    viewModel.pendingAnalyticsExport = req
                    onRequestExport(kind)
                },
                onMarkNotificationReviewed = { viewModel.markNotificationReviewed(it) },
                onDismissNotification = { viewModel.dismissNotification(it) },
                onSnoozeNotifications = { viewModel.snoozeNotifications(it) },
                onClearNotifications = { viewModel.clearNotificationHistory() },
                modifier = Modifier.padding(innerPadding)
            )
            4 -> MoreHubScreen(
                uiState = uiState,
                onNavigate = { viewModel.openSecondaryScreen(it) },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    if (uiState.showImportDialog) {
        ImportClientListDialog(
            onDismiss = { viewModel.setShowImportDialog(false) },
            onImport = { raw -> viewModel.importRouterClients(raw) }
        )
    }

    if (uiState.showGlobalSearch) {
        GlobalSearchDialog(
            uiState = uiState,
            onQueryChange = { viewModel.updateGlobalSearchQuery(it) },
            onDismiss = { viewModel.setShowGlobalSearch(false) },
            onOpenSecondary = { viewModel.openSecondaryScreen(it) },
            onSelectMainTab = { tab -> currentTab = tab }
        )
    }
}

/** Saved audit to share, or null for the current live audit. */
private data class ShareChoice(val historyEntry: com.lanaudit.app.model.ScanHistoryEntry?)
