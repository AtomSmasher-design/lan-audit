package com.lanaudit.app

import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.PseudonymRegistry
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.RtspProbeResult
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.SsdpInfo
import com.lanaudit.app.model.TrustClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionDefect003Test {

    @Test
    fun zeroCanaryIdentifiersSurviveInActualRedactedCsvJsonAndPdfOutputs() {
        // Unique synthetic canary strings seeded into EVERY sensitive current & historical field
        val canaries = listOf(
            "CANARY_SSID_HOME_991",
            "CANARY_SSID_OLD_882",
            "AA:BB:CC:11:22:99",
            "DD:EE:FF:44:55:88",
            "192.168.77.1",
            "192.168.77.42",
            "192.168.77.99",
            "192.168.77.200",
            "2C:AA:8E:77:88:99",
            "50:C7:BF:66:55:44",
            "10.88.99.53",
            "10.88.99.54",
            "canary-priv-dns.example.org",
            "CANARY_PROFILE_ALPHA_HOME",
            "canary-cam-host.local",
            "CANARY_NETBIOS_BOX",
            "CANARY_MDNS_PORCH",
            "CANARY_UPNP_FRIENDLY",
            "CANARY_UPNP_MODEL_XYZ",
            "CANARY_HTTP_TITLE_SECRET",
            "CANARY_BANNER_VER_9",
            "CANARY_RTSP_SERVER_ID",
            "CANARY_CUSTOM_ALIAS",
            "CANARY_OWNER_ALPHA",
            "CANARY_ROOM_HALLWAY",
            "CANARY_USER_NOTE_SERIAL",
            "CANARY_SURVEY_TITLE",
            "CANARY_SURVEY_ROOM_ATTIC"
        )

        val baseNet = NetworkContextInfo(
            localIp = "192.168.77.99",
            subnetCidr = "192.168.77.0/24",
            gatewayIp = "192.168.77.1",
            wifiSsid = "CANARY_SSID_OLD_882",
            wifiBssid = "DD:EE:FF:44:55:88",
            wifiSecurityLabel = "WPA3-Personal (SAE)",
            dnsServers = listOf("10.88.99.53"),
            privateDnsMode = "Strict (Private DNS Hostname)",
            privateDnsHost = "canary-priv-dns.example.org",
            isWifiConnected = true
        )

        val currentNet = baseNet.copy(
            wifiSsid = "CANARY_SSID_HOME_991",
            wifiBssid = "AA:BB:CC:11:22:99",
            dnsServers = listOf("10.88.99.54")
        )

        val gw = DeviceInfo(
            id = "50:C7:BF:66:55:44",
            ip = "192.168.77.1",
            mac = "50:C7:BF:66:55:44",
            vendor = "TP-Link",
            isGateway = true,
            category = DeviceCategory.ROUTER,
            openPorts = listOf(PortFinding(80, "HTTP", banner = "CANARY_BANNER_VER_9", httpTitle = "CANARY_HTTP_TITLE_SECRET"))
        )

        val cam = DeviceInfo(
            id = "2C:AA:8E:77:88:99",
            ip = "192.168.77.42",
            mac = "2C:AA:8E:77:88:99",
            vendor = "Generic Cam Vendor",
            hostname = "canary-cam-host.local",
            netBiosName = "CANARY_NETBIOS_BOX",
            mdnsNames = listOf("CANARY_MDNS_PORCH"),
            ssdpInfo = SsdpInfo(
                friendlyName = "CANARY_UPNP_FRIENDLY",
                modelName = "CANARY_UPNP_MODEL_XYZ",
                locationUrl = "http://192.168.77.42:1900/desc.xml"
            ),
            openPorts = listOf(PortFinding(554, "RTSP", banner = "CANARY_RTSP_SERVER_ID")),
            rtspProbe = RtspProbeResult(554, RtspCheckStatus.OPEN_NO_AUTH, serverHeader = "CANARY_RTSP_SERVER_ID", summary = "Open on 192.168.77.42"),
            category = DeviceCategory.CAMERA,
            trust = TrustClassification.UNKNOWN,
            customLabel = "CANARY_CUSTOM_ALIAS",
            ownerLabel = "CANARY_OWNER_ALPHA",
            locationRoom = "CANARY_ROOM_HALLWAY",
            userNotes = "CANARY_USER_NOTE_SERIAL",
            ipHistory = listOf("192.168.77.200", "192.168.77.42")
        )

        val baseline = BaselineComparisonEngine.createBaseline(baseNet, listOf(gw), true, true, 1000L)
        val profile = NetworkProfile("p1", "CANARY_PROFILE_ALPHA_HOME", 1000L, 1000L, baseline)
        val comparison = BaselineComparisonEngine.compare(profile, currentNet, listOf(gw, cam), true, true)
        val assessment = SecurityScoringEngine.evaluate(currentNet, listOf(gw, cam), emptySet(), true, comparison)
        val surveys = listOf(
            SignalSurveyEntry("s1", "CANARY_SURVEY_TITLE", "CANARY_SURVEY_ROOM_ATTIC", -52, -55, -50, 5180, 36, 400, "CANARY_SSID_HOME_991", 2000L)
        )

        val model = RedactionEngine.buildRedactedModel(currentNet, listOf(gw, cam), assessment, comparison, null, surveys)
        val csv = ExportFormatter.toRedactedCsvFromModel(model)
        val json = ExportFormatter.toJsonExport(currentNet, listOf(gw, cam), assessment, comparison, null, surveys, redacted = true)
        val pdfBytes = PdfReportGenerator.generateStandardPdfBytesFromBlueprint(PdfReportGenerator.buildRedactedBlueprint(model))
        val pdfText = String(pdfBytes, Charsets.ISO_8859_1)

        assertTrue("Actual PDF header missing", pdfText.startsWith("%PDF-1.4"))
        assertTrue("Actual PDF EOF missing", pdfText.trimEnd().endsWith("%%EOF"))

        for (canary in canaries) {
            assertFalse("Redacted CSV leaked canary: $canary", csv.contains(canary, ignoreCase = true))
            assertFalse("Redacted JSON leaked canary: $canary", json.contains(canary, ignoreCase = true))
            assertFalse("Redacted PDF leaked canary: $canary", pdfText.contains(canary, ignoreCase = true))
        }
    }

    @Test
    fun pseudonymRegistryProducesZeroCollisionsFor1000Devices() {
        val reg = PseudonymRegistry()
        val ipAliases = mutableSetOf<String>()
        val macAliases = mutableSetOf<String>()
        val devAliases = mutableSetOf<String>()

        for (i in 1..1000) {
            val ip = "10.0.${i / 256}.${i % 256}"
            val mac = "AA:BB:CC:%02X:%02X:%02X".format((i shr 16) and 0xFF, (i shr 8) and 0xFF, i and 0xFF)
            val d = DeviceInfo(id = mac, ip = ip, mac = mac)
            ipAliases.add(reg.pseudonymForIp(ip))
            macAliases.add(reg.pseudonymForMac(mac))
            devAliases.add(reg.pseudonymForDevice(d))
        }

        assertEquals(1000, ipAliases.size)
        assertEquals(1000, macAliases.size)
        assertEquals(1000, devAliases.size)
    }

    @Test
    fun neutralisesCsvFormulaInjection() {
        assertEquals("'=CMD|' /C calc'!A0", ExportFormatter.csvEscape("=CMD|' /C calc'!A0"))
        assertEquals("'+1+1", ExportFormatter.csvEscape("+1+1"))
        assertEquals("'-2+3", ExportFormatter.csvEscape("-2+3"))
        assertEquals("'@SUM(A1:A2)", ExportFormatter.csvEscape("@SUM(A1:A2)"))
    }
}
