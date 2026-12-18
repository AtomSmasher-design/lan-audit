package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.*
import com.lanaudit.app.monitoring.WifiJoinRecheckTimers
import com.lanaudit.app.network.DeviceClassifier
import com.lanaudit.app.network.MakerSearch
import com.lanaudit.app.network.MakerSearchQueue
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.PastAuditExportResolver
import com.lanaudit.app.ui.SecondaryScreen
import com.lanaudit.app.ui.resolveLastCompletedAuditEpochMs
import com.lanaudit.app.ui.runClockedWifiSession
import com.lanaudit.app.ui.stopJobsAndClearInMemory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Fixes4917Test {

    @After
    fun tearDown() {
        OuiDatabase.online = emptyMap()
    }

    // -------------------------------------------------------------------------
    // FIX 1: Shared MACs split by MAC+IP, persist across later single-IP audits,
    // keep saved details on last recorded IP, others Unknown, tap opens exact device
    // -------------------------------------------------------------------------
    @Test
    fun fix1_sharedMacsSplitByIpPersistAcrossLaterSingleAuditAndOpenTappedDevice() {
        val sharedMac = "AA:BB:CC:DD:EE:FF"
        val existingPrefs = mapOf(
            "mac:$sharedMac" to DeviceUserPrefs(
                customLabel = "Hallway Extender",
                trust = TrustClassification.TRUSTED,
                userNotes = "Main bridge",
                ipHistory = listOf("192.168.1.5", "192.168.1.10")
            )
        )

        val detected = IdentityMemory.detectSharedMacs(
            listOf("192.168.1.10" to sharedMac, "192.168.1.11" to sharedMac, "192.168.1.1" to "88:F8:72:00:00:01")
        )
        assertEquals(setOf(sharedMac), detected)

        val sharedSet = IdentityMemory.allSharedMacs(emptySet(), existingPrefs, detected)
        val migrated = IdentityMemory.migrateSharedMacPrefs(existingPrefs, sharedSet)
        assertNull("Unsplit key must be migrated away", migrated["mac:$sharedMac"])
        assertEquals("Hallway Extender", migrated["mac:$sharedMac@192.168.1.10"]?.customLabel)

        val id10 = DeviceClassifier.stableDeviceKey("192.168.1.10", sharedMac, sharedSet)
        val id11 = DeviceClassifier.stableDeviceKey("192.168.1.11", sharedMac, sharedSet)
        assertEquals("$sharedMac@192.168.1.10", id10)
        assertEquals("$sharedMac@192.168.1.11", id11)
        assertNotEquals(id10, id11)

        val dev10 = IdentityMemory.restoreEdits(DeviceInfo(id10, "192.168.1.10", sharedMac), migrated, sharedSet)
        val dev11 = IdentityMemory.restoreEdits(DeviceInfo(id11, "192.168.1.11", sharedMac), migrated, sharedSet)
        assertEquals("Hallway Extender", dev10.customLabel)
        assertEquals(TrustClassification.TRUSTED, dev10.trust)
        assertEquals("Main bridge", dev10.userNotes)
        assertEquals("", dev11.customLabel)
        assertEquals(TrustClassification.UNKNOWN, dev11.trust)
        assertEquals("", dev11.userNotes)

        // Later audit: ONLY .11 shows up, but sharedMac is remembered in store.sharedMacs -> stays split!
        val updatedPrefs = migrated + (IdentityMemory.key(dev11, sharedSet) to DeviceUserPrefs(
            customLabel = "Bedroom Console",
            trust = TrustClassification.GUEST,
            userNotes = "Behind bridge",
            ipHistory = listOf("192.168.1.11")
        ))
        val laterShared = IdentityMemory.allSharedMacs(storedShared = sharedSet, saved = updatedPrefs, currentShared = emptySet())
        val soloId11 = DeviceClassifier.stableDeviceKey("192.168.1.11", sharedMac, laterShared)
        assertEquals("$sharedMac@192.168.1.11", soloId11)
        val soloDev11 = IdentityMemory.restoreEdits(DeviceInfo(soloId11, "192.168.1.11", sharedMac), updatedPrefs, laterShared)
        assertEquals("Bedroom Console", soloDev11.customLabel)
        assertEquals(TrustClassification.GUEST, soloDev11.trust)
        assertEquals("Behind bridge", soloDev11.userNotes)

        // Tapping either device (even legacy duplicate IDs) opens THAT exact device.
        val legacyA = DeviceInfo(sharedMac, "192.168.1.10", sharedMac, customLabel = "First")
        val legacyB = DeviceInfo(sharedMac, "192.168.1.11", sharedMac, customLabel = "Second")
        val stateB = LanAuditUiState(
            devices = listOf(legacyA, legacyB),
            secondaryScreen = SecondaryScreen.DeviceDetail(legacyB.id, legacyB.ip)
        )
        assertEquals("192.168.1.11", stateB.selectedDevice?.ip)
        assertEquals("Second", stateB.selectedDevice?.customLabel)
    }

    // -------------------------------------------------------------------------
    // FIX 2: Every current device lands in exactly one baseline group,
    // old baselines still load, and BaselineComparisonScreen row keys are unique
    // -------------------------------------------------------------------------
    @Test
    fun fix2_baselineEveryCurrentDeviceInExactlyOneGroupOldBaselinesAndUniqueRowKeys() {
        val net = NetworkContextInfo(
            localIp = "192.168.1.20",
            subnetCidr = "192.168.1.0/24",
            gatewayIp = "192.168.1.1",
            wifiSsid = "Home",
            isWifiConnected = true
        )
        // Simulate an OLD pre-4.9.17 baseline with legacy duplicate IDs on a shared MAC + normal devices.
        val sharedMac = "AA:BB:CC:11:22:33"
        val oldBaseDevices = listOf(
            DeviceInfo(sharedMac, "192.168.1.10", sharedMac, trust = TrustClassification.TRUSTED),
            DeviceInfo(sharedMac, "192.168.1.11", sharedMac, openPorts = listOf(PortFinding(80, "HTTP"))),
            DeviceInfo("88:F8:72:00:00:01", "192.168.1.1", "88:F8:72:00:00:01", isGateway = true, trust = TrustClassification.TRUSTED),
            DeviceInfo("192.168.1.30", "192.168.1.30", mac = null, hostname = "study-pc")
        )
        val oldBaseline = BaselineComparisonEngine.createBaseline(net, oldBaseDevices, shizukuAvailable = true, locationPermissionGranted = true)
        // Verify old baseline JSON still deserialises cleanly.
        val json = Json { ignoreUnknownKeys = true }
        val roundTripped = json.decodeFromString<NetworkBaseline>(json.encodeToString(oldBaseline))
        assertEquals(4, roundTripped.devices.size)

        // Current audit: .10 unchanged, .11 changed ports, gateway unchanged, study-pc moved IP (to confirm), .99 brand new.
        val currentDevices = listOf(
            DeviceInfo("$sharedMac@192.168.1.10", "192.168.1.10", sharedMac, trust = TrustClassification.TRUSTED),
            DeviceInfo("$sharedMac@192.168.1.11", "192.168.1.11", sharedMac, openPorts = listOf(PortFinding(80, "HTTP"), PortFinding(22, "SSH"))),
            DeviceInfo("88:F8:72:00:00:01", "192.168.1.1", "88:F8:72:00:00:01", isGateway = true, trust = TrustClassification.TRUSTED),
            DeviceInfo("192.168.1.44", "192.168.1.44", mac = null, hostname = "study-pc"),
            DeviceInfo("$sharedMac@192.168.1.99", "192.168.1.99", sharedMac)
        )

        val comp = BaselineComparisonEngine.compare(
            profile = NetworkProfile("p1", "Home", 1L, 1L, roundTripped),
            currentNetwork = net,
            currentDevices = currentDevices,
            shizukuAvailable = true,
            locationPermissionGranted = true
        )!!

        val unchanged = comp.unchangedTrustedCount + comp.unchangedOtherCount
        val totalBucketed = unchanged + comp.deviceChanges.size + comp.newlyObserved.size + comp.ambiguousMatches.size
        assertEquals("Every current device must land in exactly one group", currentDevices.size, totalBucketed)
        assertEquals(2, unchanged) // gateway + .10
        assertEquals(1, comp.deviceChanges.size) // .11
        assertEquals(1, comp.ambiguousMatches.size) // study-pc moved IP with unknown maker
        assertEquals(1, comp.newlyObserved.size) // .99

        // Unique row keys check
        assertEquals(comp.deviceChanges.size, comp.deviceChanges.map { it.deviceKey }.distinct().size)
        assertEquals(comp.ambiguousMatches.size, comp.ambiguousMatches.map { it.candidateId }.distinct().size)

        val screenSrc = listOf(
            "src/main/java/com/lanaudit/app/ui/screens/BaselineComparisonScreen.kt",
            "app/src/main/java/com/lanaudit/app/ui/screens/BaselineComparisonScreen.kt"
        ).map(::File).first { it.exists() }.readText()
        assertTrue(screenSrc.contains("itemsIndexed"))
        assertTrue(screenSrc.contains("chg_\${idx}_\${ch.deviceKey}"))
    }

    // -------------------------------------------------------------------------
    // FIX 3: Same hostname, different IP and both makers unknown -> "to confirm"
    // -------------------------------------------------------------------------
    @Test
    fun fix3_sameHostnameDifferentIpBothMakersUnknownGoesToConfirm() {
        val net = NetworkContextInfo(subnetCidr = "192.168.1.0/24", gatewayIp = "192.168.1.1", isWifiConnected = true)
        val baseDev = DeviceInfo("b1", "192.168.1.20", mac = null, vendor = null, hostname = "living-room-tv")
        val currDev = DeviceInfo("c1", "192.168.1.55", mac = null, vendor = null, hostname = "living-room-tv")
        val profile = NetworkProfile("p", "Home", 1L, 1L, BaselineComparisonEngine.createBaseline(net, listOf(baseDev), false, true))

        val comp = BaselineComparisonEngine.compare(profile, net, listOf(currDev), false, true)!!
        assertEquals(1, comp.ambiguousMatches.size)
        assertEquals(0, comp.deviceChanges.size)
        assertEquals(0, comp.unchangedTrustedCount + comp.unchangedOtherCount)

        // Private / randomised MAC with unknown maker must also go to confirm
        val basePriv = DeviceInfo("b2", "192.168.1.21", mac = "2E:87:BA:00:00:01", vendor = "Private / Randomised MAC", hostname = "phone-a")
        val currPriv = DeviceInfo("c2", "192.168.1.56", mac = "2E:87:BA:00:00:02", vendor = "Private / Randomised MAC", hostname = "phone-a")
        val profilePriv = NetworkProfile("p2", "Home", 1L, 1L, BaselineComparisonEngine.createBaseline(net, listOf(basePriv), true, true))
        val compPriv = BaselineComparisonEngine.compare(profilePriv, net, listOf(currPriv), true, true)!!
        assertEquals(1, compPriv.ambiguousMatches.size)

        // Contrast: same KNOWN maker + same hostname across DHCP change still matches cleanly
        val baseSony = baseDev.copy(vendor = "Sony")
        val currSony = currDev.copy(vendor = "Sony")
        val profileSony = NetworkProfile("p3", "Home", 1L, 1L, BaselineComparisonEngine.createBaseline(net, listOf(baseSony), false, true))
        val compSony = BaselineComparisonEngine.compare(profileSony, net, listOf(currSony), false, true)!!
        assertEquals(0, compSony.ambiguousMatches.size)
        assertEquals(1, compSony.deviceChanges.size)
    }

    // -------------------------------------------------------------------------
    // FIX 4: Past audits export/share own network, score & devices; block baseline save
    // -------------------------------------------------------------------------
    @Test
    fun fix4_pastAuditExportsAndSharesUseOwnNetworkScoreDevicesAndBlockBaselineSave() {
        val liveNet = NetworkContextInfo(
            subnetCidr = "192.168.8.0/24",
            gatewayIp = "192.168.8.1",
            wifiSsid = "Home-Live-WiFi",
            isWifiConnected = true
        )
        val liveDev = DeviceInfo("live1", "192.168.8.10", hostname = "Home-Desktop")
        val liveAssess = SecurityAssessment(
            score = 94,
            coveragePercent = 88,
            insufficientData = false,
            categorySummaries = emptyList(),
            findings = emptyList(),
            recommendationCount = 0,
            manualVerificationPendingCount = 0,
            highSeverityCount = 0,
            assessedAtEpochMs = 2000L
        )

        val pastDev = DeviceInfo("past1", "10.0.0.42", hostname = "Hotel-TV")
        val pastEntry = ScanHistoryEntry(
            id = "hist_hotel",
            timestampEpochMs = 1000L,
            subnetCidr = "10.0.0.0/24",
            wifiSsid = "Hotel-Guest-WiFi",
            gatewayIp = "10.0.0.1",
            deviceCount = 1,
            securityScore = 61,
            coveragePercent = 55,
            wifiSecurityLabel = "Open (Unencrypted)",
            devices = listOf(pastDev)
        )

        val liveState = LanAuditUiState(
            network = liveNet,
            devices = listOf(liveDev),
            securityAssessment = liveAssess
        )

        // 4a. Sharing a past audit from History uses THAT audit's own network, score & devices
        val shareCtx = PastAuditExportResolver.resolve(liveState, explicitHistoryEntry = pastEntry)
        val summary = ExportFormatter.toSummaryReport(shareCtx.network, shareCtx.devices, shareCtx.assessment, shareCtx.generatedAtEpochMs)
        assertTrue(summary.contains("Hotel-Guest-WiFi"))
        assertTrue(summary.contains("10.0.0.0/24"))
        assertTrue(summary.contains("Security Score: 61/100 (Assessment Coverage: 55%)"))
        assertTrue(summary.contains("Hotel-TV"))
        assertFalse(summary.contains("Home-Live-WiFi"))
        assertFalse(summary.contains("192.168.8"))
        assertFalse(summary.contains("Home-Desktop"))
        assertFalse(summary.contains("94/100"))

        val redactedSummary = ExportFormatter.toRedactedSummary(
            com.lanaudit.app.export.RedactionEngine.buildRedactedModel(shareCtx.network, shareCtx.devices, shareCtx.assessment)
        )
        assertTrue(redactedSummary.contains("Security Score: 61/100 (Coverage: 55%)"))
        assertFalse(redactedSummary.contains("Hotel-Guest-WiFi"))
        assertFalse(redactedSummary.contains("10.0.0.42"))

        // 4b. When a past audit is loaded in UI state, exports resolve to that past audit and baseline saving is blocked
        val loadedState = liveState.copy(devices = pastEntry.devices, loadedHistoryEntry = pastEntry)
        assertTrue(loadedState.isViewingPastAudit)
        val exportCtx = PastAuditExportResolver.resolve(loadedState)
        assertEquals("Hotel-Guest-WiFi", exportCtx.network.wifiSsid)
        assertEquals(61, exportCtx.assessment?.score)
        assertEquals(listOf("10.0.0.42"), exportCtx.devices.map { it.ip })
        assertNull(exportCtx.comparison)

        val vmSrc = listOf(
            "src/main/java/com/lanaudit/app/ui/LanAuditViewModel.kt",
            "app/src/main/java/com/lanaudit/app/ui/LanAuditViewModel.kt"
        ).map(::File).first { it.exists() }.readText()
        assertTrue(vmSrc.contains("if (_uiState.value.isViewingPastAudit)"))
    }

    // -------------------------------------------------------------------------
    // FIX 5: Outage recheck: one timer per Wi-Fi connection; losing old must not cancel new
    // -------------------------------------------------------------------------
    @Test
    fun fix5_outageRecheckOneTimerPerWifiConnectionLosingOldDoesNotCancelNew() = runBlocking {
        val timers = WifiJoinRecheckTimers()
        val oldGate = CompletableDeferred<Unit>()
        val newGate = CompletableDeferred<Unit>()
        var newCompleted = false

        assertTrue(timers.scheduleIfAbsent(10L) {
            launch(Dispatchers.Default) { oldGate.await() }
        })
        // Second schedule for same handle is ignored (one timer per connection)
        assertFalse(timers.scheduleIfAbsent(10L) {
            launch(Dispatchers.Default) { delay(5_000L) }
        })

        assertTrue(timers.scheduleIfAbsent(20L) {
            launch(Dispatchers.Default) {
                newGate.await()
                newCompleted = true
            }
        })

        // Losing old connection 10L cancels ONLY 10L; new connection 20L stays active!
        timers.cancel(10L)
        assertFalse(timers.hasActiveTimer(10L))
        assertTrue("Losing old Wi-Fi connection must not cancel new connection's timer", timers.hasActiveTimer(20L))

        newGate.complete(Unit)
        // Wait briefly for 20L completion
        val deadline = System.currentTimeMillis() + 2_000L
        while (!newCompleted && System.currentTimeMillis() < deadline) delay(10L)
        assertTrue("New connection's timer must finish normally", newCompleted)
        timers.cancelAll()
    }

    // -------------------------------------------------------------------------
    // FIX 6: Timed Wi-Fi logging stops by the clock (30s == 30s)
    // -------------------------------------------------------------------------
    @Test
    fun fix6_timedWifiLoggingStopsByTheClock() = runBlocking {
        var virtualClock = 10_000L
        val remainingSeen = mutableListOf<Int>()

        runClockedWifiSession(
            durationSeconds = 30,
            sampleIntervalMs = 2_000L,
            clockMs = { virtualClock },
            sleep = { ms -> virtualClock += ms },
            onTick = { rem ->
                remainingSeen += rem
                // Simulate 250ms of Wi-Fi sampling I/O per tick
                virtualClock += 250L
            }
        )

        val elapsed = virtualClock - 10_000L
        assertEquals("30s timed session must stop at exactly 30,000ms by the clock", 30_000L, elapsed)
        assertEquals(30, remainingSeen.first())
        assertTrue("Expected ~14 samples in 30s (not 30 samples / 60s)", remainingSeen.size in 12..16)
        assertTrue(remainingSeen.zipWithNext().all { (a, b) -> a >= b })
    }

    // -------------------------------------------------------------------------
    // FIX 7: Last-audit time updates/clears after deleting latest, clearing history, or delete all
    // -------------------------------------------------------------------------
    @Test
    fun fix7_lastAuditTimeUpdatesAndClearsOnDeleteLatestClearHistoryAndDeleteAll() {
        val older = ScanHistoryEntry("old", 1_000L, "192.168.1.0/24")
        val latest = ScanHistoryEntry("new", 2_000L, "192.168.1.0/24")

        assertEquals(2_000L, resolveLastCompletedAuditEpochMs(listOf(latest, older)))
        // After deleting the latest audit (even if it was loaded), timestamp updates to remaining older audit
        assertEquals(1_000L, resolveLastCompletedAuditEpochMs(listOf(older), loadedHistoryEntry = latest))
        // After clearing history or deleting all data, timestamp clears to null
        assertNull(resolveLastCompletedAuditEpochMs(emptyList(), loadedHistoryEntry = latest))
        assertNull(resolveLastCompletedAuditEpochMs(emptyList(), loadedHistoryEntry = null))
    }

    // -------------------------------------------------------------------------
    // FIX 8: Delete all stops & awaits jobs, clears queue/memory, blocks late write-backs
    // -------------------------------------------------------------------------
    @Test
    fun fix8_deleteAllStopsAndAwaitsJobsClearsQueueAndBlocksLateWriteBacks() = runBlocking {
        // 8a. Verify jobs are cancelled AND awaited BEFORE clearing queue & in-memory cache
        var jobCleanedUpBeforeClear = false
        val started = CompletableDeferred<Unit>()
        val activeJob = launch(Dispatchers.Default) {
            try {
                started.complete(Unit)
                delay(60_000L)
            } finally {
                jobCleanedUpBeforeClear = true
            }
        }
        started.await()

        val queue = MakerSearchQueue()
        queue.enqueue(listOf("88:F8:72:00:00:01"), emptyMap(), now = 1_000L, missingOnly = false)
        OuiDatabase.online = mapOf("88F872" to OnlineMaker("Huawei", 1_000L))
        assertTrue(queue.hasPending())

        var clearedAfterJobDone = false
        stopJobsAndClearInMemory(listOf(activeJob)) {
            clearedAfterJobDone = jobCleanedUpBeforeClear && activeJob.isCompleted
            queue.clear()
            OuiDatabase.online = emptyMap()
        }
        assertTrue("Active job must finish cancelling before clearing memory", clearedAfterJobDone)
        assertFalse("Search queue must be empty after delete", queue.hasPending())
        assertTrue("In-memory online cache must be empty after delete", OuiDatabase.online.isEmpty())

        // 8b. Verify late repository writes from pre-delete epoch are rejected and nothing is written back
        val tempDir = Files.createTempDirectory("lanaudit_del_4917").toFile()
        try {
            val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())
            val fakeCrypto = object : StoreCryptoEngine {
                override fun isKeystoreAvailable() = true
                override fun encrypt(plaintext: ByteArray) =
                    EncryptedStoreCipher.CryptoWriteResult.Success(magic + plaintext)
                override fun decrypt(envelope: ByteArray) =
                    EncryptedStoreCipher.DecryptionOutcome.Success(envelope.copyOfRange(magic.size, envelope.size))
                override fun resetKey() = true
            }
            val repo = AuditRepository(tempDir, fakeCrypto)
            val preDeleteEpoch = repo.currentEpoch
            val now = System.currentTimeMillis()
            val seedRes = repo.addScanHistory(ScanHistoryEntry("s1", now, "192.168.1.0/24"))
            assertTrue(seedRes is PersistenceResult.Success)
            assertEquals(1, repo.loadStore().scanHistory.size)

            val delRes = repo.deleteAllApplicationData()
            assertTrue(delRes is PersistenceResult.Success)
            assertTrue(repo.currentEpoch > preDeleteEpoch)

            // Late write-backs from pre-delete scan / Wi-Fi log / latency / fault finder / maker search MUST all fail!
            assertTrue(repo.appendWifiSample(WifiSamplePoint(now + 1000L, -55), expectedEpoch = preDeleteEpoch) is PersistenceResult.Failure)
            assertTrue(
                repo.addLatencyResult(
                    GatewayLatencyResult(
                        gatewayIp = "192.168.1.1",
                        sentCount = 1,
                        receivedCount = 1,
                        minMs = 5.0,
                        avgMs = 5.0,
                        maxMs = 5.0,
                        jitterMs = 0.0,
                        packetLossPercent = 0.0,
                        measuredAtEpochMs = now + 1000L
                    ),
                    expectedEpoch = preDeleteEpoch
                ) is PersistenceResult.Failure
            )
            assertTrue(repo.updateStoreResult(expectedEpoch = preDeleteEpoch) {
                it.copy(manufacturerCache = mapOf("88F872" to OnlineMaker("LateWrite", now + 1000L)))
            } is PersistenceResult.Failure)

            val afterStore = repo.loadStore()
            assertTrue(afterStore.scanHistory.isEmpty())
            assertTrue(afterStore.wifiSamples.isEmpty())
            assertTrue(afterStore.latencyHistory.isEmpty())
            assertTrue(afterStore.manufacturerCache.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
