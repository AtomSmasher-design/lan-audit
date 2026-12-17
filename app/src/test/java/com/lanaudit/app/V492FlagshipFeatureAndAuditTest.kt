package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BackupRestoreEngine
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.diagnostics.DevicePulseEngine
import com.lanaudit.app.diagnostics.InteractivePlaybookEngine
import com.lanaudit.app.diagnostics.IpSlotState
import com.lanaudit.app.diagnostics.NetworkBriefingEngine
import com.lanaudit.app.diagnostics.RfCoverageSimulator
import com.lanaudit.app.diagnostics.SubnetIpamEngine
import com.lanaudit.app.diagnostics.TravelReadinessEngine
import com.lanaudit.app.diagnostics.VpnPrivacyEvaluation
import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.BriefingPriority
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.IpAllocationNote
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.SubnetZone
import com.lanaudit.app.model.TravelReadinessVerdict
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.VirtualFloorWall
import com.lanaudit.app.model.VpnOperatingProfileType
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.model.WallMaterial
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files

class V492FlagshipFeatureAndAuditTest {

    @Test
    fun briefingEnginePrioritisesStorageDriftVpnAndWarrantyAlertsDeterministically() {
        val now = 1_780_000_000_000L // ~2026-05-29
        val net = NetworkContextInfo(localIp = "192.168.10.20", gatewayIp = "192.168.10.1", subnetCidr = "192.168.10.0/24", wifiSsid = "HomeLab", rssiDbm = -81, isWifiConnected = true)
        val profile = NetworkProfile("p1", "HomeLab", 1000L, 1000L, baseline = NetworkBaseline(1000L, "192.168.10.0/24", "192.168.10.1"))
        val newDev = DeviceInfo(id = "d_new", ip = "192.168.10.88", trust = TrustClassification.UNKNOWN)
        val comp = BaselineComparisonResult(
            profileId = "p1",
            profileName = "HomeLab",
            baselineSavedAtMs = 1000L,
            comparedAtMs = now,
            totalObserved = 1,
            unchangedTrustedCount = 0,
            unchangedOtherCount = 0,
            newlyObserved = listOf(newDev)
        )
        val vpnEval = VpnPrivacyEvaluation(
            operatingProfile = VpnOperatingProfileType.HOME_DEVICE_VPN,
            deviceVpnActive = false,
            routerVpnExplanation = "Handset VPN expected.",
            matchesExpectations = false,
            deviations = listOf("Expected handset VPN transport is inactive."),
            confirmations = emptyList(),
            interruptionCount24h = 0,
            currentSessionDurationMs = null
        )
        val briefing = NetworkBriefingEngine.buildBriefing(
            NetworkBriefingEngine.Inputs(
                network = net,
                activeProfile = profile,
                devices = listOf(newDev),
                comparison = comp,
                securityAssessment = null,
                vpnEvaluation = vpnEval,
                outageSummary = null,
                personalAssets = listOf(PersonalAsset("a1", "LA-ASSET-1111222233334444", "Core Switch", AssetCategory.ROUTER, warrantyExpiryIso = "2026-06-15")),
                routerMaintenance = emptyList(),
                lastBackupVerifiedEpochMs = null,
                persistenceBlocked = true,
                memoryOnlyMode = false,
                routerVerificationNeedsReview = true,
                nowEpochMs = now
            )
        )
        assertTrue(briefing.actionCount >= 3)
        assertEquals(BriefingPriority.ACTION_REQUIRED, briefing.items.first().priority)
        assertEquals(BriefingDestination.PRIVACY_CENTRE, briefing.items.first().destination)
        assertTrue(briefing.items.any { it.id == "brief_drift_new" })
        assertTrue(briefing.items.any { it.id == "brief_vpn_dev" })
        assertTrue(briefing.items.any { it.id == "brief_warranties" })
        assertTrue(briefing.items.any { it.id == "brief_weak_wifi" })
    }

    @Test
    fun subnetIpamMaps254HostsDetectsCollisionsAndProtectsCsvExportAndRedaction() {
        val net = NetworkContextInfo(localIp = "192.168.8.12", gatewayIp = "192.168.8.1", subnetCidr = "192.168.8.0/24", isWifiConnected = true)
        val gw = DeviceInfo(id = "gw", ip = "192.168.8.1", isGateway = true, mac = "AA:AA:AA:00:00:01")
        val cam = DeviceInfo(id = "cam", ip = "192.168.8.55", category = DeviceCategory.CAMERA, mac = "BB:BB:BB:00:00:55", customLabel = "=CMD|'/C calc'!A0")
        val oldCam = DeviceInfo(id = "cam_old", ip = "192.168.8.55", category = DeviceCategory.CAMERA, mac = "CC:CC:CC:00:00:55")
        val hist = listOf(ScanHistoryEntry("s1", 1000L, "192.168.8.0/24", devices = listOf(oldCam)))
        val allocs = listOf(IpAllocationNote("192.168.8.30", "NAS-Primary", SubnetZone.SERVERS_PRINTERS, "Static lease"))

        val report = SubnetIpamEngine.buildReport(net, listOf(gw, cam), hist, allocs)
        assertEquals(254, report.slots.size)
        assertEquals(IpSlotState.GATEWAY, report.slots[0].state)
        assertEquals(IpSlotState.THIS_HANDSET, report.slots[11].state)
        assertEquals(IpSlotState.RESERVED_OFFLINE, report.slots[29].state)
        assertEquals(IpSlotState.LIVE_IOT_CAMERA, report.slots[54].state)
        assertTrue(report.slots[54].hasCollisionWarning)
        assertEquals(1, report.collisionAlerts.size)

        val csv = SubnetIpamEngine.exportPlanCsv(report, redacted = false)
        assertTrue("Formula-injection prefix must be neutralised in IPAM CSV", csv.contains("'=CMD"))

        val redactedCsv = SubnetIpamEngine.exportPlanCsv(report, redacted = true)
        assertFalse("Redacted CSV must not leak private subnet IP", redactedCsv.contains("192.168.8."))
        assertFalse("Redacted CSV must not leak custom labels", redactedCsv.contains("NAS-Primary"))
        assertTrue(redactedCsv.contains("198.51.100."))
    }

    @Test
    fun rfCoverageSimulatorModelsWallAttenuationMultiApGainAndCalibratesHonestly() {
        val apLeft = ProposedApNode("ap1", "p1", "f1", "AP-Left", 0.15f, 0.5f, -34f, "5 GHz")
        val apRight = ProposedApNode("ap2", "p1", "f1", "AP-Right", 0.85f, 0.5f, -34f, "5 GHz")
        val concreteWall = VirtualFloorWall("w1", "p1", "f1", 0.5f, 0.05f, 0.5f, 0.95f, WallMaterial.REINFORCED_CONCRETE)
        val measured = listOf(
            HeatmapPoint("m1", "p1", "f1", "Lounge", "Old", 0.2f, 0.5f, -48, -50, -46, 5180, 36, 1000L),
            HeatmapPoint("m2", "p1", "f1", "Study", "Old", 0.85f, 0.5f, -82, -85, -79, 5180, 36, 1000L)
        )

        val singleApSim = RfCoverageSimulator.simulateFloor(listOf(apLeft), listOf(concreteWall), measured, floorWidthMetres = 12f)
        val dualApSim = RfCoverageSimulator.simulateFloor(listOf(apLeft, apRight), listOf(concreteWall), measured, floorWidthMetres = 12f)

        assertTrue(singleApSim.disclaimer.contains("MODELLED ESTIMATE", ignoreCase = true))
        val studySingle = singleApSim.roomComparisons.first { it.roomName == "Study" }
        val studyDual = dualApSim.roomComparisons.first { it.roomName == "Study" }
        assertEquals(1, studySingle.crossedWallsCount)
        assertEquals(0, studyDual.crossedWallsCount)
        assertTrue("Adding second AP across concrete wall must materially improve modelled Study RSSI", studyDual.simulatedDbm > studySingle.simulatedDbm + 15)
        assertEquals(1, singleApSim.measuredDeadZoneRooms)
        assertEquals(0, dualApSim.simulatedDeadZoneRooms)
    }

    @Test
    fun devicePulseAnalysesPresenceIpChurnMacRandomisationAndPortDrift() {
        val live = DeviceInfo(
            id = "dev_phone",
            ip = "192.168.1.120",
            mac = "02:AA:BB:CC:DD:01",
            openPorts = listOf(PortFinding(443, "HTTPS", isEncrypted = true)),
            lastSeenEpochMs = 3000L
        )
        val h1 = ScanHistoryEntry(
            id = "h1", timestampEpochMs = 1000L, subnetCidr = "192.168.1.0/24", networkProfileName = "Home",
            devices = listOf(
                DeviceInfo(id = "dev_phone", ip = "192.168.1.105", mac = "02:AA:BB:CC:DD:01", openPorts = listOf(PortFinding(80, "HTTP")))
            )
        )
        val h2 = ScanHistoryEntry(
            id = "h2", timestampEpochMs = 2000L, subnetCidr = "192.168.1.0/24", networkProfileName = "Home",
            devices = emptyList()
        )
        val h3 = ScanHistoryEntry(
            id = "h3", timestampEpochMs = 3000L, subnetCidr = "192.168.1.0/24", networkProfileName = "Home",
            devices = listOf(live)
        )
        val pulse = DevicePulseEngine.analyse(live, listOf(h3, h1, h2))
        assertEquals(2, pulse.observedAudits)
        assertEquals(3, pulse.eligibleAudits)
        assertEquals(66, pulse.presencePercent)
        assertEquals(1, pulse.ipChurnCount)
        assertTrue(pulse.macRandomisedOrRotating)
        val p80 = pulse.portDriftEvents.first { it.port == 80 }
        val p443 = pulse.portDriftEvents.first { it.port == 443 }
        assertFalse(p80.currentlyOpen)
        assertTrue(p443.currentlyOpen)
    }

    @Test
    fun playbooksAutoDetectLiveConditionsAndTravelReadinessScoresAccurately() {
        val hardenedNet = NetworkContextInfo(
            wifiSsid = "TestNet", wifiBssid = "00:11:22:33:44:55",
            localIp = "10.0.0.5",
            gatewayIp = "10.0.0.1",
            wifiSecurityLabel = "WPA3-SAE",
            privateDnsMode = "Strict",
            privateDnsHost = "dns.example.net",
            vpnActive = true,
            isValidated = true,
            isCaptivePortal = false,
            isWifiConnected = true
        )
        val hardenedPrivacy = AppPrivacySettings(
            biometricLockEnabled = true,
            screenshotProtectionEnabled = true,
            masterBlockAllExternalChecks = true
        )
        val travelGood = TravelReadinessEngine.evaluate(
            network = hardenedNet,
            activeProfile = NetworkProfile("p1", "Home", 1L, 1L, baseline = NetworkBaseline(1L, ssid = "TestNet", bssid = "00:11:22:33:44:55", gatewayIp = "10.0.0.1")),
            vpnExpectation = VpnProfileExpectation(VpnOperatingProfileType.HOME_DEVICE_VPN),
            privacySettings = hardenedPrivacy
        )
        assertEquals(TravelReadinessVerdict.READY, travelGood.verdict)
        assertEquals(100, travelGood.scorePercent)

        val riskyNet = NetworkContextInfo(
            wifiSecurityLabel = "Open",
            vpnActive = false,
            isCaptivePortal = true,
            isWifiConnected = true
        )
        val travelRisky = TravelReadinessEngine.evaluate(
            network = riskyNet,
            activeProfile = null,
            vpnExpectation = VpnProfileExpectation(VpnOperatingProfileType.HOME_DIRECT),
            privacySettings = AppPrivacySettings(biometricLockEnabled = false, screenshotProtectionEnabled = false)
        )
        assertEquals(TravelReadinessVerdict.HARDEN_FIRST, travelRisky.verdict)

        val playbooks = InteractivePlaybookEngine.evaluateAll(
            InteractivePlaybookEngine.LiveContext(
                network = hardenedNet,
                activeProfile = NetworkProfile("p1", "Home", 1L, 1L, baseline = NetworkBaseline(1L, "10.0.0.0/24", "10.0.0.1")),
                devices = emptyList(),
                privacySettings = hardenedPrivacy,
                lastBackupVerifiedEpochMs = System.currentTimeMillis(),
                outageEvents = emptyList(),
                routerMaintenance = emptyList(),
                powerEquipment = emptyList(),
                completedStepIds = setOf("pb_id_3")
            )
        )
        assertEquals(6, playbooks.size)
        val travelPb = playbooks.first { it.id == "pb_travel_wifi" }
        assertTrue(travelPb.steps.first { it.id == "pb_tw_2" }.autoDetected)
        assertTrue(travelPb.steps.first { it.id == "pb_tw_3" }.autoDetected)
        assertTrue(travelPb.steps.first { it.id == "pb_tw_4" }.autoDetected)
    }

    @Test
    fun schemaV5MigratesLosslesslyToV6AndPortableBackupPreservesV492Fields() = runBlocking {
        val dirA = Files.createTempDirectory("v492_mig_a").toFile()
        val dirB = Files.createTempDirectory("v492_mig_b").toFile()
        try {
            val repoA = AuditRepository(dirA, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val migrated = repoA.migrateStoreSchemaIfNeeded(PersistedAuditStore(schemaVersion = 5))
            assertEquals(BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION, migrated.schemaVersion)
            assertEquals(6, migrated.schemaVersion)

            assertTrue(repoA.saveIpAllocation(IpAllocationNote("192.168.1.25", "NAS-Lab", SubnetZone.SERVERS_PRINTERS)) is PersistenceResult.Success<*>)
            assertTrue(repoA.saveVirtualFloorWall(VirtualFloorWall("w1", "p1", "f1", 0.2f, 0.2f, 0.8f, 0.2f, WallMaterial.BRICK_MASONRY)) is PersistenceResult.Success<*>)
            assertTrue(repoA.saveProposedApNode(ProposedApNode("ap1", "p1", "f1", "AP-Hall", 0.5f, 0.5f)) is PersistenceResult.Success<*>)
            assertTrue(repoA.togglePlaybookStep("pb_rh_1") is PersistenceResult.Success<*>)

            val pw = "V492-Backup-Pass!".toCharArray()
            val out = ByteArrayOutputStream()
            repoA.streamPortableBackupTo(out, pw.copyOf()).getOrThrow()

            val repoB = AuditRepository(dirB, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val preview = repoB.previewPortableBackupStream(ByteArrayInputStream(out.toByteArray()), pw.copyOf()).getOrThrow()
            assertTrue(preview.isCompleteBackup)
            val commit = repoB.commitBoundBackupRestore(preview, RestoreMode.FULL_REPLACE)
            assertTrue(commit is PersistenceResult.Success<*>)
            val restored = (commit as PersistenceResult.Success).data
            assertEquals("NAS-Lab", restored.ipAllocations.single().label)
            assertEquals("w1", restored.virtualFloorWalls.single().id)
            assertEquals("AP-Hall", restored.proposedApNodes.single().label)
            assertTrue("pb_rh_1" in restored.playbookCompletedStepIds)
        } finally {
            dirA.deleteRecursively()
            dirB.deleteRecursively()
        }
    }

    @Test
    fun expandedAppSelfTestRunnerExecutes12Of12IsolatedChecksCleanly() = runBlocking {
        val tmp = Files.createTempDirectory("v492_selftest").toFile()
        try {
            val report = AppSelfTestRunner.runAll(tmp)
            assertEquals(12, report.results.size)
            assertTrue("All 12 isolated self-tests must pass: ${report.results.filterNot { it.passed }}", report.allPassed)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
