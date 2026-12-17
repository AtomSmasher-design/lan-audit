package com.lanaudit.app

import com.lanaudit.app.diagnostics.ConnectionFaultFinder
import com.lanaudit.app.diagnostics.FaultFinderInputs
import com.lanaudit.app.diagnostics.VpnPrivacyEngine
import com.lanaudit.app.model.FaultClassification
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.OnlineDiagnosticResult
import com.lanaudit.app.model.VpnConnectionEvent
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.WifiLiveMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V3FaultFinderAndVpnTest {

    private fun healthyNetwork() = NetworkContextInfo(
        localIp = "192.168.1.42",
        subnetCidr = "192.168.1.0/24",
        gatewayIp = "192.168.1.1",
        dnsServers = listOf("192.168.1.1"),
        privateDnsMode = "Strict",
        privateDnsHost = "dns.example-dot.net",
        ipv4Available = true,
        isValidated = true,
        transportLabel = "Wi-Fi",
        isWifiConnected = true
    )

    private fun healthyWifi() = WifiLiveMetrics(
        rssiDbm = -52,
        signalQualityLabel = "Very Good",
        linkSpeedMbps = 433,
        isConnected = true
    )

    private fun healthyLatency() = GatewayLatencyResult(
        gatewayIp = "192.168.1.1",
        sentCount = 6,
        receivedCount = 6,
        minMs = 1.8,
        avgMs = 3.2,
        maxMs = 5.1,
        jitterMs = 0.9,
        packetLossPercent = 0.0
    )

    @Test
    fun faultFinderDetectsWifiDisabled() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = NetworkContextInfo(transportLabel = "None", isWifiConnected = false),
                wifi = WifiLiveMetrics(isConnected = false),
                wifiEnabled = false,
                airplaneModeOn = false,
                gatewayLatency = null
            )
        )
        assertEquals(FaultClassification.WIFI_DISABLED, report.classification)
    }

    @Test
    fun faultFinderDetectsCaptivePortal() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(isCaptivePortal = true, isValidated = false),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency()
            )
        )
        assertEquals(FaultClassification.CAPTIVE_PORTAL_DETECTED, report.classification)
    }

    @Test
    fun faultFinderDetectsLocalAddressProblem() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(localIp = "169.254.12.9", gatewayIp = null, isValidated = false),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = null
            )
        )
        assertEquals(FaultClassification.LOCAL_ADDRESS_PROBLEM, report.classification)
    }

    @Test
    fun faultFinderDetectsWeakWireless() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(isValidated = false),
                wifi = healthyWifi().copy(rssiDbm = -86, signalQualityLabel = "Very Weak"),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = null
            )
        )
        assertEquals(FaultClassification.WEAK_WIRELESS, report.classification)
    }

    @Test
    fun faultFinderDetectsGatewayUnavailable() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(isValidated = false),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = GatewayLatencyResult("192.168.1.1", sentCount = 5, receivedCount = 0, packetLossPercent = 100.0)
            )
        )
        assertEquals(FaultClassification.GATEWAY_UNAVAILABLE, report.classification)
    }

    @Test
    fun faultFinderDetectsLocalInstability() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork(),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency().copy(packetLossPercent = 33.3, jitterMs = 31.5)
            )
        )
        assertEquals(FaultClassification.LOCAL_NETWORK_INSTABILITY, report.classification)
    }

    @Test
    fun faultFinderDetectsPossibleVpnIssue() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(vpnActive = true, isValidated = false),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency()
            )
        )
        assertEquals(FaultClassification.POSSIBLE_VPN_ISSUE, report.classification)
    }

    @Test
    fun faultFinderDetectsPossibleDnsFailure() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork(),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency(),
                optionalInternetCheck = OnlineDiagnosticResult("Internet", "gstatic", true, "HTTP 204", "", 1L),
                optionalDnsCheck = OnlineDiagnosticResult("DNS", "resolver", false, "UnknownHostException", "", 1L)
            )
        )
        assertEquals(FaultClassification.POSSIBLE_DNS_FAILURE, report.classification)
    }

    @Test
    fun faultFinderDetectsPossibleUpstreamInterruption() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork().copy(isValidated = false),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency(),
                optionalInternetCheck = OnlineDiagnosticResult("Internet", "gstatic", false, "Timeout", "", 1L)
            )
        )
        assertEquals(FaultClassification.POSSIBLE_UPSTREAM_INTERRUPTION, report.classification)
    }

    @Test
    fun faultFinderReportsNormalWhenAllHealthy() {
        val report = ConnectionFaultFinder.diagnose(
            FaultFinderInputs(
                network = healthyNetwork(),
                wifi = healthyWifi(),
                wifiEnabled = true,
                airplaneModeOn = false,
                gatewayLatency = healthyLatency()
            )
        )
        assertEquals(FaultClassification.OPERATING_NORMALLY, report.classification)
    }

    @Test
    fun vpnEngineDistinguishesUpstreamRouterVpnFromDeviceVpn() {
        val routerExp = VpnPrivacyEngine.defaultExpectationFor(VpnOperatingProfileType.MANGO_WIREGUARD)
        val net = healthyNetwork().copy(gatewayIp = "192.168.8.1", vpnActive = false)
        val eval = VpnPrivacyEngine.evaluate(net, routerExp, baseline = null, vpnEvents = emptyList())
        assertTrue("Upstream router VPN profile must NOT flag missing handset VPN as deviation", eval.matchesExpectations)
        assertTrue(eval.routerVpnExplanation.contains("does NOT mean router VPN is down"))
    }

    @Test
    fun vpnEngineFlagsMissingDeviceVpnAndDnsBaselineChange() {
        val exp = VpnPrivacyEngine.defaultExpectationFor(VpnOperatingProfileType.HOME_DEVICE_VPN)
        val net = healthyNetwork().copy(vpnActive = false, dnsServers = listOf("8.8.8.8"))
        val baseline = NetworkBaseline(savedAtEpochMs = 1000L, dnsServers = listOf("192.168.1.1"))
        val events = listOf(VpnConnectionEvent("e1", 900_000L, false, "Wi-Fi", "Dropped"))
        val eval = VpnPrivacyEngine.evaluate(net, exp, baseline, events, nowEpochMs = 1_000_000L)
        assertFalse(eval.matchesExpectations)
        assertEquals(1, eval.interruptionCount24h)
        assertTrue(eval.deviations.any { it.contains("device-level VPN", ignoreCase = true) })
        assertTrue(eval.deviations.any { it.contains("DNS servers", ignoreCase = true) })
    }
}
