package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.StorageErrorKind
import com.lanaudit.app.model.SurveyFloor
import com.lanaudit.app.model.SurveyProperty
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class V301CorrectiveF1AndF2Test {

    class ControlledCryptoEngine(var available: Boolean = true) : StoreCryptoEngine {
        private var key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())

        override fun isKeystoreAvailable(): Boolean = available

        override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult {
            if (!available) return EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable("Simulated unavailable")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext)
            val baos = ByteArrayOutputStream()
            DataOutputStream(baos).use {
                it.write(magic)
                it.writeInt(iv.size)
                it.write(iv)
                it.writeInt(ct.size)
                it.write(ct)
            }
            return EncryptedStoreCipher.CryptoWriteResult.Success(baos.toByteArray())
        }

        override fun decrypt(envelope: ByteArray): EncryptedStoreCipher.DecryptionOutcome {
            if (!available) return EncryptedStoreCipher.DecryptionOutcome.TemporaryFailure("Unavailable")
            return runCatching {
                DataInputStream(ByteArrayInputStream(envelope)).use { dis ->
                    val m = ByteArray(4).also { dis.readFully(it) }
                    require(m.contentEquals(magic))
                    val iv = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val ct = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    EncryptedStoreCipher.DecryptionOutcome.Success(cipher.doFinal(ct))
                }
            }.getOrElse { EncryptedStoreCipher.DecryptionOutcome.FormatError(it.message ?: "bad") }
        }

        override fun resetKey(): Boolean {
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return true
        }
    }

    class FailingWriteFileBackend(var failWrites: Boolean = false) : AtomicFileBackend {
        override fun exists(file: File): Boolean = DefaultAtomicFileBackend.exists(file)
        override fun length(file: File): Long = DefaultAtomicFileBackend.length(file)
        override fun readBytes(file: File): Result<ByteArray> = DefaultAtomicFileBackend.readBytes(file)
        override fun copyFile(src: File, dst: File): Result<Unit> = DefaultAtomicFileBackend.copyFile(src, dst)
        override fun deleteFile(file: File): Result<Boolean> = DefaultAtomicFileBackend.deleteFile(file)
        override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
            if (failWrites) return Result.failure(IllegalStateException("Simulated low storage / ENOSPC"))
            return DefaultAtomicFileBackend.writeAtomically(target, data, previousBackup)
        }
    }

    @Test
    fun f1ConcurrentWritersLoseZeroCommitsAndPublishObservableStream() = runBlocking {
        val dir = Files.createTempDirectory("f1_concurrent").toFile()
        try {
            val crypto = ControlledCryptoEngine()
            val repo = AuditRepository(dir, crypto)
            repo.loadStore()

            // Launch 25 simultaneous read-modify-write device updates (simulating ViewModel + Service + Import)
            val jobs = (1..25).map { idx ->
                async {
                    repo.updateDevicePrefs("AA:BB:CC:00:00:%02X".format(idx)) {
                        it.copy(customLabel = "ConcurrentHost-$idx")
                    }
                }
            }
            val results = jobs.awaitAll()
            assertTrue("Every concurrent commit must succeed", results.all { it is PersistenceResult.Success })
            assertEquals(25, repo.storeFlow.value.store.devicePrefs.size)
            assertEquals(25L, repo.storeFlow.value.revision)

            // Fresh instance (process recreation) must observe all 25 committed entries
            val reloaded = AuditRepository(dir, crypto).loadStore()
            assertEquals(25, reloaded.devicePrefs.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun f1StaleQueuedWriterAfterDeleteAllIsRejectedAndNeverResurrectsDeletedRecords() = runBlocking {
        val dir = Files.createTempDirectory("f1_stale").toFile()
        try {
            val crypto = ControlledCryptoEngine()
            val repo = AuditRepository(dir, crypto)
            repo.saveNetworkProfile(NetworkProfile("p1", "Home", 1000L, 1000L))
            val preDeleteEpoch = repo.currentEpoch

            // Destructive wipe bumps epoch
            val wipeRes = repo.deleteAllApplicationData()
            assertTrue(wipeRes is PersistenceResult.Success)
            assertTrue(repo.currentEpoch > preDeleteEpoch)

            // Queued service/background write carrying pre-delete epoch MUST be rejected!
            val staleRes = repo.updateDevicePrefs("AA:BB:CC:DD:EE:FF", expectedEpoch = preDeleteEpoch) {
                it.copy(customLabel = "ResurrectedGhost")
            }
            assertTrue(staleRes is PersistenceResult.Failure)
            assertEquals(StorageErrorKind.STALE_TRANSACTION_REJECTED, (staleRes as PersistenceResult.Failure).kind)
            assertTrue("Deleted store must remain completely empty", repo.loadStore().devicePrefs.isEmpty())
            assertTrue(repo.loadStore().networkProfiles.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun f1MemoryOnlyModeNeverModifiesDurableEncryptedStoreOrAttachmentsOnDisk() = runBlocking {
        val dir = Files.createTempDirectory("f1_memonly").toFile()
        try {
            val crypto = ControlledCryptoEngine()
            val repo = AuditRepository(dir, crypto)
            repo.saveNetworkProfile(NetworkProfile("home", "DurableHome", 1000L, 1000L))
            val diskBytesBefore = File(dir, "lan_audit_store_v2.enc").readBytes()

            repo.enableTemporaryMemoryOnlyMode()
            repo.saveNetworkProfile(NetworkProfile("temp", "VolatileTemp", 2000L, 2000L))
            assertEquals(2, repo.storeFlow.value.store.networkProfiles.size)

            // Durable file on disk must be byte-for-byte identical!
            val diskBytesAfter = File(dir, "lan_audit_store_v2.enc").readBytes()
            assertArrayEquals(diskBytesBefore, diskBytesAfter)

            // Fresh process restart must see ONLY DurableHome (never VolatileTemp)
            val fresh = AuditRepository(dir, crypto).loadStore()
            assertEquals(listOf("DurableHome"), fresh.networkProfiles.map { it.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun f2FailedFloorPlanOrAssetCommitRetainsOriginalAttachmentAndCleansNewStagedFile() = runBlocking {
        val dir = Files.createTempDirectory("f2_recover").toFile()
        try {
            val crypto = ControlledCryptoEngine()
            val backend = FailingWriteFileBackend(failWrites = false)
            val repo = AuditRepository(dir, crypto, backend)

            val prop = SurveyProperty("prop1", "TestHouse", listOf(SurveyFloor("fl1", "Ground")), 1000L)
            repo.saveSurveyProperty(prop)
            val origBytes = "ORIGINAL-FLOOR-PLAN-PNG-BYTES".toByteArray()
            val res1 = repo.attachFloorPlanRecoverable("prop1", "fl1", origBytes)
            assertTrue(res1 is PersistenceResult.Success)
            val origAttId = repo.loadStore().surveyProperties.first().floors.first().floorPlanAttachmentId!!
            assertArrayEquals(origBytes, repo.attachmentStore.loadDecryptedAttachment(origAttId).getOrThrow())

            // Now simulate ENOSPC / disk failure during DB commit when replacing floor plan!
            backend.failWrites = true
            val replacementBytes = "NEW-REPLACEMENT-FLOOR-PLAN".toByteArray()
            val res2 = repo.attachFloorPlanRecoverable("prop1", "fl1", replacementBytes)
            assertTrue("Commit failure must be reported", res2 is PersistenceResult.Failure)

            // Original attachment MUST still exist and decrypt cleanly, and orphaned replacement must be rolled back!
            assertEquals(origAttId, repo.loadStore().surveyProperties.first().floors.first().floorPlanAttachmentId)
            assertArrayEquals(origBytes, repo.attachmentStore.loadDecryptedAttachment(origAttId).getOrThrow())
            assertEquals("Only original attachment file should remain", 1, repo.attachmentStore.countAttachments())

            // Same check for failed asset deletion: attachment MUST NOT be deleted if DB commit fails!
            backend.failWrites = false
            val asset = PersonalAsset("a1", "LA-ASSET-0123456789ABCDEF", "Router", AssetCategory.ROUTER)
            repo.savePersonalAsset(asset)
            val photoBytes = "ASSET-PHOTO-BYTES".toByteArray()
            assertTrue(repo.attachAssetImageRecoverable("a1", isReceipt = false, photoBytes) is PersistenceResult.Success)
            val photoId = repo.loadStore().personalAssets.first().photoAttachmentId!!

            backend.failWrites = true
            val delFail = repo.deletePersonalAsset("a1")
            assertTrue(delFail is PersistenceResult.Failure)
            assertTrue("Original photo must survive failed asset delete", repo.attachmentStore.existsAttachment(photoId))

            // Abandoned .stage files left by a crash are safely cleaned on startup without harming live files
            val abandoned = File(File(dir, "attachments"), "att_00000000000000000000000000000001.deadbeef.lae.stage")
            abandoned.writeBytes("abandoned".toByteArray())
            val cleaned = repo.cleanupAbandonedStagedAttachments()
            assertEquals(1, cleaned)
            assertFalse(abandoned.exists())
            assertTrue(repo.attachmentStore.existsAttachment(photoId))
            assertTrue(repo.attachmentStore.existsAttachment(origAttId))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun f2MemoryOnlyModeBlocksDurableAttachmentReplacementAndRetainsOriginal() = runBlocking {
        val dir = Files.createTempDirectory("f2_memonly").toFile()
        try {
            val crypto = ControlledCryptoEngine()
            val repo = AuditRepository(dir, crypto)
            repo.savePersonalAsset(PersonalAsset("a1", "LA-ASSET-1111222233334444", "Device"))
            val orig = "ORIG-RECEIPT".toByteArray()
            assertTrue(repo.attachAssetImageRecoverable("a1", isReceipt = true, orig) is PersistenceResult.Success)
            val origId = repo.loadStore().personalAssets.first().receiptAttachmentId!!

            repo.enableTemporaryMemoryOnlyMode()
            val blocked = repo.attachAssetImageRecoverable("a1", isReceipt = true, "NEW-RECEIPT".toByteArray())
            assertTrue(blocked is PersistenceResult.Failure)
            assertEquals(StorageErrorKind.MEMORY_ONLY_WRITE_BLOCKED, (blocked as PersistenceResult.Failure).kind)
            assertArrayEquals(orig, repo.attachmentStore.loadDecryptedAttachment(origId).getOrThrow())
        } finally {
            dir.deleteRecursively()
        }
    }
}
