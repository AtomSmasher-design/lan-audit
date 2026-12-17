package com.lanaudit.app

import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.TrustClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaselineComparisonEngineTest {

    private val baseNet = NetworkContextInfo(
        localIp = "192.168.1.50",
        subnetCidr = "192.168.1.0/24",
        gatewayIp = "192.168.1.1",
        wifiSsid = "HomeWiFi",
        wifiSecurityLabel = "WPA3-Personal (SAE)",
        dnsServers = listOf("192.168.1.1"),
        privateDnsMode = "Active (Opportunistic / Automatic)",
        vpnActive = false
    )

    @Test
    fun detectsIpChangeNewDeviceMissingDeviceAndConfigShifts() {
        val gw = DeviceInfo(id = "50:C7:BF:00:00:01", ip = "192.168.1.1", mac = "50:C7:BF:00:00:01", isGateway = true, trust = TrustClassification.TRUSTED)
        val cam = DeviceInfo(id = "2C:AA:8E:11:22:33", ip = "192.168.1.40", mac = "2C:AA:8E:11:22:33", category = DeviceCategory.CAMERA, trust = TrustClassification.TRUSTED)
        val sleeper = DeviceInfo(id = "AA:BB:CC:11:22:33", ip = "192.168.1.77", mac = "AA:BB:CC:11:22:33", trust = TrustClassification.TRUSTED)

        val baseline = BaselineComparisonEngine.createBaseline(
            network = baseNet,
            devices = listOf(gw, cam, sleeper),
            shizukuAvailable = true,
            locationPermissionGranted = true,
            nowEpochMs = 1000L
        )
        val profile = NetworkProfile("p1", "Home", 1000L, 1000L, baseline)

        // Next audit: cam got a new DHCP IP & new port, sleeper not visible, guest phone arrived, DNS changed
        val camMoved = cam.copy(ip = "192.168.1.45", openPorts = listOf(PortFinding(554, "RTSP")))
        val newGuest = DeviceInfo(id = "DE:AD:BE:EF:00:01", ip = "192.168.1.99", mac = "DE:AD:BE:EF:00:01")
        val nextNet = baseNet.copy(dnsServers = listOf("1.1.1.1"), vpnActive = true)

        val diff = BaselineComparisonEngine.compare(
            profile = profile,
            currentNetwork = nextNet,
            currentDevices = listOf(gw, camMoved, newGuest),
            shizukuAvailable = true,
            locationPermissionGranted = true,
            nowEpochMs = 2000L
        )

        assertNotNull(diff)
        assertEquals(1, diff!!.unchangedTrustedCount)
        assertEquals(1, diff.newlyObserved.size)
        assertEquals("192.168.1.99", diff.newlyObserved.first().ip)
        assertEquals(1, diff.notCurrentlyVisible.size)
        assertEquals("192.168.1.77", diff.notCurrentlyVisible.first().ip)
        assertEquals(1, diff.deviceChanges.size)
        assertTrue(diff.deviceChanges.first().changes.any { it.label == "IP Address" && it.afterValue == "192.168.1.45" })
        assertTrue(diff.configChanges.any { it.label == "DNS Servers" })
        assertTrue(diff.configChanges.any { it.label == "Device VPN State" })
    }

    @Test
    fun flagsRandomisedMacRotationAsAmbiguousAndAllowsManualResolution() {
        val basePhone = DeviceInfo(id = "DA:11:22:33:44:55", ip = "192.168.1.25", mac = "DA:11:22:33:44:55", customLabel = "Phone")
        val baseline = BaselineComparisonEngine.createBaseline(baseNet, listOf(basePhone), true, true, 1000L)
        val profile = NetworkProfile("p1", "Home", 1000L, 1000L, baseline)

        val rotatedPhone = DeviceInfo(id = "DE:99:88:77:66:55", ip = "192.168.1.25", mac = "DE:99:88:77:66:55")

        val unresolved = BaselineComparisonEngine.compare(profile, baseNet, listOf(rotatedPhone), true, true)!!
        assertEquals(1, unresolved.ambiguousMatches.size)
        assertEquals(0, unresolved.newlyObserved.size)

        val resolved = BaselineComparisonEngine.compare(
            profile = profile,
            currentNetwork = baseNet,
            currentDevices = listOf(rotatedPhone),
            shizukuAvailable = true,
            locationPermissionGranted = true,
            manualResolutions = mapOf(rotatedPhone.id to basePhone.id)
        )!!
        assertEquals(0, resolved.ambiguousMatches.size)
        assertEquals(1, resolved.deviceChanges.size)
        assertTrue(resolved.deviceChanges.first().changes.any { it.label == "MAC Address" })
    }
}
