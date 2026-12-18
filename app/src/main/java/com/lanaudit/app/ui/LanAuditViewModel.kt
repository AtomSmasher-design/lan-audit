package com.lanaudit.app.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    data class DeviceDetail(val deviceId: String, val deviceIp: String? = null) : SecondaryScreen()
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

/**
 * What an Android save or open screen was opened for. It lives in the ViewModel because turning the phone while that
 * screen is showing recreates the activity. In memory only, as it can hold a passphrase.
 */
class PendingPicker {
    var exportKind: ExportKind? = null
    var passphrase: CharArray? = null
    var backupOptions: SelectiveBackupOptions = SelectiveBackupOptions()
    var guestWifi: GuestWifiExportPayload? = null
    var onImage: ((ByteArray) -> Unit)? = null
    var imageIsQrScan: Boolean = false

    /** Forgets the request and overwrites its secrets, when that screen never opened or never returned. */
    fun wipe() {
        passphrase?.fill('\u0000')
        guestWifi?.clear()
        exportKind = null
        passphrase = null
        guestWifi = null
        onImage = null
        imageIsQrScan = false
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
    val travelReadiness: TravelReadinessReport? = null,
    // v4.9.14 online manufacturer search
    val askManufacturerSearch: Boolean = false,
    val makerRevision: Int = 0,
    val makerCount: Int = 0,
    // v4.9.17 past-audit isolation. Only an older audit opened from History; the newest one is the normal list.
    val loadedHistoryEntry: ScanHistoryEntry? = null,
    // v4.9.18: the network this device list was recorded on. Null when there is no list, or it is not known.
    val inventoryNetwork: NetworkContextInfo? = null,
    // v4.9.19: goes up whenever another list takes this one's place, so a late result never lands on the wrong one.
    val listRevision: Long = 0L,
    // v4.9.18: the saved audit this device list came from. Null when it did not come from one.
    val inventoryAuditId: String? = null
) {
    val isViewingPastAudit: Boolean get() = loadedHistoryEntry != null

    /** The phone is on a network that is clearly not the one this device list came from. */
    val isListFromAnotherNetwork: Boolean
        get() = network.isWifiConnected && inventoryNetwork != null &&
            com.lanaudit.app.model.IdentityMemory.clearlyDifferent(network, inventoryNetwork)

    /** The normal list is showing and the phone is on its network, so live network details belong with it. */
    val isOnListNetwork: Boolean
        get() = !isViewingPastAudit && network.isWifiConnected && !isListFromAnotherNetwork

    /** Network details that belong with the device list: live while on its network, otherwise the recorded ones. */
    val listNetwork: NetworkContextInfo
        get() = if (isOnListNetwork) network else inventoryNetwork ?: network

    val canSaveBaseline: Boolean get() = devices.isNotEmpty() && isOnListNetwork

    /** The chosen profile, unless the device list came from a different network than its baseline. */
    val activeProfile: NetworkProfile?
        get() = networkProfiles.firstOrNull { it.id == activeProfileId }?.takeUnless { profile ->
            if (inventoryNetwork == null || isViewingPastAudit) {
                com.lanaudit.app.model.IdentityMemory.conflicts(profile, loadedHistoryEntry ?: history.firstOrNull())
            } else {
                com.lanaudit.app.model.IdentityMemory.conflicts(profile, inventoryNetwork, gatewayDevice?.mac)
            }
        }

    /**
     * The saved network the phone is on right now, or null anywhere else. Live details are only ever compared with this
     * one's baseline. On the list's own network the audit decides, because it may know the router's hardware address.
     */
    val connectedProfile: NetworkProfile?
        get() = if (isOnListNetwork && inventoryNetwork != null) {
            activeProfile
        } else {
            networkProfiles.firstOrNull { it.id == activeProfileId }?.takeIf {
                network.isWifiConnected && !com.lanaudit.app.model.IdentityMemory.conflicts(it, network, null)
            }
        }

    val gatewayDevice: DeviceInfo?
        get() = devices.firstOrNull { it.isGateway }

    val selectedDevice: DeviceInfo?
        get() = (secondaryScreen as? SecondaryScreen.DeviceDetail)?.let { detail ->
            if (detail.deviceIp != null) {
                devices.firstOrNull { it.id == detail.deviceId && it.ip == detail.deviceIp }
                    ?: devices.firstOrNull { it.ip == detail.deviceIp && !isOtherMac(detail.deviceId.substringBefore('@'), it.mac) }
            } else {
                devices.firstOrNull { it.id == detail.deviceId }
                    ?: devices.firstOrNull { it.ip == detail.deviceId }
            }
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
    private var surveyJob: Job? = null
    private var onlineCheckJob: Job? = null
    private var speedTestJob: Job? = null
    private var selfTestJob: Job? = null
    private var singleDeviceInspectJob: Job? = null
    private var rtspCheckJob: Job? = null
    private var makerEnqueueJob: Job? = null
    private var backupJob: Job? = null
    @Volatile
    private var deletionInProgress: Boolean = false
    @Volatile
    private var backupCancelledFlag: Boolean = false
    private var locationPermissionGranted = false
    private var manualRouterConfirmationToken: String? = null
    private var initialLockApplied = false

    // Transient export helpers (never persisted)
    var pendingAnalyticsExport: AnalyticsExportRequest? = null
    val pendingPicker = PendingPicker()

    // A cached store can resume synchronously during construction.
    private val makerQueue = com.lanaudit.app.network.MakerSearchQueue()
    private val nearbyMacs = LinkedHashSet<String>()
    private var makerJob: Job? = null

    init {
        viewModelScope.launch {
            persistedStore = repository.loadStore()
            // Personal edition: its owner asked for every MAC to be searched automatically. The public edition asks first.
            if (!com.lanaudit.app.BuildConfig.IS_PUBLIC_EDITION && persistedStore.privacySettings.manufacturerSearch == null) {
                val res = repository.updatePrivacySettings { it.copy(manufacturerSearch = true, masterBlockAllExternalChecks = false) }
                if (res is PersistenceResult.Success) persistedStore = res.data
            }
            persistedStore = closeInterruptedMonitoring(persistedStore)
            val net = networkInfoProvider.getCurrentNetworkInfo()
            val wifi = wifiDiagnosticsProvider.captureLiveMetrics()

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
                showLatestAudit = true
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
            // Every MAC in the inventory is searched, whichever way it got there (audit, router list or restore).
            // When the search turns on (whether via prompt or Settings), queued nearby Wi-Fi MACs are searched too.
            uiState.map { state ->
                Triple(state.initialStoreLoaded, state.privacySettings.manufacturerSearchActive, state.devices.mapNotNull { it.mac })
            }.distinctUntilChanged().collect { (loaded, active, macs) ->
                if (loaded && !deletionInProgress) {
                    if (active && nearbyMacs.isNotEmpty()) {
                        triggerSearchForDevicesAndNearby()
                    } else {
                        searchManufacturers(macs, missingOnly = false)
                    }
                }
            }
        }
        viewModelScope.launch {
            shizukuBridge.lookup.collect { result -> _uiState.update { it.copy(macLookup = result) } }
        }
        viewModelScope.launch {
            // On Android 12+, the Wi-Fi SSID arrives via FLAG_INCLUDE_LOCATION_INFO callback shortly after launch.
            com.lanaudit.app.network.WifiNameMonitor.reading.collect { if (it?.ssid != null) refreshEnvironment() }
        }
        viewModelScope.launch {
            shizukuBridge.state.collect { state ->
                _uiState.update { it.copy(shizukuState = state) }
            }
        }
        viewModelScope.launch {
            NetworkMonitorService.isRunning.collect { running ->
                _uiState.update { state ->
                    val next = state.copy(isMonitoringRunning = running)
                    // An unfinished session counts up to now only while monitoring is running.
                    if (state.initialStoreLoaded && state.isMonitoringRunning != running) recomputeDerivedState(next) else next
                }
            }
        }
    }

    /**
     * Android can end monitoring without warning, and a backup can be made while it runs. Those records are closed
     * on launch and after a restore, so nothing that is not being watched is called ongoing.
     */
    private suspend fun closeInterruptedMonitoring(store: PersistedAuditStore): PersistedAuditStore {
        if (NetworkMonitorService.isRunning.value || !OutageAnalyticsEngine.wasInterrupted(store)) return store
        val boot = NetworkMonitorService.currentBootId(getApplication())
        val res = repository.updateStoreResult { saved ->
            if (NetworkMonitorService.isRunning.value) saved else OutageAnalyticsEngine.closeInterrupted(saved, boot)
        }
        return if (res is PersistenceResult.Success) res.data else store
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

    fun onActivityResumed() {
        _uiState.update { it.copy(appLockState = AppLockStateMachine.onResumed(it.appLockState)) }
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
                    syncFromStore(
                        persistedStore,
                        showLatestAudit = _uiState.value.devices.isEmpty() && res.data.scanHistory.isNotEmpty(),
                        snackbar = res.note ?: "Encrypted persistence restored successfully."
                    )
                }
                is PersistenceResult.Failure -> {
                    persistedStore = repository.storeFlow.value.store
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
        devicesNetwork: NetworkContextInfo? = null,
        lastAuditTs: Long? = null,
        clearLoadedHistory: Boolean = false,
        showLatestAudit: Boolean = false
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
                    devicesNetwork = devicesNetwork,
                    lastAuditTs = lastAuditTs,
                    clearLoadedHistory = clearLoadedHistory,
                    showLatestAudit = showLatestAudit,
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
        com.lanaudit.app.network.WifiNameMonitor.refresh(getApplication(), granted)
        refreshEnvironment()
    }

    private var connectionRefreshJob: Job? = null

    /** One change sends several reports and the addresses come last, so the new details are read once it has settled. */
    fun onConnectionChanged() {
        connectionRefreshJob?.cancel()
        connectionRefreshJob = viewModelScope.launch {
            delay(600)
            refreshEnvironment()
        }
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
        if (deletionInProgress || faultJob?.isActive == true) return
        val opEpoch = repository.currentEpoch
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
                        baseline = _uiState.value.copy(network = net).connectedProfile?.baseline,
                        optionalInternetCheck = internetRes,
                        optionalDnsCheck = dnsRes
                    )
                )
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                _uiState.update { it.copy(isRunningFaultFinder = false) }
                handlePersistResult(
                    repository.addFaultFinderReport(report, expectedEpoch = opEpoch),
                    successMessage = "Diagnosis complete: ${report.classification.displayLabel}",
                    net = net,
                    wifi = wifi
                )
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRunningFaultFinder = false, snackbarMessage = if (deletionInProgress) it.snackbarMessage else "Diagnosis cancelled.") }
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
        if (deletionInProgress || liveWifiJob?.isActive == true) return
        val opEpoch = repository.currentEpoch
        liveWifiJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive && !deletionInProgress && repository.currentEpoch == opEpoch) {
                val metrics = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                if (!isActive || deletionInProgress || repository.currentEpoch != opEpoch) break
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
                        networkProfileId = _uiState.value.activeProfile?.id
                    )
                    repository.appendWifiSample(sample, expectedEpoch = opEpoch).let { res ->
                        if (res is PersistenceResult.Success && !deletionInProgress && repository.currentEpoch == opEpoch) {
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
        if (deletionInProgress || timedWifiJob?.isActive == true) return
        val safeDuration = durationSeconds.coerceIn(15, 300)
        val opEpoch = repository.currentEpoch
        timedWifiJob = viewModelScope.launch {
            _uiState.update { it.copy(wifiSessionActive = true, wifiSessionRemainingSec = safeDuration) }
            try {
                runClockedWifiSession(
                    durationSeconds = safeDuration,
                    sampleIntervalMs = 2_000L
                ) { remainingSec ->
                    if (!isActive || deletionInProgress || repository.currentEpoch != opEpoch) {
                        throw CancellationException()
                    }
                    _uiState.update { it.copy(wifiSessionRemainingSec = remainingSec) }
                    val metrics = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                    if (!isActive || deletionInProgress || repository.currentEpoch != opEpoch) {
                        throw CancellationException()
                    }
                    metrics.rssiDbm?.let { rssi ->
                        val sample = WifiSamplePoint(
                            timestampEpochMs = System.currentTimeMillis(),
                            rssiDbm = rssi,
                            linkSpeedMbps = metrics.linkSpeedMbps,
                            frequencyMhz = metrics.frequencyMhz,
                            channel = metrics.channel,
                            bssid = metrics.bssid,
                            networkProfileId = _uiState.value.activeProfile?.id
                        )
                        repository.appendWifiSample(sample, expectedEpoch = opEpoch).let { res ->
                            if (res is PersistenceResult.Success && !deletionInProgress && repository.currentEpoch == opEpoch) {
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
                }
                _uiState.update { it.copy(wifiSessionActive = false, wifiSessionRemainingSec = 0, snackbarMessage = "Wi-Fi diagnostic session finished.") }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(wifiSessionActive = false, wifiSessionRemainingSec = 0, snackbarMessage = if (deletionInProgress) it.snackbarMessage else "Wi-Fi diagnostic session stopped.") }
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
            handlePersistResult(repository.updateBroadbandAccount(transform = transform), "Broadband tracker updated.")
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
        if (deletionInProgress || _uiState.value.isRunningSpeedTest) return
        val opEpoch = repository.currentEpoch
        speedTestJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningSpeedTest = true) }
            try {
                val res = OptionalOnlineDiagnostics.measureOptionalDownloadSpeed(
                    masterBlockAllExternalChecks = priv.masterBlockAllExternalChecks,
                    onlineDiagnosticsEnabled = priv.onlineDiagnosticsEnabled,
                    isWifiConnected = _uiState.value.network.isWifiConnected,
                    allowMeteredCellular = allowMeteredCellular
                )
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                _uiState.update { it.copy(isRunningSpeedTest = false) }
                if (res.isSuccess) {
                    val mbps = res.getOrThrow()
                    val connType = if (_uiState.value.network.isWifiConnected) "Wi-Fi" else "Mobile Data"
                    val sample = BroadbandSpeedSample(
                        id = UUID.randomUUID().toString(),
                        recordedAtEpochMs = System.currentTimeMillis(),
                        downloadMbps = mbps,
                        uploadMbps = 0.0,
                        latencyMs = _uiState.value.latestLatency?.avgMs,
                        sourceNote = "Optional external 2 MB probe (speed.cloudflare.com)",
                        connectionType = connType
                    )
                    handlePersistResult(
                        repository.updateBroadbandAccount(expectedEpoch = opEpoch) { acc ->
                            acc.copy(speedSamples = (listOf(sample) + acc.speedSamples).take(200))
                        },
                        "Recorded optional download probe: $mbps Mbps ($connType)."
                    )
                } else {
                    showMessage(res.exceptionOrNull()?.message ?: "Optional speed probe failed.")
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRunningSpeedTest = false) }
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
        if (deletionInProgress || _uiState.value.isRunningSelfTest) return
        val opEpoch = repository.currentEpoch
        selfTestJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningSelfTest = true) }
            try {
                val report = AppSelfTestRunner.runAll(getApplication<Application>().cacheDir)
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                _uiState.update {
                    it.copy(
                        isRunningSelfTest = false,
                        selfTestReport = report,
                        snackbarMessage = if (report.allPassed) "All ${report.results.size} self-tests passed." else "Self-test completed with failures — inspect details."
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRunningSelfTest = false) }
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
            var res = repository.commitBoundBackupRestore(preview, mode)
            if (res is PersistenceResult.Success) res = res.copy(data = closeInterruptedMonitoring(res.data))
            _uiState.update { it.copy(pendingBackupPreview = null) }
            val modeLabel = if (mode == RestoreMode.FULL_REPLACE) "Full restore" else "Safe merge restore"
            handlePersistResult(
                result = res,
                successMessage = "$modeLabel completed (${preview.profileCount} profiles, ${preview.auditCount} audits, ${preview.assetCount} assets, ${preview.attachmentsInArchiveCount} attachments).",
                showLatestAudit = true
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
        if (deletionInProgress || activeScanJob?.isActive == true) return
        val scanEpoch = repository.currentEpoch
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
                    existingImported = _uiState.value.liveDevicesForImport(),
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
                // Without a gateway MAC, only fallbackProfile checks the Wi-Fi name, so it must decide.
                val activeProfile = (if (scope != null) com.lanaudit.app.model.IdentityMemory.matchingProfile(
                    scope = scope,
                    profiles = persistedStore.networkProfiles,
                    active = persistedStore.activeProfileId,
                    gatewayIp = result.network.gatewayIp,
                    subnetCidr = result.network.subnetCidr
                ) else null) ?: com.lanaudit.app.model.IdentityMemory.fallbackProfile(
                    net = result.network,
                    gatewayMac = gwDevice?.mac,
                    profiles = persistedStore.networkProfiles,
                    active = persistedStore.activeProfileId
                )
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
                        val hw = com.lanaudit.app.model.InventoryNames.reportedHardware(it.ssdpInfo)
                        listOfNotNull(hw ?: it.vendor, it.ip).distinct().joinToString(" • ")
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
                    privateDnsMode = result.network.privateDnsMode,
                    devices = result.devices
                )

                val previousScore = com.lanaudit.app.model.IdentityMemory.previousScore(scope, persistedStore.scanHistory)

                val detectedSharedMacs = com.lanaudit.app.model.IdentityMemory.detectSharedMacs(
                    result.devices.map { it.ip to it.mac }
                )
                val persistRes = repository.updateStoreResult(expectedEpoch = scanEpoch) { store ->
                    val nextSharedMacs = com.lanaudit.app.model.IdentityMemory.allSharedMacs(
                        store.sharedMacs,
                        store.devicePrefs,
                        detectedSharedMacs
                    )
                    val map = com.lanaudit.app.model.IdentityMemory.migrateSharedMacPrefs(
                        store.devicePrefs,
                        nextSharedMacs
                    ).toMutableMap()
                    for (d in result.devices) {
                        // MAC-first persistence (MAC+IP when shared): remember any device with a valid MAC ID
                        if (com.lanaudit.app.model.IdentityMemory.mac(d.mac) == null) continue
                        val key = com.lanaudit.app.model.IdentityMemory.key(d, nextSharedMacs)
                        val prev = com.lanaudit.app.model.IdentityMemory.lookupPrefs(d, map, nextSharedMacs) ?: DeviceUserPrefs()
                        map[key] = prev.copy(
                            firstSeenEpochMs = prev.firstSeenEpochMs ?: now,
                            lastSeenEpochMs = now,
                            ipHistory = com.lanaudit.app.model.IdentityMemory.recordIp(prev.ipHistory, d.ip),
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
                        activeProfileId = activeProfile?.id ?: store.activeProfileId,
                        devicePrefs = map,
                        sharedMacs = nextSharedMacs,
                        scanHistory = (listOf(historyEntry) + store.scanHistory).take(100),
                        timelineEvents = (events + store.timelineEvents).take(500),
                        notificationEvents = (notifItems + store.notificationEvents).take(400)
                    )
                }
                if (deletionInProgress || repository.currentEpoch != scanEpoch) return@launch

                val wifiMetrics = wifiDiagnosticsProvider.captureLiveMetrics()
                val msg = buildString {
                    append("Audit complete: ${result.devices.size} devices observed.")
                    comparison?.let {
                        append(" Since baseline: ${it.newlyObserved.size} new, ${it.notCurrentlyVisible.size} not seen, ${it.ambiguousMatches.size} to confirm.")
                    }
                    if (result.devices.any { !it.isLocalDevice && com.lanaudit.app.model.IdentityMemory.mac(it.mac) == null }) {
                        append(" Enable Shizuku or import router list for MAC-based device memory.")
                    }
                    if (result.network.prefixLength < 24) {
                        append(" This is a /${result.network.prefixLength} network. Only the 254 addresses nearest this phone were swept.")
                    }
                }
                if (!handlePersistResult(
                        persistRes, msg, result.devices, result.network, wifiMetrics,
                        devicesNetwork = result.network, lastAuditTs = now, clearLoadedHistory = true
                    )
                ) {
                    _uiState.update { state ->
                        recomputeDerivedState(
                            state.copy(
                                network = result.network,
                                wifiLiveMetrics = wifiMetrics,
                                devices = result.devices,
                                loadedHistoryEntry = null,
                                inventoryNetwork = result.network,
                                inventoryAuditId = null,
                                listRevision = state.listRevision + 1,
                                manualBaselineResolutions = emptyMap(),
                                scanProgress = ScanProgress(isScanning = false, fraction = 1f)
                            )
                        )
                    }
                }
                // Always retry any leftover queued prefixes after an audit, even if the device list did not change.
                searchManufacturers(result.devices.mapNotNull { it.mac }, missingOnly = false)
            } catch (_: CancellationException) {
                _uiState.update { it.copy(scanProgress = ScanProgress(isScanning = false), snackbarMessage = if (deletionInProgress) it.snackbarMessage else "Audit cancelled.") }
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
        if (_uiState.value.isViewingPastAudit) {
            showMessage("Run a live network audit before saving a trusted baseline (a past audit is currently loaded).")
            return
        }
        val devices = _uiState.value.devices
        if (devices.isEmpty()) {
            showMessage("Complete a network audit before saving a trusted baseline.")
            return
        }
        _uiState.value.baselineNetworkProblem()?.let { problem ->
            showMessage(problem)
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
    fun openDeviceDetail(device: DeviceInfo) = _uiState.update { it.copy(secondaryScreen = SecondaryScreen.DeviceDetail(device.id, device.ip)) }
    fun closeSecondaryScreen() = _uiState.update { it.copy(secondaryScreen = null) }
    fun setShowImportDialog(show: Boolean) = _uiState.update { it.copy(showImportDialog = show) }
    fun clearSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun showMessage(message: String) = _uiState.update { it.copy(snackbarMessage = message) }

    private fun currentSharedMacs(): Set<String> = com.lanaudit.app.model.IdentityMemory.allSharedMacs(
        persistedStore.sharedMacs,
        persistedStore.devicePrefs,
        com.lanaudit.app.model.IdentityMemory.detectSharedMacs(_uiState.value.devices.map { it.ip to it.mac })
    )

    /**
     * Saves an edit on top of everything already known about [device]. The address is noted when none is on record, so
     * the details stay with this device if its MAC is ever found on another one too.
     */
    private suspend fun saveDeviceDetails(
        device: DeviceInfo,
        edit: (DeviceUserPrefs) -> DeviceUserPrefs
    ): PersistenceResult<PersistedAuditStore> {
        val key = com.lanaudit.app.model.IdentityMemory.key(device, currentSharedMacs())
        val isCurrent = !_uiState.value.isViewingPastAudit && com.lanaudit.app.model.IdentityMemory.mac(device.mac) != null
        return repository.updateDevicePrefs(key, device = device) { saved ->
            edit(saved).let { if (isCurrent && it.ipHistory.isEmpty()) it.copy(ipHistory = listOf(device.ip)) else it }
        }
    }

    fun toggleFavorite(device: DeviceInfo) {
        viewModelScope.launch {
            if (handlePersistResult(saveDeviceDetails(device) { it.copy(isFavorite = !device.isFavorite) })) {
                reapplyPrefsAndSync()
            }
        }
    }

    fun updateDeviceTrust(device: DeviceInfo, trust: TrustClassification) {
        viewModelScope.launch {
            val key = com.lanaudit.app.model.IdentityMemory.key(device, currentSharedMacs())
            if (handlePersistResult(saveDeviceDetails(device) { it.copy(trust = trust) }, "Marked as ${trust.displayLabel}.")) {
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
            if (handlePersistResult(saveDeviceDetails(device) { it.copy(categoryOverride = category) }, "Device category saved.")) {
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
            val res = saveDeviceDetails(device) { prefs ->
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
            val identity = RouterIdentityMatcher.buildCurrentIdentity(state.listNetwork, state.gatewayDevice?.mac)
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
            val identity = RouterIdentityMatcher.buildCurrentIdentity(state.listNetwork, state.gatewayDevice?.mac) ?: return@launch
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
            val res = saveDeviceDetails(device) { prefs ->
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
            val key = com.lanaudit.app.model.IdentityMemory.key(device, currentSharedMacs())
            if (handlePersistResult(repository.deleteDeviceHistory(key), "Saved history deleted for ${device.ip}.")) {
                reapplyPrefsAndSync()
            }
        }
    }

    fun deepInspectSelectedDevice() {
        val target = _uiState.value.selectedDevice ?: return
        if (deletionInProgress || _uiState.value.isInspectingSingleDevice) return
        _uiState.update { it.copy(network = networkInfoProvider.getCurrentNetworkInfo()) }
        if (_uiState.value.isAwayFromList()) {
            showMessage(if (_uiState.value.isViewingPastAudit) PAST_AUDIT_CHECK else AWAY_FROM_LIST)
            return
        }
        val opEpoch = repository.currentEpoch
        val listRevision = _uiState.value.listRevision
        singleDeviceInspectJob = viewModelScope.launch {
            _uiState.update { it.copy(isInspectingSingleDevice = true) }
            try {
                val updated = runCatching {
                    scannerEngine.deepInspectDevice(target, _uiState.value.listNetwork, persistedStore)
                }.getOrNull()
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                if (updated != null) {
                    val shown = applyCheck(target, listRevision) {
                        it.copy(openPorts = updated.openPorts, deepProbed = true, rtspProbe = updated.rtspProbe, onvifDetected = updated.onvifDetected)
                    }
                    _uiState.update {
                        it.copy(
                            isInspectingSingleDevice = false,
                            snackbarMessage = if (shown) "Deep probe complete (${updated.openPorts.size} open ports)." else LIST_CHANGED
                        )
                    }
                } else {
                    _uiState.update { it.copy(isInspectingSingleDevice = false, snackbarMessage = "Could not inspect ${target.ip}.") }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isInspectingSingleDevice = false) }
            }
        }
    }

    fun checkRtspForSelectedDevice(port: Int) {
        val target = _uiState.value.selectedDevice ?: return
        if (deletionInProgress || _uiState.value.isCheckingRtsp) return
        _uiState.update { it.copy(network = networkInfoProvider.getCurrentNetworkInfo()) }
        if (_uiState.value.isAwayFromList()) {
            showMessage(if (_uiState.value.isViewingPastAudit) PAST_AUDIT_CHECK else AWAY_FROM_LIST)
            return
        }
        val opEpoch = repository.currentEpoch
        val listRevision = _uiState.value.listRevision
        rtspCheckJob = viewModelScope.launch {
            _uiState.update { it.copy(isCheckingRtsp = true) }
            try {
                val updated = runCatching {
                    scannerEngine.runRtspCheck(target, port, _uiState.value.listNetwork, persistedStore)
                }.getOrNull()
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                if (updated != null) {
                    val shown = applyCheck(target, listRevision) { it.copy(rtspProbe = updated.rtspProbe) }
                    _uiState.update {
                        it.copy(
                            isCheckingRtsp = false,
                            snackbarMessage = if (shown) updated.rtspProbe?.summary ?: "RTSP check complete." else LIST_CHANGED
                        )
                    }
                } else {
                    _uiState.update { it.copy(isCheckingRtsp = false, snackbarMessage = "RTSP check failed for ${target.ip}:$port") }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isCheckingRtsp = false) }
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
        // An import always goes into the normal list, never into an older audit that happens to be open.
        if (_uiState.value.isViewingPastAudit) syncFromStore(persistedStore, net = currentNet, showLatestAudit = true)
        val before = _uiState.value.copy(network = currentNet)
        val ips = parsed.map { it.ip }
        val existing = before.liveDevicesForImport(ips)
        val startsNewList = existing.isEmpty() && before.devices.isNotEmpty()
        val importedNetwork = if (existing.isEmpty()) networkOfImport(currentNet, ips) else before.listNetwork
        val merged = scannerEngine.mergeImportedClients(
            existingDevices = existing,
            importedRecords = parsed,
            network = importedNetwork,
            store = persistedStore
        )
        val newlyShared = com.lanaudit.app.model.IdentityMemory.detectSharedMacs(merged.map { it.ip to it.mac })
        if (newlyShared.any { it !in persistedStore.sharedMacs }) {
            viewModelScope.launch {
                repository.updateStoreResult { store ->
                    val nextShared = com.lanaudit.app.model.IdentityMemory.allSharedMacs(store.sharedMacs, store.devicePrefs, newlyShared)
                    store.copy(
                        sharedMacs = nextShared,
                        devicePrefs = com.lanaudit.app.model.IdentityMemory.migrateSharedMacPrefs(store.devicePrefs, nextShared)
                    )
                }.let { if (it is PersistenceResult.Success) persistedStore = it.data }
            }
        }
        _uiState.update { state ->
            recomputeDerivedState(
                state.copy(
                    network = currentNet,
                    devices = merged,
                    loadedHistoryEntry = null,
                    inventoryNetwork = if (existing.isEmpty()) importedNetwork else state.inventoryNetwork ?: importedNetwork,
                    inventoryAuditId = if (existing.isEmpty()) null else state.inventoryAuditId,
                    listRevision = if (existing.isEmpty()) state.listRevision + 1 else state.listRevision,
                    manualBaselineResolutions = if (startsNewList) emptyMap() else state.manualBaselineResolutions,
                    showImportDialog = false,
                    snackbarMessage = "Imported ${parsed.size} client entries from router list." +
                        (if (startsNewList) " Your last audit was on a different network, so this is a new device list." else "") +
                        importWarnings(parsed, before)
                )
            )
        }
        searchManufacturers(merged.mapNotNull { it.mac }, missingOnly = false)
    }

    fun runGatewayLatencyDiagnostic() {
        if (deletionInProgress || latencyJob?.isActive == true) return
        val gw = _uiState.value.network.gatewayIp
        if (gw.isNullOrBlank()) {
            showMessage("No active local gateway detected.")
            return
        }
        val opEpoch = repository.currentEpoch
        latencyJob = viewModelScope.launch {
            _uiState.update { it.copy(isMeasuringLatency = true, latencyProgressText = "Probing $gw (0/8)...") }
            try {
                val result = wifiDiagnosticsProvider.measureGatewayLatency(gw, probeCount = 8) { idx, total, rtt ->
                    val rttStr = rtt?.let { "%.1f ms".format(it) } ?: "no response"
                    _uiState.update { it.copy(latencyProgressText = "Probe $idx/$total: $rttStr") }
                }
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                handlePersistResult(repository.addLatencyResult(result, expectedEpoch = opEpoch))
                _uiState.update { it.copy(isMeasuringLatency = false, latencyProgressText = "", latestLatency = result) }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isMeasuringLatency = false, latencyProgressText = "", snackbarMessage = if (deletionInProgress) it.snackbarMessage else "Gateway latency test cancelled.") }
            }
        }
    }

    fun cancelGatewayLatencyDiagnostic() {
        latencyJob?.cancel()
        latencyJob = null
    }

    fun recordRoomSignalSample(surveyName: String, roomName: String) {
        if (deletionInProgress || _uiState.value.isRecordingSurvey) return
        val cleanRoom = roomName.trim()
        if (cleanRoom.isEmpty()) {
            showMessage("Enter a room or area name first.")
            return
        }
        val opEpoch = repository.currentEpoch
        surveyJob = viewModelScope.launch {
            _uiState.update { it.copy(isRecordingSurvey = true) }
            try {
                val samples = mutableListOf<Int>()
                var lastMetrics = wifiDiagnosticsProvider.captureLiveMetrics()
                repeat(5) {
                    if (!isActive || deletionInProgress || repository.currentEpoch != opEpoch) throw CancellationException()
                    val m = withContext(Dispatchers.IO) { wifiDiagnosticsProvider.captureLiveMetrics() }
                    lastMetrics = m
                    m.rssiDbm?.let { samples.add(it) }
                    delay(400L)
                }
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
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
                handlePersistResult(repository.addSignalSurvey(entry, expectedEpoch = opEpoch), "Recorded $cleanRoom: ${entry.avgRssiDbm} dBm.")
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRecordingSurvey = false) }
            }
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
        if (deletionInProgress || _uiState.value.isRunningOnlineCheck) return
        val opEpoch = repository.currentEpoch
        onlineCheckJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningOnlineCheck = true) }
            try {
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
                if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
                _uiState.update { it.copy(isRunningOnlineCheck = false, onlineDiagnosticResult = result) }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(isRunningOnlineCheck = false) }
            }
        }
    }

    fun loadHistorySnapshot(entry: ScanHistoryEntry) {
        // The newest audit is the normal device list, so opening it is also the way back from an older one.
        if (entry.id == persistedStore.scanHistory.firstOrNull()?.id) {
            syncFromStore(persistedStore, showLatestAudit = true, snackbar = "Showing your latest audit (${entry.deviceCount} devices).")
            closeSecondaryScreen()
            return
        }
        val auditNet = entry.toAuditNetworkContext()
        val shared = com.lanaudit.app.model.IdentityMemory.allSharedMacs(
            persistedStore.sharedMacs,
            persistedStore.devicePrefs,
            com.lanaudit.app.model.IdentityMemory.detectSharedMacs(entry.devices.map { it.ip to it.mac })
        )
        val enriched = entry.devices.map { d ->
            val withId = if (com.lanaudit.app.model.IdentityMemory.mac(d.mac)?.let { it in shared } == true) {
                d.copy(id = DeviceClassifier.stableDeviceKey(d.ip, d.mac, shared))
            } else d
            val prefs = com.lanaudit.app.model.IdentityMemory.lookupPrefs(withId, persistedStore.devicePrefs, shared)
            if (prefs != null) DeviceClassifier.classifyAndEnrich(withId, prefs, auditNet) else withId
        }
        _uiState.update { state ->
            recomputeDerivedState(
                state.copy(
                    devices = DeviceClassifier.sortDevices(enriched, state.sortOption),
                    loadedHistoryEntry = entry,
                    inventoryNetwork = auditNet,
                    inventoryAuditId = entry.id,
                    listRevision = state.listRevision + 1,
                    secondaryScreen = null,
                    lastCompletedAuditEpochMs = entry.timestampEpochMs,
                    snackbarMessage = "Loaded past audit (${entry.deviceCount} devices). Exports use this audit; baseline saving is paused until a live audit runs."
                )
            )
        }
    }

    fun deleteHistoryEntry(id: String) {
        viewModelScope.launch {
            val clearLoaded = _uiState.value.loadedHistoryEntry?.id == id
            handlePersistResult(
                repository.deleteHistoryEntry(id),
                successMessage = "Audit deleted.",
                clearLoadedHistory = clearLoaded
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            handlePersistResult(
                repository.clearHistory(),
                successMessage = "Audit history cleared.",
                clearLoadedHistory = true
            )
        }
    }

    /** Wi-Fi access points from the Wi-Fi Lab list. Only makers missing from the built-in list are searched. */
    fun searchNearbyManufacturers(macs: List<String>) {
        if (deletionInProgress) return
        nearbyMacs += macs
        while (nearbyMacs.size > 300) nearbyMacs.remove(nearbyMacs.first())
        searchManufacturers(macs, missingOnly = true)
    }

    /** Looks up every new prefix once (missing built-in makers first). Leftover queue items retry on the next audit. */
    private fun searchManufacturers(macs: List<String>, missingOnly: Boolean = false) {
        if (deletionInProgress) return
        val opEpoch = repository.currentEpoch
        makerEnqueueJob?.cancel()
        makerEnqueueJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val cache = persistedStore.manufacturerCache
            val needsCheck = withContext(Dispatchers.Default) {
                makerQueue.hasDue(macs, cache, now, missingOnly = missingOnly)
            }
            if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
            if (!needsCheck && !makerQueue.hasPending()) return@launch
            val privacy = persistedStore.privacySettings
            if (privacy.manufacturerSearch == null) {
                if (needsCheck) _uiState.update { it.copy(askManufacturerSearch = true) }
                return@launch
            }
            if (!privacy.manufacturerSearchActive) return@launch
            withContext(Dispatchers.Default) {
                // Ensure offline OUI table is loaded before enqueueing on Main.
                com.lanaudit.app.data.OuiDatabase.prewarm()
            }
            if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
            makerQueue.enqueue(macs, persistedStore.manufacturerCache, System.currentTimeMillis(), missingOnly = missingOnly)
            if (makerQueue.hasPending() && makerJob?.isActive != true) {
                makerJob = viewModelScope.launch { drainMakerQueue(opEpoch) }
            }
        }
    }

    private suspend fun drainMakerQueue(opEpoch: Long) {
        val answers = makerQueue.drain(
            cache = persistedStore.manufacturerCache,
            isAllowed = { !deletionInProgress && repository.currentEpoch == opEpoch && persistedStore.privacySettings.manufacturerSearchActive }
        )
        if (answers.isEmpty() || deletionInProgress || repository.currentEpoch != opEpoch) return
        val res = repository.updateStoreResult(expectedEpoch = opEpoch) { store ->
            val merged = store.manufacturerCache + answers
            store.copy(
                manufacturerCache = if (merged.size <= com.lanaudit.app.network.MakerSearch.MAX_CACHE) merged else
                    merged.entries.sortedByDescending { it.value.checkedAtEpochMs }
                        .take(com.lanaudit.app.network.MakerSearch.MAX_CACHE).associate { it.key to it.value }
            )
        }
        if (deletionInProgress || repository.currentEpoch != opEpoch) return
        if (res is PersistenceResult.Success) {
            persistedStore = res.data
            com.lanaudit.app.data.OuiDatabase.online = persistedStore.manufacturerCache
            _uiState.update { state ->
                recomputeDerivedState(
                    state.copy(
                        devices = state.devices.map(com.lanaudit.app.model.DeviceNames::refresh),
                        makerRevision = state.makerRevision + 1,
                        makerCount = com.lanaudit.app.data.OuiDatabase.online.size
                    )
                )
            }
        }
    }

    private fun triggerSearchForDevicesAndNearby() {
        if (deletionInProgress) return
        val opEpoch = repository.currentEpoch
        val deviceMacs = _uiState.value.devices.mapNotNull { it.mac }
        val nearby = nearbyMacs.toList()
        makerEnqueueJob?.cancel()
        makerEnqueueJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val cache = persistedStore.manufacturerCache
            val needsCheck = withContext(Dispatchers.Default) {
                com.lanaudit.app.data.OuiDatabase.prewarm()
                makerQueue.hasDue(deviceMacs, cache, now, missingOnly = false) ||
                    makerQueue.hasDue(nearby, cache, now, missingOnly = true)
            }
            if (deletionInProgress || repository.currentEpoch != opEpoch) return@launch
            if (!needsCheck && !makerQueue.hasPending()) return@launch
            if (!persistedStore.privacySettings.manufacturerSearchActive) return@launch
            val enqueueNow = System.currentTimeMillis()
            val latestCache = persistedStore.manufacturerCache
            makerQueue.enqueue(deviceMacs, latestCache, enqueueNow, missingOnly = false)
            makerQueue.enqueue(nearby, latestCache, enqueueNow, missingOnly = true)
            if (makerQueue.hasPending() && makerJob?.isActive != true) {
                makerJob = viewModelScope.launch { drainMakerQueue(opEpoch) }
            }
        }
    }

    /** One choice, remembered. Turning it on also lifts the master block and searches devices plus nearby Wi-Fi. */
    fun setManufacturerSearch(enabled: Boolean) {
        _uiState.update { it.copy(askManufacturerSearch = false) }
        viewModelScope.launch {
            val res = repository.updatePrivacySettings {
                it.copy(
                    manufacturerSearch = enabled,
                    masterBlockAllExternalChecks = if (enabled) false else it.masterBlockAllExternalChecks
                )
            }
            if (handlePersistResult(res) && enabled) triggerSearchForDevicesAndNearby()
        }
    }

    fun updatePrivacySettings(transform: (AppPrivacySettings) -> AppPrivacySettings) {
        viewModelScope.launch {
            val wasSearchActive = persistedStore.privacySettings.manufacturerSearchActive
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
                if (!wasSearchActive && p.manufacturerSearchActive) {
                    triggerSearchForDevicesAndNearby()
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
        if (deletionInProgress) return
        viewModelScope.launch {
            deletionInProgress = true
            try {
                backupCancelledFlag = true
                // Stop and wait for ALL active scans, Wi-Fi logging, diagnostics, and manufacturer searches BEFORE wiping!
                val activeJobs = listOf(
                    activeScanJob,
                    liveWifiJob,
                    timedWifiJob,
                    latencyJob,
                    faultJob,
                    surveyJob,
                    onlineCheckJob,
                    speedTestJob,
                    selfTestJob,
                    singleDeviceInspectJob,
                    rtspCheckJob,
                    makerEnqueueJob,
                    makerJob,
                    backupJob
                )
                activeScanJob = null
                liveWifiJob = null
                timedWifiJob = null
                latencyJob = null
                faultJob = null
                surveyJob = null
                onlineCheckJob = null
                speedTestJob = null
                selfTestJob = null
                singleDeviceInspectJob = null
                rtspCheckJob = null
                makerEnqueueJob = null
                makerJob = null
                backupJob = null

                // C4 FIX: Drain & invalidate any active monitoring session before stopping & deleting!
                repository.invalidateAndDrainMonitoring()
                NetworkMonitorService.stop(getApplication())

                stopJobsAndClearInMemory(activeJobs) {
                    makerQueue.clear()
                    nearbyMacs.clear()
                    com.lanaudit.app.data.OuiDatabase.online = emptyMap()
                    manualRouterConfirmationToken = null
                    pendingAnalyticsExport = null
                }

                val prev = _uiState.value.pendingBackupPreview
                if (prev != null) repository.discardPendingBackupPreview(prev)
                val res = repository.deleteAllApplicationData()
                val net = networkInfoProvider.getCurrentNetworkInfo()
                val wifi = wifiDiagnosticsProvider.captureLiveMetrics()

                if (res is PersistenceResult.Failure && res.previousDataPreserved) {
                    // Wipe aborted before destructive work (e.g. marker write failure); preserve visible data and show error.
                    persistedStore = repository.storeFlow.value.store
                    syncFromStore(persistedStore, net = net, wifi = wifi, snackbar = res.message)
                } else {
                    // Clear all transient/in-memory diagnostic & UI state cleanly before syncing the wiped store.
                    _uiState.update { state ->
                        state.copy(
                            scanProgress = ScanProgress(),
                            devices = emptyList(),
                            loadedHistoryEntry = null,
                            inventoryNetwork = null,
                            inventoryAuditId = null,
                            listRevision = state.listRevision + 1,
                            lastCompletedAuditEpochMs = null,
                            manualBaselineResolutions = emptyMap(),
                            liveRssiSamples = emptyList(),
                            isMeasuringLatency = false,
                            latencyProgressText = "",
                            latestLatency = null,
                            isRecordingSurvey = false,
                            onlineDiagnosticResult = null,
                            isRunningOnlineCheck = false,
                            isRunningFaultFinder = false,
                            isRunningSpeedTest = false,
                            isRunningSelfTest = false,
                            selfTestReport = null,
                            isInspectingSingleDevice = false,
                            isCheckingRtsp = false,
                            wifiSessionActive = false,
                            wifiSessionRemainingSec = 0,
                            secondaryScreen = null,
                            pendingBackupPreview = null,
                            askManufacturerSearch = false,
                            makerRevision = state.makerRevision + 1,
                            makerCount = 0
                        )
                    }

                    // After a failed delete the store is empty too, so the old copy held here must not be shown or saved again.
                    if (res is PersistenceResult.Failure) {
                        persistedStore = repository.storeFlow.value.store
                        syncFromStore(persistedStore, net = net, wifi = wifi, devicesOverride = emptyList(), clearLoadedHistory = true, snackbar = res.message)
                    } else handlePersistResult(
                        result = res,
                        successMessage = "All local LAN Audit data & attachments deleted and keystore key reset.",
                        devicesOverride = emptyList(),
                        net = net,
                        wifi = wifi,
                        lastAuditTs = null,
                        clearLoadedHistory = true
                    )
                }
            } finally {
                deletionInProgress = false
            }
        }
    }

    fun buildRedactionPreview(): RedactedReportModel {
        val ctx = PastAuditExportResolver.resolve(_uiState.value)
        return RedactionEngine.buildRedactedModel(
            network = ctx.network,
            devices = ctx.devices,
            assessment = ctx.assessment,
            comparison = ctx.comparison,
            wifiMetrics = ctx.wifiMetrics,
            surveys = ctx.surveys,
            generatedAtEpochMs = ctx.generatedAtEpochMs
        )
    }

    fun buildSummaryReport(historyEntry: ScanHistoryEntry? = null): String {
        val ctx = PastAuditExportResolver.resolve(_uiState.value, historyEntry)
        return ExportFormatter.toSummaryReport(
            network = ctx.network,
            devices = ctx.devices,
            assessment = ctx.assessment,
            generatedAtEpochMs = ctx.generatedAtEpochMs
        )
    }

    /** Safe to share publicly: built strictly from the allow-listed redaction model. */
    fun buildRedactedSummary(historyEntry: ScanHistoryEntry? = null): String {
        val ctx = PastAuditExportResolver.resolve(_uiState.value, historyEntry)
        return ExportFormatter.toRedactedSummary(
            RedactionEngine.buildRedactedModel(
                network = ctx.network,
                devices = ctx.devices,
                assessment = ctx.assessment,
                comparison = ctx.comparison,
                wifiMetrics = ctx.wifiMetrics,
                surveys = ctx.surveys,
                generatedAtEpochMs = ctx.generatedAtEpochMs
            )
        )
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
            val auditCtx = PastAuditExportResolver.resolve(state)
            when (kind) {
                ExportKind.PDF_FULL, ExportKind.PDF_REDACTED -> {
                    PdfReportGenerator.writePdfReport(
                        outputStream = outputStream,
                        network = auditCtx.network,
                        devices = auditCtx.devices,
                        assessment = auditCtx.assessment,
                        comparison = auditCtx.comparison,
                        wifiMetrics = auditCtx.wifiMetrics,
                        surveys = auditCtx.surveys,
                        redacted = kind.redacted,
                        generatedAtEpochMs = auditCtx.generatedAtEpochMs
                    )
                }
                ExportKind.CSV_FULL -> {
                    outputStream.write(ExportFormatter.toCsv(auditCtx.devices).toByteArray(Charsets.UTF_8))
                }
                ExportKind.CSV_REDACTED -> {
                    outputStream.write(
                        ExportFormatter.toRedactedCsv(
                            auditCtx.network,
                            auditCtx.devices,
                            auditCtx.assessment,
                            auditCtx.comparison
                        ).toByteArray(Charsets.UTF_8)
                    )
                }
                ExportKind.JSON_FULL, ExportKind.JSON_REDACTED -> {
                    val jsonStr = ExportFormatter.toJsonExport(
                        network = auditCtx.network,
                        devices = auditCtx.devices,
                        assessment = auditCtx.assessment,
                        comparison = auditCtx.comparison,
                        wifiMetrics = auditCtx.wifiMetrics,
                        surveys = auditCtx.surveys,
                        redacted = kind.redacted,
                        generatedAtEpochMs = auditCtx.generatedAtEpochMs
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
        var res = repository.restoreFromEncryptedBackupBytes(bytes, passphrase)
        if (res is PersistenceResult.Success) res = res.copy(data = closeInterruptedMonitoring(res.data))
        handlePersistResult(
            result = res,
            successMessage = "Encrypted backup validated and restored.",
            showLatestAudit = true
        )
        return res
    }

    private fun reapplyPrefsAndSync(snackbar: String? = null) {
        val state = _uiState.value
        val net = state.listNetwork
        val shared = currentSharedMacs()
        val refreshed = state.devices.map { d ->
            val prefs = com.lanaudit.app.model.IdentityMemory.lookupPrefs(d, persistedStore.devicePrefs, shared)
                ?: DeviceUserPrefs()
            DeviceClassifier.classifyAndEnrich(d, prefs, net)
        }
        syncFromStore(persistedStore, devicesOverride = refreshed, snackbar = snackbar)
    }

    /** Adds a finished check to the device it was started on. False when that device or its list has gone since. */
    private fun applyCheck(target: DeviceInfo, listRevision: Long, result: (DeviceInfo) -> DeviceInfo): Boolean {
        val shared = currentSharedMacs()
        var applied = false
        _uiState.update { state ->
            val row = state.rowForCheck(target, listRevision)
            applied = row != null
            if (row == null) return@update state
            val prefs = com.lanaudit.app.model.IdentityMemory.lookupPrefs(row, persistedStore.devicePrefs, shared) ?: DeviceUserPrefs()
            val checked = DeviceClassifier.classifyAndEnrich(
                result(row).copy(lastSeenEpochMs = maxOf(row.lastSeenEpochMs, System.currentTimeMillis())), prefs, state.listNetwork
            )
            recomputeDerivedState(
                state.copy(devices = DeviceClassifier.sortDevices(state.devices.map { if (it === row) checked else it }, state.sortOption))
            )
        }
        return applied
    }

    private fun syncFromStore(
        store: PersistedAuditStore,
        net: NetworkContextInfo? = null,
        wifi: WifiLiveMetrics? = null,
        devicesOverride: List<DeviceInfo>? = null,
        devicesNetwork: NetworkContextInfo? = null,
        lastAuditTs: Long? = null,
        clearLoadedHistory: Boolean = false,
        showLatestAudit: Boolean = false,
        snackbar: String? = null
    ) {
        com.lanaudit.app.data.OuiDatabase.online = store.manufacturerCache
        _uiState.update { prev ->
            val list = nextInventory(
                previous = prev,
                history = store.scanHistory,
                replacement = devicesOverride,
                replacementNetwork = devicesNetwork,
                closeOpenedAudit = clearLoadedHistory,
                showLatestAudit = showLatestAudit
            )
            val shared = com.lanaudit.app.model.IdentityMemory.allSharedMacs(
                store.sharedMacs,
                store.devicePrefs,
                com.lanaudit.app.model.IdentityMemory.detectSharedMacs((list.devices ?: prev.devices).map { it.ip to it.mac })
            )
            val nextDevices = list.devices?.map { device ->
                com.lanaudit.app.model.DeviceNames.refresh(
                    if (list.openedAudit == null) withSavedDetails(device, store.devicePrefs, shared, list.network)
                    else com.lanaudit.app.model.IdentityMemory.restoreEdits(device, store.devicePrefs, shared)
                )
            }
            val nextNet = net ?: prev.network
            val nextLastAuditTs = resolveLastCompletedAuditEpochMs(
                history = store.scanHistory,
                loadedHistoryEntry = list.openedAudit,
                explicitTimestamp = lastAuditTs
            )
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
                devices = inventoryAfterSync(prev, list.openedAudit, nextDevices),
                manualBaselineResolutions = list.manualMatches,
                loadedHistoryEntry = list.openedAudit,
                inventoryNetwork = list.network,
                inventoryAuditId = list.auditId,
                listRevision = if (list.isNewList) prev.listRevision + 1 else prev.listRevision,
                networkProfiles = store.networkProfiles,
                activeProfileId = store.activeProfileId,
                history = store.scanHistory,
                timelineEvents = store.timelineEvents,
                signalSurveys = store.signalSurveys,
                latencyHistory = store.latencyHistory,
                privacySettings = store.privacySettings,
                monitoringSettings = store.monitoringSettings,
                lastCompletedAuditEpochMs = nextLastAuditTs,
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
                playbookCompletedStepIds = store.playbookCompletedStepIds,
                makerCount = store.manufacturerCache.size
            )
            recomputeDerivedState(next)
        }
    }

    private fun recomputeDerivedState(state: LanAuditUiState): LanAuditUiState {
        val profile = state.activeProfile
        val gwDevice = state.devices.firstOrNull { it.isGateway }
        val currentRouterIdentity = RouterIdentityMatcher.buildCurrentIdentity(state.listNetwork, gwDevice?.mac)
        val routerResolution = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = profile,
            allRecords = persistedStore.routerVerifications,
            currentIdentity = currentRouterIdentity,
            manualIdentityConfirmedForKey = manualRouterConfirmationToken
        )

        val syncedDevices = if (!state.isViewingPastAudit) {
            applyRouterChecklist(state.devices, routerResolution.activeCheckedIds)
        } else {
            state.devices
        }

        val comparison = if (!state.isViewingPastAudit && profile?.baseline != null && syncedDevices.isNotEmpty()) {
            BaselineComparisonEngine.compare(
                profile = profile,
                currentNetwork = state.listNetwork,
                currentDevices = syncedDevices,
                shizukuAvailable = state.shizukuState == ShizukuState.READY,
                locationPermissionGranted = locationPermissionGranted,
                manualResolutions = state.manualBaselineResolutions
            )
        } else null

        val assessment = if (state.loadedHistoryEntry != null) {
            PastAuditExportResolver.resolve(state, state.loadedHistoryEntry).assessment
        } else {
            SecurityScoringEngine.evaluate(
                network = state.listNetwork,
                devices = syncedDevices,
                routerChecklistCheckedIds = routerResolution.activeCheckedIds,
                baselineExists = profile?.baseline != null,
                baselineComparison = comparison
            )
        }

        val outageSummary = OutageAnalyticsEngine.summarise(
            events = state.outageEvents,
            spans = state.monitoringSpans,
            monitoringNow = state.isMonitoringRunning
        )

        val vpnEval = VpnPrivacyEngine.evaluate(
            network = state.network,
            expectation = state.vpnExpectation,
            baseline = state.connectedProfile?.baseline,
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
                connectedProfile = state.connectedProfile,
                listNetwork = state.listNetwork,
                devices = syncedDevices,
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

        val ipam = if (!SubnetIpamEngine.supportsPlan(state.network)) null else SubnetIpamEngine.buildReport(
            network = state.network,
            liveDevices = state.lastAuditHere(),
            scanHistory = state.auditsOf(state.network),
            allocations = state.ipAllocations
        )

        val playbooks = InteractivePlaybookEngine.evaluateAll(
            InteractivePlaybookEngine.LiveContext(
                network = state.network,
                activeProfile = profile,
                devices = syncedDevices,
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
            activeProfile = state.connectedProfile,
            vpnExpectation = state.vpnExpectation,
            privacySettings = state.privacySettings
        )

        return state.copy(
            devices = syncedDevices,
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

    fun computeDevicePulse(device: DeviceInfo): DevicePulseProfile =
        DevicePulseEngine.analyse(device, _uiState.value.let { it.auditsOf(it.listNetwork) })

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
        pendingPicker.wipe()
        activeScanJob?.cancel()
        latencyJob?.cancel()
        liveWifiJob?.cancel()
        timedWifiJob?.cancel()
        faultJob?.cancel()
        surveyJob?.cancel()
        onlineCheckJob?.cancel()
        speedTestJob?.cancel()
        selfTestJob?.cancel()
        singleDeviceInspectJob?.cancel()
        rtspCheckJob?.cancel()
        makerEnqueueJob?.cancel()
        makerJob?.cancel()
        backupJob?.cancel()
        shizukuBridge.release()
    }
}

/** Resolved audit bundle used uniformly by PDF/CSV/JSON exports, redaction previews, and Share summary. */
internal data class AuditExportContext(
    val network: NetworkContextInfo,
    val devices: List<DeviceInfo>,
    val assessment: SecurityAssessment?,
    val comparison: BaselineComparisonResult?,
    val wifiMetrics: WifiLiveMetrics?,
    val surveys: List<SignalSurveyEntry>,
    val generatedAtEpochMs: Long
)

/** Which device list to show after saved data changes. A null [devices] means the list on screen stays as it is. */
internal data class NextInventory(
    val openedAudit: ScanHistoryEntry?,
    val devices: List<DeviceInfo>?,
    val network: NetworkContextInfo?,
    val auditId: String?,
    val manualMatches: Map<String, String>,
    /** Another audit's devices, not an edit of the ones on screen. */
    val isNewList: Boolean
)

/**
 * The newest audit is the normal device list. It is shown on launch, after a restore, and whenever the audit on
 * screen is closed, deleted or cleared. An older audit stays open only while it exists and is not the newest.
 *
 * A [replacement] is either an edit of the list on screen or, with [closeOpenedAudit], the result of a new audit.
 */
internal fun nextInventory(
    previous: LanAuditUiState,
    history: List<ScanHistoryEntry>,
    replacement: List<DeviceInfo>? = null,
    replacementNetwork: NetworkContextInfo? = null,
    closeOpenedAudit: Boolean = false,
    showLatestAudit: Boolean = false
): NextInventory {
    val latest = history.firstOrNull()
    val opened = previous.loadedHistoryEntry?.takeIf { entry ->
        !showLatestAudit && !closeOpenedAudit && entry.id != latest?.id && history.any { it.id == entry.id }
    }
    val shownAuditIsGone = (previous.isViewingPastAudit && opened == null) ||
        (previous.inventoryAuditId != null && history.none { it.id == previous.inventoryAuditId })
    val useLatest = showLatestAudit || (replacement == null && shownAuditIsGone)
    if (useLatest) {
        return NextInventory(null, latest?.devices.orEmpty(), latest?.toAuditNetworkContext(), latest?.id, emptyMap(), isNewList = true)
    }
    val before = previous.inventoryNetwork
    val network = when {
        replacement == null -> before
        replacement.isEmpty() -> null
        else -> replacementNetwork ?: before
    }
    val isNewAudit = replacement != null && closeOpenedAudit
    val manualMatches = when {
        before != null && network != null &&
            com.lanaudit.app.model.IdentityMemory.clearlyDifferent(before, network) -> emptyMap()
        // An address can belong to another device by the next audit, so only devices with their own MAC keep a match.
        isNewAudit -> {
            val known = replacement.orEmpty()
                .filter { com.lanaudit.app.model.IdentityMemory.mac(it.mac) != null && '@' !in it.id }
                .flatMap { listOf(it.id, "${it.id}|${it.ip}") }
                .toSet()
            previous.manualBaselineResolutions.filterKeys { it in known }
        }
        else -> previous.manualBaselineResolutions
    }
    return NextInventory(opened, replacement, network, if (isNewAudit) latest?.id else previous.inventoryAuditId, manualMatches, isNewAudit)
}

internal fun inventoryAfterSync(
    previous: LanAuditUiState,
    loaded: ScanHistoryEntry?,
    replacement: List<DeviceInfo>?
): List<DeviceInfo> = replacement ?: if (previous.isViewingPastAudit && loaded == null) emptyList() else previous.devices

internal object PastAuditExportResolver {
    fun resolve(
        state: LanAuditUiState,
        explicitHistoryEntry: ScanHistoryEntry? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): AuditExportContext {
        val past = explicitHistoryEntry ?: state.loadedHistoryEntry
        if (past != null) {
            val auditNet = past.toAuditNetworkContext()
            val auditDevices = past.devices
            val assessment = if (past.securityScore != null) {
                val base = SecurityScoringEngine.evaluate(
                    network = auditNet,
                    devices = auditDevices,
                    routerChecklistCheckedIds = emptySet(),
                    baselineExists = false,
                    baselineComparison = null,
                    nowEpochMs = past.timestampEpochMs
                )
                val resolvedCoverage = past.coveragePercent ?: base.coveragePercent
                base.copy(
                    score = past.securityScore,
                    coveragePercent = resolvedCoverage,
                    insufficientData = resolvedCoverage < 35
                )
            } else null
            return AuditExportContext(
                network = auditNet,
                devices = auditDevices,
                assessment = assessment,
                comparison = null,
                wifiMetrics = null,
                surveys = emptyList(),
                generatedAtEpochMs = past.timestampEpochMs
            )
        }
        return AuditExportContext(
            network = state.listNetwork,
            devices = state.devices,
            assessment = state.securityAssessment,
            comparison = state.baselineComparison,
            // Live signal readings describe the network the phone is on now, so they stay out anywhere else.
            wifiMetrics = state.wifiLiveMetrics.takeIf { state.inventoryNetwork == null || state.isOnListNetwork },
            surveys = state.signalSurveys,
            generatedAtEpochMs = nowEpochMs
        )
    }
}

/** Runs a timed Wi-Fi diagnostic session strictly against the monotonic clock so 30s stops at 30s. */
internal suspend fun runClockedWifiSession(
    durationSeconds: Int,
    sampleIntervalMs: Long = 2_000L,
    clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    sleep: suspend (Long) -> Unit = { delay(it) },
    onTick: suspend (remainingSeconds: Int) -> Unit
) {
    val safeDuration = durationSeconds.coerceIn(15, 300)
    val deadlineMs = clockMs() + safeDuration * 1_000L
    while (true) {
        val nowMs = clockMs()
        val remainingMs = deadlineMs - nowMs
        if (remainingMs <= 0L) break
        val remainingSec = ((remainingMs + 999L) / 1_000L).toInt().coerceAtLeast(1)
        onTick(remainingSec)
        val leftMs = deadlineMs - clockMs()
        if (leftMs <= 0L) break
        sleep(minOf(sampleIntervalMs, leftMs))
    }
}

/** Computes the displayed last-audit timestamp cleanly from remaining history (clears when history is empty). */
internal fun resolveLastCompletedAuditEpochMs(
    history: List<ScanHistoryEntry>,
    loadedHistoryEntry: ScanHistoryEntry? = null,
    explicitTimestamp: Long? = null
): Long? {
    if (explicitTimestamp != null) return explicitTimestamp
    if (loadedHistoryEntry != null && history.any { it.id == loadedHistoryEntry.id }) {
        return loadedHistoryEntry.timestampEpochMs
    }
    return history.maxOfOrNull { it.timestampEpochMs }
}

/** Cancels and awaits every active job before running [clearMemory] so nothing can write back afterwards. */
internal suspend fun stopJobsAndClearInMemory(
    jobs: List<Job?>,
    clearMemory: () -> Unit
) {
    for (job in jobs) {
        job?.cancelAndJoin()
    }
    clearMemory()
}

/** Saved audits of [net], leaving out any that belong to a different saved network. */
internal fun LanAuditUiState.auditsOf(net: NetworkContextInfo): List<ScanHistoryEntry> {
    if (!net.isWifiConnected) return emptyList()
    val gatewayMac = devices.singleOrNull { it.isGateway }?.mac
    val profileId = activeProfile?.id
    return history.filter {
        com.lanaudit.app.model.IdentityMemory.sameNetwork(net, gatewayMac, it) &&
            (it.networkProfileId == null || it.networkProfileId == profileId)
    }
}

/**
 * What the address planner counts as the last audit here. On the list's own network that is the list on screen, also
 * when neither the Wi-Fi name nor the router's hardware address can be read.
 */
internal fun LanAuditUiState.lastAuditHere(): List<DeviceInfo> =
    if (isOnListNetwork && inventoryNetwork != null) devices
    else auditsOf(network).maxByOrNull { it.timestampEpochMs }?.devices.orEmpty()

internal const val AWAY_FROM_LIST = "Connect to the network this device list came from first."
internal const val PAST_AUDIT_CHECK = "This is a past audit. Open your latest audit or run a new one to check a device."

/** The phone cannot reach the devices on this list, or a past snapshot is open, so live probing is blocked. */
internal fun LanAuditUiState.isAwayFromList(): Boolean = isViewingPastAudit || !network.isWifiConnected || isListFromAnotherNetwork

/** Why this list must not be saved as a baseline with the phone's current network details, or null when it can. */
internal fun LanAuditUiState.baselineNetworkProblem(): String? = when {
    !network.isWifiConnected -> "Connect to this network's Wi-Fi before saving a trusted baseline."
    isListFromAnotherNetwork -> "This device list came from a different network. Run an audit here before saving a trusted baseline."
    else -> null
}

/** True when any of these addresses is on [net]'s own subnet. */
private fun List<String>.anyOn(net: NetworkContextInfo?): Boolean {
    val subnet = net?.subnetCidr ?: return false
    val prefix = subnet.substringAfter('/', "").toIntOrNull() ?: return false
    return any { com.lanaudit.app.network.SubnetMath.toSubnetCidr(it, prefix) == subnet }
}

/**
 * Devices a pasted router list ([importedIps]) joins. Never an older audit's and never another network's: away from
 * the list's own network, only the pasted addresses can show that they belong to it.
 */
internal fun LanAuditUiState.liveDevicesForImport(importedIps: List<String> = emptyList()): List<DeviceInfo> = when {
    isViewingPastAudit -> emptyList()
    isOnListNetwork -> devices
    isListFromAnotherNetwork -> if (importedIps.anyOn(inventoryNetwork) && !importedIps.anyOn(network)) devices else emptyList()
    importedIps.isEmpty() || inventoryNetwork?.subnetCidr == null || importedIps.anyOn(inventoryNetwork) -> devices
    else -> emptyList()
}

/** What to double-check about a pasted router list, or an empty text. Nothing is blocked: a router can run several ranges. */
internal fun importWarnings(records: List<com.lanaudit.app.data.ImportedClientRecord>, before: LanAuditUiState): String {
    val ips = records.map { it.ip }
    val clashes = records.filter { it.conflicting }.map { it.ip }
    val subnet = before.network.subnetCidr
    return buildString {
        if (clashes.isNotEmpty()) {
            append(" ${clashes.joinToString()} ${if (clashes.size == 1) "was" else "were"} listed with two different MACs, so that MAC and name were left out.")
        }
        if (before.network.isWifiConnected && subnet != null && before.liveDevicesForImport(ips).isNotEmpty() &&
            !ips.anyOn(before.network) && !ips.anyOn(before.inventoryNetwork)
        ) {
            append(" None of these addresses are in this Wi-Fi's range ($subnet). If the list is from another router, run a new audit to clear it.")
        }
    }
}

private fun isOtherMac(a: String?, b: String?): Boolean {
    val x = com.lanaudit.app.model.IdentityMemory.mac(a)
    val y = com.lanaudit.app.model.IdentityMemory.mac(b)
    return x != null && y != null && x != y
}

/** The row a check on [target] may update: the same list, address and device, even if its MAC was learned meanwhile. */
internal fun LanAuditUiState.rowForCheck(target: DeviceInfo, startedOn: Long): DeviceInfo? =
    if (listRevision != startedOn) null else devices.firstOrNull { it.ip == target.ip && !isOtherMac(it.mac, target.mac) }

internal const val LIST_CHANGED = "The device list changed during the check, so its result was not used. Please run it again."

/**
 * A device on the normal list with the details that are saved for it now. Audits also record the name and trust a
 * device had at the time, and those must not come back after they were deleted.
 */
internal fun withSavedDetails(
    device: DeviceInfo,
    saved: Map<String, DeviceUserPrefs>,
    shared: Set<String>,
    network: NetworkContextInfo?
): DeviceInfo {
    val normMac = com.lanaudit.app.model.IdentityMemory.mac(device.mac)
    val normalised = if (normMac != null && normMac in shared) {
        val expectedId = DeviceClassifier.stableDeviceKey(device.ip, device.mac, shared)
        if (device.id != expectedId) device.copy(id = expectedId, identityScope = null) else device
    } else device
    val isRecorded = normalised.customLabel.isNotBlank() || normalised.ownerLabel.isNotBlank() || normalised.locationRoom.isNotBlank() ||
        normalised.userNotes.isNotBlank() || normalised.customIconKey != null || normalised.isFavorite || normalised.categoryManuallySet ||
        normalised.checklist.any { it.checked } || normalised.trust != TrustClassification.UNKNOWN
    if (isRecorded && normMac != null &&
        com.lanaudit.app.model.IdentityMemory.lookupPrefs(normalised, saved, shared) == null
    ) {
        return DeviceClassifier.classifyAndEnrich(normalised, DeviceUserPrefs(), network)
    }
    return com.lanaudit.app.model.IdentityMemory.restoreEdits(normalised, saved, shared)
}

/** Synchronises the live gateway device's checklist with the profile-scoped router verification checks. */
internal fun applyRouterChecklist(
    devices: List<DeviceInfo>,
    activeCheckedIds: Set<String>
): List<DeviceInfo> = devices.map { device ->
    if (!device.isGateway || device.checklist.isEmpty()) device
    else device.copy(checklist = device.checklist.map { item -> item.copy(checked = item.id in activeCheckedIds) })
}

/** The network a new list of [importedIps] is from: the one the phone is on, unless the addresses are from elsewhere. */
internal fun networkOfImport(current: NetworkContextInfo, importedIps: List<String>): NetworkContextInfo =
    if (current.isWifiConnected && (current.subnetCidr == null || importedIps.anyOn(current))) current
    else NetworkContextInfo(
        subnetCidr = importedIps.firstOrNull()?.let { com.lanaudit.app.network.SubnetMath.toSubnetCidr(it, 24) },
        ipv4Available = true,
        transportLabel = "Not recorded",
        isWifiConnected = true
    )
