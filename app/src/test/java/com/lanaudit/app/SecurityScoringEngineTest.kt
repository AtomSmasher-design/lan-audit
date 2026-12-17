package com.lanaudit.app

import com.lanaudit.app.data.ScoringWeights
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.FindingSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.RtspProbeResult
import com.lanaudit.app.model.TrustClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityScoringEngineTest {

    @Test
    fun missingWifiPermissionReducesCoverageWithoutPenalisingScore() {
        val gw = DeviceInfo(id = "gw", ip = "192.168.1.1", isGateway = true, trust = TrustClassification.TRUSTED)
        val netWithoutSec = NetworkContextInfo(
            localIp = "192.168.1.20",
            gatewayIp = "192.168.1.1",
            wifiSecurityLabel = null,
            privateDnsMode = "Active (Opportunistic / Automatic)",
            isWifiConnected = true
        )
        val netWithWpa3 = netWithoutSec.copy(wifiSecurityLabel = "WPA3-Personal (SAE)")
        val allRouterChecks = setOf(
            "gw_admin_pass", "gw_factory_replaced", "gw_firmware", "gw_remote_mgmt",
            "gw_wps", "gw_firewall", "gw_upnp", "gw_guest_iso", "gw_port_forwards", "gw_dns"
        )

        val assessedWithoutPerm = SecurityScoringEngine.evaluate(
            network = netWithoutSec,
            devices = listOf(gw),
            routerChecklistCheckedIds = allRouterChecks,
            baselineExists = true,
            baselineComparison = null
        )
        val assessedWithWpa3 = SecurityScoringEngine.evaluate(
            network = netWithWpa3,
            devices = listOf(gw),
            routerChecklistCheckedIds = allRouterChecks,
            baselineExists = true,
            baselineComparison = null
        )

        // Score stays 100 when assessed items are clean, but coverage drops when Wi-Fi security is unavailable
        assertEquals(100, assessedWithoutPerm.score)
        assertTrue(assessedWithoutPerm.coveragePercent < assessedWithWpa3.coveragePercent)
        assertFalse(assessedWithoutPerm.findings.any { it.id == "wifi_sec_unavailable" && it.pointsDeducted > 0 })
    }

    @Test
    fun flagsHighSeverityForOpenWifiTelnetAndUnauthRtsp() {
        val gw = DeviceInfo(
            id = "gw",
            ip = "192.168.1.1",
            isGateway = true,
            openPorts = listOf(PortFinding(23, "Telnet"))
        )
        val cam = DeviceInfo(
            id = "cam",
            ip = "192.168.1.55",
            openPorts = listOf(PortFinding(554, "RTSP")),
            rtspProbe = RtspProbeResult(554, RtspCheckStatus.OPEN_NO_AUTH, summary = "Open")
        )
        val openNet = NetworkContextInfo(
            localIp = "192.168.1.20",
            gatewayIp = "192.168.1.1",
            wifiSecurityLabel = "Open (Unencrypted)",
            privateDnsMode = "Off / Standard DNS",
            isWifiConnected = true
        )

        val result = SecurityScoringEngine.evaluate(
            network = openNet,
            devices = listOf(gw, cam),
            routerChecklistCheckedIds = emptySet(),
            baselineExists = false,
            baselineComparison = null
        )

        assertTrue(result.highSeverityCount >= 3)
        assertTrue(result.score < 50)
        assertTrue(result.manualVerificationPendingCount > 0)
        assertTrue(result.findings.any { it.id == "wifi_open" && it.severity == FindingSeverity.HIGH })
        assertTrue(result.findings.any { it.id == "gw_telnet_open" && it.severity == FindingSeverity.HIGH })
        assertTrue(result.findings.any { it.id == "net_rtsp_no_auth" && it.severity == FindingSeverity.HIGH })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWeightsNotSummingTo100() {
        ScoringWeights(routerConfiguration = 50, wifiSecurity = 50, deviceManagement = 10, networkConfiguration = 0, privacyAndDns = 0)
    }
}
