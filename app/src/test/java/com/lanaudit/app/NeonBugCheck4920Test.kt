package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.ImportedClientRecord
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.StorageErrorKind
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.WifiSamplePoint
import com.lanaudit.app.security.StoreCryptoEngine
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.PAST_AUDIT_CHECK
import com.lanaudit.app.ui.PastAuditExportResolver
import com.lanaudit.app.ui.importWarnings
import com.lanaudit.app.ui.isAwayFromList
import com.lanaudit.app.ui.liveDevicesForImport
import com.lanaudit.app.ui.rowForCheck
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Independent 4.9.20 bug review & regression tests (all network and device details are synthetic).
 */
class NeonBugCheck4920Test {

    private val macOne = "02:AA:11:22:33:44"
    private val macTwo = "02:AA:11:22:33:55"

    private fun keepingKey(real: StoreCryptoEngine) = object : StoreCryptoEngine by real {
        override fun resetKey(): Boolean = false
    }

    private fun inStorage(block: suspend (File, StoreCryptoEngine) -> Unit) {
        val dir = Files.createTempDirectory("neon4920").toFile()
        try {
            runBlocking { block(dir, AppSelfTestRunner.createEphemeralSelfTestCrypto()) }
        } finally {
            dir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // BUG 1 (HIGH): Marker creation failure before destructive work must abort
    // cleanly without half-deleting store files or resurrecting .prev on restart
    // -------------------------------------------------------------------------
    @Test
    fun bug01_markerCreationFailureAbortsBeforeDestructiveWorkAndNeverResurrectsPreviousGood() = inStorage { dir, real ->
        val crypto = keepingKey(real)
        var failMarkerWrite = false
        var stuckPrev = false
        val files = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
                if (failMarkerWrite && target.name == "wipe_pending") {
                    return Result.failure(IOException("Simulated read-only / no space for wipe marker"))
                }
                return DefaultAtomicFileBackend.writeAtomically(target, data, previousBackup)
            }

            override fun deleteFile(file: File): Result<Boolean> {
                if (stuckPrev && file.name == "lan_audit_store_v2.enc.prev" && file.exists()) {
                    return Result.success(false)
                }
                return DefaultAtomicFileBackend.deleteFile(file)
            }
        }

        val repo = AuditRepository(dir, crypto, files)
        assertTrue(repo.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev1", trust = TrustClassification.TRUSTED) } is PersistenceResult.Success)
        assertTrue(repo.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev2", trust = TrustClassification.TRUSTED) } is PersistenceResult.Success)
        assertTrue(File(dir, "lan_audit_store_v2.enc").exists())
        assertTrue(File(dir, "lan_audit_store_v2.enc.prev").exists())

        // Simulate wipe marker creation failure before destructive work begins (with .prev also stuck)
        failMarkerWrite = true
        stuckPrev = true
        val res = repo.deleteAllApplicationData()
        assertTrue("Marker creation failure must return Failure", res is PersistenceResult.Failure)
        val fail = res as PersistenceResult.Failure
        assertTrue(
            "Aborting before destructive work must preserve existing data cleanly rather than half-wiping without a marker",
            fail.previousDataPreserved
        )
        assertTrue(
            "Primary encrypted store must NOT be deleted when wipe marker could not be created",
            File(dir, "lan_audit_store_v2.enc").exists()
        )
        assertFalse("Wipe marker must not exist", File(dir, "wipe_pending").exists())
        assertEquals("Existing cached store remains intact before destructive work", "Rev2", repo.loadStore().devicePrefs["mac:$macOne"]?.customLabel)
        assertEquals(
            "Reopening after aborted marker creation still reads Rev2 cleanly (no half-wipe, no .prev resurrection)",
            "Rev2",
            AuditRepository(dir, crypto, DefaultAtomicFileBackend).loadStore().devicePrefs["mac:$macOne"]?.customLabel
        )

        // Once disk allows writing the marker and deleting files, explicit retry wipes cleanly
        failMarkerWrite = false
        stuckPrev = false
        assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Success)
        assertTrue(AuditRepository(dir, crypto, DefaultAtomicFileBackend).loadStore().devicePrefs.isEmpty())
    }

    // -------------------------------------------------------------------------
    // BUG 2a (MEDIUM): retryEncryptionAndPersistCurrent() before loadStore() on restart
    // must detect on-disk wipe_pending marker and refuse to write over leftovers
    // -------------------------------------------------------------------------
    @Test
    fun bug02a_retryEncryptionBeforeLoadStoreRespectsPendingWipeMarkerOnDisk() = inStorage { dir, real ->
        val crypto = keepingKey(real)
        var stuckPrev = true
        val files = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun deleteFile(file: File): Result<Boolean> =
                if (stuckPrev && file.name == "lan_audit_store_v2.enc.prev" && file.exists()) Result.success(false)
                else DefaultAtomicFileBackend.deleteFile(file)
        }

        val repo1 = AuditRepository(dir, crypto, files)
        repo1.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev1") }
        repo1.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev2") }
        assertTrue(repo1.deleteAllApplicationData() is PersistenceResult.Failure)
        assertTrue(File(dir, "wipe_pending").exists())
        assertTrue(File(dir, "lan_audit_store_v2.enc.prev").exists())

        // Fresh repository after restart — call retryEncryptionAndPersistCurrent() BEFORE loadStore()!
        val repo2 = AuditRepository(dir, crypto, files)
        val retryRes = repo2.retryEncryptionAndPersistCurrent()
        assertTrue(
            "retryEncryptionAndPersistCurrent before loadStore must still block while wipe_pending & stuck file remain",
            retryRes is PersistenceResult.Failure
        )
        assertFalse(
            "Must NOT write a new primary encrypted store while wipe_pending is unresolved",
            File(dir, "lan_audit_store_v2.enc").exists()
        )
    }

    // -------------------------------------------------------------------------
    // BUG 2b (MEDIUM): retryEncryptionAndPersistCurrent() from memory-only mode while
    // wipe is stuck must preserve the stuck-file error message instead of overwriting it
    // -------------------------------------------------------------------------
    @Test
    fun bug02b_retryEncryptionFromMemoryOnlyPreservesUnfinishedWipeMessage() = inStorage { dir, real ->
        val crypto = keepingKey(real)
        val stuckFiles = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun deleteFile(file: File): Result<Boolean> =
                if (file.name == "lan_audit_store_v2.enc.prev" && file.exists()) Result.success(false)
                else DefaultAtomicFileBackend.deleteFile(file)
        }

        val repo = AuditRepository(dir, crypto, stuckFiles)
        repo.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev1") }
        repo.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Rev2") }
        assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Failure)

        repo.enableTemporaryMemoryOnlyMode()
        repo.updateDevicePrefs("mac:$macTwo") { DeviceUserPrefs(customLabel = "TempOnly") }
        val retry = repo.retryEncryptionAndPersistCurrent()
        assertTrue(retry is PersistenceResult.Failure)
        val msg = (retry as PersistenceResult.Failure).message
        assertTrue(
            "Failure message must explain the unfinished delete (stuck filename), got: $msg",
            msg.contains("lan_audit_store_v2.enc.prev")
        )
        // Temporary session remains intact in memory-only mode
        assertEquals("TempOnly", repo.loadStore().devicePrefs["mac:$macTwo"]?.customLabel)
    }

    // -------------------------------------------------------------------------
    // INDEPENDENT VERIFICATION: Interrupted delete (failed marker removal, restore,
    // rollback, late background writes, restart, explicit retry, fresh audit)
    // -------------------------------------------------------------------------
    @Test
    fun interruptedDeleteBlocksRestoreRollbackAndLateWritesAndRecoversFromFailedMarkerRemoval() = inStorage { dir, real ->
        val crypto = keepingKey(real)
        var stuckNames = setOf("lan_audit_store_v2.enc.prev")
        val files = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun deleteFile(file: File): Result<Boolean> =
                if (file.name in stuckNames && file.exists()) Result.success(false)
                else DefaultAtomicFileBackend.deleteFile(file)
        }

        val repo = AuditRepository(dir, crypto, files)
        val preEpoch = repo.currentEpoch
        val now = System.currentTimeMillis()
        repo.updateDevicePrefs("mac:$macOne") { DeviceUserPrefs(customLabel = "Alpha", trust = TrustClassification.TRUSTED) }
        repo.addScanHistory(ScanHistoryEntry("audit_old", now, "192.168.50.0/24", wifiSsid = "Birch-Lab"))

        // Export a valid backup before wipe so we can attempt restoring while wipe is pending
        val backupBytes = ByteArrayOutputStream().also {
            repo.streamPortableBackupTo(it, "Wipe-Test-4920!".toCharArray()).getOrThrow()
        }.toByteArray()

        // Fail deletion of .prev after primary is gone
        assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Failure)
        assertTrue(repo.loadStore().devicePrefs.isEmpty())
        assertTrue(repo.storeFlow.value.store.scanHistory.isEmpty())

        // Attempt restore, rollback, new save, and late background write while wipe is pending
        val preview = repo.previewPortableBackupStream(ByteArrayInputStream(backupBytes), "Wipe-Test-4920!".toCharArray()).getOrThrow()
        assertTrue("Restore must be blocked while wipe is pending", repo.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL) is PersistenceResult.Failure)
        assertTrue("Rollback must be blocked while wipe is pending", repo.recoverFromPreRestoreRollback() is PersistenceResult.Failure)
        assertTrue("Late background write with pre-delete epoch must fail", repo.appendWifiSample(WifiSamplePoint(now + 1000L, -55), expectedEpoch = preEpoch) is PersistenceResult.Failure)
        val lateLatency = GatewayLatencyResult("192.168.50.1", 1, 1, 4.0, 4.0, 4.0, 0.0, 0.0, now + 1000L)
        assertTrue("Background write with current epoch must also fail while wipe pending", repo.addLatencyResult(lateLatency, expectedEpoch = repo.currentEpoch) is PersistenceResult.Failure)
        assertTrue("No old data may return after blocked attempts", repo.loadStore().devicePrefs.isEmpty())

        // Now allow .prev to delete, but block deletion of wipe_pending (failed marker removal)
        stuckNames = setOf("wipe_pending")
        val markerStuckRes = repo.deleteAllApplicationData()
        assertTrue("Failed marker removal must return Failure", markerStuckRes is PersistenceResult.Failure)
        assertTrue("Failure must mention wipe_pending", (markerStuckRes as PersistenceResult.Failure).message.contains("wipe_pending"))
        assertFalse(File(dir, "lan_audit_store_v2.enc.prev").exists())
        assertTrue(File(dir, "wipe_pending").exists())

        // Restart while wipe_pending is still stuck -> still blocked
        val reopenedStuck = AuditRepository(dir, crypto, files)
        assertTrue(reopenedStuck.loadStore().devicePrefs.isEmpty())
        assertTrue(reopenedStuck.updateDevicePrefs("mac:$macTwo") { DeviceUserPrefs(customLabel = "Blocked") } is PersistenceResult.Failure)

        // Unblock wipe_pending -> explicit retry succeeds, then fresh audit saves & reopens cleanly
        stuckNames = emptySet()
        val finalWipe = reopenedStuck.deleteAllApplicationData()
        assertTrue("Explicit retry after unblocking marker succeeds", finalWipe is PersistenceResult.Success)
        assertFalse(File(dir, "wipe_pending").exists())

        val freshAudit = ScanHistoryEntry("audit_fresh", now + 5000L, "192.168.50.0/24", wifiSsid = "Birch-Lab")
        assertTrue(reopenedStuck.addScanHistory(freshAudit) is PersistenceResult.Success)
        val afterFreshReopen = AuditRepository(dir, crypto, DefaultAtomicFileBackend).loadStore()
        assertEquals(listOf("audit_fresh"), afterFreshReopen.scanHistory.map { it.id })
    }

    // -------------------------------------------------------------------------
    // INDEPENDENT VERIFICATION: Mixed router imports (exact 3-line prompt fixture
    // forward & reversed, shared MACs, multiple subnets)
    // -------------------------------------------------------------------------
    @Test
    fun mixedRouterImportsEnforceConflictInBothOrdersAndSupportValidMixedLists() {
        val forward = """
            192.168.1.9 00:11:22:33:44:55 One
            192.168.1.9 Two
            00:11:22:33:44:66
        """.trimIndent()
        val reversed = """
            192.168.1.9 Two
            00:11:22:33:44:66
            192.168.1.9 00:11:22:33:44:55 One
        """.trimIndent()

        for (raw in listOf(forward, reversed)) {
            val parsed = RouterClientListParser.parse(raw)
            assertEquals(listOf(ImportedClientRecord("192.168.1.9", mac = null, hostname = null, conflicting = true)), parsed)
            val state = LanAuditUiState(
                network = NetworkContextInfo(subnetCidr = "192.168.1.0/24", gatewayIp = "192.168.1.1", isWifiConnected = true)
            )
            assertTrue(importWarnings(parsed, state).contains("192.168.1.9 was listed with two different MACs"))
        }

        // Valid mixed-format list with separate IPs, shared MAC across 2 IPs, and multiple subnets
        val validMixed = """
            192.168.1.10 02:11:22:33:44:AA BridgeOne
            192.168.1.11 BridgeTwo
            02:11:22:33:44:AA
            10.77.0.25 Printer
            02-11-22-33-44-BB
        """.trimIndent()
        val parsedMixed = RouterClientListParser.parse(validMixed)
        assertEquals(
            listOf(
                ImportedClientRecord("192.168.1.10", "02:11:22:33:44:AA", "BridgeOne"),
                ImportedClientRecord("192.168.1.11", "02:11:22:33:44:AA", "BridgeTwo"),
                ImportedClientRecord("10.77.0.25", "02:11:22:33:44:BB", "Printer")
            ),
            parsedMixed
        )
        val sharedDetected = IdentityMemory.detectSharedMacs(parsedMixed.map { it.ip to it.mac })
        assertEquals(setOf("02:11:22:33:44:AA"), sharedDetected)
    }

    // -------------------------------------------------------------------------
    // INDEPENDENT VERIFICATION: Historical audit isolation, message, and late checks
    // -------------------------------------------------------------------------
    @Test
    fun historicalAuditBlocksLiveProbesAndBaselineAndIsolatesExportsAndLateChecks() {
        val homeNet = NetworkContextInfo(
            localIp = "192.168.50.20", subnetCidr = "192.168.50.0/24", gatewayIp = "192.168.50.1",
            wifiSsid = "Birch-Lab", isWifiConnected = true, ipv4Available = true
        )
        val pastDev = DeviceInfo(macOne, "192.168.50.30", mac = macOne, customLabel = "Snapshot Cam", trust = TrustClassification.TRUSTED)
        val pastEntry = ScanHistoryEntry(
            id = "hist_past",
            timestampEpochMs = System.currentTimeMillis() - 7_200_000L,
            subnetCidr = "192.168.50.0/24",
            wifiSsid = "Birch-Lab",
            gatewayIp = "192.168.50.1",
            deviceCount = 1,
            securityScore = 82,
            coveragePercent = 70,
            devices = listOf(pastDev)
        )
        val viewingPast = LanAuditUiState(
            network = homeNet,
            devices = listOf(pastDev.copy(customLabel = "Edited On Screen")),
            loadedHistoryEntry = pastEntry,
            inventoryNetwork = pastEntry.toAuditNetworkContext(),
            inventoryAuditId = pastEntry.id,
            listRevision = 2L
        )
        assertTrue(viewingPast.isViewingPastAudit)
        assertTrue(viewingPast.isAwayFromList())
        assertFalse(viewingPast.canSaveBaseline)
        assertTrue(viewingPast.liveDevicesForImport(listOf("192.168.50.40")).isEmpty())
        assertTrue(PAST_AUDIT_CHECK.contains("past audit", ignoreCase = true))
        assertNull("Delayed check from earlier revision must be ignored", viewingPast.rowForCheck(pastDev, startedOn = 1L))

        val resolved = PastAuditExportResolver.resolve(viewingPast)
        assertEquals("Snapshot Cam", resolved.devices.single().customLabel)
        assertEquals(82, resolved.assessment?.score)
        assertEquals(70, resolved.assessment?.coveragePercent)
        assertFalse(resolved.assessment!!.insufficientData)
    }
}
