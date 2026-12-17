package com.lanaudit.app

import com.lanaudit.app.model.*
import com.lanaudit.app.network.DeviceClassifier
import org.junit.Assert.*
import org.junit.Test

class DeviceNaming496Test {
    private val client = DeviceInfo("test", "192.168.1.22", mac = "02:00:00:11:22:33")
    @Test fun gatewayHasFriendlyNameEvenInStoredScan() {
        val d = DeviceNames.refresh(client.copy(isGateway = true, mac = "88:F8:72:00:00:01", hostname = "hirouter.net"))
        assertEquals("Huawei router", d.displayName)
        assertEquals("Huawei", d.vendor)
    }
    @Test fun privateAddressDoesNotIdentifyMobile() {
        assertEquals(DeviceCategory.UNKNOWN, DeviceClassifier.classifyAndEnrich(client).category)
        val old = client.copy(category = DeviceCategory.PHONE_OR_TABLET, vendor = "Private / Randomised MAC")
        assertEquals(DeviceCategory.UNKNOWN, DeviceNames.refresh(old).category)
        assertNull(DeviceNames.refresh(old).vendor)
        assertEquals(DeviceCategory.PHONE_OR_TABLET, DeviceNames.refresh(old.copy(categoryManuallySet = true)).category)
    }
    @Test fun advertisedExtender() {
        val d = client.copy(ssdpInfo = SsdpInfo(manufacturer = "TP-Link", modelName = "RE305"))
        assertEquals("TP-Link Wi-Fi extender", d.displayName)
        assertEquals(DeviceCategory.ACCESS_POINT, DeviceClassifier.classifyAndEnrich(d).category)
        assertEquals("Hallway", d.copy(customLabel = "Hallway").displayName)
    }
    @Test fun pageTitleCanIdentifyExtender() {
        val d = client.copy(openPorts = listOf(PortFinding(80, "HTTP", httpTitle = "TP-Link Range Extender")))
        assertEquals("TP-Link Wi-Fi extender", d.displayName)
    }
    @Test fun noGuessFromServices() {
        val d = client.copy(openPorts = listOf(PortFinding(22,"SSH"),PortFinding(80,"HTTP",httpTitle="Opening...")))
        assertEquals("Device with a web page", d.displayName)
        assertEquals("Unnamed device", client.displayName)
    }
    @Test fun fireTv() {
        assertEquals("Amazon Fire TV", client.copy(hostname="FireTV-Stick").displayName)
    }
}
