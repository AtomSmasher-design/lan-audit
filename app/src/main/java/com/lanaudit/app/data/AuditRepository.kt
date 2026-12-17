package com.lanaudit.app.data

import android.content.Context
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.LanAuditApp
import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.AuditTimelineEvent
import com.lanaudit.app.model.BackupDeliveryState
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.DashboardPreferences
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.FaultFinderReport
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.IncidentRecord
import com.lanaudit.app.model.IpAllocationNote
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.NotificationEventItem
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.PersonalAsset
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.RouterIdentityKey
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.RouterVerificationRecord
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.StorageErrorKind
import com.lanaudit.app.model.StorageHealthState
import com.lanaudit.app.model.SurveyProperty
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.model.VirtualFloorWall
import com.lanaudit.app.model.VpnConnectionEvent
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.model.WifiRoamingEvent
import com.lanaudit.app.model.WifiSamplePoint
import com.lanaudit.app.security.BackupAttachmentManifestEntry
import com.lanaudit.app.security.BackupMetadataHeader
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.EncryptedStoreCipher
import com.lanaudit.app.security.PortableBackupContainer
import com.lanaudit.app.security.PortableBackupManifest
import com.lanaudit.app.security.StagedAttachment
import com.lanaudit.app.security.StoreCryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

interface AtomicFileBackend {
    fun exists(file: File): Boolean
    fun length(file: File): Long
    fun readBytes(file: File): Result<ByteArray>
    fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit>
    fun copyFile(src: File, dst: File): Result<Unit>
    fun deleteFile(file: File): Result<Boolean>
}

object DefaultAtomicFileBackend : AtomicFileBackend {
    override fun exists(file: File): Boolean = file.exists()
    override fun length(file: File): Long = if (file.exists()) file.length() else 0L
    override fun readBytes(file: File): Result<ByteArray> = runCatching { file.readBytes() }

    override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val temp = File(parent, "${target.name}.${UUID.randomUUID()}.tmp")
        return runCatching {
            FileOutputStream(temp).use { fos ->
                fos.write(data)
                fos.flush()
                fos.fd.sync()
            }
            require(temp.length() == data.size.toLong()) { "Temporary file write size mismatch." }

            if (previousBackup != null && target.exists() && target.length() > 0L) {
                val backupTmp = File(parent, "${previousBackup.name}.tmp")
                target.copyTo(backupTmp, overwrite = true)
                if (!backupTmp.renameTo(previousBackup)) {
                    target.copyTo(previousBackup, overwrite = true)
                    backupTmp.delete()
                }
            }

            if (!temp.renameTo(target)) {
                if (target.exists()) {
                    require(target.delete()) { "Unable to replace existing encrypted store file." }
                }
                require(temp.renameTo(target)) { "Unable to move verified encrypted temp file into place." }
            }
        }.onFailure {
            runCatching { temp.delete() }
        }
    }

    override fun copyFile(src: File, dst: File): Result<Unit> = runCatching {
        src.copyTo(dst, overwrite = true)
    }

    override fun deleteFile(file: File): Result<Boolean> = runCatching {
        if (!file.exists()) true else file.delete()
    }
}

data class SelectiveBackupOptions(
    val includeProfilesAndBaselines: Boolean = true,
    val includeDevicePrefs: Boolean = true,
    val includeHistoryAndTimeline: Boolean = true,
    val includeOutagesAndVpn: Boolean = true,
    val includeSurveysAndWifi: Boolean = true,
    val includeAssets: Boolean = true,
    val includeMaintenanceAndBroadband: Boolean = true,
    val includePowerAndPrefs: Boolean = true
) {
    val isSelective: Boolean
        get() = !includeProfilesAndBaselines ||
            !includeDevicePrefs ||
            !includeHistoryAndTimeline ||
            !includeOutagesAndVpn ||
            !includeSurveysAndWifi ||
            !includeAssets ||
            !includeMaintenanceAndBroadband ||
            !includePowerAndPrefs
}

data class BackupPreviewResult(
    val formatVersion: Int,
    val metadata: BackupMetadataHeader?,
    val profileCount: Int,
    val auditCount: Int,
    val deviceCount: Int,
    val surveyCount: Int,
    val assetCount: Int = 0,
    val outageCount: Int = 0,
    val maintenanceCount: Int = 0,
    val store: PersistedAuditStore
)

data class CommittedStoreSnapshot(
    val store: PersistedAuditStore = PersistedAuditStore(),
    val revision: Long = 0L,
    val epoch: Long = 0L,
    val storageHealth: StorageHealthState = StorageHealthState.ENCRYPTED_KEYSTORE,
    val storageWarning: String? = null,
    val memoryOnlyMode: Boolean = false,
    val persistenceBlocked: Boolean = false
)

/**
 * Single process-wide encrypted source of truth (F1–F5 & Defect 001/004/005 fixes):
 * - Application-scoped singleton via [getInstance] shared by ViewModel, NetworkMonitorService, imports, and jobs.
 * - Serialised read-modify-write transactions via single Mutex with monotonic revision & destructive epoch gating.
 * - Observable [storeFlow] publishes every committed state cleanly to all subscribers.
 * - Stale queued operations from before restore/delete/reset are rejected cleanly (no resurrected records).
 * - Memory-only mode uses an isolated overlay and NEVER alters durable files or attachments on disk.
 * - Attachments use recoverable Stage -> Verify -> Promote -> Commit -> Retire ordering (F2).
 * - Portable LAB4 backups include referenced binary attachments with SHA-256 verification (F4),
 *   safe merge-by-default bound preview restore (F3), and post-delivery verification timestamps (F5).
 */
class AuditRepository(
    private val storageDir: File,
    private val crypto: StoreCryptoEngine = EncryptedStoreCipher,
    private val files: AtomicFileBackend = DefaultAtomicFileBackend
) {
    companion object {
        @Volatile
        private var fallbackInstance: AuditRepository? = null

        fun getInstance(context: Context): AuditRepository {
            val app = context.applicationContext
            if (app is LanAuditApp) return app.auditRepository
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: AuditRepository(app.filesDir).also { fallbackInstance = it }
            }
        }
    }

    constructor(context: Context) : this(context.filesDir)

    private val encryptedStoreFile = File(storageDir, "lan_audit_store_v2.enc")
    private val previousGoodFile = File(storageDir, "lan_audit_store_v2.enc.prev")
    private val preRestoreRollbackFile = File(storageDir, "lan_audit_store_v2.pre_restore.bak")
    private val restoreJournalFile = File(storageDir, "restore_txn.journal")
    private val legacyV1File = File(storageDir, "lan_audit_store.json")
    private val quarantinedFile = File(storageDir, "lan_audit_store_v2.quarantined.bak")
    val attachmentStore = EncryptedAttachmentStore(storageDir, crypto)
    private val mutex = Mutex()

    @Volatile
    private var monitoringDrainHook: (suspend () -> Unit)? = null

    fun registerMonitoringDrainHook(hook: (suspend () -> Unit)?) {
        monitoringDrainHook = hook
    }

    /**
     * C4: Atomically advances the destructive epoch and awaits any registered active monitoring
     * session to drain/cancel before destructive resets or restores proceed.
     */
    suspend fun invalidateAndDrainMonitoring() {
        destructiveEpochCounter.incrementAndGet()
        monitoringDrainHook?.let { hook -> runCatching { hook() } }
    }

    val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private var cachedStore: PersistedAuditStore? = null
    private var memoryOverlayStore: PersistedAuditStore? = null

    private val destructiveEpochCounter = AtomicLong(1L)
    private var revisionCounter: Long = 0L

    val currentEpoch: Long get() = destructiveEpochCounter.get()
    val currentRevision: Long get() = revisionCounter

    private val _storeFlow = MutableStateFlow(CommittedStoreSnapshot())
    val storeFlow: StateFlow<CommittedStoreSnapshot> = _storeFlow.asStateFlow()

    @Volatile
    var storageHealth: StorageHealthState = StorageHealthState.ENCRYPTED_KEYSTORE
        private set

    @Volatile
    var storageWarning: String? = null
        private set

    @Volatile
    var memoryOnlyMode: Boolean = false
        private set

    @Volatile
    var lastErrorKind: StorageErrorKind? = null
        private set

    @Volatile
    var persistenceBlockedByCorruption: Boolean = false
        private set

    suspend fun loadStore(): PersistedAuditStore = mutex.withLock {
        if (memoryOnlyMode) {
            return@withLock memoryOverlayStore ?: cachedStore ?: PersistedAuditStore()
        }
        cachedStore?.let { return@withLock it }
        val loaded = loadStoreUnlocked()
        publishSnapshotUnlocked(loaded)
        loaded
    }

    fun enableTemporaryMemoryOnlyMode() {
        memoryOnlyMode = true
        memoryOverlayStore = memoryOverlayStore ?: cachedStore ?: PersistedAuditStore()
        storageHealth = StorageHealthState.MEMORY_ONLY_MODE
        storageWarning = "Temporary memory-only mode enabled. Durable records and attachments on disk will NOT be modified or written unencrypted."
        publishSnapshotUnlocked(memoryOverlayStore!!)
    }

    suspend fun retryEncryptionAndPersistCurrent(): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        val current = if (memoryOnlyMode) (memoryOverlayStore ?: cachedStore ?: PersistedAuditStore()) else (cachedStore ?: PersistedAuditStore())
        memoryOnlyMode = false
        memoryOverlayStore = null
        persistenceBlockedByCorruption = false
        persistUnlocked(current)
    }

    suspend fun cleanupAbandonedStagedAttachments(): Int = withContext(Dispatchers.IO) {
        if (memoryOnlyMode) return@withContext 0
        attachmentStore.cleanupAbandonedStageFiles()
    }

    /**
     * Serialised read-modify-write transaction with optional stale-epoch / stale-revision rejection (F1).
     */
    suspend fun updateStoreResult(
        expectedEpoch: Long? = null,
        expectedRevision: Long? = null,
        transform: (PersistedAuditStore) -> PersistedAuditStore
    ): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        if (expectedEpoch != null && expectedEpoch != destructiveEpochCounter.get()) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.STALE_TRANSACTION_REJECTED,
                message = "Queued write rejected because a destructive reset, restore, or profile change occurred.",
                previousDataPreserved = true
            )
        }
        if (expectedRevision != null && expectedRevision != revisionCounter) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.STALE_TRANSACTION_REJECTED,
                message = "Queued write rejected because the store was updated concurrently.",
                previousDataPreserved = true
            )
        }
        val current = activeStoreUnlocked()
        val candidate = applyRetentionPolicy(
            transform(current).copy(lastSuccessfulSaveEpochMs = System.currentTimeMillis())
        )
        persistUnlocked(candidate)
    }

    suspend fun updateDevicePrefs(
        deviceKey: String,
        expectedEpoch: Long? = null,
        transform: (DeviceUserPrefs) -> DeviceUserPrefs
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        val existing = current.devicePrefs[deviceKey] ?: DeviceUserPrefs()
        val updatedMap = current.devicePrefs.toMutableMap().apply { put(deviceKey, transform(existing)) }
        current.copy(devicePrefs = updatedMap)
    }

    suspend fun deleteDeviceHistory(
        deviceKey: String,
        ipFallback: String? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val updatedPrefs = current.devicePrefs.toMutableMap().apply {
            remove(deviceKey)
            if (ipFallback != null) remove(ipFallback)
        }
        val updatedEvents = current.timelineEvents.filterNot {
            it.deviceKey == deviceKey || (ipFallback != null && it.deviceKey == ipFallback)
        }
        current.copy(devicePrefs = updatedPrefs, timelineEvents = updatedEvents)
    }

    suspend fun addScanHistory(
        entry: ScanHistoryEntry,
        maxEntries: Int = 100
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(scanHistory = (listOf(entry) + current.scanHistory).take(maxEntries))
    }

    suspend fun deleteHistoryEntry(id: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(scanHistory = current.scanHistory.filterNot { it.id == id })
        }

    suspend fun clearHistory(): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current -> current.copy(scanHistory = emptyList()) }

    suspend fun saveNetworkProfile(
        profile: NetworkProfile,
        setActive: Boolean = true
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val filtered = current.networkProfiles.filterNot { it.id == profile.id }
        current.copy(
            networkProfiles = (listOf(profile) + filtered).sortedByDescending { it.updatedAtEpochMs },
            activeProfileId = if (setActive) profile.id else current.activeProfileId
        )
    }

    suspend fun setActiveProfile(profileId: String?): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        val current = activeStoreUnlocked()
        val res = persistUnlocked(current.copy(activeProfileId = profileId, lastSuccessfulSaveEpochMs = System.currentTimeMillis()))
        if (res is PersistenceResult.Success) {
            // Bump epoch on active profile switch so stale profile-bound jobs do not bleed across profiles (F1)
            destructiveEpochCounter.incrementAndGet()
            publishSnapshotUnlocked(res.data)
        }
        res
    }

    suspend fun deleteNetworkProfile(profileId: String): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        val current = activeStoreUnlocked()
        val remaining = current.networkProfiles.filterNot { it.id == profileId }
        val nextActive = if (current.activeProfileId == profileId) remaining.firstOrNull()?.id else current.activeProfileId
        val candidate = current.copy(
            networkProfiles = remaining,
            activeProfileId = nextActive,
            routerVerifications = current.routerVerifications.filterNot { it.profileId == profileId },
            lastSuccessfulSaveEpochMs = System.currentTimeMillis()
        )
        val res = persistUnlocked(candidate)
        if (res is PersistenceResult.Success) {
            destructiveEpochCounter.incrementAndGet()
            publishSnapshotUnlocked(res.data)
        }
        res
    }

    suspend fun updateProfileBaseline(
        profileId: String,
        baseline: NetworkBaseline?
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val now = System.currentTimeMillis()
        val updated = current.networkProfiles.map { profile ->
            if (profile.id == profileId) profile.copy(baseline = baseline, updatedAtEpochMs = now) else profile
        }
        current.copy(networkProfiles = updated)
    }

    suspend fun renameNetworkProfile(
        profileId: String,
        newName: String
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val clean = newName.trim()
        if (clean.isEmpty()) return@updateStoreResult current
        val now = System.currentTimeMillis()
        val updated = current.networkProfiles.map { profile ->
            if (profile.id == profileId) profile.copy(name = clean, updatedAtEpochMs = now) else profile
        }
        current.copy(networkProfiles = updated)
    }

    suspend fun updateScopedRouterVerification(
        profileId: String,
        routerIdentity: RouterIdentityKey,
        checkId: String,
        verified: Boolean,
        confirmIdentityManually: Boolean = false
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val now = System.currentTimeMillis()
        val existing = current.routerVerifications.firstOrNull { rec ->
            rec.profileId == profileId &&
                (
                    (!routerIdentity.gatewayMac.isNullOrBlank() &&
                        rec.routerIdentity.gatewayMac.equals(routerIdentity.gatewayMac, ignoreCase = true)) ||
                        (routerIdentity.gatewayMac.isNullOrBlank() &&
                            rec.routerIdentity.gatewayIp == routerIdentity.gatewayIp &&
                            rec.routerIdentity.ssid.equals(routerIdentity.ssid, ignoreCase = true))
                    )
        }

        val updatedRecord = if (existing != null) {
            val nextIds = existing.checkedIds.toMutableSet().apply {
                if (verified) add(checkId) else remove(checkId)
            }
            val nextTimes = existing.verifiedAtByCheckId.toMutableMap().apply {
                if (verified) put(checkId, now) else remove(checkId)
            }
            existing.copy(
                routerIdentity = routerIdentity,
                checkedIds = nextIds,
                verifiedAtByCheckId = nextTimes,
                migratedRequiresReview = false,
                manualIdentityConfirmed = existing.manualIdentityConfirmed || confirmIdentityManually,
                updatedAtEpochMs = now
            )
        } else {
            RouterVerificationRecord(
                id = UUID.randomUUID().toString(),
                profileId = profileId,
                routerIdentity = routerIdentity,
                checkedIds = if (verified) setOf(checkId) else emptySet(),
                verifiedAtByCheckId = if (verified) mapOf(checkId to now) else emptyMap(),
                migratedRequiresReview = false,
                manualIdentityConfirmed = confirmIdentityManually,
                updatedAtEpochMs = now
            )
        }

        val others = current.routerVerifications.filterNot { it.id == updatedRecord.id }
        current.copy(routerVerifications = listOf(updatedRecord) + others)
    }

    suspend fun confirmRouterVerificationIdentity(
        recordId: String,
        currentIdentity: RouterIdentityKey
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val now = System.currentTimeMillis()
        val updated = current.routerVerifications.map { rec ->
            if (rec.id == recordId) {
                rec.copy(
                    routerIdentity = currentIdentity,
                    migratedRequiresReview = false,
                    manualIdentityConfirmed = true,
                    updatedAtEpochMs = now
                )
            } else rec
        }
        current.copy(routerVerifications = updated)
    }

    suspend fun appendTimelineEvent(
        type: TimelineEventType,
        title: String,
        detail: String,
        networkName: String? = null,
        deviceKey: String? = null,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        val event = AuditTimelineEvent(
            id = UUID.randomUUID().toString(),
            timestampEpochMs = System.currentTimeMillis(),
            type = type,
            networkName = networkName,
            deviceKey = deviceKey,
            title = title,
            detail = detail
        )
        current.copy(timelineEvents = (listOf(event) + current.timelineEvents).take(500))
    }

    suspend fun addSignalSurvey(entry: SignalSurveyEntry): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(signalSurveys = (listOf(entry) + current.signalSurveys).take(200))
        }

    suspend fun deleteSignalSurvey(id: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(signalSurveys = current.signalSurveys.filterNot { it.id == id })
        }

    suspend fun addLatencyResult(result: GatewayLatencyResult): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(latencyHistory = (listOf(result) + current.latencyHistory).take(100))
        }

    suspend fun updatePrivacySettings(
        transform: (AppPrivacySettings) -> AppPrivacySettings
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(privacySettings = transform(current.privacySettings))
    }

    suspend fun updateMonitoringSettings(
        transform: (MonitoringSettings) -> MonitoringSettings
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(monitoringSettings = transform(current.monitoringSettings))
    }

    // ============================================================
    // V3.0 / V3.0.1 REPOSITORY OPERATIONS (F1, F2, F3, F4, F5)
    // ============================================================

    suspend fun updateDashboardPrefs(
        transform: (DashboardPreferences) -> DashboardPreferences
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(dashboardPrefs = transform(current.dashboardPrefs))
    }

    suspend fun addFaultFinderReport(report: FaultFinderReport): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(faultHistory = (listOf(report) + current.faultHistory).take(50))
        }

    suspend fun recordOutageEvent(
        event: OutageEvent,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        val filtered = current.outageEvents.filterNot { it.id == event.id }
        current.copy(outageEvents = (listOf(event) + filtered).take(500))
    }

    suspend fun upsertMonitoringSpan(
        span: MonitoringSessionSpan,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        val filtered = current.monitoringSpans.filterNot { it.id == span.id }
        current.copy(monitoringSpans = (listOf(span) + filtered).take(500))
    }

    suspend fun appendWifiSample(sample: WifiSamplePoint): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val combined = current.wifiSamples + sample
            val bounded = if (combined.size > 5000) combined.takeLast(5000) else combined
            current.copy(wifiSamples = bounded)
        }

    suspend fun addRoamingEvent(
        event: WifiRoamingEvent,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        current.copy(roamingEvents = (listOf(event) + current.roamingEvents).take(200))
    }

    suspend fun saveSurveyProperty(property: SurveyProperty): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val filtered = current.surveyProperties.filterNot { it.id == property.id }
            current.copy(surveyProperties = listOf(property) + filtered)
        }

    /**
     * F2 Fix: Recoverable Stage -> Verify -> Promote -> Commit -> Retire floor plan replacement.
     * Original floor plan is NEVER deleted until the updated metadata commits durably!
     */
    suspend fun attachFloorPlanRecoverable(
        propertyId: String,
        floorId: String,
        imageBytes: ByteArray
    ): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        if (memoryOnlyMode) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.MEMORY_ONLY_WRITE_BLOCKED,
                message = "Cannot store durable encrypted floor plans while temporary memory-only mode is active.",
                previousDataPreserved = true
            )
        }
        val current = activeStoreUnlocked()
        val prop = current.surveyProperties.firstOrNull { it.id == propertyId }
            ?: return@withLock PersistenceResult.Failure(StorageErrorKind.ATTACHMENT_STAGING_FAILED, "Survey property not found.")
        if (prop.floors.none { it.id == floorId }) {
            return@withLock PersistenceResult.Failure(StorageErrorKind.ATTACHMENT_STAGING_FAILED, "Floor not found.")
        }

        // Step 1 & 2: Stage + verify encrypted bytes on disk
        val staged = withContext(Dispatchers.IO) { attachmentStore.stageAndVerifyEncryptedAttachment(imageBytes) }
            .getOrElse { err ->
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.ATTACHMENT_STAGING_FAILED,
                    message = err.message ?: "Failed to stage encrypted floor plan.",
                    previousDataPreserved = true
                )
            }

        // Step 3: Promote staged file to new opaque ID (old ID untouched!)
        val newId = withContext(Dispatchers.IO) { attachmentStore.promoteStagedAttachment(staged) }
            .getOrElse { err ->
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.ATTACHMENT_STAGING_FAILED,
                    message = err.message ?: "Failed to promote staged floor plan.",
                    previousDataPreserved = true
                )
            }

        // Step 4: Commit updated metadata durably
        val updatedProp = prop.copy(
            floors = prop.floors.map { if (it.id == floorId) it.copy(floorPlanAttachmentId = newId) else it }
        )
        val candidate = current.copy(
            surveyProperties = listOf(updatedProp) + current.surveyProperties.filterNot { it.id == propertyId },
            lastSuccessfulSaveEpochMs = System.currentTimeMillis()
        )
        val commitRes = persistUnlocked(candidate)
        if (commitRes is PersistenceResult.Failure) {
            // Roll back ONLY the newly promoted unreferenced file — original floor plan remains intact!
            withContext(Dispatchers.IO) { attachmentStore.abortPromotedAttachment(newId) }
            return@withLock commitRes
        }

        // Step 5: Retire ONLY unreferenced files (protecting both live store & recovery copy!)
        withContext(Dispatchers.IO) { retireOrphanedAttachmentsUnlocked(candidate) }
        commitRes
    }

    /**
     * F2 Fix: Delete metadata durably FIRST; retire unreferenced floor plan files ONLY after commit succeeds!
     */
    suspend fun deleteSurveyProperty(propertyId: String): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        val current = activeStoreUnlocked()
        val candidate = current.copy(
            surveyProperties = current.surveyProperties.filterNot { it.id == propertyId },
            heatmapPoints = current.heatmapPoints.filterNot { it.propertyId == propertyId },
            lastSuccessfulSaveEpochMs = System.currentTimeMillis()
        )
        val res = persistUnlocked(candidate)
        if (res is PersistenceResult.Success && !memoryOnlyMode) {
            withContext(Dispatchers.IO) { retireOrphanedAttachmentsUnlocked(res.data) }
        }
        res
    }

    suspend fun addHeatmapPoint(point: HeatmapPoint): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(heatmapPoints = (listOf(point) + current.heatmapPoints).take(600))
        }

    suspend fun deleteHeatmapPoint(pointId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(heatmapPoints = current.heatmapPoints.filterNot { it.id == pointId })
        }

    suspend fun updateVpnExpectation(expectation: VpnProfileExpectation): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current -> current.copy(vpnExpectation = expectation.copy(manuallySelected = true)) }

    suspend fun addVpnEvent(
        event: VpnConnectionEvent,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        current.copy(vpnEvents = (listOf(event) + current.vpnEvents).take(300))
    }

    suspend fun toggleHandsetGuidedCheck(checkId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val next = current.handsetGuidedCheckIds.toMutableSet().apply {
                if (contains(checkId)) remove(checkId) else add(checkId)
            }
            current.copy(handsetGuidedCheckIds = next)
        }

    suspend fun savePersonalAsset(asset: PersonalAsset): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val filtered = current.personalAssets.filterNot { it.id == asset.id }
            current.copy(personalAssets = (listOf(asset) + filtered).sortedBy { it.name.lowercase() })
        }

    /**
     * F2 Fix: Recoverable Stage -> Verify -> Promote -> Commit -> Retire asset photo/receipt replacement.
     */
    suspend fun attachAssetImageRecoverable(
        assetId: String,
        isReceipt: Boolean,
        imageBytes: ByteArray
    ): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        if (memoryOnlyMode) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.MEMORY_ONLY_WRITE_BLOCKED,
                message = "Cannot store durable encrypted attachments while temporary memory-only mode is active.",
                previousDataPreserved = true
            )
        }
        val current = activeStoreUnlocked()
        val existing = current.personalAssets.firstOrNull { it.id == assetId }
            ?: return@withLock PersistenceResult.Failure(StorageErrorKind.ATTACHMENT_STAGING_FAILED, "Asset not found.")

        val staged = withContext(Dispatchers.IO) { attachmentStore.stageAndVerifyEncryptedAttachment(imageBytes) }
            .getOrElse { err ->
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.ATTACHMENT_STAGING_FAILED,
                    message = err.message ?: "Failed to stage encrypted attachment.",
                    previousDataPreserved = true
                )
            }

        val newId = withContext(Dispatchers.IO) { attachmentStore.promoteStagedAttachment(staged) }
            .getOrElse { err ->
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.ATTACHMENT_STAGING_FAILED,
                    message = err.message ?: "Failed to promote staged attachment.",
                    previousDataPreserved = true
                )
            }

        val updatedAsset = if (isReceipt) existing.copy(receiptAttachmentId = newId) else existing.copy(photoAttachmentId = newId)
        val candidate = current.copy(
            personalAssets = (listOf(updatedAsset) + current.personalAssets.filterNot { it.id == assetId }).sortedBy { it.name.lowercase() },
            lastSuccessfulSaveEpochMs = System.currentTimeMillis()
        )
        val commitRes = persistUnlocked(candidate)
        if (commitRes is PersistenceResult.Failure) {
            withContext(Dispatchers.IO) { attachmentStore.abortPromotedAttachment(newId) }
            return@withLock commitRes
        }

        withContext(Dispatchers.IO) { retireOrphanedAttachmentsUnlocked(candidate) }
        commitRes
    }

    /**
     * F2 Fix: Commit asset metadata removal durably FIRST; retire unreferenced attachment files ONLY after commit!
     */
    suspend fun deletePersonalAsset(assetId: String): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        val current = activeStoreUnlocked()
        val candidate = current.copy(
            personalAssets = current.personalAssets.filterNot { it.id == assetId },
            lastSuccessfulSaveEpochMs = System.currentTimeMillis()
        )
        val res = persistUnlocked(candidate)
        if (res is PersistenceResult.Success && !memoryOnlyMode) {
            withContext(Dispatchers.IO) { retireOrphanedAttachmentsUnlocked(res.data) }
        }
        res
    }

    suspend fun saveRouterMaintenance(record: RouterMaintenanceRecord): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val filtered = current.routerMaintenanceRecords.filterNot { it.id == record.id }
            current.copy(routerMaintenanceRecords = (listOf(record) + filtered).sortedByDescending { it.updatedAtEpochMs })
        }

    suspend fun deleteRouterMaintenance(recordId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(routerMaintenanceRecords = current.routerMaintenanceRecords.filterNot { it.id == recordId })
        }

    suspend fun updateBroadbandAccount(
        transform: (BroadbandAccount) -> BroadbandAccount
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(broadbandAccount = transform(current.broadbandAccount))
    }

    suspend fun savePowerResilience(
        equipment: List<PowerEquipmentItem>,
        batteries: List<BatterySourceItem>,
        checklistIds: Set<String>
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        current.copy(
            powerEquipment = equipment,
            batterySources = batteries,
            resilienceChecklistIds = checklistIds
        )
    }

    suspend fun toggleBookmarkArticle(articleId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val next = current.bookmarkedArticleIds.toMutableSet().apply {
                if (contains(articleId)) remove(articleId) else add(articleId)
            }
            current.copy(bookmarkedArticleIds = next)
        }

    suspend fun addNotificationEvent(
        item: NotificationEventItem,
        expectedEpoch: Long? = null
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult(expectedEpoch = expectedEpoch) { current ->
        current.copy(notificationEvents = (listOf(item) + current.notificationEvents).take(400))
    }

    suspend fun markNotificationReviewed(id: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(
                notificationEvents = current.notificationEvents.map {
                    if (it.id == id) it.copy(reviewed = true) else it
                }
            )
        }

    suspend fun dismissNotificationEvent(id: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(
                notificationEvents = current.notificationEvents.map {
                    if (it.id == id) it.copy(dismissed = true, reviewed = true) else it
                }
            )
        }

    suspend fun clearNotificationHistory(): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current -> current.copy(notificationEvents = emptyList()) }

    suspend fun saveIncidentRecord(record: IncidentRecord): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            val filtered = current.incidentRecords.filterNot { it.id == record.id }
            current.copy(incidentRecords = (listOf(record) + filtered).sortedByDescending { it.capturedAtEpochMs }.take(100))
        }

    suspend fun deleteIncidentRecord(id: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(incidentRecords = current.incidentRecords.filterNot { it.id == id })
        }

    suspend fun clearIncidentRecords(): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(incidentRecords = emptyList())
        }

    suspend fun clearTemporaryDiagnosticData(): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { current ->
            current.copy(
                faultHistory = emptyList(),
                wifiSamples = emptyList(),
                roamingEvents = emptyList(),
                latencyHistory = emptyList()
            )
        }

    /**
     * F1 + C4 Fix: Atomically bumps destructiveEpoch and drains any active monitoring session
     * BEFORE acquiring mutex so delayed monitoring callbacks or shutdown writers can NEVER resurrect data!
     */
    suspend fun deleteAllApplicationData(): PersistenceResult<PersistedAuditStore> {
        invalidateAndDrainMonitoring()
        return mutex.withLock {
            if (memoryOnlyMode) {
                val empty = PersistedAuditStore()
                memoryOverlayStore = empty
                publishSnapshotUnlocked(empty)
                return@withLock PersistenceResult.Success(empty, note = "Cleared temporary memory-only session; durable storage untouched.")
            }
            val deleteErrors = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                listOf(encryptedStoreFile, previousGoodFile, preRestoreRollbackFile, restoreJournalFile, legacyV1File, quarantinedFile).forEach { file ->
                    val res = files.deleteFile(file)
                    if (res.isFailure || res.getOrDefault(false) == false) {
                        deleteErrors.add(file.name)
                    }
                }
                if (!attachmentStore.deleteAllAttachments()) {
                    deleteErrors.add("attachments")
                }
                crypto.resetKey()
            }
            if (deleteErrors.isNotEmpty()) {
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE,
                    message = "Could not delete local files: ${deleteErrors.joinToString(", ")}.",
                    previousDataPreserved = false
                )
            }
            val empty = PersistedAuditStore()
            memoryOnlyMode = false
            memoryOverlayStore = null
            persistenceBlockedByCorruption = false
            storageWarning = null
            lastErrorKind = null
            persistUnlocked(empty)
        }
    }

    // ============================================================
    // PORTABLE BACKUP STREAMING (F4 / C1 / C3), SAFE SELECTIVE RESTORE (F3 / C2), DELIVERY TRACKING (F5)
    // ============================================================

    suspend fun estimatePortableBackupBytes(options: SelectiveBackupOptions): Long = withContext(Dispatchers.IO) {
        val store = loadStore()
        val (filtered, _) = BackupRestoreEngine.filterStoreForExport(store, options)
        val rawJson = json.encodeToString(filtered).toByteArray(Charsets.UTF_8)
        val refIds = EncryptedAttachmentStore.collectReferencedIds(filtered)
        // C3: Estimate from encrypted file lengths without decrypting all attachments into RAM
        val attSizes = refIds.mapNotNull { id ->
            attachmentStore.encryptedFileSizeBytes(id)?.toInt()
        }
        PortableBackupContainer.estimateBackupSizeBytes(rawJson.size, attSizes)
    }

    /**
     * Streams a portable `LAB4` encrypted backup (store JSON + authenticated category manifest +
     * all referenced binary attachments) directly to [outputStream].
     *
     * C1 + C3 + F5 INVARIANTS:
     * - Pins the selected snapshot under mutex before streaming.
     * - Aborts IMMEDIATELY if ANY referenced attachment is missing, unreadable, or corrupt (NEVER skips!).
     * - Bounds attachment count (<= 500), per-file size (<= 8 MB), and total size (<= 128 MB) BEFORE streaming.
     * - NEVER retains a multi-file `preloadedCache` in RAM; streams & verifies one attachment at a time!
     * - NEVER records backup success inside this method; caller must flush, close & verify read-back first.
     */
    suspend fun streamPortableBackupTo(
        outputStream: OutputStream,
        passphrase: CharArray,
        options: SelectiveBackupOptions = SelectiveBackupOptions(),
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Result<PortableBackupManifest> = withContext(Dispatchers.IO) {
        runCatching {
            // Pin consistent snapshot of selected records and referenced IDs
            val (filtered, statuses) = mutex.withLock {
                val store = activeStoreUnlocked()
                BackupRestoreEngine.filterStoreForExport(store, options)
            }
            val storeBytes = json.encodeToString(filtered).toByteArray(Charsets.UTF_8)
            require(storeBytes.size <= PortableBackupContainer.MAX_STORE_JSON_BYTES) {
                "Store metadata exceeds ${PortableBackupContainer.MAX_STORE_JSON_BYTES / (1024 * 1024)} MB safety limit."
            }
            val storeSha = EncryptedAttachmentStore.sha256Hex(storeBytes)

            val refIds = EncryptedAttachmentStore.collectReferencedIds(filtered).sorted()
            require(refIds.size <= PortableBackupContainer.MAX_ATTACHMENT_ENTRIES) {
                "Selected backup references ${refIds.size} attachments, exceeding limit (${PortableBackupContainer.MAX_ATTACHMENT_ENTRIES})."
            }

            // Pass 1 (O(1) memory per attachment): strictly verify EVERY referenced attachment exists & decrypts cleanly
            val attEntries = mutableListOf<BackupAttachmentManifestEntry>()
            val pinnedMetaById = LinkedHashMap<String, BackupAttachmentManifestEntry>(refIds.size)
            var totalPlannedBytes = storeBytes.size.toLong()

            for (id in refIds) {
                if (isCancelled()) throw InterruptedException("Backup cancelled by user.")
                val (sha, byteLen) = attachmentStore.readDecryptedMetadata(id).getOrElse { err ->
                    error("Backup aborted (incomplete): referenced attachment '$id' is missing or unreadable (${err.message}).")
                }
                require(byteLen in 1..PortableBackupContainer.MAX_SINGLE_ATTACHMENT_BYTES) {
                    "Backup aborted: attachment '$id' exceeds ${PortableBackupContainer.MAX_SINGLE_ATTACHMENT_BYTES / (1024 * 1024)} MB limit."
                }
                totalPlannedBytes += byteLen.toLong()
                require(totalPlannedBytes <= PortableBackupContainer.MAX_TOTAL_PLAINTEXT_BYTES) {
                    "Backup aborted: total backup payload exceeds ${PortableBackupContainer.MAX_TOTAL_PLAINTEXT_BYTES / (1024 * 1024)} MB safety limit."
                }
                val entry = BackupAttachmentManifestEntry(
                    attachmentId = id,
                    sha256 = sha,
                    byteLength = byteLen
                )
                attEntries += entry
                pinnedMetaById[id] = entry
            }

            // Ensure exact 1-to-1 match between referenced IDs and manifest entries
            require(attEntries.size == refIds.size && pinnedMetaById.keys == refIds.toSet()) {
                "Backup aborted: attachment reference list mismatch."
            }

            val manifest = PortableBackupManifest(
                formatVersion = 4,
                appVersionName = BuildConfig.VERSION_NAME,
                schemaVersion = filtered.schemaVersion,
                createdAtEpochMs = System.currentTimeMillis(),
                categoryStatuses = statuses,
                storeJsonSha256 = storeSha,
                storeJsonByteLength = storeBytes.size,
                attachments = attEntries,
                profileCount = filtered.networkProfiles.size,
                auditCount = filtered.scanHistory.size,
                deviceCount = filtered.devicePrefs.size,
                surveyCount = filtered.signalSurveys.size + filtered.heatmapPoints.size,
                assetCount = filtered.personalAssets.size,
                outageCount = filtered.outageEvents.size,
                maintenanceCount = filtered.routerMaintenanceRecords.size
            )

            // Pass 2 (streaming O(1) memory): decrypt one attachment at a time & verify it still matches pinned SHA-256
            PortableBackupContainer.writeLab4BackupStream(
                outputStream = outputStream,
                passphrase = passphrase,
                manifest = manifest,
                storeJsonBytes = storeBytes,
                attachmentProvider = { id ->
                    if (isCancelled()) {
                        Result.failure(InterruptedException("Backup cancelled by user."))
                    } else {
                        val expected = pinnedMetaById[id]
                        if (expected == null) {
                            Result.failure(IllegalStateException("Unexpected attachment '$id' not in pinned snapshot."))
                        } else {
                            attachmentStore.loadDecryptedAttachment(id).mapCatching { bytes ->
                                require(bytes.size == expected.byteLength && EncryptedAttachmentStore.sha256Hex(bytes) == expected.sha256) {
                                    "Attachment '$id' changed or became corrupted while streaming backup."
                                }
                                bytes
                            }
                        }
                    }
                },
                onProgress = onProgress,
                isCancelled = isCancelled
            ).getOrThrow()

            manifest
        }
    }

    /**
     * F5 Fix: Records backup delivery outcome AFTER write+flush+close+readback verification.
     * Preserves previous good written/verified timestamps on CANCELLED, FAILED, or CORRUPT_ON_READBACK!
     */
    suspend fun recordBackupDeliveryOutcome(
        state: BackupDeliveryState,
        writtenEpochMs: Long?,
        verifiedEpochMs: Long?,
        statusNote: String
    ): PersistenceResult<PersistedAuditStore> = updateStoreResult { current ->
        val nextWritten = writtenEpochMs ?: current.lastBackupWrittenEpochMs
        val nextVerified = verifiedEpochMs ?: current.lastBackupVerifiedEpochMs
        val nextLegacy = verifiedEpochMs ?: writtenEpochMs ?: current.lastEncryptedBackupEpochMs
        current.copy(
            lastBackupWrittenEpochMs = nextWritten,
            lastBackupVerifiedEpochMs = nextVerified,
            lastEncryptedBackupEpochMs = nextLegacy,
            lastBackupDeliveryState = state,
            lastBackupStatusNote = statusNote
        )
    }

    /**
     * Compatibility wrapper returning LAB4 portable backup bytes without prematurely stamping success (F5).
     */
    suspend fun createEncryptedBackupBytes(
        passphrase: CharArray,
        selectiveIncludeHistory: Boolean = true,
        options: SelectiveBackupOptions = SelectiveBackupOptions(includeHistoryAndTimeline = selectiveIncludeHistory)
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val baos = ByteArrayOutputStream()
        streamPortableBackupTo(baos, passphrase, options).map { baos.toByteArray() }
    }

    /**
     * F3 + F4 + C1 + C3:
     * Decodes, verifies authenticity & per-file SHA-256, rejects future schemas BEFORE migration,
     * stages incoming attachments encrypted on disk one-by-one (zero multi-file RAM accumulation!),
     * and binds the lightweight preview to `(revision, epoch)`.
     */
    suspend fun previewPortableBackupStream(
        inputStream: InputStream,
        passphrase: CharArray,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Result<BoundBackupPreview> = withContext(Dispatchers.IO) {
        val previewToken = "pv_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        var stagedAny = false
        val decodeRes = PortableBackupContainer.readAndVerifyBackupStream(
            inputStream = inputStream,
            passphrase = passphrase,
            onProgress = onProgress,
            isCancelled = isCancelled,
            onAttachmentVerified = { id, _, bytes ->
                if (!memoryOnlyMode) {
                    attachmentStore.stageEncryptedPreviewAttachment(previewToken, id, bytes).getOrThrow()
                    stagedAny = true
                }
            }
        )
        if (decodeRes.isFailure) {
            attachmentStore.cleanupPreviewStaging(previewToken)
            return@withContext Result.failure(decodeRes.exceptionOrNull()!!)
        }
        decodeRes.mapCatching { decoded ->
            val rawText = String(decoded.storeJsonBytes, Charsets.UTF_8)
            val rawStore = json.decodeFromString<PersistedAuditStore>(rawText)
            require(rawStore.schemaVersion in 1..BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION) {
                "Unsupported future backup schema version (${rawStore.schemaVersion}). Update LAN Audit before restoring."
            }
            val migrated = migrateStoreSchemaIfNeeded(rawStore)
            val (curStore, curRev, curEpoch) = mutex.withLock {
                val s = activeStoreUnlocked()
                Triple(s, revisionCounter, destructiveEpochCounter.get())
            }
            BackupRestoreEngine.buildBoundPreview(
                currentStore = curStore,
                currentRevision = curRev,
                currentEpoch = curEpoch,
                decoded = decoded,
                migratedBackupStore = migrated,
                stagedPreviewToken = if (stagedAny) previewToken else null
            )
        }.onFailure {
            attachmentStore.cleanupPreviewStaging(previewToken)
        }
    }

    /**
     * Releases any temporary encrypted preview staging files on cancel, dismissal, or app lock (C3).
     */
    suspend fun discardPendingBackupPreview(preview: BoundBackupPreview?) = withContext(Dispatchers.IO) {
        val token = preview?.stagedPreviewToken
        if (!token.isNullOrBlank()) {
            attachmentStore.cleanupPreviewStaging(token)
        }
    }

    /**
     * Legacy preview helper retained for v2.0.1/v3.0.0 test compatibility.
     */
    suspend fun previewEncryptedBackup(
        backupBytes: ByteArray,
        passphrase: CharArray
    ): Result<BackupPreviewResult> {
        return previewPortableBackupStream(ByteArrayInputStream(backupBytes), passphrase).map { bound ->
            BackupPreviewResult(
                formatVersion = bound.formatVersion,
                metadata = BackupMetadataHeader(
                    formatVersion = bound.formatVersion,
                    appVersionName = bound.appVersionName,
                    schemaVersion = bound.schemaVersion,
                    createdAtEpochMs = bound.createdAtEpochMs,
                    selectiveBackup = bound.hasExcludedCategories,
                    profileCount = bound.profileCount,
                    auditCount = bound.auditCount,
                    deviceCount = bound.deviceCount,
                    surveyCount = bound.surveyCount,
                    assetCount = bound.assetCount
                ),
                profileCount = bound.profileCount,
                auditCount = bound.auditCount,
                deviceCount = bound.deviceCount,
                surveyCount = bound.surveyCount,
                assetCount = bound.assetCount,
                outageCount = bound.outageCount,
                maintenanceCount = bound.maintenanceCount,
                store = bound.decodedStore
            )
        }
    }

    /**
     * F3 + F4 + C1 + C2 + C3 + C4: Commits a verified [BoundBackupPreview] under one atomic Mutex transaction:
     * - Rejects stale previews if local revision or epoch changed since preview.
     * - Independently re-validates archive completeness (all categories + zero missing attachments) before FULL_REPLACE (C1).
     * - Validates encrypted pre-restore rollback copy is readable before FULL_REPLACE (C2).
     * - Immutable attachment restore: reuses an existing ID ONLY when content SHA-256 is identical; on same-ID
     *   collision with different bytes, stages under a fresh opaque ID and remaps incoming store references cleanly (C2)!
     * - Streams incoming attachments one-by-one from encrypted preview staging (C3).
     * - Writes an atomic restore journal while promoting so interrupted commits never leave orphan GC corrupting rollback (C2).
     * - Drains active monitoring sessions before committing so delayed monitoring writes cannot reappear (C4).
     */
    suspend fun commitBoundBackupRestore(
        preview: BoundBackupPreview,
        mode: RestoreMode = RestoreMode.MERGE_KEEP_LOCAL
    ): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        if (preview.boundStoreRevision != revisionCounter || preview.boundStoreEpoch != destructiveEpochCounter.get()) {
            discardPendingBackupPreview(preview)
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.STALE_TRANSACTION_REJECTED,
                message = "Local data changed since this backup was previewed. Re-select and preview the backup before restoring.",
                previousDataPreserved = true
            )
        }
        val allCatsPresent = com.lanaudit.app.security.BackupCategory.entries.all { cat ->
            val st = preview.categoryStatuses[cat]
            st == com.lanaudit.app.security.CategoryExportStatus.INCLUDED ||
                st == com.lanaudit.app.security.CategoryExportStatus.EMPTY
        }
        val referencedInBackup = EncryptedAttachmentStore.collectReferencedIds(preview.decodedStore)
        val missingInBackup = referencedInBackup.filter { it !in preview.verifiedAttachmentSha256ById.keys }
        val verifiedComplete = preview.isCompleteBackup &&
            preview.formatVersion >= 4 &&
            allCatsPresent &&
            preview.missingLegacyAttachmentIds.isEmpty() &&
            missingInBackup.isEmpty()

        if (mode == RestoreMode.FULL_REPLACE && !verifiedComplete) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.BACKUP_INVALID_PASSPHRASE_OR_CORRUPT,
                message = preview.incompleteReason
                    ?: "Full replacement is only allowed for a complete LAB4 backup with all categories and referenced attachments verified.",
                previousDataPreserved = true
            )
        }
        if (memoryOnlyMode) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.MEMORY_ONLY_WRITE_BLOCKED,
                message = "Exit temporary memory-only mode and verify Keystore availability before restoring a backup.",
                previousDataPreserved = true
            )
        }

        val current = activeStoreUnlocked()
        val existingLocalIds = withContext(Dispatchers.IO) {
            EncryptedAttachmentStore.collectReferencedIds(current)
                .filter { attachmentStore.existsAttachment(it) }
                .toSet()
        }

        val baseTargetStore = BackupRestoreEngine.applyRestore(
            current = current,
            preview = preview,
            mode = mode,
            existingLocalAttachmentIds = existingLocalIds
        ).getOrElse { err ->
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.BACKUP_INVALID_PASSPHRASE_OR_CORRUPT,
                message = err.message ?: "Unable to prepare restore payload.",
                previousDataPreserved = true
            )
        }

        // C2: Preserve AND verify encrypted rollback copy before FULL_REPLACE
        if (mode == RestoreMode.FULL_REPLACE && files.exists(encryptedStoreFile)) {
            val rollbackVerified = withContext(Dispatchers.IO) {
                val copyRes = files.copyFile(encryptedStoreFile, preRestoreRollbackFile)
                copyRes.isSuccess && verifyEncryptedFileReadable(preRestoreRollbackFile)
            }
            if (!rollbackVerified) {
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE,
                    message = "Could not create and verify encrypted pre-restore rollback copy; restore aborted safely.",
                    previousDataPreserved = true
                )
            }
        }

        // C2 + C3: Immutable attachment restore — stream one-by-one, NEVER overwrite existing IDs with different bytes!
        val neededAttachmentIds = EncryptedAttachmentStore.collectReferencedIds(baseTargetStore)
            .filter { it in preview.verifiedAttachmentSha256ById.keys }
            .sorted()

        val stagedIncoming = mutableListOf<StagedAttachment>()
        val promotedNewIds = mutableListOf<String>()
        val idRemap = LinkedHashMap<String, String>()

        // Write lightweight restore transaction journal before promoting any files (blocks orphan GC on crash)
        if (neededAttachmentIds.isNotEmpty()) {
            val journalRes = withContext(Dispatchers.IO) {
                files.writeAtomically(restoreJournalFile, "RESTORE_IN_PROGRESS:${preview.inputSha256}".toByteArray(Charsets.UTF_8), null)
            }
            if (journalRes.isFailure) {
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE,
                    message = "Could not create restore transaction journal; existing data preserved.",
                    previousDataPreserved = true
                )
            }

            val stageResult = withContext(Dispatchers.IO) {
                runCatching {
                    for (attId in neededAttachmentIds) {
                        val expectedSha = requireNotNull(preview.verifiedAttachmentSha256ById[attId]) {
                            "Missing verified checksum for attachment '$attId'."
                        }
                        val alreadyPresent = attachmentStore.existsAttachment(attId)
                        if (alreadyPresent) {
                            if (mode == RestoreMode.MERGE_KEEP_LOCAL && attId in existingLocalIds) {
                                // Keep existing local attachment unchanged
                                continue
                            }
                            if (attachmentStore.verifyAttachmentSha256(attId, expectedSha)) {
                                // Identical immutable content already present — reuse ID without touching file!
                                continue
                            }
                        }

                        // Load incoming bytes ONE AT A TIME from encrypted preview staging (or in-memory fallback)
                        val bytes = when {
                            !preview.stagedPreviewToken.isNullOrBlank() ->
                                attachmentStore.readEncryptedPreviewAttachment(preview.stagedPreviewToken, attId).getOrThrow()
                            preview.attachmentsById.containsKey(attId) ->
                                preview.attachmentsById[attId]!!
                            else -> error("Incoming attachment '$attId' unavailable during restore commit.")
                        }
                        require(EncryptedAttachmentStore.sha256Hex(bytes) == expectedSha) {
                            "Incoming attachment '$attId' SHA-256 mismatch at commit time."
                        }

                        // If original ID already exists locally with DIFFERENT content, allocate a fresh immutable ID!
                        val targetId = if (alreadyPresent) {
                            val fresh = EncryptedAttachmentStore.generateFreshOpaqueId()
                            idRemap[attId] = fresh
                            fresh
                        } else {
                            attId
                        }

                        val staged = attachmentStore.stageAndVerifyEncryptedAttachment(bytes, preferredId = targetId).getOrThrow()
                        stagedIncoming += staged
                        val promoted = attachmentStore.promoteStagedAttachment(staged).getOrThrow()
                        promotedNewIds += promoted
                    }
                }
            }
            if (stageResult.isFailure) {
                withContext(Dispatchers.IO) {
                    stagedIncoming.forEach { attachmentStore.abortStaged(it) }
                    promotedNewIds.forEach { attachmentStore.abortPromotedAttachment(it) }
                    files.deleteFile(restoreJournalFile)
                }
                return@withLock PersistenceResult.Failure(
                    kind = StorageErrorKind.ATTACHMENT_STAGING_FAILED,
                    message = "Failed to encrypt restored attachments (${stageResult.exceptionOrNull()?.message}). Existing data and attachments preserved intact.",
                    previousDataPreserved = true
                )
            }
        }

        // Apply any collision-avoidance ID remapping cleanly to the incoming targetStore before durable DB commit
        val finalTargetStore = EncryptedAttachmentStore.remapStoreAttachmentReferences(baseTargetStore, idRemap)

        // Attempt durable commit WITHOUT prematurely clearing persistenceBlockedByCorruption until write succeeds!
        val wasBlocked = persistenceBlockedByCorruption
        val commitRes = persistUnlocked(
            candidate = finalTargetStore.copy(lastSuccessfulSaveEpochMs = System.currentTimeMillis()),
            allowRecoveryFromCorruption = wasBlocked
        )
        if (commitRes is PersistenceResult.Failure) {
            withContext(Dispatchers.IO) {
                promotedNewIds.forEach { attachmentStore.abortPromotedAttachment(it) }
                files.deleteFile(restoreJournalFile)
            }
            return@withLock commitRes
        }

        // Commit succeeded cleanly -> drain monitoring & advance epoch (C4), remove journal & preview stage, retire orphans
        persistenceBlockedByCorruption = false
        invalidateAndDrainMonitoring()
        withContext(Dispatchers.IO) {
            files.deleteFile(restoreJournalFile)
            if (!preview.stagedPreviewToken.isNullOrBlank()) {
                attachmentStore.cleanupPreviewStaging(preview.stagedPreviewToken)
            }
            retireOrphanedAttachmentsUnlocked(finalTargetStore)
        }
        publishSnapshotUnlocked((commitRes as PersistenceResult.Success).data)
        commitRes
    }

    /**
     * C2: Recovers the database from the verified encrypted `.pre_restore.bak` rollback copy.
     * Protected rollback attachments remain intact because [retireOrphanedAttachmentsUnlocked]
     * always protects `.pre_restore.bak` references.
     */
    suspend fun recoverFromPreRestoreRollback(): PersistenceResult<PersistedAuditStore> = mutex.withLock {
        if (memoryOnlyMode) {
            return@withLock PersistenceResult.Failure(
                kind = StorageErrorKind.MEMORY_ONLY_WRITE_BLOCKED,
                message = "Exit memory-only mode before rolling back from pre-restore snapshot.",
                previousDataPreserved = true
            )
        }
        val decoded = withContext(Dispatchers.IO) {
            if (!files.exists(preRestoreRollbackFile)) return@withContext null
            val bytes = files.readBytes(preRestoreRollbackFile).getOrNull() ?: return@withContext null
            val dec = crypto.decrypt(bytes)
            if (dec is EncryptedStoreCipher.DecryptionOutcome.Success) {
                runCatching { json.decodeFromString<PersistedAuditStore>(String(dec.plaintext, Charsets.UTF_8)) }.getOrNull()
            } else null
        } ?: return@withLock PersistenceResult.Failure(
            kind = StorageErrorKind.CORRUPTED_ENCRYPTED_STORE,
            message = "No valid encrypted pre-restore rollback copy is available.",
            previousDataPreserved = true
        )
        val migrated = migrateStoreSchemaIfNeeded(decoded)
        val res = persistUnlocked(migrated.copy(lastSuccessfulSaveEpochMs = System.currentTimeMillis()), allowRecoveryFromCorruption = true)
        if (res is PersistenceResult.Success) {
            invalidateAndDrainMonitoring()
            publishSnapshotUnlocked(res.data)
        }
        res
    }

    /**
     * Convenience wrapper for single-step byte restore (used by v2.0.1 regression tests).
     * Defaults to MERGE_PREFER_BACKUP for selective/legacy or FULL_REPLACE for complete backups.
     */
    suspend fun restoreFromEncryptedBackupBytes(
        backupBytes: ByteArray,
        passphrase: CharArray,
        mode: RestoreMode? = null
    ): PersistenceResult<PersistedAuditStore> {
        val previewRes = previewPortableBackupStream(ByteArrayInputStream(backupBytes), passphrase)
        if (previewRes.isFailure) {
            return PersistenceResult.Failure(
                kind = StorageErrorKind.BACKUP_INVALID_PASSPHRASE_OR_CORRUPT,
                message = previewRes.exceptionOrNull()?.message ?: "Incorrect passphrase or corrupted backup file. Existing data was untouched.",
                previousDataPreserved = true
            )
        }
        val bound = previewRes.getOrThrow()
        val chosenMode = mode ?: if (bound.isCompleteBackup) RestoreMode.FULL_REPLACE else RestoreMode.MERGE_PREFER_BACKUP
        return commitBoundBackupRestore(bound, chosenMode)
    }

    fun applyRetentionPolicy(
        store: PersistedAuditStore,
        nowEpochMs: Long = System.currentTimeMillis()
    ): PersistedAuditStore {
        val days = store.privacySettings.historyRetentionDays
        if (days <= 0) return store
        val cutoff = nowEpochMs - days.toLong() * 24L * 60L * 60L * 1000L
        return store.copy(
            scanHistory = store.scanHistory.filter { it.timestampEpochMs >= cutoff },
            timelineEvents = store.timelineEvents.filter { it.timestampEpochMs >= cutoff },
            latencyHistory = store.latencyHistory.filter { it.measuredAtEpochMs >= cutoff },
            faultHistory = store.faultHistory.filter { it.timestampEpochMs >= cutoff },
            notificationEvents = store.notificationEvents.filter { it.timestampEpochMs >= cutoff }
        )
    }

    private suspend fun activeStoreUnlocked(): PersistedAuditStore {
        if (memoryOnlyMode) {
            return memoryOverlayStore ?: cachedStore ?: PersistedAuditStore()
        }
        return cachedStore ?: loadStoreUnlocked()
    }

    private fun publishSnapshotUnlocked(store: PersistedAuditStore) {
        _storeFlow.value = CommittedStoreSnapshot(
            store = store,
            revision = revisionCounter,
            epoch = destructiveEpochCounter.get(),
            storageHealth = storageHealth,
            storageWarning = storageWarning,
            memoryOnlyMode = memoryOnlyMode,
            persistenceBlocked = persistenceBlockedByCorruption
        )
    }

    /**
     * C2 + F2 SAFE ORPHAN RETIREMENT:
     * Protects attachments referenced by:
     * 1. Live committed store
     * 2. `.enc.prev` (previous good store)
     * 3. `.pre_restore.bak` (pre-restore rollback store)
     * If `restore_txn.journal` is present OR any existing recovery store file cannot be decrypted/parsed,
     * DEFERS orphan retirement completely so rollback dependencies are NEVER destroyed!
     */
    private fun retireOrphanedAttachmentsUnlocked(liveStore: PersistedAuditStore) {
        if (files.exists(restoreJournalFile)) {
            // Interrupted restore transaction journal exists — defer orphan collection until recovered!
            return
        }
        val protected = EncryptedAttachmentStore.collectReferencedIds(liveStore).toMutableSet()

        for (recoveryFile in listOf(previousGoodFile, preRestoreRollbackFile)) {
            if (!files.exists(recoveryFile) || files.length(recoveryFile) <= 0L) continue
            val bytes = files.readBytes(recoveryFile).getOrNull() ?: return // Unreadable -> defer collection!
            if (!EncryptedStoreCipher.isEncryptedEnvelope(bytes)) return // Unrecognised -> defer collection!
            val dec = crypto.decrypt(bytes)
            if (dec !is EncryptedStoreCipher.DecryptionOutcome.Success) {
                // Cannot read recovery store references right now -> defer collection!
                return
            }
            val parsed = runCatching {
                json.decodeFromString<PersistedAuditStore>(String(dec.plaintext, Charsets.UTF_8))
            }.getOrNull() ?: return // Corrupted JSON -> defer collection!
            protected.addAll(EncryptedAttachmentStore.collectReferencedIds(parsed))
        }

        attachmentStore.retireUnreferencedAttachments(protectedIds = protected, deleteAbandonedStageFiles = true)
    }

    private suspend fun loadStoreUnlocked(): PersistedAuditStore {
        val loaded = withContext(Dispatchers.IO) {
            when {
                files.exists(encryptedStoreFile) -> loadEncryptedStoreWithRecovery()
                files.exists(previousGoodFile) -> recoverFromPreviousGoodBackup("Primary encrypted store missing; recovered from last known good encrypted backup.")
                files.exists(legacyV1File) -> migrateLegacyV1FileSafely()
                else -> {
                    if (crypto.isKeystoreAvailable()) {
                        storageHealth = StorageHealthState.ENCRYPTED_KEYSTORE
                        storageWarning = null
                    } else {
                        storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                        lastErrorKind = StorageErrorKind.KEYSTORE_UNAVAILABLE
                        storageWarning = "Android Keystore is unavailable. Plaintext storage is disabled; enable temporary memory-only mode or restart the device."
                    }
                    PersistedAuditStore()
                }
            }
        }
        val migrated = migrateStoreSchemaIfNeeded(applyRetentionPolicy(loaded))
        cachedStore = migrated
        return migrated
    }

    private fun loadEncryptedStoreWithRecovery(): PersistedAuditStore {
        val rawResult = files.readBytes(encryptedStoreFile)
        if (rawResult.isFailure) {
            storageHealth = StorageHealthState.FILESYSTEM_WRITE_ERROR
            lastErrorKind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE
            persistenceBlockedByCorruption = true
            storageWarning = "Unable to read encrypted local store (${rawResult.exceptionOrNull()?.message}). Writes are paused to protect existing data."
            return PersistedAuditStore()
        }
        val rawBytes = rawResult.getOrThrow()

        if (!EncryptedStoreCipher.isEncryptedEnvelope(rawBytes)) {
            val decodedLegacy = runCatching {
                json.decodeFromString<PersistedAuditStore>(String(rawBytes, Charsets.UTF_8))
            }.getOrNull()
            if (decodedLegacy != null) {
                return upgradeUnencryptedStoreInPlace(decodedLegacy)
            }
            files.copyFile(encryptedStoreFile, quarantinedFile)
            if (files.exists(previousGoodFile)) {
                return recoverFromPreviousGoodBackup("Primary encrypted store was corrupted; automatically recovered from last known good encrypted copy.")
            }
            storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
            lastErrorKind = StorageErrorKind.CORRUPTED_ENCRYPTED_STORE
            persistenceBlockedByCorruption = true
            storageWarning = "Encrypted store header is corrupted. Original file was quarantined and writes are paused so valid data is never overwritten."
            return PersistedAuditStore()
        }

        return when (val outcome = crypto.decrypt(rawBytes)) {
            is EncryptedStoreCipher.DecryptionOutcome.Success -> {
                val parsed = runCatching {
                    json.decodeFromString<PersistedAuditStore>(String(outcome.plaintext, Charsets.UTF_8))
                }
                if (parsed.isSuccess) {
                    val decoded = parsed.getOrThrow()
                    if (decoded.schemaVersion > BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION) {
                        storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                        lastErrorKind = StorageErrorKind.FUTURE_SCHEMA_UNSUPPORTED
                        persistenceBlockedByCorruption = true
                        storageWarning = "Local database schema v${decoded.schemaVersion} is newer than this app version supports. Writes paused to prevent downgrade corruption."
                        PersistedAuditStore()
                    } else {
                        storageHealth = StorageHealthState.ENCRYPTED_KEYSTORE
                        storageWarning = null
                        lastErrorKind = null
                        persistenceBlockedByCorruption = false
                        decoded
                    }
                } else {
                    files.copyFile(encryptedStoreFile, quarantinedFile)
                    if (files.exists(previousGoodFile)) {
                        recoverFromPreviousGoodBackup("Primary decrypted JSON was damaged; recovered from previous good encrypted copy.")
                    } else {
                        storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                        lastErrorKind = StorageErrorKind.CORRUPTED_ENCRYPTED_STORE
                        persistenceBlockedByCorruption = true
                        storageWarning = "Decrypted store JSON was corrupted; original file quarantined and writes paused."
                        PersistedAuditStore()
                    }
                }
            }
            is EncryptedStoreCipher.DecryptionOutcome.KeyInvalidated -> {
                files.copyFile(encryptedStoreFile, quarantinedFile)
                storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                lastErrorKind = StorageErrorKind.KEY_PERMANENTLY_INVALIDATED
                persistenceBlockedByCorruption = true
                storageWarning = "Android Keystore key permanently invalidated (${outcome.reason}). Existing encrypted file is preserved; restore an encrypted backup or reset data explicitly."
                PersistedAuditStore()
            }
            is EncryptedStoreCipher.DecryptionOutcome.TemporaryFailure -> {
                storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                lastErrorKind = StorageErrorKind.TEMPORARY_ENCRYPTION_FAILURE
                persistenceBlockedByCorruption = true
                storageWarning = "Android Keystore is temporarily unavailable (${outcome.reason}). Writes are paused so existing encrypted data is not overwritten."
                PersistedAuditStore()
            }
            is EncryptedStoreCipher.DecryptionOutcome.FormatError -> {
                files.copyFile(encryptedStoreFile, quarantinedFile)
                if (files.exists(previousGoodFile)) {
                    recoverFromPreviousGoodBackup("Primary encrypted store failed authentication/integrity check (${outcome.reason}); recovered from previous encrypted backup copy.")
                } else {
                    storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                    lastErrorKind = StorageErrorKind.CORRUPTED_ENCRYPTED_STORE
                    persistenceBlockedByCorruption = true
                    storageWarning = "Encrypted store integrity check failed (${outcome.reason}). Original file was quarantined and writes are paused."
                    PersistedAuditStore()
                }
            }
        }
    }

    private fun recoverFromPreviousGoodBackup(notice: String): PersistedAuditStore {
        val raw = files.readBytes(previousGoodFile).getOrNull()
        if (raw != null && EncryptedStoreCipher.isEncryptedEnvelope(raw)) {
            val dec = crypto.decrypt(raw)
            if (dec is EncryptedStoreCipher.DecryptionOutcome.Success) {
                val parsed = runCatching {
                    json.decodeFromString<PersistedAuditStore>(String(dec.plaintext, Charsets.UTF_8))
                }.getOrNull()
                if (parsed != null) {
                    files.writeAtomically(encryptedStoreFile, raw, previousBackup = null)
                    storageHealth = StorageHealthState.RECOVERED_FROM_BACKUP_COPY
                    storageWarning = notice
                    lastErrorKind = null
                    persistenceBlockedByCorruption = false
                    return parsed
                }
            }
        }
        storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
        lastErrorKind = StorageErrorKind.CORRUPTED_ENCRYPTED_STORE
        persistenceBlockedByCorruption = true
        storageWarning = "Primary and recovery encrypted copies could not be decrypted. Writes are paused to prevent data loss."
        return PersistedAuditStore()
    }

    private fun upgradeUnencryptedStoreInPlace(legacyStore: PersistedAuditStore): PersistedAuditStore {
        val migrated = migrateStoreSchemaIfNeeded(legacyStore)
        val payload = json.encodeToString(migrated).toByteArray(Charsets.UTF_8)
        return when (val enc = crypto.encrypt(payload)) {
            is EncryptedStoreCipher.CryptoWriteResult.Success -> {
                val writeRes = files.writeAtomically(encryptedStoreFile, enc.envelope, previousBackup = null)
                if (writeRes.isSuccess && verifyEncryptedFileReadable(encryptedStoreFile)) {
                    storageHealth = StorageHealthState.MIGRATED_FROM_V1
                    storageWarning = null
                    persistenceBlockedByCorruption = false
                } else {
                    storageHealth = StorageHealthState.FILESYSTEM_WRITE_ERROR
                    lastErrorKind = StorageErrorKind.LEGACY_MIGRATION_FAILED
                    persistenceBlockedByCorruption = true
                    storageWarning = "Could not complete encrypted upgrade of legacy file; existing data loaded read-only."
                }
                migrated
            }
            else -> {
                storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                lastErrorKind = StorageErrorKind.LEGACY_MIGRATION_FAILED
                persistenceBlockedByCorruption = true
                storageWarning = "Keystore unavailable during legacy encryption upgrade; loaded read-only without overwriting file."
                migrated
            }
        }
    }

    private fun migrateLegacyV1FileSafely(): PersistedAuditStore {
        val rawText = files.readBytes(legacyV1File).mapCatching { String(it, Charsets.UTF_8) }.getOrNull()
            ?: return PersistedAuditStore()
        val decoded = runCatching {
            migrateStoreSchemaIfNeeded(json.decodeFromString<PersistedAuditStore>(rawText))
        }.getOrNull()
        if (decoded == null) {
            storageHealth = StorageHealthState.FILESYSTEM_WRITE_ERROR
            lastErrorKind = StorageErrorKind.LEGACY_MIGRATION_FAILED
            persistenceBlockedByCorruption = true
            storageWarning = "Legacy v1.0.0 audit file could not be parsed; preserved untouched."
            return PersistedAuditStore()
        }

        val payload = json.encodeToString(decoded).toByteArray(Charsets.UTF_8)
        return when (val enc = crypto.encrypt(payload)) {
            is EncryptedStoreCipher.CryptoWriteResult.Success -> {
                val writeRes = files.writeAtomically(encryptedStoreFile, enc.envelope, previousBackup = null)
                if (writeRes.isSuccess && verifyEncryptedFileReadable(encryptedStoreFile)) {
                    files.deleteFile(legacyV1File)
                    storageHealth = StorageHealthState.MIGRATED_FROM_V1
                    storageWarning = null
                    lastErrorKind = null
                    persistenceBlockedByCorruption = false
                } else {
                    files.deleteFile(encryptedStoreFile)
                    storageHealth = StorageHealthState.FILESYSTEM_WRITE_ERROR
                    lastErrorKind = StorageErrorKind.LEGACY_MIGRATION_FAILED
                    persistenceBlockedByCorruption = true
                    storageWarning = "Legacy migration verification failed; original v1.0.0 file was preserved."
                }
                decoded
            }
            is EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable -> {
                storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                lastErrorKind = StorageErrorKind.KEYSTORE_UNAVAILABLE
                persistenceBlockedByCorruption = true
                storageWarning = "Cannot migrate legacy v1.0.0 store without Keystore encryption (${enc.reason}). Original file preserved."
                decoded
            }
            is EncryptedStoreCipher.CryptoWriteResult.KeyInvalidated -> {
                storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                lastErrorKind = StorageErrorKind.KEY_PERMANENTLY_INVALIDATED
                persistenceBlockedByCorruption = true
                storageWarning = "Keystore key invalidated during migration (${enc.reason}). Original file preserved."
                decoded
            }
            is EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure -> {
                storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                lastErrorKind = StorageErrorKind.TEMPORARY_ENCRYPTION_FAILURE
                persistenceBlockedByCorruption = true
                storageWarning = "Temporary encryption error during migration (${enc.reason}). Original file preserved."
                decoded
            }
        }
    }

    private fun verifyEncryptedFileReadable(file: File): Boolean {
        val bytes = files.readBytes(file).getOrNull() ?: return false
        if (!EncryptedStoreCipher.isEncryptedEnvelope(bytes)) return false
        return crypto.decrypt(bytes) is EncryptedStoreCipher.DecryptionOutcome.Success
    }

    fun migrateStoreSchemaIfNeeded(store: PersistedAuditStore): PersistedAuditStore {
        // Older builds stored implicit presets as though they were user choices.
        val v = store.vpnExpectation
        val preset = when (v.profileType) {
            com.lanaudit.app.model.VpnOperatingProfileType.HOME_DEVICE_VPN,
            com.lanaudit.app.model.VpnOperatingProfileType.HOME_DIRECT ->
                v == VpnProfileExpectation(v.profileType, expectPrivateDns = true)
            else -> false
        }
        return migrateRemaining(if (preset) store.copy(vpnExpectation = VpnProfileExpectation()) else store)
    }

    private fun migrateRemaining(store: PersistedAuditStore): PersistedAuditStore {
        if (store.schemaVersion >= BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION && store.routerManualVerifications.isEmpty()) {
            return store
        }
        val migratedRecords = store.routerVerifications.toMutableList()
        val now = System.currentTimeMillis()

        for (profile in store.networkProfiles) {
            val checked = profile.manualRouterChecks.filterValues { it }.keys
            val gwIp = profile.baseline?.gatewayIp
            if (checked.isNotEmpty() && !gwIp.isNullOrBlank()) {
                val alreadyExists = migratedRecords.any { it.profileId == profile.id }
                if (!alreadyExists) {
                    migratedRecords.add(
                        RouterVerificationRecord(
                            id = UUID.randomUUID().toString(),
                            profileId = profile.id,
                            routerIdentity = RouterIdentityKey(
                                gatewayIp = gwIp,
                                gatewayMac = profile.baseline.gatewayMac,
                                ssid = profile.baseline.ssid,
                                bssid = profile.baseline.bssid
                            ),
                            checkedIds = checked,
                            migratedRequiresReview = true,
                            updatedAtEpochMs = now
                        )
                    )
                }
            }
        }

        val legacyGlobal = store.routerManualVerifications.filterValues { it }.keys
        if (legacyGlobal.isNotEmpty()) {
            val activeProf = store.networkProfiles.firstOrNull { it.id == store.activeProfileId }
                ?: store.networkProfiles.firstOrNull()
            val gwIp = activeProf?.baseline?.gatewayIp ?: store.scanHistory.firstOrNull()?.gatewayIp
            if (activeProf != null && !gwIp.isNullOrBlank() && migratedRecords.none { it.profileId == activeProf.id }) {
                migratedRecords.add(
                    RouterVerificationRecord(
                        id = UUID.randomUUID().toString(),
                        profileId = activeProf.id,
                        routerIdentity = RouterIdentityKey(
                            gatewayIp = gwIp,
                            gatewayMac = activeProf.baseline?.gatewayMac,
                            ssid = activeProf.baseline?.ssid,
                            bssid = activeProf.baseline?.bssid
                        ),
                        checkedIds = legacyGlobal,
                        migratedRequiresReview = true,
                        updatedAtEpochMs = now
                    )
                )
            }
        }

        return store.copy(
            schemaVersion = BackupRestoreEngine.MAX_SUPPORTED_SCHEMA_VERSION,
            routerManualVerifications = emptyMap(),
            routerVerifications = migratedRecords,
            networkProfiles = store.networkProfiles.map { it.copy(manualRouterChecks = emptyMap()) }
        )
    }

    private suspend fun persistUnlocked(
        candidate: PersistedAuditStore,
        allowRecoveryFromCorruption: Boolean = false
    ): PersistenceResult<PersistedAuditStore> {
        if (memoryOnlyMode) {
            memoryOverlayStore = candidate
            revisionCounter++
            storageHealth = StorageHealthState.MEMORY_ONLY_MODE
            publishSnapshotUnlocked(candidate)
            return PersistenceResult.Success(candidate, note = "Saved in temporary memory-only mode (durable files untouched).")
        }

        if (persistenceBlockedByCorruption && !allowRecoveryFromCorruption) {
            return PersistenceResult.Failure(
                kind = lastErrorKind ?: StorageErrorKind.CORRUPTED_ENCRYPTED_STORE,
                message = "Persistent writes are paused to protect existing quarantined/unreadable data. Resolve recovery or enable temporary memory-only mode in Privacy Centre.",
                previousDataPreserved = true
            )
        }

        return withContext(Dispatchers.IO) {
            val payload = json.encodeToString(candidate).toByteArray(Charsets.UTF_8)
            when (val enc = crypto.encrypt(payload)) {
                is EncryptedStoreCipher.CryptoWriteResult.Success -> {
                    val writeRes = files.writeAtomically(
                        target = encryptedStoreFile,
                        data = enc.envelope,
                        previousBackup = previousGoodFile
                    )
                    if (writeRes.isSuccess) {
                        cachedStore = candidate
                        revisionCounter++
                        storageHealth = StorageHealthState.ENCRYPTED_KEYSTORE
                        storageWarning = null
                        lastErrorKind = null
                        publishSnapshotUnlocked(candidate)
                        PersistenceResult.Success(candidate)
                    } else {
                        storageHealth = StorageHealthState.FILESYSTEM_WRITE_ERROR
                        lastErrorKind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE
                        storageWarning = "Failed to save encrypted store to filesystem (${writeRes.exceptionOrNull()?.message}). Previous data preserved."
                        publishSnapshotUnlocked(cachedStore ?: PersistedAuditStore())
                        PersistenceResult.Failure(
                            kind = StorageErrorKind.FILESYSTEM_WRITE_FAILURE,
                            message = storageWarning!!,
                            previousDataPreserved = true
                        )
                    }
                }
                is EncryptedStoreCipher.CryptoWriteResult.KeystoreUnavailable -> {
                    storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                    lastErrorKind = StorageErrorKind.KEYSTORE_UNAVAILABLE
                    storageWarning = "Android Keystore unavailable (${enc.reason}). Plaintext write refused; previous encrypted data preserved."
                    publishSnapshotUnlocked(cachedStore ?: PersistedAuditStore())
                    PersistenceResult.Failure(
                        kind = StorageErrorKind.KEYSTORE_UNAVAILABLE,
                        message = storageWarning!!,
                        previousDataPreserved = true
                    )
                }
                is EncryptedStoreCipher.CryptoWriteResult.KeyInvalidated -> {
                    storageHealth = StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED
                    lastErrorKind = StorageErrorKind.KEY_PERMANENTLY_INVALIDATED
                    persistenceBlockedByCorruption = true
                    storageWarning = "Android Keystore key permanently invalidated (${enc.reason}). Previous encrypted data preserved."
                    publishSnapshotUnlocked(cachedStore ?: PersistedAuditStore())
                    PersistenceResult.Failure(
                        kind = StorageErrorKind.KEY_PERMANENTLY_INVALIDATED,
                        message = storageWarning!!,
                        previousDataPreserved = true
                    )
                }
                is EncryptedStoreCipher.CryptoWriteResult.TemporaryFailure -> {
                    storageHealth = StorageHealthState.TEMPORARY_KEYSTORE_ERROR
                    lastErrorKind = StorageErrorKind.TEMPORARY_ENCRYPTION_FAILURE
                    storageWarning = "Temporary encryption error (${enc.reason}). Plaintext write refused; previous encrypted data preserved."
                    publishSnapshotUnlocked(cachedStore ?: PersistedAuditStore())
                    PersistenceResult.Failure(
                        kind = StorageErrorKind.TEMPORARY_ENCRYPTION_FAILURE,
                        message = storageWarning!!,
                        previousDataPreserved = true
                    )
                }
            }
        }
    }

    // ============================================================
    // v4.9.2 MASTER PERSISTENCE OPERATIONS (SCHEMA v6)
    // ============================================================

    suspend fun saveIpAllocation(note: IpAllocationNote): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s ->
            val updated = (s.ipAllocations.filterNot { it.ipAddress == note.ipAddress } + note)
                .sortedBy { it.ipAddress.substringAfterLast('.').toIntOrNull() ?: 999 }
            s.copy(ipAllocations = updated)
        }

    suspend fun deleteIpAllocation(ipAddress: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s -> s.copy(ipAllocations = s.ipAllocations.filterNot { it.ipAddress == ipAddress }) }

    suspend fun saveVirtualFloorWall(wall: VirtualFloorWall): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s ->
            val updated = s.virtualFloorWalls.filterNot { it.id == wall.id } + wall
            s.copy(virtualFloorWalls = updated)
        }

    suspend fun deleteVirtualFloorWall(wallId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s -> s.copy(virtualFloorWalls = s.virtualFloorWalls.filterNot { it.id == wallId }) }

    suspend fun clearFloorSimulation(propertyId: String, floorId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s ->
            s.copy(
                virtualFloorWalls = s.virtualFloorWalls.filterNot { it.propertyId == propertyId && it.floorId == floorId },
                proposedApNodes = s.proposedApNodes.filterNot { it.propertyId == propertyId && it.floorId == floorId }
            )
        }

    suspend fun saveProposedApNode(node: ProposedApNode): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s ->
            val updated = s.proposedApNodes.filterNot { it.id == node.id } + node
            s.copy(proposedApNodes = updated)
        }

    suspend fun deleteProposedApNode(nodeId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s -> s.copy(proposedApNodes = s.proposedApNodes.filterNot { it.id == nodeId }) }

    suspend fun togglePlaybookStep(stepId: String): PersistenceResult<PersistedAuditStore> =
        updateStoreResult { s ->
            val next = if (stepId in s.playbookCompletedStepIds) {
                s.playbookCompletedStepIds - stepId
            } else {
                s.playbookCompletedStepIds + stepId
            }
            s.copy(playbookCompletedStepIds = next)
        }

    fun totalStorageUsageBytes(): Long {
        val core = listOf(encryptedStoreFile, previousGoodFile, preRestoreRollbackFile, quarantinedFile).sumOf { files.length(it) }
        return core + attachmentStore.totalAttachmentsSizeBytes()
    }

    fun getStoredFileSummary(): String {
        val sizeKb = (totalStorageUsageBytes() / 1024.0)
        return when (storageHealth) {
            StorageHealthState.ENCRYPTED_KEYSTORE, StorageHealthState.MIGRATED_FROM_V1 ->
                "Encrypted (Android Keystore AES-256-GCM) • %.1f KB in private app storage".format(sizeKb)
            StorageHealthState.RECOVERED_FROM_BACKUP_COPY ->
                "Encrypted (Recovered from last known good copy) • %.1f KB".format(sizeKb)
            StorageHealthState.KEY_INVALIDATED_BACKUP_PRESERVED ->
                "Encryption key invalidated — writes paused; original file quarantined"
            StorageHealthState.TEMPORARY_KEYSTORE_ERROR ->
                "Keystore temporarily unavailable — plaintext fallback disabled"
            StorageHealthState.FILESYSTEM_WRITE_ERROR ->
                "Filesystem save error — previous encrypted store preserved"
            StorageHealthState.MEMORY_ONLY_MODE ->
                "Temporary memory-only mode active (durable files untouched)"
        }
    }
}
