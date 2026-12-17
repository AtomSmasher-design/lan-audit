package com.lanaudit.app

import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.network.ArpTableReader
import com.lanaudit.app.network.SsdpDiscovery
import com.lanaudit.app.network.SubnetMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkParsersTest {

    @Test
    fun parsesIpNeighAndProcNetArp() {
        val ipNeigh = """
            192.168.1.1 dev wlan0 lladdr 50:c7:bf:12:34:56 REACHABLE
            192.168.1.42 dev wlan0 lladdr 2c:aa:8e:aa:bb:cc STALE
            192.168.1.99 dev wlan0 lladdr 00:00:00:00:00:00 FAILED
        """.trimIndent()

        val parsed = ArpTableReader.parseIpNeighOutput(ipNeigh)
        assertEquals(2, parsed.size)
        assertEquals("50:C7:BF:12:34:56", parsed["192.168.1.1"])
        assertEquals("2C:AA:8E:AA:BB:CC", parsed["192.168.1.42"])
        assertFalse(parsed.containsKey("192.168.1.99"))

        val procArp = """
            IP address       HW type     Flags       HW address            Mask     Device
            192.168.1.1      0x1         0x2         50:c7:bf:12:34:56     *        wlan0
            192.168.1.50     0x1         0x0         00:00:00:00:00:00     *        wlan0
        """.trimIndent()
        val parsedProc = ArpTableReader.parseProcNetArp(procArp)
        assertEquals(1, parsedProc.size)
        assertEquals("50:C7:BF:12:34:56", parsedProc["192.168.1.1"])
    }

    @Test
    fun parsesSsdpHeadersAndUpnpDeviceXml() {
        val ssdpRaw = """
            HTTP/1.1 200 OK
            LOCATION: http://192.168.1.1:1900/rootDesc.xml
            SERVER: Linux/4.14 UPnP/1.1 MiniUPnPd/2.1
            ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1
        """.trimIndent()

        val base = SsdpDiscovery.parseSsdpResponse(ssdpRaw)
        assertEquals("http://192.168.1.1:1900/rootDesc.xml", base.locationUrl)
        assertTrue(base.serverHeader?.contains("MiniUPnPd") == true)

        val xml = """
            <root>
              <device>
                <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
                <friendlyName>ASUS RT-AX86U</friendlyName>
                <manufacturer>ASUSTeK Computer Inc.</manufacturer>
                <modelName>RT-AX86U</modelName>
              </device>
            </root>
        """.trimIndent()

        val enriched = SsdpDiscovery.parseUpnpDeviceXml(xml, base)
        assertEquals("ASUS RT-AX86U", enriched.friendlyName)
        assertEquals("ASUSTeK Computer Inc.", enriched.manufacturer)
        assertEquals("RT-AX86U", enriched.modelName)
    }

    @Test
    fun computesSubnetCidrAndHostList() {
        assertEquals("192.168.1.0/24", SubnetMath.toSubnetCidr("192.168.1.45", 24))
        val hosts = SubnetMath.generateScanHosts("192.168.1.45", 24, "192.168.1.1")
        assertEquals(254, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
    }

    @Test
    fun exportsCsvAndSummaryCleanly() {
        val net = NetworkContextInfo(
            localIp = "192.168.1.100",
            subnetCidr = "192.168.1.0/24",
            gatewayIp = "192.168.1.1",
            wifiSsid = "HomeWiFi",
            wifiSecurityLabel = "WPA3-Personal (SAE)"
        )
        val devices = listOf(
            DeviceInfo(
                id = "2C:AA:8E:11:22:33",
                ip = "192.168.1.42",
                mac = "2C:AA:8E:11:22:33",
                vendor = "Wyze Labs",
                customLabel = "Porch, Camera",
                category = DeviceCategory.CAMERA,
                openPorts = listOf(PortFinding(554, "RTSP")),
                isFavorite = true
            )
        )

        val csv = ExportFormatter.toCsv(devices)
        assertTrue(csv.contains("\"Porch, Camera\""))
        assertTrue(csv.contains("554/RTSP"))

        val summary = ExportFormatter.toSummaryReport(net, devices, generatedAtEpochMs = 1700000000000L)
        assertTrue(summary.contains("=== LAN Audit Summary ==="))
        assertTrue(summary.contains("Likely Cameras: 1"))
        assertTrue(summary.contains("Porch, Camera"))
    }
}
