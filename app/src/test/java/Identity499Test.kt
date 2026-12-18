package com.lanaudit.app
import com.lanaudit.app.model.*
import com.lanaudit.app.network.DeviceClassifier
import org.junit.Assert.*
import org.junit.Test

class Identity499Test {
    private val gw = DeviceInfo("r","192.168.0.1",mac="00:11:22:33:44:55",isGateway=true)
    private val net = "192.168.0.0/24"
    private val scope = IdentityMemory.scope(gw.mac,"Example",net)!!
    private val d = DeviceInfo("d","192.168.0.5",mac="02:11:22:33:44:66",identityScope=scope,firstSeenEpochMs=22)
    private val audit = ScanHistoryEntry("a",1,net,wifiSsid="Example",devices=listOf(gw,d.copy(hostname="Study.local")))
    private fun classify(name: String) = DeviceClassifier.classifyAndEnrich(d.copy(hostname=name))
    @Test fun deviceTypes() {
        mapOf("Living-room-TV" to DeviceCategory.SMART_TV, "ThinkPad" to DeviceCategory.LAPTOP,
            "PlayStation-5" to DeviceCategory.GAMES_CONSOLE,"LaserJet" to DeviceCategory.PRINTER,
            "Smart-Plug" to DeviceCategory.IOT, "FireTV-Stick" to DeviceCategory.MEDIA,
            "Ring-Doorbell" to DeviceCategory.CAMERA, "Office-Camera" to DeviceCategory.CAMERA,
            "HomePod" to DeviceCategory.SMART_SPEAKER, "iPhone" to DeviceCategory.SMARTPHONE).forEach { (n,c) ->
            assertEquals(n,c,classify(n).category)
        }
    }
    @Test fun serviceNames() {
        val found = DeviceClassifier.classifyAndEnrich(d.copy(mdnsNames=listOf("Study._ipp._tcp.local"),mdnsServices=listOf("_ipp._tcp")))
        assertEquals("Study",found.displayName)
        assertEquals(DeviceCategory.PRINTER,found.category)
        assertEquals(TrustClassification.UNKNOWN,found.trust)
        assertEquals("Reported",DeviceEvidence.confidence(found))
    }
    @Test fun avoidSubstringAndBrandTraps() {
        for (name in listOf("spring","String","Tapo","Switch","Blink","Rendering","Wyze","Axis","Brother")) {
            assertEquals(name,DeviceCategory.UNKNOWN,classify(name).category)
        }
        assertEquals(DeviceCategory.UNKNOWN,DeviceClassifier.classifyAndEnrich(d.copy(openPorts=listOf(PortFinding(554,"RTSP")))).category)
    }
    @Test fun changedIpSameDevice() {
        val later = d.copy(ip="192.168.0.29")
        assertEquals(IdentityMemory.key(d),IdentityMemory.key(later))
        val label = IdentityMemory.recall(later,IdentityMemory.names(scope,listOf(audit)))
        assertEquals("Study",label)
        assertEquals("Remembered",DeviceEvidence.confidence(later.copy(rememberedName=label)))
        assertEquals("Fresh",later.copy(rememberedName=label,hostname="Fresh").displayName)
    }
    @Test fun noIpOrDifferentMacReuse() {
        for (other in listOf(d.copy(mac = null), d.copy(mac = "02:11:22:33:44:88"))) {
            assertNotEquals(IdentityMemory.key(d), IdentityMemory.key(other))
            assertNull(IdentityMemory.recall(other, IdentityMemory.names(other.identityScope, listOf(audit))))
        }
        // Same MAC across different SSIDs MUST resolve to the same MAC ID key!
        assertEquals(IdentityMemory.key(d), IdentityMemory.key(d.copy(identityScope = IdentityMemory.scope(gw.mac, "Guest", net))))
        assertNotEquals(IdentityMemory.key(d.copy(mac = null)), IdentityMemory.key(d.copy(mac = null, firstSeenEpochMs = 44)))
    }
    @Test fun ambiguousHistory() {
        val conflict = audit.copy(devices = listOf(gw, d.copy(hostname = "Hall")))
        assertTrue(IdentityMemory.names(scope, listOf(audit, conflict)).isEmpty())
        assertNull(IdentityMemory.scope(null, "Example", net))
        // MAC-first scope succeeds even when SSID is null (Location off)
        assertEquals(scope, IdentityMemory.scope(gw.mac, null, net))
        assertNull(IdentityMemory.mac("02:00:00:00:00:00"))
    }
    @Test fun scoresStayOnOneNetwork() {
        val otherGw = gw.copy(mac = "00:11:22:33:44:99")
        val entries = listOf(audit.copy(devices = listOf(otherGw), securityScore = 10), audit.copy(securityScore = 88))
        assertEquals(88, IdentityMemory.previousScore(scope, entries))
        assertNull(IdentityMemory.previousScore(null, entries))
    }
    @Test fun exactBaselineSelection() {
        val baseline = NetworkBaseline(1, ssid = "Example", gatewayMac = gw.mac, subnetCidr = net)
        val home = NetworkProfile("a", "Home", 1, 1, baseline)
        val other = home.copy(id = "b", baseline = baseline.copy(gatewayMac = "00:11:22:33:44:99"))
        assertEquals(home, IdentityMemory.matchingProfile(scope, listOf(other, home), "b"))
        // A different physical router MAC must NOT match the current router's scope
        assertNull(IdentityMemory.matchingProfile(scope, listOf(other), "b"))
        assertNull(IdentityMemory.matchingProfile(scope, listOf(home, home.copy(id = "c")), null))
    }
    @Test fun manualChoiceWins() {
        val result = DeviceClassifier.classifyAndEnrich(d.copy(hostname="Camera"),DeviceUserPrefs(customLabel="Kitchen",categoryOverride=DeviceCategory.IOT))
        assertEquals(DeviceCategory.IOT,result.category)
        assertEquals("Kitchen",result.displayName)
    }
}
