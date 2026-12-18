package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.ImportedClientRecord
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** v4.9.20: a full delete that is cut short never brings anything back, and a pasted router list never joins two devices. */
class Fixes4920Test {

    private val key = "mac:02:11:22:33:44:66"
    private val newKey = "mac:02:11:22:33:44:77"

    /** Real files, except that a name in [stuck] cannot be deleted. */
    private class StuckFiles(var stuck: Set<String>) : AtomicFileBackend by DefaultAtomicFileBackend {
        override fun deleteFile(file: File): Result<Boolean> =
            if (file.name in stuck && file.exists()) Result.success(false) else DefaultAtomicFileBackend.deleteFile(file)
    }

    private fun inStorage(block: suspend (File, StoreCryptoEngine) -> Unit) {
        val dir = Files.createTempDirectory("lan4920").toFile()
        try {
            runBlocking { block(dir, AppSelfTestRunner.createEphemeralSelfTestCrypto()) }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The key is kept, which is the worst case: whatever is left behind can still be read. */
    private fun keepingKey(real: StoreCryptoEngine) = object : StoreCryptoEngine by real {
        override fun resetKey(): Boolean = false
    }

    private suspend fun AuditRepository.save(name: String, at: String = key) =
        updateDevicePrefs(at) { DeviceUserPrefs(customLabel = name) }

    private suspend fun AuditRepository.names() = loadStore().devicePrefs.values.map { it.customLabel }

    private val storeFiles = listOf("lan_audit_store_v2.enc", "lan_audit_store_v2.enc.prev")

    @Test
    fun aDeleteThatCannotFinishNeverBringsDataBack() {
        for (stuckFile in storeFiles) inStorage { dir, real ->
            val crypto = keepingKey(real)
            val files = StuckFiles(setOf(stuckFile))
            val repo = AuditRepository(dir, crypto, files)
            repo.save("Private")
            repo.save("Saved")

            val failed = repo.deleteAllApplicationData()
            assertTrue("The failure must be visible", failed is PersistenceResult.Failure && stuckFile in failed.message)
            assertNotNull(repo.storageWarning)
            assertEquals("Not in memory", emptyList<String>(), repo.names())
            assertTrue("Not on the screen", repo.storeFlow.value.store.devicePrefs.isEmpty())

            assertTrue("Nothing is saved over the leftovers", repo.save("New", newKey) is PersistenceResult.Failure)
            assertTrue(repo.recoverFromPreRestoreRollback() is PersistenceResult.Failure)
            assertTrue(File(dir, stuckFile).exists())

            val reopened = AuditRepository(dir, crypto, files)
            assertEquals("Not after a restart while the file is still stuck", emptyList<String>(), reopened.names())
            assertNotNull("The problem is still shown", reopened.storageWarning)
            assertTrue(reopened.save("New", newKey) is PersistenceResult.Failure)

            files.stuck = emptySet()
            assertTrue("Trying again works", reopened.deleteAllApplicationData() is PersistenceResult.Success)
            assertTrue(reopened.save("New", newKey) is PersistenceResult.Success)
            assertEquals(listOf("New"), AuditRepository(dir, crypto, DefaultAtomicFileBackend).names())
        }
    }

    @Test
    fun theNextLaunchFinishesTheDeleteAndThenSavesNormally() = inStorage { dir, real ->
        val crypto = keepingKey(real)
        val repo = AuditRepository(dir, crypto, StuckFiles(setOf("lan_audit_store_v2.enc.prev")))
        repo.save("Private")
        repo.save("Saved")
        assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Failure)

        val reopened = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        assertEquals(emptyList<String>(), reopened.names())
        assertFalse(storeFiles.any { File(dir, it).exists() })
        assertFalse(reopened.persistenceBlockedByCorruption)
        assertTrue(reopened.save("New", newKey) is PersistenceResult.Success)
        assertEquals("The finished delete never runs again", listOf("New"), AuditRepository(dir, crypto, DefaultAtomicFileBackend).names())
    }

    @Test
    fun retryFromSettingsFinishesTheDelete() = inStorage { dir, crypto ->
        val files = StuckFiles(setOf("lan_audit_store_v2.enc.prev"))
        val repo = AuditRepository(dir, crypto, files)
        repo.save("Private")
        repo.save("Saved")
        repo.deleteAllApplicationData()
        repo.enableTemporaryMemoryOnlyMode()
        repo.save("Temporary", newKey)
        assertTrue(repo.retryEncryptionAndPersistCurrent() is PersistenceResult.Failure)
        assertEquals("The temporary session is kept while it cannot be saved", listOf("Temporary"), repo.names())
        files.stuck = emptySet()
        assertTrue(repo.retryEncryptionAndPersistCurrent() is PersistenceResult.Success)
        assertEquals(listOf("Temporary"), AuditRepository(dir, crypto, DefaultAtomicFileBackend).names())
    }

    @Test
    fun aFullDeleteLeavesNoFilesAndSaysWhenTheKeyCouldNotBeReplaced() = inStorage { dir, real ->
        val repo = AuditRepository(dir, keepingKey(real), DefaultAtomicFileBackend)
        repo.save("Private")
        repo.save("Saved")
        File(dir, "lan_audit_store_v2.enc.1234.tmp").writeText("a save that was cut off")
        val done = repo.deleteAllApplicationData()
        assertTrue(done is PersistenceResult.Success && "encryption key" in done.note.orEmpty())
        assertEquals("Only the new, empty store", listOf("lan_audit_store_v2.enc"), dir.listFiles()!!.filter { it.isFile }.map { it.name })
        assertEquals(null, (AuditRepository(dir, real, DefaultAtomicFileBackend).deleteAllApplicationData() as PersistenceResult.Success).note)
    }

    @Test
    fun memoryOnlyModeStillLeavesSavedDataAlone() = inStorage { dir, crypto ->
        val repo = AuditRepository(dir, crypto, DefaultAtomicFileBackend)
        repo.save("Saved")
        repo.enableTemporaryMemoryOnlyMode()
        assertTrue(repo.deleteAllApplicationData() is PersistenceResult.Success)
        assertEquals(listOf("Saved"), AuditRepository(dir, crypto, DefaultAtomicFileBackend).names())
    }

    // ------------------------------------------------------------------ router lists

    private val ip = "192.168.1.9"
    private val one = "$ip 00:11:22:33:44:55 One"
    private val two = "$ip Two\n00:11:22:33:44:66"
    private val clash = ImportedClientRecord(ip, conflicting = true)
    private fun parse(vararg lines: String) = RouterClientListParser.parse(lines.joinToString("\n"))

    @Test
    fun aMixedListNeverJoinsTwoDevices() {
        assertEquals(listOf(clash), parse(one, two))
        assertEquals("In either order", listOf(clash), parse(two, one))
        assertEquals("A third row settles nothing", listOf(clash), parse(one, two, one))
        assertEquals(listOf(clash), parse(two, "$ip Three", "00:11:22:33:44:77"))
    }

    @Test
    fun rowsOnOneLineAndOnTwoLinesWorkInOneList() {
        val laptop = ImportedClientRecord("192.168.1.20", "00:11:22:33:44:AA", "Laptop")
        val tv = ImportedClientRecord("10.55.0.24", "00:11:22:33:44:BB", "TV")
        assertEquals(listOf(laptop, tv), parse("192.168.1.20 00:11:22:33:44:aa Laptop", "10.55.0.24 TV", "00-11-22-33-44-bb"))
        assertEquals(listOf(tv, laptop), parse("10.55.0.24 TV", "00-11-22-33-44-bb", "192.168.1.20 00:11:22:33:44:aa Laptop"))
        assertEquals("A MAC only belongs to the address above it", listOf(ImportedClientRecord("10.55.0.24", null, "TV"), laptop),
            parse("10.55.0.24 TV", "192.168.1.20 00:11:22:33:44:aa Laptop", "00:11:22:33:44:CC"))
        assertEquals("Nor to one above a public address", listOf(ImportedClientRecord("10.55.0.24", null, "TV")),
            parse("10.55.0.24 TV", "8.8.8.8 Internet", "00:11:22:33:44:CC"))
    }

    @Test
    fun anUnfinishedRowNeverRenamesADevice() {
        val known = listOf(ImportedClientRecord(ip, "00:11:22:33:44:55", "One"))
        assertEquals(known, parse(one, "$ip Two"))
        assertEquals(known, parse("$ip Two", one))
        assertEquals("It still adds a name that is missing", known, parse("$ip 00:11:22:33:44:55", "$ip One"))
        assertEquals(listOf(ImportedClientRecord(ip, null, "Two")), parse("$ip Two"))
    }
}
