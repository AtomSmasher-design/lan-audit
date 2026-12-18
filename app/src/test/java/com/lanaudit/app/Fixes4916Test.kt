package com.lanaudit.app

import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.monitoring.NetworkMonitorService
import com.lanaudit.app.monitoring.WifiDownBehindMobileTracker
import com.lanaudit.app.network.NetworkScannerEngine
import org.junit.Assert.*
import org.junit.Test

class Fixes4916Test {

    @Test
    fun joiningWifiFromMobileDataDoesNotLogFalseOutageWhileRealOutagesStillDo() {
        val tracker = WifiDownBehindMobileTracker(graceMs = 30_000L)
        val mobileOnline = NetworkContextInfo(
            isValidated = true,
            transportLabel = "Mobile Data",
            isWifiConnected = false
        )
        val wifiOnline = NetworkContextInfo(
            gatewayIp = "192.168.8.1",
            isValidated = true,
            transportLabel = "Wi-Fi",
            isWifiConnected = true
        )

        // 1. Join Wi-Fi from mobile data -> Wi-Fi is briefly unvalidated, must NOT log an outage.
        val join0 = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 42L, mobileOnline, elapsedMs = 1_000L)
        assertFalse("Joining Wi-Fi from mobile data must not log an outage", join0.isDownBehindMobile)
        assertEquals(42L, join0.scheduleRecheckForHandle)
        assertEquals(30_000L, join0.recheckDelayMs)

        // Repeat callback before 30s does NOT schedule a second re-check and still logs no outage.
        val join5s = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 42L, mobileOnline, elapsedMs = 6_000L)
        assertFalse(join5s.isDownBehindMobile)
        assertNull(join5s.scheduleRecheckForHandle)

        // Wi-Fi validates 3 seconds later -> no outage, connection remembered as validated.
        val validated = tracker.evaluate(NetworkMonitorService.WifiState.ONLINE, 42L, wifiOnline, elapsedMs = 9_000L)
        assertFalse(validated.isDownBehindMobile)

        // 2. Real outage on that SAME previously-validated Wi-Fi -> logged straight away (0s wait)!
        val realOutage = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 42L, mobileOnline, elapsedMs = 60_000L)
        assertTrue("Real outage on previously validated Wi-Fi must be logged straight away", realOutage.isDownBehindMobile)
        assertNull(realOutage.scheduleRecheckForHandle)

        // 3. Forget connection on onLost -> rejoining later gets a fresh join window (no immediate false outage).
        tracker.onWifiLost(42L)
        val rejoin = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 42L, mobileOnline, elapsedMs = 120_000L)
        assertFalse("Forgotten Wi-Fi handle must not immediately flag outage on rejoin", rejoin.isDownBehindMobile)
        assertEquals(42L, rejoin.scheduleRecheckForHandle)

        // 4. If newly joined Wi-Fi is STILL unvalidated after 30s, the re-check marks it down behind mobile data.
        val after30s = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 42L, mobileOnline, elapsedMs = 150_000L)
        assertTrue("Wi-Fi still unvalidated 30s after joining must be reported", after30s.isDownBehindMobile)
    }

    @Test
    fun networkChangedIgnoresNullSsidTransitionsButKeepsKnownSsidSubnetAndGatewayChecks() {
        val base = NetworkContextInfo(
            subnetCidr = "192.168.8.0/24",
            gatewayIp = "192.168.8.1",
            wifiSsid = "Home-WiFi"
        )
        val unnamed = base.copy(wifiSsid = null)

        // Null -> Name and Name -> Null are NOT network changes.
        assertFalse(NetworkScannerEngine.hasNetworkChanged(unnamed, base))
        assertFalse(NetworkScannerEngine.hasNetworkChanged(base, unnamed))
        assertFalse(NetworkScannerEngine.hasNetworkChanged(unnamed, unnamed))
        assertFalse(NetworkScannerEngine.hasNetworkChanged(base, base))

        // Both names known and different -> IS a network change.
        assertTrue(NetworkScannerEngine.hasNetworkChanged(base, base.copy(wifiSsid = "Cafe-WiFi")))

        // Subnet and gateway checks remain enforced regardless of SSID.
        assertTrue(NetworkScannerEngine.hasNetworkChanged(unnamed, unnamed.copy(subnetCidr = "10.0.0.0/24")))
        assertTrue(NetworkScannerEngine.hasNetworkChanged(unnamed, unnamed.copy(gatewayIp = "192.168.8.254")))
        assertTrue(NetworkScannerEngine.hasNetworkChanged(base, base.copy(gatewayIp = null)))
    }
}
