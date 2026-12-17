package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.TrustClassification

data class PlaybookStep(
    val id: String,
    val title: String,
    val guidance: String,
    val destination: BriefingDestination? = null,
    val destinationLabel: String? = null,
    val autoDetected: Boolean = false,
    val autoReason: String? = null,
    val manuallyCompleted: Boolean = false
) {
    val isDone: Boolean get() = autoDetected || manuallyCompleted
}

data class EvaluatedPlaybook(
    val id: String,
    val title: String,
    val category: String,
    val summary: String,
    val steps: List<PlaybookStep>
) {
    val completedCount: Int get() = steps.count { it.isDone }
    val totalCount: Int get() = steps.size
    val progressFraction: Float get() = if (totalCount == 0) 0f else completedCount.toFloat() / totalCount.toFloat()
}

/**
 * LAN Audit v4.9.2 — Executable Offline Network Playbooks Engine.
 *
 * Turns static troubleshooting theory into 6 live, state-aware interactive runbooks
 * that automatically recognise already-satisfied conditions from local app state,
 * persist manual completion steps, deep-link into live tools, and export summaries.
 */
object InteractivePlaybookEngine {

    data class LiveContext(
        val network: NetworkContextInfo,
        val activeProfile: NetworkProfile?,
        val devices: List<DeviceInfo>,
        val privacySettings: AppPrivacySettings,
        val lastBackupVerifiedEpochMs: Long?,
        val outageEvents: List<OutageEvent>,
        val routerMaintenance: List<RouterMaintenanceRecord>,
        val powerEquipment: List<PowerEquipmentItem>,
        val completedStepIds: Set<String>,
        val nowEpochMs: Long = System.currentTimeMillis()
    )

    fun evaluateAll(ctx: LiveContext): List<EvaluatedPlaybook> = listOf(
        buildInternetDownPlaybook(ctx),
        buildNewRouterHardeningPlaybook(ctx),
        buildTravelWifiPlaybook(ctx),
        buildIotCameraIsolationPlaybook(ctx),
        buildIspEvidencePlaybook(ctx),
        buildPowerOutageDrillPlaybook(ctx)
    )

    private fun step(
        ctx: LiveContext,
        id: String,
        title: String,
        guidance: String,
        dest: BriefingDestination? = null,
        destLabel: String? = null,
        autoCondition: Boolean = false,
        autoNote: String? = null
    ) = PlaybookStep(
        id = id,
        title = title,
        guidance = guidance,
        destination = dest,
        destinationLabel = destLabel,
        autoDetected = autoCondition,
        autoReason = if (autoCondition) autoNote else null,
        manuallyCompleted = id in ctx.completedStepIds
    )

    private fun buildInternetDownPlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_internet_down",
        title = "Internet Down — Structured Triage",
        category = "Reliability",
        summary = "Isolate handset, Wi-Fi, local gateway, DNS, and VPN faults systematically before restarting hardware or contacting your ISP.",
        steps = listOf(
            step(
                ctx, "pb_id_1", "Confirm Wi-Fi link & local IPv4 address",
                "Verify the handset has an active Wi-Fi association and a valid private RFC-1918 IP address.",
                BriefingDestination.WIFI_DIAGNOSTICS, "Open Wi-Fi Lab",
                autoCondition = ctx.network.isWifiConnected && !ctx.network.localIp.isNullOrBlank(),
                autoNote = "Detected live Wi-Fi IP ${ctx.network.localIp}"
            ),
            step(
                ctx, "pb_id_2", "Check gateway reachability & local latency",
                "Run the bounded local gateway ping/jitter test. High packet loss locally points to Wi-Fi interference or router congestion rather than your ISP.",
                BriefingDestination.WIFI_DIAGNOSTICS, "Run Fault Finder",
                autoCondition = !ctx.network.gatewayIp.isNullOrBlank() && ctx.network.isValidated,
                autoNote = "Gateway ${ctx.network.gatewayIp} active and Android network validated"
            ),
            step(
                ctx, "pb_id_3", "Check VPN & Private DNS configuration",
                "A stalled VPN tunnel or unreachable Private DNS hostname can mimic a full broadband outage while local LAN access still works.",
                BriefingDestination.VPN_PRIVACY, "Check VPN & DNS"
            ),
            step(
                ctx, "pb_id_4", "Verify modem/ONT lights & capture an Incident Snapshot",
                "Record a local timestamped incident note before rebooting the ONT/router so outage duration is accurately preserved."
            )
        )
    )

    private fun buildNewRouterHardeningPlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_router_harden",
        title = "New Router Hardening Checklist",
        category = "Security",
        summary = "Baseline a newly installed or factory-reset router and lock down wireless, DNS, and remote administration settings.",
        steps = listOf(
            step(
                ctx, "pb_rh_1", "Change factory administrator password & disable remote WAN login",
                "Use a unique long administrator passphrase stored in your password manager (never inside LAN Audit) and disable WAN-side HTTP/HTTPS admin.",
                BriefingDestination.ROUTER, "Open Router Audit"
            ),
            step(
                ctx, "pb_rh_2", "Confirm WPA3 or WPA2-AES wireless encryption",
                "Avoid legacy WEP, TKIP, and open networks. Disable WPS unless temporarily required.",
                BriefingDestination.ROUTER, "Check Wi-Fi Security",
                autoCondition = ctx.network.wifiSecurityLabel?.let { it.contains("WPA3", true) || it.contains("WPA2", true) } == true,
                autoNote = "Observed ${ctx.network.wifiSecurityLabel}"
            ),
            step(
                ctx, "pb_rh_3", "Save a Trusted Network Baseline",
                "Run a full authorised LAN scan once known devices are connected and lock in your baseline profile.",
                BriefingDestination.BASELINE, "Save Baseline",
                autoCondition = TravelReadinessEngine.matchesBaseline(ctx.network, ctx.activeProfile),
                autoNote = "Baseline saved for ${ctx.activeProfile?.name}"
            ),
            step(
                ctx, "pb_rh_4", "Log router firmware & configuration backup date",
                "Record the firmware version and export a router config backup to offline storage.",
                BriefingDestination.ROUTER, "Open Maintenance",
                autoCondition = ctx.routerMaintenance.any { it.firmwareVersion.isNotBlank() && it.configBackupDateIso.isNotBlank() },
                autoNote = "Router maintenance record logged"
            ),
            step(
                ctx, "pb_rh_5", "Export a verified LAB4 LAN Audit backup",
                "Keep an encrypted copy of your freshly hardened baseline off-handset.",
                BriefingDestination.BACKUPS, "Open Backups",
                autoCondition = ctx.lastBackupVerifiedEpochMs != null && (ctx.nowEpochMs - ctx.lastBackupVerifiedEpochMs) < 30L * 86_400_000L,
                autoNote = "Verified backup within last 30 days"
            )
        )
    )

    private fun buildTravelWifiPlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_travel_wifi",
        title = "Travel & Hotel Wi-Fi Safe Setup",
        category = "Privacy",
        summary = "Harden your handset or travel router before conducting sensitive work on unfamiliar Wi-Fi networks.",
        steps = listOf(
            step(
                ctx, "pb_tw_1", "Run Travel Readiness Companion",
                "Check captive portal state, Private DNS strictness, VPN transport, and app-lock posture.",
                BriefingDestination.TRAVEL_READINESS, "Open Travel Guard"
            ),
            step(
                ctx, "pb_tw_2", "Enable handset VPN or connect via upstream WireGuard travel router",
                "Select the matching VPN operating profile so LAN Audit accurately tracks expected tunnel posture.",
                BriefingDestination.VPN_PRIVACY, "Open VPN Centre",
                autoCondition = ctx.network.vpnActive,
                autoNote = "Handset VPN transport active"
            ),
            step(
                ctx, "pb_tw_3", "Enable App Lock & Screenshot Protection",
                "Prevent accidental exposure of network inventories in Android Recents while travelling.",
                BriefingDestination.PRIVACY_CENTRE, "Open Privacy Centre",
                autoCondition = ctx.privacySettings.biometricLockEnabled && ctx.privacySettings.screenshotProtectionEnabled,
                autoNote = "Biometric lock & FLAG_SECURE both enabled"
            ),
            step(
                ctx, "pb_tw_4", "Keep Master External Diagnostic Kill-Switch ON unless needed",
                "Ensure zero unsolicited outbound diagnostic requests occur on untrusted networks.",
                BriefingDestination.PRIVACY_CENTRE, "Check Kill-Switch",
                autoCondition = ctx.privacySettings.masterBlockAllExternalChecks,
                autoNote = "Master external kill-switch enabled"
            )
        )
    )

    private fun buildIotCameraIsolationPlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_iot_iso",
        title = "CCTV Camera & IoT Isolation Audit",
        category = "Segmentation",
        summary = "Audit smart cameras and IoT appliances on your LAN, document static IP zones, and confirm network separation.",
        steps = listOf(
            step(
                ctx, "pb_ic_1", "Identify & classify all cameras and IoT devices",
                "Ensure every detected camera or smart appliance is labelled with room, trust state, and checklist review.",
                BriefingDestination.DEVICES, "Open Devices",
                autoCondition = ctx.devices.any { it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.IOT } &&
                    ctx.devices.filter { it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.IOT }
                        .all { it.trust != TrustClassification.UNKNOWN },
                autoNote = "All observed cameras/IoT classified"
            ),
            step(
                ctx, "pb_ic_2", "Assign IoT devices to a dedicated subnet zone (.50–.99) or isolated Guest/VLAN",
                "Use the Subnet & IPAM Planner to review address layout and plan DHCP reservations.",
                BriefingDestination.SUBNET_IPAM, "Open Subnet IPAM"
            ),
            step(
                ctx, "pb_ic_3", "Disable UPnP & verify zero unwanted port forwards",
                "Confirm cameras are not exposed directly to the public internet and require vendor 2FA.",
                BriefingDestination.ROUTER, "Review Router Checklist"
            )
        )
    )

    private fun buildIspEvidencePlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_isp_dossier",
        title = "ISP Fault Evidence Dossier",
        category = "Broadband",
        summary = "Assemble objective, timestamped evidence of recurring broadband interruptions before raising a provider ticket.",
        steps = listOf(
            step(
                ctx, "pb_isp_1", "Log interruption periods with honest monitoring coverage",
                "Keep passive outage recording running during affected periods so unmonitored time is excluded transparently.",
                autoCondition = ctx.outageEvents.isNotEmpty(),
                autoNote = "${ctx.outageEvents.size} outage event(s) recorded"
            ),
            step(
                ctx, "pb_isp_2", "Rule out local Wi-Fi dead zones via Gateway Latency & Signal Survey",
                "Verify local gateway latency stays low (<5 ms typical on healthy Wi-Fi) while internet validation fails.",
                BriefingDestination.WIFI_DIAGNOSTICS, "Open Wi-Fi Lab"
            ),
            step(
                ctx, "pb_isp_3", "Export A4 ISP Reliability Dossier PDF (or Redacted Diagnostics)",
                "Attach the honest, coverage-labelled PDF summary to your ISP support case."
            )
        )
    )

    private fun buildPowerOutageDrillPlaybook(ctx: LiveContext) = EvaluatedPlaybook(
        id = "pb_power_drill",
        title = "Power Outage & Connectivity Recovery Drill",
        category = "Resilience",
        summary = "Prepare battery backup sizing for essential networking hardware and verify clean post-outage recovery.",
        steps = listOf(
            step(
                ctx, "pb_pd_1", "Record wattage for ONT/modem, router, and battery Wh capacity",
                "Use realistic conversion efficiency (typically 75–85%) rather than raw mAh figures.",
                autoCondition = ctx.powerEquipment.isNotEmpty(),
                autoNote = "${ctx.powerEquipment.size} essential device(s) logged"
            ),
            step(
                ctx, "pb_pd_2", "Verify clean mobile hotspot / travel router failover procedure",
                "Remember that powering your home router does not guarantee upstream street-cabinet power."
            ),
            step(
                ctx, "pb_pd_3", "Post-recovery: compare live subnet against Trusted Baseline",
                "Confirm all critical cameras, NAS units, and access points rejoined cleanly after power returns.",
                BriefingDestination.BASELINE, "Compare Baseline"
            )
        )
    )

    fun formatSummaryText(playbook: EvaluatedPlaybook): String = buildString {
        appendLine("LAN AUDIT — PLAYBOOK COMPLETION SUMMARY")
        appendLine("Playbook: ${playbook.title} (${playbook.category})")
        appendLine("Progress: ${playbook.completedCount}/${playbook.totalCount} steps complete")
        appendLine()
        playbook.steps.forEachIndexed { i, st ->
            val mark = when {
                st.autoDetected -> "[AUTO]"
                st.manuallyCompleted -> "[DONE]"
                else -> "[OPEN]"
            }
            appendLine("${i + 1}. $mark ${st.title}")
            if (!st.autoReason.isNullOrBlank()) appendLine("   Evidence: ${st.autoReason}")
        }
    }
}
