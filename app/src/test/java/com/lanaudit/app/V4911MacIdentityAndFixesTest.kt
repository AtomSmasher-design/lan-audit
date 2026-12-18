package com.lanaudit.app

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.diagnostics.NetworkBriefingEngine
import com.lanaudit.app.diagnostics.SubnetIpamEngine
import com.lanaudit.app.model.AuditChecklistItem
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.shizuku.MacLookup
import com.lanaudit.app.ui.screens.WifiKind
import com.lanaudit.app.ui.screens.wifiKind
import com.lanaudit.app.ui.screens.wifiKindFromCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V4911MacIdentityAndFixesTest {

    @Test
    fun deviceIdentifiedStrictlyByMacIdIndependentOfSsidAndMigratesLegacyScopedKeys() {
        val wyze = DeviceInfo(
            id = "mac:7C:78:B2:00:00:02",
            ip = "192.168.8.100",
            mac = "7c:78:b2:00:00:02",
            identityScope = null, // e.g., Location off -> SSID hidden
            checklist = listOf(AuditChecklistItem("chk_2fa", "Enable 2FA", "Turn on 2FA", checked = false))
        )
        assertEquals("mac:7C:78:B2:00:00:02", IdentityMemory.key(wyze))

        // Legacy v4.9.10 key ("lan/<oldScope>/<mac>") must still restore cleanly!
        val legacyMap = mapOf(
            "lan/abcdef0123456789/7C:78:B2:00:00:02" to DeviceUserPrefs(
                customLabel = "Front Door Wyze",
                categoryOverride = DeviceCategory.CAMERA,
                checkedChecklistIds = setOf("chk_2fa")
            )
        )
        val restored = IdentityMemory.restoreEdits(wyze.copy(ip = "192.168.8.199"), legacyMap)
        assertEquals("Front Door Wyze", restored.customLabel)
        assertEquals(DeviceCategory.CAMERA, restored.category)
        assertTrue(restored.checklist.first { it.id == "chk_2fa" }.checked)
    }

    @Test
    fun networkScopeAndProfileMatchingWorkByGatewayMacWithoutSsid() {
        val scopeNoSsid = IdentityMemory.scope("88:F8:72:00:00:01", null, "192.168.8.0/24")
        val scopeWithSsid = IdentityMemory.scope("88:F8:72:00:00:01", "Example-WiFi", "192.168.8.0/24")
        assertNotNull(scopeNoSsid)
        assertEquals(scopeNoSsid, scopeWithSsid)

        val homeProfile = NetworkProfile(
            id = "p_home",
            name = "Home",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            baseline = NetworkBaseline(
                savedAtEpochMs = 1L,
                subnetCidr = "192.168.8.0/24",
                gatewayIp = "192.168.8.1",
                gatewayMac = "88:F8:72:00:00:01",
                ssid = "Example-WiFi"
            )
        )
        assertEquals(homeProfile, IdentityMemory.matchingProfile(scopeNoSsid, listOf(homeProfile), null))
        // Even if gateway MAC is unavailable (no Shizuku), active user-selected profile is preserved!
        assertEquals(homeProfile, IdentityMemory.matchingProfile(null, listOf(homeProfile), "p_home", "192.168.8.1", "192.168.8.0/24"))
    }

    @Test
    fun ouiDatabasePreservesCuratedCameraHintsEvenWhenIeeeLegalEntityNameDiffers() {
        // Wyze, Ring, Eufy (Anker), Blink (Immedia), Hikvision, Dahua
        val wyze = OuiDatabase.lookup("7C:78:B2:00:00:02")
        assertEquals("Wyze", wyze?.cameraBrandHint)
        val eufy = OuiDatabase.lookup("8C:85:80:11:22:33")
        assertEquals("Eufy", eufy?.cameraBrandHint)
        val blink = OuiDatabase.lookup("F4:B8:5E:11:22:33")
        assertEquals("Blink", blink?.cameraBrandHint)
        val lorex = OuiDatabase.lookup("00:40:7F:11:22:33")
        assertEquals("Lorex", lorex?.cameraBrandHint)
    }

    @Test
    fun subnetIpamRoundsNonZeroOccupancyUpToAtLeastOnePercent() {
        val net = NetworkContextInfo(localIp = "192.168.8.156", gatewayIp = "192.168.8.1", subnetCidr = "192.168.8.0/24", isWifiConnected = true)
        val report = SubnetIpamEngine.buildReport(net, emptyList(), emptyList(), emptyList())
        // Gateway + Handset = 2 occupied slots -> must NOT truncate to 0%
        assertTrue("Non-zero subnet usage must be >= 1%", report.utilisationPercent >= 1)
    }

    @Test
    fun briefingNeverSaysOfflineWhenWifiConnectedWithHiddenSsid() {
        val net = NetworkContextInfo(localIp = "192.168.8.156", gatewayIp = "192.168.8.1", subnetCidr = "192.168.8.0/24", wifiSsid = null, isWifiConnected = true)
        val brief = NetworkBriefingEngine.buildBriefing(
            NetworkBriefingEngine.Inputs(
                network = net,
                activeProfile = null,
                devices = emptyList(),
                comparison = null,
                securityAssessment = null,
                vpnEvaluation = null,
                outageSummary = null,
                personalAssets = emptyList(),
                routerMaintenance = emptyList(),
                lastBackupVerifiedEpochMs = null,
                persistenceBlocked = false,
                memoryOnlyMode = false,
                routerVerificationNeedsReview = false
            )
        )
        assertTrue(brief.subheadline.contains("Local Wi-Fi / LAN"))
    }

    @Test
    fun wifiJoinHandlesFastTransitionAndCapabilitiesWithoutDowngradingOwe() {
        // Fast Transition PSK (e.g. type 2 + FT_PSK type 11) should resolve to PSK
        assertEquals(WifiKind.PSK, wifiKind(setOf(2, 11)))
        // OWE + Open (0, 6) must STILL stay OTHER (no downgrade!)
        assertEquals(WifiKind.OTHER, wifiKind(setOf(0, 6)))
        // Capabilities parsing for Android 11–12
        assertEquals(WifiKind.PSK, wifiKindFromCapabilities("[WPA2-PSK-CCMP][ESS]"))
        assertEquals(WifiKind.SAE, wifiKindFromCapabilities("[WPA2-PSK+SAE-CCMP][RSN-SAE][ESS]"))
        assertEquals(WifiKind.OTHER, wifiKindFromCapabilities("[WPA2-EAP-CCMP][ESS]"))
        assertEquals(WifiKind.OTHER, wifiKindFromCapabilities("[OWE][ESS]"))
    }

    @Test
    fun macLookupGrammarAndGraphPeriodMonthLabelsAreClean() {
        val single = MacLookup.result("192.168.8.1 dev wlan0 lladdr 88:f8:72:00:00:01 REACHABLE", "192.168.8.1", false, "err")
        assertTrue(single.message.contains("1 IPv4 entry "))
        assertEquals("3mo", GraphPeriod.NINETY_DAYS.displayLabel)
        assertEquals("6mo", GraphPeriod.SIX_MONTHS.displayLabel)
        assertEquals("12mo", GraphPeriod.TWELVE_MONTHS.displayLabel)
    }
}
