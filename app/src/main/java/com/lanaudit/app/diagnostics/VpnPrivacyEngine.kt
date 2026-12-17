package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.VpnConnectionEvent
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.VpnProfileExpectation

data class VpnPrivacyEvaluation(
    val operatingProfile: VpnOperatingProfileType,
    val deviceVpnActive: Boolean,
    val routerVpnExplanation: String,
    val matchesExpectations: Boolean,
    val deviations: List<String>,
    val confirmations: List<String>,
    val interruptionCount24h: Int,
    val currentSessionDurationMs: Long?
)

/**
 * Pure VPN & WireGuard Privacy Centre evaluator (Section 08).
 *
 * Uses Android VPN transport and optional router expectations.
 *
 * Strictly honest: never infers that a router-level VPN is absent simply because
 * Android does not report a device-level VPN transport, and never touches or stores
 * VPN keys, account numbers, or credentials.
 */
object VpnPrivacyEngine {

    fun defaultExpectationFor(type: VpnOperatingProfileType): VpnProfileExpectation {
        return VpnProfileExpectation(profileType = type, manuallySelected = true)
    }

    fun evaluate(
        network: NetworkContextInfo,
        expectation: VpnProfileExpectation,
        baseline: NetworkBaseline?,
        vpnEvents: List<VpnConnectionEvent>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VpnPrivacyEvaluation {
        val deviations = mutableListOf<String>()
        val confirmations = mutableListOf<String>()

        // 1. Device-level VPN expectation check
        if (expectation.expectDeviceVpn) {
            if (network.vpnActive) {
                confirmations += "Android device-level VPN transport is active as expected for ${expectation.profileType.displayLabel}."
            } else {
                deviations += "Expected an active Android device-level VPN for ${expectation.profileType.displayLabel}, but Android currently reports no device VPN transport."
            }
        } else {
            if (network.vpnActive) {
                confirmations += "Device-level VPN transport is active (optional for ${expectation.profileType.displayLabel})."
            } else if (expectation.expectRouterLevelVpn) {
                confirmations += "No handset VPN active — consistent with upstream router-level WireGuard (e.g. a travel router). Android cannot inspect router tunnel state directly; confirm via your router admin panel or optional Public IP check."
            } else {
                confirmations += "Direct connection without device-level VPN matches ${expectation.profileType.displayLabel}."
            }
        }

        // 2. Expected gateway subnet prefix (e.g. travel router 192.168.8.x)
        val expectedPrefix = expectation.expectedGatewaySubnetPrefix.trim()
        if (expectedPrefix.isNotEmpty()) {
            val gw = network.gatewayIp
            if (gw != null && gw.startsWith(expectedPrefix)) {
                confirmations += "Detected local gateway ($gw) matches expected router subnet prefix ($expectedPrefix)."
            } else {
                deviations += "Detected local gateway (${gw ?: "none"}) does not match expected prefix '$expectedPrefix' for ${expectation.profileType.displayLabel}."
            }
        }

        // 3. Private DNS check
        val privateDnsActive = network.privateDnsMode.startsWith("Strict", true) ||
            network.privateDnsMode.startsWith("Active (", true)
        if (expectation.expectPrivateDns) {
            if (privateDnsActive) {
                confirmations += "Android Private DNS is active (${network.privateDnsMode}${network.privateDnsHost?.let { ": $it" }.orEmpty()})."
            } else {
                deviations += "Android Private DNS is off or unknown while expected by ${expectation.profileType.displayLabel}."
            }
        }

        // 4. DNS baseline deviation check
        if (baseline != null && baseline.dnsServers.isNotEmpty() && network.dnsServers.isNotEmpty()) {
            val bDns = baseline.dnsServers.sorted()
            val cDns = network.dnsServers.sorted()
            if (bDns != cDns) {
                deviations += "Active DNS servers (${cDns.joinToString(", ")}) differ from trusted baseline (${bDns.joinToString(", ")})."
            } else {
                confirmations += "Active DNS servers match the trusted network baseline."
            }
        }

        // 5. Captive portal warning
        if (network.isCaptivePortal) {
            deviations += "Captive portal detected — traffic may be intercepted until portal login completes."
        }

        // 6. Recent VPN interruptions & session duration
        val dayCutoff = nowEpochMs - 24L * 60L * 60L * 1000L
        val interruptionCount24h = vpnEvents.count { !it.connected && it.timestampEpochMs >= dayCutoff }
        val currentSessionDurationMs = if (network.vpnActive) {
            val lastConnected = vpnEvents
                .filter { it.connected }
                .maxByOrNull { it.timestampEpochMs }
            if (lastConnected != null && lastConnected.timestampEpochMs <= nowEpochMs) {
                nowEpochMs - lastConnected.timestampEpochMs
            } else null
        } else null

        val routerVpnExplanation = when {
            expectation.expectRouterLevelVpn && !network.vpnActive ->
                "Router-level VPN expected (e.g. upstream WireGuard travel router). Android cannot directly verify an upstream router tunnel; absence of an Android VPN icon does NOT mean router VPN is down."
            network.vpnActive ->
                "Device-level VPN transport is active on this handset. If your router also runs a VPN, traffic may be double-tunnelled."
            else ->
                "No device-level VPN transport reported by Android. A router-level VPN may still be protecting traffic upstream."
        }

        return VpnPrivacyEvaluation(
            operatingProfile = expectation.profileType,
            deviceVpnActive = network.vpnActive,
            routerVpnExplanation = routerVpnExplanation,
            matchesExpectations = deviations.isEmpty(),
            deviations = deviations,
            confirmations = confirmations,
            interruptionCount24h = interruptionCount24h,
            currentSessionDurationMs = currentSessionDurationMs
        )
    }
}
