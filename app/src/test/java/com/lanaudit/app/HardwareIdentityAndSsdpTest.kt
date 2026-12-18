package com.lanaudit.app

import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceNames
import com.lanaudit.app.model.InventoryNames
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.SsdpInfo
import com.lanaudit.app.network.DeviceClassifier
import com.lanaudit.app.network.SsdpDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareIdentityAndSsdpTest {

    @Test
    fun prioritisesManufacturerModelAndModelNumberOverArbitraryFriendlyNameAndMisleadingSsid() {
        val misleadingNetwork = NetworkContextInfo(
            localIp = "192.168.8.156",
            gatewayIp = "192.168.8.1",
            subnetCidr = "192.168.8.0/24",
            wifiSsid = "Example-WiFi",
            isWifiConnected = true
        )
        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
                <friendlyName>Example-WiFi</friendlyName>
                <manufacturer>Huawei</manufacturer>
                <modelName>4G Router 3 Pro</modelName>
                <modelNumber>B535-232</modelNumber>
                <deviceList>
                  <device>
                    <deviceType>urn:schemas-upnp-org:device:WANDevice:1</deviceType>
                    <friendlyName>WANDevice</friendlyName>
                    <modelName>WANDevice</modelName>
                    <modelNumber>1.0</modelNumber>
                  </device>
                </deviceList>
              </device>
            </root>
        """.trimIndent()

        val ssdp = SsdpDiscovery.parseUpnpDeviceXml(xml)
        assertEquals("Huawei", ssdp.manufacturer)
        assertEquals("4G Router 3 Pro", ssdp.modelName)
        assertEquals("B535-232", ssdp.modelNumber)

        val gateway = DeviceClassifier.classifyAndEnrich(
            raw = DeviceInfo(
                id = "gw",
                ip = "192.168.8.1",
                mac = "88:F8:72:00:00:01",
                isGateway = true,
                ssdpInfo = ssdp
            ),
            networkContext = misleadingNetwork
        )

        val summary = InventoryNames.gatewayHardwareSummary(gateway)
        assertEquals("Huawei", summary.reportedManufacturer)
        assertEquals("4G Router 3 Pro (B535-232)", summary.reportedModel)
        assertEquals("B535-232", summary.reportedModelNumber)
        assertEquals("Huawei 4G Router 3 Pro (B535-232)", summary.headline)
        assertEquals("Example-WiFi", summary.friendlyName)
        assertTrue(summary.hasObservedModel)

        // Device displayName prioritises reported hardware over arbitrary friendlyName / SSID
        assertEquals("Huawei 4G Router 3 Pro (B535-232)", gateway.displayName)
        assertFalse(gateway.displayName.contains("Example-WiFi", ignoreCase = true))
        assertEquals("Huawei 4G Router 3 Pro (B535-232)" to "Reported hardware", InventoryNames.advertised(gateway))
    }

    @Test
    fun surfacesModelNumberEvenWhenModelNameIsAbsentOrPurelyNumericAcrossManufacturers() {
        // Case 1: Only modelNumber reported (e.g. GL.iNet travel router behind misleading hotel/ISP SSID)
        val travelGw = DeviceInfo(
            id = "gw_travel",
            ip = "192.168.8.1",
            mac = "94:83:C4:11:22:33",
            isGateway = true,
            ssdpInfo = SsdpInfo(
                friendlyName = "Starbucks_Guest_5G",
                manufacturer = "GL.iNet",
                modelName = null,
                modelNumber = "GL-MT300N-V2"
            )
        )
        val travelSummary = InventoryNames.gatewayHardwareSummary(travelGw)
        assertEquals("GL-MT300N-V2", travelSummary.reportedModel)
        assertEquals("GL-MT300N-V2", travelSummary.reportedModelNumber)
        assertEquals("GL.iNet GL-MT300N-V2", travelSummary.headline)
        assertTrue(travelSummary.hasObservedModel)
        assertEquals("GL.iNet GL-MT300N-V2", travelGw.displayName)

        // Case 2: Purely numeric modelNumber + deduplication when modelName already contains it (AVM FRITZ!Box 7590)
        val fritz = DeviceInfo(
            id = "gw_fritz",
            ip = "192.168.178.1",
            mac = "34:31:C4:AA:BB:CC",
            isGateway = true,
            ssdpInfo = SsdpInfo(
                friendlyName = "NETGEAR-5G",
                manufacturer = "AVM",
                modelName = "FRITZ!Box 7590",
                modelNumber = "7590"
            )
        )
        val fritzSummary = InventoryNames.gatewayHardwareSummary(fritz)
        assertEquals("FRITZ!Box 7590", fritzSummary.reportedModel)
        assertEquals("7590", fritzSummary.reportedModelNumber)
        assertEquals("AVM FRITZ!Box 7590", fritzSummary.headline)

        // Case 3: Purely numeric modelNumber alone (e.g. "5268")
        assertEquals("5268", InventoryNames.cleanModel("5268"))
        assertNull(InventoryNames.cleanModel("192.168.1.1"))
        assertNull(InventoryNames.cleanModel("AA:BB:CC:DD:EE:FF"))
        assertNull(InventoryNames.cleanModel("1.0"))
        assertNull(InventoryNames.cleanModel("Internet Gateway Device"))

        // Case 4: Generic non-gateway device (e.g. Synology NAS with arbitrary friendly name)
        val nas = DeviceInfo(
            id = "nas",
            ip = "192.168.1.25",
            mac = "00:11:32:AA:BB:CC",
            ssdpInfo = SsdpInfo(
                friendlyName = "MediaBox",
                manufacturer = "Synology",
                modelName = "DiskStation",
                modelNumber = "DS920+"
            )
        )
        assertEquals("Synology DiskStation (DS920+)", nas.displayName)
        assertEquals("Synology DiskStation (DS920+)" to "Reported hardware", InventoryNames.advertised(nas))
    }

    @Test
    fun neverInfersExactModelFromMacVendorOrMisleadingSsidAlone() {
        val misleadingSsidNet = NetworkContextInfo(
            localIp = "192.168.1.50",
            gatewayIp = "192.168.1.1",
            subnetCidr = "192.168.1.0/24",
            wifiSsid = "TP-Link_Archer_AX73_5G",
            isWifiConnected = true
        )
        val macOnlyGateway = DeviceClassifier.classifyAndEnrich(
            raw = DeviceInfo(
                id = "gw_oui_only",
                ip = "192.168.1.1",
                mac = "88:F8:72:00:00:01", // Huawei OUI, NO SSDP model reported
                isGateway = true,
                ssdpInfo = null
            ),
            networkContext = misleadingSsidNet
        )

        val summary = InventoryNames.gatewayHardwareSummary(macOnlyGateway)
        assertNull("Must NOT infer manufacturer as reported when SSDP absent", summary.reportedManufacturer)
        assertNull("Must NOT infer exact model from MAC OUI or SSID", summary.reportedModel)
        assertNull(summary.reportedModelNumber)
        assertFalse(summary.hasObservedModel)
        assertEquals("Huawei", summary.adapterVendor)
        assertTrue(summary.headline.contains("adapter OUI only", ignoreCase = true))
        assertFalse(summary.headline.contains("Archer", ignoreCase = true))
        assertFalse(summary.headline.contains("TP-Link", ignoreCase = true))
        assertEquals("Huawei router", DeviceNames.name(macOnlyGateway))
    }

    @Test
    fun ssdpMergingPrefersInternetGatewayDeviceLocationAndUnescapesXmlEntities() {
        val mediaResp = SsdpDiscovery.parseSsdpResponse(
            "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.1:49152/dlna.xml\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n"
        )
        val igdResp = SsdpDiscovery.parseSsdpResponse(
            "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.1:5000/rootDesc.xml\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n"
        )
        val merged = SsdpDiscovery.mergeSsdp(mediaResp, igdResp)
        assertEquals("http://192.168.1.1:5000/rootDesc.xml", merged.locationUrl)
        assertEquals("urn:schemas-upnp-org:device:InternetGatewayDevice:1", merged.deviceType)

        val xmlWithEntities = """
            <root>
              <device>
                <manufacturer>D-Link &amp; Partners</manufacturer>
                <modelName>DIR&#x2D;882</modelName>
                <modelNumber>Rev. A1</modelNumber>
              </device>
            </root>
        """.trimIndent()
        val parsed = SsdpDiscovery.parseUpnpDeviceXml(xmlWithEntities)
        assertEquals("D-Link & Partners", parsed.manufacturer)
        assertEquals("DIR-882", parsed.modelName)
        assertEquals("Rev. A1", parsed.modelNumber)
    }
}
