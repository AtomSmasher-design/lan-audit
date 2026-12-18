package com.lanaudit.app.model

import com.lanaudit.app.security.AutoLockTimeout
import kotlinx.serialization.Serializable

// ============================================================
// TRUSTED NETWORK PROFILES, ROUTER IDENTITY & BASELINE DIFF
// ============================================================

@Serializable
data class RouterIdentityKey(
    val gatewayIp: String,
    val gatewayMac: String? = null,
    val ssid: String? = null,
    val bssid: String? = null
)

@Serializable
data class RouterVerificationRecord(
    val id: String,
    val profileId: String,
    val routerIdentity: RouterIdentityKey,
    val checkedIds: Set<String> = emptySet(),
    val verifiedAtByCheckId: Map<String, Long> = emptyMap(),
    val migratedRequiresReview: Boolean = false,
    val manualIdentityConfirmed: Boolean = false,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class NetworkProfile(
    val id: String,
    val name: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val baseline: NetworkBaseline? = null,
    val manualRouterChecks: Map<String, Boolean> = emptyMap()
)

@Serializable
data class NetworkBaseline(
    val savedAtEpochMs: Long,
    val ssid: String? = null,
    val bssid: String? = null,
    val gatewayIp: String? = null,
    val gatewayMac: String? = null,
    val gatewayVendor: String? = null,
    val localIp: String? = null,
    val subnetCidr: String? = null,
    val dnsServers: List<String> = emptyList(),
    val privateDnsMode: String = "Unknown",
    val privateDnsHost: String? = null,
    val wifiSecurityLabel: String? = null,
    val wifiFrequencyMhz: Int? = null,
    val vpnActive: Boolean = false,
    val devices: List<DeviceInfo> = emptyList(),
    val shizukuAvailable: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val discoveryCoverageNote: String = ""
)

@Serializable
enum class MatchConfidence {
    HIGH,
    MEDIUM,
    AMBIGUOUS
}

@Serializable
data class FieldDiff(
    val label: String,
    val beforeValue: String,
    val afterValue: String
)

@Serializable
data class DeviceChangeEntry(
    val deviceKey: String,
    val displayName: String,
    val confidence: MatchConfidence,
    val changes: List<FieldDiff>,
    val currentDevice: DeviceInfo,
    val baselineDevice: DeviceInfo
)

@Serializable
data class AmbiguousMatchCandidate(
    val candidateId: String,
    val currentDevice: DeviceInfo,
    val baselineDevice: DeviceInfo,
    val reason: String
)

@Serializable
data class BaselineComparisonResult(
    val profileId: String,
    val profileName: String,
    val baselineSavedAtMs: Long,
    val comparedAtMs: Long,
    val totalObserved: Int,
    val unchangedTrustedCount: Int,
    val unchangedOtherCount: Int,
    val newlyObserved: List<DeviceInfo> = emptyList(),
    val notCurrentlyVisible: List<DeviceInfo> = emptyList(),
    val deviceChanges: List<DeviceChangeEntry> = emptyList(),
    val ambiguousMatches: List<AmbiguousMatchCandidate> = emptyList(),
    val configChanges: List<FieldDiff> = emptyList(),
    val coverageNotes: List<String> = emptyList()
) {
    val hasAnyChanges: Boolean
        get() = newlyObserved.isNotEmpty() ||
            notCurrentlyVisible.isNotEmpty() ||
            deviceChanges.isNotEmpty() ||
            configChanges.isNotEmpty() ||
            ambiguousMatches.isNotEmpty()
}

// ============================================================
// EXPLAINABLE SECURITY SCORING ENGINE
// ============================================================

@Serializable
enum class FindingSeverity(val displayLabel: String) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    INFORMATIONAL("Informational"),
    UNKNOWN("Unknown")
}

@Serializable
enum class ScoreCategory(val displayLabel: String, val defaultWeight: Int) {
    ROUTER_CONFIGURATION("Router Configuration", 30),
    WIFI_SECURITY("Wi-Fi Security", 20),
    DEVICE_MANAGEMENT("Device Management", 20),
    NETWORK_CONFIGURATION("Network Configuration", 15),
    PRIVACY_AND_DNS("Privacy & DNS", 15)
}

@Serializable
data class SecurityFinding(
    val id: String,
    val category: ScoreCategory,
    val title: String,
    val evidence: String,
    val explanation: String,
    val severity: FindingSeverity,
    val pointsDeducted: Int,
    val maxCategoryPoints: Int,
    val recommendation: String,
    val verificationMethod: String,
    val verificationState: VerificationState,
    val assessedAtEpochMs: Long
)

@Serializable
data class CategoryScoreSummary(
    val category: ScoreCategory,
    val weight: Int,
    val earnedPoints: Double,
    val assessedWeight: Double,
    val coveragePercent: Int,
    val unknownCount: Int
)

@Serializable
data class SecurityAssessment(
    val score: Int,
    val maxScore: Int = 100,
    val coveragePercent: Int,
    val insufficientData: Boolean,
    val categorySummaries: List<CategoryScoreSummary>,
    val findings: List<SecurityFinding>,
    val recommendationCount: Int,
    val manualVerificationPendingCount: Int,
    val highSeverityCount: Int,
    val assessedAtEpochMs: Long
)

// ============================================================
// WI-FI, GATEWAY LATENCY & PRIVACY/DNS DIAGNOSTICS
// ============================================================

@Serializable
data class WifiLiveMetrics(
    val timestampMs: Long = 0L,
    val ssid: String? = null,
    val bssid: String? = null,
    val rssiDbm: Int? = null,
    val signalQualityLabel: String = "Unavailable",
    val frequencyMhz: Int? = null,
    val channel: Int? = null,
    val bandLabel: String = "Unknown",
    val channelWidthMhz: Int? = null,
    val linkSpeedMbps: Int? = null,
    val rxLinkSpeedMbps: Int? = null,
    val txLinkSpeedMbps: Int? = null,
    val wifiStandardLabel: String = "Unknown",
    val securityLabel: String? = null,
    val localIp: String? = null,
    val gatewayIp: String? = null,
    val subnetCidr: String? = null,
    val dnsServers: List<String> = emptyList(),
    val ipv4Available: Boolean = false,
    val ipv6Available: Boolean = false,
    val ipv6Addresses: List<String> = emptyList(),
    val isValidated: Boolean = false,
    val isCaptivePortal: Boolean = false,
    val privateDnsMode: String = "Unknown",
    val privateDnsHost: String? = null,
    val vpnActive: Boolean = false,
    val transportLabel: String = "None",
    val nearbyNetworkCountOnChannel: Int? = null,
    val nearbyChannelCongestionNote: String? = null,
    val isConnected: Boolean = false
)

@Serializable
data class GatewayLatencyResult(
    val gatewayIp: String,
    val sentCount: Int,
    val receivedCount: Int,
    val minMs: Double? = null,
    val avgMs: Double? = null,
    val maxMs: Double? = null,
    val jitterMs: Double? = null,
    val packetLossPercent: Double = 0.0,
    val measuredAtEpochMs: Long = 0L,
    val methodNote: String = "",
    val samplesMs: List<Double> = emptyList()
)

@Serializable
data class SignalSurveyEntry(
    val id: String,
    val surveyName: String,
    val roomName: String,
    val avgRssiDbm: Int,
    val minRssiDbm: Int,
    val maxRssiDbm: Int,
    val frequencyMhz: Int? = null,
    val channel: Int? = null,
    val linkSpeedMbps: Int? = null,
    val ssid: String? = null,
    val recordedAtEpochMs: Long
)

@Serializable
data class OnlineDiagnosticResult(
    val checkName: String,
    val serviceContacted: String,
    val success: Boolean,
    val summary: String,
    val caveats: String,
    val timestampEpochMs: Long
)

// ============================================================
// TIMELINE, MONITORING, PRIVACY & STORAGE HEALTH
// ============================================================

@Serializable
enum class TimelineEventType(val displayLabel: String) {
    AUDIT_COMPLETED("Audit Completed"),
    PROFILE_CHANGED("Profile / Baseline"),
    NEW_DEVICE("Newly Observed Device"),
    TRUST_CHANGED("Trust Updated"),
    ALIAS_CHANGED("Alias / Details"),
    GATEWAY_CHANGED("Gateway Change"),
    DNS_CHANGED("DNS Change"),
    SCORE_CHANGED("Security Score"),
    CHECKLIST_UPDATED("Checklist"),
    MONITORING_ALERT("Monitoring"),
    USER_NOTE("User Note")
}

@Serializable
data class AuditTimelineEvent(
    val id: String,
    val timestampEpochMs: Long,
    val type: TimelineEventType,
    val networkName: String? = null,
    val deviceKey: String? = null,
    val title: String,
    val detail: String
)

@Serializable
data class MonitoringSettings(
    val enabled: Boolean = false,
    val alertDefaultNetworkChange: Boolean = true,
    val alertGatewayChange: Boolean = true,
    val alertDnsChange: Boolean = true,
    val alertVpnDisconnect: Boolean = true,
    val alertVpnRestored: Boolean = false,
    val alertWifiLoss: Boolean = true,
    val alertWifiRestored: Boolean = false,
    val alertUnfamiliarNetwork: Boolean = true,
    val alertWifiSecurityChange: Boolean = true,
    val alertSecurityDeteriorated: Boolean = true,
    val alertNewAuditDevices: Boolean = true,
    val alertTrustedDeviceReview: Boolean = true,
    val alertRouterMaintenanceDue: Boolean = true,
    val alertWarrantyExpiring: Boolean = true,
    val alertBackupOverdue: Boolean = true,
    val alertStorageEncryptionFailure: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val suppressDuplicatesMinutes: Int = 15,
    val snoozeUntilEpochMs: Long = 0L,
    val batteryMode: MonitoringBatteryMode = MonitoringBatteryMode.STANDARD,
    val lowBatteryPausePercent: Int = 15
)

@Serializable
data class AppPrivacySettings(
    val biometricLockEnabled: Boolean = false,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.ONE_MINUTE,
    val screenshotProtectionEnabled: Boolean = false,
    val historyRetentionDays: Int = 90,
    val onlineDiagnosticsEnabled: Boolean = false,
    val masterBlockAllExternalChecks: Boolean = true,
    /** Online manufacturer search. Null until the user has chosen. The master switch always wins. */
    val manufacturerSearch: Boolean? = null,
    val incidentRecorderEnabled: Boolean = false,
    val accessibilityPrefs: AccessibilityPreferences = AccessibilityPreferences()
) {
    val manufacturerSearchActive: Boolean get() = manufacturerSearch == true && !masterBlockAllExternalChecks
}

/** One online manufacturer answer. A null [maker] means the register has no public name for that prefix. */
@Serializable
data class OnlineMaker(val maker: String? = null, val checkedAtEpochMs: Long = 0L)

enum class StorageHealthState {
    ENCRYPTED_KEYSTORE,
    MIGRATED_FROM_V1,
    RECOVERED_FROM_BACKUP_COPY,
    KEY_INVALIDATED_BACKUP_PRESERVED,
    TEMPORARY_KEYSTORE_ERROR,
    FILESYSTEM_WRITE_ERROR,
    MEMORY_ONLY_MODE
}

enum class StorageErrorKind {
    KEYSTORE_UNAVAILABLE,
    TEMPORARY_ENCRYPTION_FAILURE,
    KEY_PERMANENTLY_INVALIDATED,
    FILESYSTEM_WRITE_FAILURE,
    CORRUPTED_ENCRYPTED_STORE,
    LEGACY_MIGRATION_FAILED,
    BACKUP_INVALID_PASSPHRASE_OR_CORRUPT,
    STALE_TRANSACTION_REJECTED,
    FUTURE_SCHEMA_UNSUPPORTED,
    ATTACHMENT_STAGING_FAILED,
    MEMORY_ONLY_WRITE_BLOCKED
}

sealed class PersistenceResult<out T> {
    data class Success<T>(val data: T, val note: String? = null) : PersistenceResult<T>()
    data class Failure(
        val kind: StorageErrorKind,
        val message: String,
        val previousDataPreserved: Boolean = true
    ) : PersistenceResult<Nothing>()
}
