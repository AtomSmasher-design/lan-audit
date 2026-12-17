package com.lanaudit.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Abstraction for local at-rest storage encryption so all failure modes (Keystore unavailable,
 * temporary encryption error, permanent key invalidation) are deterministically testable.
 */
interface StoreCryptoEngine {
    fun isKeystoreAvailable(): Boolean
    fun encrypt(plaintext: ByteArray): EncryptedStoreCipher.CryptoWriteResult
    fun decrypt(envelope: ByteArray): EncryptedStoreCipher.DecryptionOutcome
    fun resetKey(): Boolean
}

@Serializable
data class BackupMetadataHeader(
    val formatVersion: Int = 3,
    val appVersionName: String = "2.0.1",
    val schemaVersion: Int = 3,
    val createdAtEpochMs: Long = 0L,
    val selectiveBackup: Boolean = false,
    val profileCount: Int = 0,
    val auditCount: Int = 0,
    val deviceCount: Int = 0,
    val surveyCount: Int = 0,
    val assetCount: Int = 0
)

/**
 * Standard Android Keystore (AES-256-GCM) local encryption and PBKDF2WithHmacSHA256
 * (210,000 iterations for v3 backups; backward-compatible with v2 120,000-iteration backups)
 * + AES-256-GCM passphrase backup encryption. Never invents custom cryptographic algorithms.
 */
object EncryptedStoreCipher : StoreCryptoEngine {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "com.lanaudit.app.audit_store_v2"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12

    private val STORE_MAGIC = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'E'.code.toByte(), '2'.code.toByte())
    private val BACKUP_MAGIC_V2 = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), '2'.code.toByte())
    private val BACKUP_MAGIC_V3 = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), '3'.code.toByte())
    const val PBKDF2_ITERATIONS_V3 = 210_000
    private const val SALT_BYTES = 16

    private val headerJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    sealed class CryptoWriteResult {
        data class Success(val envelope: ByteArray) : CryptoWriteResult()
        data class KeystoreUnavailable(val reason: String) : CryptoWriteResult()
        data class KeyInvalidated(val reason: String) : CryptoWriteResult()
        data class TemporaryFailure(val reason: String) : CryptoWriteResult()
    }

    sealed class DecryptionOutcome {
        data class Success(val plaintext: ByteArray) : DecryptionOutcome()
        data class KeyInvalidated(val reason: String) : DecryptionOutcome()
        data class TemporaryFailure(val reason: String) : DecryptionOutcome()
        data class FormatError(val reason: String) : DecryptionOutcome()
    }

    data class DecryptedBackup(
        val formatVersion: Int,
        val metadata: BackupMetadataHeader?,
        val payloadBytes: ByteArray
    )

    fun isEncryptedEnvelope(bytes: ByteArray): Boolean {
        if (bytes.size < STORE_MAGIC.size) return false
        for (i in STORE_MAGIC.indices) {
            if (bytes[i] != STORE_MAGIC[i]) return false
        }
        return true
    }

    override fun isKeystoreAvailable(): Boolean {
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
            ks.load(null)
            true
        }.getOrDefault(false)
    }

    override fun encrypt(plaintext: ByteArray): CryptoWriteResult {
        if (!isKeystoreAvailable()) {
            return CryptoWriteResult.KeystoreUnavailable("Android Keystore service is unavailable.")
        }
        return try {
            val key = getOrCreateKeystoreKey()
                ?: return CryptoWriteResult.KeystoreUnavailable("Unable to obtain Android Keystore key.")
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)

            val out = ByteArrayOutputStream().use { baos ->
                DataOutputStream(baos).use { dos ->
                    dos.write(STORE_MAGIC)
                    dos.writeInt(iv.size)
                    dos.write(iv)
                    dos.writeInt(ciphertext.size)
                    dos.write(ciphertext)
                }
                baos.toByteArray()
            }
            CryptoWriteResult.Success(out)
        } catch (e: KeyPermanentlyInvalidatedException) {
            CryptoWriteResult.KeyInvalidated(e.message ?: "Android Keystore key was permanently invalidated.")
        } catch (e: Throwable) {
            CryptoWriteResult.TemporaryFailure(e.message ?: "Temporary Keystore encryption error.")
        }
    }

    override fun decrypt(envelope: ByteArray): DecryptionOutcome {
        if (!isEncryptedEnvelope(envelope)) {
            return DecryptionOutcome.FormatError("File is not a valid LAN Audit encrypted envelope.")
        }
        if (!isKeystoreAvailable()) {
            return DecryptionOutcome.TemporaryFailure("Android Keystore is temporarily unavailable.")
        }
        return try {
            val key = getExistingKeystoreKey()
                ?: return DecryptionOutcome.KeyInvalidated("Android Keystore key is missing or deleted.")

            DataInputStream(ByteArrayInputStream(envelope)).use { dis ->
                val magic = ByteArray(STORE_MAGIC.size)
                dis.readFully(magic)
                val ivLen = dis.readInt()
                if (ivLen !in 12..32) {
                    return DecryptionOutcome.FormatError("Unexpected IV length ($ivLen).")
                }
                val iv = ByteArray(ivLen)
                dis.readFully(iv)
                val ctLen = dis.readInt()
                if (ctLen <= 0 || ctLen > envelope.size) {
                    return DecryptionOutcome.FormatError("Corrupted encrypted payload length.")
                }
                val ciphertext = ByteArray(ctLen)
                dis.readFully(ciphertext)

                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                DecryptionOutcome.Success(cipher.doFinal(ciphertext))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            DecryptionOutcome.KeyInvalidated(e.message ?: "Keystore key was permanently invalidated.")
        } catch (_: AEADBadTagException) {
            DecryptionOutcome.FormatError("Encrypted data failed GCM authentication tag check (corrupted or tampered file, or rotated key).")
        } catch (e: Throwable) {
            DecryptionOutcome.TemporaryFailure(e.message ?: "Unable to decrypt local store.")
        }
    }

    override fun resetKey(): Boolean {
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Encrypts a local backup using format LAB3:
     * PBKDF2WithHmacSHA256 (210,000 iterations) + AES-256-GCM with an authenticated
     * encrypted metadata header for preview before restoration.
     */
    fun encryptBackupWithPassphrase(
        plaintext: ByteArray,
        passphrase: CharArray,
        metadata: BackupMetadataHeader = BackupMetadataHeader(createdAtEpochMs = System.currentTimeMillis())
    ): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val key = derivePassphraseKey(passphrase, salt, PBKDF2_ITERATIONS_V3)

        val metaBytes = headerJson.encodeToString(metadata).toByteArray(Charsets.UTF_8)
        val innerPayload = ByteArrayOutputStream().use { baos ->
            DataOutputStream(baos).use { dos ->
                dos.writeInt(metaBytes.size)
                dos.write(metaBytes)
                dos.writeInt(plaintext.size)
                dos.write(plaintext)
            }
            baos.toByteArray()
        }

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(innerPayload)

        return ByteArrayOutputStream().use { baos ->
            DataOutputStream(baos).use { dos ->
                dos.write(BACKUP_MAGIC_V3)
                dos.writeInt(PBKDF2_ITERATIONS_V3)
                dos.writeInt(salt.size)
                dos.write(salt)
                dos.writeInt(iv.size)
                dos.write(iv)
                dos.writeInt(ciphertext.size)
                dos.write(ciphertext)
            }
            baos.toByteArray()
        }
    }

    /**
     * Decrypts BOTH LAB3 (v2.0.1/v3.0.0) and LAB2 (v2.0.0) passphrase-protected backups.
     */
    fun decryptBackupWithPassphraseDetailed(
        envelope: ByteArray,
        passphrase: CharArray
    ): Result<DecryptedBackup> {
        return runCatching {
            require(envelope.size >= 32) { "Backup file is too small or truncated." }
            DataInputStream(ByteArrayInputStream(envelope)).use { dis ->
                val magic = ByteArray(4)
                dis.readFully(magic)
                val isV3 = magic.contentEquals(BACKUP_MAGIC_V3)
                val isV2 = magic.contentEquals(BACKUP_MAGIC_V2)
                require(isV3 || isV2) { "Not a valid LAN Audit encrypted backup file." }

                val iterations = dis.readInt()
                require(iterations in 10_000..1_000_000) { "Unsupported backup KDF iteration count." }
                val saltLen = dis.readInt()
                require(saltLen in 8..64) { "Invalid backup salt length." }
                val salt = ByteArray(saltLen).also { dis.readFully(it) }
                val ivLen = dis.readInt()
                require(ivLen in 12..32) { "Invalid backup IV length." }
                val iv = ByteArray(ivLen).also { dis.readFully(it) }
                val ctLen = dis.readInt()
                require(ctLen > 0 && ctLen <= envelope.size) { "Corrupted backup payload." }
                val ciphertext = ByteArray(ctLen).also { dis.readFully(it) }

                val key = derivePassphraseKey(passphrase, salt, iterations)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                val decrypted = cipher.doFinal(ciphertext)

                if (isV2) {
                    DecryptedBackup(formatVersion = 2, metadata = null, payloadBytes = decrypted)
                } else {
                    DataInputStream(ByteArrayInputStream(decrypted)).use { inner ->
                        val metaLen = inner.readInt()
                        require(metaLen in 2..65_536) { "Corrupted backup metadata header." }
                        val metaBytes = ByteArray(metaLen).also { inner.readFully(it) }
                        val bodyLen = inner.readInt()
                        require(bodyLen > 0 && bodyLen <= decrypted.size) { "Corrupted backup body length." }
                        val bodyBytes = ByteArray(bodyLen).also { inner.readFully(it) }
                        val meta = headerJson.decodeFromString<BackupMetadataHeader>(String(metaBytes, Charsets.UTF_8))
                        DecryptedBackup(formatVersion = 3, metadata = meta, payloadBytes = bodyBytes)
                    }
                }
            }
        }
    }

    fun decryptBackupWithPassphrase(envelope: ByteArray, passphrase: CharArray): Result<ByteArray> {
        return decryptBackupWithPassphraseDetailed(envelope, passphrase).map { it.payloadBytes }
    }

    private fun derivePassphraseKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int
    ): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    private fun getExistingKeystoreKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        getExistingKeystoreKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
