package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BackupDeliveryCoordinator
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.BackupDeliveryState
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.StorageErrorKind
import com.lanaudit.app.model.SurveyFloor
import com.lanaudit.app.model.SurveyProperty
import com.lanaudit.app.security.BackupCategory
import com.lanaudit.app.security.CategoryExportStatus
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.PortableBackupContainer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files

class V301CorrectiveF3F4F5Test {

    @Test
    fun f3SelectiveRestoreMergesIncludedCategoriesAndPreservesExcludedLocalDataAndSecurityGuards() = runBlocking {
        val dirSource = Files.createTempDirectory("f3_src").toFile()
        val dirTarget = Files.createTempDirectory("f3_tgt").toFile()
        try {
            val pw = "StrongPassphrase-2026!".toCharArray()
            val srcRepo = AuditRepository(dirSource, V301CorrectiveF1AndF2Test.ControlledCryptoEngine())
            srcRepo.saveNetworkProfile(NetworkProfile("p_backup", "BackupHome", 1000L, 1000L))
            srcRepo.saveRouterMaintenance(RouterMaintenanceRecord("rm_backup", "BackupRouter", updatedAtEpochMs = 1000L))
            srcRepo.savePersonalAsset(PersonalAsset("a_excluded", "LA-ASSET-0000111122223333", "ExcludedAsset"))
            srcRepo.updatePrivacySettings { it.copy(biometricLockEnabled = false, onlineDiagnosticsEnabled = true) }
            srcRepo.updateMonitoringSettings { it.copy(enabled = true) }

            // Create SELECTIVE backup: include Profiles + Maintenance ONLY; EXCLUDE Assets, Outages, DevicePrefs
            val selectiveOpts = SelectiveBackupOptions(
                includeProfilesAndBaselines = true,
                includeDevicePrefs = false,
                includeHistoryAndTimeline = false,
                includeOutagesAndVpn = false,
                includeSurveysAndWifi = false,
                includeAssets = false,
                includeMaintenanceAndBroadband = true,
                includePowerAndPrefs = false
            )
            val baos = ByteArrayOutputStream()
            srcRepo.streamPortableBackupTo(baos, pw.copyOf(), selectiveOpts).getOrThrow()
            val selectiveBytes = baos.toByteArray()

            // Target device already has local assets, outages, device prefs, AND biometric lock ENABLED!
            val tgtRepo = AuditRepository(dirTarget, V301CorrectiveF1AndF2Test.ControlledCryptoEngine())
            tgtRepo.savePersonalAsset(PersonalAsset("a_local", "LA-ASSET-AAAABBBBCCCCDDDD", "LocalSurvivingLaptop"))
            tgtRepo.recordOutageEvent(OutageEvent("out_local", 1000L, 2000L, OutageCategory.WIFI_INTERRUPTION))
            tgtRepo.updateDevicePrefs("11:22:33:44:55:66") { it.copy(customLabel = "LocalSurvivingCam") }
            tgtRepo.updatePrivacySettings { it.copy(biometricLockEnabled = true, onlineDiagnosticsEnabled = false) }
            tgtRepo.updateMonitoringSettings { it.copy(enabled = false) }

            val preview = tgtRepo.previewPortableBackupStream(ByteArrayInputStream(selectiveBytes), pw.copyOf()).getOrThrow()
            assertFalse("Selective backup must NOT be marked complete", preview.isCompleteBackup)
            assertEquals(CategoryExportStatus.EXCLUDED, preview.categoryStatuses[BackupCategory.PERSONAL_ASSETS])
            assertEquals(CategoryExportStatus.EXCLUDED, preview.categoryStatuses[BackupCategory.OUTAGES_AND_MONITORING_DATA])
            assertEquals(CategoryExportStatus.INCLUDED, preview.categoryStatuses[BackupCategory.PROFILES_AND_BASELINES])

            // Attempting FULL_REPLACE on a selective backup MUST be rejected!
            val rejectedFull = tgtRepo.commitBoundBackupRestore(preview, RestoreMode.FULL_REPLACE)
            assertTrue(rejectedFull is PersistenceResult.Failure)

            // Default safe MERGE succeeds and preserves ALL excluded local data AND security settings!
            val merged = tgtRepo.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL)
            assertTrue(merged is PersistenceResult.Success)
            val after = tgtRepo.loadStore()
            assertTrue(after.networkProfiles.any { it.id == "p_backup" })
            assertTrue(after.routerMaintenanceRecords.any { it.id == "rm_backup" })
            assertEquals("Excluded local assets MUST survive restore!", listOf("a_local"), after.personalAssets.map { it.id })
            assertEquals("Excluded local outages MUST survive restore!", listOf("out_local"), after.outageEvents.map { it.id })
            assertEquals("LocalSurvivingCam", after.devicePrefs["11:22:33:44:55:66"]?.customLabel)
            assertTrue("Biometric lock MUST NOT be disabled by restore!", after.privacySettings.biometricLockEnabled)
            assertFalse("Online diagnostics MUST NOT be silently enabled by restore!", after.privacySettings.onlineDiagnosticsEnabled)
            assertFalse("Background monitoring MUST NOT be silently enabled by restore!", after.monitoringSettings.enabled)
        } finally {
            dirSource.deleteRecursively()
            dirTarget.deleteRecursively()
        }
    }

    @Test
    fun f3StalePreviewIsRejectedIfStoreMutatesBetweenPreviewAndConfirm() = runBlocking {
        val dir = Files.createTempDirectory("f3_stale_preview").toFile()
        try {
            val pw = "Passphrase-Stale-Check!".toCharArray()
            val repo = AuditRepository(dir, V301CorrectiveF1AndF2Test.ControlledCryptoEngine())
            repo.saveNetworkProfile(NetworkProfile("p1", "Initial", 1000L, 1000L))
            val baos = ByteArrayOutputStream()
            repo.streamPortableBackupTo(baos, pw.copyOf()).getOrThrow()

            val preview = repo.previewPortableBackupStream(ByteArrayInputStream(baos.toByteArray()), pw.copyOf()).getOrThrow()

            // Concurrent edit happens after preview
            repo.saveNetworkProfile(NetworkProfile("p2", "NewerEdit", 2000L, 2000L))

            val commitRes = repo.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL)
            assertTrue(commitRes is PersistenceResult.Failure)
            assertEquals(StorageErrorKind.STALE_TRANSACTION_REJECTED, (commitRes as PersistenceResult.Failure).kind)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun f4PortableLab4BackupRecoversBinaryAttachmentsAcrossCleanDeviceWithFreshKeystore() = runBlocking {
        val dirDeviceA = Files.createTempDirectory("f4_devA").toFile()
        val dirDeviceB = Files.createTempDirectory("f4_devB").toFile()
        try {
            val pw = "Portable-Recovery-Key-99!".toCharArray()

            // Device A creates assets + floor plan with distinct binary attachments under Keystore A
            val cryptoA = V301CorrectiveF1AndF2Test.ControlledCryptoEngine()
            val repoA = AuditRepository(dirDeviceA, cryptoA)
            repoA.savePersonalAsset(PersonalAsset("a1", "LA-ASSET-1122334455667788", "Laptop", AssetCategory.LAPTOP))
            val photoRaw = ByteArray(150_000) { ((it * 31) % 251).toByte() } // Multi-chunk (>64 KiB) binary image!
            val receiptRaw = "RECEIPT-BINARY-PAYLOAD-98765".toByteArray()
            val floorRaw = ByteArray(90_000) { ((it * 17) % 241).toByte() }

            assertTrue(repoA.attachAssetImageRecoverable("a1", false, photoRaw) is PersistenceResult.Success)
            assertTrue(repoA.attachAssetImageRecoverable("a1", true, receiptRaw) is PersistenceResult.Success)
            repoA.saveSurveyProperty(SurveyProperty("prop1", "Home", listOf(SurveyFloor("fl1", "Ground")), 1000L))
            assertTrue(repoA.attachFloorPlanRecoverable("prop1", "fl1", floorRaw) is PersistenceResult.Success)

            val photoHash = EncryptedAttachmentStore.sha256Hex(photoRaw)
            val receiptHash = EncryptedAttachmentStore.sha256Hex(receiptRaw)
            val floorHash = EncryptedAttachmentStore.sha256Hex(floorRaw)

            // Stream LAB4 portable backup
            val backupStream = ByteArrayOutputStream()
            val manifest = repoA.streamPortableBackupTo(backupStream, pw.copyOf()).getOrThrow()
            assertEquals(4, manifest.formatVersion)
            assertEquals(3, manifest.attachments.size)
            val backupBytes = backupStream.toByteArray()

            // Device B has a COMPLETELY DIFFERENT fresh Android Keystore key!
            val cryptoB = V301CorrectiveF1AndF2Test.ControlledCryptoEngine()
            val repoB = AuditRepository(dirDeviceB, cryptoB)
            val previewB = repoB.previewPortableBackupStream(ByteArrayInputStream(backupBytes), pw.copyOf()).getOrThrow()
            assertTrue(previewB.isCompleteBackup)
            assertEquals(3, previewB.attachmentsInArchiveCount)
            assertTrue(previewB.missingLegacyAttachmentIds.isEmpty())

            val restored = repoB.commitBoundBackupRestore(previewB, RestoreMode.FULL_REPLACE)
            assertTrue(restored is PersistenceResult.Success)

            val storeB = repoB.loadStore()
            val restoredAsset = storeB.personalAssets.first()
            val restoredFloor = storeB.surveyProperties.first().floors.first()

            val decPhoto = repoB.attachmentStore.loadDecryptedAttachment(restoredAsset.photoAttachmentId!!).getOrThrow()
            val decReceipt = repoB.attachmentStore.loadDecryptedAttachment(restoredAsset.receiptAttachmentId!!).getOrThrow()
            val decFloor = repoB.attachmentStore.loadDecryptedAttachment(restoredFloor.floorPlanAttachmentId!!).getOrThrow()

            assertEquals(photoHash, EncryptedAttachmentStore.sha256Hex(decPhoto))
            assertEquals(receiptHash, EncryptedAttachmentStore.sha256Hex(decReceipt))
            assertEquals(floorHash, EncryptedAttachmentStore.sha256Hex(decFloor))
            assertArrayEquals(photoRaw, decPhoto)

            // Truncated archive MUST be rejected cleanly!
            val truncated = backupBytes.copyOf(backupBytes.size - 10)
            assertTrue(PortableBackupContainer.readAndVerifyBackupStream(ByteArrayInputStream(truncated), pw.copyOf()).isFailure)
        } finally {
            dirDeviceA.deleteRecursively()
            dirDeviceB.deleteRecursively()
        }
    }

    @Test
    fun f5BackupDeliveryRecordsWrittenAndVerifiedOnlyAfterCloseAndReadbackPreservingPreviousOnFailure() = runBlocking {
        val dir = Files.createTempDirectory("f5_delivery").toFile()
        try {
            val pw = "Delivery-Check-Pass-2026!".toCharArray()
            val repo = AuditRepository(dir, V301CorrectiveF1AndF2Test.ControlledCryptoEngine())
            repo.saveNetworkProfile(NetworkProfile("p1", "Home", 1000L, 1000L))

            // Case 1: Full verified write + flush + close + read-back verification
            val sink = ByteArrayOutputStream()
            val out1 = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { sink },
                openReadBackInput = { ByteArrayInputStream(sink.toByteArray()) },
                passphrase = pw.copyOf(),
                writePayload = { s -> runBlocking { repo.streamPortableBackupTo(s, pw.copyOf()).map { Unit } } },
                recordOutcome = { st, w, v, n -> repo.recordBackupDeliveryOutcome(st, w, v, n) is PersistenceResult.Success },
                nowProvider = { 10_000L }
            )
            assertEquals(BackupDeliveryState.VERIFIED, out1.state)
            assertEquals(10_000L, repo.loadStore().lastBackupWrittenEpochMs)
            assertEquals(10_000L, repo.loadStore().lastBackupVerifiedEpochMs)

            // Case 2: Close throws IOException -> FAILED, MUST preserve previous good timestamps (10_000L)!
            val closeFailingStream = object : OutputStream() {
                override fun write(b: Int) {}
                override fun close() { throw IOException("Simulated flush/close failure on SD card") }
            }
            val out2 = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { closeFailingStream },
                openReadBackInput = { null },
                passphrase = pw.copyOf(),
                writePayload = { s -> runBlocking { repo.streamPortableBackupTo(s, pw.copyOf()).map { Unit } } },
                recordOutcome = { st, w, v, n -> repo.recordBackupDeliveryOutcome(st, w, v, n) is PersistenceResult.Success },
                nowProvider = { 20_000L }
            )
            assertEquals(BackupDeliveryState.FAILED, out2.state)
            assertEquals(10_000L, repo.loadStore().lastBackupWrittenEpochMs)
            assertEquals(10_000L, repo.loadStore().lastBackupVerifiedEpochMs)

            // Case 3: Provider does NOT support read-back -> WRITTEN_UNVERIFIABLE updates writtenTs ONLY, preserves old verifiedTs!
            val sink3 = ByteArrayOutputStream()
            val out3 = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { sink3 },
                openReadBackInput = { null },
                passphrase = pw.copyOf(),
                writePayload = { s -> runBlocking { repo.streamPortableBackupTo(s, pw.copyOf()).map { Unit } } },
                recordOutcome = { st, w, v, n -> repo.recordBackupDeliveryOutcome(st, w, v, n) is PersistenceResult.Success },
                nowProvider = { 30_000L }
            )
            assertEquals(BackupDeliveryState.WRITTEN_UNVERIFIABLE, out3.state)
            assertEquals(30_000L, repo.loadStore().lastBackupWrittenEpochMs)
            assertEquals(10_000L, repo.loadStore().lastBackupVerifiedEpochMs)

            // Case 4: Read-back detects corrupted/truncated file -> CORRUPT_ON_READBACK preserves previous timestamps!
            val out4 = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { ByteArrayOutputStream() },
                openReadBackInput = { ByteArrayInputStream("CORRUPTED-DATA".toByteArray()) },
                passphrase = pw.copyOf(),
                writePayload = { s -> runBlocking { repo.streamPortableBackupTo(s, pw.copyOf()).map { Unit } } },
                recordOutcome = { st, w, v, n -> repo.recordBackupDeliveryOutcome(st, w, v, n) is PersistenceResult.Success },
                nowProvider = { 40_000L }
            )
            assertEquals(BackupDeliveryState.CORRUPT_ON_READBACK, out4.state)
            assertEquals(30_000L, repo.loadStore().lastBackupWrittenEpochMs)
            assertEquals(10_000L, repo.loadStore().lastBackupVerifiedEpochMs)

            // Case 5: Cancelled destination -> CANCELLED preserves previous timestamps
            val out5 = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { null },
                openReadBackInput = { null },
                passphrase = pw.copyOf(),
                writePayload = { Result.success(Unit) },
                recordOutcome = { st, w, v, n -> repo.recordBackupDeliveryOutcome(st, w, v, n) is PersistenceResult.Success },
                nowProvider = { 50_000L }
            )
            assertEquals(BackupDeliveryState.CANCELLED, out5.state)
            assertNull(out5.writtenEpochMs)
            assertEquals(30_000L, repo.loadStore().lastBackupWrittenEpochMs)
            assertNotNull(repo.loadStore().lastBackupVerifiedEpochMs)
        } finally {
            dir.deleteRecursively()
        }
    }
}
