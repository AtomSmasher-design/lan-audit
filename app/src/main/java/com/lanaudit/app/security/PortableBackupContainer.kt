package com.lanaudit.app.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
enum class BackupCategory(val displayLabel: String) {
    PROFILES_AND_BASELINES("Network Profiles & Baselines"),
    DEVICE_PREFS("Device Names, Trust & Checklists"),
    AUDIT_HISTORY_AND_TIMELINE("Audit History, Timeline & Alerts"),
    OUTAGES_AND_MONITORING_DATA("Outages, Monitoring Spans & VPN Logs"),
    WIFI_SURVEYS_AND_HEATMAPS("Wi-Fi Surveys, Heatmaps & Signal Logs"),
    PERSONAL_ASSETS("Personal Assets & Attachments"),
    ROUTER_MAINTENANCE_AND_BROADBAND("Router Maintenance & Broadband Plan"),
    POWER_RESILIENCE_AND_PREFS("Power Resilience & App Preferences")
}

@Serializable
enum class CategoryExportStatus(val displayLabel: String) {
    INCLUDED("Included"),
    EXCLUDED("Excluded"),
    EMPTY("Included (Empty)"),
    LEGACY_UNKNOWN("Unknown (Legacy Format)")
}

@Serializable
data class BackupAttachmentManifestEntry(
    val attachmentId: String,
    val sha256: String,
    val byteLength: Int
)

@Serializable
data class PortableBackupManifest(
    val formatVersion: Int = 4,
    val appVersionName: String = "4.0.0",
    val schemaVersion: Int = 5,
    val createdAtEpochMs: Long = 0L,
    val categoryStatuses: Map<BackupCategory, CategoryExportStatus> = emptyMap(),
    val storeJsonSha256: String = "",
    val storeJsonByteLength: Int = 0,
    val attachments: List<BackupAttachmentManifestEntry> = emptyList(),
    val profileCount: Int = 0,
    val auditCount: Int = 0,
    val deviceCount: Int = 0,
    val surveyCount: Int = 0,
    val assetCount: Int = 0,
    val outageCount: Int = 0,
    val maintenanceCount: Int = 0
)

data class DecodedPortableBackup(
    val formatVersion: Int,
    val manifest: PortableBackupManifest,
    val storeJsonBytes: ByteArray,
    val attachmentsById: Map<String, ByteArray>,
    val containerSha256: String,
    val verifiedAttachmentIds: Set<String> = attachmentsById.keys,
    val verifiedAttachmentSha256ById: Map<String, String> = manifest.attachments.associate { it.attachmentId to it.sha256 }
)

/**
 * Portable, streaming, authenticated passphrase-protected backup container `LAB4` (F4 fix).
 *
 * Cryptographic design (maintained standard Java/Android JCA primitives only):
 * - Key derivation: PBKDF2WithHmacSHA256 (210,000 iterations, 16-byte random salt -> 256-bit AES key).
 * - Stream encryption: Chunked AES-256-GCM (64 KiB plaintext chunks) with deterministic per-chunk
 *   96-bit nonce (`baseNonce XOR chunkIndex`) and explicit Associated Authenticated Data (AAD)
 *   binding magic header, version, chunk index, and final-chunk flag.
 * - Zero plaintext temporary archives written to disk!
 * - Strict safety bounds: max 128 MB archive, max 500 attachments, max 8 MB per attachment,
 *   validated opaque IDs only, duplicate rejection, per-file SHA-256 verification, truncation detection.
 * - Backward-compatible reader seamlessly decodes legacy `LAB2` (v2.0.0) and `LAB3` (v2.0.1/v3.0.0).
 */
object PortableBackupContainer {

    private val MAGIC_LAB4 = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), '4'.code.toByte())
    private val MAGIC_LAB3 = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), '3'.code.toByte())
    private val MAGIC_LAB2 = byteArrayOf('L'.code.toByte(), 'A'.code.toByte(), 'B'.code.toByte(), '2'.code.toByte())

    const val PBKDF2_ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val CHUNK_PLAIN_SIZE = 64 * 1024 // 64 KiB bounded streaming chunks

    const val MAX_TOTAL_PLAINTEXT_BYTES = 128L * 1024L * 1024L // 128 MB
    const val MAX_STORE_JSON_BYTES = 32 * 1024 * 1024 // 32 MB
    const val MAX_ATTACHMENT_ENTRIES = 500
    const val MAX_SINGLE_ATTACHMENT_BYTES = EncryptedAttachmentStore.MAX_ATTACHMENT_BYTES

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun estimateBackupSizeBytes(storeJsonBytes: Int, attachmentSizes: Collection<Int>): Long {
        val raw = storeJsonBytes.toLong() + attachmentSizes.sumOf { it.toLong() } + 8192L
        // Account for per-chunk 16-byte GCM tags + 9-byte chunk framing
        val chunks = (raw / CHUNK_PLAIN_SIZE) + 2
        return raw + chunks * 32L
    }

    /**
     * Streams a `LAB4` encrypted portable backup directly into [outputStream] without creating
     * any plaintext temporary archive on disk.
     */
    fun writeLab4BackupStream(
        outputStream: OutputStream,
        passphrase: CharArray,
        manifest: PortableBackupManifest,
        storeJsonBytes: ByteArray,
        attachmentProvider: (String) -> Result<ByteArray>,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Result<Unit> = runCatching {
        require(passphrase.size >= 8) { "Passphrase must be at least 8 characters." }
        require(storeJsonBytes.size <= MAX_STORE_JSON_BYTES) { "Store JSON exceeds safety size limit." }
        require(manifest.attachments.size <= MAX_ATTACHMENT_ENTRIES) { "Too many attachment entries (${manifest.attachments.size})." }

        // Validate attachment IDs & check for duplicates upfront
        val seenIds = mutableSetOf<String>()
        for (att in manifest.attachments) {
            require(EncryptedAttachmentStore.isValidAttachmentId(att.attachmentId)) {
                "Rejected unsafe attachment identifier '${att.attachmentId}'."
            }
            require(seenIds.add(att.attachmentId)) {
                "Duplicate attachment identifier '${att.attachmentId}'."
            }
            require(att.byteLength in 1..MAX_SINGLE_ATTACHMENT_BYTES) {
                "Attachment '${att.attachmentId}' exceeds size bounds."
            }
        }

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val baseNonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt, PBKDF2_ITERATIONS)

        val bos = BufferedOutputStream(outputStream, 64 * 1024)
        val dos = DataOutputStream(bos)

        // Write unencrypted container preamble (authenticated via AAD in every chunk!)
        dos.write(MAGIC_LAB4)
        dos.writeInt(PBKDF2_ITERATIONS)
        dos.writeInt(salt.size)
        dos.write(salt)
        dos.writeInt(baseNonce.size)
        dos.write(baseNonce)

        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val totalUnits = 2 + manifest.attachments.size
        var completedUnits = 0

        ChunkedAeadWriter(dos, key, baseNonce).use { aeadOut ->
            if (isCancelled()) throw InterruptedException("Backup cancelled by user.")
            // Frame 1: Manifest JSON
            aeadOut.writeInt(manifestBytes.size)
            aeadOut.writeBytes(manifestBytes)
            completedUnits++
            onProgress(completedUnits.toFloat() / totalUnits.toFloat())

            if (isCancelled()) throw InterruptedException("Backup cancelled by user.")
            // Frame 2: Store JSON
            aeadOut.writeInt(storeJsonBytes.size)
            aeadOut.writeBytes(storeJsonBytes)
            completedUnits++
            onProgress(completedUnits.toFloat() / totalUnits.toFloat())

            // Frame 3: Attachment count + each attachment payload
            aeadOut.writeInt(manifest.attachments.size)
            for (att in manifest.attachments) {
                if (isCancelled()) throw InterruptedException("Backup cancelled by user.")
                val raw = attachmentProvider(att.attachmentId).getOrThrow()
                require(raw.size == att.byteLength) {
                    "Attachment '${att.attachmentId}' size changed during backup."
                }
                require(EncryptedAttachmentStore.sha256Hex(raw) == att.sha256) {
                    "Attachment '${att.attachmentId}' checksum mismatch during backup."
                }
                val idBytes = att.attachmentId.toByteArray(Charsets.UTF_8)
                aeadOut.writeInt(idBytes.size)
                aeadOut.writeBytes(idBytes)
                aeadOut.writeInt(raw.size)
                aeadOut.writeBytes(raw)
                completedUnits++
                onProgress(completedUnits.toFloat() / totalUnits.toFloat())
            }
            aeadOut.finish()
        }
        dos.flush()
        bos.flush()
    }

    /**
     * Verifies and decodes `LAB4`, `LAB3`, or `LAB2` backups from an [InputStream] with
     * strict memory/entry/path/truncation/SHA-256 enforcement.
     *
     * C3 MEMORY-BOUNDED STREAMING:
     * When [onAttachmentVerified] is supplied (e.g. encrypted disk staging or metadata-only verification),
     * each attachment is read, SHA-256 verified, handed to the sink, and immediately released so
     * [DecodedPortableBackup.attachmentsById] stays EMPTY and heap stays O(single attachment)!
     */
    fun readAndVerifyBackupStream(
        inputStream: InputStream,
        passphrase: CharArray,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onAttachmentVerified: ((id: String, sha256: String, bytes: ByteArray) -> Unit)? = null
    ): Result<DecodedPortableBackup> = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val countingIn = DigestingInputStream(BufferedInputStream(inputStream, 64 * 1024), digest)
        val dis = DataInputStream(countingIn)

        val magic = ByteArray(4)
        dis.readFully(magic)

        when {
            magic.contentEquals(MAGIC_LAB4) -> readLab4Body(dis, countingIn, digest, passphrase, onProgress, isCancelled, onAttachmentVerified)
            magic.contentEquals(MAGIC_LAB3) || magic.contentEquals(MAGIC_LAB2) -> {
                // Buffer legacy LAB2/LAB3 (JSON-only backups, bounded to 32 MB)
                val rest = readBoundedRemaining(dis, MAX_STORE_JSON_BYTES)
                val full = ByteArray(4 + rest.size)
                System.arraycopy(magic, 0, full, 0, 4)
                System.arraycopy(rest, 0, full, 4, rest.size)
                val sha = EncryptedAttachmentStore.sha256Hex(full)
                val dec = EncryptedStoreCipher.decryptBackupWithPassphraseDetailed(full, passphrase).getOrThrow()
                val legacyStatuses = BackupCategory.entries.associateWith { CategoryExportStatus.LEGACY_UNKNOWN }
                val meta = dec.metadata
                val manifest = PortableBackupManifest(
                    formatVersion = dec.formatVersion,
                    appVersionName = meta?.appVersionName ?: "2.0.x",
                    schemaVersion = meta?.schemaVersion ?: 3,
                    createdAtEpochMs = meta?.createdAtEpochMs ?: 0L,
                    categoryStatuses = legacyStatuses,
                    storeJsonSha256 = EncryptedAttachmentStore.sha256Hex(dec.payloadBytes),
                    storeJsonByteLength = dec.payloadBytes.size,
                    attachments = emptyList(),
                    profileCount = meta?.profileCount ?: 0,
                    auditCount = meta?.auditCount ?: 0,
                    deviceCount = meta?.deviceCount ?: 0,
                    surveyCount = meta?.surveyCount ?: 0,
                    assetCount = meta?.assetCount ?: 0
                )
                onProgress(1f)
                DecodedPortableBackup(
                    formatVersion = dec.formatVersion,
                    manifest = manifest,
                    storeJsonBytes = dec.payloadBytes,
                    attachmentsById = emptyMap(),
                    containerSha256 = sha,
                    verifiedAttachmentIds = emptySet(),
                    verifiedAttachmentSha256ById = emptyMap()
                )
            }
            else -> error("Not a valid LAN Audit encrypted backup file (unrecognised header).")
        }
    }

    private fun readLab4Body(
        dis: DataInputStream,
        countingIn: DigestingInputStream,
        digest: MessageDigest,
        passphrase: CharArray,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
        onAttachmentVerified: ((id: String, sha256: String, bytes: ByteArray) -> Unit)?
    ): DecodedPortableBackup {
        val iterations = dis.readInt()
        require(iterations in 10_000..1_000_000) { "Unsupported KDF iteration count ($iterations)." }
        val saltLen = dis.readInt()
        require(saltLen in 8..64) { "Invalid backup salt length." }
        val salt = ByteArray(saltLen).also { dis.readFully(it) }
        val nonceLen = dis.readInt()
        require(nonceLen == NONCE_BYTES) { "Invalid backup nonce length." }
        val baseNonce = ByteArray(nonceLen).also { dis.readFully(it) }

        val key = deriveKey(passphrase, salt, iterations)
        val aeadIn = ChunkedAeadReader(dis, key, baseNonce)

        if (isCancelled()) throw InterruptedException("Restore cancelled by user.")
        val manifestLen = aeadIn.readInt()
        require(manifestLen in 2..2 * 1024 * 1024) { "Corrupted backup manifest size." }
        val manifestBytes = aeadIn.readExact(manifestLen)
        val manifest = json.decodeFromString<PortableBackupManifest>(String(manifestBytes, Charsets.UTF_8))

        require(manifest.formatVersion == 4) { "Unsupported LAB4 manifest version (${manifest.formatVersion})." }
        require(manifest.attachments.size <= MAX_ATTACHMENT_ENTRIES) { "Archive exceeds maximum attachment count." }

        // C3: Validate total declared plaintext size BEFORE allocating store or attachment buffers!
        val expectedMetaById = LinkedHashMap<String, BackupAttachmentManifestEntry>()
        var declaredTotalBytes = manifest.storeJsonByteLength.toLong()
        require(manifest.storeJsonByteLength in 2..MAX_STORE_JSON_BYTES) {
            "Declared store JSON length exceeds safety limit."
        }
        for (entry in manifest.attachments) {
            require(EncryptedAttachmentStore.isValidAttachmentId(entry.attachmentId)) {
                "Backup manifest contains unsafe attachment ID '${entry.attachmentId}'."
            }
            require(!expectedMetaById.containsKey(entry.attachmentId)) {
                "Backup manifest contains duplicate attachment ID '${entry.attachmentId}'."
            }
            require(entry.byteLength in 1..MAX_SINGLE_ATTACHMENT_BYTES) {
                "Backup manifest attachment '${entry.attachmentId}' exceeds size limit."
            }
            declaredTotalBytes += entry.byteLength.toLong()
            require(declaredTotalBytes <= MAX_TOTAL_PLAINTEXT_BYTES) {
                "Archive total declared size exceeds ${MAX_TOTAL_PLAINTEXT_BYTES / (1024 * 1024)} MB safety limit."
            }
            expectedMetaById[entry.attachmentId] = entry
        }

        if (isCancelled()) throw InterruptedException("Restore cancelled by user.")
        val storeLen = aeadIn.readInt()
        require(storeLen in 2..MAX_STORE_JSON_BYTES && storeLen == manifest.storeJsonByteLength) {
            "Store JSON length mismatch or exceeds safety limit."
        }
        val storeBytes = aeadIn.readExact(storeLen)
        require(EncryptedAttachmentStore.sha256Hex(storeBytes) == manifest.storeJsonSha256) {
            "Store JSON SHA-256 verification failed."
        }

        val attCount = aeadIn.readInt()
        require(attCount == manifest.attachments.size) {
            "Attachment count mismatch (expected ${manifest.attachments.size}, found $attCount)."
        }

        val retainInMemory = (onAttachmentVerified == null)
        val attachmentsMap = LinkedHashMap<String, ByteArray>(if (retainInMemory) attCount else 0)
        val verifiedIds = LinkedHashSet<String>(attCount)
        val verifiedHashes = LinkedHashMap<String, String>(attCount)
        for (i in 0 until attCount) {
            if (isCancelled()) throw InterruptedException("Restore cancelled by user.")
            val idLen = aeadIn.readInt()
            require(idLen in 1..128) { "Invalid attachment ID length." }
            val id = String(aeadIn.readExact(idLen), Charsets.UTF_8)
            require(EncryptedAttachmentStore.isValidAttachmentId(id)) { "Unsafe attachment ID '$id' in archive." }
            require(verifiedIds.add(id)) { "Duplicate attachment '$id' in archive." }
            val expectedMeta = requireNotNull(expectedMetaById[id]) { "Unexpected undeclared attachment '$id'." }

            val dataLen = aeadIn.readInt()
            require(dataLen == expectedMeta.byteLength && dataLen in 1..MAX_SINGLE_ATTACHMENT_BYTES) {
                "Attachment '$id' size mismatch or out of bounds."
            }
            val data = aeadIn.readExact(dataLen)
            val actualHash = EncryptedAttachmentStore.sha256Hex(data)
            require(actualHash == expectedMeta.sha256) {
                "Attachment '$id' integrity checksum failed."
            }
            verifiedHashes[id] = actualHash
            if (onAttachmentVerified != null) {
                onAttachmentVerified(id, actualHash, data)
            } else {
                attachmentsMap[id] = data
            }
            onProgress((i + 1).toFloat() / (attCount + 1).toFloat())
        }

        require(verifiedIds.size == expectedMetaById.size) { "One or more declared attachments are missing." }
        aeadIn.verifyCleanEof()

        // Ensure no unexpected unauthenticated trailing bytes remain after the final chunk
        val extraByte = countingIn.read()
        require(extraByte == -1) { "Unexpected trailing bytes after authenticated end of backup archive." }

        val containerSha = digest.digest().joinToString("") { "%02x".format(it) }
        onProgress(1f)
        return DecodedPortableBackup(
            formatVersion = 4,
            manifest = manifest,
            storeJsonBytes = storeBytes,
            attachmentsById = attachmentsMap,
            containerSha256 = containerSha,
            verifiedAttachmentIds = verifiedIds,
            verifiedAttachmentSha256ById = verifiedHashes
        )
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    private fun chunkNonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        val n = baseNonce.copyOf()
        n[8] = (n[8].toInt() xor ((chunkIndex ushr 24) and 0xFF)).toByte()
        n[9] = (n[9].toInt() xor ((chunkIndex ushr 16) and 0xFF)).toByte()
        n[10] = (n[10].toInt() xor ((chunkIndex ushr 8) and 0xFF)).toByte()
        n[11] = (n[11].toInt() xor (chunkIndex and 0xFF)).toByte()
        return n
    }

    private fun chunkAad(chunkIndex: Int, isFinal: Boolean): ByteArray {
        return ByteBuffer.allocate(9)
            .put(MAGIC_LAB4)
            .putInt(chunkIndex)
            .put(if (isFinal) 1.toByte() else 0.toByte())
            .array()
    }

    private fun readBoundedRemaining(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            require(total <= maxBytes) { "Legacy backup exceeds safety size limit ($maxBytes bytes)." }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private class DigestingInputStream(
        private val delegate: InputStream,
        private val md: MessageDigest
    ) : InputStream() {
        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) md.update(b.toByte())
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) md.update(b, off, n)
            return n
        }
    }

    private class ChunkedAeadWriter(
        private val dos: DataOutputStream,
        private val key: SecretKeySpec,
        private val baseNonce: ByteArray
    ) : AutoCloseable {
        private val buffer = ByteArray(CHUNK_PLAIN_SIZE)
        private var pos = 0
        private var chunkIndex = 0
        private var totalPlainWritten = 0L
        private var finished = false

        fun writeInt(v: Int) {
            val b = ByteBuffer.allocate(4).putInt(v).array()
            writeBytes(b)
        }

        fun writeBytes(data: ByteArray) {
            var off = 0
            while (off < data.size) {
                val space = CHUNK_PLAIN_SIZE - pos
                val take = minOf(space, data.size - off)
                System.arraycopy(data, off, buffer, pos, take)
                pos += take
                off += take
                totalPlainWritten += take
                require(totalPlainWritten <= MAX_TOTAL_PLAINTEXT_BYTES) {
                    "Backup plaintext exceeds ${MAX_TOTAL_PLAINTEXT_BYTES / (1024 * 1024)} MB safety limit."
                }
                if (pos == CHUNK_PLAIN_SIZE) {
                    flushChunk(isFinal = false)
                }
            }
        }

        fun finish() {
            if (!finished) {
                flushChunk(isFinal = true)
                finished = true
            }
        }

        private fun flushChunk(isFinal: Boolean) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val nonce = chunkNonce(baseNonce, chunkIndex)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            cipher.updateAAD(chunkAad(chunkIndex, isFinal))
            val ct = cipher.doFinal(buffer, 0, pos)
            dos.writeByte(if (isFinal) 1 else 0)
            dos.writeInt(ct.size)
            dos.write(ct)
            pos = 0
            chunkIndex++
        }

        override fun close() {
            if (!finished) {
                // Only finalize on explicit finish(); abort leaves stream incomplete so reader rejects truncation
            }
        }
    }

    private class ChunkedAeadReader(
        private val dis: DataInputStream,
        private val key: SecretKeySpec,
        private val baseNonce: ByteArray
    ) {
        private var currentPlain: ByteArray = ByteArray(0)
        private var pos = 0
        private var chunkIndex = 0
        private var sawFinalChunk = false
        private var totalPlainRead = 0L

        fun readInt(): Int {
            val b = readExact(4)
            return ByteBuffer.wrap(b).int
        }

        fun readExact(len: Int): ByteArray {
            val out = ByteArray(len)
            var off = 0
            while (off < len) {
                if (pos >= currentPlain.size) {
                    if (sawFinalChunk) throw EOFException("Unexpected end of backup stream (truncated payload).")
                    readNextChunk()
                }
                val avail = currentPlain.size - pos
                val take = minOf(avail, len - off)
                System.arraycopy(currentPlain, pos, out, off, take)
                pos += take
                off += take
            }
            return out
        }

        fun verifyCleanEof() {
            require(pos == currentPlain.size) { "Backup stream has unconsumed trailing data inside frame." }
            if (!sawFinalChunk) {
                readNextChunk()
                require(sawFinalChunk && currentPlain.isEmpty()) { "Backup stream truncated before authenticated final chunk." }
            }
        }

        private fun readNextChunk() {
            val finalFlag = dis.readUnsignedByte()
            require(finalFlag == 0 || finalFlag == 1) { "Corrupted chunk finality marker." }
            val isFinal = finalFlag == 1
            val ctLen = dis.readInt()
            require(ctLen in 16..(CHUNK_PLAIN_SIZE + 16)) { "Corrupted chunk ciphertext length ($ctLen)." }
            val ct = ByteArray(ctLen).also { dis.readFully(it) }

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val nonce = chunkNonce(baseNonce, chunkIndex)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            cipher.updateAAD(chunkAad(chunkIndex, isFinal))
            currentPlain = cipher.doFinal(ct)
            pos = 0
            chunkIndex++
            sawFinalChunk = isFinal
            totalPlainRead += currentPlain.size
            require(totalPlainRead <= MAX_TOTAL_PLAINTEXT_BYTES) {
                "Decoded backup exceeds ${MAX_TOTAL_PLAINTEXT_BYTES / (1024 * 1024)} MB safety limit."
            }
        }
    }
}
