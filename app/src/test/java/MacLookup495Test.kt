package com.lanaudit.app

import com.lanaudit.app.shizuku.MacLookup
import com.lanaudit.app.diagnostics.TravelReadinessEngine
import com.lanaudit.app.model.*
import org.junit.Assert.*
import org.junit.Test

class MacLookup495Test {
    private val gw = "192.0.2.1"
    private val mac = "00:00:5E:00:53:01"
    private val entry = "$gw dev wlan0 lladdr $mac REACHABLE"
    private val arp = "$gw 0x1 0x2 $mac * wlan0"
    @Test fun permissionAndFailureAreNotSuccess() {
        assertEquals(0, MacLookup().count)
        val result = MacLookup.result(null, gw, false, "Timeout")
        assertEquals(0, result.count)
        assertTrue(result.message.contains("Timeout"))
    }
    @Test fun duplicateGatewayIsCountedOnceWithoutIdentifiers() {
        val result = MacLookup.result("#IP_NEIGH\n$entry\n#PROC_ARP\n$arp", gw, false, "")
        assertEquals(1, result.count)
        assertEquals(mac, result.gatewayAddress)
        assertFalse(result.toString().contains(mac))
        assertTrue(result.message.contains("Gateway MAC found"))
        assertFalse(result.message.contains(mac) || result.message.contains(gw))
    }
    @Test fun compatibilityReportsMissingGateway() {
        val result = MacLookup.result(arp, "192.0.2.2", true, "")
        assertEquals(1, result.count)
        assertTrue(result.message.contains("compatibility"))
        assertNull(result.gatewayAddress)
        assertTrue(result.message.contains("Gateway MAC missing"))
    }
    @Test fun noFalseGreenOnEmptyOrFailedRows() {
        val rows = "$gw dev wlan0 FAILED\n$gw 0x1 0x0 00:00:00:00:00:00 * wlan0\nPermission denied"
        assertEquals(0, MacLookup.result(rows, gw, true, "").count)
    }
    private fun checks(exp: VpnProfileExpectation) =
        TravelReadinessEngine.evaluate(NetworkContextInfo(privateDnsMode = "Off / Standard DNS"),
            null, exp, AppPrivacySettings()).checks.map { it.id }
    @Test fun directDefaultsAreOptional() {
        val ids = checks(VpnProfileExpectation())
        assertFalse("tr_vpn" in ids || "tr_private_dns" in ids)
    }
    @Test fun manualRequirementsAreRetained() {
        val ids = checks(VpnProfileExpectation(expectPrivateDns = true, expectDeviceVpn = true, manuallySelected = true))
        assertTrue("tr_vpn" in ids && "tr_private_dns" in ids)
    }
}
