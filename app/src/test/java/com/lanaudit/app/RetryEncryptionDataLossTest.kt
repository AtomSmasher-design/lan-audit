package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Targeted regression tests for the Retry Encryption data-loss bug on v4.9.20.
 * All network and device labels are synthetic.
 */
class RetryEncryptionDataLossTest {

    private val keyTv = "mac:00:11:22:33:44:55"
    private val keyPc = "mac:00:11:22:33:44:66"
    private val keyTablet = "mac:00:11:22:33:44:77"

    private fun inTempDir(block: suspend (File, StoreCryptoEngine) -> Unit) {
        val dir = Files.createTempDirectory("retry_fix_4920").toFile()
        try {
            runBlocking { block(dir, AppSelfTestRunner.createEphemeralSelfTestCrypto()) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun reproduction_temporaryReadFailureThenRetryAndMemoryModePreserveLabTvAndBackup() {
        for (mode in listOf("control", "retry", "memory")) {
            inTempDir { dir, crypto ->
                fun open() = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

                assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV") } is PersistenceResult.Success)
                assertEquals("Lab TV", open().loadStore().devicePrefs[keyTv]?.customLabel)

                var fail = true
                val backend = object : AtomicFileBackend by DefaultAtomicFileBackend {
                    override fun readBytes(file: File): Result<ByteArray> =
                        if (fail && file.name == "lan_audit_store_v2.enc") {
                            Result.failure(IOException("Temporary read failure"))
                        } else {
                            DefaultAtomicFileBackend.readBytes(file)
                        }
                }

                val repo = AuditRepository(dir, crypto, backend)
                assertTrue("[$mode] Startup failure returns empty fallback", repo.loadStore().devicePrefs.isEmpty())
                assertTrue("[$mode] Startup failure blocks persistence", repo.persistenceBlockedByCorruption)

                fail = false
                assertEquals("[$mode] Independent reader still sees Lab TV", "Lab TV", open().loadStore().devicePrefs[keyTv]?.customLabel)

                if (mode == "memory") {
                    repo.enableTemporaryMemoryOnlyMode()
                }
                if (mode != "control") {
                    val retryRes = repo.retryEncryptionAndPersistCurrent()
                    assertTrue("[$mode] Retry must succeed once reads recover", retryRes is PersistenceResult.Success)
                    val recovered = (retryRes as PersistenceResult.Success).data
                    assertEquals("[$mode] Retry result must return recovered Lab TV", "Lab TV", recovered.devicePrefs[keyTv]?.customLabel)
                    assertEquals("[$mode] storeFlow must publish recovered Lab TV", "Lab TV", repo.storeFlow.value.store.devicePrefs[keyTv]?.customLabel)
                    assertFalse("[$mode] Persistence block must clear after recovery", repo.persistenceBlockedByCorruption)
                    assertFalse("[$mode] Memory-only mode must clear after recovery", repo.memoryOnlyMode)
                    assertEquals("[$mode] Repository cache must hold recovered Lab TV", "Lab TV", repo.loadStore().devicePrefs[keyTv]?.customLabel)
                }

                assertEquals("[$mode] Fresh reopen must preserve Lab TV", "Lab TV", open().loadStore().devicePrefs[keyTv]?.customLabel)

                val fresh = open()
                assertTrue(fresh.updateDevicePrefs(keyPc) { it.copy(customLabel = "Lab PC") } is PersistenceResult.Success)
                assertEquals("[$mode] After unrelated edit, Lab TV must still be present", "Lab TV", open().loadStore().devicePrefs[keyTv]?.customLabel)
                assertEquals("[$mode] After unrelated edit, Lab PC must be present", "Lab PC", open().loadStore().devicePrefs[keyPc]?.customLabel)

                val prevBytes = File(dir, "lan_audit_store_v2.enc.prev").readBytes()
                val prevDec = crypto.decrypt(prevBytes) as EncryptedStoreCipher.DecryptionOutcome.Success
                assertTrue(
                    "[$mode] Previous-good encrypted backup must still hold Lab TV",
                    prevDec.plaintext.decodeToString().contains("Lab TV")
                )
            }
        }
    }

    @Test
    fun retryBeforeFirstLoadReloadsExistingDurableStoreWithoutOverwriting() = inTempDir { dir, crypto ->
        fun open() = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v1") } is PersistenceResult.Success)
        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v2") } is PersistenceResult.Success)
        val primaryBefore = File(dir, "lan_audit_store_v2.enc").readBytes()
        val prevBefore = File(dir, "lan_audit_store_v2.enc.prev").readBytes()

        // Cold repository: call retryEncryptionAndPersistCurrent() BEFORE loadStore() has ever run
        val coldRepo = open()
        val res = coldRepo.retryEncryptionAndPersistCurrent()
        assertTrue("Retry before first load should succeed by safely reloading durable store", res is PersistenceResult.Success)
        assertEquals("Lab TV v2", (res as PersistenceResult.Success).data.devicePrefs[keyTv]?.customLabel)
        assertEquals("Lab TV v2", coldRepo.storeFlow.value.store.devicePrefs[keyTv]?.customLabel)
        assertTrue("Primary file must not be overwritten with empty store", File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(primaryBefore))
        assertTrue("Previous-good file must remain intact", File(dir, "lan_audit_store_v2.enc.prev").readBytes().contentEquals(prevBefore))
        assertEquals("Lab TV v2", open().loadStore().devicePrefs[keyTv]?.customLabel)
    }

    @Test
    fun repeatedReadFailureOnRetryKeepsWritesBlockedAndPreservesFilesByteForByte() = inTempDir { dir, crypto ->
        fun open() = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v1") } is PersistenceResult.Success)
        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v2") } is PersistenceResult.Success)
        val primaryOriginal = File(dir, "lan_audit_store_v2.enc").readBytes()
        val prevOriginal = File(dir, "lan_audit_store_v2.enc.prev").readBytes()

        var failRead = true
        val backend = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun readBytes(file: File): Result<ByteArray> =
                if (failRead && file.name == "lan_audit_store_v2.enc") Result.failure(IOException("Persistent read failure"))
                else DefaultAtomicFileBackend.readBytes(file)
        }

        val repo = AuditRepository(dir, crypto, backend)
        assertTrue(repo.loadStore().devicePrefs.isEmpty())
        assertTrue(repo.persistenceBlockedByCorruption)

        // Repeated retries while read failure persists
        repeat(2) { attempt ->
            val retryFail = repo.retryEncryptionAndPersistCurrent()
            assertTrue("Attempt $attempt must fail while read error persists", retryFail is PersistenceResult.Failure)
            assertTrue("Attempt $attempt must report previousDataPreserved", (retryFail as PersistenceResult.Failure).previousDataPreserved)
            assertTrue("Attempt $attempt must keep persistence blocked", repo.persistenceBlockedByCorruption)
            assertTrue("Attempt $attempt must preserve primary file byte for byte", File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(primaryOriginal))
            assertTrue("Attempt $attempt must preserve previous-good file byte for byte", File(dir, "lan_audit_store_v2.enc.prev").readBytes().contentEquals(prevOriginal))
        }

        // Also verify failure while in memory-only mode preserves both files byte for byte
        repo.enableTemporaryMemoryOnlyMode()
        val memRetryFail = repo.retryEncryptionAndPersistCurrent()
        assertTrue(memRetryFail is PersistenceResult.Failure)
        assertTrue(repo.memoryOnlyMode)
        assertTrue(File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(primaryOriginal))
        assertTrue(File(dir, "lan_audit_store_v2.enc.prev").readBytes().contentEquals(prevOriginal))

        // Once reads recover, retry succeeds and recovers Lab TV v2 cleanly
        failRead = false
        val recovered = repo.retryEncryptionAndPersistCurrent()
        assertTrue(recovered is PersistenceResult.Success)
        assertEquals("Lab TV v2", (recovered as PersistenceResult.Success).data.devicePrefs[keyTv]?.customLabel)
        assertEquals("Lab TV v2", repo.storeFlow.value.store.devicePrefs[keyTv]?.customLabel)
        assertFalse(repo.persistenceBlockedByCorruption)
        assertFalse(repo.memoryOnlyMode)
    }

    @Test
    fun memoryOnlyEditsAfterFailedLoadReportConflictAndKeepBothStatesSeparate() = inTempDir { dir, crypto ->
        fun open() = AuditRepository(dir, crypto, DefaultAtomicFileBackend)

        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v1") } is PersistenceResult.Success)
        assertTrue(open().updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v2") } is PersistenceResult.Success)
        val primaryOriginal = File(dir, "lan_audit_store_v2.enc").readBytes()
        val prevOriginal = File(dir, "lan_audit_store_v2.enc.prev").readBytes()

        var failRead = true
        val backend = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun readBytes(file: File): Result<ByteArray> =
                if (failRead && file.name == "lan_audit_store_v2.enc") Result.failure(IOException("Temporary read failure"))
                else DefaultAtomicFileBackend.readBytes(file)
        }

        val repo = AuditRepository(dir, crypto, backend)
        assertTrue(repo.loadStore().devicePrefs.isEmpty())
        repo.enableTemporaryMemoryOnlyMode()
        assertTrue(repo.updateDevicePrefs(keyTablet) { it.copy(customLabel = "Temp Tablet") } is PersistenceResult.Success)
        assertEquals("Temp Tablet", repo.loadStore().devicePrefs[keyTablet]?.customLabel)

        // Disk reads recover, but we have unsaved temporary edits from an un-loaded overlay -> must report conflict!
        failRead = false
        repeat(2) { attempt ->
            val res = repo.retryEncryptionAndPersistCurrent()
            assertTrue("Conflict retry #$attempt must fail rather than overwrite durable store", res is PersistenceResult.Failure)
            val fail = res as PersistenceResult.Failure
            assertTrue("Conflict failure must report previousDataPreserved", fail.previousDataPreserved)
            assertTrue("Conflict message must explain separate preservation", fail.message.contains("temporary", ignoreCase = true))
            assertTrue("Memory-only mode must remain active so temp edits stay alive", repo.memoryOnlyMode)
            assertEquals("Temp Tablet must stay preserved in memory-only session", "Temp Tablet", repo.loadStore().devicePrefs[keyTablet]?.customLabel)
            assertTrue("Primary file must remain byte-for-byte intact", File(dir, "lan_audit_store_v2.enc").readBytes().contentEquals(primaryOriginal))
            assertTrue("Previous-good file must remain byte-for-byte intact", File(dir, "lan_audit_store_v2.enc.prev").readBytes().contentEquals(prevOriginal))
            assertEquals("Durable store must still hold Lab TV v2", "Lab TV v2", open().loadStore().devicePrefs[keyTv]?.customLabel)
        }
    }

    @Test
    fun failedSaveOfValidLoadedSnapshotRetainsAndPersistsValidEditsOnRetry() = inTempDir { dir, realCrypto ->
        var failEncrypt = false
        val flakyCrypto = object : StoreCryptoEngine by realCrypto {
            override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult =
                if (failEncrypt) EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure("Simulated temporary encrypt error")
                else realCrypto.encrypt(plaintext)
        }

        val repo = AuditRepository(dir, flakyCrypto, DefaultAtomicFileBackend)
        assertTrue(repo.updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV") } is PersistenceResult.Success)

        // Simulate a failed SAVE (NOT a failed load) after store was validly loaded
        failEncrypt = true
        assertTrue(repo.updateDevicePrefs(keyPc) { it.copy(customLabel = "Blocked PC") } is PersistenceResult.Failure)

        // Enter memory-only mode from valid loaded snapshot and record a new edit
        repo.enableTemporaryMemoryOnlyMode()
        assertTrue(repo.updateDevicePrefs(keyPc) { it.copy(customLabel = "Lab PC") } is PersistenceResult.Success)
        assertEquals("Lab TV", repo.loadStore().devicePrefs[keyTv]?.customLabel)
        assertEquals("Lab PC", repo.loadStore().devicePrefs[keyPc]?.customLabel)

        // Encryption recovers -> retry persists BOTH Lab TV and Lab PC cleanly
        failEncrypt = false
        val retryRes = repo.retryEncryptionAndPersistCurrent()
        assertTrue("Valid loaded snapshot with memory-only edits should persist on retry", retryRes is PersistenceResult.Success)
        val reopened = AuditRepository(dir, realCrypto, DefaultAtomicFileBackend).loadStore()
        assertEquals("Lab TV", reopened.devicePrefs[keyTv]?.customLabel)
        assertEquals("Lab PC", reopened.devicePrefs[keyPc]?.customLabel)
    }

    @Test
    fun legitimateFirstRunAndPendingWipeSemanticsRemainPreserved() {
        // 1. Legitimate first-run (no durable files on disk) with temporary Keystore unavailability
        inTempDir { dir, realCrypto ->
            var keystoreAvailable = false
            val flakyCrypto = object : StoreCryptoEngine by realCrypto {
                override fun isKeystoreAvailable(): Boolean = keystoreAvailable
                override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult =
                    if (!keystoreAvailable) EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable("Keystore unavailable on first run")
                    else realCrypto.encrypt(plaintext)
            }
            val repo = AuditRepository(dir, flakyCrypto, DefaultAtomicFileBackend)
            assertTrue(repo.loadStore().devicePrefs.isEmpty())
            repo.enableTemporaryMemoryOnlyMode()
            assertTrue(repo.updateDevicePrefs(keyTv) { it.copy(customLabel = "First Device") } is PersistenceResult.Success)

            keystoreAvailable = true
            val res = repo.retryEncryptionAndPersistCurrent()
            assertTrue("Legitimate first-run retry must persist initial edits", res is PersistenceResult.Success)
            assertEquals("First Device", AuditRepository(dir, realCrypto, DefaultAtomicFileBackend).loadStore().devicePrefs[keyTv]?.customLabel)
        }

        // 2. Intentional pending wipe must NOT resurrect Lab TV during retry
        inTempDir { dir, realCrypto ->
            val keepingKey = object : StoreCryptoEngine by realCrypto {
                override fun resetKey(): Boolean = false
            }
            var stuckPrev = true
            val backend = object : AtomicFileBackend by DefaultAtomicFileBackend {
                override fun deleteFile(file: File): Result<Boolean> =
                    if (stuckPrev && file.name == "lan_audit_store_v2.enc.prev" && file.exists()) Result.success(false)
                    else DefaultAtomicFileBackend.deleteFile(file)
            }
            val repo = AuditRepository(dir, keepingKey, backend)
            assertTrue(repo.updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v1") } is PersistenceResult.Success)
            assertTrue(repo.updateDevicePrefs(keyTv) { it.copy(customLabel = "Lab TV v2") } is PersistenceResult.Success)
            assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Failure)

            // Retry while stuck must stay blocked and never restore Lab TV
            assertTrue(repo.retryEncryptionAndPersistCurrent() is PersistenceResult.Failure)
            assertTrue(repo.loadStore().devicePrefs.isEmpty())

            // Unstick .prev -> retry finishes wipe and keeps store wiped (no resurrection!)
            stuckPrev = false
            assertTrue(repo.retryEncryptionAndPersistCurrent() is PersistenceResult.Success)
            assertTrue(AuditRepository(dir, keepingKey, DefaultAtomicFileBackend).loadStore().devicePrefs.isEmpty())
        }
    }
}
