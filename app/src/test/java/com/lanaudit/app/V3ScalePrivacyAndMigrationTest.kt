package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.monitoring.NetworkMonitorService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.TimeZone

class V3ScalePrivacyAndMigrationTest {

    @Test
    fun largeInventory120DevicesComparesAndRedactsWithoutPseudonymCollisions() {
        val devices = (1..120).map { i ->
            val mac = "02:AA:BB:CC:%02X:%02X".format(i / 256, i % 256)
            DeviceInfo(
                id = mac,
                ip = "192.168.10.${(i % 250) + 1}",
                mac = mac,
                customLabel = "PrivateDevice-$i",
                ownerLabel = "OwnerSecret-$i",
                category = if (i == 1) DeviceCategory.ROUTER else DeviceCategory.IOT,
                isGateway = i == 1,
                trust = if (i <= 100) TrustClassification.TRUSTED else TrustClassification.UNKNOWN
            )
        }
        val net = NetworkContextInfo(
            localIp = "192.168.10.254",
            subnetCidr = "192.168.10.0/24",
            gatewayIp = "192.168.10.1",
            wifiSsid = "HOME-CANARY-120",
            isWifiConnected = true
        )
        val baseline = BaselineComparisonEngine.createBaseline(net, devices.take(110), true, true)
        val prof = NetworkProfile("p120", "Home120", 1000L, 1000L, baseline = baseline)
        val diff = BaselineComparisonEngine.compare(prof, net, devices, true, true)!!
        assertEquals(120, diff.totalObserved)
        assertEquals(10, diff.newlyObserved.size)
        assertEquals(100, diff.unchangedTrustedCount)

        val redacted = RedactionEngine.buildRedactedModel(net, devices, null, diff, null, emptyList())
        assertEquals(120, redacted.devices.size)
        val uniquePseudonyms = redacted.devices.map { it.devicePseudonym }.toSet()
        assertEquals("Every device in 120-host inventory must get a unique pseudonym", 120, uniquePseudonyms.size)

        val pdfBytes = PdfReportGenerator.generateStandardPdfBytesFromBlueprint(
            PdfReportGenerator.buildRedactedBlueprint(redacted, "3.0.0-personal")
        )
        val pdfText = String(pdfBytes, Charsets.ISO_8859_1)
        assertFalse(pdfText.contains("HOME-CANARY-120"))
        assertFalse(pdfText.contains("OwnerSecret-1"))
        assertFalse(pdfText.contains("PrivateDevice-120"))
    }

    @Test
    fun personalAssetSecretsAreStrictlyIsolatedFromNetworkAuditExports() {
        val asset = PersonalAsset(
            id = "a_sec",
            qrOpaqueId = "LA-ASSET-AABBCCDDEEFF0011",
            name = "Workstation Laptop",
            category = AssetCategory.LAPTOP,
            serialNumber = "CANARY-SERIAL-987654",
            retailer = "CANARY-RETAILER-LTD",
            purchasePriceGbp = 1299.99,
            notes = "CANARY-RECEIPT-NOTE"
        )
        val dev = DeviceInfo(id = "192.168.1.50", ip = "192.168.1.50", customLabel = "Laptop")
        val net = NetworkContextInfo(gatewayIp = "192.168.1.1", isWifiConnected = true)

        val csv = ExportFormatter.toCsv(listOf(dev))
        val json = ExportFormatter.toJsonExport(net, listOf(dev), null, null, null, emptyList(), redacted = false)
        listOf(asset.serialNumber, asset.retailer, asset.notes, "1299.99", asset.qrOpaqueId).forEach { secret ->
            assertFalse("Network CSV must never contain asset secret $secret", csv.contains(secret))
            assertFalse("Network JSON must never contain asset secret $secret", json.contains(secret))
        }
    }

    @Test
    fun v1AndV2StoresMigrateLosslesslyToSchemaV4WithAllV3Defaults() {
        val dir = Files.createTempDirectory("mig_v4").toFile()
        try {
            val repo = AuditRepository(dir)
            val v2Store = PersistedAuditStore(
                schemaVersion = 2,
                networkProfiles = listOf(
                    NetworkProfile(
                        id = "home",
                        name = "Home",
                        createdAtEpochMs = 1000L,
                        updatedAtEpochMs = 1000L,
                        baseline = NetworkBaseline(savedAtEpochMs = 1000L, gatewayIp = "192.168.1.1", gatewayMac = "AA:BB:CC:DD:EE:FF"),
                        manualRouterChecks = mapOf("unique_admin_pw" to true)
                    )
                ),
                activeProfileId = "home",
                routerManualVerifications = mapOf("wpa2_wpa3" to true)
            )
            val migrated = repo.migrateStoreSchemaIfNeeded(v2Store)
            assertEquals(com.lanaudit.app.data.BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION, migrated.schemaVersion)
            assertTrue(migrated.routerManualVerifications.isEmpty())
            assertEquals(1, migrated.routerVerifications.size)
            assertTrue(migrated.routerVerifications.first().migratedRequiresReview)
            assertEquals("£", migrated.dashboardPrefs.currencySymbol)
            assertTrue(migrated.personalAssets.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dstTransitionOutageDurationRemainsExactInEpochMillis() {
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
            // 2026-03-29 00:50 UTC -> 01:20 UTC crosses UK BST spring-forward (01:00 -> 02:00)
            val startUtc = 1_774_745_400_000L
            val endUtc = startUtc + 30L * 60_000L // Exact 30 minutes elapsed
            val span = MonitoringSessionSpan("dst", startUtc - 30L * 60_000L, endUtc + 30L * 60_000L)
            val ev = OutageEvent("o_dst", startUtc, endUtc, OutageCategory.POSSIBLE_UPSTREAM_INTERRUPTION)

            val summary = OutageAnalyticsEngine.summarise(listOf(ev), listOf(span), nowEpochMs = endUtc + 30L * 60_000L)
            assertEquals(90L * 60_000L, summary.totalMonitoredMs)
            assertEquals(30L * 60_000L, summary.totalObservedDowntimeMs)
            assertEquals(66.67, summary.reliabilityPercent!!, 0.02)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun quietHoursOvernightWrappingAndMalformedImportHandling() {
        val quiet = MonitoringSettings(quietHoursEnabled = true, quietStartHour = 22, quietEndHour = 7)
        assertTrue(NetworkMonitorService.isWithinQuietHours(quiet, 23))
        assertTrue(NetworkMonitorService.isWithinQuietHours(quiet, 0))
        assertTrue(NetworkMonitorService.isWithinQuietHours(quiet, 6))
        assertFalse(NetworkMonitorService.isWithinQuietHours(quiet, 7))
        assertFalse(NetworkMonitorService.isWithinQuietHours(quiet, 15))

        // Corrupted / public-IP / injection router paste must cleanly drop invalid entries
        val malformed = """
            not-an-ip 999.999.999.999 ZZ:ZZ:ZZ:ZZ:ZZ:ZZ
            8.8.8.8 AA:BB:CC:DD:EE:FF public-google
            =CMD|' /C calc'!A0 192.168.1.44 11:22:33:44:55:66
        """.trimIndent()
        val parsed = RouterClientListParser.parse(malformed)
        assertEquals(1, parsed.size)
        assertEquals("192.168.1.44", parsed.first().ip)
        // Formula injection neutralised on CSV export
        val csv = ExportFormatter.csvEscape("=CMD|' /C calc'!A0")
        assertTrue(csv.startsWith("'=") || csv.startsWith("\"'="))
    }
}
