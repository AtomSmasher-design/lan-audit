package com.lanaudit.app.model

import kotlinx.serialization.Serializable

/**
 * Expanded device categories preserving all v1.0.0 & v2.0.0 enum names for lossless migration.
 */
@Serializable
enum class DeviceCategory {
    ROUTER,
    ACCESS_POINT,
    MESH_NODE,
    CAMERA,
    IOT,
    SMART_APPLIANCE,
    SMART_SPEAKER,
    SMART_TV,
    GAMES_CONSOLE,
    PHONE_OR_TABLET,
    SMARTPHONE,
    TABLET,
    COMPUTER,
    LAPTOP,
    DESKTOP,
    NAS_OR_SERVER,
    PRINTER,
    MEDIA,
    UNKNOWN;

    val displayLabel: String
        get() = when (this) {
            ROUTER -> "Router"
            ACCESS_POINT -> "Access Point"
            MESH_NODE -> "Mesh Node"
            CAMERA -> "CCTV Camera"
            IOT -> "IoT Device"
            SMART_APPLIANCE -> "Smart Appliance"
            SMART_SPEAKER -> "Smart Speaker"
            SMART_TV -> "Smart Television"
            GAMES_CONSOLE -> "Games Console"
            PHONE_OR_TABLET -> "Mobile Device"
            SMARTPHONE -> "Smartphone"
            TABLET -> "Tablet"
            COMPUTER -> "Computer"
            LAPTOP -> "Laptop"
            DESKTOP -> "Desktop"
            NAS_OR_SERVER -> "NAS / Server"
            PRINTER -> "Printer"
            MEDIA -> "Entertainment"
            UNKNOWN -> "Other"
        }

    companion object {
        val selectableCategories: List<DeviceCategory> = listOf(
            ROUTER,
            ACCESS_POINT,
            MESH_NODE,
            SMARTPHONE,
            TABLET,
            LAPTOP,
            DESKTOP,
            SMART_TV,
            CAMERA,
            SMART_SPEAKER,
            GAMES_CONSOLE,
            PRINTER,
            NAS_OR_SERVER,
            IOT,
            SMART_APPLIANCE,
            UNKNOWN
        )
    }
}

@Serializable
enum class TrustClassification(val displayLabel: String) {
    TRUSTED("Trusted"),
    GUEST("Guest"),
    UNKNOWN("Unknown"),
    REQUIRES_REVIEW("Requires Review"),
    RETIRED("Retired")
}

@Serializable
enum class VerificationState(val displayLabel: String) {
    CONFIRMED("Confirmed"),
    OBSERVED("Observed"),
    USER_VERIFIED("User Verified"),
    PREVIOUSLY_OBSERVED("Previously Observed"),
    INFERRED("Inferred"),
    UNKNOWN("Unknown"),
    UNAVAILABLE("Unavailable"),
    PERMISSION_REQUIRED("Permission Required"),
    NOT_SUPPORTED("Not Supported")
}

@Serializable
enum class ExposureSeverity {
    NONE,
    INFO,
    REVIEW,
    WARNING
}

@Serializable
data class ExposureFlag(
    val title: String,
    val detail: String,
    val recommendation: String,
    val severity: ExposureSeverity
)

@Serializable
data class PortFinding(
    val port: Int,
    val serviceName: String,
    val banner: String? = null,
    val httpTitle: String? = null,
    val isEncrypted: Boolean = false,
    val tlsVerified: Boolean? = null,
    val tlsCertificateNote: String? = null,
    val pageBrand: String? = null
)

@Serializable
enum class RtspCheckStatus {
    NOT_CHECKED,
    CHECKING,
    UNREACHABLE,
    AUTH_REQUIRED,
    OPEN_NO_AUTH,
    RESPONDED_OTHER
}

@Serializable
data class RtspProbeResult(
    val port: Int,
    val status: RtspCheckStatus,
    val serverHeader: String? = null,
    val methods: List<String> = emptyList(),
    val summary: String = ""
)

@Serializable
data class SsdpInfo(
    val friendlyName: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val deviceType: String? = null,
    val serverHeader: String? = null,
    val locationUrl: String? = null
)

@Serializable
data class AuditChecklistItem(
    val id: String,
    val title: String,
    val description: String,
    val checked: Boolean = false
)

@Serializable
data class DeviceInfo(
    val id: String,
    val ip: String,
    val mac: String? = null,
    val vendor: String? = null,
    val hostname: String? = null,
    val netBiosName: String? = null,
    val mdnsNames: List<String> = emptyList(),
    val mdnsServices: List<String> = emptyList(),
    val ssdpInfo: SsdpInfo? = null,
    val openPorts: List<PortFinding> = emptyList(),
    val rtspProbe: RtspProbeResult? = null,
    val onvifDetected: Boolean = false,
    val isGateway: Boolean = false,
    val isLocalDevice: Boolean = false,
    val category: DeviceCategory = DeviceCategory.UNKNOWN,
    val categoryManuallySet: Boolean = false,
    val cameraBrandHint: String? = null,
    val notes: List<String> = emptyList(),
    val exposureFlags: List<ExposureFlag> = emptyList(),
    val discoverySources: List<String> = emptyList(),
    val latencyMs: Long? = null,
    val isFavorite: Boolean = false,
    val trust: TrustClassification = TrustClassification.UNKNOWN,
    val customLabel: String = "",
    val customIconKey: String? = null,
    val ownerLabel: String = "",
    val locationRoom: String = "",
    val userNotes: String = "",
    val checklist: List<AuditChecklistItem> = emptyList(),
    val firstSeenEpochMs: Long = 0L,
    val lastSeenEpochMs: Long = 0L,
    val ipHistory: List<String> = emptyList(),
    val macHistory: List<String> = emptyList(),
    val identityScope: String? = null,
    /** True after a deep port probe, false after a standard one, null when unknown (older data). */
    val deepProbed: Boolean? = null,
    val rememberedName: String? = null
) {
    val displayName: String get() = DeviceNames.name(this)

    val maxExposureSeverity: ExposureSeverity
        get() = exposureFlags.maxOfOrNull { it.severity } ?: ExposureSeverity.NONE

    val needsReview: Boolean
        get() = trust == TrustClassification.REQUIRES_REVIEW ||
            maxExposureSeverity == ExposureSeverity.REVIEW ||
            maxExposureSeverity == ExposureSeverity.WARNING

    val completedChecklistCount: Int
        get() = checklist.count { it.checked }
}

@Serializable
data class NetworkContextInfo(
    val localIp: String? = null,
    val prefixLength: Int = 24,
    val subnetCidr: String? = null,
    val gatewayIp: String? = null,
    val wifiSsid: String? = null,
    val wifiBssid: String? = null,
    val wifiSecurityLabel: String? = null,
    val wifiFrequencyMhz: Int? = null,
    val linkSpeedMbps: Int? = null,
    val rssiDbm: Int? = null,
    val dnsServers: List<String> = emptyList(),
    val privateDnsMode: String = "Unknown",
    val privateDnsHost: String? = null,
    val vpnActive: Boolean = false,
    val ipv4Available: Boolean = false,
    val ipv6Available: Boolean = false,
    val ipv6Addresses: List<String> = emptyList(),
    val isValidated: Boolean = false,
    val isCaptivePortal: Boolean = false,
    val transportLabel: String = "None",
    val isWifiConnected: Boolean = false
)

enum class ShizukuState {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    READY
}

data class ScanProgress(
    val isScanning: Boolean = false,
    val isDeepScan: Boolean = false,
    val phase: String = "",
    val fraction: Float = 0f,
    val discoveredCount: Int = 0
)

@Serializable
data class ScanHistoryEntry(
    val id: String,
    val timestampEpochMs: Long,
    val subnetCidr: String,
    val wifiSsid: String? = null,
    val networkProfileId: String? = null,
    val networkProfileName: String? = null,
    val gatewayIp: String? = null,
    val gatewaySummary: String? = null,
    val isDeepScan: Boolean = false,
    val deviceCount: Int = 0,
    val trustedCount: Int = 0,
    val unknownCount: Int = 0,
    val cameraCount: Int = 0,
    val reviewCount: Int = 0,
    val securityScore: Int? = null,
    val coveragePercent: Int? = null,
    val wifiRssiDbm: Int? = null,
    val dnsServers: List<String> = emptyList(),
    val wifiSecurityLabel: String? = null,
    val vpnActive: Boolean = false,
    val privateDnsMode: String? = null,
    val devices: List<DeviceInfo> = emptyList()
) {
    /** Reconstructs this past audit's own network snapshot for exports, shares, and read-only viewing. */
    fun toAuditNetworkContext(): NetworkContextInfo = NetworkContextInfo(
        subnetCidr = subnetCidr.takeIf { it.isNotBlank() && it != "Local LAN" },
        gatewayIp = gatewayIp ?: devices.firstOrNull { it.isGateway }?.ip,
        wifiSsid = wifiSsid,
        wifiSecurityLabel = wifiSecurityLabel,
        rssiDbm = wifiRssiDbm,
        dnsServers = dnsServers,
        privateDnsMode = privateDnsMode ?: "Unknown",
        vpnActive = vpnActive,
        ipv4Available = true,
        transportLabel = "Not recorded",
        isWifiConnected = true
    )
}

@Serializable
data class DeviceUserPrefs(
    val isFavorite: Boolean = false,
    val trust: TrustClassification = TrustClassification.UNKNOWN,
    val customLabel: String = "",
    val categoryOverride: DeviceCategory? = null,
    val customIconKey: String? = null,
    val ownerLabel: String = "",
    val locationRoom: String = "",
    val userNotes: String = "",
    val checkedChecklistIds: Set<String> = emptySet(),
    val firstSeenEpochMs: Long? = null,
    val lastSeenEpochMs: Long? = null,
    val ipHistory: List<String> = emptyList(),
    val macHistory: List<String> = emptyList()
)

@Serializable
data class PersistedAuditStore(
    val schemaVersion: Int = 6,
    val devicePrefs: Map<String, DeviceUserPrefs> = emptyMap(),
    val scanHistory: List<ScanHistoryEntry> = emptyList(),
    val networkProfiles: List<NetworkProfile> = emptyList(),
    val activeProfileId: String? = null,
    val timelineEvents: List<AuditTimelineEvent> = emptyList(),
    val signalSurveys: List<SignalSurveyEntry> = emptyList(),
    val latencyHistory: List<GatewayLatencyResult> = emptyList(),
    val privacySettings: AppPrivacySettings = AppPrivacySettings(),
    val monitoringSettings: MonitoringSettings = MonitoringSettings(),
    // Preserved strictly for legacy v2.0.0 migration — NEVER inherited directly across networks!
    val routerManualVerifications: Map<String, Boolean> = emptyMap(),
    // v2.0.1+: Strictly scoped per (profileId + RouterIdentityKey)
    val routerVerifications: List<RouterVerificationRecord> = emptyList(),
    val lastEncryptedBackupEpochMs: Long? = null,
    // F5: Separate written vs verified delivery tracking & explicit outcome state
    val lastBackupWrittenEpochMs: Long? = null,
    val lastBackupVerifiedEpochMs: Long? = null,
    val lastBackupDeliveryState: BackupDeliveryState = BackupDeliveryState.NEVER,
    val lastBackupStatusNote: String = "",
    val lastSuccessfulSaveEpochMs: Long? = null,
    // v3.0.0 Personal Edition additions (all defaulted for lossless migration from v1/v2/v2.0.1)
    val dashboardPrefs: DashboardPreferences = DashboardPreferences(),
    val faultHistory: List<FaultFinderReport> = emptyList(),
    val outageEvents: List<OutageEvent> = emptyList(),
    val monitoringSpans: List<MonitoringSessionSpan> = emptyList(),
    val wifiSamples: List<WifiSamplePoint> = emptyList(),
    val roamingEvents: List<WifiRoamingEvent> = emptyList(),
    val surveyProperties: List<SurveyProperty> = emptyList(),
    val heatmapPoints: List<HeatmapPoint> = emptyList(),
    val vpnExpectation: VpnProfileExpectation = VpnProfileExpectation(),
    val vpnEvents: List<VpnConnectionEvent> = emptyList(),
    val handsetGuidedCheckIds: Set<String> = emptySet(),
    // Strictly private personal equipment register — NEVER included in network audit exports!
    val personalAssets: List<PersonalAsset> = emptyList(),
    val routerMaintenanceRecords: List<RouterMaintenanceRecord> = emptyList(),
    val broadbandAccount: BroadbandAccount = BroadbandAccount(),
    val powerEquipment: List<PowerEquipmentItem> = emptyList(),
    val batterySources: List<BatterySourceItem> = emptyList(),
    val resilienceChecklistIds: Set<String> = emptySet(),
    val bookmarkedArticleIds: Set<String> = emptySet(),
    val notificationEvents: List<NotificationEventItem> = emptyList(),
    // v4.0.0 MASTER additions (all defaulted for lossless migration from v1..v3.0.1)
    val incidentRecords: List<IncidentRecord> = emptyList(),
    // v4.9.2 MASTER additions (Schema v6 — all defaulted for lossless migration from v1..v5)
    val ipAllocations: List<IpAllocationNote> = emptyList(),
    val virtualFloorWalls: List<VirtualFloorWall> = emptyList(),
    val proposedApNodes: List<ProposedApNode> = emptyList(),
    val playbookCompletedStepIds: Set<String> = emptySet(),
    // v4.9.14: answers from the online manufacturer search, keyed by MAC prefix (never a full address)
    val manufacturerCache: Map<String, OnlineMaker> = emptyMap(),
    // v4.9.17: normalised MAC addresses ever observed shared by 2+ IPs (always treated as MAC+IP per device)
    val sharedMacs: Set<String> = emptySet()
)

enum class DeviceFilter(val label: String) {
    ALL("All"),
    TRUSTED("Trusted"),
    UNKNOWN("Unknown"),
    CAMERAS("Cameras"),
    POSSIBLE_CAMERAS("Possible cameras"),
    WATCHLIST("Watchlist"),
    REVIEW("Review"),
    RETIRED("Retired")
}

enum class DeviceSortOption(val label: String) {
    DEFAULT("Priority"),
    IP("IP Address"),
    NAME("Name"),
    TRUST("Trust"),
    CATEGORY("Category"),
    LAST_SEEN("Last Seen")
}
