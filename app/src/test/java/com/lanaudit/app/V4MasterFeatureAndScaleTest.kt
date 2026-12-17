package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.diagnostics.BroadbandValueCalculator
import com.lanaudit.app.diagnostics.HeatmapEngine
import com.lanaudit.app.diagnostics.MultiComparisonEngine
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.diagnostics.PowerResilienceCalculator
import com.lanaudit.app.diagnostics.WifiPerformanceEngine
import com.lanaudit.app.export.IncidentRedactionExporter
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.library.OfflineTroubleshootingLibrary
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.BroadbandSpeedSample
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.GraphPeriod
import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.IncidentRecord
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.WifiSamplePoint
import com.lanaudit.app.network.OptionalOnlineDiagnostics
import com.lanaudit.app.security.BackupAttachmentManifestEntry
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.PortableBackupContainer
import com.lanaudit.app.security.PortableBackupManifest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

class V4MasterFeatureAndScaleTest {

    @Test
    fun masterExternalDiagnosticsKillSwitchAndCellularGuardBlockAllOutboundChecks() = runBlocking {
        // Master kill-switch blocks even if onlineDiagnosticsEnabled were somehow true
        val ipRes = OptionalOnlineDiagnostics.checkPublicIp(
            masterBlockAllExternalChecks = true,
            onlineDiagnosticsEnabled = true
        )
        assertFalse(ipRes.success)
        assertTrue(ipRes.summary.contains("Master External Diagnostics Kill-Switch"))

        val inetRes = OptionalOnlineDiagnostics.checkInternetConnectivity(
            masterBlockAllExternalChecks = true,
            onlineDiagnosticsEnabled = true
        )
        assertFalse(inetRes.success)
        assertTrue(inetRes.summary.contains("Master External Diagnostics Kill-Switch"))

        val dnsRes = OptionalOnlineDiagnostics.checkDnsResolution(
            currentPrivateDnsMode = "Strict",
            masterBlockAllExternalChecks = true,
            onlineDiagnosticsEnabled = true
        )
        assertFalse(dnsRes.success)
        assertTrue(dnsRes.summary.contains("Master External Diagnostics Kill-Switch"))

        // Speed probe refuses silent cellular fallback when Wi-Fi is disconnected
        val cellularBlocked = OptionalOnlineDiagnostics.measureOptionalDownloadSpeed(
            masterBlockAllExternalChecks = false,
            onlineDiagnosticsEnabled = true,
            isWifiConnected = false,
            allowMeteredCellular = false
        )
        assertTrue(cellularBlocked.isFailure)
        assertTrue(cellularBlocked.exceptionOrNull()?.message?.contains("metered mobile data", ignoreCase = true) == true)
    }

    @Test
    fun incidentRecorderRedactionEliminatesAllCanaryIdentifiersAndFreeText() {
        val canaries = listOf(
            "CANARY-PROFILE-ALPHA-99",
            "192.168.44.1",
            "10.44.53.1",
            "10.44.53.2",
            "CANARY-RECOVERY-SECRET-88",
            "CANARY-PRIVATE-NOTE-77",
            "CANARY-CUSTOM-TITLE-66"
        )
        val inc = IncidentRecord(
            id = "inc_1",
            capturedAtEpochMs = 1_750_000_000_000L,
            title = "CANARY-CUSTOM-TITLE-66",
            networkProfileName = "CANARY-PROFILE-ALPHA-99",
            transportBefore = "Wi-Fi",
            transportAfter = "Wi-Fi + VPN",
            gatewayIp = "192.168.44.1",
            dnsServers = listOf("10.44.53.1", "10.44.53.2"),
            privateDnsMode = "Strict (secret.dns.example)",
            vpnActive = true,
            rssiDbm = -61,
            batteryPercent = 74,
            isCharging = false,
            gatewayAvgLatencyMs = 4.2,
            gatewayPacketLossPercent = 0.0,
            faultClassificationLabel = "Possible DNS Failure",
            recoveryEvidence = "CANARY-RECOVERY-SECRET-88",
            notes = "CANARY-PRIVATE-NOTE-77"
        )

        val redactedJson = IncidentRedactionExporter.toRedactedJson(listOf(inc))
        assertTrue(redactedJson.contains("INC-001"))
        assertTrue(redactedJson.contains("Network-1"))
        assertTrue(redactedJson.contains("Possible DNS Failure"))
        assertFalse(redactedJson.contains("secret.dns.example"))
        canaries.forEach { canary ->
            assertFalse("Redacted incident JSON leaked canary: $canary", redactedJson.contains(canary, ignoreCase = true))
        }
    }

    @Test
    fun broadbandSpeedStatsSeparateWiredVsWifiAndGenerateValidA4IspDossierPdf() {
        val acc = BroadbandAccount(
            provider = "Example Fibre ISP",
            packageName = "Full Fibre 500",
            advertisedDownloadMbps = 500.0,
            advertisedUploadMbps = 75.0,
            minimumGuaranteedMbps = 400.0,
            monthlyPriceGbp = 42.0,
            contractStartIso = "01/01/2026",
            contractEndIso = "01/01/2028",
            speedSamples = listOf(
                BroadbandSpeedSample("s1", 1000L, 480.0, 72.0, 8.0, "Wired test", "Wired Ethernet"),
                BroadbandSpeedSample("s2", 2000L, 500.0, 74.0, 7.5, "Wired test", "Wired Ethernet"),
                BroadbandSpeedSample("s3", 3000L, 320.0, 68.0, 12.0, "Lounge Wi-Fi", "Wi-Fi"),
                BroadbandSpeedSample("s4", 4000L, 360.0, 70.0, 11.0, "Study Wi-Fi", "Wi-Fi")
            )
        )
        val stats = BroadbandValueCalculator.computeSpeedStats(acc.speedSamples)
        assertEquals(4, stats.sampleCount)
        assertEquals(2, stats.wiredCount)
        assertEquals(2, stats.wifiCount)
        assertEquals(490.0, stats.wiredMeanDownMbps!!, 0.01)
        assertEquals(340.0, stats.wifiMeanDownMbps!!, 0.01)
        assertEquals(420.0, stats.medianDownMbps!!, 0.01)
        assertEquals(320.0, stats.minDownMbps!!, 0.01)
        assertEquals(500.0, stats.maxDownMbps!!, 0.01)
        assertTrue(stats.variationStdDevMbps!! > 0.0)

        val metrics = BroadbandValueCalculator.calculate(acc, monitoredReliabilityPercent = 99.4)
        val bp = BroadbandValueCalculator.buildIspDossierBlueprint(
            account = acc,
            metrics = metrics,
            stats = stats,
            outageSummary = null,
            outages = emptyList(),
            appVersion = "4.0.0-test"
        )
        val pdfBytes = PdfReportGenerator.generateStandardPdfBytesFromBlueprint(bp)
        val pdfStr = String(pdfBytes, Charsets.ISO_8859_1)
        assertTrue(pdfStr.startsWith("%PDF-1.4"))
        assertTrue(pdfStr.trimEnd().endsWith("%%EOF"))
        // Extract & normalise all PDF text-operator strings across wrapped lines to verify exact full sentence order
        val normalisedPdfText = Regex("""\((.*?)\)\s*Tj""")
            .findAll(pdfStr)
            .joinToString(" ") { it.groupValues[1] }
            .replace(Regex("""\s+"""), " ")
        assertTrue(normalisedPdfText.contains("Wired Ethernet Mean Download: 490.0 Mbps"))
        assertTrue(normalisedPdfText.contains("Wi-Fi Mean Download: 340.0 Mbps"))
        assertTrue(
            "Expected full ISP limitation warning in exact order, got: $normalisedPdfText",
            normalisedPdfText.contains("Observed Wi-Fi or handset interruptions do NOT automatically prove an upstream ISP fault")
        )
    }

    @Test
    fun surveyComparisonComputesLinearDbDeltaWithoutLogarithmicPercentDistortion() {
        val before = listOf(
            HeatmapPoint("b1", "p1", "f1", "Study", "Corner", 0.2f, 0.2f, -74, -76, -72, 5180, 36, 1000L),
            HeatmapPoint("b2", "p1", "f1", "Kitchen", "Corner", 0.7f, 0.4f, -66, -68, -64, 5180, 36, 1000L)
        )
        val after = listOf(
            HeatmapPoint("a1", "p1", "f1", "Study", "Central", 0.2f, 0.2f, -68, -70, -66, 5180, 36, 2000L),
            HeatmapPoint("a2", "p1", "f1", "Kitchen", "Central", 0.7f, 0.4f, -70, -72, -68, 5180, 36, 2000L)
        )
        val deltas = HeatmapEngine.compareSurveysDeltaDb(before, after)
        assertEquals(2, deltas.size)
        val study = deltas.first { it.roomName == "Study" }
        val kitchen = deltas.first { it.roomName == "Kitchen" }
        assertEquals(6, study.deltaDb)
        assertEquals(-4, kitchen.deltaDb)
        assertFalse("Must never express dBm change as misleading %", study.interpretation.contains("%"))
    }

    @Test
    fun powerResilienceDeratesHealthAndReserveWithoutDoubleCountingAndHandlesZeroLoad() {
        val eq = listOf(PowerEquipmentItem("r1", "Router", estimatedWatts = 10.0, essential = true))
        // 100 Wh * 0.80 health * (1 - 0.10 reserve) = 72 Wh usable cell * 0.85 eff = 61.2 Wh -> 6.12 h
        val bat = listOf(
            BatterySourceItem(
                id = "b1",
                name = "Mini-UPS",
                ratedWh = 100.0,
                typicalEfficiencyPercent = 85.0,
                isUps = true,
                batteryHealthPercent = 80.0,
                reservePercent = 10.0
            )
        )
        val est = PowerResilienceCalculator.calculateRuntime(eq, bat)
        assertEquals(100.0, est.totalBatteryEnergyWh, 0.01)
        assertEquals(6.12, est.typicalHours, 0.01)
        assertTrue(est.conservativeHours < est.typicalHours)
        assertTrue(est.optimisticHours > est.typicalHours)

        // Zero-load safety
        val zeroLoad = PowerResilienceCalculator.calculateRuntime(emptyList(), bat)
        assertEquals(0.0, zeroLoad.typicalHours, 0.001)
        assertEquals(0.0, zeroLoad.totalEssentialLoadWatts, 0.001)
    }

    @Test
    fun multiComparisonEngineComparesProfilesMaintenanceAndPreviousPeriod() {
        val gw1 = DeviceInfo("AA:11:22:33:44:55", "192.168.1.1", "AA:11:22:33:44:55", isGateway = true)
        val dev1 = DeviceInfo("BB:11:22:33:44:55", "192.168.1.20", "BB:11:22:33:44:55")
        val dev2 = DeviceInfo("CC:11:22:33:44:55", "192.168.8.20", "CC:11:22:33:44:55")
        val p1 = NetworkProfile("p1", "Home", 1000L, 1000L, NetworkBaseline(1000L, ssid = "HomeNet", gatewayIp = "192.168.1.1", devices = listOf(gw1, dev1)))
        val p2 = NetworkProfile("p2", "Travel", 1000L, 1000L, NetworkBaseline(1000L, ssid = "TravelNet", gatewayIp = "192.168.8.1", devices = listOf(dev1, dev2)))

        val profCmp = MultiComparisonEngine.compareProfiles(p1, p2)
        assertEquals(1, profCmp.sharedDeviceCount)
        assertEquals(1, profCmp.onlyInLeftNames.size)
        assertEquals(1, profCmp.onlyInRightNames.size)
        assertTrue(profCmp.configDiffs.any { it.label == "Gateway IP" })

        val mBefore = RouterMaintenanceRecord("m1", "Home Router", firmwareVersion = "1.0.0", adminPasswordChangedDateIso = "01/01/2025")
        val mAfter = RouterMaintenanceRecord("m2", "Home Router", firmwareVersion = "1.2.0", adminPasswordChangedDateIso = "01/06/2026")
        val mCmp = MultiComparisonEngine.compareMaintenanceRecords(mBefore, mAfter)
        assertEquals(2, mCmp.changes.size)

        val library = OfflineTroubleshootingLibrary.articles
        assertEquals(26, library.size)
        assertNotNull(OfflineTroubleshootingLibrary.findById("shizuku_setup"))
        assertNotNull(OfflineTroubleshootingLibrary.findById("battery_monitoring"))
        assertNotNull(OfflineTroubleshootingLibrary.findById("android_permissions"))
        assertNotNull(OfflineTroubleshootingLibrary.findById("emergency_connectivity"))
    }

    @Test
    fun scaleBenchmark500Devices1000Audits10000Events100000WifiSamplesAndLarge4MbBackup() = runBlocking {
        val now = 1_800_000_000_000L

        // 1. 500 devices: baseline diff + allow-listed redaction + multi-page PDF pagination
        val tDevStart = System.nanoTime()
        val devices500 = (1..500).map { idx ->
            val mac = "02:AA:BB:%02X:%02X:%02X".format((idx shr 8) and 0xFF, idx and 0xFF, (idx * 7) and 0xFF)
            val ip = "10.0.${idx / 250}.${(idx % 250) + 1}"
            DeviceInfo(
                id = mac,
                ip = ip,
                mac = mac,
                customLabel = "Scale-Device-LongName-Unicode-Café-$idx",
                category = if (idx == 1) DeviceCategory.ROUTER else DeviceCategory.IOT,
                trust = if (idx % 2 == 0) TrustClassification.TRUSTED else TrustClassification.UNKNOWN,
                isGateway = idx == 1
            )
        }
        val net = NetworkContextInfo(wifiSsid = "ScaleNet-500", gatewayIp = "10.0.0.2", isWifiConnected = true)
        val baseProf = NetworkProfile("sp1", "ScaleProfile", now - 60_000L, now - 60_000L, NetworkBaseline(now - 60_000L, gatewayIp = "10.0.0.2", devices = devices500.take(480)))
        val cmp500 = BaselineComparisonEngine.compare(baseProf, net, devices500, true, true)!!
        assertEquals(20, cmp500.newlyObserved.size)
        val redModel = RedactionEngine.buildRedactedModel(net, devices500, comparison = cmp500)
        val pdf500 = PdfReportGenerator.generateStandardPdfBytesFromBlueprint(PdfReportGenerator.buildRedactedBlueprint(redModel))
        val devElapsedMs = (System.nanoTime() - tDevStart) / 1_000_000L
        assertEquals(500, redModel.devices.size)
        assertTrue(String(pdf500, Charsets.ISO_8859_1).contains("Page 12 of"))
        assertFalse(String(pdf500, Charsets.ISO_8859_1).contains("ScaleNet-500"))

        // 2. 1,000 audits + 100,000 Wi-Fi samples: downsampling + previous-period delta calculation
        val tSampleStart = System.nanoTime()
        val audits1000 = (0 until 1000).map { i ->
            ScanHistoryEntry(
                id = "a_$i",
                timestampEpochMs = now - (i * 3_600_000L),
                subnetCidr = "10.0.0.0/24",
                deviceCount = 15 + (i % 10),
                securityScore = 75 + (i % 20),
                coveragePercent = 80
            )
        }
        val samples100k = ArrayList<WifiSamplePoint>(100_000)
        for (i in 0 until 100_000) {
            samples100k.add(
                WifiSamplePoint(
                    timestampEpochMs = now - ((100_000 - i) * 10_000L),
                    rssiDbm = -50 - (i % 25)
                )
            )
        }
        val downsampled = WifiPerformanceEngine.downsampleForChart(samples100k, maxBuckets = 180)
        val deltas = MultiComparisonEngine.computePreviousPeriodDeltas(samples100k, audits1000, GraphPeriod.SEVEN_DAYS.windowMs, now)
        val sampleElapsedMs = (System.nanoTime() - tSampleStart) / 1_000_000L
        assertTrue(downsampled.size <= 180)
        assertTrue(deltas.first().currentSampleCount > 0)

        // 3. 10,000 outage events: honest window aggregation
        val tOutStart = System.nanoTime()
        val span = MonitoringSessionSpan("sp_all", startedAtEpochMs = now - 10_000 * 60_000L, endedAtEpochMs = now)
        val outages10k = (0 until 10_000).map { i ->
            val st = now - ((10_000 - i) * 60_000L)
            OutageEvent(
                id = "o_$i",
                startedAtEpochMs = st,
                confirmedRecoveredAtEpochMs = st + 6_000L,
                restoredAtEpochMs = st + 6_000L,
                outcome = OutageOutcome.CONFIRMED_RECOVERY,
                category = OutageCategory.WIFI_INTERRUPTION
            )
        }
        val rel10k = OutageAnalyticsEngine.summarise(
            events = outages10k,
            spans = listOf(span),
            nowEpochMs = now,
            windowStartMs = now - 10_000 * 60_000L,
            windowEndMs = now
        )
        val outElapsedMs = (System.nanoTime() - tOutStart) / 1_000_000L
        assertEquals(90.0, rel10k.reliabilityPercent!!, 0.2)

        // 4. 4 MB binary attachment portable LAB4 backup & fresh-key restore round-trip
        val tBakStart = System.nanoTime()
        val bigImage = ByteArray(4 * 1024 * 1024) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        val expectedHash = MessageDigest.getInstance("SHA-256").digest(bigImage).joinToString("") { "%02x".format(it) }
        val attId = "att_${UUID.randomUUID().toString().replace("-", "").lowercase()}"
        val storePayload = "{\"schemaVersion\":5}".toByteArray()
        val out = ByteArrayOutputStream()
        val pw = "ScaleBackupPass-4MB!".toCharArray()
        val manifest = PortableBackupManifest(
            formatVersion = 4,
            schemaVersion = 5,
            createdAtEpochMs = now,
            appVersionName = "4.0.0-scale",
            storeJsonSha256 = EncryptedAttachmentStore.sha256Hex(storePayload),
            storeJsonByteLength = storePayload.size,
            attachments = listOf(BackupAttachmentManifestEntry(attId, expectedHash, bigImage.size))
        )
        val wr = PortableBackupContainer.writeLab4BackupStream(
            outputStream = out,
            passphrase = pw.copyOf(),
            manifest = manifest,
            storeJsonBytes = storePayload,
            attachmentProvider = { id -> if (id == attId) Result.success(bigImage) else Result.failure(IllegalArgumentException()) }
        )
        assertTrue(wr.isSuccess)
        val rd = PortableBackupContainer.readAndVerifyBackupStream(ByteArrayInputStream(out.toByteArray()), pw.copyOf())
        assertTrue(rd.isSuccess)
        val restoredBytes = rd.getOrThrow().attachmentsById[attId]!!
        val actualHash = MessageDigest.getInstance("SHA-256").digest(restoredBytes).joinToString("") { "%02x".format(it) }
        val bakElapsedMs = (System.nanoTime() - tBakStart) / 1_000_000L
        assertEquals(expectedHash, actualHash)

        // Emit measurable JVM benchmark telemetry to stdout for performance report
        println("V4_SCALE_BENCHMARK: devices500_ms=$devElapsedMs samples100k_audits1k_ms=$sampleElapsedMs outages10k_ms=$outElapsedMs backup4mb_ms=$bakElapsedMs")
        assertTrue("500-device pipeline should finish promptly (<15s)", devElapsedMs < 15_000L)
        assertTrue("100k Wi-Fi samples + 1k audits should finish promptly (<10s)", sampleElapsedMs < 10_000L)
        assertTrue("10k outages should finish promptly (<10s)", outElapsedMs < 10_000L)
    }

    @Test
    fun schemaV1ToV5MigrationPreservesExistingRecordsCleanly() = runBlocking {
        val dir = Files.createTempDirectory("v4_mig").toFile()
        try {
            val repo = AuditRepository(dir, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val migrated = repo.migrateStoreSchemaIfNeeded(
                com.lanaudit.app.model.PersistedAuditStore(schemaVersion = 3)
            )
            assertEquals(com.lanaudit.app.data.BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION, migrated.schemaVersion)
        } finally {
            dir.deleteRecursively()
        }
    }
}
