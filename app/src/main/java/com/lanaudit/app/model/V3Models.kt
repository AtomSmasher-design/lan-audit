package com.lanaudit.app.model

import kotlinx.serialization.Serializable

// ============================================================
// SECTION 03 — CUSTOMISABLE PERSONAL DASHBOARD
// ============================================================

@Serializable
enum class DashboardCardId(val displayLabel: String) {
    CONNECTION_STATUS("Connection & Quick Actions"),
    SECURITY_SCORE("Security Assessment & Coverage"),
    TRUSTED_BASELINE("Trusted Network Baseline"),
    GATEWAY_ROUTER("Gateway / Router Overview"),
    RELIABILITY_OUTAGES("Connection Reliability"),
    VPN_PRIVACY_SUMMARY("VPN & DNS Privacy Status"),
    INVENTORY_SUMMARY("Device Inventory Overview"),
    SHIZUKU_HELPER("Shizuku MAC Lookup"),
    WATCHLIST_PREVIEW("Pinned Watchlist")
}

@Serializable
data class DashboardPreferences(
    val cardOrder: List<DashboardCardId> = DashboardCardId.entries,
    val disabledCards: Set<DashboardCardId> = emptySet(),
    val collapsedCards: Set<DashboardCardId> = emptySet(),
    val currencySymbol: String = "£"
)

// ============================================================
// SECTION 04 — AUTOMATED INTERNET FAULT FINDER
// ============================================================

@Serializable
enum class FaultClassification(val displayLabel: String) {
    WIFI_DISABLED("Wi-Fi Disabled"),
    WEAK_WIRELESS("Weak Wireless Connection"),
    LOCAL_ADDRESS_PROBLEM("Local Address Assignment Problem"),
    GATEWAY_UNAVAILABLE("Gateway Unavailable"),
    LOCAL_NETWORK_INSTABILITY("Local Network Instability"),
    POSSIBLE_DNS_FAILURE("Possible DNS Failure"),
    POSSIBLE_VPN_ISSUE("Possible VPN Connectivity Issue"),
    CAPTIVE_PORTAL_DETECTED("Captive Portal Detected"),
    POSSIBLE_UPSTREAM_INTERRUPTION("Possible Upstream Internet Interruption"),
    INSUFFICIENT_EVIDENCE("Insufficient Evidence"),
    OPERATING_NORMALLY("Connection Operating Normally")
}

@Serializable
enum class FaultConfidence(val displayLabel: String) {
    HIGH("High"),
    MODERATE("Moderate"),
    LOW("Low")
}

@Serializable
data class FaultObservation(
    val phase: String,
    val label: String,
    val value: String,
    val ok: Boolean?
)

@Serializable
data class FaultFinderReport(
    val id: String,
    val timestampEpochMs: Long,
    val classification: FaultClassification,
    val confidence: FaultConfidence,
    val mostLikelyExplanation: String,
    val alternativeExplanations: List<String>,
    val recommendedActions: List<String>,
    val observations: List<FaultObservation>,
    val relatedArticleIds: List<String> = emptyList(),
    val onlineChecksPerformed: Boolean = false
)

// ============================================================
// SECTION 05 — INTERNET OUTAGE RECORDER
// ============================================================

@Serializable
enum class OutageCategory(val displayLabel: String) {
    CONFIRMED_DEVICE_DISCONNECTION("Confirmed Device Disconnection"),
    ANDROID_VALIDATION_FAILURE("Android Network Validation Failure"),
    VPN_INTERRUPTION("VPN Interruption"),
    WIFI_INTERRUPTION("Wi-Fi Interruption"),
    POSSIBLE_UPSTREAM_INTERRUPTION("Possible Upstream Interruption"),
    MONITORING_UNAVAILABLE("Monitoring Unavailable"),
    PHONE_SWITCHED_OFF("Phone Switched Off"),
    APP_STOPPED("Application Stopped"),
    INSUFFICIENT_EVIDENCE("Insufficient Evidence")
}

@Serializable
enum class BackupDeliveryState(val displayLabel: String) {
    NEVER("No Backup Created"),
    VERIFIED("Written & Verified"),
    WRITTEN_UNVERIFIABLE("Written (Read-Back Unavailable)"),
    CANCELLED("Cancelled"),
    FAILED("Failed"),
    CORRUPT_ON_READBACK("Corrupt on Verification")
}

@Serializable
enum class OutageOutcome(val displayLabel: String) {
    ONGOING("Ongoing"),
    CONFIRMED_RECOVERY("Confirmed Recovery"),
    MONITORING_ENDED("Monitoring Ended (Recovery Unconfirmed)"),
    NETWORK_SWITCHED("Network Switched (Recovery Unconfirmed)"),
    PERMISSION_OR_SYSTEM_INTERRUPTED("Observation Interrupted"),
    REBOOT_INTERRUPTED("Device Rebooted (Recovery Unconfirmed)")
}

@Serializable
data class OutageEvent(
    val id: String,
    val startedAtEpochMs: Long,
    val restoredAtEpochMs: Long? = null,
    val category: OutageCategory,
    val networkProfileName: String? = null,
    val wifiConnectedAtStart: Boolean = false,
    val gatewayIpAtStart: String? = null,
    val vpnActiveAtStart: Boolean = false,
    val validatedAtStart: Boolean = false,
    val rssiDbmAtStart: Int? = null,
    val note: String = "",
    // F6 honest observation tracking (defaulted for lossless v3.0.0 migration)
    val startedElapsedRealtimeMs: Long? = null,
    val bootId: String? = null,
    val lastObservedAtEpochMs: Long? = null,
    val lastObservedElapsedRealtimeMs: Long? = null,
    val monitoringEndedAtEpochMs: Long? = null,
    val monitoringEndedElapsedRealtimeMs: Long? = null,
    val confirmedRecoveredAtEpochMs: Long? = null,
    val confirmedRecoveredElapsedRealtimeMs: Long? = null,
    val outcome: OutageOutcome = OutageOutcome.ONGOING
) {
    /**
     * Effective end of confirmed downtime observation (never extends into unmonitored gaps!).
     */
    fun effectiveObservedEndEpochMs(nowEpochMs: Long = System.currentTimeMillis()): Long {
        return confirmedRecoveredAtEpochMs
            ?: monitoringEndedAtEpochMs
            ?: restoredAtEpochMs
            ?: lastObservedAtEpochMs
            ?: nowEpochMs
    }

    /**
     * Uses monotonic boot elapsed time when both start & end share the same boot session
     * (immune to wall-clock jumps / NTP / DST), falling back to wall-clock UTC epoch millis.
     */
    fun durationMs(nowEpochMs: Long = System.currentTimeMillis(), currentElapsedRealtimeMs: Long? = null, currentBootId: String? = null): Long {
        val startEl = startedElapsedRealtimeMs
        val endEl = confirmedRecoveredElapsedRealtimeMs
            ?: monitoringEndedElapsedRealtimeMs
            ?: lastObservedElapsedRealtimeMs
            ?: if (outcome == OutageOutcome.ONGOING && currentBootId != null && currentBootId == bootId) currentElapsedRealtimeMs else null
        if (startEl != null && endEl != null && endEl >= startEl) {
            return endEl - startEl
        }
        val endWall = effectiveObservedEndEpochMs(nowEpochMs)
        return (endWall - startedAtEpochMs).coerceAtLeast(0L)
    }

    val isRecoveryConfirmed: Boolean
        get() = outcome == OutageOutcome.CONFIRMED_RECOVERY ||
            confirmedRecoveredAtEpochMs != null ||
            (restoredAtEpochMs != null && monitoringEndedAtEpochMs == null && !note.contains("Monitoring stopped", ignoreCase = true))
}

@Serializable
data class MonitoringSessionSpan(
    val id: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long? = null,
    val networkProfileName: String? = null,
    val startedElapsedRealtimeMs: Long? = null,
    val endedElapsedRealtimeMs: Long? = null,
    val bootId: String? = null,
    val startedOffline: Boolean = false,
    // v4.9.18: the last moment monitoring was known to be working, for sessions cut short by a reboot or a closed app
    val lastObservedAtEpochMs: Long? = null,
    val lastObservedElapsedRealtimeMs: Long? = null
)

data class OutageReliabilitySummary(
    val dailyCount: Int,
    val weeklyCount: Int,
    val monthlyCount: Int,
    val totalMonitoredMs: Long,
    val totalObservedDowntimeMs: Long,
    val totalUnknownOrUnmonitoredMs: Long = 0L,
    val windowDurationMs: Long = 0L,
    val observationCoveragePercent: Double? = null,
    val sampleCount: Int = 0,
    val longestInterruptionMs: Long,
    val averageInterruptionMs: Long,
    val longestStableRunMs: Long,
    val reliabilityPercent: Double? // Null when unmonitored (0 ms monitored)
)

// ============================================================
// SECTION 06 & 07 — WI-FI PERFORMANCE LAB & HEATMAP SURVEYS
// ============================================================

@Serializable
enum class GraphPeriod(val displayLabel: String, val windowMs: Long) {
    ONE_MIN("1m", 60_000L),
    FIVE_MIN("5m", 5 * 60_000L),
    FIFTEEN_MIN("15m", 15 * 60_000L),
    ONE_HOUR("1h", 60 * 60_000L),
    TWENTY_FOUR_HOURS("24h", 24 * 60 * 60_000L),
    SEVEN_DAYS("7d", 7L * 24 * 60 * 60_000L),
    THIRTY_DAYS("30d", 30L * 24 * 60 * 60_000L),
    NINETY_DAYS("3mo", 90L * 24 * 60 * 60_000L),
    SIX_MONTHS("6mo", 180L * 24 * 60 * 60_000L),
    TWELVE_MONTHS("12mo", 365L * 24 * 60 * 60_000L)
}

@Serializable
data class WifiSamplePoint(
    val timestampEpochMs: Long,
    val rssiDbm: Int,
    val linkSpeedMbps: Int? = null,
    val frequencyMhz: Int? = null,
    val channel: Int? = null,
    val bssid: String? = null,
    val networkProfileId: String? = null
)

@Serializable
data class WifiRoamingEvent(
    val id: String,
    val timestampEpochMs: Long,
    val fromBssid: String?,
    val toBssid: String?,
    val fromChannel: Int?,
    val toChannel: Int?,
    val ssid: String?
)

@Serializable
data class SurveyProperty(
    val id: String,
    val name: String,
    val floors: List<SurveyFloor> = emptyList(),
    val createdAtEpochMs: Long
)

@Serializable
data class SurveyFloor(
    val id: String,
    val name: String,
    val floorPlanAttachmentId: String? = null
)

@Serializable
data class HeatmapPoint(
    val id: String,
    val propertyId: String,
    val floorId: String,
    val roomName: String,
    val routerPositionLabel: String = "Current Position",
    val xNorm: Float, // 0f..1f normalised position on floor plan
    val yNorm: Float, // 0f..1f
    val avgRssiDbm: Int,
    val minRssiDbm: Int,
    val maxRssiDbm: Int,
    val frequencyMhz: Int? = null,
    val channel: Int? = null,
    val recordedAtEpochMs: Long
)

// ============================================================
// SECTION 08 — VPN & WIREGUARD PRIVACY CENTRE
// ============================================================

@Serializable
enum class VpnOperatingProfileType(val displayLabel: String, val description: String) {
    HOME_DIRECT("Direct connection", "Connect normally through your router. VPN and Private DNS checks are optional."),
    HOME_DEVICE_VPN("Handset VPN", "Check whether Android reports a VPN on this device, with any provider."),
    MANGO_WIREGUARD("Router VPN", "Check your router dashboard to confirm its tunnel. Android cannot verify it."),
    MOBILE_DATA_VPN("Mobile Data With VPN", "Expects Android device VPN active whenever using cellular mobile data."),
    GUEST_WIFI("Guest Wi-Fi", "Check for a handset VPN on guest Wi-Fi."),
    TRAVEL_WIFI("Travel Wi-Fi", "Check for a handset VPN on unfamiliar Wi-Fi.")
}

@Serializable
data class VpnProfileExpectation(
    val profileType: VpnOperatingProfileType = VpnOperatingProfileType.HOME_DIRECT,
    val expectDeviceVpn: Boolean = profileType in setOf(VpnOperatingProfileType.HOME_DEVICE_VPN, VpnOperatingProfileType.MOBILE_DATA_VPN, VpnOperatingProfileType.GUEST_WIFI, VpnOperatingProfileType.TRAVEL_WIFI),
    val expectRouterLevelVpn: Boolean = profileType == VpnOperatingProfileType.MANGO_WIREGUARD,
    val expectPrivateDns: Boolean = false,
    val expectedGatewaySubnetPrefix: String = "",
    val manuallySelected: Boolean = false,
    val notes: String = ""
)

@Serializable
data class VpnConnectionEvent(
    val id: String,
    val timestampEpochMs: Long,
    val connected: Boolean,
    val transportLabel: String,
    val note: String
)

// ============================================================
// SECTION 09 — PERSONAL ANDROID SECURITY ASSESSMENT
// ============================================================

@Serializable
data class HandsetGuidedCheck(
    val id: String,
    val title: String,
    val guidance: String,
    val settingsAction: String,
    val verifiedByOwner: Boolean = false
)

data class HandsetSecurityAssessment(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val securityPatchDate: String,
    val screenLockConfigured: Boolean?,
    val biometricStatusLabel: String,
    val encryptionStatusLabel: String,
    val vpnActive: Boolean,
    val privateDnsLabel: String,
    val developerOptionsEnabled: Boolean?,
    val usbDebuggingEnabled: Boolean?,
    val installSourceLabel: String,
    val lanAuditPermissionsSummary: List<Pair<String, Boolean>>,
    val score: Int,
    val coveragePercent: Int,
    val observations: List<String>,
    val guidedChecks: List<HandsetGuidedCheck>
)

// ============================================================
// SECTION 10 & 11 — PERSONAL ASSET REGISTER & QR INVENTORY
// ============================================================

@Serializable
enum class AssetCategory(val displayLabel: String) {
    ROUTER("Router"),
    TRAVEL_ROUTER("Travel Router"),
    SMARTPHONE("Smartphone"),
    LAPTOP("Laptop"),
    DESKTOP("Desktop"),
    CCTV_CAMERA("CCTV Camera"),
    SMART_TV("Smart Television"),
    NAS("NAS"),
    PRINTER("Printer"),
    SMART_APPLIANCE("Smart Appliance"),
    POWER_BANK("Power Bank"),
    UPS("UPS"),
    NETWORKING_ACCESSORY("Networking Accessory"),
    STORAGE_DEVICE("Storage Device"),
    OTHER("Other Equipment")
}

@Serializable
data class AssetMaintenanceEntry(
    val id: String,
    val dateEpochMs: Long,
    val summary: String
)

@Serializable
data class PersonalAsset(
    val id: String,
    val qrOpaqueId: String, // Random opaque ID e.g. LA-ASSET-7F3A9B2C1D4E (zero sensitive data!)
    val name: String,
    val category: AssetCategory = AssetCategory.OTHER,
    val linkedNetworkDeviceKey: String? = null,
    val manufacturer: String = "",
    val model: String = "",
    val serialNumber: String = "",
    val assetTag: String = "",
    val purchaseDateIso: String = "", // YYYY-MM-DD or DD/MM/YYYY
    val purchasePriceGbp: Double? = null,
    val retailer: String = "",
    val warrantyExpiryIso: String = "",
    val firmwareVersion: String = "",
    val operatingSystem: String = "",
    val room: String = "",
    val owner: String = "",
    val lastInspectionIso: String = "",
    val replacementDateIso: String = "",
    val retired: Boolean = false,
    val notes: String = "",
    val photoAttachmentId: String? = null,
    val receiptAttachmentId: String? = null,
    val maintenanceHistory: List<AssetMaintenanceEntry> = emptyList(),
    val conditionLabel: String = "Good",
    val replacementEstimateGbp: Double? = null,
    val repairHistory: List<AssetMaintenanceEntry> = emptyList(),
    val createdAtEpochMs: Long = 0L
)

// ============================================================
// SECTION 13 — ROUTER MAINTENANCE & CONFIGURATION HISTORY
// ============================================================

@Serializable
data class RouterFirmwareLog(
    val id: String,
    val dateIso: String,
    val versionNote: String,
    val notes: String = ""
)

@Serializable
data class RouterMaintenanceRecord(
    val id: String,
    val routerName: String,
    val profileId: String? = null,
    val manufacturer: String = "",
    val model: String = "",
    val installDateIso: String = "",
    val firmwareVersion: String = "",
    val firmwareReviewDateIso: String = "",
    val firmwareHistory: List<RouterFirmwareLog> = emptyList(),
    // Strictly dates only — NEVER stores actual passwords!
    val adminPasswordChangedDateIso: String = "",
    val wifiPasswordChangedDateIso: String = "",
    val configBackupDateIso: String = "",
    val firewallReviewDateIso: String = "",
    val guestNetworkReviewDateIso: String = "",
    val dnsConfigNotes: String = "",
    val vpnReviewDateIso: String = "",
    val ispName: String = "",
    val broadbandPackage: String = "",
    val contractRenewalDateIso: String = "",
    val monthlyCostGbp: Double? = null,
    val notes: String = "",
    val updatedAtEpochMs: Long = 0L
)

// ============================================================
// SECTION 14 — BROADBAND COST & VALUE TRACKER
// ============================================================

@Serializable
data class BroadbandPriceChange(
    val id: String,
    val effectiveDateIso: String,
    val monthlyPriceGbp: Double,
    val note: String = ""
)

@Serializable
data class BroadbandSpeedSample(
    val id: String,
    val recordedAtEpochMs: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val latencyMs: Double? = null,
    val sourceNote: String = "Manual entry",
    val connectionType: String = "Wi-Fi"
)

@Serializable
data class BroadbandAccount(
    val provider: String = "",
    val packageName: String = "",
    val advertisedDownloadMbps: Double = 0.0,
    val advertisedUploadMbps: Double = 0.0,
    val minimumGuaranteedMbps: Double? = null,
    val monthlyPriceGbp: Double = 0.0,
    val contractStartIso: String = "",
    val contractEndIso: String = "",
    val renewalPriceGbp: Double? = null,
    val priceHistory: List<BroadbandPriceChange> = emptyList(),
    val speedSamples: List<BroadbandSpeedSample> = emptyList()
)

data class BroadbandValueMetrics(
    val annualCostGbp: Double,
    val remainingContractMonths: Int,
    val remainingContractCostGbp: Double,
    val costPerAdvertisedMbpsGbp: Double?,
    val averageMeasuredDownloadMbps: Double?,
    val costPerMeasuredMbpsGbp: Double?,
    val meetsMinimumGuarantee: Boolean?,
    val monitoredReliabilityPercent: Double?
)

// ============================================================
// SECTION 18 — POWER & CONNECTIVITY RESILIENCE
// ============================================================

@Serializable
data class PowerEquipmentItem(
    val id: String,
    val name: String,
    val estimatedWatts: Double,
    val measuredWatts: Double? = null,
    val essential: Boolean = true
) {
    val effectiveWatts: Double get() = measuredWatts ?: estimatedWatts
}

@Serializable
data class BatterySourceItem(
    val id: String,
    val name: String,
    val ratedMah: Int? = null,
    val cellVoltageV: Double = 3.7,
    val ratedWh: Double? = null,
    val typicalEfficiencyPercent: Double = 82.0,
    val isUps: Boolean = false,
    val batteryHealthPercent: Double = 100.0,
    val reservePercent: Double = 0.0
)

data class PowerRuntimeEstimate(
    val totalBatteryEnergyWh: Double,
    val totalEssentialLoadWatts: Double,
    val conservativeHours: Double,
    val typicalHours: Double,
    val optimisticHours: Double,
    val assumptionsNote: String
)

// ============================================================
// SECTION 15 — NOTIFICATION INBOX & EXPANDED MONITORING
// ============================================================

@Serializable
data class NotificationEventItem(
    val id: String,
    val timestampEpochMs: Long,
    val category: String,
    val priority: String = "Normal",
    val title: String,
    val detail: String,
    val reviewed: Boolean = false,
    val dismissed: Boolean = false
)

// ============================================================
// SECTION 21 — APPLICATION SELF-TEST
// ============================================================

data class SelfTestCheckResult(
    val name: String,
    val passed: Boolean,
    val detail: String,
    val durationMs: Long
)

data class SelfTestReport(
    val executedAtEpochMs: Long,
    val allPassed: Boolean,
    val results: List<SelfTestCheckResult>
)
