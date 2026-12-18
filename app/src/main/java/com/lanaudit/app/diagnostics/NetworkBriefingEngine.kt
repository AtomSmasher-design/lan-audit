package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.BriefingPriority
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkBriefingItem
import com.lanaudit.app.model.NetworkBriefingSummary
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageReliabilitySummary
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.TrustClassification
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * LAN Audit v4.9.2 — Situational Network Health Briefing Engine.
 *
 * Synthesises cross-module telemetry (baseline drift, security score, storage encryption,
 * backup verification, VPN posture, Wi-Fi stability, asset warranties, and router maintenance)
 * into a concise, deterministic, prioritised daily briefing — 100% offline.
 */
object NetworkBriefingEngine {

    private const val DAY_MS = 86_400_000L

    data class Inputs(
        val network: NetworkContextInfo,
        val activeProfile: NetworkProfile?,
        val devices: List<DeviceInfo>,
        val comparison: BaselineComparisonResult?,
        val securityAssessment: SecurityAssessment?,
        val vpnEvaluation: VpnPrivacyEvaluation?,
        val outageSummary: OutageReliabilitySummary?,
        val personalAssets: List<PersonalAsset>,
        val routerMaintenance: List<RouterMaintenanceRecord>,
        val lastBackupVerifiedEpochMs: Long?,
        val persistenceBlocked: Boolean,
        val memoryOnlyMode: Boolean,
        val routerVerificationNeedsReview: Boolean,
        val nowEpochMs: Long = System.currentTimeMillis(),
        /** The saved network the phone is on now. [activeProfile] belongs to the device list, which can be from elsewhere. */
        val connectedProfile: NetworkProfile? = activeProfile,
        /** The network the device list came from. */
        val listNetwork: NetworkContextInfo = network
    )

    fun buildBriefing(inputs: Inputs): NetworkBriefingSummary {
        val items = mutableListOf<NetworkBriefingItem>()
        val now = inputs.nowEpochMs
        val today = runCatching { LocalDate.ofEpochDay(now / DAY_MS) }.getOrNull()

        // 1. Storage encryption health (highest priority if impaired)
        if (inputs.persistenceBlocked || inputs.memoryOnlyMode) {
            items += NetworkBriefingItem(
                id = "brief_storage",
                priority = BriefingPriority.ACTION_REQUIRED,
                title = "Encrypted Storage Needs Attention",
                summary = if (inputs.memoryOnlyMode) {
                    "Temporary memory-only mode is active; changes are not written to disk until encrypted storage is restored."
                } else {
                    "Encrypted persistence is paused to protect existing records. Review storage health before modifying data."
                },
                metricBadge = "Storage",
                destination = BriefingDestination.PRIVACY_CENTRE,
                actionLabel = "Open Privacy Centre"
            )
        }

        // 2. Baseline drift & newly observed devices
        val newlyObservedCount = inputs.comparison?.newlyObserved?.size ?: 0
        if (newlyObservedCount > 0) {
            items += NetworkBriefingItem(
                id = "brief_drift_new",
                priority = BriefingPriority.ACTION_REQUIRED,
                title = "$newlyObservedCount Newly Observed Device(s)",
                summary = "Detected device(s) not present in the saved trusted baseline for ${inputs.activeProfile?.name ?: "this network"}. Review and classify as Trusted, Guest, or Requires Review.",
                metricBadge = "+$newlyObservedCount New",
                destination = BriefingDestination.BASELINE,
                actionLabel = "Review Drift"
            )
        } else if (inputs.activeProfile?.baseline == null && inputs.devices.isNotEmpty()) {
            items += NetworkBriefingItem(
                id = "brief_no_baseline",
                priority = BriefingPriority.WATCH,
                title = "No Trusted Baseline Saved",
                summary = "${inputs.devices.size} device(s) discovered on this subnet, but no baseline exists yet to track future changes.",
                metricBadge = "Setup",
                destination = BriefingDestination.BASELINE,
                actionLabel = "Save Baseline"
            )
        }

        // 3. Security assessment high-severity findings
        val sec = inputs.securityAssessment
        if (sec != null && sec.highSeverityCount > 0) {
            items += NetworkBriefingItem(
                id = "brief_sec_high",
                priority = BriefingPriority.ACTION_REQUIRED,
                title = "${sec.highSeverityCount} High-Severity Finding(s)",
                summary = "Security score is ${sec.score}/100 with ${sec.coveragePercent}% assessment coverage. Inspect the evidence and corrective guidance.",
                metricBadge = "${sec.score}/100",
                destination = BriefingDestination.SECURITY_SCORE,
                actionLabel = "Inspect Score"
            )
        }

        // 4. VPN / DNS privacy expectation deviations
        val vpnDevs = inputs.vpnEvaluation?.deviations.orEmpty()
        if (vpnDevs.isNotEmpty()) {
            items += NetworkBriefingItem(
                id = "brief_vpn_dev",
                priority = BriefingPriority.ACTION_REQUIRED,
                title = "VPN / Privacy Posture Deviation",
                summary = vpnDevs.first(),
                metricBadge = "${vpnDevs.size} Alert(s)",
                destination = BriefingDestination.VPN_PRIVACY,
                actionLabel = "Open VPN Centre"
            )
        }

        // 5. Captive portal / unfamiliar Wi-Fi readiness prompt
        if (inputs.network.isCaptivePortal || (inputs.network.isWifiConnected && inputs.connectedProfile == null)) {
            items += NetworkBriefingItem(
                id = "brief_travel",
                priority = if (inputs.network.isCaptivePortal) BriefingPriority.ACTION_REQUIRED else BriefingPriority.WATCH,
                title = if (inputs.network.isCaptivePortal) "Captive Portal Detected" else "Unrecognised Wi-Fi Network",
                summary = "Run the Travel & Untrusted Wi-Fi Readiness Companion to confirm VPN, Private DNS, and screen-lock posture.",
                metricBadge = "Travel Guard",
                destination = BriefingDestination.TRAVEL_READINESS,
                actionLabel = "Check Readiness"
            )
        }

        // 6. Router identity verification requires review
        if (inputs.routerVerificationNeedsReview) {
            items += NetworkBriefingItem(
                id = "brief_router_review",
                priority = BriefingPriority.WATCH,
                title = "Router Verification Requires Confirmation",
                summary = "Router identity changed or migrated checks require owner confirmation for this gateway.",
                metricBadge = "Gateway",
                destination = BriefingDestination.ROUTER,
                actionLabel = "Review Router"
            )
        }

        // 7. Unknown / Review devices count
        val reviewOrUnknown = inputs.devices.count {
            it.trust == TrustClassification.UNKNOWN || it.trust == TrustClassification.REQUIRES_REVIEW
        }
        if (reviewOrUnknown > 0 && newlyObservedCount == 0) {
            items += NetworkBriefingItem(
                id = "brief_unknown_devs",
                priority = BriefingPriority.WATCH,
                title = "$reviewOrUnknown Device(s) Unclassified",
                summary = "Assign trust states and rooms to keep your inventory and Subnet IPAM plan accurate.",
                metricBadge = "$reviewOrUnknown Pending",
                destination = BriefingDestination.DEVICES,
                actionLabel = "Manage Devices"
            )
        }

        // 8. Verified encrypted backup freshness (>30 days or never)
        val backupAgeDays = inputs.lastBackupVerifiedEpochMs?.let { ((now - it).coerceAtLeast(0L) / DAY_MS).toInt() }
        if (backupAgeDays == null || backupAgeDays >= 30) {
            items += NetworkBriefingItem(
                id = "brief_backup",
                priority = BriefingPriority.WATCH,
                title = if (backupAgeDays == null) "No Verified Portable Backup" else "Encrypted Backup Is $backupAgeDays Days Old",
                summary = "Export a verified LAB4 passphrase backup to protect baselines, surveys, and encrypted attachments.",
                metricBadge = if (backupAgeDays == null) "Never" else "${backupAgeDays}d",
                destination = BriefingDestination.BACKUPS,
                actionLabel = "Create Backup"
            )
        }

        // 9. Outage reliability drop (<99.0% over observed period)
        val rel = inputs.outageSummary?.reliabilityPercent
        if (rel != null && rel < 99.0) {
            items += NetworkBriefingItem(
                id = "brief_reliability",
                priority = BriefingPriority.WATCH,
                title = "Observed Connectivity Reliability ${"%.2f".format(rel)}%",
                summary = "Recent interruptions were recorded during active monitoring. Review the outage log or run the Internet Down playbook.",
                metricBadge = "${"%.1f".format(rel)}%",
                destination = BriefingDestination.PLAYBOOKS,
                actionLabel = "Open Playbooks"
            )
        }

        // 10. Expiring equipment warranties within 60 days
        if (today != null) {
            val expiringAssets = inputs.personalAssets.filter { asset ->
                val exp = parseIsoDateSafe(asset.warrantyExpiryIso)
                if (exp == null) false
                else {
                    val days = ChronoUnit.DAYS.between(today, exp)
                    days in 0..60
                }
            }
            if (expiringAssets.isNotEmpty()) {
                items += NetworkBriefingItem(
                    id = "brief_warranties",
                    priority = BriefingPriority.WATCH,
                    title = "${expiringAssets.size} Asset Warranty Expiring Soon",
                    summary = "${expiringAssets.first().name} expires on ${expiringAssets.first().warrantyExpiryIso}. Check stored receipt and coverage.",
                    metricBadge = "≤60d",
                    destination = BriefingDestination.ASSETS,
                    actionLabel = "Open Register"
                )
            }

            // 11. Router firmware review older than 90 days
            val staleRouters = inputs.routerMaintenance.filter { rec ->
                val reviewed = parseIsoDateSafe(rec.firmwareReviewDateIso)
                reviewed != null && ChronoUnit.DAYS.between(reviewed, today) > 90
            }
            if (staleRouters.isNotEmpty()) {
                items += NetworkBriefingItem(
                    id = "brief_router_maint",
                    priority = BriefingPriority.WATCH,
                    title = "Router Firmware Review Due",
                    summary = "${staleRouters.first().routerName} was last reviewed on ${staleRouters.first().firmwareReviewDateIso} (>90 days ago).",
                    metricBadge = "Maintenance",
                    destination = BriefingDestination.ROUTER,
                    actionLabel = "Check Maintenance"
                )
            }
        }

        // 12. Weak live Wi-Fi signal
        val rssi = inputs.network.rssiDbm
        if (inputs.network.isWifiConnected && rssi != null && rssi < -75) {
            items += NetworkBriefingItem(
                id = "brief_weak_wifi",
                priority = BriefingPriority.WATCH,
                title = "Weak Live Wi-Fi Signal ($rssi dBm)",
                summary = "Signal below -75 dBm increases retries and latency. Use the RF AP Placement Simulator to test better access point locations.",
                metricBadge = "$rssi dBm",
                destination = BriefingDestination.WIFI_DIAGNOSTICS,
                actionLabel = "Open Wi-Fi Lab"
            )
        }

        // If everything looks crisp, add reassuring honest All Clear summary items
        if (items.none { it.priority == BriefingPriority.ACTION_REQUIRED }) {
            if (sec != null) {
                items += NetworkBriefingItem(
                    id = "brief_clear_sec",
                    priority = BriefingPriority.ALL_CLEAR,
                    title = "No Confirmed High-Severity Findings",
                    summary = "Current security score is ${sec.score}/100 across ${sec.coveragePercent}% verified coverage.",
                    metricBadge = "${sec.score}/100",
                    destination = BriefingDestination.SECURITY_SCORE,
                    actionLabel = "View Breakdown"
                )
            }
            if (inputs.devices.isNotEmpty()) {
                items += NetworkBriefingItem(
                    id = "brief_clear_ipam",
                    priority = BriefingPriority.ALL_CLEAR,
                    title = "Subnet & IPAM Map Ready",
                    summary = "${inputs.devices.size} live device(s) mapped on ${inputs.listNetwork.subnetCidr ?: "local subnet"}. Inspect free ranges and plan static reservations.",
                    metricBadge = "IPAM",
                    destination = BriefingDestination.SUBNET_IPAM,
                    actionLabel = "Open IPAM"
                )
            }
        }

        val sorted = items.sortedBy { it.priority.ordinal }
        val actionCount = sorted.count { it.priority == BriefingPriority.ACTION_REQUIRED }
        val watchCount = sorted.count { it.priority == BriefingPriority.WATCH }
        val clearCount = sorted.count { it.priority == BriefingPriority.ALL_CLEAR }

        val headline = when {
            actionCount > 0 -> "$actionCount Action Item(s) Require Attention"
            watchCount > 0 -> "Network Stable • $watchCount Advisory Item(s)"
            else -> "All Monitored Checks Clear"
        }
        val subheadline = buildString {
            append(
                inputs.activeProfile?.name
                    ?: inputs.listNetwork.wifiSsid
                    ?: if (inputs.listNetwork.isWifiConnected) "Local Wi-Fi / LAN" else "Offline / Local Workspace"
            )
            if (inputs.listNetwork.subnetCidr != null) append(" • ${inputs.listNetwork.subnetCidr}")
            if (inputs.devices.isNotEmpty()) append(" • ${inputs.devices.size} observed")
        }

        return NetworkBriefingSummary(
            headline = headline,
            subheadline = subheadline,
            actionCount = actionCount,
            watchCount = watchCount,
            clearCount = clearCount,
            items = sorted
        )
    }

    private fun parseIsoDateSafe(raw: String): LocalDate? {
        if (raw.isBlank()) return null
        return runCatching { LocalDate.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }
}
