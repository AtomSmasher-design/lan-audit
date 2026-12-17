package com.lanaudit.app.data

import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.CategoryScoreSummary
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.FindingSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.ScoreCategory
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SecurityFinding
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.VerificationState
import kotlin.math.roundToInt

data class ScoringWeights(
    val routerConfiguration: Int = 30,
    val wifiSecurity: Int = 20,
    val deviceManagement: Int = 20,
    val networkConfiguration: Int = 15,
    val privacyAndDns: Int = 15
) {
    init {
        require(routerConfiguration + wifiSecurity + deviceManagement + networkConfiguration + privacyAndDns == 100) {
            "Scoring weights must total 100."
        }
    }

    fun weightFor(category: ScoreCategory): Int = when (category) {
        ScoreCategory.ROUTER_CONFIGURATION -> routerConfiguration
        ScoreCategory.WIFI_SECURITY -> wifiSecurity
        ScoreCategory.DEVICE_MANAGEMENT -> deviceManagement
        ScoreCategory.NETWORK_CONFIGURATION -> networkConfiguration
        ScoreCategory.PRIVACY_AND_DNS -> privacyAndDns
    }
}

/**
 * Transparent, explainable home-network security scoring engine.
 *
 * Principles:
 * - Score (0–100) and Assessment Coverage (0–100%) are calculated separately.
 * - Missing Android permissions NEVER deduct score points; they reduce assessment coverage.
 * - Unknown / unverified manual settings NEVER receive full marks; they reduce assessment coverage
 *   and appear as pending manual verifications.
 * - Every deduction is backed by explicit evidence, explanation, severity, and remediation.
 */
object SecurityScoringEngine {

    private data class CheckResult(
        val category: ScoreCategory,
        val weightShare: Double,
        val assessed: Boolean,
        val earnedFraction: Double, // 0.0..1.0 when assessed
        val finding: SecurityFinding? = null,
        val awaitsManualVerification: Boolean = false
    )

    fun evaluate(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        routerChecklistCheckedIds: Set<String>,
        baselineExists: Boolean,
        baselineComparison: BaselineComparisonResult?,
        weights: ScoringWeights = ScoringWeights(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): SecurityAssessment {
        val checks = mutableListOf<CheckResult>()
        val gateway = devices.firstOrNull { it.isGateway }

        // ============================================================
        // 1. ROUTER CONFIGURATION (default 30%)
        // ============================================================
        val routerManualChecks = listOf(
            Triple("gw_admin_pass", "Unique router administrator password", 0.20),
            Triple("gw_factory_replaced", "Factory router password replaced", 0.15),
            Triple("gw_firmware", "Router firmware reviewed and updated", 0.20),
            Triple("gw_remote_mgmt", "Remote WAN administration disabled", 0.15),
            Triple("gw_wps", "WPS disabled where unnecessary", 0.10),
            Triple("gw_firewall", "Router firewall configuration reviewed", 0.10)
        )

        for ((id, label, share) in routerManualChecks) {
            val verified = id in routerChecklistCheckedIds
            if (verified) {
                checks.add(
                    CheckResult(
                        category = ScoreCategory.ROUTER_CONFIGURATION,
                        weightShare = share,
                        assessed = true,
                        earnedFraction = 1.0
                    )
                )
            } else {
                // Unknown / awaiting manual verification: reduces coverage, does NOT fabricate failure or full marks
                checks.add(
                    CheckResult(
                        category = ScoreCategory.ROUTER_CONFIGURATION,
                        weightShare = share,
                        assessed = false,
                        earnedFraction = 0.0,
                        awaitsManualVerification = true,
                        finding = SecurityFinding(
                            id = "manual_$id",
                            category = ScoreCategory.ROUTER_CONFIGURATION,
                            title = "$label — awaiting manual verification",
                            evidence = "Android cannot read router internal settings directly.",
                            explanation = "This setting has not yet been manually verified on the Router Security Dashboard.",
                            severity = FindingSeverity.UNKNOWN,
                            pointsDeducted = 0,
                            maxCategoryPoints = weights.routerConfiguration,
                            recommendation = "Sign into your router admin page and verify this setting, then tick it in Router Audit.",
                            verificationMethod = "Manual verification by network owner",
                            verificationState = VerificationState.UNKNOWN,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
            }
        }

        // Router UPnP / Telnet observed check (10% of router category)
        if (gateway != null) {
            val gwPorts = gateway.openPorts.map { it.port }.toSet()
            val hasTelnet = 23 in gwPorts
            val hasUpnpIgd = gateway.ssdpInfo != null
            val upnpReviewed = "gw_upnp" in routerChecklistCheckedIds

            when {
                hasTelnet -> checks.add(
                    CheckResult(
                        category = ScoreCategory.ROUTER_CONFIGURATION,
                        weightShare = 0.10,
                        assessed = true,
                        earnedFraction = 0.0,
                        finding = SecurityFinding(
                            id = "gw_telnet_open",
                            category = ScoreCategory.ROUTER_CONFIGURATION,
                            title = "Telnet administration port (23) observed on gateway",
                            evidence = "TCP port 23 accepted a connection on ${gateway.ip}.",
                            explanation = "Telnet transmits credentials in plaintext and is frequently targeted on home routers.",
                            severity = FindingSeverity.HIGH,
                            pointsDeducted = (weights.routerConfiguration * 0.10).roundToInt().coerceAtLeast(3),
                            maxCategoryPoints = weights.routerConfiguration,
                            recommendation = "Disable Telnet in your router settings immediately and use HTTPS or SSH instead.",
                            verificationMethod = "Local LAN TCP reachability check",
                            verificationState = VerificationState.OBSERVED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
                hasUpnpIgd && !upnpReviewed -> checks.add(
                    CheckResult(
                        category = ScoreCategory.ROUTER_CONFIGURATION,
                        weightShare = 0.10,
                        assessed = true,
                        earnedFraction = 0.4,
                        finding = SecurityFinding(
                            id = "gw_upnp_active",
                            category = ScoreCategory.ROUTER_CONFIGURATION,
                            title = "UPnP / SSDP observed on gateway",
                            evidence = "SSDP response received from ${gateway.ip} (${gateway.ssdpInfo?.serverHeader ?: "UPnP advertised"}).",
                            explanation = "UPnP allows local devices to request automatic external port forwards without explicit owner approval.",
                            severity = FindingSeverity.MEDIUM,
                            pointsDeducted = (weights.routerConfiguration * 0.06).roundToInt().coerceAtLeast(2),
                            maxCategoryPoints = weights.routerConfiguration,
                            recommendation = "Disable UPnP on the router admin page unless specifically required, or confirm active mappings.",
                            verificationMethod = "Local SSDP multicast discovery",
                            verificationState = VerificationState.OBSERVED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
                else -> checks.add(
                    CheckResult(
                        category = ScoreCategory.ROUTER_CONFIGURATION,
                        weightShare = 0.10,
                        assessed = true,
                        earnedFraction = 1.0
                    )
                )
            }
        } else {
            checks.add(
                CheckResult(
                    category = ScoreCategory.ROUTER_CONFIGURATION,
                    weightShare = 0.10,
                    assessed = false,
                    earnedFraction = 0.0
                )
            )
        }

        // ============================================================
        // 2. WI-FI SECURITY (default 20%)
        // ============================================================
        val wifiSec = network.wifiSecurityLabel
        if (wifiSec != null) {
            when {
                wifiSec.contains("Open", ignoreCase = true) && !wifiSec.contains("Enhanced", ignoreCase = true) -> {
                    checks.add(
                        CheckResult(
                            category = ScoreCategory.WIFI_SECURITY,
                            weightShare = 0.70,
                            assessed = true,
                            earnedFraction = 0.0,
                            finding = SecurityFinding(
                                id = "wifi_open",
                                category = ScoreCategory.WIFI_SECURITY,
                                title = "Unencrypted Open Wi-Fi network",
                                evidence = "Android reported Wi-Fi security type: $wifiSec.",
                                explanation = "Traffic on an open wireless network can be observed by nearby devices.",
                                severity = FindingSeverity.HIGH,
                                pointsDeducted = (weights.wifiSecurity * 0.70).roundToInt(),
                                maxCategoryPoints = weights.wifiSecurity,
                                recommendation = "Enable WPA3-Personal or WPA2-AES with a strong passphrase on your router.",
                                verificationMethod = "Android WifiInfo security type API",
                                verificationState = VerificationState.CONFIRMED,
                                assessedAtEpochMs = nowEpochMs
                            )
                        )
                    )
                }
                wifiSec.contains("WEP", ignoreCase = true) -> {
                    checks.add(
                        CheckResult(
                            category = ScoreCategory.WIFI_SECURITY,
                            weightShare = 0.70,
                            assessed = true,
                            earnedFraction = 0.1,
                            finding = SecurityFinding(
                                id = "wifi_wep",
                                category = ScoreCategory.WIFI_SECURITY,
                                title = "Legacy WEP Wi-Fi encryption in use",
                                evidence = "Android reported Wi-Fi security type: $wifiSec.",
                                explanation = "WEP is deprecated and offers negligible wireless protection.",
                                severity = FindingSeverity.HIGH,
                                pointsDeducted = (weights.wifiSecurity * 0.63).roundToInt(),
                                maxCategoryPoints = weights.wifiSecurity,
                                recommendation = "Switch immediately to WPA3-Personal or WPA2-AES.",
                                verificationMethod = "Android WifiInfo security type API",
                                verificationState = VerificationState.CONFIRMED,
                                assessedAtEpochMs = nowEpochMs
                            )
                        )
                    )
                }
                wifiSec.contains("WPA3", ignoreCase = true) -> {
                    checks.add(CheckResult(ScoreCategory.WIFI_SECURITY, 0.70, assessed = true, earnedFraction = 1.0))
                }
                wifiSec.contains("WPA2", ignoreCase = true) -> {
                    checks.add(CheckResult(ScoreCategory.WIFI_SECURITY, 0.70, assessed = true, earnedFraction = 0.90))
                }
                else -> {
                    checks.add(CheckResult(ScoreCategory.WIFI_SECURITY, 0.70, assessed = true, earnedFraction = 0.75))
                }
            }
        } else {
            // Android < 12 or disconnected: reduce coverage, do NOT deduct points!
            checks.add(
                CheckResult(
                    category = ScoreCategory.WIFI_SECURITY,
                    weightShare = 0.70,
                    assessed = false,
                    earnedFraction = 0.0,
                    finding = SecurityFinding(
                        id = "wifi_sec_unavailable",
                        category = ScoreCategory.WIFI_SECURITY,
                        title = "Wi-Fi encryption type not automatically readable",
                        evidence = if (!network.isWifiConnected) "Device is not connected to Wi-Fi." else "Android API did not report the active Wi-Fi security standard.",
                        explanation = "Assessment coverage is reduced; no points were deducted for unavailable platform data.",
                        severity = FindingSeverity.UNKNOWN,
                        pointsDeducted = 0,
                        maxCategoryPoints = weights.wifiSecurity,
                        recommendation = "Verify WPA3-Personal or WPA2-AES in your router wireless settings.",
                        verificationMethod = "Manual verification or Android 12+ WifiInfo API",
                        verificationState = VerificationState.UNAVAILABLE,
                        assessedAtEpochMs = nowEpochMs
                    )
                )
            )
        }

        // Guest/IoT isolation manual check (30% of Wi-Fi category)
        val guestIsoDone = "gw_guest_iso" in routerChecklistCheckedIds || "gw_iot_sep" in routerChecklistCheckedIds
        checks.add(
            CheckResult(
                category = ScoreCategory.WIFI_SECURITY,
                weightShare = 0.30,
                assessed = guestIsoDone,
                earnedFraction = if (guestIsoDone) 1.0 else 0.0,
                awaitsManualVerification = !guestIsoDone,
                finding = if (!guestIsoDone) {
                    SecurityFinding(
                        id = "wifi_guest_iso_unknown",
                        category = ScoreCategory.WIFI_SECURITY,
                        title = "Guest / IoT network isolation awaiting manual review",
                        evidence = "Android cannot inspect router VLAN or client-isolation policies.",
                        explanation = "Segmenting IoT devices and cameras limits lateral movement on your LAN.",
                        severity = FindingSeverity.UNKNOWN,
                        pointsDeducted = 0,
                        maxCategoryPoints = weights.wifiSecurity,
                        recommendation = "Review Guest Wi-Fi isolation and IoT separation in Router Audit.",
                        verificationMethod = "Manual verification by network owner",
                        verificationState = VerificationState.UNKNOWN,
                        assessedAtEpochMs = nowEpochMs
                    )
                } else null
            )
        )

        // ============================================================
        // 3. DEVICE MANAGEMENT (default 20%)
        // ============================================================
        val activeDevices = devices.filter { it.trust != TrustClassification.RETIRED }
        if (activeDevices.isEmpty()) {
            checks.add(CheckResult(ScoreCategory.DEVICE_MANAGEMENT, 1.0, assessed = false, earnedFraction = 0.0))
        } else {
            // 3a. Trusted Baseline established (35% of device management)
            if (baselineExists) {
                checks.add(CheckResult(ScoreCategory.DEVICE_MANAGEMENT, 0.35, assessed = true, earnedFraction = 1.0))
            } else {
                checks.add(
                    CheckResult(
                        category = ScoreCategory.DEVICE_MANAGEMENT,
                        weightShare = 0.35,
                        assessed = true,
                        earnedFraction = 0.35,
                        finding = SecurityFinding(
                            id = "dev_no_baseline",
                            category = ScoreCategory.DEVICE_MANAGEMENT,
                            title = "No trusted network baseline saved",
                            evidence = "No saved baseline profile is linked to the current audit.",
                            explanation = "Without a trusted baseline, newly observed devices or gateway/DNS changes cannot be highlighted automatically.",
                            severity = FindingSeverity.LOW,
                            pointsDeducted = (weights.deviceManagement * 0.23).roundToInt().coerceAtLeast(2),
                            maxCategoryPoints = weights.deviceManagement,
                            recommendation = "Save a Trusted Baseline from the Dashboard once you have reviewed your known devices.",
                            verificationMethod = "Local profile store check",
                            verificationState = VerificationState.CONFIRMED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
            }

            // 3b. Device trust classification coverage (40% of device management)
            val classifiedCount = activeDevices.count {
                it.trust == TrustClassification.TRUSTED || it.trust == TrustClassification.GUEST
            }
            val reviewFlagged = activeDevices.count { it.trust == TrustClassification.REQUIRES_REVIEW }
            val unknownCount = activeDevices.count { it.trust == TrustClassification.UNKNOWN }
            val ratio = classifiedCount.toDouble() / activeDevices.size.toDouble()

            val trustFinding = if (reviewFlagged > 0 || unknownCount > 0) {
                val sev = if (reviewFlagged > 0) FindingSeverity.MEDIUM else FindingSeverity.LOW
                val deducted = ((1.0 - ratio) * weights.deviceManagement * 0.40).roundToInt()
                SecurityFinding(
                    id = "dev_unclassified",
                    category = ScoreCategory.DEVICE_MANAGEMENT,
                    title = "$unknownCount unclassified device(s)${if (reviewFlagged > 0) ", $reviewFlagged marked Requires Review" else ""}",
                    evidence = "$classifiedCount of ${activeDevices.size} active devices are classified as Trusted or Guest.",
                    explanation = "Unfamiliar devices are not necessarily malicious (they may use randomised MACs), but reviewing and labelling them improves change detection.",
                    severity = sev,
                    pointsDeducted = deducted,
                    maxCategoryPoints = weights.deviceManagement,
                    recommendation = "Open Devices and classify each recognised host as Trusted, Guest, or Requires Review.",
                    verificationMethod = "Local device inventory inspection",
                    verificationState = VerificationState.OBSERVED,
                    assessedAtEpochMs = nowEpochMs
                )
            } else null

            checks.add(
                CheckResult(
                    category = ScoreCategory.DEVICE_MANAGEMENT,
                    weightShare = 0.40,
                    assessed = true,
                    earnedFraction = ratio.coerceIn(0.0, 1.0),
                    finding = trustFinding
                )
            )

            // 3c. Unresolved baseline new devices (25% of device management)
            if (baselineComparison != null) {
                val newCount = baselineComparison.newlyObserved.size
                val fraction = if (newCount == 0) 1.0 else (1.0 - (newCount * 0.25)).coerceAtLeast(0.2)
                checks.add(
                    CheckResult(
                        category = ScoreCategory.DEVICE_MANAGEMENT,
                        weightShare = 0.25,
                        assessed = true,
                        earnedFraction = fraction,
                        finding = if (newCount > 0) {
                            SecurityFinding(
                                id = "dev_baseline_new",
                                category = ScoreCategory.DEVICE_MANAGEMENT,
                                title = "$newCount newly observed device(s) since trusted baseline",
                                evidence = "Compared against '${baselineComparison.profileName}': ${baselineComparison.newlyObserved.joinToString { it.displayName }}.",
                                explanation = "A newly observed device could be a guest, a newly purchased item, or a device whose MAC address rotated.",
                                severity = FindingSeverity.LOW,
                                pointsDeducted = ((1.0 - fraction) * weights.deviceManagement * 0.25).roundToInt().coerceAtLeast(1),
                                maxCategoryPoints = weights.deviceManagement,
                                recommendation = "Review the baseline diff and mark recognised devices as Trusted, or update your baseline.",
                                verificationMethod = "Baseline comparison engine",
                                verificationState = VerificationState.OBSERVED,
                                assessedAtEpochMs = nowEpochMs
                            )
                        } else null
                    )
                )
            } else {
                checks.add(CheckResult(ScoreCategory.DEVICE_MANAGEMENT, 0.25, assessed = false, earnedFraction = 0.0))
            }
        }

        // ============================================================
        // 4. NETWORK CONFIGURATION (default 15%)
        // ============================================================
        if (devices.isEmpty()) {
            checks.add(CheckResult(ScoreCategory.NETWORK_CONFIGURATION, 1.0, assessed = false, earnedFraction = 0.0))
        } else {
            val openNoAuthRtsp = devices.filter { it.rtspProbe?.status == RtspCheckStatus.OPEN_NO_AUTH }
            val telnetDevices = devices.filter { d -> !d.isGateway && d.openPorts.any { it.port == 23 } }
            val ftpDevices = devices.filter { d -> d.openPorts.any { it.port == 21 } }

            // 4a. Unauthenticated RTSP streams (45% of network configuration)
            if (openNoAuthRtsp.isNotEmpty()) {
                checks.add(
                    CheckResult(
                        category = ScoreCategory.NETWORK_CONFIGURATION,
                        weightShare = 0.45,
                        assessed = true,
                        earnedFraction = 0.0,
                        finding = SecurityFinding(
                            id = "net_rtsp_no_auth",
                            category = ScoreCategory.NETWORK_CONFIGURATION,
                            title = "Unauthenticated RTSP stream response observed (${openNoAuthRtsp.size} device)",
                            evidence = openNoAuthRtsp.joinToString { "${it.displayName} (${it.ip})" },
                            explanation = "RTSP DESCRIBE returned 200 OK without credentials on the local LAN.",
                            severity = FindingSeverity.HIGH,
                            pointsDeducted = (weights.networkConfiguration * 0.45).roundToInt(),
                            maxCategoryPoints = weights.networkConfiguration,
                            recommendation = "Enable RTSP password authentication or disable RTSP on the camera, and keep cameras isolated.",
                            verificationMethod = "Read-only local RTSP DESCRIBE reachability check",
                            verificationState = VerificationState.OBSERVED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
            } else {
                checks.add(CheckResult(ScoreCategory.NETWORK_CONFIGURATION, 0.45, assessed = true, earnedFraction = 1.0))
            }

            // 4b. Legacy plaintext services Telnet/FTP on LAN hosts (35% of network config)
            if (telnetDevices.isNotEmpty() || ftpDevices.isNotEmpty()) {
                val hosts = (telnetDevices + ftpDevices).distinctBy { it.ip }
                val sev = if (telnetDevices.isNotEmpty()) FindingSeverity.HIGH else FindingSeverity.MEDIUM
                val earn = if (telnetDevices.isNotEmpty()) 0.1 else 0.5
                checks.add(
                    CheckResult(
                        category = ScoreCategory.NETWORK_CONFIGURATION,
                        weightShare = 0.35,
                        assessed = true,
                        earnedFraction = earn,
                        finding = SecurityFinding(
                            id = "net_legacy_plaintext",
                            category = ScoreCategory.NETWORK_CONFIGURATION,
                            title = "Legacy plaintext service (Telnet/FTP) observed on ${hosts.size} device(s)",
                            evidence = hosts.joinToString { "${it.displayName} (${it.ip})" },
                            explanation = "Plaintext administration or file transfer services expose credentials to local observers.",
                            severity = sev,
                            pointsDeducted = ((1.0 - earn) * weights.networkConfiguration * 0.35).roundToInt().coerceAtLeast(2),
                            maxCategoryPoints = weights.networkConfiguration,
                            recommendation = "Disable Telnet (23) and FTP (21) where unused and prefer SSH/SFTP.",
                            verificationMethod = "Local LAN TCP port reachability scan",
                            verificationState = VerificationState.OBSERVED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    )
                )
            } else {
                checks.add(CheckResult(ScoreCategory.NETWORK_CONFIGURATION, 0.35, assessed = true, earnedFraction = 1.0))
            }

            // 4c. Port forwarding manual verification (20% of network config)
            val pfVerified = "gw_port_forwards" in routerChecklistCheckedIds
            checks.add(
                CheckResult(
                    category = ScoreCategory.NETWORK_CONFIGURATION,
                    weightShare = 0.20,
                    assessed = pfVerified,
                    earnedFraction = if (pfVerified) 1.0 else 0.0,
                    awaitsManualVerification = !pfVerified
                )
            )
        }

        // ============================================================
        // 5. PRIVACY & DNS (default 15%)
        // ============================================================
        // 5a. Android Private DNS (50% of Privacy & DNS)
        val privateDnsKnown = network.privateDnsMode != "Unknown"
        if (privateDnsKnown) {
            val active = network.privateDnsMode.contains("Strict", true) ||
                network.privateDnsMode.contains("Active", true) ||
                network.privateDnsMode.contains("Opportunistic", true)
            checks.add(
                CheckResult(
                    category = ScoreCategory.PRIVACY_AND_DNS,
                    weightShare = 0.50,
                    assessed = true,
                    earnedFraction = if (active) 1.0 else 0.45,
                    finding = if (!active) {
                        SecurityFinding(
                            id = "dns_private_off",
                            category = ScoreCategory.PRIVACY_AND_DNS,
                            title = "Android Private DNS not active",
                            evidence = "Active network Private DNS status: ${network.privateDnsMode}.",
                            explanation = "Without DNS-over-TLS (Private DNS), local DNS queries may be transmitted unencrypted unless handled by a VPN or encrypted router resolver.",
                            severity = FindingSeverity.LOW,
                            pointsDeducted = (weights.privacyAndDns * 0.275).roundToInt().coerceAtLeast(2),
                            maxCategoryPoints = weights.privacyAndDns,
                            recommendation = "Consider enabling Private DNS (Automatic or a trusted DoT resolver) in Android Network Settings.",
                            verificationMethod = "Android LinkProperties Private DNS API",
                            verificationState = VerificationState.OBSERVED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    } else null
                )
            )
        } else {
            checks.add(CheckResult(ScoreCategory.PRIVACY_AND_DNS, 0.50, assessed = false, earnedFraction = 0.0))
        }

        // 5b. Captive portal / network validation (25% of Privacy & DNS)
        if (network.isWifiConnected) {
            checks.add(
                CheckResult(
                    category = ScoreCategory.PRIVACY_AND_DNS,
                    weightShare = 0.25,
                    assessed = true,
                    earnedFraction = if (network.isCaptivePortal) 0.25 else 1.0,
                    finding = if (network.isCaptivePortal) {
                        SecurityFinding(
                            id = "net_captive_portal",
                            category = ScoreCategory.PRIVACY_AND_DNS,
                            title = "Captive portal detected on active network",
                            evidence = "Android NetworkCapabilities reported NET_CAPABILITY_CAPTIVE_PORTAL.",
                            explanation = "Captive portals are typical of guest or public networks where local traffic isolation may not be guaranteed.",
                            severity = FindingSeverity.MEDIUM,
                            pointsDeducted = (weights.privacyAndDns * 0.19).roundToInt().coerceAtLeast(2),
                            maxCategoryPoints = weights.privacyAndDns,
                            recommendation = "Avoid performing sensitive account actions on captive-portal networks without a trusted VPN.",
                            verificationMethod = "Android NetworkCapabilities API",
                            verificationState = VerificationState.CONFIRMED,
                            assessedAtEpochMs = nowEpochMs
                        )
                    } else null
                )
            )
        } else {
            checks.add(CheckResult(ScoreCategory.PRIVACY_AND_DNS, 0.25, assessed = false, earnedFraction = 0.0))
        }

        // 5c. Router DNS manual review (25% of Privacy & DNS)
        val dnsReviewed = "gw_dns" in routerChecklistCheckedIds
        checks.add(
            CheckResult(
                category = ScoreCategory.PRIVACY_AND_DNS,
                weightShare = 0.25,
                assessed = dnsReviewed,
                earnedFraction = if (dnsReviewed) 1.0 else 0.0,
                awaitsManualVerification = !dnsReviewed
            )
        )

        // ============================================================
        // AGGREGATE SCORE & COVERAGE SEPARATELY
        // ============================================================
        val summaries = ScoreCategory.entries.map { cat ->
            val catWeight = weights.weightFor(cat)
            val catChecks = checks.filter { it.category == cat }
            val totalShare = catChecks.sumOf { it.weightShare }.coerceAtLeast(0.0001)
            val assessedShare = catChecks.filter { it.assessed }.sumOf { it.weightShare }
            val earnedWithinAssessed = catChecks.filter { it.assessed }.sumOf { it.weightShare * it.earnedFraction }
            val catCoverage = ((assessedShare / totalShare) * 100.0).roundToInt().coerceIn(0, 100)
            val assessedWeightPoints = (assessedShare / totalShare) * catWeight
            val earnedPoints = (earnedWithinAssessed / totalShare) * catWeight

            CategoryScoreSummary(
                category = cat,
                weight = catWeight,
                earnedPoints = earnedPoints,
                assessedWeight = assessedWeightPoints,
                coveragePercent = catCoverage,
                unknownCount = catChecks.count { !it.assessed }
            )
        }

        val totalAssessedWeight = summaries.sumOf { it.assessedWeight }
        val totalEarnedPoints = summaries.sumOf { it.earnedPoints }
        val coveragePercent = totalAssessedWeight.roundToInt().coerceIn(0, 100)

        // Score is normalised strictly over assessed checks so missing permissions never deduct points,
        // while coveragePercent honestly surfaces how much of the network was actually assessed.
        val normalizedScore = if (totalAssessedWeight > 0.5) {
            ((totalEarnedPoints / totalAssessedWeight) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            0
        }

        val findings = checks.mapNotNull { it.finding }.sortedWith(
            compareBy<SecurityFinding> { severityRank(it.severity) }
                .thenByDescending { it.pointsDeducted }
        )
        val actionableRecommendations = findings.count {
            it.severity == FindingSeverity.HIGH ||
                it.severity == FindingSeverity.MEDIUM ||
                it.severity == FindingSeverity.LOW
        }
        val pendingManual = checks.count { it.awaitsManualVerification }
        val highCount = findings.count { it.severity == FindingSeverity.HIGH }

        return SecurityAssessment(
            score = normalizedScore,
            maxScore = 100,
            coveragePercent = coveragePercent,
            insufficientData = coveragePercent < 35,
            categorySummaries = summaries,
            findings = findings,
            recommendationCount = actionableRecommendations,
            manualVerificationPendingCount = pendingManual,
            highSeverityCount = highCount,
            assessedAtEpochMs = nowEpochMs
        )
    }

    private fun severityRank(sev: FindingSeverity): Int = when (sev) {
        FindingSeverity.HIGH -> 0
        FindingSeverity.MEDIUM -> 1
        FindingSeverity.LOW -> 2
        FindingSeverity.UNKNOWN -> 3
        FindingSeverity.INFORMATIONAL -> 4
    }
}
