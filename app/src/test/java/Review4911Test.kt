package com.lanaudit.app

import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.model.*
import com.lanaudit.app.network.ServiceInspector
import com.lanaudit.app.security.*
import org.junit.Assert.*
import org.junit.Test

class Review4911Test {
    private val net = NetworkContextInfo(
        localIp = "192.168.1.20",
        prefixLength = 24,
        subnetCidr = "192.168.1.0/24",
        gatewayIp = "192.168.1.1",
        wifiSsid = "Example",
        isWifiConnected = true
    )
    private val gw = DeviceInfo("g", "192.168.1.1", isGateway = true)
    private fun profile(id: String, n: NetworkContextInfo = net, g: DeviceInfo = gw) =
        NetworkProfile(id, id, 1, 1, BaselineComparisonEngine.createBaseline(n, listOf(g), false, true))

    @Test fun everyAuditProbesPlaintextAdminPorts() {
        assertTrue(ServiceInspector.STANDARD_PORTS.containsAll(listOf(21, 23)))
    }

    @Test fun baselineSurvivesWithoutHardwareAddresses() {
        val home = profile("home")
        assertEquals(home, IdentityMemory.fallbackProfile(net, null, listOf(home), null))
        assertNull(IdentityMemory.fallbackProfile(net.copy(wifiSsid = "Other"), null, listOf(home), "home"))
        assertNull(IdentityMemory.fallbackProfile(net.copy(gatewayIp = "192.168.1.254"), null, listOf(home), "home"))
    }

    @Test fun unknownSsidOnlyUsesActiveProfile() {
        val home = profile("home")
        val hidden = net.copy(wifiSsid = null)
        assertNull(IdentityMemory.fallbackProfile(hidden, null, listOf(home), null))
        assertEquals(home, IdentityMemory.fallbackProfile(hidden, null, listOf(home), "home"))
    }

    @Test fun knownGatewayMacIsNeverOverridden() {
        val known = profile("home", g = gw.copy(mac = "84:1B:77:00:00:01"))
        assertNull(IdentityMemory.fallbackProfile(net, "84:1B:77:00:00:02", listOf(known), "home"))
    }

    @Test fun auditDepthAloneIsNotAChange() {
        fun dev(deep: Boolean?, vararg p: Int) = DeviceInfo(
            "a", "192.168.1.10", mac = "84:1B:77:00:00:01",
            deepProbed = deep, openPorts = p.map { PortFinding(it, "x") }
        )
        fun diff(a: DeviceInfo, b: DeviceInfo) = BaselineComparisonEngine.compare(
            NetworkProfile("p", "p", 1, 1, BaselineComparisonEngine.createBaseline(net, listOf(a), true, true)),
            net, listOf(b), true, true
        )!!.deviceChanges.size
        assertEquals(0, diff(dev(true, 80, 445, 5000), dev(false, 80)))
        assertEquals(1, diff(dev(true, 80, 445), dev(true, 80)))
        assertEquals(1, diff(dev(true, 80), dev(false, 80, 23)))
    }

    @Test fun externalScreenIsAGracePeriodNotABypass() {
        val start = AppLockState(lockEnabled = true, timeout = AutoLockTimeout.IMMEDIATE)
        fun away(ms: Long) = AppLockStateMachine.run {
            onForegrounded(onBackgrounded(markLaunchingExternalPicker(start), false, 0), ms)
        }
        assertFalse(away(60_000).isLocked)
        assertTrue(away(8 * 3_600_000L).isLocked)
        val afterDialog = AppLockStateMachine.onResumed(AppLockStateMachine.markLaunchingExternalPicker(start))
        assertTrue(AppLockStateMachine.onBackgrounded(afterDialog, false, 0).isLocked)
    }

    @Test fun hiddenWifiNameStillMatchesByGatewayMac() {
        val mac = "84:1B:77:00:00:01"
        val hidden = net.copy(wifiSsid = null)
        val home = profile("home", hidden, gw.copy(mac = mac))
        // MAC-first rule: gateway MAC + subnet identifies the router even when SSID is hidden.
        assertNotNull(IdentityMemory.scope(mac, null, net.subnetCidr))
        assertEquals(home, IdentityMemory.fallbackProfile(hidden, mac, listOf(home), null))
        assertNull(IdentityMemory.fallbackProfile(hidden, "84:1B:77:00:00:02", listOf(home), "home"))
    }

    @Test fun hiddenWifiNameKeepsEarlierAuditsButNotOtherNetworks() {
        val mac = "84:1B:77:00:00:01"
        val hidden = net.copy(wifiSsid = null)
        val scan = ScanHistoryEntry("s", 1, net.subnetCidr!!, gatewayIp = net.gatewayIp, devices = listOf(gw.copy(mac = mac)))
        assertTrue(IdentityMemory.sameNetwork(hidden, mac, scan))
        assertFalse(IdentityMemory.sameNetwork(hidden, "84:1B:77:00:00:02", scan))
        assertFalse(IdentityMemory.sameNetwork(hidden, null, scan))
        assertFalse(IdentityMemory.sameNetwork(net, mac, scan.copy(wifiSsid = "Other")))
        // Different gateway MACs never match even when SSIDs happen to be identical.
        assertFalse(IdentityMemory.sameNetwork(net, "84:1B:77:00:00:02", scan.copy(wifiSsid = "Example")))
    }

    @Test fun hiddenNameDoesNotReplaceAKnownOne() {
        val m = com.lanaudit.app.network.WifiNameMonitor
        m.accept(7, "\"Example\"", "84:1b:77:00:00:01")
        assertEquals("Example", m.current(7)?.ssid)
        m.accept(7, "<unknown ssid>", "02:00:00:00:00:00")
        assertEquals("Example", m.current(7)?.ssid)
        assertNull(m.current(8))
        m.accept(8, "<unknown ssid>", null)
        assertNull(m.current(8)?.ssid)
        assertNull(m.current(7))
        assertFalse(m.reading.value.toString().contains("Example"))
    }

    @Test fun redactedSummaryHidesIdentifiers() {
        val secret = DeviceInfo(
            "a", "192.168.1.44", mac = "84:1B:77:00:00:01", hostname = "Sams-Laptop", customLabel = "Sam desk",
            ownerLabel = "Sam", locationRoom = "Attic", userNotes = "under bed",
            openPorts = listOf(PortFinding(80, "HTTP", httpTitle = "Sams NAS"))
        )
        val text = com.lanaudit.app.data.ExportFormatter.toRedactedSummary(
            com.lanaudit.app.export.RedactionEngine.buildRedactedModel(
                net.copy(wifiSsid = "SamsWifi"),
                listOf(gw.copy(mac = "84:1B:77:00:00:02"), secret)
            )
        )
        for (leak in listOf("192.168", "84:1B", "Sam", "Attic", "under bed")) assertFalse(leak, text.contains(leak, true))
        assertTrue(text.contains("Devices: 2"))
    }

    @Test fun missingDeviceIsShownWithoutHardwareAddresses() {
        val printer = DeviceInfo("p", "192.168.1.30", hostname = "Study-Printer")
        val scan = ScanHistoryEntry("s", 1000, net.subnetCidr!!, wifiSsid = net.wifiSsid, gatewayIp = net.gatewayIp, devices = listOf(gw, printer))
        fun look(vararg now: DeviceInfo, on: NetworkContextInfo = net) = InventoryNames.previous(listOf(gw, *now), listOf(scan), on)
        val gone = look().single()
        assertEquals("Study-Printer", gone.name)
        assertEquals(1000L, gone.lastSeen)
        assertFalse(gone.ambiguous)
        // Still there, moved to another IP, or back without a name: not missing.
        assertTrue(look(printer).isEmpty())
        assertTrue(look(printer.copy(ip = "192.168.1.31")).isEmpty())
        assertTrue(look(printer.copy(hostname = null)).isEmpty())
        // A different name at the same IP cannot be confirmed either way.
        assertTrue(look(printer.copy(hostname = "Hall-Tablet")).single().ambiguous)
        // Never borrow history from another network.
        assertTrue(look(on = net.copy(wifiSsid = "Other")).isEmpty())
        assertTrue(look(on = net.copy(wifiSsid = null)).isEmpty())
    }
}
