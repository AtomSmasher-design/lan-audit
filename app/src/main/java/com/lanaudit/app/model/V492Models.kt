package com.lanaudit.app.model

import kotlinx.serialization.Serializable

/**
 * LAN Audit v4.9.2 MASTER — Flagship Models (Schema v6).
 *
 * All persisted fields in [PersistedAuditStore] carry safe empty defaults so
 * v1–v5 stores and LAB2–LAB4 backups migrate losslessly to Schema v6.
 */

@Serializable
enum class SubnetZone(val displayLabel: String, val rangeHint: String) {
    GATEWAY("Gateway / Router", ".1"),
    INFRASTRUCTURE("Infrastructure & APs", ".2–.19"),
    SERVERS_PRINTERS("NAS, Servers & Printers", ".20–.49"),
    CAMERAS_IOT("Cameras & IoT", ".50–.99"),
    CLIENT_DHCP("Dynamic Client DHCP", ".100–.220"),
    RESERVED_STATIC("Reserved / Lab", ".221–.254"),
    UNALLOCATED("Unallocated", "Free")
}

@Serializable
data class IpAllocationNote(
    val ipAddress: String,
    val label: String,
    val zone: SubnetZone = SubnetZone.RESERVED_STATIC,
    val notes: String = "",
    val updatedAtEpochMs: Long = 0L
)

@Serializable
enum class WallMaterial(val displayLabel: String, val attenuationDb: Double) {
    DRYWALL_PLASTERBOARD("Plasterboard / Drywall (-3 dB)", 3.0),
    GLASS_WOOD("Wood / Glass Door (-4 dB)", 4.0),
    BRICK_MASONRY("Brick / Masonry (-8 dB)", 8.0),
    REINFORCED_CONCRETE("Reinforced Concrete (-14 dB)", 14.0)
}

@Serializable
data class VirtualFloorWall(
    val id: String,
    val propertyId: String,
    val floorId: String,
    val x1Norm: Float,
    val y1Norm: Float,
    val x2Norm: Float,
    val y2Norm: Float,
    val material: WallMaterial = WallMaterial.BRICK_MASONRY
)

@Serializable
data class ProposedApNode(
    val id: String,
    val propertyId: String,
    val floorId: String,
    val label: String,
    val xNorm: Float,
    val yNorm: Float,
    val txReferenceDbmAt1m: Float = -34f,
    val bandLabel: String = "5 GHz"
)

enum class BriefingPriority(val displayLabel: String) {
    ACTION_REQUIRED("Action Required"),
    WATCH("Watch"),
    ALL_CLEAR("All Clear")
}

enum class BriefingDestination {
    BASELINE,
    ROUTER,
    SECURITY_SCORE,
    DEVICES,
    WIFI_DIAGNOSTICS,
    VPN_PRIVACY,
    BACKUPS,
    ASSETS,
    PRIVACY_CENTRE,
    PLAYBOOKS,
    SUBNET_IPAM,
    TRAVEL_READINESS
}

data class NetworkBriefingItem(
    val id: String,
    val priority: BriefingPriority,
    val title: String,
    val summary: String,
    val metricBadge: String,
    val destination: BriefingDestination,
    val actionLabel: String
)

data class NetworkBriefingSummary(
    val headline: String,
    val subheadline: String,
    val actionCount: Int,
    val watchCount: Int,
    val clearCount: Int,
    val items: List<NetworkBriefingItem>
)

data class PortDriftEvent(
    val port: Int,
    val serviceName: String,
    val firstSeenEpochMs: Long,
    val lastSeenEpochMs: Long,
    val currentlyOpen: Boolean,
    val observationCount: Int
)

data class DevicePulseProfile(
    val deviceKey: String,
    val presencePercent: Int,
    val observedAudits: Int,
    val eligibleAudits: Int,
    val distinctIps: List<String>,
    val ipChurnCount: Int,
    val ipStabilityLabel: String,
    val macRandomisedOrRotating: Boolean,
    val macBehaviourNote: String,
    val portDriftEvents: List<PortDriftEvent>,
    val observedProfiles: List<String>,
    val summaryLine: String
)

enum class TravelReadinessVerdict(val displayLabel: String) {
    READY("Ready for Untrusted Wi-Fi"),
    CAUTION("Review Before Sensitive Use"),
    HARDEN_FIRST("Harden Configuration First")
}

data class TravelReadinessCheck(
    val id: String,
    val title: String,
    val passed: Boolean,
    val warningOnly: Boolean,
    val statusLabel: String,
    val detail: String,
    val destination: BriefingDestination? = null
)

data class TravelReadinessReport(
    val verdict: TravelReadinessVerdict,
    val scorePercent: Int,
    val passedCount: Int,
    val totalChecks: Int,
    val summary: String,
    val checks: List<TravelReadinessCheck>
)
