package com.lanaudit.app.security

import com.lanaudit.app.model.PersistedAuditStore
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class StagedAttachment(
    val attachmentId: String,
    val stagedFile: File,
    val finalFile: File,
    val plaintextSha256: String,
    val plaintextSizeBytes: Int
)

/**
 * Recoverable Stage -> Verify -> Promote -> Retire encrypted local attachment store (F2 fix).
 *
 * Guarantees:
 * - Validated opaque IDs strictly matching `^att_[0-9a-f]{32}$` (zero path traversal).
 * - Bounded payload size (<= 8 MB) before encryption or decoding.
 * - Never writes plaintext fallback to storage.
 * - Stages to `*.lae.stage` with `fd.sync()`, verifies decrypt + SHA-256 read-back before promotion,
 *   and ONLY retires replaced/deleted files AFTER the durable DB commit succeeds AND no live record
 *   or recovery store still references the ID.
 * - Cleans abandoned `*.stage` files safely on startup.
 */
class EncryptedAttachmentStore(
    private val baseDir: File,
    private val crypto: StoreCryptoEngine = EncryptedStoreCipher
) {
    companion object {
        const val MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024 // 8 MB safety bound
        val VALID_ID_REGEX = Regex("^att_[0-9a-f]{32}$")

        fun isValidAttachmentId(id: String?): Boolean =
            !id.isNullOrBlank() && VALID_ID_REGEX.matches(id)

        fun generateFreshOpaqueId(): String =
            "att_${UUID.randomUUID().toString().replace("-", "").lowercase()}"

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun collectReferencedIds(store: PersistedAuditStore?): Set<String> {
            if (store == null) return emptySet()
            val ids = mutableSetOf<String>()
            store.personalAssets.forEach { a ->
                a.photoAttachmentId?.takeIf { isValidAttachmentId(it) }?.let(ids::add)
                a.receiptAttachmentId?.takeIf { isValidAttachmentId(it) }?.let(ids::add)
            }
            store.surveyProperties.forEach { p ->
                p.floors.forEach { f ->
                    f.floorPlanAttachmentId?.takeIf { isValidAttachmentId(it) }?.let(ids::add)
                }
            }
            return ids
        }

        /**
         * Remaps attachment references consistently across PersonalAssets and SurveyFloors
         * when a same-ID collision requires staging incoming content under a fresh immutable ID (C2).
         */
        fun remapStoreAttachmentReferences(
            store: PersistedAuditStore,
            idRemap: Map<String, String>
        ): PersistedAuditStore {
            if (idRemap.isEmpty()) return store
            return store.copy(
                personalAssets = store.personalAssets.map { a ->
                    a.copy(
                        photoAttachmentId = a.photoAttachmentId?.let { idRemap[it] ?: it },
                        receiptAttachmentId = a.receiptAttachmentId?.let { idRemap[it] ?: it }
                    )
                },
                surveyProperties = store.surveyProperties.map { p ->
                    p.copy(
                        floors = p.floors.map { f ->
                            f.copy(floorPlanAttachmentId = f.floorPlanAttachmentId?.let { idRemap[it] ?: it })
                        }
                    )
                }
            )
        }

        /**
         * Strips attachment references whose IDs are NOT in [availableIds] so incomplete/legacy
         * merges never present dangling links as recovered attachments (C1).
         */
        fun stripUnavailableAttachmentReferences(
            store: PersistedAuditStore,
            availableIds: Set<String>
        ): PersistedAuditStore {
            return store.copy(
                personalAssets = store.personalAssets.map { a ->
                    a.copy(
                        photoAttachmentId = a.photoAttachmentId?.takeIf { it in availableIds },
                        receiptAttachmentId = a.receiptAttachmentId?.takeIf { it in availableIds }
                    )
                },
                surveyProperties = store.surveyProperties.map { p ->
                    p.copy(
                        floors = p.floors.map { f ->
                            f.copy(floorPlanAttachmentId = f.floorPlanAttachmentId?.takeIf { it in availableIds })
                        }
                    )
                }
            )
        }
    }

    private val attachmentsDir: File get() = File(baseDir, "attachments")
    private val previewStageRootDir: File get() = File(attachmentsDir, "preview_stage")

    /**
     * Step 1 & 2 of F2: Encrypt to `.stage`, sync to disk, read back, decrypt, and verify SHA-256.
     * Does NOT delete any previous attachment!
     */
    fun stageAndVerifyEncryptedAttachment(
        rawBytes: ByteArray,
        preferredId: String? = null
    ): Result<StagedAttachment> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Cannot save an empty attachment."))
        }
        if (rawBytes.size > MAX_ATTACHMENT_BYTES) {
            return Result.failure(IllegalArgumentException("Attachment exceeds ${MAX_ATTACHMENT_BYTES / (1024 * 1024)} MB safety limit."))
        }
        val attachmentId = if (preferredId != null && isValidAttachmentId(preferredId)) {
            preferredId
        } else {
            "att_${UUID.randomUUID().toString().replace("-", "").lowercase()}"
        }
        val expectedHash = sha256Hex(rawBytes)

        return when (val enc = crypto.encrypt(rawBytes)) {
            is EncryptedStoreCipher.CryptoWriteResult.Success -> {
                runCatching {
                    if (!attachmentsDir.exists() && !attachmentsDir.mkdirs()) {
                        error("Unable to create private attachments directory.")
                    }
                    val stageFile = File(attachmentsDir, "$attachmentId.${UUID.randomUUID().toString().take(8)}.lae.stage")
                    val finalFile = File(attachmentsDir, "$attachmentId.lae")
                    try {
                        FileOutputStream(stageFile).use { fos ->
                            fos.write(enc.envelope)
                            fos.flush()
                            fos.fd.sync()
                        }
                        require(stageFile.length() == enc.envelope.size.toLong()) {
                            "Staged attachment write was truncated."
                        }
                        // Read-back verification: decrypt and verify exact SHA-256
                        val verifyBytes = stageFile.readBytes()
                        val dec = crypto.decrypt(verifyBytes)
                        require(dec is EncryptedStoreCipher.DecryptionOutcome.Success) {
                            "Staged attachment failed decryption verification ($dec)."
                        }
                        require(sha256Hex(dec.plaintext) == expectedHash) {
                            "Staged attachment SHA-256 mismatch after read-back."
                        }
                        StagedAttachment(
                            attachmentId = attachmentId,
                            stagedFile = stageFile,
                            finalFile = finalFile,
                            plaintextSha256 = expectedHash,
                            plaintextSizeBytes = rawBytes.size
                        )
                    } catch (t: Throwable) {
                        runCatching { stageFile.delete() }
                        throw t
                    }
                }
            }
            is EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable ->
                Result.failure(IllegalStateException("Android Keystore unavailable; attachment not saved unencrypted (${enc.reason})."))
            is EncryptedStoreCipher.CryptoWriteResult.KeyInvalidated ->
                Result.failure(IllegalStateException("Keystore key permanently invalidated; attachment not saved (${enc.reason})."))
            is EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure ->
                Result.failure(IllegalStateException("Temporary encryption error; attachment not saved (${enc.reason})."))
        }
    }

    /**
     * Promotes a verified staged attachment to its final `.lae` path before DB metadata commit.
     * C2 IMMUTABILITY INVARIANT: NEVER deletes or overwrites an existing final `.lae` file!
     * If an attachment ID already exists with different bytes, callers MUST stage under a fresh ID.
     */
    fun promoteStagedAttachment(staged: StagedAttachment): Result<String> = runCatching {
        require(staged.stagedFile.exists()) { "Staged attachment file no longer exists." }
        require(!staged.finalFile.exists()) {
            "Immutable attachment store refused in-place overwrite of existing ID '${staged.attachmentId}'."
        }
        if (!staged.stagedFile.renameTo(staged.finalFile)) {
            staged.stagedFile.copyTo(staged.finalFile, overwrite = false)
            staged.stagedFile.delete()
        }
        require(staged.finalFile.exists() && staged.finalFile.length() > 0L) {
            "Failed to promote verified attachment into private storage."
        }
        staged.attachmentId
    }.onFailure {
        runCatching { staged.stagedFile.delete() }
    }

    fun abortStaged(staged: StagedAttachment) {
        runCatching { if (staged.stagedFile.exists()) staged.stagedFile.delete() }
    }

    fun abortPromotedAttachment(attachmentId: String) {
        if (!isValidAttachmentId(attachmentId)) return
        runCatching {
            val f = File(attachmentsDir, "$attachmentId.lae")
            if (f.exists()) f.delete()
        }
    }

    /**
     * Convenience wrapper retained for legacy callers/tests (stages + verifies + promotes).
     */
    fun saveEncryptedAttachment(rawBytes: ByteArray): Result<String> {
        val staged = stageAndVerifyEncryptedAttachment(rawBytes).getOrElse { return Result.failure(it) }
        return promoteStagedAttachment(staged)
    }

    fun loadDecryptedAttachment(attachmentId: String): Result<ByteArray> {
        if (!isValidAttachmentId(attachmentId)) {
            return Result.failure(IllegalArgumentException("Invalid opaque attachment identifier."))
        }
        val file = File(attachmentsDir, "$attachmentId.lae")
        if (!file.exists()) {
            return Result.failure(IllegalStateException("Encrypted attachment not found."))
        }
        if (file.length() > MAX_ATTACHMENT_BYTES + 1024L * 1024L) {
            return Result.failure(IllegalStateException("Encrypted attachment exceeds safety size bound."))
        }
        val raw = runCatching { file.readBytes() }.getOrElse { return Result.failure(it) }
        return when (val dec = crypto.decrypt(raw)) {
            is EncryptedStoreCipher.DecryptionOutcome.Success -> {
                if (dec.plaintext.size > MAX_ATTACHMENT_BYTES) {
                    Result.failure(IllegalStateException("Decrypted attachment exceeds safety size bound."))
                } else {
                    Result.success(dec.plaintext)
                }
            }
            is EncryptedStoreCipher.DecryptionOutcome.KeyInvalidated -> Result.failure(IllegalStateException(dec.reason))
            is EncryptedStoreCipher.DecryptionOutcome.TemporaryFailure -> Result.failure(IllegalStateException(dec.reason))
            is EncryptedStoreCipher.DecryptionOutcome.FormatError -> Result.failure(IllegalStateException(dec.reason))
        }
    }

    /**
     * Decrypts a single attachment to compute `(sha256, byteLength)` and releases the buffer immediately
     * without caching multiple files in heap memory (C1 + C3).
     */
    fun readDecryptedMetadata(attachmentId: String): Result<Pair<String, Int>> {
        return loadDecryptedAttachment(attachmentId).map { bytes ->
            sha256Hex(bytes) to bytes.size
        }
    }

    fun verifyAttachmentSha256(attachmentId: String, expectedSha256: String): Boolean {
        val meta = readDecryptedMetadata(attachmentId).getOrNull() ?: return false
        return meta.first.equals(expectedSha256, ignoreCase = true)
    }

    fun encryptedFileSizeBytes(attachmentId: String): Long? {
        if (!isValidAttachmentId(attachmentId)) return null
        val f = File(attachmentsDir, "$attachmentId.lae")
        return if (f.exists()) f.length() else null
    }

    /**
     * Stages an incoming backup attachment encrypted on disk under `attachments/preview_stage/<token>/`
     * so previews never retain decrypted attachment byte arrays in RAM (C3).
     */
    fun stageEncryptedPreviewAttachment(
        previewToken: String,
        attachmentId: String,
        rawBytes: ByteArray
    ): Result<File> {
        if (!isValidAttachmentId(attachmentId)) {
            return Result.failure(IllegalArgumentException("Invalid attachment ID '$attachmentId'."))
        }
        if (rawBytes.isEmpty() || rawBytes.size > MAX_ATTACHMENT_BYTES) {
            return Result.failure(IllegalArgumentException("Preview attachment '$attachmentId' out of size bounds."))
        }
        val safeToken = previewToken.replace(Regex("[^a-zA-Z0-9_-]"), "")
        require(safeToken.isNotBlank()) { "Invalid preview staging token." }
        return when (val enc = crypto.encrypt(rawBytes)) {
            is EncryptedStoreCipher.CryptoWriteResult.Success -> runCatching {
                val dir = File(previewStageRootDir, safeToken)
                if (!dir.exists() && !dir.mkdirs()) error("Unable to create encrypted preview staging directory.")
                val target = File(dir, "$attachmentId.lae.preview")
                FileOutputStream(target).use { fos ->
                    fos.write(enc.envelope)
                    fos.flush()
                    fos.fd.sync()
                }
                target
            }
            is EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable ->
                Result.failure(IllegalStateException("Keystore unavailable while staging preview (${enc.reason})."))
            is EncryptedStoreCipher.CryptoWriteResult.KeyInvalidated ->
                Result.failure(IllegalStateException("Keystore key invalidated while staging preview (${enc.reason})."))
            is EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure ->
                Result.failure(IllegalStateException("Temporary encryption error while staging preview (${enc.reason})."))
        }
    }

    fun readEncryptedPreviewAttachment(previewToken: String, attachmentId: String): Result<ByteArray> {
        if (!isValidAttachmentId(attachmentId)) {
            return Result.failure(IllegalArgumentException("Invalid attachment ID."))
        }
        val safeToken = previewToken.replace(Regex("[^a-zA-Z0-9_-]"), "")
        val f = File(File(previewStageRootDir, safeToken), "$attachmentId.lae.preview")
        if (!f.exists()) return Result.failure(IllegalStateException("Staged preview attachment '$attachmentId' not found."))
        val raw = runCatching { f.readBytes() }.getOrElse { return Result.failure(it) }
        return when (val dec = crypto.decrypt(raw)) {
            is EncryptedStoreCipher.DecryptionOutcome.Success -> Result.success(dec.plaintext)
            is EncryptedStoreCipher.DecryptionOutcome.KeyInvalidated -> Result.failure(IllegalStateException(dec.reason))
            is EncryptedStoreCipher.DecryptionOutcome.TemporaryFailure -> Result.failure(IllegalStateException(dec.reason))
            is EncryptedStoreCipher.DecryptionOutcome.FormatError -> Result.failure(IllegalStateException(dec.reason))
        }
    }

    fun cleanupPreviewStaging(previewToken: String? = null) {
        runCatching {
            if (previewToken.isNullOrBlank()) {
                if (previewStageRootDir.exists()) previewStageRootDir.deleteRecursively()
            } else {
                val safeToken = previewToken.replace(Regex("[^a-zA-Z0-9_-]"), "")
                val dir = File(previewStageRootDir, safeToken)
                if (dir.exists()) dir.deleteRecursively()
            }
        }
    }

    fun existsAttachment(attachmentId: String): Boolean {
        if (!isValidAttachmentId(attachmentId)) return false
        return File(attachmentsDir, "$attachmentId.lae").exists()
    }

    fun deleteAttachment(attachmentId: String?): Boolean {
        if (attachmentId.isNullOrBlank()) return true
        if (!isValidAttachmentId(attachmentId)) return false
        val file = File(attachmentsDir, "$attachmentId.lae")
        return if (file.exists()) file.delete() else true
    }

    /**
     * Safe retirement: deletes ONLY `*.lae` files NOT referenced by any retained ID set
     * (live committed store + recovery backup copy + active staged transactions),
     * plus removes abandoned `*.stage` files on startup.
     */
    fun retireUnreferencedAttachments(
        protectedIds: Set<String>,
        deleteAbandonedStageFiles: Boolean = true
    ): Int {
        if (!attachmentsDir.exists()) return 0
        var removed = 0
        attachmentsDir.listFiles().orEmpty().forEach { f ->
            if (!f.isFile) return@forEach
            when {
                deleteAbandonedStageFiles && f.name.endsWith(".stage") -> {
                    if (runCatching { f.delete() }.getOrDefault(false)) removed++
                }
                f.name.endsWith(".lae") -> {
                    val id = f.name.removeSuffix(".lae")
                    if (id !in protectedIds) {
                        if (runCatching { f.delete() }.getOrDefault(false)) removed++
                    }
                }
            }
        }
        return removed
    }

    fun cleanupAbandonedStageFiles(): Int {
        if (!attachmentsDir.exists()) return 0
        var removed = 0
        attachmentsDir.listFiles().orEmpty().forEach { f ->
            if (f.isFile && f.name.endsWith(".stage")) {
                if (runCatching { f.delete() }.getOrDefault(false)) removed++
            }
        }
        return removed
    }

    fun deleteAllAttachments(): Boolean {
        if (!attachmentsDir.exists()) return true
        var allDeleted = true
        attachmentsDir.listFiles().orEmpty().forEach { f ->
            val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
            if (!ok) allDeleted = false
        }
        return allDeleted
    }

    fun countAttachments(): Int {
        if (!attachmentsDir.exists()) return 0
        return attachmentsDir.listFiles()?.count { it.isFile && it.name.endsWith(".lae") } ?: 0
    }

    fun totalAttachmentsSizeBytes(): Long {
        if (!attachmentsDir.exists()) return 0L
        return attachmentsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".lae") }?.sumOf { it.length() } ?: 0L
    }
}
