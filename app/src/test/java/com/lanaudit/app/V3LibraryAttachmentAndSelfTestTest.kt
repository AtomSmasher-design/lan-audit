package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.SelectiveBackupOptions
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.library.OfflineTroubleshootingLibrary
import com.lanaudit.app.model.AssetCategory
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class V3LibraryAttachmentAndSelfTestTest {

    private class TestJvmCryptoEngine(var available: Boolean = true) : StoreCryptoEngine {
        private var key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val magic = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())

        override fun isKeystoreAvailable(): Boolean = available

        override fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult {
            if (!available) return EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable("Simulated unavailable")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext)
            val baos = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(baos).use {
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
                java.io.DataInputStream(java.io.ByteArrayInputStream(envelope)).use { dis ->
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

    @Test
    fun offlineLibraryHasAll26ArticlesAndSupportsSearchAndBookmarks() {
        assertEquals(26, OfflineTroubleshootingLibrary.articles.size)
        val vpnHits = OfflineTroubleshootingLibrary.search("WireGuard")
        assertTrue(vpnHits.any { it.id == "vpn_failures" })
        assertTrue(vpnHits.any { it.id == "router_vs_device_vpn" })

        val bookmarked = OfflineTroubleshootingLibrary.search("", bookmarkedOnly = true, bookmarkedIds = setOf("camera_problems"))
        assertEquals(1, bookmarked.size)
        assertEquals("camera_problems", bookmarked.first().id)
    }

    @Test
    fun encryptedAttachmentStoreEncryptsAtRestAndRefusesPlaintextFallback() {
        val dir = Files.createTempDirectory("att_test").toFile()
        try {
            val crypto = TestJvmCryptoEngine(available = true)
            val store = EncryptedAttachmentStore(dir, crypto)
            val secretBytes = "FLOORPLAN-SECRET-CANARY-BYTES".toByteArray(Charsets.UTF_8)

            val savedId = store.saveEncryptedAttachment(secretBytes).getOrThrow()
            assertEquals(1, store.countAttachments())

            // Verify on-disk file does NOT contain plaintext
            val rawDisk = File(File(dir, "attachments"), "$savedId.lae").readBytes()
            assertFalse(String(rawDisk, Charsets.ISO_8859_1).contains("FLOORPLAN-SECRET-CANARY"))

            val loaded = store.loadDecryptedAttachment(savedId).getOrThrow()
            assertArrayEquals(secretBytes, loaded)

            // When Keystore unavailable, MUST refuse to save plaintext
            crypto.available = false
            assertTrue(store.saveEncryptedAttachment("more".toByteArray()).isFailure)
            assertEquals(1, store.countAttachments())

            // Clean delete
            assertTrue(store.deleteAttachment(savedId))
            assertEquals(0, store.countAttachments())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun selectiveEncryptedBackupIncludesAndExcludesSelectedSectionsCleanly() = runBlocking {
        val dir = Files.createTempDirectory("sel_bak").toFile()
        try {
            val crypto = TestJvmCryptoEngine(available = true)
            val repo = AuditRepository(dir, crypto)
            repo.savePersonalAsset(
                PersonalAsset(
                    id = "a1",
                    qrOpaqueId = "LA-ASSET-0123456789ABCDEF",
                    name = "Workstation Laptop",
                    category = AssetCategory.LAPTOP,
                    serialNumber = "TEST-SERIAL"
                )
            )
            repo.saveRouterMaintenance(
                RouterMaintenanceRecord(id = "rm1", routerName = "Travel Router", updatedAtEpochMs = System.currentTimeMillis())
            )

            val pw = java.util.UUID.randomUUID().toString().toCharArray()
            val withoutAssetsBytes = repo.createEncryptedBackupBytes(
                passphrase = pw.copyOf(),
                options = SelectiveBackupOptions(includeAssets = false, includeMaintenanceAndBroadband = true)
            ).getOrThrow()

            val preview = repo.previewEncryptedBackup(withoutAssetsBytes, pw.copyOf()).getOrThrow()
            assertEquals(0, preview.assetCount)
            assertEquals(1, preview.maintenanceCount)
            assertEquals(true, preview.metadata?.selectiveBackup)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun appSelfTestRunnerPassesFullSuiteInIsolatedSandbox() = runBlocking {
        val dir = Files.createTempDirectory("selftest_parent").toFile()
        try {
            val report = AppSelfTestRunner.runAll(dir)
        assertEquals(AppSelfTestRunner.CHECK_COUNT, report.results.size)
            assertEquals(12, report.results.size)
            report.results.forEach { check ->
                assertTrue("Self-test '${check.name}' failed: ${check.detail}", check.passed)
            }
            assertTrue(report.allPassed)
            // Sandbox cleaned itself up
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
