package com.lanaudit.app.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BackupDeliveryCoordinator
import com.lanaudit.app.data.BackupDeliveryOutcome
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.BoundBackupPreview
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.data.RouterIdentityMatchState
import com.lanaudit.app.data.RouterIdentityMatcher
import com.lanaudit.app.data.RouterVerificationResolution
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.diagnostics.AndroidSecurityAssessor
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.diagnostics.BroadbandValueCalculator
import com.lanaudit.app.diagnostics.ConnectionFaultFinder
import com.lanaudit.app.diagnostics.DevicePulseEngine
import com.lanaudit.app.diagnostics.EvaluatedPlaybook
import com.lanaudit.app.diagnostics.FaultFinderInputs
import com.lanaudit.app.diagnostics.InteractivePlaybookEngine
import com.lanaudit.app.diagnostics.NetworkBriefingEngine
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.diagnostics.PowerResilienceCalculator
import com.lanaudit.app.diagnostics.SubnetIpamEngine
import com.lanaudit.app.diagnostics.SubnetIpamReport
import com.lanaudit.app.diagnostics.TravelReadinessEngine
import com.lanaudit.app.diagnostics.VpnPrivacyEngine
import com.lanaudit.app.diagnostics.VpnPrivacyEvaluation
import com.lanaudit.app.export.AnalyticsChartExporter
import com.lanaudit.app.export.AnalyticsChartPoint
import com.lanaudit.app.export.IncidentRedactionExporter
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.RedactedReportModel
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.inventory.AssetQrScanValidation
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.inventory.WifiQrSecurityType
import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.AuditTimelineEvent
import com.lanaudit.app.model.BackupDeliveryState
import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.BroadbandPriceChange
import com.lanaudit.app.model.BroadbandSpeedSample
import com.lanaudit.app.model.BroadbandSpeedStats
import com.lanaudit.app.model.BroadbandValueMetrics
import com.lanaudit.app.model.DashboardCardId
import com.lanaudit.app.model.DashboardPreferences
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceFilter
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DevicePulseProfile
import com.lanaudit.app.model.DeviceSortOption
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.FaultFinderReport
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.HandsetSecurityAssessment
import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.IncidentRecord
import com.lanaudit.app.model.IpAllocationNote
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.model.NetworkBriefingSummary
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.NotificationEventItem
import com.lanaudit.app.model.OnlineDiagnosticResult
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageReliabilitySummary
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.PowerRuntimeEstimate
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.ScanProgress
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SelfTestReport
import com.lanaudit.app.model.ShizukuState
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.StorageHealthState
import com.lanaudit.app.model.SurveyFloor
import com.lanaudit.app.model.SurveyProperty
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.model.TravelReadinessReport
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.VirtualFloorWall
import com.lanaudit.app.model.VpnConnectionEvent
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.model.WifiLiveMetrics
import com.lanaudit.app.model.WifiRoamingEvent
import com.lanaudit.app.model.WifiSamplePoint
import com.lanaudit.app.monitoring.NetworkMonitorService
import com.lanaudit.app.network.DeviceClassifier
import com.lanaudit.app.network.NetworkInfoProvider
import com.lanaudit.app.network.NetworkScannerEngine
import com.lanaudit.app.network.OptionalOnlineDiagnostics
import com.lanaudit.app.network.WifiDiagnosticsProvider
import com.lanaudit.app.security.AppLockState
import com.lanaudit.app.security.AppLockStateMachine
import com.lanaudit.app.security.AuthAvailability
import com.lanaudit.app.security.LockErrorKind
import com.lanaudit.app.shizuku.ShizukuArpBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class SecondaryScreen {
    data class DeviceDetail(val deviceId: String) : SecondaryScreen()
    data object RouterDashboard : SecondaryScreen()
    data object SecurityScoreDetail : SecondaryScreen()
    data object BaselineComparison : SecondaryScreen()
    data object PrivacyInfo : SecondaryScreen()
    data class AuditCompare(val auditAId: String, val auditBId: String) : SecondaryScreen()
    // v3.0 Personal Edition screens
    data object RouterMaintenance : SecondaryScreen()
    data object PrivacyCentre : SecondaryScreen()
    data object AndroidSecurity : SecondaryScreen()
    data class AssetRegister(val highlightedAssetId: String? = null) : SecondaryScreen()
    data object WifiSurveyHeatmap : SecondaryScreen()
    data object VpnPrivacyCentre : SecondaryScreen()
    data object BroadbandTracker : SecondaryScreen()
    data object PowerResilience : SecondaryScreen()
    data object ReportsAndGuestQr : SecondaryScreen()
    data object BackupsRecovery : SecondaryScreen()
    data class OfflineHelp(val initialArticleId: String? = null) : SecondaryScreen()
    data object AppHealth : SecondaryScreen()
    data object Settings : SecondaryScreen()
    // v4.0 MASTER screens
    data object IncidentRecorder : SecondaryScreen()
    // v4.9.2 MASTER flagship screens
    data object SubnetIpam : SecondaryScreen()
    data object Playbooks : SecondaryScreen()
    data object TravelReadiness : SecondaryScreen()
}

enum class ExportKind(val mimeType: String, val extension: String, val redacted: Boolean) {
    PDF_FULL("application/pdf", "pdf", false),
    PDF_REDACTED("application/pdf", "pdf", true),
    CSV_FULL("text/csv", "csv", false),
    CSV_REDACTED("text/csv", "csv", true),
    JSON_FULL("application/json", "json", false),
    JSON_REDACTED("application/json", "json", true),
    ENCRYPTED_BACKUP("application/octet-stream", "labak", false),
    ISP_RELIABILITY_PDF("application/pdf", "pdf", false),
    ISP_RELIABILITY_CSV("text/csv", "csv", false),
    ISP_DOSSIER_PDF("application/pdf", "pdf", false),
    INCIDENT_REDACTED_JSON("application/json", "json", true),
    REDACTED_DIAGNOSTICS_BUNDLE("text/plain", "txt", true),
    ASSET_QR_LABELS_PDF("application/pdf", "pdf", false),
    GUEST_WIFI_QR_PDF("application/pdf", "pdf", false),
    ANALYTICS_CSV("text/csv", "csv", false),
    ANALYTICS_CHART_PNG("image/png", "png", false)
}

data class GuestWifiExportPayload(
    val displayTitle: String,
    val ssid: String,
    val password: CharArray,
    val security: WifiQrSecurityType,
    val hidden: Boolean,
    val expiryReminderNote: String
) {
    fun clear() {
        password.fill('\u0000')
    }
}

data class AnalyticsExportRequest(
    val title: String,
    val subtitle: String,
    val unit: String,
    val points: List<AnalyticsChartPoint>
)

data class LanAuditUiState(
    val network: NetworkContextInfo = NetworkContextInfo(),
    val macLookup: com.lanaudit.app.shizuku.MacLookup = com.lanaudit.app.shizuku.MacLookup(),
    val shizukuState: ShizukuState = ShizukuState.NOT_INSTALLED,
    val storageHealth: StorageHealthState = StorageHealthState.ENCRYPTED_KEYSTORE,
    val storageSummary: String = "",
    val storageWarning: String? = null,
    val persistenceBlocked: Boolean = false,
    val memoryOnlyMode: Boolean = false,
    val attachmentCount: Int = 0,
    val totalStorageBytes: Long = 0L,
    val lastEncryptedBackupEpochMs: Long? = null,
    val lastBackupWrittenEpochMs: Long? = null,
    val lastBackupVerifiedEpochMs: Long? = null,
    val lastBackupDeliveryState: BackupDeliveryState = BackupDeliveryState.NEVER,
    val lastBackupStatusNote: String = "",
    val lastSuccessfulSaveEpochMs: Long? = null,
    val initialStoreLoaded: Boolean = false,
    val backupInProgress: Boolean = false,
    val backupProgressFraction: Float = 0f,
    val appLockState: AppLockState = AppLockState(),
    val scanProgress: ScanProgress = ScanProgress(),
    val devices: List<DeviceInfo> = emptyList(),
    val selectedFilter: DeviceFilter = DeviceFilter.ALL,
    val sortOption: DeviceSortOption = DeviceSortOption.DEFAULT,
    val searchQuery: String = "",
    val networkProfiles: List<NetworkProfile> = emptyList(),
    val activeProfileId: String? = null,
    val baselineComparison: BaselineComparisonResult? = null,
    val manualBaselineResolutions: Map<String, String> = emptyMap(),
    val routerResolution: RouterVerificationResolution = RouterVerificationResolution(
        matchState = RouterIdentityMatchState.NO_RECORD,
        activeCheckedIds = emptySet(),
        record = null,
        explanation = ""
    ),
    val securityAssessment: SecurityAssessment? = null,
    val wifiLiveMetrics: WifiLiveMetrics = WifiLiveMetrics(),
    val liveRssiSamples: List<Int> = emptyList(),
    val isMeasuringLatency: Boolean = false,
    val latencyProgressText: String = "",
    val latestLatency: GatewayLatencyResult? = null,
    val latencyHistory: List<GatewayLatencyResult> = emptyList(),
    val signalSurveys: List<SignalSurveyEntry> = emptyList(),
    val isRecordingSurvey: Boolean = false,
    val onlineDiagnosticResult: OnlineDiagnosticResult? = null,
    val isRunningOnlineCheck: Boolean = false,
    val history: List<ScanHistoryEntry> = emptyList(),
    val timelineEvents: List<AuditTimelineEvent> = emptyList(),
    val privacySettings: AppPrivacySettings = AppPrivacySettings(),
    val monitoringSettings: MonitoringSettings = MonitoringSettings(),
    val isMonitoringRunning: Boolean = false,
    val secondaryScreen: SecondaryScreen? = null,
    val isInspectingSingleDevice: Boolean = false,
    val isCheckingRtsp: Boolean = false,
    val showImportDialog: Boolean = false,
    val snackbarMessage: String? = null,
    val lastCompletedAuditEpochMs: Long? = null,
    // v3.0 Personal Edition state
    val dashboardPrefs: DashboardPreferences = DashboardPreferences(),
    val isRunningFaultFinder: Boolean = false,
    val faultHistory: List<FaultFinderReport> = emptyList(),
    val outageEvents: List<OutageEvent> = emptyList(),
    val monitoringSpans: List<MonitoringSessionSpan> = emptyList(),
    val outageSummary: OutageReliabilitySummary = OutageReliabilitySummary(
        dailyCount = 0,
        weeklyCount = 0,
        monthlyCount = 0,
        totalMonitoredMs = 0L,
        totalObservedDowntimeMs = 0L,
        longestInterruptionMs = 0L,
        averageInterruptionMs = 0L,
        longestStableRunMs = 0L,
        reliabilityPercent = null
    ),
    val wifiSamples: List<WifiSamplePoint> = emptyList(),
    val roamingEvents: List<WifiRoamingEvent> = emptyList(),
    val wifiSessionActive: Boolean = false,
    val wifiSessionRemainingSec: Int = 0,
    val surveyProperties: List<SurveyProperty> = emptyList(),
    val heatmapPoints: List<HeatmapPoint> = emptyList(),
    val vpnExpectation: VpnProfileExpectation = VpnProfileExpectation(),
    val vpnEvents: List<VpnConnectionEvent> = emptyList(),
    val vpnEvaluation: VpnPrivacyEvaluation? = null,
    val handsetAssessment: HandsetSecurityAssessment? = null,
    val handsetGuidedCheckIds: Set<String> = emptySet(),
    val personalAssets: List<PersonalAsset> = emptyList(),
    val routerMaintenanceRecords: List<RouterMaintenanceRecord> = emptyList(),
    val broadbandAccount: BroadbandAccount = BroadbandAccount(),
    val broadbandMetrics: BroadbandValueMetrics = BroadbandValueMetrics(0.0, 0, 0.0, null, null, null, null, null),
    val powerEquipment: List<PowerEquipmentItem> = emptyList(),
    val batterySources: List<BatterySourceItem> = emptyList(),
    val resilienceChecklistIds: Set<String> = emptySet(),
    val powerRuntime: PowerRuntimeEstimate = PowerRuntimeEstimate(0.0, 0.0, 0.0, 0.0, 0.0, ""),
    val bookmarkedArticleIds: Set<String> = emptySet(),
    val notificationEvents: List<NotificationEventItem> = emptyList(),
    val pendingBackupPreview: BoundBackupPreview? = null,
    val isRunningSelfTest: Boolean = false,
    val selfTestReport: SelfTestReport? = null,
    // v4.0 MASTER state
    val globalSearchQuery: String = "",
    val showGlobalSearch: Boolean = false,
    val incidentRecords: List<IncidentRecord> = emptyList(),
    val broadbandSpeedStats: BroadbandSpeedStats = BroadbandSpeedStats(0, 0, 0, null, null, null, null, null, null, null),
    val isRunningSpeedTest: Boolean = false,
    val signingSha256Fingerprint: String = "Unavailable",
    val installSourceLabel: String = "Unknown",
    // v4.9.2 MASTER flagship state
    val ipAllocations: List<IpAllocationNote> = emptyList(),
    val virtualFloorWalls: List<VirtualFloorWall> = emptyList(),
    val proposedApNodes: List<ProposedApNode> = emptyList(),
    val playbookCompletedStepIds: Set<String> = emptySet(),
    val networkBriefing: NetworkBriefingSummary? = null,
    val subnetIpamReport: SubnetIpamReport? = null,
    val playbooks: List<EvaluatedPlaybook> = emptyList(),
    val travelReadiness: TravelReadinessReport? = null
) {
    val activeProfile: NetworkProfile?
        get() = networkProfiles.firstOrNull { it.id == activeProfileId }

    val gatewayDevice: DeviceInfo?
        get() = devices.firstOrNull { it.isGateway }

    val selectedDevice: DeviceInfo?
        get() = (secondaryScreen as? SecondaryScreen.DeviceDetail)?.deviceId?.let { id ->
            devices.firstOrNull { it.id == id || it.ip == id }
        }

    val latestFaultReport: FaultFinderReport? get() = faultHistory.firstOrNull()
    val unreadNotificationCount: Int get() = notificationEvents.count { !it.reviewed && !it.dismissed }

    val cameraCount: Int get() = devices.count { it.category == DeviceCategory.CAMERA }
    val trustedCount: Int get() = devices.count { it.trust == TrustClassification.TRUSTED }
    val unknownCount: Int get() = devices.count { it.trust == TrustClassification.UNKNOWN }
    val watchlistCount: Int get() = devices.count { it.isFavorite }
    val reviewCount: Int get() = devices.count { it.needsReview }
    val retiredCount: Int get() = devices.count { it.trust == TrustClassification.RETIRED }

    val filteredDevices: List<DeviceInfo>
        get() {
            val base = when (selectedFilter) {
                DeviceFilter.ALL -> devices.filter { it.trust != TrustClassification.RETIRED }
                DeviceFilter.TRUSTED -> devices.filter { it.trust == TrustClassification.TRUSTED }
                DeviceFilter.UNKNOWN -> devices.filter { it.trust == TrustClassification.UNKNOWN }
                DeviceFilter.CAMERAS -> devices.filter { it.category == DeviceCategory.CAMERA }
                DeviceFilter.POSSIBLE_CAMERAS -> devices.filter { com.lanaudit.app.model.DeviceNames.possibleCamera(it) }
                DeviceFilter.WATCHLIST -> devices.filter { it.isFavorite }
                DeviceFilter.REVIEW -> devices.filter { it.needsReview }
                DeviceFilter.RETIRED -> devices.filter { it.trust == TrustClassification.RETIRED }
            }
            val q = searchQuery.trim().lowercase()
            val searched = if (q.isEmpty()) base else base.filter { d ->
                d.ip.lowercase().contains(q) ||
                    d.displayName.lowercase().contains(q) ||
                    (d.vendor?.lowercase()?.contains(q) == true) ||
                    com.lanaudit.app.model.DeviceNames.adapter(d)?.contains(q, true) == true ||
                    d.mdnsNames.any { it.contains(q, true) } ||
                    d.netBiosName?.contains(q, true) == true ||
                    d.ssdpInfo?.modelName?.contains(q, true) == true ||
                    (d.mac?.lowercase()?.contains(q) == true) ||
                    (d.hostname?.lowercase()?.contains(q) == true) ||
                    d.category.displayLabel.lowercase().contains(q) ||
                    d.trust.displayLabel.lowercase().contains(q) ||
                    d.ownerLabel.lowercase().contains(q) ||
                    d.locationRoom.lowercase().contains(q) ||
                    d.notes.any { it.lowercase().contains(q) } ||
                    d.openPorts.any { it.port.toString().contains(q) || it.serviceName.lowercase().contains(q) }
            }
            return DeviceClassifier.sortDevices(searched, sortOption)
        }
}

class LanAuditViewModel(application: Application) : AndroidViewModel(application) {

    // F1 FIX: Share the single Application-scoped AuditRepository singleton!
    private val repository = AuditRepository.getInstance(application)
    private val networkInfoProvider = NetworkInfoProvider(application)
    val shizukuBridge = ShizukuArpBridge(application)
    private val scannerEngine = NetworkScannerEngine(application, networkInfoProvider, shizukuBridge)
    private val wifiDiagnosticsProvider = WifiDiagnosticsProvider(application, networkInfoProvider)

    private val _uiState = MutableStateFlow(LanAuditUiState())
    val uiState: StateFlow<LanAuditUiState> = _uiState.asStateFlow()

    private var persistedStore = PersistedAuditStore()
    private var activeScanJob: Job? = null
    private var latencyJob: Job? = null
    private var liveWifiJob: Job? = null
    private var timedWifiJob: Job? = null
    private var faultJob: Job? = null
    private var backupJob: Job? = null
    @Volatile
    private var backupCancelledFlag: Boolean = false
    private var locationPermissionGranted = false
    private var manualRouterConfirmationToken: String? = null
    private var initialLockApplied = false

    // Transient export helpers (never persisted)
    var pendingAnalyticsExport: AnalyticsExportRequest? = null

    init {
        viewModelScope.launch {
            persistedStore = repository.loadStore()
            val net = networkInfoProvider.getCurrentNetworkInfo()
            val wifi = wifiDiagnosticsProvider.captureLiveMetrics()
            val lastDevices = persistedStore.scanHistory.firstOrNull()?.devices.orEmpty()
            val lastTs = persistedStore.scanHistory.firstOrNull()?.timestampEpochMs

            val initialLock = AppLockStateMachine.syncSetting(
                current = _uiState.value.appLockState,
                lockEnabled = persistedStore.privacySettings.biometricLockEnabled,
                timeout = persistedStore.privacySettings.autoLockTimeout,
                initialLaunch = !initialLockApplied
            )
            initialLockApplied = true
            val (sigHash, instSource) = readAppSigningAndInstallMetadata(getApplication())
            _uiState.update {
                it.copy(
                    appLockState = initialLock,
                    initialStoreLoaded = true,
                    signingSha256Fingerprint = sigHash,
                    installSourceLabel = instSource
                )
            }

            syncFromStore(
                store = persistedStore,
                net = net,
                wifi = wifi,
                devicesOverride = lastDevices,
                lastAuditTs = lastTs
            )

            // F1 FIX: Subscribe to the single repository's committed state stream so commits
            // from NetworkMonitorService or background jobs stay 100% synchronised with UI!
            repository.storeFlow.collect { snapshot ->
                if (snapshot.revision > 0L) {
                    persistedStore = snapshot.store
                    syncFromStore(store = snapshot.store)
                }
            }
        }
        viewModelScope.launch {
            shizukuBridge.lookup.collect { result -> _uiState.update { it.copy(macLookup = result) } }
        }
        viewModelScope.launch {
            shizukuBridge.state.collect { state ->
                _uiState.update { it.copy(shizukuState = state) }
            }
        }
        viewModelScope.launch {
            NetworkMonitorService.isRunning.collect { running ->
                _uiState.update { it.copy(isMonitoringRunning = running) }
            }
        }
    }

    // ============================================================
    // APPLICATION LOCK LIFECYCLE (DEFECT 002) & SEARCH CLEAR ON LOCK (v4 4A)
    // ============================================================
    fun updateGlobalSearchQuery(query: String) {
        _uiState.update { it.copy(globalSearchQuery = query) }
    }

    fun setShowGlobalSearch(show: Boolean) {
        _uiState.update { it.copy(showGlobalSearch = show, globalSearchQuery = if (!show) "" else it.globalSearchQuery) }
    }

    fun lockNow() {
        val pendingPrev = _uiState.value.pendingBackupPreview
        if (pendingPrev != null) {
            viewModelScope.launch { repository.discardPendingBackupPreview(pendingPrev) }
        }
        _uiState.update {
            it.copy(
                appLockState = AppLockStateMachine.lockNow(it.appLockState),
                searchQuery = "",
                globalSearchQuery = "",
                showGlobalSearch = false,
                pendingBackupPreview = null
            )
        }
    }

    fun markLaunchingExternalPicker() {
        _uiState.update { it.copy(appLockState = AppLockStateMachine.markLaunchingExternalPicker(it.appLockState)) }
    }

    fun onActivityBackgrounded(isChangingConfigurations: Boolean, elapsedRealtimeMs: Long) {
        _uiState.update {
            val nextLock = AppLockStateMachine.onBackgrounded(
                it.appLockState,
                isChangingConfigurations,
                elapsedRealtimeMs
            )
            val shouldClearSearch = !isChangingConfigurations && nextLock.lockEnabled
            it.copy(
                appLockState = nextLock,
                searchQuery = if (shouldClearSearch) "" else it.searchQuery,
                globalSearchQuery = if (shouldClearSearch) "" else it.globalSearchQuery,
                showGlobalSearch = if (shouldClearSearch) false else it.showGlobalSearch
            )
        }
    }

    fun onActivityForegrounded(elapsedRealtimeMs: Long) {
        _uiState.update {
            it.copy(appLockState = AppLockStateMachine.onForegrounded(it.appLockState, elapsedRealtimeMs))
        }
    }

    fun onAuthSucceeded() {
        _uiState.update { it.copy(appLockState = AppLockStateMachine.onAuthSucceeded(it.appLockState)) }
    }

    fun onAuthAvailabilityChecked(availability: AuthAvailability) {
        _uiState.update {
            it.copy(appLockState = AppLockStateMachine.onAuthAvailabilityChecked(it.appLockState, availability))
        }
    }

    fun onAuthError(kind: LockErrorKind, message: String) {
        _uiState.update { it.copy(appLockState = AppLockStateMachine.onAuthError(it.appLockState, kind, message)) }
    }

    // ============================================================
    // STORAGE RECOVERY CONTROLS (DEFECT 001 & 005)
    // ============================================================
    fun enableTemporaryMemoryOnlyMode() {
        repository.enableTemporaryMemoryOnlyMode()
        syncFromStore(persistedStore, snackbar = "Temporary memory-only mode enabled (no unencrypted writes).")
    }

    fun retryEncryptedPersistence() {
        viewModelScope.launch {
            when (val res = repository.retryEncryptionAndPersistCurrent()) {
                is PersistenceResult.Success -> {
                    persistedStore = res.data
                    syncFromStore(persistedStore, snackbar = "Encrypted persistence restored successfully.")
                }
                is PersistenceResult.Failure -> {
                    syncFromStore(persistedStore, snackbar = res.message)
                }
            }
        }
    }

    private fun handlePersistResult(
        result: PersistenceResult<PersistedAuditStore>,
        successMessage: String? = null,
        devicesOverride: List<DeviceInfo>? = null,
        net: NetworkContextInfo? = null,
        wifi: WifiLiveMetrics? = null,
        lastAuditTs: Long? = null
    ): Boolean {
        return when (result) {
            is PersistenceResult.Success -> {
                persistedStore = result.data
                val msg = result.note ?: successMessage
                syncFromStore(
                    store = persistedStore,
                    net = net,
                    wifi = wifi,
                    devicesOverride = devicesOverride,
                    lastAuditTs = lastAuditTs,
                    snackbar = msg
                )
                true
            }
            is PersistenceResult.Failure -> {
                syncFromStore(
                    store = persistedStore,
                    snackbar = "Save failed (${result.kind.name}): ${result.message}"
                )
                false
            }
        }
    }

    fun setLocationPermissionGranted(granted: Boolean) {
        locationPermissionGranted = granted
        refreshEnvironment()
    }

    fun refreshEnvironment() {
        val net = networkInfoProvider.getCurrentNetworkInfo()
        val wifi = wifiDiagnosticsProvider.captureLiveMetrics()
        val shizuku = shizukuBridge.refreshState()
        _uiState.update { state ->
            val updated = state.copy(
                network = net,
                wifiLiveMetrics = wifi,
                shizukuState = shizuku,
                storageHealth = repository.storageHealth,
                storageSummary = repository.getStoredFileSummary(),
                storageWarning = repository.storageWarning,
                persistenceBlocked = repository.persistenceBlockedByCorruption,
                memoryOnlyMode = repository.memoryOnlyMode,
                attachmentCount = repository.attachmentStore.countAttachments(),
                totalStorageBytes = repository.totalStorageUsageBytes()
            )
            recomputeDerivedState(updated)
        }
    }

    fun testShizukuLookup() {
        if (shizukuBridge.lookup.value.busy) return
        viewModelScope.launch(Dispatchers.IO) {
            shizukuBridge.readNeighborTableRaw(networkInfoProvider.getCurrentNetworkInfo().gatewayIp)
        }
    }

    fun requestShizukuPermission() = shizukuBridge.requestPermission()

    // ============================================================
    // DASHBOARD PREFERENCES (SECTION 03)
    // ============================================================
    fun toggleDashboardCard(cardId: DashboardCardId) {
        viewModelScope.launch {
            handlePersistResult(
                repository.updateDashboardPrefs { prefs ->
                    val next = prefs.disabledCards.toMutableSet()
                    if (!next.add(cardId)) next.remove(cardId)
                    prefs.copy(disabledCards = next)
                }
            )
        }
    }

    fun toggleDashboardCardCollapsed(cardId: DashboardCardId) {
        viewModelScope.launch {
            handlePersistResult(
                repository.updateDashboardPrefs { prefs ->
                    val next = prefs.collapsedCards.toMutableSet()
                    if (!next.add(cardId)) next.remove(cardId)
                    prefs.copy(collapsedCards = next)
                }
            )
        }
    }

    fun moveDashboardCard(cardId: DashboardCardId, moveUp: Boolean) {
        viewModelScope.launch {
            handlePersistResult(
                repository.updateDashboardPrefs { prefs ->
                    val fullOrder = (prefs.cardOrder + DashboardCardId.entries).distinct().toMutableList()
                    val idx = fullOrder.indexOf(cardId)
                    if (idx >= 0) {
                        val target = if (moveUp) idx - 1 else idx + 1
                        if (target in fullOrder.indices) {
                            val tmp = fullOrder[target]
                            fullOrder[target] = fullOrder[idx]
                            fullOrder[idx] = tmp
                        }
                    }
                    prefs.copy(cardOrder = fullOrder)
                }
            )
        }
    }

    fun resetDashboardPrefs() {
        viewModelScope.launch {
            handlePersistResult(
                repository.updateDashboardPrefs { DashboardPreferences() },
                "Dashboard layout reset to defaults."
            )
        }
    }

    // ============================================================
    // AUTOMATED CONNECTION FAULT FINDER (SECTION 04)
    // ============================================================
    fun runConnectionFaultFinder(includeOptionalOnline: Boolean = false) {
        if (faultJob?.isActive == true) return
        faultJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningFaultFinder = true) }
            try {
                val app = getApplication<Application>()
                val net = withContext(Dispatchers.IO) { networkInfoProvider.getCurrentNetworkInfo() }
                val wifi = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                val wm = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val wifiEnabled = runCatching { wm?.isWifiEnabled ?: net.isWifiConnected }.getOrDefault(net.isWifiConnected)
                val airplaneMode = runCatching {
                    Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
                }.getOrNull()

                val gw = net.gatewayIp
                val gwLatency = if (!gw.isNullOrBlank() && net.isWifiConnected) {
                    wifiDiagnosticsProvider.measureGatewayLatency(gw, probeCount = 5)
                } else null

                val priv = _uiState.value.privacySettings
                val onlineEnabled = includeOptionalOnline &&
                    !priv.masterBlockAllExternalChecks &&
                    priv.onlineDiagnosticsEnabled
                val internetRes = if (onlineEnabled) {
                    OptionalOnlineDiagnostics.checkInternetConnectivity(
                        masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                        onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
                    )
                } else null
                val dnsRes = if (onlineEnabled) {
                    OptionalOnlineDiagnostics.checkDnsResolution(
                        currentPrivateDnsMode = net.privateDnsMode,
                        masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                        onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
                    )
                } else null

                val report = ConnectionFaultFinder.diagnose(
                    FaultFinderInputs(
                        network = net,
                        wifi = wifi,
                        wifiEnabled = wifiEnabled,
                        airplaneModeOn = airplaneMode,
                        gatewayLatency = gwLatency,
                        baseline = _uiState.value.activeProfile?.baseline,
                        optionalInternetCheck = internetRes,
                        optionalDnsCheck = dnsRes
                    )
                )
                _uiState.update { it.copy(isRunningFaultFinder = false) }
                handlePersistResult(
                    repository.addFaultFinderReport(report),
                    successMessage = "Diagnosis complete: ${report.classification.displayLabel}",
                    net = net,
                    wifi = wifi
                )
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRunningFaultFinder = false, snackbarMessage = "Diagnosis cancelled.") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isRunningFaultFinder = false, snackbarMessage = "Diagnosis error: ${t.message}") }
            }
        }
    }

    fun cancelConnectionFaultFinder() {
        faultJob?.cancel()
        faultJob = null
    }

    // ============================================================
    // LIVE WI-FI PERFORMANCE LAB & TIMED SESSION (SECTION 06)
    // ============================================================
    fun startLiveWifiSampling() {
        if (liveWifiJob?.isActive == true) return
        liveWifiJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive) {
                val metrics = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                val now = System.currentTimeMillis()
                _uiState.update { state ->
                    val nextSamples = metrics.rssiDbm?.let { rssi ->
                        (state.liveRssiSamples + rssi).takeLast(40)
                    } ?: state.liveRssiSamples
                    state.copy(wifiLiveMetrics = metrics, liveRssiSamples = nextSamples)
                }
                // Persist a historical sample every ~6 seconds while screen is active so 1m..12m charts use real data
                if (tickCount % 4 == 0 && metrics.rssiDbm != null) {
                    val sample = WifiSamplePoint(
                        timestampEpochMs = now,
                        rssiDbm = metrics.rssiDbm,
                        linkSpeedMbps = metrics.linkSpeedMbps,
                        frequencyMhz = metrics.frequencyMhz,
                        channel = metrics.channel,
                        bssid = metrics.bssid,
                        networkProfileId = _uiState.value.activeProfileId
                    )
                    repository.appendWifiSample(sample).let { res ->
                        if (res is PersistenceResult.Success) {
                            persistedStore = res.data
                            _uiState.update { it.copy(wifiSamples = persistedStore.wifiSamples) }
                        }
                    }
                }
                tickCount++
                delay(1500L)
            }
        }
    }

    fun stopLiveWifiSampling() {
        liveWifiJob?.cancel()
        liveWifiJob = null
    }

    fun startTimedWifiDiagnosticSession(durationSeconds: Int) {
        if (timedWifiJob?.isActive == true) return
        val safeDuration = durationSeconds.coerceIn(15, 300)
        timedWifiJob = viewModelScope.launch {
            _uiState.update { it.copy(wifiSessionActive = true, wifiSessionRemainingSec = safeDuration) }
            try {
                for (remaining in safeDuration downTo 1) {
                    if (!isActive) break
                    _uiState.update { it.copy(wifiSessionRemainingSec = remaining) }
                    val metrics = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                    metrics.rssiDbm?.let { rssi ->
                        val sample = WifiSamplePoint(
                            timestampEpochMs = System.currentTimeMillis(),
                            rssiDbm = rssi,
                            linkSpeedMbps = metrics.linkSpeedMbps,
                            frequencyMhz = metrics.frequencyMhz,
                            channel = metrics.channel,
                            bssid = metrics.bssid,
                            networkProfileId = _uiState.value.activeProfileId
                        )
                        repository.appendWifiSample(sample).let { res ->
                            if (res is PersistenceResult.Success) {
                                persistedStore = res.data
                                _uiState.update {
                                    it.copy(
                                        wifiLiveMetrics = metrics,
                                        wifiSamples = persistedStore.wifiSamples,
                                        liveRssiSamples = (it.liveRssiSamples + rssi).takeLast(40)
                                    )
                                }
                            }
                        }
                    }
                    delay(2000L)
                }
                _uiState.update { it.copy(wifiSessionActive = false, wifiSessionRemainingSec = 0, snackbarMessage = "Wi-Fi diagnostic session finished.") }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(wifiSessionActive = false, wifiSessionRemainingSec = 0, snackbarMessage = "Wi-Fi diagnostic session stopped.") }
            }
        }
    }

    fun stopTimedWifiDiagnosticSession() {
        timedWifiJob?.cancel()
        timedWifiJob = null
    }

    // ============================================================
    // ROOM-BY-ROOM WI-FI SURVEY & HEATMAP (SECTION 07)
    // ============================================================
    fun createSurveyProperty(propertyName: String, initialFloorName: String = "Ground Floor") {
        val cleanProp = propertyName.trim()
        if (cleanProp.isEmpty()) {
            showMessage("Enter a property name first.")
            return
        }
        val floor = SurveyFloor(id = UUID.randomUUID().toString(), name = initialFloorName.trim().ifBlank { "Ground Floor" })
        val prop = SurveyProperty(
            id = UUID.randomUUID().toString(),
            name = cleanProp,
            floors = listOf(floor),
            createdAtEpochMs = System.currentTimeMillis()
        )
        viewModelScope.launch {
            handlePersistResult(repository.saveSurveyProperty(prop), "Property '$cleanProp' created.")
        }
    }

    fun addFloorToProperty(propertyId: String, floorName: String) {
        val clean = floorName.trim()
        if (clean.isEmpty()) return
        val existing = persistedStore.surveyProperties.firstOrNull { it.id == propertyId } ?: return
        val updated = existing.copy(floors = existing.floors + SurveyFloor(UUID.randomUUID().toString(), clean))
        viewModelScope.launch {
            handlePersistResult(repository.saveSurveyProperty(updated), "Floor '$clean' added.")
        }
    }

    fun deleteSurveyProperty(propertyId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.deleteSurveyProperty(propertyId), "Property survey deleted.")
        }
    }

    // F2 FIX: Stage -> Verify -> Promote -> Commit -> Retire (original floor plan retained on any failure!)
    fun attachFloorPlanBytes(propertyId: String, floorId: String, imageBytes: ByteArray) {
        viewModelScope.launch {
            val res = repository.attachFloorPlanRecoverable(propertyId, floorId, imageBytes)
            handlePersistResult(res, "Floor plan encrypted, verified, and attached locally.")
        }
    }

    suspend fun loadDecryptedAttachmentBytes(attachmentId: String): ByteArray? = withContext(Dispatchers.IO) {
        repository.attachmentStore.loadDecryptedAttachment(attachmentId).getOrNull()
    }

    fun recordHeatmapPoint(
        propertyId: String,
        floorId: String,
        roomName: String,
        routerPositionLabel: String,
        xNorm: Float,
        yNorm: Float
    ) {
        if (_uiState.value.isRecordingSurvey) return
        val cleanRoom = roomName.trim()
        if (cleanRoom.isEmpty()) {
            showMessage("Enter a room name before recording a pin.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRecordingSurvey = true) }
            val samples = mutableListOf<Int>()
            var lastMetrics = wifiDiagnosticsProvider.captureLiveMetrics()
            repeat(5) {
                val m = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                lastMetrics = m
                m.rssiDbm?.let { samples.add(it) }
                delay(300L)
            }
            _uiState.update { it.copy(isRecordingSurvey = false) }
            if (samples.isEmpty()) {
                showMessage("Wi-Fi signal strength is unavailable. Connect to Wi-Fi first.")
                return@launch
            }
            val pt = HeatmapPoint(
                id = UUID.randomUUID().toString(),
                propertyId = propertyId,
                floorId = floorId,
                roomName = cleanRoom,
                routerPositionLabel = routerPositionLabel.trim().ifBlank { "Current Position" },
                xNorm = xNorm.coerceIn(0.02f, 0.98f),
                yNorm = yNorm.coerceIn(0.02f, 0.98f),
                avgRssiDbm = samples.average().toInt(),
                minRssiDbm = samples.min(),
                maxRssiDbm = samples.max(),
                frequencyMhz = lastMetrics.frequencyMhz,
                channel = lastMetrics.channel,
                recordedAtEpochMs = System.currentTimeMillis()
            )
            handlePersistResult(repository.addHeatmapPoint(pt), "Pinned $cleanRoom: ${pt.avgRssiDbm} dBm.")
        }
    }

    fun deleteHeatmapPoint(pointId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.deleteHeatmapPoint(pointId), "Measurement pin removed.")
        }
    }

    // ============================================================
    // VPN & WIREGUARD PRIVACY CENTRE (SECTION 08)
    // ============================================================
    fun selectVpnOperatingProfile(type: VpnOperatingProfileType) {
        viewModelScope.launch {
            val exp = VpnPrivacyEngine.defaultExpectationFor(type)
            handlePersistResult(repository.updateVpnExpectation(exp), "VPN profile set to ${type.displayLabel}.")
        }
    }

    fun updateVpnExpectation(expectation: VpnProfileExpectation) {
        viewModelScope.launch {
            handlePersistResult(repository.updateVpnExpectation(expectation), "VPN expectations updated.")
        }
    }

    // ============================================================
    // HANDSET SECURITY ASSESSMENT (SECTION 09)
    // ============================================================
    fun toggleHandsetGuidedCheck(checkId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.toggleHandsetGuidedCheck(checkId))
        }
    }

    // ============================================================
    // PERSONAL ASSET REGISTER & QR INVENTORY (SECTIONS 10 & 11)
    // ============================================================
    fun savePersonalAsset(asset: PersonalAsset) {
        viewModelScope.launch {
            val withQr = if (asset.qrOpaqueId.isBlank()) {
                asset.copy(qrOpaqueId = QrCodeEngine.generateOpaqueAssetId())
            } else asset
            handlePersistResult(repository.savePersonalAsset(withQr), "Asset '${withQr.name}' saved locally.")
        }
    }

    fun deletePersonalAsset(assetId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.deletePersonalAsset(assetId), "Asset and encrypted attachments deleted.")
        }
    }

    fun regenerateAssetQrId(assetId: String) {
        val existing = persistedStore.personalAssets.firstOrNull { it.id == assetId } ?: return
        val updated = existing.copy(qrOpaqueId = QrCodeEngine.generateOpaqueAssetId())
        viewModelScope.launch {
            handlePersistResult(repository.savePersonalAsset(updated), "Regenerated opaque QR ID: ${updated.qrOpaqueId}")
        }
    }

    // F2 FIX: Stage -> Verify -> Promote -> Commit -> Retire (original attachment retained on any failure!)
    fun attachAssetImageBytes(assetId: String, isReceipt: Boolean, imageBytes: ByteArray) {
        viewModelScope.launch {
            val res = repository.attachAssetImageRecoverable(assetId, isReceipt, imageBytes)
            handlePersistResult(res, if (isReceipt) "Encrypted receipt verified and attached." else "Encrypted photograph verified and attached.")
        }
    }

    fun resolveScannedAssetQrPayload(rawPayload: String?) {
        when (val validation = QrCodeEngine.validateAssetQrPayload(rawPayload)) {
            is AssetQrScanValidation.Rejected -> {
                showMessage(validation.reason)
            }
            is AssetQrScanValidation.ValidOpaqueAssetId -> {
                val match = persistedStore.personalAssets.firstOrNull {
                    it.qrOpaqueId.equals(validation.opaqueId, ignoreCase = true)
                }
                if (match != null) {
                    _uiState.update {
                        it.copy(
                            secondaryScreen = SecondaryScreen.AssetRegister(highlightedAssetId = match.id),
                            snackbarMessage = "Matched local asset: ${match.name}"
                        )
                    }
                } else {
                    showMessage("Valid LAN Audit QR ID (${validation.opaqueId}), but no matching local asset found.")
                }
            }
        }
    }

    // ============================================================
    // ROUTER MAINTENANCE LOG (SECTION 13)
    // ============================================================
    fun saveRouterMaintenance(record: RouterMaintenanceRecord) {
        viewModelScope.launch {
            val updated = record.copy(updatedAtEpochMs = System.currentTimeMillis())
            handlePersistResult(repository.saveRouterMaintenance(updated), "Router maintenance record saved.")
        }
    }

    fun deleteRouterMaintenance(recordId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.deleteRouterMaintenance(recordId), "Router maintenance record deleted.")
        }
    }

    // ============================================================
    // BROADBAND COST & VALUE TRACKER (SECTION 14)
    // ============================================================
    fun updateBroadbandAccount(transform: (BroadbandAccount) -> BroadbandAccount) {
        viewModelScope.launch {
            handlePersistResult(repository.updateBroadbandAccount(transform), "Broadband tracker updated.")
        }
    }

    fun addBroadbandSpeedSample(
        downMbps: Double,
        upMbps: Double,
        latencyMs: Double?,
        note: String,
        connectionType: String = "Wi-Fi"
    ) {
        val sample = BroadbandSpeedSample(
            id = UUID.randomUUID().toString(),
            recordedAtEpochMs = System.currentTimeMillis(),
            downloadMbps = downMbps,
            uploadMbps = upMbps,
            latencyMs = latencyMs,
            sourceNote = note.ifBlank { "Manual entry" },
            connectionType = connectionType
        )
        updateBroadbandAccount { acc -> acc.copy(speedSamples = (listOf(sample) + acc.speedSamples).take(200)) }
    }

    fun runOptionalBroadbandSpeedTest(allowMeteredCellular: Boolean = false) {
        val priv = _uiState.value.privacySettings
        val blockReason = OptionalOnlineDiagnostics.verifyExternalCheckAllowed(
            masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
            onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled,
            requireUnmeteredWifi = !allowMeteredCellular,
            isWifiConnected = _uiState.value.network.isWifiConnected
        )
        if (blockReason != null) {
            showMessage(blockReason)
            return
        }
        if (_uiState.value.isRunningSpeedTest) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningSpeedTest = true) }
            val res = OptionalOnlineDiagnostics.measureOptionalDownloadSpeed(
                masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled,
                isWifiConnected = _uiState.value.network.isWifiConnected,
                allowMeteredCellular = allowMeteredCellular
            )
            _uiState.update { it.copy(isRunningSpeedTest = false) }
            if (res.isSuccess) {
                val mbps = res.getOrThrow()
                val connType = if (_uiState.value.network.isWifiConnected) "Wi-Fi" else "Mobile Data"
                addBroadbandSpeedSample(
                    downMbps = mbps,
                    upMbps = 0.0,
                    latencyMs = _uiState.value.latestLatency?.avgMs,
                    note = "Optional external 2 MB probe (speed.cloudflare.com)",
                    connectionType = connType
                )
                showMessage("Recorded optional download probe: $mbps Mbps ($connType).")
            } else {
                showMessage(res.exceptionOrNull()?.message ?: "Optional speed probe failed.")
            }
        }
    }

    // ============================================================
    // OPT-IN ENCRYPTED INCIDENT RECORDER (v4 SECTION 4D)
    // ============================================================
    fun captureIncidentSnapshot(
        title: String,
        notes: String = "",
        recoveryEvidence: String = "",
        faultLabelOverride: String? = null
    ) {
        if (!_uiState.value.privacySettings.incidentRecorderEnabled) {
            showMessage("Enable the opt-in Incident Recorder first to save encrypted incident snapshots.")
            return
        }
        viewModelScope.launch {
            val app = getApplication<Application>()
            val net = withContext(Dispatchers.IO) { networkInfoProvider.getCurrentNetworkInfo() }
            val wifi = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
            val bm = app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            val charging = bm?.isCharging
            val state = _uiState.value
            val latestFault = state.latestFaultReport
            val rec = IncidentRecord(
                id = UUID.randomUUID().toString(),
                capturedAtEpochMs = System.currentTimeMillis(),
                title = title.trim().ifBlank { "Connectivity Incident" },
                networkProfileName = state.activeProfile?.name,
                transportBefore = state.network.transportLabel,
                transportAfter = net.transportLabel,
                gatewayIp = net.gatewayIp,
                dnsServers = net.dnsServers,
                privateDnsMode = net.privateDnsMode,
                vpnActive = net.vpnActive,
                rssiDbm = wifi.rssiDbm,
                batteryPercent = batteryPct,
                isCharging = charging,
                gatewayAvgLatencyMs = state.latestLatency?.avgMs,
                gatewayPacketLossPercent = state.latestLatency?.packetLossPercent,
                faultClassificationLabel = faultLabelOverride ?: latestFault?.classification?.displayLabel ?: "Manual Snapshot",
                recoveryEvidence = recoveryEvidence.trim(),
                notes = notes.trim()
            )
            handlePersistResult(repository.saveIncidentRecord(rec), "Encrypted incident snapshot saved.")
        }
    }

    fun deleteIncidentRecord(id: String) {
        viewModelScope.launch { handlePersistResult(repository.deleteIncidentRecord(id), "Incident record deleted.") }
    }

    fun clearIncidentRecords() {
        viewModelScope.launch { handlePersistResult(repository.clearIncidentRecords(), "All incident records cleared.") }
    }

    fun addBroadbandPriceChange(effectiveDateIso: String, monthlyGbp: Double, note: String) {
        val change = BroadbandPriceChange(
            id = UUID.randomUUID().toString(),
            effectiveDateIso = effectiveDateIso.trim(),
            monthlyPriceGbp = monthlyGbp,
            note = note.trim()
        )
        updateBroadbandAccount { acc ->
            acc.copy(
                monthlyPriceGbp = monthlyGbp,
                priceHistory = listOf(change) + acc.priceHistory
            )
        }
    }

    // ============================================================
    // POWER & CONNECTIVITY RESILIENCE (SECTION 18)
    // ============================================================
    fun savePowerEquipment(item: PowerEquipmentItem) {
        viewModelScope.launch {
            val next = listOf(item) + persistedStore.powerEquipment.filterNot { it.id == item.id }
            handlePersistResult(
                repository.savePowerResilience(next, persistedStore.batterySources, persistedStore.resilienceChecklistIds),
                "Equipment wattage saved."
            )
        }
    }

    fun deletePowerEquipment(id: String) {
        viewModelScope.launch {
            val next = persistedStore.powerEquipment.filterNot { it.id == id }
            handlePersistResult(repository.savePowerResilience(next, persistedStore.batterySources, persistedStore.resilienceChecklistIds))
        }
    }

    fun saveBatterySource(item: BatterySourceItem) {
        viewModelScope.launch {
            val next = listOf(item) + persistedStore.batterySources.filterNot { it.id == item.id }
            handlePersistResult(
                repository.savePowerResilience(persistedStore.powerEquipment, next, persistedStore.resilienceChecklistIds),
                "Battery source saved."
            )
        }
    }

    fun deleteBatterySource(id: String) {
        viewModelScope.launch {
            val next = persistedStore.batterySources.filterNot { it.id == id }
            handlePersistResult(repository.savePowerResilience(persistedStore.powerEquipment, next, persistedStore.resilienceChecklistIds))
        }
    }

    fun toggleResilienceChecklistStep(stepId: String) {
        viewModelScope.launch {
            val next = persistedStore.resilienceChecklistIds.toMutableSet().apply {
                if (!add(stepId)) remove(stepId)
            }
            handlePersistResult(repository.savePowerResilience(persistedStore.powerEquipment, persistedStore.batterySources, next))
        }
    }

    fun loadDefaultResilienceStarterKit() {
        viewModelScope.launch {
            handlePersistResult(
                repository.savePowerResilience(
                    PowerResilienceCalculator.defaultEquipmentTemplates,
                    PowerResilienceCalculator.defaultBatteryTemplates,
                    persistedStore.resilienceChecklistIds
                ),
                "Loaded personal starter estimates (adjust with your measured wattage)."
            )
        }
    }

    // ============================================================
    // OFFLINE HELP LIBRARY & NOTIFICATION INBOX (SECTIONS 15 & 17)
    // ============================================================
    fun toggleArticleBookmark(articleId: String) {
        viewModelScope.launch { handlePersistResult(repository.toggleBookmarkArticle(articleId)) }
    }

    fun markNotificationReviewed(id: String) {
        viewModelScope.launch { handlePersistResult(repository.markNotificationReviewed(id)) }
    }

    fun dismissNotification(id: String) {
        viewModelScope.launch { handlePersistResult(repository.dismissNotificationEvent(id)) }
    }

    fun clearNotificationHistory() {
        viewModelScope.launch { handlePersistResult(repository.clearNotificationHistory(), "Notification history cleared.") }
    }

    fun snoozeNotifications(hours: Int) {
        val until = if (hours <= 0) 0L else System.currentTimeMillis() + hours * 3600_000L
        updateMonitoringSettings { it.copy(snoozeUntilEpochMs = until) }
        showMessage(if (hours <= 0) "Notification snooze cancelled." else "Notifications snoozed for $hours hour(s).")
    }

    // ============================================================
    // PRIVACY CENTRE & APPLICATION SELF-TEST (SECTIONS 19, 20, 21)
    // ============================================================
    fun clearTemporaryDiagnosticData() {
        viewModelScope.launch {
            handlePersistResult(repository.clearTemporaryDiagnosticData(), "Temporary diagnostic samples cleared.")
        }
    }

    fun clearTemporaryExportCache() {
        viewModelScope.launch {
            val cleared = withContext(Dispatchers.IO) {
                val cache = getApplication<Application>().cacheDir
                var count = 0
                cache.listFiles()?.forEach { f ->
                    if (f.name.startsWith("LAN_Audit") || f.name.startsWith("selftest_") || f.name.endsWith(".tmp")) {
                        if (f.deleteRecursively()) count++
                    }
                }
                count
            }
            showMessage("Cleared $cleared temporary cache item(s).")
        }
    }

    fun runAppSelfTest() {
        if (_uiState.value.isRunningSelfTest) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningSelfTest = true) }
            val report = AppSelfTestRunner.runAll(getApplication<Application>().cacheDir)
            _uiState.update {
                it.copy(
                    isRunningSelfTest = false,
                    selfTestReport = report,
                    snackbarMessage = if (report.allPassed) "All ${report.results.size} self-tests passed." else "Self-test completed with failures — inspect details."
                )
            }
        }
    }

    suspend fun estimateBackupSizeBytes(options: SelectiveBackupOptions): Long =
        repository.estimatePortableBackupBytes(options)

    fun cancelActiveBackupOperation() {
        backupCancelledFlag = true
        backupJob?.cancel()
        backupJob = null
        _uiState.update { it.copy(backupInProgress = false, backupProgressFraction = 0f, snackbarMessage = "Backup operation cancelled.") }
    }

    /**
     * F4 + F5 FIX: Streams portable LAB4 backup with referenced attachments, flushes, closes,
     * reopens and verifies integrity via SAF provider, and ONLY THEN records backup status/timestamps!
     */
    suspend fun deliverPortableEncryptedBackup(
        openOutput: () -> OutputStream?,
        openReadBackInput: () -> InputStream?,
        passphrase: CharArray,
        options: SelectiveBackupOptions
    ): BackupDeliveryOutcome {
        backupCancelledFlag = false
        _uiState.update { it.copy(backupInProgress = true, backupProgressFraction = 0.05f) }
        return try {
            val outcome = withContext(Dispatchers.IO) {
                BackupDeliveryCoordinator.deliverAndVerify(
                    openOutput = openOutput,
                    openReadBackInput = openReadBackInput,
                    passphrase = passphrase,
                    writePayload = { out ->
                        kotlinx.coroutines.runBlocking {
                            repository.streamPortableBackupTo(
                                outputStream = out,
                                passphrase = passphrase,
                                options = options,
                                onProgress = { frac ->
                                    _uiState.update { it.copy(backupProgressFraction = frac.coerceIn(0f, 0.9f)) }
                                },
                                isCancelled = { backupCancelledFlag }
                            ).map { Unit }
                        }
                    },
                    recordOutcome = { state, writtenTs, verifiedTs, note ->
                        repository.recordBackupDeliveryOutcome(state, writtenTs, verifiedTs, note) is PersistenceResult.Success
                    }
                )
            }
            _uiState.update { it.copy(backupInProgress = false, backupProgressFraction = 1f, snackbarMessage = outcome.message) }
            outcome
        } finally {
            passphrase.fill('\u0000')
            _uiState.update { it.copy(backupInProgress = false) }
        }
    }

    suspend fun previewEncryptedBackupFromStream(inputStream: InputStream, passphrase: CharArray): Result<BoundBackupPreview> {
        backupCancelledFlag = false
        _uiState.update { it.copy(backupInProgress = true, backupProgressFraction = 0.1f) }
        return try {
            val preview = repository.previewPortableBackupStream(
                inputStream = inputStream,
                passphrase = passphrase,
                onProgress = { frac -> _uiState.update { it.copy(backupProgressFraction = frac) } },
                isCancelled = { backupCancelledFlag }
            )
            if (preview.isSuccess) {
                _uiState.update { it.copy(pendingBackupPreview = preview.getOrThrow(), backupInProgress = false) }
            } else {
                _uiState.update { it.copy(backupInProgress = false) }
                showMessage("Backup verification failed: ${preview.exceptionOrNull()?.message ?: "incorrect passphrase or corrupted file"}")
            }
            preview
        } finally {
            passphrase.fill('\u0000')
            _uiState.update { it.copy(backupInProgress = false) }
        }
    }

    /**
     * F3 FIX: Safe bound-transaction restore — defaults to MERGE, rejects stale previews,
     * refuses full replacement on selective/legacy backups, and re-encrypts portable attachments cleanly!
     */
    fun confirmPendingBackupRestore(mode: RestoreMode = RestoreMode.MERGE_KEEP_LOCAL) {
        val preview = _uiState.value.pendingBackupPreview ?: return
        viewModelScope.launch {
            // C4: Stop & drain any running monitoring session before committing restore
            NetworkMonitorService.stop(getApplication())
            val res = repository.commitBoundBackupRestore(preview, mode)
            _uiState.update { it.copy(pendingBackupPreview = null) }
            val lastDevices = (res as? PersistenceResult.Success)?.data?.scanHistory?.firstOrNull()?.devices
            val modeLabel = if (mode == RestoreMode.FULL_REPLACE) "Full restore" else "Safe merge restore"
            handlePersistResult(
                result = res,
                successMessage = "$modeLabel completed (${preview.profileCount} profiles, ${preview.auditCount} audits, ${preview.assetCount} assets, ${preview.attachmentsInArchiveCount} attachments).",
                devicesOverride = lastDevices
            )
        }
    }

    fun cancelPendingBackupRestore() {
        val prev = _uiState.value.pendingBackupPreview
        if (prev != null) {
            viewModelScope.launch { repository.discardPendingBackupPreview(prev) }
        }
        _uiState.update { it.copy(pendingBackupPreview = null, snackbarMessage = "Restore cancelled — existing data untouched.") }
    }

    // ============================================================
    // CORE NETWORK SCANNING, BASELINES, DEVICES & ROUTER AUDIT (V1/V2/V2.0.1 PRESERVED)
    // ============================================================
    fun startScan(deepScan: Boolean = false) {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            val netCheck = networkInfoProvider.getCurrentNetworkInfo()
            _uiState.update { it.copy(network = netCheck) }

            if (netCheck.localIp == null || !netCheck.isWifiConnected) {
                _uiState.update {
                    it.copy(
                        scanProgress = ScanProgress(isScanning = false),
                        snackbarMessage = "Connect to a local Wi-Fi or Ethernet network to start an audit."
                    )
                }
                return@launch
            }

            try {
                val result = scannerEngine.runFullScan(
                    deepScan = deepScan,
                    store = persistedStore,
                    existingImported = _uiState.value.devices,
                    onProgress = { progress ->
                        _uiState.update { it.copy(scanProgress = progress) }
                    }
                )

                val now = System.currentTimeMillis()
                if (result.networkChangedDuringScan) {
                    _uiState.update { it.copy(scanProgress = ScanProgress(), snackbarMessage = "Wi-Fi changed during the audit. Run it again on the current network.") }
                    return@launch
                }
                val gwDevice = result.devices.firstOrNull { it.isGateway }
                val scope = gwDevice?.identityScope
                val activeProfile = com.lanaudit.app.model.IdentityMemory.matchingProfile(
                    scope, persistedStore.networkProfiles, persistedStore.activeProfileId)
                val currentRouterId = RouterIdentityMatcher.buildCurrentIdentity(result.network, gwDevice?.mac)
                val routerRes = RouterIdentityMatcher.resolveForCurrentGateway(
                    activeProfile = activeProfile,
                    allRecords = persistedStore.routerVerifications,
                    currentIdentity = currentRouterId,
                    manualIdentityConfirmedForKey = manualRouterConfirmationToken
                )

                val comparison = activeProfile?.let { profile ->
                    BaselineComparisonEngine.compare(
                        profile = profile,
                        currentNetwork = result.network,
                        currentDevices = result.devices,
                        shizukuAvailable = _uiState.value.shizukuState == ShizukuState.READY,
                        locationPermissionGranted = locationPermissionGranted
                    )
                }
                val assessment = SecurityScoringEngine.evaluate(
                    network = result.network,
                    devices = result.devices,
                    routerChecklistCheckedIds = routerRes.activeCheckedIds,
                    baselineExists = activeProfile?.baseline != null,
                    baselineComparison = comparison,
                    nowEpochMs = now
                )

                val historyEntry = ScanHistoryEntry(
                    id = UUID.randomUUID().toString(),
                    timestampEpochMs = now,
                    subnetCidr = result.network.subnetCidr ?: "Local LAN",
                    wifiSsid = result.network.wifiSsid,
                    networkProfileId = activeProfile?.id,
                    networkProfileName = activeProfile?.name,
                    gatewayIp = result.network.gatewayIp,
                    gatewaySummary = gwDevice?.let {
                        listOfNotNull(it.vendor, it.ssdpInfo?.modelName, it.ip).joinToString(" • ")
                    },
                    isDeepScan = deepScan,
                    deviceCount = result.devices.size,
                    trustedCount = result.devices.count { it.trust == TrustClassification.TRUSTED },
                    unknownCount = result.devices.count { it.trust == TrustClassification.UNKNOWN },
                    cameraCount = result.devices.count { it.category == DeviceCategory.CAMERA },
                    reviewCount = result.devices.count { it.needsReview },
                    securityScore = assessment.score,
                    coveragePercent = assessment.coveragePercent,
                    wifiRssiDbm = result.network.rssiDbm,
                    dnsServers = result.network.dnsServers,
                    wifiSecurityLabel = result.network.wifiSecurityLabel,
                    vpnActive = result.network.vpnActive,
                    devices = result.devices
                )

                val previousScore = com.lanaudit.app.model.IdentityMemory.previousScore(scope, persistedStore.scanHistory)

                val persistRes = repository.updateStoreResult { store ->
                    val map = store.devicePrefs.toMutableMap()
                    for (d in result.devices) {
                        if (d.identityScope == null || com.lanaudit.app.model.IdentityMemory.mac(d.mac) == null) continue
                        val key = com.lanaudit.app.model.IdentityMemory.key(d)
                        val prev = map[key] ?: DeviceUserPrefs()
                        map[key] = prev.copy(
                            firstSeenEpochMs = prev.firstSeenEpochMs ?: now,
                            lastSeenEpochMs = now,
                            ipHistory = (prev.ipHistory + d.ip).distinct().takeLast(12),
                            macHistory = (prev.macHistory + listOfNotNull(d.mac)).distinct().takeLast(12)
                        )
                    }
                    val events = mutableListOf(
                        AuditTimelineEvent(
                            id = UUID.randomUUID().toString(),
                            timestampEpochMs = now,
                            type = TimelineEventType.AUDIT_COMPLETED,
                            networkName = activeProfile?.name ?: result.network.wifiSsid,
                            title = if (deepScan) "Deep network audit completed" else "Network audit completed",
                            detail = "${result.devices.size} devices observed • Score ${assessment.score}/100 (${assessment.coveragePercent}% coverage)."
                        )
                    )
                    val notifItems = mutableListOf<NotificationEventItem>()
                    if (comparison != null && comparison.newlyObserved.isNotEmpty()) {
                        val desc = comparison.newlyObserved.joinToString { "${it.displayName} (${it.ip})" }
                        events.add(
                            AuditTimelineEvent(
                                id = UUID.randomUUID().toString(),
                                timestampEpochMs = now,
                                type = TimelineEventType.NEW_DEVICE,
                                networkName = activeProfile.name,
                                title = "${comparison.newlyObserved.size} newly observed device(s)",
                                detail = desc
                            )
                        )
                        if (store.monitoringSettings.alertNewAuditDevices) {
                            notifItems += NotificationEventItem(
                                id = UUID.randomUUID().toString(),
                                timestampEpochMs = now,
                                category = "Audit",
                                priority = "High",
                                title = "${comparison.newlyObserved.size} newly observed device(s)",
                                detail = desc
                            )
                        }
                    }
                    if (previousScore != null && assessment.score < previousScore - 5 && store.monitoringSettings.alertSecurityDeteriorated) {
                        notifItems += NotificationEventItem(
                            id = UUID.randomUUID().toString(),
                            timestampEpochMs = now,
                            category = "Security",
                            priority = "High",
                            title = "Security score dropped ($previousScore -> ${assessment.score})",
                            detail = "Review Security Assessment findings for newly observed issues."
                        )
                    }
                    store.copy(
                        activeProfileId = activeProfile?.id,
                        devicePrefs = map,
                        scanHistory = (listOf(historyEntry) + store.scanHistory).take(100),
                        timelineEvents = (events + store.timelineEvents).take(500),
                        notificationEvents = (notifItems + store.notificationEvents).take(400)
                    )
                }

                val wifiMetrics = wifiDiagnosticsProvider.captureLiveMetrics()
                val msg = buildString {
                    append("Audit complete: ${result.devices.size} devices observed.")
                    if (scope == null) append(" Network identity incomplete. Names are limited to this audit.")
                }
                if (!handlePersistResult(persistRes, msg, result.devices, result.network, wifiMetrics, now)) {
                    _uiState.update { state ->
                        recomputeDerivedState(
                            state.copy(
                                network = result.network,
                                wifiLiveMetrics = wifiMetrics,
                                devices = result.devices,
                                scanProgress = ScanProgress(isScanning = false, fraction = 1f)
                            )
                        )
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(scanProgress = ScanProgress(isScanning = false), snackbarMessage = "Audit cancelled.") }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        scanProgress = ScanProgress(isScanning = false),
                        snackbarMessage = "Audit error: ${t.message ?: "Unable to scan local network"}"
                    )
                }
            }
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        activeScanJob = null
    }

    fun createOrSaveBaselineProfile(profileName: String, replaceProfileId: String? = null) {
        val devices = _uiState.value.devices
        if (devices.isEmpty()) {
            showMessage("Complete a network audit before saving a trusted baseline.")
            return
        }
        viewModelScope.launch {
            val cleanName = profileName.trim().ifBlank { _uiState.value.network.wifiSsid ?: "Home Network" }
            val now = System.currentTimeMillis()
            val baseline = BaselineComparisonEngine.createBaseline(
                network = _uiState.value.network,
                devices = devices,
                shizukuAvailable = _uiState.value.shizukuState == ShizukuState.READY,
                locationPermissionGranted = locationPermissionGranted,
                nowEpochMs = now
            )

            val res = if (replaceProfileId != null) {
                repository.updateProfileBaseline(replaceProfileId, baseline)
            } else {
                val profile = NetworkProfile(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    baseline = baseline
                )
                repository.saveNetworkProfile(profile, setActive = true)
            }
            if (handlePersistResult(res, "Trusted baseline saved for '$cleanName'.")) {
                repository.appendTimelineEvent(
                    type = TimelineEventType.PROFILE_CHANGED,
                    title = if (replaceProfileId != null) "Trusted baseline replaced" else "Trusted baseline saved: $cleanName",
                    detail = "${devices.size} devices recorded in baseline.",
                    networkName = cleanName
                ).let { if (it is PersistenceResult.Success) { persistedStore = it.data; syncFromStore(persistedStore) } }
            }
        }
    }

    fun selectActiveProfile(profileId: String) {
        viewModelScope.launch {
            manualRouterConfirmationToken = null
            _uiState.update { it.copy(manualBaselineResolutions = emptyMap()) }
            handlePersistResult(repository.setActiveProfile(profileId))
        }
    }

    fun renameProfile(profileId: String, newName: String) {
        viewModelScope.launch { handlePersistResult(repository.renameNetworkProfile(profileId, newName), "Network renamed.") }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            manualRouterConfirmationToken = null
            handlePersistResult(repository.deleteNetworkProfile(profileId), "Network profile deleted.")
        }
    }

    fun resolveAmbiguousMatch(currentDeviceId: String, baselineDeviceId: String) {
        val nextResolutions = _uiState.value.manualBaselineResolutions + (currentDeviceId to baselineDeviceId)
        _uiState.update { state -> recomputeDerivedState(state.copy(manualBaselineResolutions = nextResolutions)) }
        showMessage("Ambiguous device match resolved manually.")
    }

    fun selectFilter(filter: DeviceFilter) = _uiState.update { it.copy(selectedFilter = filter) }
    fun selectSortOption(sort: DeviceSortOption) = _uiState.update { it.copy(sortOption = sort) }
    fun updateSearchQuery(query: String) = _uiState.update { it.copy(searchQuery = query) }
    fun openSecondaryScreen(screen: SecondaryScreen?) = _uiState.update { it.copy(secondaryScreen = screen) }
    fun openDeviceDetail(deviceId: String) = _uiState.update { it.copy(secondaryScreen = SecondaryScreen.DeviceDetail(deviceId)) }
    fun closeSecondaryScreen() = _uiState.update { it.copy(secondaryScreen = null) }
    fun setShowImportDialog(show: Boolean) = _uiState.update { it.copy(showImportDialog = show) }
    fun clearSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun showMessage(message: String) = _uiState.update { it.copy(snackbarMessage = message) }

    fun toggleFavorite(device: DeviceInfo) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            if (handlePersistResult(repository.updateDevicePrefs(key) { it.copy(isFavorite = !device.isFavorite) })) {
                reapplyPrefsAndSync()
            }
        }
    }

    fun updateDeviceTrust(device: DeviceInfo, trust: TrustClassification) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            if (handlePersistResult(repository.updateDevicePrefs(key) { it.copy(trust = trust) }, "Marked as ${trust.displayLabel}.")) {
                repository.appendTimelineEvent(
                    type = TimelineEventType.TRUST_CHANGED,
                    title = "Trust updated: ${device.displayName}",
                    detail = "${device.trust.displayLabel} -> ${trust.displayLabel}",
                    networkName = _uiState.value.activeProfile?.name,
                    deviceKey = key
                ).let { if (it is PersistenceResult.Success) persistedStore = it.data }
                reapplyPrefsAndSync()
            }
        }
    }

    fun updateDeviceCategory(device: DeviceInfo, category: DeviceCategory?) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            if (handlePersistResult(repository.updateDevicePrefs(key) { it.copy(categoryOverride = category) }, "Device category saved.")) {
                reapplyPrefsAndSync()
            }
        }
    }

    fun toggleChecklistItem(device: DeviceInfo, itemId: String) {
        viewModelScope.launch {
            if (device.isGateway) {
                val checked = itemId !in _uiState.value.routerResolution.activeCheckedIds
                toggleRouterVerification(itemId, checked)
                return@launch
            }
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            val res = repository.updateDevicePrefs(key) { prefs ->
                val updated = prefs.checkedChecklistIds.toMutableSet()
                if (!updated.add(itemId)) updated.remove(itemId)
                prefs.copy(checkedChecklistIds = updated)
            }
            if (handlePersistResult(res)) reapplyPrefsAndSync()
        }
    }

    fun toggleRouterVerification(checkId: String, checked: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            val profile = state.activeProfile
            val identity = RouterIdentityMatcher.buildCurrentIdentity(state.network, state.gatewayDevice?.mac)
            if (profile == null || identity == null) {
                showMessage("Save or select a network profile while connected to your local gateway before recording router verifications.")
                return@launch
            }
            val res = repository.updateScopedRouterVerification(
                profileId = profile.id,
                routerIdentity = identity,
                checkId = checkId,
                verified = checked,
                confirmIdentityManually = true
            )
            if (handlePersistResult(res)) {
                manualRouterConfirmationToken = "${profile.id}|${identity.gatewayIp}"
                reapplyPrefsAndSync()
            }
        }
    }

    fun confirmRouterIdentityManually() {
        viewModelScope.launch {
            val state = _uiState.value
            val profile = state.activeProfile ?: return@launch
            val identity = RouterIdentityMatcher.buildCurrentIdentity(state.network, state.gatewayDevice?.mac) ?: return@launch
            val record = state.routerResolution.record
            manualRouterConfirmationToken = "${profile.id}|${identity.gatewayIp}"
            if (record != null) {
                handlePersistResult(
                    repository.confirmRouterVerificationIdentity(record.id, identity),
                    "Router identity confirmed for '${profile.name}'."
                )
            } else {
                syncFromStore(persistedStore, snackbar = "Router identity confirmed for '${profile.name}'.")
            }
        }
    }

    fun updateDeviceProfileDetails(
        device: DeviceInfo,
        customLabel: String,
        ownerLabel: String,
        locationRoom: String,
        userNotes: String
    ) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            val res = repository.updateDevicePrefs(key) { prefs ->
                prefs.copy(
                    customLabel = customLabel.trim(),
                    ownerLabel = ownerLabel.trim(),
                    locationRoom = locationRoom.trim(),
                    userNotes = userNotes.trim()
                )
            }
            if (handlePersistResult(res, "Device details saved locally.")) reapplyPrefsAndSync()
        }
    }

    fun deleteDeviceHistory(device: DeviceInfo) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device)
            if (handlePersistResult(repository.deleteDeviceHistory(key), "Saved history deleted for ${device.ip}.")) {
                reapplyPrefsAndSync()
            }
        }
    }

    fun deepInspectSelectedDevice() {
        val target = _uiState.value.selectedDevice ?: return
        if (_uiState.value.isInspectingSingleDevice) return
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingSingleDevice = true) }
            val updated = runCatching {
                scannerEngine.deepInspectDevice(target, _uiState.value.network, persistedStore)
            }.getOrNull()
            if (updated != null) {
                replaceDevice(updated)
                _uiState.update {
                    it.copy(
                        isInspectingSingleDevice = false,
                        snackbarMessage = "Deep probe complete (${updated.openPorts.size} open ports)."
                    )
                }
            } else {
                _uiState.update { it.copy(isInspectingSingleDevice = false, snackbarMessage = "Could not inspect ${target.ip}.") }
            }
        }
    }

    fun checkRtspForSelectedDevice(port: Int) {
        val target = _uiState.value.selectedDevice ?: return
        if (_uiState.value.isCheckingRtsp) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingRtsp = true) }
            val updated = runCatching {
                scannerEngine.runRtspCheck(target, port, _uiState.value.network, persistedStore)
            }.getOrNull()
            if (updated != null) {
                replaceDevice(updated)
                _uiState.update {
                    it.copy(
                        isCheckingRtsp = false,
                        snackbarMessage = updated.rtspProbe?.summary ?: "RTSP check complete."
                    )
                }
            } else {
                _uiState.update { it.copy(isCheckingRtsp = false, snackbarMessage = "RTSP check failed for ${target.ip}:$port") }
            }
        }
    }

    fun importRouterClients(rawText: String) {
        val parsed = RouterClientListParser.parse(rawText)
        if (parsed.isEmpty()) {
            _uiState.update { it.copy(showImportDialog = false, snackbarMessage = "No valid local private IPv4 entries found in pasted text.") }
            return
        }
        val currentNet = networkInfoProvider.getCurrentNetworkInfo()
        val merged = scannerEngine.mergeImportedClients(
            existingDevices = _uiState.value.devices,
            importedRecords = parsed,
            network = currentNet,
            store = persistedStore
        )
        _uiState.update { state ->
            recomputeDerivedState(
                state.copy(
                    network = currentNet,
                    devices = merged,
                    showImportDialog = false,
                    snackbarMessage = "Imported ${parsed.size} client entries from router list."
                )
            )
        }
    }

    fun runGatewayLatencyDiagnostic() {
        if (latencyJob?.isActive == true) return
        val gw = _uiState.value.network.gatewayIp
        if (gw.isNullOrBlank()) {
            showMessage("No active local gateway detected.")
            return
        }
        latencyJob = viewModelScope.launch {
            _uiState.update { it.copy(isMeasuringLatency = true, latencyProgressText = "Probing $gw (0/8)...") }
            try {
                val result = wifiDiagnosticsProvider.measureGatewayLatency(gw, probeCount = 8) { idx, total, rtt ->
                    val rttStr = rtt?.let { "%.1f ms".format(it) } ?: "no response"
                    _uiState.update { it.copy(latencyProgressText = "Probe $idx/$total: $rttStr") }
                }
                handlePersistResult(repository.addLatencyResult(result))
                _uiState.update { it.copy(isMeasuringLatency = false, latencyProgressText = "", latestLatency = result) }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isMeasuringLatency = false, latencyProgressText = "", snackbarMessage = "Gateway latency test cancelled.") }
            }
        }
    }

    fun cancelGatewayLatencyDiagnostic() {
        latencyJob?.cancel()
        latencyJob = null
    }

    fun recordRoomSignalSample(surveyName: String, roomName: String) {
        if (_uiState.value.isRecordingSurvey) return
        val cleanRoom = roomName.trim()
        if (cleanRoom.isEmpty()) {
            showMessage("Enter a room or area name first.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRecordingSurvey = true) }
            val samples = mutableListOf<Int>()
            var lastMetrics = wifiDiagnosticsProvider.captureLiveMetrics()
            repeat(5) {
                val m = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                lastMetrics = m
                m.rssiDbm?.let { samples.add(it) }
                delay(400L)
            }
            if (samples.isEmpty()) {
                _uiState.update { it.copy(isRecordingSurvey = false, snackbarMessage = "Wi-Fi signal strength is currently unavailable.") }
                return@launch
            }
            val entry = SignalSurveyEntry(
                id = UUID.randomUUID().toString(),
                surveyName = surveyName.trim().ifBlank { "Home Survey" },
                roomName = cleanRoom,
                avgRssiDbm = samples.average().toInt(),
                minRssiDbm = samples.min(),
                maxRssiDbm = samples.max(),
                frequencyMhz = lastMetrics.frequencyMhz,
                channel = lastMetrics.channel,
                linkSpeedMbps = lastMetrics.linkSpeedMbps,
                ssid = lastMetrics.ssid,
                recordedAtEpochMs = System.currentTimeMillis()
            )
            _uiState.update { it.copy(isRecordingSurvey = false) }
            handlePersistResult(repository.addSignalSurvey(entry), "Recorded $cleanRoom: ${entry.avgRssiDbm} dBm.")
        }
    }

    fun deleteSignalSurvey(id: String) {
        viewModelScope.launch { handlePersistResult(repository.deleteSignalSurvey(id)) }
    }

    fun runOptionalOnlineDiagnostic(kind: String) {
        val priv = _uiState.value.privacySettings
        val blockReason = OptionalOnlineDiagnostics.verifyExternalCheckAllowed(
            masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
            onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
        )
        if (blockReason != null) {
            showMessage(blockReason)
            return
        }
        if (_uiState.value.isRunningOnlineCheck) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningOnlineCheck = true) }
            val result = when (kind) {
                "public_ip" -> OptionalOnlineDiagnostics.checkPublicIp(
                    masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                    onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
                )
                "connectivity" -> OptionalOnlineDiagnostics.checkInternetConnectivity(
                    masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                    onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
                )
                else -> OptionalOnlineDiagnostics.checkDnsResolution(
                    currentPrivateDnsMode = _uiState.value.network.privateDnsMode,
                    masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                    onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled
                )
            }
            _uiState.update { it.copy(isRunningOnlineCheck = false, onlineDiagnosticResult = result) }
        }
    }

    fun loadHistorySnapshot(entry: ScanHistoryEntry) {
        val enriched = entry.devices.map { d ->
            val key = com.lanaudit.app.model.IdentityMemory.key(d)
            val prefs = persistedStore.devicePrefs[key]
            if (prefs != null) DeviceClassifier.classifyAndEnrich(d, prefs, _uiState.value.network) else d
        }
        _uiState.update { state ->
            recomputeDerivedState(
                state.copy(
                    devices = DeviceClassifier.sortDevices(enriched, state.sortOption),
                    secondaryScreen = null,
                    lastCompletedAuditEpochMs = entry.timestampEpochMs,
                    snackbarMessage = "Loaded audit snapshot (${entry.deviceCount} devices)."
                )
            )
        }
    }

    fun deleteHistoryEntry(id: String) {
        viewModelScope.launch { handlePersistResult(repository.deleteHistoryEntry(id), "Audit deleted.") }
    }

    fun clearHistory() {
        viewModelScope.launch { handlePersistResult(repository.clearHistory(), "Audit history cleared.") }
    }

    fun updatePrivacySettings(transform: (AppPrivacySettings) -> AppPrivacySettings) {
        viewModelScope.launch {
            val res = repository.updatePrivacySettings(transform)
            if (handlePersistResult(res)) {
                val p = persistedStore.privacySettings
                _uiState.update {
                    it.copy(
                        appLockState = AppLockStateMachine.syncSetting(
                            current = it.appLockState,
                            lockEnabled = p.biometricLockEnabled,
                            timeout = p.autoLockTimeout,
                            initialLaunch = false
                        )
                    )
                }
            }
        }
    }

    fun updateMonitoringSettings(transform: (MonitoringSettings) -> MonitoringSettings) {
        viewModelScope.launch { handlePersistResult(repository.updateMonitoringSettings(transform)) }
    }

    fun startMonitoring() {
        viewModelScope.launch {
            if (handlePersistResult(repository.updateMonitoringSettings { it.copy(enabled = true) }, "Passive network monitoring started.")) {
                NetworkMonitorService.start(getApplication())
            }
        }
    }

    fun stopMonitoring() {
        viewModelScope.launch {
            NetworkMonitorService.stop(getApplication())
            handlePersistResult(repository.updateMonitoringSettings { it.copy(enabled = false) }, "Network monitoring stopped.")
        }
    }

    fun deleteAllData() {
        viewModelScope.launch {
            // C4 FIX: Drain & invalidate any active monitoring session before stopping & deleting!
            repository.invalidateAndDrainMonitoring()
            NetworkMonitorService.stop(getApplication())
            val prev = _uiState.value.pendingBackupPreview
            if (prev != null) repository.discardPendingBackupPreview(prev)
            val res = repository.deleteAllApplicationData()
            val net = networkInfoProvider.getCurrentNetworkInfo()
            val wifi = wifiDiagnosticsProvider.captureLiveMetrics()
            handlePersistResult(
                result = res,
                successMessage = "All local LAN Audit data & attachments deleted and keystore key reset.",
                devicesOverride = emptyList(),
                net = net,
                wifi = wifi,
                lastAuditTs = null
            )
        }
    }

    fun buildRedactionPreview(): RedactedReportModel {
        val state = _uiState.value
        return RedactionEngine.buildRedactedModel(
            network = state.network,
            devices = state.devices,
            assessment = state.securityAssessment,
            comparison = state.baselineComparison,
            wifiMetrics = state.wifiLiveMetrics,
            surveys = state.signalSurveys
        )
    }

    fun buildSummaryReport(devicesOverride: List<DeviceInfo>? = null): String {
        val state = _uiState.value
        return ExportFormatter.toSummaryReport(state.network, devicesOverride ?: state.devices, state.securityAssessment)
    }

    fun buildBroadbandSummaryText(): String {
        val state = _uiState.value
        return BroadbandValueCalculator.buildPerformanceSummary(
            account = state.broadbandAccount,
            metrics = state.broadbandMetrics,
            currency = state.dashboardPrefs.currencySymbol
        )
    }

    fun buildPrivacySafeDiagnosticReport(): String {
        val state = _uiState.value
        return IncidentRedactionExporter.buildRedactedDiagnosticsBundle(
            appVersion = BuildConfig.VERSION_NAME,
            buildType = BuildConfig.BUILD_TYPE,
            apiLevel = android.os.Build.VERSION.SDK_INT,
            schemaVersion = persistedStore.schemaVersion,
            storageHealthLabel = state.storageHealth.name,
            shizukuStateLabel = state.shizukuState.name,
            monitoringEnabled = state.isMonitoringRunning,
            masterExternalChecksBlocked = state.privacySettings.masterBlockAllExternalChecks,
            biometricLockEnabled = state.privacySettings.biometricLockEnabled,
            backupDeliveryLabel = state.lastBackupDeliveryState.displayLabel,
            savedProfileCount = state.networkProfiles.size,
            savedAuditCount = state.history.size,
            savedOutageCount = state.outageEvents.size,
            savedIncidentCount = state.incidentRecords.size,
            selfTestReport = state.selfTestReport
        )
    }

    fun suggestedExportFilename(kind: ExportKind): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.UK).format(Date())
        return when (kind) {
            ExportKind.PDF_FULL -> "LAN_Audit_Report_$stamp.pdf"
            ExportKind.PDF_REDACTED -> "LAN_Audit_Redacted_$stamp.pdf"
            ExportKind.CSV_FULL -> "LAN_Audit_Inventory_$stamp.csv"
            ExportKind.CSV_REDACTED -> "LAN_Audit_Redacted_$stamp.csv"
            ExportKind.JSON_FULL -> "LAN_Audit_Export_$stamp.json"
            ExportKind.JSON_REDACTED -> "LAN_Audit_Redacted_$stamp.json"
            ExportKind.ENCRYPTED_BACKUP -> "LAN_Audit_Encrypted_Backup_$stamp.labak"
            ExportKind.ISP_RELIABILITY_PDF -> "LAN_Audit_Broadband_Reliability_$stamp.pdf"
            ExportKind.ISP_RELIABILITY_CSV -> "LAN_Audit_Broadband_Reliability_$stamp.csv"
            ExportKind.ISP_DOSSIER_PDF -> "LAN_Audit_ISP_Evidence_Dossier_$stamp.pdf"
            ExportKind.INCIDENT_REDACTED_JSON -> "LAN_Audit_Incidents_Redacted_$stamp.json"
            ExportKind.REDACTED_DIAGNOSTICS_BUNDLE -> "LAN_Audit_Diagnostics_Redacted_$stamp.txt"
            ExportKind.ASSET_QR_LABELS_PDF -> "LAN_Audit_Asset_QR_Labels_A4_$stamp.pdf"
            ExportKind.GUEST_WIFI_QR_PDF -> "LAN_Audit_Guest_WiFi_Card_A4_$stamp.pdf"
            ExportKind.ANALYTICS_CSV -> "LAN_Audit_Analytics_$stamp.csv"
            ExportKind.ANALYTICS_CHART_PNG -> "LAN_Audit_Analytics_Chart_$stamp.png"
        }
    }

    suspend fun writeExportToStream(
        kind: ExportKind,
        outputStream: OutputStream,
        passphrase: CharArray? = null,
        selectiveOptions: SelectiveBackupOptions = SelectiveBackupOptions(),
        guestWifiPayload: GuestWifiExportPayload? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val state = _uiState.value
            when (kind) {
                ExportKind.PDF_FULL, ExportKind.PDF_REDACTED -> {
                    PdfReportGenerator.writePdfReport(
                        outputStream = outputStream,
                        network = state.network,
                        devices = state.devices,
                        assessment = state.securityAssessment,
                        comparison = state.baselineComparison,
                        wifiMetrics = state.wifiLiveMetrics,
                        surveys = state.signalSurveys,
                        redacted = kind.redacted
                    )
                }
                ExportKind.CSV_FULL -> {
                    outputStream.write(ExportFormatter.toCsv(state.devices).toByteArray(Charsets.UTF_8))
                }
                ExportKind.CSV_REDACTED -> {
                    outputStream.write(
                        ExportFormatter.toRedactedCsv(
                            state.network,
                            state.devices,
                            state.securityAssessment,
                            state.baselineComparison
                        ).toByteArray(Charsets.UTF_8)
                    )
                }
                ExportKind.JSON_FULL, ExportKind.JSON_REDACTED -> {
                    val jsonStr = ExportFormatter.toJsonExport(
                        network = state.network,
                        devices = state.devices,
                        assessment = state.securityAssessment,
                        comparison = state.baselineComparison,
                        wifiMetrics = state.wifiLiveMetrics,
                        surveys = state.signalSurveys,
                        redacted = kind.redacted
                    )
                    outputStream.write(jsonStr.toByteArray(Charsets.UTF_8))
                }
                ExportKind.ENCRYPTED_BACKUP -> {
                    val pw = requireNotNull(passphrase) { "A passphrase is required for encrypted backup." }
                    val bytes = repository.createEncryptedBackupBytes(pw, options = selectiveOptions).getOrThrow()
                    outputStream.write(bytes)
                }
                ExportKind.ISP_RELIABILITY_PDF -> {
                    val pdfBytes = OutageAnalyticsEngine.toIspReliabilityPdfBytes(
                        events = state.outageEvents,
                        summary = state.outageSummary,
                        networkLabel = state.activeProfile?.name ?: state.network.wifiSsid ?: "Personal Network",
                        ispName = state.broadbandAccount.provider,
                        packageName = state.broadbandAccount.packageName,
                        appVersion = BuildConfig.VERSION_NAME
                    )
                    outputStream.write(pdfBytes)
                }
                ExportKind.ISP_RELIABILITY_CSV -> {
                    val csv = OutageAnalyticsEngine.toIspReliabilityCsv(state.outageEvents, state.outageSummary)
                    outputStream.write(csv.toByteArray(Charsets.UTF_8))
                }
                ExportKind.ISP_DOSSIER_PDF -> {
                    val bp = BroadbandValueCalculator.buildIspDossierBlueprint(
                        account = state.broadbandAccount,
                        metrics = state.broadbandMetrics,
                        stats = state.broadbandSpeedStats,
                        outageSummary = state.outageSummary,
                        outages = state.outageEvents,
                        appVersion = BuildConfig.VERSION_NAME,
                        currency = state.dashboardPrefs.currencySymbol
                    )
                    PdfReportGenerator.writeBlueprintPdf(outputStream, bp)
                }
                ExportKind.INCIDENT_REDACTED_JSON -> {
                    val json = IncidentRedactionExporter.toRedactedJson(state.incidentRecords)
                    outputStream.write(json.toByteArray(Charsets.UTF_8))
                }
                ExportKind.REDACTED_DIAGNOSTICS_BUNDLE -> {
                    outputStream.write(buildPrivacySafeDiagnosticReport().toByteArray(Charsets.UTF_8))
                }
                ExportKind.ASSET_QR_LABELS_PDF -> {
                    val pdfBytes = QrCodeEngine.generateA4AssetLabelSheetPdf(state.personalAssets.filter { !it.retired })
                    outputStream.write(pdfBytes)
                }
                ExportKind.GUEST_WIFI_QR_PDF -> {
                    val gp = requireNotNull(guestWifiPayload) { "Guest Wi-Fi fields are empty." }
                    val pdfBytes = QrCodeEngine.generateGuestWifiAccessCardPdf(
                        displayTitle = gp.displayTitle,
                        ssid = gp.ssid,
                        password = String(gp.password),
                        security = gp.security,
                        hidden = gp.hidden,
                        expiryReminderNote = gp.expiryReminderNote
                    ).getOrThrow()
                    outputStream.write(pdfBytes)
                }
                ExportKind.ANALYTICS_CSV -> {
                    val req = pendingAnalyticsExport ?: AnalyticsExportRequest("Security Score", "", "pts", emptyList())
                    val csv = AnalyticsChartExporter.toCsv(req.title, req.unit, req.points)
                    outputStream.write(csv.toByteArray(Charsets.UTF_8))
                }
                ExportKind.ANALYTICS_CHART_PNG -> {
                    val req = pendingAnalyticsExport ?: AnalyticsExportRequest("Security Score", "Local Records", "pts", emptyList())
                    val png = AnalyticsChartExporter.toPngBytes(req.title, req.subtitle, req.unit, req.points)
                    outputStream.write(png)
                }
            }
            outputStream.flush()
        }
    }

    suspend fun restoreEncryptedBackup(inputStream: InputStream, passphrase: CharArray): PersistenceResult<PersistedAuditStore> {
        val bytes = withContext(Dispatchers.IO) { inputStream.readBytes() }
        val res = repository.restoreFromEncryptedBackupBytes(bytes, passphrase)
        val lastDevices = (res as? PersistenceResult.Success)?.data?.scanHistory?.firstOrNull()?.devices
        handlePersistResult(
            result = res,
            successMessage = "Encrypted backup validated and restored.",
            devicesOverride = lastDevices
        )
        return res
    }

    private fun reapplyPrefsAndSync(snackbar: String? = null) {
        val net = _uiState.value.network
        val refreshed = _uiState.value.devices.map { d ->
            val key = com.lanaudit.app.model.IdentityMemory.key(d)
            val prefs = persistedStore.devicePrefs[key]
                ?: DeviceUserPrefs()
            DeviceClassifier.classifyAndEnrich(d, prefs, net)
        }
        syncFromStore(persistedStore, devicesOverride = refreshed, snackbar = snackbar)
    }

    private fun replaceDevice(updated: DeviceInfo) {
        val nextList = _uiState.value.devices.map { existing ->
            if (existing.ip == updated.ip) updated else existing
        }
        _uiState.update { state ->
            recomputeDerivedState(
                state.copy(
                    devices = DeviceClassifier.sortDevices(nextList, state.sortOption),
                    secondaryScreen = SecondaryScreen.DeviceDetail(updated.id)
                )
            )
        }
    }

    private fun syncFromStore(
        store: PersistedAuditStore,
        net: NetworkContextInfo? = null,
        wifi: WifiLiveMetrics? = null,
        devicesOverride: List<DeviceInfo>? = null,
        lastAuditTs: Long? = null,
        snackbar: String? = null
    ) {
        _uiState.update { prev ->
            val nextDevices = devicesOverride?.map { device ->
                com.lanaudit.app.model.DeviceNames.refresh(com.lanaudit.app.model.IdentityMemory.restoreEdits(device, store.devicePrefs))
            } ?: prev.devices
            val nextNet = net ?: prev.network
            val next = prev.copy(
                network = nextNet,
                wifiLiveMetrics = wifi ?: prev.wifiLiveMetrics,
                shizukuState = shizukuBridge.refreshState(),
                storageHealth = repository.storageHealth,
                storageSummary = repository.getStoredFileSummary(),
                storageWarning = repository.storageWarning,
                persistenceBlocked = repository.persistenceBlockedByCorruption,
                memoryOnlyMode = repository.memoryOnlyMode,
                attachmentCount = repository.attachmentStore.countAttachments(),
                totalStorageBytes = repository.totalStorageUsageBytes(),
                lastEncryptedBackupEpochMs = store.lastEncryptedBackupEpochMs,
                lastBackupWrittenEpochMs = store.lastBackupWrittenEpochMs,
                lastBackupVerifiedEpochMs = store.lastBackupVerifiedEpochMs,
                lastBackupDeliveryState = store.lastBackupDeliveryState,
                lastBackupStatusNote = store.lastBackupStatusNote,
                lastSuccessfulSaveEpochMs = store.lastSuccessfulSaveEpochMs,
                devices = nextDevices,
                networkProfiles = store.networkProfiles,
                activeProfileId = store.activeProfileId,
                history = store.scanHistory,
                timelineEvents = store.timelineEvents,
                signalSurveys = store.signalSurveys,
                latencyHistory = store.latencyHistory,
                privacySettings = store.privacySettings,
                monitoringSettings = store.monitoringSettings,
                lastCompletedAuditEpochMs = lastAuditTs ?: prev.lastCompletedAuditEpochMs ?: store.scanHistory.firstOrNull()?.timestampEpochMs,
                snackbarMessage = snackbar ?: prev.snackbarMessage,
                // v3.0
                dashboardPrefs = store.dashboardPrefs,
                faultHistory = store.faultHistory,
                outageEvents = store.outageEvents,
                monitoringSpans = store.monitoringSpans,
                wifiSamples = store.wifiSamples,
                roamingEvents = store.roamingEvents,
                surveyProperties = store.surveyProperties,
                heatmapPoints = store.heatmapPoints,
                vpnExpectation = store.vpnExpectation,
                vpnEvents = store.vpnEvents,
                handsetGuidedCheckIds = store.handsetGuidedCheckIds,
                personalAssets = store.personalAssets,
                routerMaintenanceRecords = store.routerMaintenanceRecords,
                broadbandAccount = store.broadbandAccount,
                powerEquipment = store.powerEquipment,
                batterySources = store.batterySources,
                resilienceChecklistIds = store.resilienceChecklistIds,
                bookmarkedArticleIds = store.bookmarkedArticleIds,
                notificationEvents = store.notificationEvents,
                // v4.0
                incidentRecords = store.incidentRecords,
                // v4.9.2
                ipAllocations = store.ipAllocations,
                virtualFloorWalls = store.virtualFloorWalls,
                proposedApNodes = store.proposedApNodes,
                playbookCompletedStepIds = store.playbookCompletedStepIds
            )
            recomputeDerivedState(next)
        }
    }

    private fun recomputeDerivedState(state: LanAuditUiState): LanAuditUiState {
        val profile = state.activeProfile
        val gwDevice = state.devices.firstOrNull { it.isGateway }
        val currentRouterIdentity = RouterIdentityMatcher.buildCurrentIdentity(state.network, gwDevice?.mac)
        val routerResolution = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = profile,
            allRecords = persistedStore.routerVerifications,
            currentIdentity = currentRouterIdentity,
            manualIdentityConfirmedForKey = manualRouterConfirmationToken
        )

        val comparison = if (profile?.baseline != null && state.devices.isNotEmpty()) {
            BaselineComparisonEngine.compare(
                profile = profile,
                currentNetwork = state.network,
                currentDevices = state.devices,
                shizukuAvailable = state.shizukuState == ShizukuState.READY,
                locationPermissionGranted = locationPermissionGranted,
                manualResolutions = state.manualBaselineResolutions
            )
        } else null

        val assessment = SecurityScoringEngine.evaluate(
            network = state.network,
            devices = state.devices,
            routerChecklistCheckedIds = routerResolution.activeCheckedIds,
            baselineExists = profile?.baseline != null,
            baselineComparison = comparison
        )

        val outageSummary = OutageAnalyticsEngine.summarise(
            events = state.outageEvents,
            spans = state.monitoringSpans
        )

        val vpnEval = VpnPrivacyEngine.evaluate(
            network = state.network,
            expectation = state.vpnExpectation,
            baseline = profile?.baseline,
            vpnEvents = state.vpnEvents
        )

        val handset = AndroidSecurityAssessor.assess(
            context = getApplication(),
            network = state.network,
            verifiedGuidedIds = state.handsetGuidedCheckIds
        )

        val broadband = BroadbandValueCalculator.calculate(
            account = state.broadbandAccount,
            monitoredReliabilityPercent = outageSummary.reliabilityPercent
        )
        val broadbandStats = BroadbandValueCalculator.computeSpeedStats(state.broadbandAccount.speedSamples)

        val power = PowerResilienceCalculator.calculateRuntime(
            equipment = state.powerEquipment,
            batteries = state.batterySources
        )

        val briefing = NetworkBriefingEngine.buildBriefing(
            NetworkBriefingEngine.Inputs(
                network = state.network,
                activeProfile = profile,
                devices = state.devices,
                comparison = comparison,
                securityAssessment = assessment,
                vpnEvaluation = vpnEval,
                outageSummary = outageSummary,
                personalAssets = state.personalAssets,
                routerMaintenance = state.routerMaintenanceRecords,
                lastBackupVerifiedEpochMs = state.lastBackupVerifiedEpochMs,
                persistenceBlocked = state.persistenceBlocked,
                memoryOnlyMode = state.memoryOnlyMode,
                routerVerificationNeedsReview = routerResolution.matchState != RouterIdentityMatchState.EXACT_MATCH && routerResolution.activeCheckedIds.isNotEmpty()
            )
        )

        val comparable = comparableHistory(state)
        val ipam = if (!SubnetIpamEngine.supportsPlan(state.network)) null else SubnetIpamEngine.buildReport(
            network = state.network,
            liveDevices = comparable.maxByOrNull { it.timestampEpochMs }?.devices.orEmpty(),
            scanHistory = comparable,
            allocations = state.ipAllocations
        )

        val playbooks = InteractivePlaybookEngine.evaluateAll(
            InteractivePlaybookEngine.LiveContext(
                network = state.network,
                activeProfile = profile,
                devices = state.devices,
                privacySettings = state.privacySettings,
                lastBackupVerifiedEpochMs = state.lastBackupVerifiedEpochMs,
                outageEvents = state.outageEvents,
                routerMaintenance = state.routerMaintenanceRecords,
                powerEquipment = state.powerEquipment,
                completedStepIds = state.playbookCompletedStepIds
            )
        )

        val travel = TravelReadinessEngine.evaluate(
            network = state.network,
            activeProfile = profile,
            vpnExpectation = state.vpnExpectation,
            privacySettings = state.privacySettings
        )

        return state.copy(
            routerResolution = routerResolution,
            baselineComparison = comparison,
            securityAssessment = assessment,
            outageSummary = outageSummary,
            vpnEvaluation = vpnEval,
            handsetAssessment = handset,
            broadbandMetrics = broadband,
            broadbandSpeedStats = broadbandStats,
            powerRuntime = power,
            networkBriefing = briefing,
            subnetIpamReport = ipam,
            playbooks = playbooks,
            travelReadiness = travel
        )
    }

    // ============================================================
    // v4.9.2 MASTER FLAGSHIP ACTIONS
    // ============================================================

    private fun comparableHistory(state: LanAuditUiState): List<ScanHistoryEntry> {
        val net = state.network
        if (!net.isWifiConnected || net.subnetCidr.isNullOrBlank() || net.wifiSsid.isNullOrBlank()) return emptyList()
        return state.history.filter {
            it.subnetCidr == net.subnetCidr && it.wifiSsid == net.wifiSsid &&
                it.gatewayIp == net.gatewayIp && it.networkProfileId == state.activeProfileId
        }
    }

    fun computeDevicePulse(device: DeviceInfo): DevicePulseProfile =
        DevicePulseEngine.analyse(device, comparableHistory(_uiState.value))

    fun saveIpAllocation(note: IpAllocationNote) {
        viewModelScope.launch {
            handlePersistResult(
                repository.saveIpAllocation(note),
                successMessage = "Saved IP reservation for ${note.ipAddress}."
            )
        }
    }

    fun deleteIpAllocation(ipAddress: String) {
        viewModelScope.launch {
            handlePersistResult(
                repository.deleteIpAllocation(ipAddress),
                successMessage = "Removed IP reservation for $ipAddress."
            )
        }
    }

    fun saveVirtualFloorWall(wall: VirtualFloorWall) {
        viewModelScope.launch {
            handlePersistResult(
                repository.saveVirtualFloorWall(wall),
                successMessage = "Added virtual wall (${wall.material.displayLabel})."
            )
        }
    }

    fun saveProposedApNode(node: ProposedApNode) {
        viewModelScope.launch {
            handlePersistResult(
                repository.saveProposedApNode(node),
                successMessage = "Placed proposed AP ${node.label} (${node.bandLabel})."
            )
        }
    }

    fun clearFloorSimulation(propertyId: String, floorId: String) {
        viewModelScope.launch {
            handlePersistResult(
                repository.clearFloorSimulation(propertyId, floorId),
                successMessage = "Cleared simulated APs and virtual walls for this floor."
            )
        }
    }

    fun togglePlaybookStep(stepId: String) {
        viewModelScope.launch {
            handlePersistResult(repository.togglePlaybookStep(stepId))
        }
    }

    private fun readAppSigningAndInstallMetadata(app: Application): Pair<String, String> {
        val pm = app.packageManager
        val pkg = app.packageName
        val sig = runCatching {
            val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val si = info.signingInfo
                if (si?.hasMultipleSigners() == true) si.apkContentsSigners else si?.signingCertificateHistory
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
            }
            val raw = certs?.firstOrNull()?.toByteArray() ?: return@runCatching "Unavailable"
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(raw)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrDefault("Unavailable")

        val installer = runCatching {
            val src = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(pkg).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(pkg)
            }
            when {
                src.isNullOrBlank() -> "Direct local APK install"
                src == "com.android.vending" -> "Google Play Store"
                src == "com.google.android.packageinstaller" || src == "com.android.packageinstaller" -> "Android Package Installer (local APK)"
                else -> src
            }
        }.getOrDefault("Unknown")
        return sig to installer
    }

    override fun onCleared() {
        super.onCleared()
        activeScanJob?.cancel()
        latencyJob?.cancel()
        liveWifiJob?.cancel()
        timedWifiJob?.cancel()
        faultJob?.cancel()
        shizukuBridge.release()
    }
}
