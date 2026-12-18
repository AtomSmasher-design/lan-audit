package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.TravelReadinessCheck
import com.lanaudit.app.model.TravelReadinessReport
import com.lanaudit.app.model.TravelReadinessVerdict
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.VpnProfileExpectation

/**
 * LAN Audit v4.9.2 — Travel & Untrusted Wi-Fi Readiness Companion.
 *
 * Evaluates 7 deterministic local security and privacy checks before using unfamiliar,
 * hotel, café, or travel-router Wi-Fi networks — zero network probes required.
 */
object TravelReadinessEngine {

    internal fun matchesBaseline(network: NetworkContextInfo, profile: NetworkProfile?): Boolean {
        val b = profile?.baseline ?: return false
        if (!network.isWifiConnected || b.ssid.isNullOrBlank() || b.ssid != network.wifiSsid) return false
        if (!b.gatewayIp.isNullOrBlank() && b.gatewayIp != network.gatewayIp) return false
        if (!b.subnetCidr.isNullOrBlank() && b.subnetCidr != network.subnetCidr) return false
        val radio = b.bssid?.takeUnless { it.isBlank() || it == "02:00:00:00:00:00" } ?: return false
        return radio.equals(network.wifiBssid, ignoreCase = true)
    }

    fun evaluate(
        network: NetworkContextInfo,
        activeProfile: NetworkProfile?,
        vpnExpectation: VpnProfileExpectation,
        privacySettings: AppPrivacySettings
    ): TravelReadinessReport {
        val checks = mutableListOf<TravelReadinessCheck>()

        // 1. Network Familiarity
        val knownBaseline = matchesBaseline(network, activeProfile)
        checks += TravelReadinessCheck(
            id = "tr_familiarity",
            title = "Network Profile Familiarity",
            passed = knownBaseline,
            warningOnly = !knownBaseline,
            statusLabel = if (knownBaseline) "Baseline match (${activeProfile?.name})" else "Unrecognised / Untrusted Network",
            detail = if (knownBaseline) {
                "Observed network identifiers match the baseline. This does not authenticate the access point."
            } else {
                "Baseline unavailable or identifiers differ. Roaming can change the access point. Verify this connection manually."
            },
            destination = BriefingDestination.BASELINE
        )

        // 2. VPN Protection Posture (respecting upstream travel router WireGuard without false negative!)
        val routerVpnMode = vpnExpectation.expectRouterLevelVpn
        val vpnOk = network.vpnActive
        if (vpnExpectation.expectDeviceVpn || routerVpnMode || vpnOk) checks += TravelReadinessCheck(
            id = "tr_vpn",
            title = "VPN Tunnel Protection",
            passed = vpnOk,
            warningOnly = false,
            statusLabel = when {
                network.vpnActive -> "Handset VPN Active"
                routerVpnMode -> "Router VPN unverified"
                else -> "No Handset VPN Detected"
            },
            detail = when {
                network.vpnActive -> "Android reports VPN transport on the default network. App exclusions and tunnel coverage are unknown."
                routerVpnMode -> "Operating profile expects a router VPN (verify tunnel LED/dashboard on your travel router)."
                else -> "Enable your handset VPN (e.g. WireGuard) or connect through your travel router before signing into sensitive accounts."
            },
            destination = BriefingDestination.VPN_PRIVACY
        )

        // 3. Android Private DNS (DoT)
        val dnsStrict = network.privateDnsMode.startsWith("Strict", ignoreCase = true) && !network.privateDnsHost.isNullOrBlank()
        val dnsAuto = network.privateDnsMode.contains("Auto", ignoreCase = true) || network.privateDnsMode.contains("Opportunistic", ignoreCase = true)
        if (vpnExpectation.expectPrivateDns || dnsStrict) checks += TravelReadinessCheck(
            id = "tr_private_dns",
            title = "Android Private DNS (DoT)",
            passed = dnsStrict,
            warningOnly = dnsAuto && !dnsStrict,
            statusLabel = when {
                dnsStrict -> "Strict (${network.privateDnsHost ?: "Configured"})"
                dnsAuto -> "Automatic (Opportunistic)"
                else -> network.privateDnsMode
            },
            detail = if (dnsStrict) {
                "Android reports active strict Private DNS on this network."
            } else {
                "Strict Private DNS is not confirmed. Automatic mode can fall back to ordinary DNS."
            },
            destination = BriefingDestination.VPN_PRIVACY
        )

        // 4. Captive Portal & Validation State
        val captiveFree = !network.isCaptivePortal
        checks += TravelReadinessCheck(
            id = "tr_captive",
            title = "Captive Portal & Validation",
            passed = captiveFree && network.isWifiConnected && network.isValidated,
            warningOnly = network.isWifiConnected && !network.isValidated && captiveFree,
            statusLabel = when {
                network.isCaptivePortal -> "Captive Portal Detected"
                !network.isWifiConnected -> "Not on Wi-Fi (${network.transportLabel})"
                network.isValidated -> "Validated (No Portal)"
                else -> "Unvalidated Link"
            },
            detail = if (network.isCaptivePortal) {
                "This network intercepts HTTP traffic for sign-in. Complete sign-in first, then immediately verify your VPN tunnel reconnects."
            } else {
                "No captive portal interception reported by Android."
            },
            destination = BriefingDestination.WIFI_DIAGNOSTICS
        )

        // 5. Wi-Fi Encryption Strength
        val secLabel = network.wifiSecurityLabel ?: "Unknown"
        val enhancedOpen = secLabel.contains("OWE", true) || secLabel.contains("Enhanced Open", true)
        val strongWifi = network.isWifiConnected && (
            secLabel.contains("WPA3", ignoreCase = true) ||
            secLabel.contains("WPA2", ignoreCase = true))
        val openWifi = network.isWifiConnected && !enhancedOpen && (secLabel.contains("Open", true) || secLabel.contains("WEP", true))
        checks += TravelReadinessCheck(
            id = "tr_wifi_sec",
            title = "Wireless Link Encryption",
            passed = strongWifi && !openWifi,
            warningOnly = !openWifi && !strongWifi,
            statusLabel = if (network.isWifiConnected) secLabel else "N/A (No Wi-Fi)",
            detail = if (enhancedOpen) {
                "Enhanced Open encrypts the link but does not authenticate the access point."
            } else if (openWifi) {
                "Open or legacy wireless security offers no link-layer protection from nearby observers; rely on VPN and HTTPS strictly."
            } else {
                "Link-layer encryption observed as $secLabel."
            },
            destination = BriefingDestination.WIFI_DIAGNOSTICS
        )

        // 6. Master External Diagnostic Kill-Switch
        val killOn = privacySettings.masterBlockAllExternalChecks ||
            (!privacySettings.onlineDiagnosticsEnabled && !privacySettings.manufacturerSearchActive)
        checks += TravelReadinessCheck(
            id = "tr_killswitch",
            title = "Offline-Strict Diagnostic Posture",
            passed = killOn,
            warningOnly = !killOn,
            statusLabel = if (privacySettings.masterBlockAllExternalChecks) "Master Kill-Switch ON" else if (privacySettings.onlineDiagnosticsEnabled) "Online Tests Armed" else if (privacySettings.manufacturerSearchActive) "Manufacturer Search On" else "Online Tests Off",
            detail = if (privacySettings.manufacturerSearchActive) "Manufacturer search sends MAC prefixes only. Switch it off in Settings for a fully offline app." else
                "LAN Audit keeps all external diagnostic checks disabled unless explicitly enabled by you.",
            destination = BriefingDestination.PRIVACY_CENTRE
        )

        // 7. Handset App Lock & Screenshot Protection
        val appProtected = privacySettings.biometricLockEnabled && privacySettings.screenshotProtectionEnabled
        checks += TravelReadinessCheck(
            id = "tr_applock",
            title = "App Lock & Recents Privacy",
            passed = appProtected,
            warningOnly = privacySettings.biometricLockEnabled || privacySettings.screenshotProtectionEnabled,
            statusLabel = when {
                appProtected -> "Lock + FLAG_SECURE Active"
                privacySettings.biometricLockEnabled -> "Lock On (FLAG_SECURE Off)"
                privacySettings.screenshotProtectionEnabled -> "FLAG_SECURE On (Lock Off)"
                else -> "Unprotected"
            },
            detail = "Protects saved home network inventories and asset records if your phone is shoulder-surfed or unlocked while travelling.",
            destination = BriefingDestination.PRIVACY_CENTRE
        )

        val passedCount = checks.count { it.passed }
        val hardFails = checks.count { !it.passed && !it.warningOnly }
        val scorePct = ((passedCount * 100.0) / checks.size.toDouble()).toInt().coerceIn(0, 100)

        val verdict = when {
            hardFails >= 2 || (!vpnOk && openWifi) -> TravelReadinessVerdict.HARDEN_FIRST
            hardFails == 1 || passedCount < checks.size -> TravelReadinessVerdict.CAUTION
            else -> TravelReadinessVerdict.READY
        }

        val summary = if (!network.isWifiConnected) "Connect to Wi-Fi to assess this network." else when (verdict) {
            TravelReadinessVerdict.READY -> "Core travel privacy controls look solid ($passedCount/${checks.size} checks passed)."
            TravelReadinessVerdict.CAUTION -> "$passedCount/${checks.size} checks passed — review highlighted items before accessing sensitive accounts."
            TravelReadinessVerdict.HARDEN_FIRST -> "Important gaps detected ($passedCount/${checks.size} passed) — review the highlighted controls before using this network."
        }

        return TravelReadinessReport(
            verdict = verdict,
            scorePercent = scorePct,
            passedCount = passedCount,
            totalChecks = checks.size,
            summary = summary,
            checks = checks
        )
    }
}
