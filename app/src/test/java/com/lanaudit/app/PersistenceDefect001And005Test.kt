package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.StorageErrorKind
import com.lanaudit.app.model.StorageHealthState
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PersistenceDefect001And005Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * In-memory AES-256-GCM test double simulating Android Keystore behaviour
     * including controllable failures and key invalidation.
     */
    private class FakeAesGcmCryptoEngine : StoreCryptoEngine {
        var keystoreAvailable = true
        var failEncryptTemporarily = false
        var keyInvalidated = false
        private var key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())

        override fun isKeystoreAvailable(): Boolean = keystoreAvailable

        override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult {
            if (!keystoreAvailable) return EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable("Simulated Keystore down")
            if (keyInvalidated) return EncryptedStoreCipher.CryptoWriteResult.KeyInvalidated("Simulated key invalidation")
            if (failEncryptTemporarily) return EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure("Simulated transient crypto error")

            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plaintext)
            val env = ByteArrayOutputStream().use { baos ->
                DataOutputStream(baos).use { dos ->
                    dos.write(magic)
                    dos.writeInt(iv.size)
                    dos.write(iv)
                    dos.writeInt(ct.size)
                    dos.write(ct)
                }
                baos.toByteArray()
            }
            return EncryptedStoreCipher.CryptoWriteResult.Success(env)
        }

        override fun decrypt(envelope: ByteArray): EncryptedStoreCipher.DecryptionOutcome {
            if (!keystoreAvailable) return EncryptedStoreCipher.DecryptionOutcome.TemporaryFailure("Simulated Keystore down")
            if (keyInvalidated) return EncryptedStoreCipher.DecryptionOutcome.KeyInvalidated("Simulated key invalidation")
            return try {
                DataInputStream(ByteArrayInputStream(envelope)).use { dis ->
                    val m = ByteArray(4).also { dis.readFully(it) }
                    if (!m.contentEquals(magic)) return EncryptedStoreCipher.DecryptionOutcome.FormatError("Bad magic")
                    val iv = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val ct = ByteArray(dis.readInt()).also { dis.readFully(it) }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    EncryptedStoreCipher.DecryptionOutcome.Success(cipher.doFinal(ct))
                }
            } catch (e: Throwable) {
                EncryptedStoreCipher.DecryptionOutcome.FormatError(e.message ?: "Auth tag failed")
            }
        }

        override fun resetKey(): Boolean {
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            keyInvalidated = false
            return true
        }
    }

    private class FailingWriteBackend(var failWrites: Boolean = false) : AtomicFileBackend {
        override fun exists(file: File): Boolean = DefaultAtomicFileBackend.exists(file)
        override fun length(file: File): Long = DefaultAtomicFileBackend.length(file)
        override fun readBytes(file: File): Result<ByteArray> = DefaultAtomicFileBackend.readBytes(file)
        override fun copyFile(src: File, dst: File): Result<Unit> = DefaultAtomicFileBackend.copyFile(src, dst)
        override fun deleteFile(file: File): Result<Boolean> = DefaultAtomicFileBackend.deleteFile(file)
        override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
            if (failWrites) return Result.failure(IOException("ENOSPC: No space left on device"))
            return DefaultAtomicFileBackend.writeAtomically(target, data, previousBackup)
        }
    }

    @Test
    fun refusesPlaintextFallbackWhenKeystoreUnavailableAndPreservesExistingEncryptedData() = runTest {
        val dir = tempFolder.newFolder("enc_test_1")
        val crypto = FakeAesGcmCryptoEngine()
        val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

        val now = System.currentTimeMillis()
        val save1 = repo.addScanHistory(ScanHistoryEntry("audit-1", now, "192.168.1.0/24"))
        assertTrue(save1 is PersistenceResult.Success)

        val encFile = File(dir, "lan_audit_store_v2.enc")
        val originalCiphertext = encFile.readBytes()
        assertTrue(EncryptedStoreCipher.isEncryptedEnvelope(originalCiphertext))
        assertFalse(String(originalCiphertext, Charsets.ISO_8859_1).contains("audit-1"))

        // Simulate Keystore becoming unavailable — MUST refuse plaintext fallback and preserve originalCiphertext!
        crypto.keystoreAvailable = false
        val save2 = repo.addScanHistory(ScanHistoryEntry("audit-2-secret", now + 5_000L, "192.168.1.0/24"))
        assertTrue(save2 is PersistenceResult.Failure)
        assertEquals(StorageErrorKind.KEYSTORE_UNAVAILABLE, (save2 as PersistenceResult.Failure).kind)
        assertTrue(encFile.readBytes().contentEquals(originalCiphertext))

        // Simulate app restart after Keystore recovers -> original data intact, failed save not falsely committed
        crypto.keystoreAvailable = true
        val restartedRepo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val reloaded = restartedRepo.loadStore()
        assertEquals(listOf("audit-1"), reloaded.scanHistory.map { it.id })
    }

    @Test
    fun handlesFilesystemInsufficientStorageFailureWithoutDestroyingPreviousStore() = runTest {
        val dir = tempFolder.newFolder("enc_test_2")
        val crypto = FakeAesGcmCryptoEngine()
        val files = FailingWriteBackend(failWrites = false)
        val repo = AuditRepository(dir, crypto, files)

        val now = System.currentTimeMillis()
        assertTrue(repo.addScanHistory(ScanHistoryEntry("good-1", now, "10.0.0.0/24")) is PersistenceResult.Success)

        files.failWrites = true
        val failed = repo.addScanHistory(ScanHistoryEntry("lost-2", now + 10_000L, "10.0.0.0/24"))
        assertTrue(failed is PersistenceResult.Failure)
        assertEquals(StorageErrorKind.FILESYSTEM_WRITE_FAILURE, (failed as PersistenceResult.Failure).kind)

        // Restart confirms good-1 is still cleanly readable
        files.failWrites = false
        val restarted = AuditRepository(dir, crypto, files).loadStore()
        assertEquals(listOf("good-1"), restarted.scanHistory.map { it.id })
    }

    @Test
    fun recoversFromCorruptedPrimaryFileUsingPreviousEncryptedCopy() = runTest {
        val dir = tempFolder.newFolder("enc_test_3")
        val crypto = FakeAesGcmCryptoEngine()
        val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

        // Two writes populate both primary .enc and .enc.prev
        val now = System.currentTimeMillis()
        assertTrue(repo.addScanHistory(ScanHistoryEntry("scan-v1", now, "192.168.1.0/24")) is PersistenceResult.Success)
        assertTrue(repo.addScanHistory(ScanHistoryEntry("scan-v2", now + 10_000L, "192.168.1.0/24")) is PersistenceResult.Success)

        // Corrupt primary file
        File(dir, "lan_audit_store_v2.enc").writeBytes(byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte(), 0, 0, 0, 12, 1, 2, 3))

        val recoveredRepo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val recoveredStore = recoveredRepo.loadStore()
        assertEquals(StorageHealthState.RECOVERED_FROM_BACKUP_COPY, recoveredRepo.storageHealth)
        assertEquals(listOf("scan-v1"), recoveredStore.scanHistory.map { it.id })
        assertTrue(File(dir, "lan_audit_store_v2.quarantined.bak").exists())
    }

    @Test
    fun preservesLegacyV1FileWhenMigrationEncryptionFailsAndDeletesOnlyOnVerifiedSuccess() = runTest {
        val dir = tempFolder.newFolder("enc_test_4")
        val legacyFile = File(dir, "lan_audit_store.json")
        val now = System.currentTimeMillis()
        legacyFile.writeText("""{"scanHistory":[{"id":"legacy-1","timestampEpochMs":$now,"subnetCidr":"192.168.1.0/24"}]}""")

        val crypto = FakeAesGcmCryptoEngine().apply { failEncryptTemporarily = true }
        val repoFail = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val loadedReadOnly = repoFail.loadStore()
        assertEquals(listOf("legacy-1"), loadedReadOnly.scanHistory.map { it.id })
        assertTrue("Legacy v1 file must NOT be deleted when encryption fails", legacyFile.exists())
        assertTrue(repoFail.persistenceBlockedByCorruption)

        // Now restore encryption and reload -> verifies encrypted write before removing legacy file
        crypto.failEncryptTemporarily = false
        val repoOk = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val migrated = repoOk.loadStore()
        assertEquals(listOf("legacy-1"), migrated.scanHistory.map { it.id })
        assertEquals(StorageHealthState.MIGRATED_FROM_V1, repoOk.storageHealth)
        assertFalse("Legacy v1 file removed after verified encrypted migration", legacyFile.exists())
        assertTrue(File(dir, "lan_audit_store_v2.enc").exists())
    }

    @Test
    fun keyInvalidationBlocksSilentOverwriteAndSupportsTemporaryMemoryOnlyMode() = runTest {
        val dir = tempFolder.newFolder("enc_test_5")
        val crypto = FakeAesGcmCryptoEngine()
        val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val now = System.currentTimeMillis()
        assertTrue(repo.addScanHistory(ScanHistoryEntry("orig-1", now, "192.168.1.0/24")) is PersistenceResult.Success)
        val originalBytes = File(dir, "lan_audit_store_v2.enc").readBytes()

        // Invalidate Keystore key and restart
        crypto.keyInvalidated = true
        val lockedRepo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        lockedRepo.loadStore()
        assertEquals(StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED, lockedRepo.storageHealth)
        assertTrue(lockedRepo.persistenceBlockedByCorruption)

        // Ordinary write must fail without overwriting originalBytes
        val blockedWrite = lockedRepo.addScanHistory(ScanHistoryEntry("should-not-overwrite", now + 50_000L, "192.168.1.0/24"))
        assertTrue(blockedWrite is PersistenceResult.Failure)
        assertTrue(File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(originalBytes))

        // Temporary memory-only mode allows in-memory operation while keeping disk strictly untouched
        lockedRepo.enableTemporaryMemoryOnlyMode()
        val memWrite = lockedRepo.addScanHistory(ScanHistoryEntry("temp-mem", now + 60_000L, "192.168.1.0/24"))
        assertTrue(memWrite is PersistenceResult.Success)
        assertTrue(File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(originalBytes))
    }

    @Test
    fun wrongBackupPassphraseLeavesExistingEncryptedDatabaseUntouched() = runTest {
        val dir = tempFolder.newFolder("enc_test_6")
        val crypto = FakeAesGcmCryptoEngine()
        val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        val now = System.currentTimeMillis()
        assertTrue(repo.addScanHistory(ScanHistoryEntry("keep-me", now, "192.168.1.0/24")) is PersistenceResult.Success)

        val backupBytes = repo.createEncryptedBackupBytes("GoodPassphrase123".toCharArray()).getOrThrow()
        val badRestore = repo.restoreFromEncryptedBackupBytes(backupBytes, "WrongPassphrase999".toCharArray())
        assertTrue(badRestore is PersistenceResult.Failure)
        assertEquals(StorageErrorKind.BACKUP_INVALID_PASSPHRASE_OR_CORRUPT, (badRestore as PersistenceResult.Failure).kind)

        // Existing store still holds keep-me intact
        assertEquals(listOf("keep-me"), repo.loadStore().scanHistory.map { it.id })
    }
}
