package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.FaultClassification
import com.lanaudit.app.model.FaultConfidence
import com.lanaudit.app.model.FaultFinderReport
import com.lanaudit.app.model.FaultObservation
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.OnlineDiagnosticResult
import com.lanaudit.app.model.WifiLiveMetrics
import java.util.UUID

data class FaultFinderInputs(
    val network: NetworkContextInfo,
    val wifi: WifiLiveMetrics,
    val wifiEnabled: Boolean,
    val airplaneModeOn: Boolean?,
    val gatewayLatency: GatewayLatencyResult?,
    val baseline: NetworkBaseline? = null,
    val optionalInternetCheck: OnlineDiagnosticResult? = null,
    val optionalDnsCheck: OnlineDiagnosticResult? = null,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

/**
 * Deterministic 4-phase local connection fault analyser (Section 04):
 * Phase A — Device & Wi-Fi state
 * Phase B — Local Gateway reachability, latency, packet loss & jitter
 * Phase C — DNS, Private DNS & VPN configuration
 * Phase D — Optional explicitly authorised internet & DNS reachability checks
 *
 * Strictly read-only: never alters Android, router, or VPN settings.
 */
object ConnectionFaultFinder {

    fun diagnose(input: FaultFinderInputs): FaultFinderReport {
        val observations = mutableListOf<FaultObservation>()
        val net = input.network
        val wifi = input.wifi

        // PHASE A — DEVICE
        observations += FaultObservation(
            phase = "Phase A — Device",
            label = "Wi-Fi Radio",
            value = if (input.wifiEnabled) "Enabled" else "Disabled",
            ok = input.wifiEnabled
        )
        observations += FaultObservation(
            phase = "Phase A — Device",
            label = "Active Transport",
            value = net.transportLabel,
            ok = net.transportLabel != "None"
        )
        input.airplaneModeOn?.let { ap ->
            observations += FaultObservation(
                phase = "Phase A — Device",
                label = "Airplane Mode",
                value = if (ap) "Enabled" else "Off",
                ok = !ap
            )
        }
        val hasValidLocalIp = !net.localIp.isNullOrBlank() && !net.localIp.startsWith("169.254.")
        observations += FaultObservation(
            phase = "Phase A — Device",
            label = "Local IPv4 / Subnet",
            value = net.subnetCidr ?: net.localIp ?: "None assigned",
            ok = hasValidLocalIp
        )
        wifi.rssiDbm?.let { rssi ->
            observations += FaultObservation(
                phase = "Phase A — Device",
                label = "Wi-Fi Signal Strength",
                value = "$rssi dBm (${wifi.signalQualityLabel})",
                ok = rssi >= -75
            )
        }
        wifi.linkSpeedMbps?.let { speed ->
            observations += FaultObservation(
                phase = "Phase A — Device",
                label = "Negotiated Link Speed",
                value = "$speed Mbps (PHY rate, not internet speed)",
                ok = speed >= 24
            )
        }
        observations += FaultObservation(
            phase = "Phase A — Device",
            label = "Android Validation",
            value = when {
                net.isCaptivePortal -> "Captive portal login required"
                net.isValidated -> "Validated by Android"
                else -> "Not validated"
            },
            ok = net.isValidated && !net.isCaptivePortal
        )

        // PHASE B — LOCAL CONNECTION
        val gwIp = net.gatewayIp
        observations += FaultObservation(
            phase = "Phase B — Local Gateway",
            label = "Gateway Address",
            value = gwIp ?: "Not detected",
            ok = !gwIp.isNullOrBlank()
        )
        val lat = input.gatewayLatency
        if (lat != null && lat.sentCount > 0) {
            observations += FaultObservation(
                phase = "Phase B — Local Gateway",
                label = "Gateway Probes",
                value = "${lat.receivedCount}/${lat.sentCount} responded (loss ${lat.packetLossPercent}%)",
                ok = lat.receivedCount > 0 && lat.packetLossPercent < 15.0
            )
            lat.avgMs?.let { avg ->
                observations += FaultObservation(
                    phase = "Phase B — Local Gateway",
                    label = "Local Latency / Jitter",
                    value = "Avg ${avg} ms • Jitter ${lat.jitterMs?.let { "$it ms" } ?: "N/A"}",
                    ok = avg < 40.0 && (lat.jitterMs ?: 0.0) < 20.0
                )
            }
        }

        // PHASE C — DNS AND PRIVACY
        observations += FaultObservation(
            phase = "Phase C — DNS & Privacy",
            label = "Configured DNS",
            value = if (net.dnsServers.isEmpty()) "None reported" else net.dnsServers.joinToString(", "),
            ok = net.dnsServers.isNotEmpty()
        )
        observations += FaultObservation(
            phase = "Phase C — DNS & Privacy",
            label = "Android Private DNS",
            value = if (!net.privateDnsHost.isNullOrBlank()) "${net.privateDnsMode} (${net.privateDnsHost})" else net.privateDnsMode,
            ok = null
        )
        observations += FaultObservation(
            phase = "Phase C — DNS & Privacy",
            label = "Device VPN Transport",
            value = if (net.vpnActive) "Active on Android handset" else "Not active on handset (router VPN still possible)",
            ok = null
        )
        observations += FaultObservation(
            phase = "Phase C — DNS & Privacy",
            label = "IPv4 / IPv6",
            value = "IPv4: ${if (net.ipv4Available) "Available" else "Unavailable"} • IPv6: ${if (net.ipv6Available) "Available" else "Unavailable"}",
            ok = net.ipv4Available || net.ipv6Available
        )
        val baseDns = input.baseline?.dnsServers?.sorted().orEmpty()
        val currDns = net.dnsServers.sorted()
        if (baseDns.isNotEmpty() && currDns.isNotEmpty() && baseDns != currDns) {
            observations += FaultObservation(
                phase = "Phase C — DNS & Privacy",
                label = "Baseline DNS Comparison",
                value = "Changed from ${baseDns.joinToString(", ")} to ${currDns.joinToString(", ")}",
                ok = false
            )
        }

        // PHASE D — OPTIONAL INTERNET DIAGNOSTICS
        val onlinePerformed = input.optionalInternetCheck != null || input.optionalDnsCheck != null
        input.optionalInternetCheck?.let { res ->
            observations += FaultObservation(
                phase = "Phase D — Optional Internet",
                label = "HTTPS Connectivity (${res.serviceContacted})",
                value = res.summary,
                ok = res.success
            )
        }
        input.optionalDnsCheck?.let { res ->
            observations += FaultObservation(
                phase = "Phase D — Optional Internet",
                label = "DNS Resolution Test",
                value = res.summary,
                ok = res.success
            )
        }

        // DECISION TREE — honest, evidence-bound classification
        val (classification, confidence, likely, alternatives, actions, articles) = evaluateClassification(
            input = input,
            hasValidLocalIp = hasValidLocalIp
        )

        return FaultFinderReport(
            id = UUID.randomUUID().toString(),
            timestampEpochMs = input.timestampEpochMs,
            classification = classification,
            confidence = confidence,
            mostLikelyExplanation = likely,
            alternativeExplanations = alternatives,
            recommendedActions = actions,
            observations = observations,
            relatedArticleIds = articles,
            onlineChecksPerformed = onlinePerformed
        )
    }

    private data class FaultDecision(
        val classification: FaultClassification,
        val confidence: FaultConfidence,
        val likely: String,
        val alternatives: List<String>,
        val actions: List<String>,
        val articleIds: List<String>
    )

    private fun evaluateClassification(
        input: FaultFinderInputs,
        hasValidLocalIp: Boolean
    ): FaultDecision {
        val net = input.network
        val wifi = input.wifi
        val lat = input.gatewayLatency
        val inet = input.optionalInternetCheck
        val dnsTest = input.optionalDnsCheck

        // 1. Captive portal explicitly reported by Android
        if (net.isCaptivePortal) {
            return FaultDecision(
                classification = FaultClassification.CAPTIVE_PORTAL_DETECTED,
                confidence = FaultConfidence.HIGH,
                likely = "Android detected a captive portal sign-in wall blocking normal internet traffic until you complete portal authentication.",
                alternatives = listOf("A hotel, café, or travel router splash page may require accepting terms before forwarding traffic."),
                actions = listOf(
                    "Open your browser or tap the Android 'Sign in to network' prompt to complete portal login.",
                    "Avoid entering sensitive passwords on captive portals and enable your VPN after sign-in."
                ),
                articleIds = listOf("captive_portals", "wifi_no_internet")
            )
        }

        // 2. Wi-Fi disabled (and not connected via Wi-Fi)
        if (!input.wifiEnabled && !net.isWifiConnected) {
            return FaultDecision(
                classification = FaultClassification.WIFI_DISABLED,
                confidence = FaultConfidence.HIGH,
                likely = if (input.airplaneModeOn == true) {
                    "Airplane mode is active and the Wi-Fi radio is turned off."
                } else {
                    "The Wi-Fi radio is currently disabled on this handset."
                },
                alternatives = listOf("If you intentionally use mobile data only, local LAN diagnostics are unavailable until Wi-Fi is enabled."),
                actions = listOf(
                    "Enable Wi-Fi in Android Quick Settings and reconnect to your local network.",
                    "Confirm Airplane Mode is disabled if wireless radios remain inactive."
                ),
                articleIds = listOf("wifi_no_internet")
            )
        }

        // 3. Connected to Wi-Fi but missing valid private IP / link-local 169.254.x.x or missing gateway
        if (net.isWifiConnected && (!hasValidLocalIp || net.gatewayIp.isNullOrBlank())) {
            return FaultDecision(
                classification = FaultClassification.LOCAL_ADDRESS_PROBLEM,
                confidence = FaultConfidence.HIGH,
                likely = "Wi-Fi is associated, but Android did not receive a valid private IPv4 address or default gateway from the router's DHCP server.",
                alternatives = listOf(
                    "Router DHCP address pool may be exhausted.",
                    "Incorrect static IP configuration on this handset.",
                    "Access point bridged without upstream DHCP reachability."
                ),
                actions = listOf(
                    "Disconnect and reconnect to the Wi-Fi network to request a fresh DHCP lease.",
                    "Check Android Wi-Fi settings to confirm IP settings are set to DHCP unless you use a deliberate static IP.",
                    "Restart the router or inspect its DHCP pool status if multiple devices fail to obtain an address."
                ),
                articleIds = listOf("dhcp_assignment", "router_restart")
            )
        }

        // 4. Very weak Wi-Fi signal causing unreliable link
        if (net.isWifiConnected && wifi.rssiDbm != null && wifi.rssiDbm <= -82) {
            return FaultDecision(
                classification = FaultClassification.WEAK_WIRELESS,
                confidence = FaultConfidence.HIGH,
                likely = "Wi-Fi signal strength is very weak (${wifi.rssiDbm} dBm), which frequently causes packet loss, stalled pages, and sudden drops.",
                alternatives = listOf("Thick walls, distance, or 5 GHz attenuation may be reducing signal quality."),
                actions = listOf(
                    "Move closer to the router or access point and retest.",
                    "Switch to the 2.4 GHz band for greater range through walls, or reposition the router centrally.",
                    "Run a Room-by-Room Wi-Fi Survey in LAN Audit to locate coverage dead zones."
                ),
                articleIds = listOf("weak_signal", "slow_wifi", "intermittent_drops")
            )
        }

        // 5. Gateway unavailable (all bounded local probes unanswered AND Android reports unvalidated)
        if (lat != null && lat.sentCount >= 3 && lat.receivedCount == 0 && !net.isValidated) {
            return FaultDecision(
                classification = FaultClassification.GATEWAY_UNAVAILABLE,
                confidence = FaultConfidence.MODERATE,
                likely = "The local gateway (${lat.gatewayIp}) did not respond to bounded local probes and Android reports the connection as unvalidated.",
                alternatives = listOf(
                    "Some routers intentionally block local probe ports or ICMP even while routing traffic.",
                    "A travel router or access point may have lost power or frozen."
                ),
                actions = listOf(
                    "Check indicator lights on your router and verify whether other devices can reach it.",
                    "Note: unanswered probes alone do not prove the router is completely powered off if firewall rules drop local pings.",
                    "Restart the router only after confirming other local devices also cannot reach the gateway."
                ),
                articleIds = listOf("router_restart", "wifi_no_internet", "power_recovery")
            )
        }

        // 6. Local network instability (high packet loss >= 20% or high jitter >= 25ms or avg >= 80ms)
        if (lat != null && lat.sentCount >= 3 && (
                lat.packetLossPercent >= 20.0 ||
                    (lat.jitterMs != null && lat.jitterMs >= 25.0) ||
                    (lat.avgMs != null && lat.avgMs >= 80.0)
                )
        ) {
            return FaultDecision(
                classification = FaultClassification.LOCAL_NETWORK_INSTABILITY,
                confidence = FaultConfidence.HIGH,
                likely = "Local communication between this handset and your gateway (${lat.gatewayIp}) shows instability (loss ${lat.packetLossPercent}%, avg ${lat.avgMs ?: "N/A"} ms, jitter ${lat.jitterMs ?: "N/A"} ms).",
                alternatives = listOf(
                    "Wi-Fi channel congestion from neighbouring access points.",
                    "Heavy local network load (e.g. backups or camera uploads) or power-saving Wi-Fi throttling."
                ),
                actions = listOf(
                    "Check Wi-Fi Performance Lab for nearby channel congestion and signal fluctuation.",
                    "Test closer to the router to isolate Wi-Fi interference from router overload.",
                    "Consider moving the router to a cleaner 5 GHz channel."
                ),
                articleIds = listOf("intermittent_drops", "slow_wifi", "weak_signal")
            )
        }

        // 7. Possible VPN connectivity issue (device VPN active + unvalidated OR online checks fail while local gateway is healthy)
        val gatewayHealthy = lat != null && lat.receivedCount > 0 && lat.packetLossPercent < 15.0
        if (net.vpnActive && (!net.isValidated || (inet != null && !inet.success))) {
            return FaultDecision(
                classification = FaultClassification.POSSIBLE_VPN_ISSUE,
                confidence = FaultConfidence.MODERATE,
                likely = "A device-level VPN transport is active on Android, while internet validation or outbound reachability failed despite local connectivity.",
                alternatives = listOf(
                    "A VPN server endpoint may be unreachable, expired, or blocked on the current network (e.g. hotel/travel Wi-Fi blocking WireGuard UDP).",
                    "There may also be an upstream ISP outage affecting both VPN and direct traffic."
                ),
                actions = listOf(
                    "Check your VPN app handshake status and try switching to another nearby server.",
                    "On restrictive Wi-Fi, test an alternative WireGuard port or TCP obfuscation if supported by your VPN client.",
                    "Verify whether another device not using the handset VPN can reach the internet."
                ),
                articleIds = listOf("vpn_failures", "router_vs_device_vpn")
            )
        }

        // 8. Possible DNS failure (DNS servers empty, OR optional HTTPS works while DNS fails, OR Private DNS strict causing unvalidated)
        val noDnsConfigured = net.dnsServers.isEmpty() && net.privateDnsMode.equals("Off", ignoreCase = true)
        val dnsFailedWhileGatewayOk = dnsTest != null && !dnsTest.success && (inet?.success == true || gatewayHealthy)
        if (noDnsConfigured || dnsFailedWhileGatewayOk) {
            return FaultDecision(
                classification = FaultClassification.POSSIBLE_DNS_FAILURE,
                confidence = if (dnsTest != null && inet?.success == true) FaultConfidence.HIGH else FaultConfidence.MODERATE,
                likely = "Local network access is available, but domain name resolution (DNS) appears to be failing or unconfigured.",
                alternatives = listOf(
                    "An Android Private DNS hostname may be misconfigured or unreachable on this network.",
                    "The router's upstream DNS forwarder or ISP resolver may be experiencing an outage."
                ),
                actions = listOf(
                    "Check Android Settings -> Network & internet -> Private DNS to confirm the hostname is valid.",
                    "Check your router's WAN DNS configuration or temporarily switch Private DNS to Automatic to test.",
                    "Compare current DNS servers against your Trusted Network Baseline."
                ),
                articleIds = listOf("dns_problems", "private_dns")
            )
        }

        // 9. Possible upstream internet interruption (local gateway healthy + unvalidated or online HTTPS check failed)
        if (gatewayHealthy && (!net.isValidated || (inet != null && !inet.success))) {
            return FaultDecision(
                classification = FaultClassification.POSSIBLE_UPSTREAM_INTERRUPTION,
                confidence = if (inet != null && !inet.success) FaultConfidence.HIGH else FaultConfidence.MODERATE,
                likely = "Your local Wi-Fi link and gateway (${lat?.gatewayIp}) responded normally, but internet validation or outbound HTTPS failed — pointing to an upstream modem/ONT, router WAN, or ISP interruption.",
                alternatives = listOf(
                    "A router-level VPN tunnel (such as WireGuard on an upstream travel router) may have stalled with a kill switch active.",
                    "An upstream ISP maintenance window or local cabinet fault may be underway."
                ),
                actions = listOf(
                    "Check the WAN/Internet LED on your router and optical network terminal (ONT) or modem.",
                    "If using a travel router with WireGuard kill switch, check the router's VPN tunnel status.",
                    "Wait 2–3 minutes before power-cycling the modem/ONT; check your ISP service status via mobile data."
                ),
                articleIds = listOf("isp_interruptions", "wifi_no_internet", "router_vs_device_vpn")
            )
        }

        // 10. Operating normally
        val allNormal = (net.isWifiConnected || net.transportLabel != "None") &&
            net.isValidated &&
            (inet == null || inet.success) &&
            (dnsTest == null || dnsTest.success) &&
            (lat == null || lat.packetLossPercent < 15.0)

        if (allNormal) {
            return FaultDecision(
                classification = FaultClassification.OPERATING_NORMALLY,
                confidence = if (lat != null) FaultConfidence.HIGH else FaultConfidence.MODERATE,
                likely = "Local network configuration, Android validation, and measured local gateway behaviour appear normal.",
                alternatives = listOf(
                    "If a specific website or service feels slow while LAN diagnostics pass, the issue may be isolated to that remote server or upstream routing."
                ),
                actions = listOf(
                    "No immediate local network fault detected.",
                    "If intermittent drops occur later, enable optional Passive Network Monitoring to record outages accurately over time."
                ),
                articleIds = listOf("slow_wifi", "intermittent_drops")
            )
        }

        // 11. Insufficient evidence
        return FaultDecision(
            classification = FaultClassification.INSUFFICIENT_EVIDENCE,
            confidence = FaultConfidence.LOW,
            likely = "Available offline Android telemetry does not contain enough evidence to confirm a single specific fault.",
            alternatives = listOf(
                "Local gateway probes may not have completed, or optional internet diagnostics were not enabled.",
                "Some routers block local diagnostic probes even while operating normally."
            ),
            actions = listOf(
                "Ensure you are connected to the network you wish to test and tap Retest.",
                "Optionally enable Internet Diagnostics in Privacy Centre if you want an explicit HTTPS & DNS reachability check."
            ),
            articleIds = listOf("wifi_no_internet", "dns_problems")
        )
    }
}
