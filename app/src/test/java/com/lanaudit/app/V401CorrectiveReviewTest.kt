package com.lanaudit.app

import androidx.compose.ui.unit.dp
import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BackupDeliveryCoordinator
import com.lanaudit.app.data.BackupRestoreEngine
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.model.AccessibilityPreferences
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.BackupDeliveryState
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.SurveyFloor
import com.lanaudit.app.model.SurveyProperty
import com.lanaudit.app.monitoring.MonitoringSessionCoordinator
import com.lanaudit.app.security.BackupAttachmentManifestEntry
import com.lanaudit.app.security.BackupCategory
import com.lanaudit.app.security.CategoryExportStatus
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.PortableBackupContainer
import com.lanaudit.app.security.PortableBackupManifest
import com.lanaudit.app.ui.theme.AccessibilityDefaults
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class V401CorrectiveReviewTest {

    // ============================================================
    // C1: BLOCK INCOMPLETE BACKUPS & DESTRUCTIVE RESTORE
    // ============================================================

    @Test
    fun c1_missingReceiptAndCorruptFloorPlanAbortBackupAndPreserveVerifiedTimestamp() = runBlocking {
        val dir = Files.createTempDirectory("v401_c1_bak").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto = crypto)

            // Seed a prior good verified backup timestamp
            repo.recordBackupDeliveryOutcome(BackupDeliveryState.VERIFIED, 1_000_000L, 1_000_000L, "Prior verified")

            // Case A: Missing receipt file referenced by an asset
            val missingReceiptId = EncryptedAttachmentStore.generateFreshOpaqueId()
            repo.savePersonalAsset(
                PersonalAsset(
                    id = "a_missing",
                    qrOpaqueId = "LA-ASSET-1111222233334444",
                    name = "Router With Missing Receipt",
                    category = AssetCategory.ROUTER,
                    receiptAttachmentId = missingReceiptId
                )
            )
            val missingRes = repo.streamPortableBackupTo(ByteArrayOutputStream(), "StrongPass-401!".toCharArray())
            assertTrue("Backup MUST abort when referenced receipt is missing", missingRes.isFailure)
            assertTrue(missingRes.exceptionOrNull()?.message?.contains("missing or unreadable", ignoreCase = true) == true)

            // Prior verified timestamp must remain completely untouched
            val afterMissing = repo.loadStore()
            assertEquals(1_000_000L, afterMissing.lastBackupVerifiedEpochMs)

            // Case B: Unreadable/corrupted floor plan file
            repo.deletePersonalAsset("a_missing")
            repo.saveSurveyProperty(SurveyProperty("p1", "Home", listOf(SurveyFloor("f1", "Ground")), 1000L))
            val attached = repo.attachFloorPlanRecoverable("p1", "f1", "GOOD-FLOOR-PLAN-BYTES".toByteArray())
            assertTrue(attached is PersistenceResult.Success<*>)
            val fpId = repo.loadStore().surveyProperties.first().floors.first().floorPlanAttachmentId!!
            // Corrupt encrypted floor plan bytes on disk
            File(File(dir, "attachments"), "$fpId.lae").writeBytes("CORRUPT-BYTES".toByteArray())

            val corruptRes = repo.streamPortableBackupTo(ByteArrayOutputStream(), "StrongPass-401!".toCharArray())
            assertTrue("Backup MUST abort when floor plan fails decryption", corruptRes.isFailure)

            // Delivery coordinator must also preserve previous verified timestamp on abort
            val delivery = BackupDeliveryCoordinator.deliverAndVerify(
                openOutput = { ByteArrayOutputStream() },
                openReadBackInput = { null },
                passphrase = "StrongPass-401!".toCharArray(),
                writePayload = { out -> runBlocking { repo.streamPortableBackupTo(out, "StrongPass-401!".toCharArray()).map { Unit } } },
                recordOutcome = { st, w, v, note -> repo.recordBackupDeliveryOutcome(st, w, v, note) is PersistenceResult.Success<*> }
            )
            assertEquals(BackupDeliveryState.FAILED, delivery.state)
            assertEquals(1_000_000L, repo.loadStore().lastBackupVerifiedEpochMs)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun c1_validEncryptedArchiveMissingReferencedPhotoRejectsFullReplaceAndStripsDanglingLinksOnMerge() = runBlocking {
        val dir = Files.createTempDirectory("v401_c1_incomp").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto = crypto)

            // Seed a valid local asset with a real local photo
            val localPhotoId = repo.attachmentStore.saveEncryptedAttachment("LOCAL-PHOTO-GOOD".toByteArray()).getOrThrow()
            repo.savePersonalAsset(
                PersonalAsset(
                    id = "a_local",
                    qrOpaqueId = "LA-ASSET-AAAA1111BBBB2222",
                    name = "Local Asset",
                    photoAttachmentId = localPhotoId
                )
            )

            // Craft a cryptographically valid LAB4 archive whose store JSON references a missing photo NOT in archive!
            val missingPhotoId = EncryptedAttachmentStore.generateFreshOpaqueId()
            val craftedStore = PersistedAuditStore(
                schemaVersion = 5,
                personalAssets = listOf(
                    PersonalAsset(
                        id = "a_remote",
                        qrOpaqueId = "LA-ASSET-CCCC3333DDDD4444",
                        name = "Remote Asset Missing Photo",
                        photoAttachmentId = missingPhotoId
                    )
                )
            )
            val storeBytes = repo.json.encodeToString(craftedStore).toByteArray(Charsets.UTF_8)
            val allIncluded = BackupCategory.entries.associateWith { CategoryExportStatus.INCLUDED }
            val manifest = PortableBackupManifest(
                formatVersion = 4,
                schemaVersion = 5,
                createdAtEpochMs = System.currentTimeMillis(),
                appVersionName = "4.0.1-test",
                categoryStatuses = allIncluded,
                storeJsonSha256 = EncryptedAttachmentStore.sha256Hex(storeBytes),
                storeJsonByteLength = storeBytes.size,
                attachments = emptyList(), // Deliberately omits missingPhotoId!
                assetCount = 1
            )
            val baos = ByteArrayOutputStream()
            val pw = "CraftedPass-401!".toCharArray()
            PortableBackupContainer.writeLab4BackupStream(
                outputStream = baos,
                passphrase = pw.copyOf(),
                manifest = manifest,
                storeJsonBytes = storeBytes,
                attachmentProvider = { Result.failure(IllegalStateException("none")) }
            ).getOrThrow()

            // Preview MUST classify this as incomplete even though all category flags say INCLUDED!
            val preview = repo.previewPortableBackupStream(ByteArrayInputStream(baos.toByteArray()), pw.copyOf()).getOrThrow()
            assertFalse("Archive missing a referenced photo must NEVER be marked isCompleteBackup", preview.isCompleteBackup)
            assertTrue(preview.hasMissingAttachments)
            assertEquals(listOf(missingPhotoId), preview.missingLegacyAttachmentIds)

            // Both BackupRestoreEngine and Repository MUST reject FULL_REPLACE
            assertTrue(BackupRestoreEngine.applyRestore(repo.loadStore(), preview, RestoreMode.FULL_REPLACE).isFailure)
            val fullRes = repo.commitBoundBackupRestore(preview, RestoreMode.FULL_REPLACE)
            assertTrue(fullRes is PersistenceResult.Failure)

            // Safe merge succeeds, preserves valid local photo, and strips dangling missingPhotoId from imported record!
            val mergeRes = repo.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL)
            assertTrue(mergeRes is PersistenceResult.Success)
            val merged = (mergeRes as PersistenceResult.Success).data
            assertEquals(localPhotoId, merged.personalAssets.first { it.id == "a_local" }.photoAttachmentId)
            assertNull("Dangling unrecoverable photo link must not be presented as recovered", merged.personalAssets.first { it.id == "a_remote" }.photoAttachmentId)
            assertArrayEquals("LOCAL-PHOTO-GOOD".toByteArray(), repo.attachmentStore.loadDecryptedAttachment(localPhotoId).getOrThrow())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun c1_omittedCategoryBlocksFullReplaceWhileCompleteArchiveRestoresCleanlyOnFreshStore() = runBlocking {
        val dirSrc = Files.createTempDirectory("v401_c1_src").toFile()
        val dirDst = Files.createTempDirectory("v401_c1_dst").toFile()
        try {
            val repoSrc = AuditRepository(dirSrc, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            repoSrc.savePersonalAsset(PersonalAsset("a1", "LA-ASSET-1234567890ABCDEF", "Switch"))
            val photoBytes = "SWITCH-PHOTO-BYTES-2026".toByteArray()
            assertTrue(repoSrc.attachAssetImageRecoverable("a1", isReceipt = false, photoBytes) is PersistenceResult.Success<*>)
            val photoId = repoSrc.loadStore().personalAssets.first().photoAttachmentId!!

            val pw = "CompletePass-401!".toCharArray()
            // 1. Selective backup omitting assets -> NOT complete
            val selOut = ByteArrayOutputStream()
            repoSrc.streamPortableBackupTo(selOut, pw.copyOf(), SelectiveBackupOptions(includeAssets = false)).getOrThrow()
            val repoDst = AuditRepository(dirDst, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val selPrev = repoDst.previewPortableBackupStream(ByteArrayInputStream(selOut.toByteArray()), pw.copyOf()).getOrThrow()
            assertFalse(selPrev.isCompleteBackup)
            assertTrue(repoDst.commitBoundBackupRestore(selPrev, RestoreMode.FULL_REPLACE) is PersistenceResult.Failure)

            // 2. Complete backup -> restores cleanly on fresh store with fresh key!
            val fullOut = ByteArrayOutputStream()
            repoSrc.streamPortableBackupTo(fullOut, pw.copyOf(), SelectiveBackupOptions()).getOrThrow()
            val fullPrev = repoDst.previewPortableBackupStream(ByteArrayInputStream(fullOut.toByteArray()), pw.copyOf()).getOrThrow()
            assertTrue(fullPrev.isCompleteBackup)
            assertTrue(fullPrev.missingLegacyAttachmentIds.isEmpty())
            val commit = repoDst.commitBoundBackupRestore(fullPrev, RestoreMode.FULL_REPLACE)
            assertTrue(commit is PersistenceResult.Success)
            assertArrayEquals(photoBytes, repoDst.attachmentStore.loadDecryptedAttachment(photoId).getOrThrow())
        } finally {
            dirSrc.deleteRecursively()
            dirDst.deleteRecursively()
        }
    }

    // ============================================================
    // C2: IMMUTABLE ATTACHMENT RESTORE & USABLE ROLLBACK
    // ============================================================

    @Test
    fun c2_sameIdCollisionRemapsIncomingWithoutOverwritingOriginalAndProtectsPreRestoreRollback() = runBlocking {
        val dir = Files.createTempDirectory("v401_c2_coll").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            var failStoreWrite = false
            val flakyFiles = object : AtomicFileBackend by DefaultAtomicFileBackend {
                override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
                    if (failStoreWrite && target.name.endsWith(".enc")) {
                        return Result.failure(java.io.IOException("Simulated I/O failure during metadata commit"))
                    }
                    return DefaultAtomicFileBackend.writeAtomically(target, data, previousBackup)
                }
            }
            val repo = AuditRepository(dir, crypto = crypto, files = flakyFiles)

            // Original local asset using sharedId with ORIGINAL bytes
            val sharedId = EncryptedAttachmentStore.generateFreshOpaqueId()
            val originalBytes = "ORIGINAL-LOCAL-ATTACHMENT-CONTENT".toByteArray()
            val originalSha = EncryptedAttachmentStore.sha256Hex(originalBytes)
            val stagedOrig = repo.attachmentStore.stageAndVerifyEncryptedAttachment(originalBytes, preferredId = sharedId).getOrThrow()
            repo.attachmentStore.promoteStagedAttachment(stagedOrig).getOrThrow()
            repo.savePersonalAsset(
                PersonalAsset("a_orig", "LA-ASSET-0000111122223333", "Original Asset", photoAttachmentId = sharedId)
            )

            // Craft complete incoming backup that uses the SAME sharedId with DIFFERENT bytes!
            val incomingBytes = "DIFFERENT-INCOMING-COLLISION-BYTES".toByteArray()
            val incomingSha = EncryptedAttachmentStore.sha256Hex(incomingBytes)
            val incomingStore = PersistedAuditStore(
                schemaVersion = 5,
                personalAssets = listOf(
                    PersonalAsset("a_orig", "LA-ASSET-0000111122223333", "Incoming Asset", photoAttachmentId = sharedId)
                )
            )
            val storeBytes = repo.json.encodeToString(incomingStore).toByteArray(Charsets.UTF_8)
            val manifest = PortableBackupManifest(
                formatVersion = 4,
                schemaVersion = 5,
                createdAtEpochMs = System.currentTimeMillis(),
                appVersionName = "4.0.1",
                categoryStatuses = BackupCategory.entries.associateWith { CategoryExportStatus.INCLUDED },
                storeJsonSha256 = EncryptedAttachmentStore.sha256Hex(storeBytes),
                storeJsonByteLength = storeBytes.size,
                attachments = listOf(BackupAttachmentManifestEntry(sharedId, incomingSha, incomingBytes.size)),
                assetCount = 1
            )
            val baos = ByteArrayOutputStream()
            val pw = "CollisionPass-401!".toCharArray()
            PortableBackupContainer.writeLab4BackupStream(
                outputStream = baos,
                passphrase = pw.copyOf(),
                manifest = manifest,
                storeJsonBytes = storeBytes,
                attachmentProvider = { Result.success(incomingBytes) }
            ).getOrThrow()
            val backupBlob = baos.toByteArray()

            // Step A: Simulate DB metadata commit failure during FULL_REPLACE -> original bytes MUST stay untouched!
            val prevFail = repo.previewPortableBackupStream(ByteArrayInputStream(backupBlob), pw.copyOf()).getOrThrow()
            failStoreWrite = true
            val failedCommit = repo.commitBoundBackupRestore(prevFail, RestoreMode.FULL_REPLACE)
            assertTrue(failedCommit is PersistenceResult.Failure)
            assertEquals(originalSha, EncryptedAttachmentStore.sha256Hex(repo.attachmentStore.loadDecryptedAttachment(sharedId).getOrThrow()))

            // Step B: Succeed FULL_REPLACE -> incoming content MUST be remapped to a fresh ID, original bytes STILL intact!
            failStoreWrite = false
            val prevOk = repo.previewPortableBackupStream(ByteArrayInputStream(backupBlob), pw.copyOf()).getOrThrow()
            val okCommit = repo.commitBoundBackupRestore(prevOk, RestoreMode.FULL_REPLACE)
            assertTrue(okCommit is PersistenceResult.Success)
            val restoredId = (okCommit as PersistenceResult.Success).data.personalAssets.first().photoAttachmentId!!
            assertNotEquals("Same-ID collision must remap incoming asset to fresh immutable ID", sharedId, restoredId)
            assertEquals(incomingSha, EncryptedAttachmentStore.sha256Hex(repo.attachmentStore.loadDecryptedAttachment(restoredId).getOrThrow()))

            // Step C: Trigger subsequent metadata saves + orphan cleanup -> original rollback attachment MUST remain protected!
            repo.savePersonalAsset(PersonalAsset("a_later", "LA-ASSET-9999888877776666", "Later Asset"))
            repo.deletePersonalAsset("a_later")
            assertEquals(
                "Pre-restore rollback attachment must survive later orphan cleanup!",
                originalSha,
                EncryptedAttachmentStore.sha256Hex(repo.attachmentStore.loadDecryptedAttachment(sharedId).getOrThrow())
            )

            // Step D: Actually recover from .pre_restore.bak -> original asset & attachment fully usable!
            val rolledBack = repo.recoverFromPreRestoreRollback()
            assertTrue(rolledBack is PersistenceResult.Success)
            assertEquals(sharedId, (rolledBack as PersistenceResult.Success).data.personalAssets.first().photoAttachmentId)
            assertEquals(originalSha, EncryptedAttachmentStore.sha256Hex(repo.attachmentStore.loadDecryptedAttachment(sharedId).getOrThrow()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun c2_unreadableRollbackCopyDefersOrphanCollection() = runBlocking {
        val dir = Files.createTempDirectory("v401_c2_defer").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto = crypto)
            val orphanId = repo.attachmentStore.saveEncryptedAttachment("SHOULD-BE-DEFERRED".toByteArray()).getOrThrow()
            // Write an unreadable pre-restore rollback file on disk
            File(dir, "lan_audit_store_v2.pre_restore.bak").writeBytes("UNREADABLE-ROLLBACK".toByteArray())
            // Save & delete an unrelated asset to trigger retireOrphanedAttachmentsUnlocked
            repo.savePersonalAsset(PersonalAsset("a_tmp", "LA-ASSET-1212121212121212", "Tmp"))
            repo.deletePersonalAsset("a_tmp")
            // Because rollback copy couldn't be read, orphan GC MUST defer and keep orphanId intact!
            assertTrue("Orphan collection must defer when rollback store is unreadable", repo.attachmentStore.existsAttachment(orphanId))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ============================================================
    // C3: BOUNDED MEMORY STREAMING BACKUP & LIGHTWEIGHT PREVIEW
    // ============================================================

    @Test
    fun c3_multiFileBackupStreamsWithoutHeapCacheAndPreviewRetainsZeroAttachmentBytesInMemory() = runBlocking {
        val dirSrc = Files.createTempDirectory("v401_c3_src").toFile()
        val dirDst = Files.createTempDirectory("v401_c3_dst").toFile()
        try {
            val repoSrc = AuditRepository(dirSrc, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val hashes = mutableMapOf<String, String>()
            // 6 attachments x 1.5 MB = 9 MB total
            for (i in 1..6) {
                val assetId = "a_big_$i"
                repoSrc.savePersonalAsset(PersonalAsset(assetId, "LA-ASSET-000000000000000$i", "Big Asset $i"))
                val blob = ByteArray(1_500_000) { idx -> ((idx * (i + 7) + i) and 0xFF).toByte() }
                assertTrue(repoSrc.attachAssetImageRecoverable(assetId, isReceipt = false, blob) is PersistenceResult.Success<*>)
                val attId = repoSrc.loadStore().personalAssets.first { it.id == assetId }.photoAttachmentId!!
                hashes[attId] = EncryptedAttachmentStore.sha256Hex(blob)
            }

            val pw = "StreamPass-401!".toCharArray()
            val out = ByteArrayOutputStream()
            val rt = Runtime.getRuntime()
            val beforeHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            val manifest = repoSrc.streamPortableBackupTo(out, pw.copyOf()).getOrThrow()
            assertEquals(6, manifest.attachments.size)

            // Preview on fresh repo -> MUST hold ZERO raw ByteArrays inside BoundBackupPreview.attachmentsById!
            val repoDst = AuditRepository(dirDst, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val preview = repoDst.previewPortableBackupStream(ByteArrayInputStream(out.toByteArray()), pw.copyOf()).getOrThrow()
            assertTrue("Preview must NOT retain decoded attachment byte arrays in RAM!", preview.attachmentsById.isEmpty())
            assertEquals(6, preview.attachmentsInArchiveCount)
            assertTrue(preview.isCompleteBackup)
            assertTrue(!preview.stagedPreviewToken.isNullOrBlank())

            // Cancel cleans up encrypted preview staging directory cleanly
            val token = preview.stagedPreviewToken!!
            repoDst.discardPendingBackupPreview(preview)
            assertFalse(File(File(File(dirDst, "attachments"), "preview_stage"), token).exists())

            // Re-preview & commit full restore -> verifies all 6 x 1.5 MB files match SHA-256!
            val preview2 = repoDst.previewPortableBackupStream(ByteArrayInputStream(out.toByteArray()), pw.copyOf()).getOrThrow()
            val commit = repoDst.commitBoundBackupRestore(preview2, RestoreMode.FULL_REPLACE)
            assertTrue(commit is PersistenceResult.Success)
            hashes.forEach { (id, expectedSha) ->
                assertEquals(expectedSha, EncryptedAttachmentStore.sha256Hex(repoDst.attachmentStore.loadDecryptedAttachment(id).getOrThrow()))
            }
            val afterHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            println("V401_C3_MEMORY: before_mb=$beforeHeapMb after_mb=$afterHeapMb attachments=6 total_mb=9")

            // Cancellation mid-backup aborts cleanly
            val cancelledRes = repoSrc.streamPortableBackupTo(ByteArrayOutputStream(), pw.copyOf(), isCancelled = { true })
            assertTrue(cancelledRes.isFailure)
        } finally {
            dirSrc.deleteRecursively()
            dirDst.deleteRecursively()
        }
    }

    // ============================================================
    // C4: MONITORING SHUTDOWN RACE WITH DETERMINISTIC BARRIERS
    // ============================================================

    @Test
    fun c4_delayedMonitoringShutdownCannotResurrectDeletedRecordsAndNeverClaimsRecovery() = runBlocking {
        val dir = Files.createTempDirectory("v401_c4_race").toFile()
        try {
            val repo = AuditRepository(dir, crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto())
            val coordinator = MonitoringSessionCoordinator(repo)
            repo.registerMonitoringDrainHook { coordinator.invalidateAndDrain() }

            // Start monitoring session while offline (creates span + ongoing outage bound to session epoch)
            val t0 = 1_750_000_000_000L
            coordinator.startSession(
                nowEpochMs = t0,
                elapsedRealtimeMs = 10_000L,
                bootId = "boot_401",
                startedOffline = true,
                isWifiConnected = false,
                gatewayIp = null,
                vpnActive = false,
                isValidated = false,
                rssiDbm = null,
                activeProfileName = "Home"
            )
            assertEquals(1, repo.loadStore().monitoringSpans.size)
            assertEquals(1, repo.loadStore().outageEvents.size)

            // Pause shutdown at a deterministic barrier BEFORE writing, then wipe app data concurrently!
            val enteredShutdown = CompletableDeferred<Unit>()
            val releaseShutdown = CompletableDeferred<Unit>()

            val delayedShutdown = async {
                coordinator.stopSessionCleanly(
                    nowEpochMs = t0 + 30_000L,
                    elapsedRealtimeMs = 40_000L,
                    beforeWriteBarrier = {
                        enteredShutdown.complete(Unit)
                        releaseShutdown.await()
                    }
                )
            }

            enteredShutdown.await()
            // Perform deleteAllApplicationData while shutdown holds the old span & outage!
            // Release shutdown right as delete invalidates & bumps epoch so delayed shutdown attempts write
            val deleteTask = async { repo.deleteAllApplicationData() }
            releaseShutdown.complete(Unit)

            val shutdownAccepted = delayedShutdown.await()
            val deleteRes = deleteTask.await()
            assertTrue(deleteRes is PersistenceResult.Success)
            assertFalse("Stale delayed shutdown must NOT succeed after epoch bump", shutdownAccepted)

            // Verify ZERO old spans or outages resurrected!
            val finalStore = repo.loadStore()
            assertTrue("Old monitoring spans must NEVER reappear after delete", finalStore.monitoringSpans.isEmpty())
            assertTrue("Old outage events must NEVER reappear after delete", finalStore.outageEvents.isEmpty())

            // Also verify normal shutdown (no concurrent delete) closes outage honestly as MONITORING_ENDED (never recovered!)
            coordinator.startSession(t0 + 100_000L, 110_000L, "boot_401", true, false, null, false, false, null, "Home")
            val normalStop = coordinator.stopSessionCleanly(t0 + 160_000L, 170_000L)
            assertTrue(normalStop)
            val closedOutage = repo.loadStore().outageEvents.first()
            assertEquals(OutageOutcome.MONITORING_ENDED, closedOutage.outcome)
            assertNull("Stopping monitoring must NEVER claim recovery", closedOutage.confirmedRecoveredAtEpochMs)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ============================================================
    // C5: ACCESSIBILITY CONTROLS WIRED & PERSISTED
    // ============================================================

    @Test
    fun c5_accessibilityControlsResolveTargetsAndPersistAcrossReload() = runBlocking {
        assertEquals(48.dp, AccessibilityDefaults.resolvedMinTouchTarget(false))
        assertEquals(56.dp, AccessibilityDefaults.resolvedMinTouchTarget(true))

        val dir = Files.createTempDirectory("v401_c5_a11y").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            val repo = AuditRepository(dir, crypto = crypto)
            val saved = repo.updatePrivacySettings {
                it.copy(
                    accessibilityPrefs = AccessibilityPreferences(
                        highContrastMode = true,
                        reducedMotion = true,
                        largeTargetsEnabled = true
                    )
                )
            }
            assertTrue(saved is PersistenceResult.Success)

            // Reload from a brand-new repository instance
            val reloaded = AuditRepository(dir, crypto = crypto).loadStore().privacySettings.accessibilityPrefs
            assertTrue(reloaded.highContrastMode)
            assertTrue(reloaded.reducedMotion)
            assertTrue(reloaded.largeTargetsEnabled)
        } finally {
            dir.deleteRecursively()
        }
    }
}
