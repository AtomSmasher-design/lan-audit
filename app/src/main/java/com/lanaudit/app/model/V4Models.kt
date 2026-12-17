package com.lanaudit.app.model

import kotlinx.serialization.Serializable

// ============================================================
// V4.0.0 MASTER MODELS — INCIDENT RECORDER, BATTERY MODES & ACCESSIBILITY
// ============================================================

@Serializable
enum class MonitoringBatteryMode(val displayLabel: String, val description: String) {
    STANDARD("Standard", "Passive OS network callbacks whenever monitoring is active."),
    BATTERY_SAVER("Battery Saver", "Pauses non-essential alert notifications when battery is below threshold."),
    CHARGING_PREFERRED("Charging Preferred", "Prioritises detailed diagnostics while charging; minimal overhead on battery."),
    MANUAL_ONLY("Manual Only", "No background monitoring callbacks; record diagnostics only when manually triggered.")
}

@Serializable
data class IncidentRecord(
    val id: String,
    val capturedAtEpochMs: Long,
    val title: String,
    val networkProfileName: String? = null,
    val transportBefore: String = "Unknown",
    val transportAfter: String = "Unknown",
    val gatewayIp: String? = null,
    val dnsServers: List<String> = emptyList(),
    val privateDnsMode: String = "Unknown",
    val vpnActive: Boolean = false,
    val rssiDbm: Int? = null,
    val batteryPercent: Int? = null,
    val isCharging: Boolean? = null,
    val gatewayAvgLatencyMs: Double? = null,
    val gatewayPacketLossPercent: Double? = null,
    val faultClassificationLabel: String = "Manual Snapshot",
    val recoveryEvidence: String = "",
    val notes: String = ""
)

@Serializable
data class AccessibilityPreferences(
    val highContrastMode: Boolean = false,
    val reducedMotion: Boolean = false,
    val largeTargetsEnabled: Boolean = false
)

data class PeriodDeltaComparison(
    val metricLabel: String,
    val unit: String,
    val currentPeriodAvg: Double?,
    val previousPeriodAvg: Double?,
    val delta: Double?,
    val currentSampleCount: Int,
    val previousSampleCount: Int
)

data class SurveyDeltaRow(
    val roomName: String,
    val beforeAvgDbm: Int,
    val afterAvgDbm: Int,
    val deltaDb: Int,
    val interpretation: String
)

data class BroadbandSpeedStats(
    val sampleCount: Int,
    val wiredCount: Int,
    val wifiCount: Int,
    val medianDownMbps: Double?,
    val meanDownMbps: Double?,
    val minDownMbps: Double?,
    val maxDownMbps: Double?,
    val variationStdDevMbps: Double?,
    val wiredMeanDownMbps: Double?,
    val wifiMeanDownMbps: Double?
)
