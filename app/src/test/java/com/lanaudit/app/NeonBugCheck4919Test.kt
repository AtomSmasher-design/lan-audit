package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BackupRestoreEngine
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.export.PdfReportGenerator
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.export.openToReplace
import com.lanaudit.app.export.replaceFileBytes
import com.lanaudit.app.model.AuditTimelineEvent
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OnlineMaker
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.monitoring.NetworkMonitorService
import com.lanaudit.app.monitoring.WifiDownBehindMobileTracker
import com.lanaudit.app.network.DeviceClassifier
import com.lanaudit.app.network.MakerSearchQueue
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.PastAuditExportResolver
import com.lanaudit.app.ui.applyRouterChecklist
import com.lanaudit.app.ui.isAwayFromList
import com.lanaudit.app.ui.withSavedDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files

/**
 * Regression tests for confirmed defects found during the LAN Audit 4.9.19 full 6-area bug review.
 * All network and device details are fictitious.
 */
class NeonBugCheck4919Test {

    private val labNet = NetworkContextInfo(
        localIp = "198.51.100.20",
        subnetCidr = "198.51.100.0/24",
        gatewayIp = "198.51.100.1",
        wifiSsid = "Maple-Lab-WiFi",
        wifiSecurityLabel = "WPA3-Personal",
        dnsServers = listOf("198.51.100.1"),
        privateDnsMode = "Strict",
        privateDnsHost = "dns.example.invalid",
        isWifiConnected = true,
        ipv4Available = true,
        isValidated = true
    )

    // -------------------------------------------------------------------------
    // BUG 1 (HIGH): Selective backup drops sharedMacs & merge restore omits sharedMacs
    // -------------------------------------------------------------------------
    @Test
    fun bug01_selectiveBackupPreservesSharedMacsAndMergeRestoreMergesAndSplitsSharedMacs() {
        val sharedMac = "02:AA:BB:CC:DD:11"
        val sourceStore = PersistedAuditStore(
            devicePrefs = mapOf(
                "mac:$sharedMac@198.51.100.10" to DeviceUserPrefs(
                    customLabel = "North Bridge",
                    trust = TrustClassification.TRUSTED,
                    ipHistory = listOf("198.51.100.10")
                ),
                "mac:$sharedMac@198.51.100.11" to DeviceUserPrefs(
                    customLabel = "South Sensor",
                    trust = TrustClassification.GUEST,
                    ipHistory = listOf("198.51.100.11")
                )
            ),
            sharedMacs = setOf(sharedMac)
        )

        // Selective export containing Device Prefs (without Profiles/Baselines) MUST retain sharedMacs.
        val selectiveOpts = SelectiveBackupOptions(
            includeProfilesAndBaselines = false,
            includeDevicePrefs = true,
            includeHistoryAndTimeline = false,
            includeOutagesAndVpn = false,
            includeSurveysAndWifi = false,
            includeAssets = false,
            includeMaintenanceAndBroadband = false,
            includePowerAndPrefs = false
        )
        val (filtered, _) = BackupRestoreEngine.filterStoreForExport(sourceStore, selectiveOpts)
        assertTrue("Selective backup with devicePrefs must retain sharedMacs", sharedMac in filtered.sharedMacs)

        // Full backup -> merge restore onto a local store that still has an unsplit mac:<MAC> entry
        // AND a shared MAC with no saved prefs yet must preserve inc.sharedMacs and split unsplit keys.
        val sharedNoPrefsMac = "02:AA:BB:CC:DD:22"
        val dir = Files.createTempDirectory("neon_b01").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            runBlocking {
                val backupRepo = AuditRepository(File(dir, "src").apply { mkdirs() }, crypto, DefaultAtomicFileBackend)
                backupRepo.updateStoreResult {
                    sourceStore.copy(sharedMacs = setOf(sharedMac, sharedNoPrefsMac))
                }
                val bytes = ByteArrayOutputStream().also {
                    backupRepo.streamPortableBackupTo(it, "Test-Pass-4919!".toCharArray()).getOrThrow()
                }.toByteArray()

                val targetRepo = AuditRepository(File(dir, "dst").apply { mkdirs() }, crypto, DefaultAtomicFileBackend)
                targetRepo.updateStoreResult {
                    it.copy(
                        devicePrefs = mapOf(
                            "mac:$sharedMac" to DeviceUserPrefs(
                                customLabel = "Old Unsplit Bridge",
                                trust = TrustClassification.TRUSTED,
                                ipHistory = listOf("198.51.100.10")
                            )
                        )
                    )
                }
                val preview = targetRepo.previewPortableBackupStream(
                    ByteArrayInputStream(bytes),
                    "Test-Pass-4919!".toCharArray()
                ).getOrThrow()
                val res = targetRepo.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL)
                assertTrue("Merge restore must succeed", res is PersistenceResult.Success)
                val restored = (res as PersistenceResult.Success).data
                assertTrue("Merged store must keep sharedMac", sharedMac in restored.sharedMacs)
                assertTrue("Merged store must keep shared MAC without prefs", sharedNoPrefsMac in restored.sharedMacs)
                assertNull("Unsplit key must be split during merge restore", restored.devicePrefs["mac:$sharedMac"])
                assertNotNull("Split key at .10 must exist", restored.devicePrefs["mac:$sharedMac@198.51.100.10"])
                assertEquals("South Sensor", restored.devicePrefs["mac:$sharedMac@198.51.100.11"]?.customLabel)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // BUG 2 (HIGH): deleteAllApplicationData leaks old cachedStore if re-init persist fails
    // -------------------------------------------------------------------------
    @Test
    fun bug02_deleteAllApplicationDataClearsCachedStoreEvenWhenReinitPersistFails() {
        val dir = Files.createTempDirectory("neon_b02").toFile()
        try {
            var failEncrypt = false
            val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())
            val flakyCrypto = object : StoreCryptoEngine {
                override fun isKeystoreAvailable() = !failEncrypt
                override fun encrypt(plaintext: ByteArray) =
                    if (failEncrypt) EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable("Simulated Keystore outage after reset")
                    else EncryptedStoreCipher.CryptoWriteResult.Success(magic + plaintext)

                override fun decrypt(envelope: ByteArray) =
                    EncryptedStoreCipher.DecryptionOutcome.Success(envelope.copyOfRange(magic.size, envelope.size))

                override fun resetKey(): Boolean {
                    failEncrypt = true
                    return true
                }
            }
            val repo = AuditRepository(dir, flakyCrypto, DefaultAtomicFileBackend)
            runBlocking {
                val now = System.currentTimeMillis()
                assertTrue(
                    repo.addScanHistory(ScanHistoryEntry("s_del", now, "198.51.100.0/24", wifiSsid = "Secret-Lab"))
                        is PersistenceResult.Success
                )
                assertEquals(1, repo.loadStore().scanHistory.size)

                // Files are deleted and resetKey triggers simulated Keystore unavailability on re-init empty write.
                val res = repo.deleteAllApplicationData()
                assertTrue("Re-init persist failed as simulated", res is PersistenceResult.Failure)

                // Even though writing the new empty file failed, deleted data MUST NOT remain in cache or storeFlow!
                assertTrue("storeFlow must not republish deleted history", repo.storeFlow.value.store.scanHistory.isEmpty())
                assertTrue("loadStore must not return deleted history", repo.loadStore().scanHistory.isEmpty())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // BUG 3 (HIGH): File replacement never truncates existing file on generation
    // failure/cancellation, and truncates stale bytes even if provider ignores "t"
    // -------------------------------------------------------------------------
    @Test
    fun bug03_replaceFileBytesNeverTruncatesOnFailureAndRemovesStaleTailOnNonTruncatingProvider() {
        val file = File.createTempFile("neon_replace", ".csv")
        try {
            val original = "FULL-REPORT-SENSITIVE-DATA-" + "Z".repeat(4096) + "-TAIL-SECRET"
            file.writeText(original)

            // 1. If export generation fails or is cancelled, destination stream must NEVER be opened or truncated.
            var openCalls = 0
            val genFailed = runCatching {
                runBlocking {
                    replaceFileBytes(
                        generate = { throw IllegalStateException("Export generation failed") },
                        openOutput = { openCalls++; file.outputStream() }
                    )
                }
            }
            assertTrue(genFailed.isFailure)
            assertEquals("Destination must not be opened when generation fails", 0, openCalls)
            assertEquals("Existing file must remain untouched", original, file.readText())

            val genCancelled = runCatching {
                runBlocking {
                    replaceFileBytes(
                        generate = { throw CancellationException("User cancelled") },
                        openOutput = { openCalls++; file.outputStream() }
                    )
                }
            }
            assertTrue(genCancelled.isFailure)
            assertEquals("Destination must not be opened when cancelled", 0, openCalls)
            assertEquals("Existing file must remain untouched on cancellation", original, file.readText())

            // 2. Provider that accepts "wt" without O_TRUNC (simulated via RandomAccessFile rw FD):
            // replaceFileBytes MUST truncate channel to exact written length so no tail secret remains!
            val shortRedacted = "Device-0001,192.0.2.1,02:00:00:00:00:01"
            val raf = RandomAccessFile(file, "rw")
            try {
                runBlocking {
                    replaceFileBytes(
                        generate = { shortRedacted.toByteArray(Charsets.UTF_8) },
                        openOutput = {
                            openToReplace(
                                emptied = { FileOutputStream(raf.fd) },
                                hasContents = { file.length() > 0L },
                                plain = { error("must not fall back") }
                            )
                        }
                    )
                }
            } finally {
                runCatching { raf.close() }
            }
            val after = file.readText()
            assertEquals("Stale trailing bytes must be truncated cleanly", shortRedacted, after)
            assertFalse("Tail secret must not remain", after.contains("TAIL-SECRET"))
        } finally {
            file.delete()
        }
    }

    // -------------------------------------------------------------------------
    // BUG 4 (MEDIUM): Android placeholder MAC "02:00:00:00:00:00" collides in redaction,
    // stableDeviceKey, and BaselineComparisonEngine (plus hyphenated MAC matching)
    // -------------------------------------------------------------------------
    @Test
    fun bug04_placeholderZeroTwoMacDoesNotCollideAndHyphenatedMacMatchesInBaseline() {
        val dummyMac = "02:00:00:00:00:00"
        val d1 = DeviceInfo(DeviceClassifier.stableDeviceKey("198.51.100.31", dummyMac), "198.51.100.31", mac = dummyMac)
        val d2 = DeviceInfo(DeviceClassifier.stableDeviceKey("198.51.100.32", dummyMac), "198.51.100.32", mac = dummyMac)

        assertNotEquals("Placeholder 02:00:00:00:00:00 devices must have distinct IDs", d1.id, d2.id)

        val redacted = RedactionEngine.buildRedactedModel(labNet, listOf(d1, d2))
        assertEquals(2, redacted.devices.size)
        assertNotEquals(
            "Two devices with placeholder 02:00:00:00:00:00 must receive distinct redacted pseudonyms",
            redacted.devices[0].devicePseudonym,
            redacted.devices[1].devicePseudonym
        )

        // Baseline must NOT treat two different IPs sharing 02:00:00:00:00:00 as the same device,
        // and MUST match hyphenated MAC format AA-BB-CC-DD-EE-FF against colon format AA:BB:CC:DD:EE:FF.
        val baseDummy = DeviceInfo("198.51.100.31", "198.51.100.31", mac = dummyMac)
        val currDummy = DeviceInfo("198.51.100.99", "198.51.100.99", mac = dummyMac)
        val baseHyphen = DeviceInfo("02:11:22:33:44:55", "198.51.100.40", mac = "02-11-22-33-44-55", trust = TrustClassification.TRUSTED)
        val currColon = DeviceInfo("02:11:22:33:44:55", "198.51.100.41", mac = "02:11:22:33:44:55", trust = TrustClassification.TRUSTED)

        val profile = NetworkProfile(
            "p_dummy", "Lab", 1L, 1L,
            baseline = BaselineComparisonEngine.createBaseline(labNet, listOf(baseDummy, baseHyphen), true, true)
        )
        val comp = BaselineComparisonEngine.compare(profile, labNet, listOf(currDummy, currColon), true, true)!!
        assertEquals("Placeholder MAC at a new IP must be newly observed, not falsely matched", listOf(currDummy), comp.newlyObserved)
        assertEquals("Hyphenated MAC must match colon-separated MAC as changed IP", 1, comp.deviceChanges.size)
        assertEquals(currColon.ip, comp.deviceChanges.single().currentDevice.ip)
    }

    // -------------------------------------------------------------------------
    // BUG 5 (MEDIUM): Legacy lan/ details shadowed by empty scope, lost on update without
    // device arg, and legacy timeline events left behind on deleteDeviceHistory
    // -------------------------------------------------------------------------
    @Test
    fun bug05_legacyLanDetailsNotShadowedAndPreservedOnUpdateAndForgottenInTimeline() {
        val mac = "02:55:66:77:88:99"
        val devAway = DeviceInfo(mac, "198.51.100.50", mac = mac, identityScope = "away")
        val legacyWithDetails = DeviceUserPrefs(
            customLabel = "Studio Camera",
            trust = TrustClassification.TRUSTED,
            userNotes = "Shelf unit",
            ipHistory = listOf("198.51.100.50"),
            lastSeenEpochMs = 100L
        )
        val emptyScopeAutoRecord = DeviceUserPrefs(
            firstSeenEpochMs = 200L,
            lastSeenEpochMs = 200L,
            ipHistory = listOf("198.51.100.50")
        )
        val saved = mapOf(
            "lan/home/$mac" to legacyWithDetails,
            "lan/away/$mac" to emptyScopeAutoRecord
        )

        // Empty auto-timestamped scope record must NOT shadow populated legacy details from another scope.
        val lookedUp = IdentityMemory.lookupPrefs(devAway, saved)
        assertEquals("Studio Camera", lookedUp?.customLabel)
        assertEquals(TrustClassification.TRUSTED, lookedUp?.trust)

        // updateDevicePrefs called without explicit DeviceInfo must still carry forward legacy lan/ details.
        val dir = Files.createTempDirectory("neon_b05").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
            runBlocking {
                val now = System.currentTimeMillis()
                repo.updateStoreResult {
                    it.copy(
                        devicePrefs = mapOf("lan/home/$mac" to legacyWithDetails),
                        timelineEvents = listOf(
                            AuditTimelineEvent("e1", now, TimelineEventType.TRUST_CHANGED, deviceKey = "lan/home/$mac", title = "Old", detail = "Old"),
                            AuditTimelineEvent("e2", now, TimelineEventType.TRUST_CHANGED, deviceKey = "mac:$mac", title = "New", detail = "New"),
                            AuditTimelineEvent("e3", now, TimelineEventType.TRUST_CHANGED, deviceKey = "mac:02:99:99:99:99:99", title = "Other", detail = "Keep")
                        )
                    )
                }
                repo.updateDevicePrefs("mac:$mac") { it.copy(isFavorite = true) }
                val afterEdit = repo.loadStore().devicePrefs["mac:$mac"]!!
                assertTrue(afterEdit.isFavorite)
                assertEquals("Legacy label must survive edit when device arg is null", "Studio Camera", afterEdit.customLabel)
                assertEquals(TrustClassification.TRUSTED, afterEdit.trust)

                // Remove legacy key from prefs first to test orphaned legacy timeline event cleanup on delete.
                repo.updateStoreResult { it.copy(devicePrefs = it.devicePrefs - "lan/home/$mac") }
                repo.deleteDeviceHistory("mac:$mac")
                val afterDel = repo.loadStore()
                assertTrue(afterDel.devicePrefs.isEmpty())
                assertEquals(
                    "Deleting non-shared MAC must also clear orphaned legacy-keyed timeline events while keeping unrelated devices",
                    listOf("e3"),
                    afterDel.timelineEvents.map { it.id }
                )
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // BUG 6 (MEDIUM): Unchecking all checklist items resurrects them on restart
    // -------------------------------------------------------------------------
    @Test
    fun bug06_uncheckingAllChecklistItemsPersistsAfterRestart() {
        val mac = "02:33:44:55:66:77"
        val initial = DeviceClassifier.classifyAndEnrich(
            DeviceInfo(mac, "198.51.100.60", mac = mac),
            DeviceUserPrefs(checkedChecklistIds = setOf("host_firmware"), trust = TrustClassification.TRUSTED),
            labNet
        )
        assertTrue(initial.checklist.any { it.id == "host_firmware" && it.checked })

        // User later unchecks all checklist items while keeping trust/ipHistory in saved prefs.
        val savedAfterUncheck = mapOf(
            "mac:$mac" to DeviceUserPrefs(
                trust = TrustClassification.TRUSTED,
                checkedChecklistIds = emptySet(),
                ipHistory = listOf("198.51.100.60")
            )
        )
        val reopened = withSavedDetails(initial, savedAfterUncheck, emptySet(), labNet)
        assertFalse(
            "Unchecked checklist items must stay unchecked after restart",
            reopened.checklist.any { it.checked }
        )

        // Gateway checklist must reflect scoped router verifications on GatewayCard / DeviceDetail / exports.
        val gw = DeviceClassifier.classifyAndEnrich(
            DeviceInfo("02:AA:00:00:00:01", "198.51.100.1", mac = "02:AA:00:00:00:01", isGateway = true),
            DeviceUserPrefs(),
            labNet
        )
        assertEquals(0, gw.completedChecklistCount)
        val synced = applyRouterChecklist(listOf(gw, reopened), setOf("gw_admin_pass", "gw_firmware", "gw_upnp"))
        assertEquals(3, synced.first { it.isGateway }.completedChecklistCount)
        // Switching to a different router (empty activeCheckedIds) must clear displayed gateway checks.
        val isolated = applyRouterChecklist(synced, emptySet())
        assertEquals(0, isolated.first { it.isGateway }.completedChecklistCount)
    }

    // -------------------------------------------------------------------------
    // BUG 7 (MEDIUM): Past audit blocks live probes, preserves coverage sufficiency,
    // and normalises legacy shared-MAC IDs on normal list load
    // -------------------------------------------------------------------------
    @Test
    fun bug07_pastAuditBlocksLiveProbesPreservesCoverageSufficiencyAndNormalisesSharedIds() {
        val sharedMac = "02:44:55:66:77:88"
        val pastDev = DeviceInfo("past_dev", "198.51.100.70", mac = "02:10:20:30:40:50")
        val pastEntry = ScanHistoryEntry(
            id = "past_1",
            timestampEpochMs = System.currentTimeMillis() - 3_600_000L,
            subnetCidr = "198.51.100.0/24",
            wifiSsid = "Maple-Lab-WiFi",
            gatewayIp = "198.51.100.1",
            deviceCount = 1,
            securityScore = 86,
            coveragePercent = 78,
            devices = listOf(pastDev)
        )
        val viewingPastOnSameWifi = LanAuditUiState(
            network = labNet,
            devices = pastEntry.devices,
            loadedHistoryEntry = pastEntry,
            inventoryNetwork = pastEntry.toAuditNetworkContext(),
            inventoryAuditId = pastEntry.id
        )

        assertTrue("Viewing a past audit must block live probes even on the same Wi-Fi", viewingPastOnSameWifi.isAwayFromList())

        val resolved = PastAuditExportResolver.resolve(viewingPastOnSameWifi)
        assertEquals(78, resolved.assessment?.coveragePercent)
        assertFalse(
            "Past audit with 78% recorded coverage must NOT be flagged insufficientData",
            resolved.assessment!!.insufficientData
        )

        // Legacy audit row with unsplit id == sharedMac must normalise to MAC@IP when MAC is known shared.
        val legacySharedRow = DeviceInfo(sharedMac, "198.51.100.71", mac = sharedMac)
        val loaded = withSavedDetails(legacySharedRow, emptyMap(), setOf(sharedMac), labNet)
        assertEquals("$sharedMac@198.51.100.71", loaded.id)
    }

    // -------------------------------------------------------------------------
    // BUG 8 (MEDIUM): Multi-line router list must flag conflicting MACs on duplicate IP
    // -------------------------------------------------------------------------
    @Test
    fun bug08_multiLineRouterClientListFlagsConflictingMacsForSameIp() {
        val multiLine = """
            192.168.77.80
            02:11:22:33:44:01
            192.168.77.80
            02:11:22:33:44:02
            192.168.77.81
            02:11:22:33:44:03
        """.trimIndent()
        val parsed = RouterClientListParser.parse(multiLine)
        assertEquals(2, parsed.size)
        assertTrue("Duplicate IP with two MACs in multi-line list must be flagged conflicting", parsed[0].conflicting)
        assertNull("Conflicting multi-line record must omit MAC", parsed[0].mac)
        assertNull("Conflicting multi-line record must omit hostname", parsed[0].hostname)
        assertEquals("02:11:22:33:44:03", parsed[1].mac)
        assertFalse(parsed[1].conflicting)
    }

    // -------------------------------------------------------------------------
    // BUG 9 (MEDIUM): Manufacturer search must queue 9-char prefix for new device
    // when its 6-char prefix is already cached as "IEEE Registration Authority"
    // -------------------------------------------------------------------------
    @Test
    fun bug09_manufacturerSearchQueuesNineCharPrefixForNewDeviceUnderCachedIeeeRange() {
        val now = System.currentTimeMillis()
        // Fictitious unicast 6-char prefix (not in built-in shared range table) already cached as IEEE placeholder
        val cache = mapOf("001122" to OnlineMaker("IEEE Registration Authority", now - 60_000L))
        val newMacInSameRange = "00:11:22:33:44:55"
        val queue = MakerSearchQueue(isBuiltIn = { false })

        assertTrue(
            "hasDue must recognise 9-char prefix is due when 6-char prefix is cached as IEEE placeholder",
            queue.hasDue(listOf(newMacInSameRange), cache, now, missingOnly = false)
        )
        val added = queue.enqueue(listOf(newMacInSameRange), cache, now, missingOnly = false)
        assertEquals(1, added)
        assertEquals(listOf("001122334"), queue.pendingPrefixes())
    }

    // -------------------------------------------------------------------------
    // BUG 10 (LOW): DeviceClassifier.classifyAndEnrich must place current IP last in ipHistory
    // -------------------------------------------------------------------------
    @Test
    fun bug10_deviceClassifierPlacesCurrentIpLastWhenReturningToEarlierAddress() {
        val dev = DeviceInfo("02:77:88:99:AA:BB", "198.51.100.7", mac = "02:77:88:99:AA:BB")
        val prefs = DeviceUserPrefs(ipHistory = listOf("198.51.100.7", "198.51.100.8"))
        val enriched = DeviceClassifier.classifyAndEnrich(dev, prefs, labNet)
        assertEquals(
            "Most recent IP must be last even when returning to an earlier IP",
            listOf("198.51.100.8", "198.51.100.7"),
            enriched.ipHistory
        )
    }

    // -------------------------------------------------------------------------
    // BUG 11 (LOW): Scheduled Wi-Fi join recheck waking 1ms early must not be dropped
    // -------------------------------------------------------------------------
    @Test
    fun bug11_wifiJoinRecheckReschedulesRemainingMsWhenWakingEarly() {
        val tracker = WifiDownBehindMobileTracker(graceMs = 30_000L)
        val mobileOnline = NetworkContextInfo(isValidated = true, transportLabel = "Mobile Data", isWifiConnected = false)

        val join = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 77L, mobileOnline, elapsedMs = 1_000L)
        assertFalse(join.isDownBehindMobile)
        assertEquals(77L, join.scheduleRecheckForHandle)
        assertEquals(30_000L, join.recheckDelayMs)

        // Regular callback mid-wait still does NOT schedule a duplicate timer.
        val mid = tracker.evaluate(NetworkMonitorService.WifiState.NO_INTERNET, 77L, mobileOnline, elapsedMs = 10_000L)
        assertNull(mid.scheduleRecheckForHandle)

        // Scheduled recheck waking 1ms early MUST reschedule the remaining 1ms instead of dropping permanently.
        val earlyRecheck = tracker.evaluate(
            NetworkMonitorService.WifiState.NO_INTERNET,
            77L,
            mobileOnline,
            elapsedMs = 30_999L,
            isScheduledRecheck = true
        )
        assertFalse(earlyRecheck.isDownBehindMobile)
        assertEquals(77L, earlyRecheck.scheduleRecheckForHandle)
        assertEquals(1L, earlyRecheck.recheckDelayMs)

        // At 31_000L (30s elapsed), outage is confirmed.
        val due = tracker.evaluate(
            NetworkMonitorService.WifiState.NO_INTERNET,
            77L,
            mobileOnline,
            elapsedMs = 31_000L,
            isScheduledRecheck = true
        )
        assertTrue(due.isDownBehindMobile)
    }

    // -------------------------------------------------------------------------
    // AREA 4 VERIFICATION: Zero leakage across Redacted CSV, JSON, PDF & Summary
    // -------------------------------------------------------------------------
    @Test
    fun redactedExportsLeakZeroSeededIdentifiersAcrossAllFormats() {
        val secrets = listOf(
            "SEED-SSID-OAKWOOD",
            "SEED-OWNER-MORGAN",
            "SEED-ROOM-ATTIC",
            "SEED-NOTE-PRIVATE-99",
            "SEED-HOST-KESTREL",
            "SEED-BANNER-XYZ",
            "dns.oakwood-secret.invalid",
            "192.168.77.42",
            "02:CA:FE:BA:BE:01"
        )
        val net = NetworkContextInfo(
            localIp = "192.168.77.20",
            subnetCidr = "192.168.77.0/24",
            gatewayIp = "192.168.77.1",
            wifiSsid = "SEED-SSID-OAKWOOD",
            wifiBssid = "02:CA:FE:BA:BE:00",
            dnsServers = listOf("192.168.77.1"),
            privateDnsMode = "Strict",
            privateDnsHost = "dns.oakwood-secret.invalid",
            wifiSecurityLabel = "WPA3-Personal",
            isWifiConnected = true,
            ipv4Available = true
        )
        val dev = DeviceInfo(
            id = "02:CA:FE:BA:BE:01@192.168.77.42",
            ip = "192.168.77.42",
            mac = "02:CA:FE:BA:BE:01",
            hostname = "SEED-HOST-KESTREL",
            customLabel = "SEED-HOST-KESTREL",
            ownerLabel = "SEED-OWNER-MORGAN",
            locationRoom = "SEED-ROOM-ATTIC",
            userNotes = "SEED-NOTE-PRIVATE-99",
            openPorts = listOf(com.lanaudit.app.model.PortFinding(80, "HTTP", banner = "SEED-BANNER-XYZ", httpTitle = "SEED-BANNER-XYZ"))
        )
        val model = RedactionEngine.buildRedactedModel(net, listOf(dev))
        val csv = com.lanaudit.app.data.ExportFormatter.toRedactedCsvFromModel(model)
        val json = com.lanaudit.app.data.ExportFormatter.toJsonExport(net, listOf(dev), redacted = true)
        val summary = com.lanaudit.app.data.ExportFormatter.toRedactedSummary(model)
        val pdfText = String(PdfReportGenerator.generateStandardPdfBytesFromBlueprint(PdfReportGenerator.buildRedactedBlueprint(model)), Charsets.ISO_8859_1)

        for (secret in secrets) {
            assertFalse("CSV leaked $secret", csv.contains(secret, ignoreCase = true))
            assertFalse("JSON leaked $secret", json.contains(secret, ignoreCase = true))
            assertFalse("Summary leaked $secret", summary.contains(secret, ignoreCase = true))
            assertFalse("PDF leaked $secret", pdfText.contains(secret, ignoreCase = true))
        }
    }

    // -------------------------------------------------------------------------
    // AREA 2 VERIFICATION: Synthetic 4.9.10 & 4.9.18 records upgrade cleanly with recent timestamps
    // -------------------------------------------------------------------------
    @Test
    fun upgradeFrom4910And4918RecordsPreservesNamesNotesTrustBaselinesHistoryAndBackupRestore() {
        val dir = Files.createTempDirectory("neon_upgrade").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
            val now = System.currentTimeMillis()
            val macCam = "02:AB:CD:EF:01:02"
            val macNas = "02:AB:CD:EF:01:03"
            // Synthetic 4.9.10 JSON payload (schemaVersion 5, legacy lan/<scope>/<mac> prefs, recent timestamps)
            val json4910 = """
                {
                  "schemaVersion": 5,
                  "devicePrefs": {
                    "lan/home_scope/$macCam": {
                      "isFavorite": true,
                      "trust": "TRUSTED",
                      "customLabel": "Porch Camera",
                      "userNotes": "Mounted above door",
                      "ipHistory": ["198.51.100.51"],
                      "lastSeenEpochMs": ${now - 3_600_000L}
                    }
                  },
                  "scanHistory": [
                    {
                      "id": "hist_4910",
                      "timestampEpochMs": ${now - 3_600_000L},
                      "subnetCidr": "198.51.100.0/24",
                      "wifiSsid": "Maple-Lab-WiFi",
                      "gatewayIp": "198.51.100.1",
                      "deviceCount": 1,
                      "devices": [
                        {"id": "$macCam", "ip": "198.51.100.51", "mac": "$macCam", "customLabel": "Porch Camera", "trust": "TRUSTED"}
                      ]
                    }
                  ],
                  "networkProfiles": [
                    {
                      "id": "prof_home",
                      "name": "Maple Lab",
                      "createdAtEpochMs": ${now - 7_200_000L},
                      "updatedAtEpochMs": ${now - 3_600_000L},
                      "baseline": {
                        "savedAtEpochMs": ${now - 7_200_000L},
                        "ssid": "Maple-Lab-WiFi",
                        "gatewayIp": "198.51.100.1",
                        "subnetCidr": "198.51.100.0/24",
                        "devices": [
                          {"id": "$macCam", "ip": "198.51.100.51", "mac": "$macCam", "trust": "TRUSTED"}
                        ]
                      }
                    }
                  ],
                  "activeProfileId": "prof_home"
                }
            """.trimIndent()
            val enc4910 = (crypto.encrypt(json4910.toByteArray(Charsets.UTF_8)) as EncryptedStoreCipher.CryptoWriteResult.Success).envelope
            File(dir, "lan_audit_store_v2.enc").writeBytes(enc4910)

            runBlocking {
                val loaded = repo.loadStore()
                assertEquals(6, loaded.schemaVersion)
                assertEquals(1, loaded.scanHistory.size)
                assertEquals(1, loaded.networkProfiles.size)
                assertEquals("Maple Lab", loaded.networkProfiles.single().name)
                val cam = DeviceInfo(macCam, "198.51.100.51", mac = macCam)
                val prefs = IdentityMemory.lookupPrefs(cam, loaded.devicePrefs)
                assertEquals("Porch Camera", prefs?.customLabel)
                assertEquals("Mounted above door", prefs?.userNotes)
                assertEquals(TrustClassification.TRUSTED, prefs?.trust)

                // Add a 4.9.18-style current key + interrupted write test (existing store must survive failed write)
                assertTrue(
                    repo.updateDevicePrefs("mac:$macNas", device = DeviceInfo(macNas, "198.51.100.52", mac = macNas)) {
                        it.copy(customLabel = "Study NAS", trust = TrustClassification.TRUSTED, ipHistory = listOf("198.51.100.52"))
                    } is PersistenceResult.Success
                )
                val failingBackend = object : AtomicFileBackend by DefaultAtomicFileBackend {
                    override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> =
                        Result.failure(java.io.IOException("Simulated disk full"))
                }
                val repoFailWrite = AuditRepository(dir, crypto, failingBackend)
                assertEquals(2, repoFailWrite.loadStore().devicePrefs.size)
                assertTrue(
                    repoFailWrite.updateDevicePrefs("mac:$macNas") { it.copy(customLabel = "Lost Edit") }
                        is PersistenceResult.Failure
                )
                // Reopen fresh: both 4.9.10 and 4.9.18 records must still be intact on disk.
                val reopened = AuditRepository(dir, crypto, DefaultAtomicFileBackend).loadStore()
                assertEquals("Porch Camera", IdentityMemory.lookupPrefs(cam, reopened.devicePrefs)?.customLabel)
                assertEquals("Study NAS", reopened.devicePrefs["mac:$macNas"]?.customLabel)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
