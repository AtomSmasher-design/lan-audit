package com.lanaudit.app

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.diagnostics.TravelReadinessEngine
import com.lanaudit.app.model.*
import com.lanaudit.app.network.MakerSearch
import com.lanaudit.app.ui.LanAuditUiState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ManufacturerSearch4914Test {
    @After fun reset() { OuiDatabase.online = emptyMap() }

    @Test fun onlyTheMakerPartOfAMacIsEverSent() {
        assertEquals("88F872", MakerSearch.prefix("88:f8:72:12:34:56"))
        // A range shared by several makers needs three more characters, never the whole address.
        assertEquals("B84C87000", MakerSearch.prefix("B8:4C:87:00:0A:BC"))
        for (mac in listOf("2E:87:BA:11:22:33", "FF:FF:FF:FF:FF:FF", "00:00:00:00:00:00", "02:00:00:00:00:00", "", "nonsense", null))
            assertNull(mac, MakerSearch.prefix(mac))
    }

    @Test fun repliesAreReadStrictly() {
        val good = """{"success":true,"found":true,"macPrefix":"88F872","company":"HUAWEI TECHNOLOGIES CO.,LTD","isRand":false}"""
        assertEquals(MakerSearch.Reply.Answer("HUAWEI TECHNOLOGIES CO.,LTD"), MakerSearch.parse(good))
        assertEquals(MakerSearch.Reply.Answer(null), MakerSearch.parse("""{"success":true,"found":false,"company":"","isRand":true}"""))
        for (bad in listOf("", "<html>Log in to hotel Wi-Fi</html>", "[]", "{}", """{"success":false,"error":"rate"}""", """{"success":true,"found":true,"company":{}}"""))
            assertEquals(bad, MakerSearch.Reply.Unavailable, MakerSearch.parse(bad))
    }

    @Test fun answersFillGapsAndAreRememberedButTheBuiltInListStays() {
        val mac = generateSequence(0x0C0000) { it + 4 }.map { "%06X".format(it).chunked(2).joinToString(":") + ":00:00:01" }
            .first { OuiDatabase.lookup(it) == null && MakerSearch.prefix(it)!!.length == 6 }
        val prefix = MakerSearch.prefix(mac)!!
        OuiDatabase.online = mapOf(prefix to OnlineMaker("Example Networks", 1L), "88F872" to OnlineMaker("Something Else", 1L))
        assertEquals("Example Networks", OuiDatabase.lookup(mac)?.vendor)
        assertEquals("Huawei", OuiDatabase.lookup("88:F8:72:00:00:01")?.vendor)
        assertEquals("Example Networks", DeviceNames.manufacturer(DeviceInfo("a", "192.168.1.9", mac)))
        val day = 86_400_000L
        assertFalse(MakerSearch.due(prefix, OuiDatabase.online, 30 * day))
        assertTrue(MakerSearch.due(prefix, OuiDatabase.online, 200 * day))
        assertTrue(MakerSearch.due(prefix, mapOf(prefix to OnlineMaker(null, 0L)), 8 * day))
        assertTrue(MakerSearch.due("AAAAAA", OuiDatabase.online, day))
    }

    @Test fun everyDeviceGetsAManufacturerLine() {
        fun d(mac: String?, ssdp: SsdpInfo? = null) = DeviceInfo("x", "192.168.1.5", mac, ssdpInfo = ssdp)
        assertEquals("Wyze Labs", DeviceNames.manufacturer(d("7C:78:B2:00:00:01")))
        assertEquals("hidden by a private MAC address", DeviceNames.manufacturer(d("2E:87:BA:00:00:01")))
        assertEquals("needs MAC access (see Home)", DeviceNames.manufacturer(d(null)))
        assertEquals("Huawei", DeviceNames.manufacturer(d("88:F8:72:00:00:01", SsdpInfo(manufacturer = "Huawei"))))
        assertEquals("Sonos (network chip by Intel)", DeviceNames.manufacturer(d("84:1B:77:00:00:01", SsdpInfo(manufacturer = "Sonos"))))
        assertEquals("Xiaomi", DeviceNames.manufacturer(d("2E:87:BA:00:00:01").copy(isLocalDevice = true, vendor = "Xiaomi")))
    }

    @Test fun privateDevicesCanStillDescribeThemselves() {
        fun d(vararg p: PortFinding) = DeviceInfo("x", "192.168.1.147", "2E:87:BA:00:00:01", openPorts = p.toList())
        assertEquals("Raspberry Pi", d(PortFinding(22, "SSH", "SSH-2.0-OpenSSH_9.2p1 Raspbian-2+deb12u3"), PortFinding(80, "HTTP")).displayName)
        assertEquals("Debian Linux device", d(PortFinding(22, "SSH", "SSH-2.0-OpenSSH_9.2p1 Debian-2")).displayName)
        assertEquals("Pi-hole (web page)", d(PortFinding(80, "HTTP", httpTitle = "Pi-hole")).displayName)
        for (title in listOf("404 Not Found", "Welcome to nginx!", "Login", "Index of /"))
            assertEquals("Device with a web page", d(PortFinding(80, "HTTP", httpTitle = title)).displayName)
    }

    @Test fun routersExtraWifiNamesLeadBackToTheirMaker() {
        assertEquals("Huawei" to false, OuiDatabase.accessPointMaker("88:F8:72:00:00:01"))
        assertEquals("Huawei" to true, OuiDatabase.accessPointMaker("8A:F8:72:00:00:01"))
        assertEquals("88:F8:72:00:00:01", OuiDatabase.accessPointBase("8A:F8:72:00:00:01"))
        assertNull(OuiDatabase.accessPointMaker(null))
    }

    @Test fun masterSwitchAlwaysWinsAndNothingRunsBeforeAChoice() {
        assertFalse(AppPrivacySettings().manufacturerSearchActive)
        assertNull(AppPrivacySettings().manufacturerSearch)
        assertFalse(AppPrivacySettings(manufacturerSearch = true, masterBlockAllExternalChecks = true).manufacturerSearchActive)
        assertTrue(AppPrivacySettings(manufacturerSearch = true, masterBlockAllExternalChecks = false).manufacturerSearchActive)
    }

    @Test fun homeProfileIsRememberedButNotShownOnAnotherNetwork() {
        fun scan(subnet: String, gw: String, ssid: String?, profile: String? = null, mac: String? = null) = ScanHistoryEntry(
            id = "s", timestampEpochMs = 1, subnetCidr = subnet, wifiSsid = ssid, networkProfileId = profile, gatewayIp = gw,
            deviceCount = 1, trustedCount = 0, unknownCount = 0, cameraCount = 0, reviewCount = 0,
            devices = listOf(DeviceInfo("g", gw, mac, isGateway = true)))
        val base = com.lanaudit.app.data.BaselineComparisonEngine.createBaseline(
            NetworkContextInfo(localIp = "192.168.8.2", subnetCidr = "192.168.8.0/24", gatewayIp = "192.168.8.1", wifiSsid = "Home", isWifiConnected = true),
            listOf(DeviceInfo("g", "192.168.8.1", "88:F8:72:00:00:01", isGateway = true)), true, true)
        val ui = LanAuditUiState(networkProfiles = listOf(NetworkProfile("p", "Home", 1, 1, base)), activeProfileId = "p")
        assertEquals("p", ui.activeProfile?.id)
        assertNull(ui.copy(history = listOf(scan("10.0.0.0/24", "10.0.0.1", "Cafe"))).activeProfile)
        assertNull(ui.copy(history = listOf(scan("192.168.8.0/24", "192.168.8.1", "Cafe"))).activeProfile)
        assertNull(ui.copy(history = listOf(scan("192.168.8.0/24", "192.168.8.1", null, mac = "7C:78:B2:00:00:09"))).activeProfile)
        assertEquals("p", ui.copy(history = listOf(scan("192.168.8.0/24", "192.168.8.1", null))).activeProfile?.id)
        assertEquals("p", ui.copy(history = listOf(scan("192.168.8.0/24", "192.168.8.1", "Home 5G", mac = "88:F8:72:00:00:01"))).activeProfile?.id)
    }
}
