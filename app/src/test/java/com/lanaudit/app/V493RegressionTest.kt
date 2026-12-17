package com.lanaudit.app

import com.lanaudit.app.data.BackupRestoreEngine
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.diagnostics.*
import com.lanaudit.app.model.*
import com.lanaudit.app.security.BackupCategory
import com.lanaudit.app.security.CategoryExportStatus
import org.junit.Assert.*
import org.junit.Test

class V493RegressionTest {
    @Test fun directByDefaultDoesNotRequirePrivateDnsOrVpn() {
        val exp = PersistedAuditStore().vpnExpectation
        assertEquals(VpnOperatingProfileType.HOME_DIRECT, exp.profileType)
        val direct = net.copy(vpnActive = false, privateDnsMode = "Off", privateDnsHost = null)
        assertTrue(VpnPrivacyEngine.evaluate(direct, exp, null, emptyList()).matchesExpectations)
        assertFalse(VpnPrivacyEngine.evaluate(direct, exp.copy(expectDeviceVpn = true), null, emptyList()).matchesExpectations)
        assertFalse(VpnPrivacyEngine.evaluate(direct.copy(privateDnsMode = "Configured but inactive", privateDnsHost = "dns.example.org"), exp.copy(expectPrivateDns = true), null, emptyList()).matchesExpectations)
    }

    @Test fun routerProfileHasNoVendorSubnet() {
        val exp = VpnPrivacyEngine.defaultExpectationFor(VpnOperatingProfileType.MANGO_WIREGUARD)
        assertTrue(exp.expectedGatewaySubnetPrefix.isEmpty())
        assertTrue(VpnPrivacyEngine.evaluate(net.copy(vpnActive = false), exp, null, emptyList()).matchesExpectations)
    }

    private val net = NetworkContextInfo(
        localIp = "10.0.0.5", gatewayIp = "10.0.0.1", subnetCidr = "10.0.0.0/24", prefixLength = 24,
        wifiSsid = "TestNet", wifiBssid = "00:11:22:33:44:55", wifiSecurityLabel = "WPA3-SAE",
        privateDnsMode = "Strict", privateDnsHost = "dns.example.net",
        vpnActive = true, isValidated = true, isWifiConnected = true
    )
    private val router = VpnProfileExpectation(VpnOperatingProfileType.MANGO_WIREGUARD, expectPrivateDns = true)
    private fun readiness(n: NetworkContextInfo) = TravelReadinessEngine.evaluate(
        n, NetworkProfile("p1", "Home", 1L, 1L, baseline = NetworkBaseline(
            1L, ssid = net.wifiSsid, bssid = net.wifiBssid, gatewayIp = net.gatewayIp)),
        router, AppPrivacySettings(biometricLockEnabled = true, screenshotProtectionEnabled = true,
            masterBlockAllExternalChecks = true)
    ).verdict

    @Test fun aRouterPresetDoesNotProveTunnelCoverage() {
        assertEquals(TravelReadinessVerdict.READY, readiness(net))
        assertNotEquals(TravelReadinessVerdict.READY, readiness(net.copy(vpnActive = false)))
    }

    @Test fun unfamiliarAndDisconnectedNetworksCannotPass() {
        for (n in listOf(net.copy(wifiSsid = "Hotel"), net.copy(wifiBssid = null),
            net.copy(gatewayIp = "10.0.0.2"), net.copy(isWifiConnected = false))) {
            assertNotEquals(TravelReadinessVerdict.READY, readiness(n))
        }
    }

    @Test fun inactiveOrAutomaticDnsCannotPassStrictCheck() {
        for (mode in listOf("Configured but inactive", "Active (Opportunistic / Automatic)"))
            assertNotEquals(TravelReadinessVerdict.READY, readiness(net.copy(privateDnsMode = mode)))
    }

    @Test fun plannerRequiresConnectedMatchingSlash24() {
        assertTrue(SubnetIpamEngine.supportsPlan(net))
        assertFalse(SubnetIpamEngine.supportsPlan(net.copy(isWifiConnected = false)))
        assertFalse(SubnetIpamEngine.supportsPlan(net.copy(prefixLength = 23)))
        assertFalse(SubnetIpamEngine.supportsPlan(net.copy(localIp = "10.0.1.5")))
    }

    @Test fun pulseDoesNotInventPresenceOrConflateReusedAddresses() {
        val d = DeviceInfo(id = "phone", ip = "10.0.0.3", mac = "00:11:22:33:44:55")
        val empty = DevicePulseEngine.analyse(d, emptyList())
        assertEquals(0, empty.observedAudits)
        assertEquals(0, empty.eligibleAudits)
        val h = ScanHistoryEntry(id = "a", timestampEpochMs = 1L, subnetCidr = "10.0.0.0/24",
            devices = listOf(d.copy(mac = "00:11:22:33:44:66")))
        assertEquals(0, DevicePulseEngine.analyse(d, listOf(h)).observedAudits)
    }

    @Test fun radioFitUsesBandAndTwoEligibleMeasurements() {
        val ap = ProposedApNode("ap", "p", "f", "AP", 0f, 0.5f, -34f, "2.4 GHz")
        val far = HeatmapPoint("1", "p", "f", "Room", "Old", 1f, 0.5f, -61, -64, -58, 2412, 1, 10L)
        fun fit(x: Float) = RfCoverageSimulator.simulateFloor(listOf(ap), emptyList(),
            listOf(far, far.copy(id = "2", xNorm = x)), 10f).pathLossExponent
        assertEquals(2.4, fit(0.01f), 0.001)
        assertEquals(3.0, fit(1f), 0.001)
    }

    @Test fun populatedStandaloneCategoriesSurviveExport() {
        val empty = PersistedAuditStore()
        val cases = listOf(
            empty.copy(resilienceChecklistIds = setOf("x")) to BackupCategory.POWER_RESILIENCE_AND_PREFS,
            empty.copy(dashboardPrefs = DashboardPreferences(currencySymbol = "EUR")) to BackupCategory.POWER_RESILIENCE_AND_PREFS,
            empty.copy(vpnExpectation = router) to BackupCategory.OUTAGES_AND_MONITORING_DATA,
            empty.copy(broadbandAccount = BroadbandAccount(monthlyPriceGbp = 20.0)) to BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND,
            empty.copy(roamingEvents = listOf(WifiRoamingEvent("r", 1L, null, null, 1, 6, "TestNet"))) to BackupCategory.WIFI_SURVEYS_AND_HEATMAPS
        )
        for ((store, category) in cases) {
            val statuses = BackupRestoreEngine.filterStoreForExport(store, SelectiveBackupOptions()).second
            assertEquals(CategoryExportStatus.INCLUDED, statuses[category])
        }
        val (filtered, flags) = BackupRestoreEngine.filterStoreForExport(cases.first().first,
            SelectiveBackupOptions(includePowerAndPrefs = false))
        assertTrue(filtered.resilienceChecklistIds.isEmpty())
        assertEquals(CategoryExportStatus.EXCLUDED, flags[BackupCategory.POWER_RESILIENCE_AND_PREFS])
    }
}
