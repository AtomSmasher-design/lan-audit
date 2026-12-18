package com.lanaudit.app.data

import com.lanaudit.app.model.BackupDeliveryState
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.DashboardPreferences
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.security.BackupCategory
import com.lanaudit.app.security.BackupAttachmentManifestEntry
import com.lanaudit.app.security.CategoryExportStatus
import com.lanaudit.app.security.DecodedPortableBackup
import com.lanaudit.app.security.EncryptedAttachmentStore
import com.lanaudit.app.security.PortableBackupContainer
import com.lanaudit.app.security.PortableBackupManifest
import java.io.InputStream
import java.io.OutputStream

enum class RestoreMode(val displayLabel: String) {
    MERGE_KEEP_LOCAL("Merge (Keep Existing on Conflict — Recommended)"),
    MERGE_PREFER_BACKUP("Merge (Prefer Backup on Conflict)"),
    FULL_REPLACE("Full Replace (Complete Backups Only)")
}

data class CategoryMergeDiff(
    val category: BackupCategory,
    val status: CategoryExportStatus,
    val additions: Int,
    val conflictsOrUpdates: Int,
    val preservedLocalOnly: Int,
    val wouldRemoveOnFullReplace: Int
)

data class BoundBackupPreview(
    val inputSha256: String,
    val boundStoreRevision: Long,
    val boundStoreEpoch: Long,
    val formatVersion: Int,
    val schemaVersion: Int,
    val createdAtEpochMs: Long,
    val appVersionName: String,
    val categoryStatuses: Map<BackupCategory, CategoryExportStatus>,
    val categoryDiffs: List<CategoryMergeDiff>,
    val isCompleteBackup: Boolean,
    val incompleteReason: String? = null,
    val attachmentsInArchiveCount: Int,
    val missingLegacyAttachmentIds: List<String>,
    val verifiedAttachmentSha256ById: Map<String, String> = emptyMap(),
    val stagedPreviewToken: String? = null,
    val profileCount: Int,
    val auditCount: Int,
    val deviceCount: Int,
    val surveyCount: Int,
    val assetCount: Int,
    val outageCount: Int,
    val maintenanceCount: Int,
    val decodedStore: PersistedAuditStore,
    val attachmentsById: Map<String, ByteArray> = emptyMap()
) {
    val totalAdditions: Int get() = categoryDiffs.sumOf { it.additions }
    val totalConflicts: Int get() = categoryDiffs.sumOf { it.conflictsOrUpdates }
    val totalPreservedLocal: Int get() = categoryDiffs.sumOf { it.preservedLocalOnly }
    val hasExcludedCategories: Boolean get() = categoryStatuses.values.any { it == CategoryExportStatus.EXCLUDED }
    val hasLegacyUnknownCategories: Boolean get() = categoryStatuses.values.any { it == CategoryExportStatus.LEGACY_UNKNOWN }
    val hasMissingAttachments: Boolean get() = missingLegacyAttachmentIds.isNotEmpty()
}

/**
 * Pure deterministic engine for F3 (Safe Selective Export & Merge Restore) and F4 (Portable Attachments).
 */
object BackupRestoreEngine {

    const val MAX_SUPPORTED_SCHEMA_VERSION = 6

    fun filterStoreForExport(
        store: PersistedAuditStore,
        options: SelectiveBackupOptions
    ): Pair<PersistedAuditStore, Map<BackupCategory, CategoryExportStatus>> {
        val statuses = LinkedHashMap<BackupCategory, CategoryExportStatus>()

        val filteredProfiles = if (options.includeProfilesAndBaselines) store.networkProfiles else emptyList()
        val filteredRouterVer = if (options.includeProfilesAndBaselines) store.routerVerifications else emptyList()
        val filteredIpAlloc = if (options.includeProfilesAndBaselines) store.ipAllocations else emptyList()
        statuses[BackupCategory.PROFILES_AND_BASELINES] = statusFor(
            options.includeProfilesAndBaselines,
            filteredProfiles.isEmpty() && filteredRouterVer.isEmpty() && filteredIpAlloc.isEmpty()
        )

        val filteredDevicePrefs = if (options.includeDevicePrefs) store.devicePrefs else emptyMap()
        statuses[BackupCategory.DEVICE_PREFS] = statusFor(
            options.includeDevicePrefs,
            filteredDevicePrefs.isEmpty()
        )

        val filteredHistory = if (options.includeHistoryAndTimeline) store.scanHistory else emptyList()
        val filteredTimeline = if (options.includeHistoryAndTimeline) store.timelineEvents else emptyList()
        val filteredNotifs = if (options.includeHistoryAndTimeline) store.notificationEvents else emptyList()
        val filteredFaults = if (options.includeHistoryAndTimeline) store.faultHistory else emptyList()
        val filteredIncidents = if (options.includeHistoryAndTimeline) store.incidentRecords else emptyList()
        statuses[BackupCategory.AUDIT_HISTORY_AND_TIMELINE] = statusFor(
            options.includeHistoryAndTimeline,
            filteredHistory.isEmpty() && filteredTimeline.isEmpty() && filteredNotifs.isEmpty() && filteredFaults.isEmpty() && filteredIncidents.isEmpty()
        )

        val filteredOutages = if (options.includeOutagesAndVpn) store.outageEvents else emptyList()
        val filteredSpans = if (options.includeOutagesAndVpn) store.monitoringSpans else emptyList()
        val filteredVpnEvents = if (options.includeOutagesAndVpn) store.vpnEvents else emptyList()
        val filteredVpnExp = if (options.includeOutagesAndVpn) store.vpnExpectation else VpnProfileExpectation()
        statuses[BackupCategory.OUTAGES_AND_MONITORING_DATA] = statusFor(
            options.includeOutagesAndVpn,
            filteredOutages.isEmpty() && filteredSpans.isEmpty() && filteredVpnEvents.isEmpty() && filteredVpnExp == VpnProfileExpectation()
        )

        val filteredSurveys = if (options.includeSurveysAndWifi) store.signalSurveys else emptyList()
        val filteredProps = if (options.includeSurveysAndWifi) store.surveyProperties else emptyList()
        val filteredHeat = if (options.includeSurveysAndWifi) store.heatmapPoints else emptyList()
        val filteredWalls = if (options.includeSurveysAndWifi) store.virtualFloorWalls else emptyList()
        val filteredAps = if (options.includeSurveysAndWifi) store.proposedApNodes else emptyList()
        val filteredSamples = if (options.includeSurveysAndWifi) store.wifiSamples else emptyList()
        val filteredRoaming = if (options.includeSurveysAndWifi) store.roamingEvents else emptyList()
        val filteredLatency = if (options.includeSurveysAndWifi) store.latencyHistory else emptyList()
        statuses[BackupCategory.WIFI_SURVEYS_AND_HEATMAPS] = statusFor(
            options.includeSurveysAndWifi,
            filteredSurveys.isEmpty() && filteredProps.isEmpty() && filteredHeat.isEmpty() &&
                filteredWalls.isEmpty() && filteredAps.isEmpty() && filteredSamples.isEmpty() && filteredLatency.isEmpty() && filteredRoaming.isEmpty()
        )

        val filteredAssets = if (options.includeAssets) store.personalAssets else emptyList()
        statuses[BackupCategory.PERSONAL_ASSETS] = statusFor(
            options.includeAssets,
            filteredAssets.isEmpty()
        )

        val filteredMaint = if (options.includeMaintenanceAndBroadband) store.routerMaintenanceRecords else emptyList()
        val filteredBroadband = if (options.includeMaintenanceAndBroadband) store.broadbandAccount else BroadbandAccount()
        statuses[BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND] = statusFor(
            options.includeMaintenanceAndBroadband,
            filteredMaint.isEmpty() && filteredBroadband == BroadbandAccount()
        )

        val filteredPowerEq = if (options.includePowerAndPrefs) store.powerEquipment else emptyList()
        val filteredBat = if (options.includePowerAndPrefs) store.batterySources else emptyList()
        val filteredResCheck = if (options.includePowerAndPrefs) store.resilienceChecklistIds else emptySet()
        val filteredPlaybooks = if (options.includePowerAndPrefs) store.playbookCompletedStepIds else emptySet()
        val filteredBookmarks = if (options.includePowerAndPrefs) store.bookmarkedArticleIds else emptySet()
        val filteredHandset = if (options.includePowerAndPrefs) store.handsetGuidedCheckIds else emptySet()
        val filteredDash = if (options.includePowerAndPrefs) store.dashboardPrefs else DashboardPreferences()
        statuses[BackupCategory.POWER_RESILIENCE_AND_PREFS] = statusFor(
            options.includePowerAndPrefs,
            filteredPowerEq.isEmpty() && filteredBat.isEmpty() && filteredBookmarks.isEmpty() && filteredHandset.isEmpty() && filteredPlaybooks.isEmpty() &&
                filteredResCheck.isEmpty() && filteredDash == DashboardPreferences()
        )

        // Strip indirect references (activeProfileId if profiles excluded; keep security toggles safe)
        val filteredStore = store.copy(
            devicePrefs = filteredDevicePrefs,
            scanHistory = filteredHistory,
            networkProfiles = filteredProfiles,
            activeProfileId = if (options.includeProfilesAndBaselines) store.activeProfileId else null,
            timelineEvents = filteredTimeline,
            signalSurveys = filteredSurveys,
            latencyHistory = filteredLatency,
            routerVerifications = filteredRouterVer,
            dashboardPrefs = filteredDash,
            faultHistory = filteredFaults,
            outageEvents = filteredOutages,
            monitoringSpans = filteredSpans,
            wifiSamples = filteredSamples,
            roamingEvents = filteredRoaming,
            surveyProperties = filteredProps,
            heatmapPoints = filteredHeat,
            vpnExpectation = filteredVpnExp,
            vpnEvents = filteredVpnEvents,
            handsetGuidedCheckIds = filteredHandset,
            personalAssets = filteredAssets,
            routerMaintenanceRecords = filteredMaint,
            broadbandAccount = filteredBroadband,
            powerEquipment = filteredPowerEq,
            batterySources = filteredBat,
            resilienceChecklistIds = filteredResCheck,
            bookmarkedArticleIds = filteredBookmarks,
            notificationEvents = filteredNotifs,
            incidentRecords = filteredIncidents,
            ipAllocations = filteredIpAlloc,
            virtualFloorWalls = filteredWalls,
            proposedApNodes = filteredAps,
            playbookCompletedStepIds = filteredPlaybooks,
            // Rebuilt automatically, so it is not worth exporting
            manufacturerCache = emptyMap(),
            sharedMacs = if (options.includeDevicePrefs || options.includeProfilesAndBaselines) store.sharedMacs else emptySet(),
            // Never carry active background monitoring enabled state into an exported backup
            monitoringSettings = store.monitoringSettings.copy(enabled = false)
        )
        return filteredStore to statuses
    }

    fun buildBoundPreview(
        currentStore: PersistedAuditStore,
        currentRevision: Long,
        currentEpoch: Long,
        decoded: DecodedPortableBackup,
        migratedBackupStore: PersistedAuditStore,
        stagedPreviewToken: String? = null
    ): BoundBackupPreview {
        val rawSchema = decoded.manifest.schemaVersion
        require(rawSchema in 1..MAX_SUPPORTED_SCHEMA_VERSION) {
            "Unsupported future backup schema version ($rawSchema). Update LAN Audit before restoring."
        }

        val statuses = if (decoded.formatVersion >= 4 && decoded.manifest.categoryStatuses.isNotEmpty()) {
            BackupCategory.entries.associateWith { cat ->
                val declared = decoded.manifest.categoryStatuses[cat] ?: CategoryExportStatus.EXCLUDED
                // Older exports sometimes labelled populated categories EMPTY. Never promote excluded data.
                if (declared == CategoryExportStatus.EMPTY && isCategoryNonEmpty(migratedBackupStore, cat))
                    CategoryExportStatus.INCLUDED else declared
            }
        } else {
            // Legacy LAB2/LAB3 backup: treat populated sections as LEGACY_UNKNOWN if empty so we never assume deletion!
            BackupCategory.entries.associateWith { cat ->
                if (isCategoryNonEmpty(migratedBackupStore, cat)) CategoryExportStatus.INCLUDED
                else CategoryExportStatus.LEGACY_UNKNOWN
            }
        }

        val diffs = BackupCategory.entries.map { cat ->
            computeCategoryDiff(cat, statuses[cat] ?: CategoryExportStatus.EXCLUDED, currentStore, migratedBackupStore)
        }

        // C1 FIX: Compute referenced vs verified archive attachments BEFORE determining completeness!
        val referencedIds = EncryptedAttachmentStore.collectReferencedIds(migratedBackupStore)
        val presentVerifiedIds = decoded.verifiedAttachmentIds
        val missingAttachments = referencedIds.filter { it !in presentVerifiedIds }.sorted()
        val manifestDeclaredIds = decoded.manifest.attachments.map { it.attachmentId }.toSet()
        val exactManifestMatch = manifestDeclaredIds == presentVerifiedIds && referencedIds.all { it in presentVerifiedIds }

        val allCategoriesPresent = BackupCategory.entries.all { cat ->
            val st = statuses[cat]
            st == CategoryExportStatus.INCLUDED || st == CategoryExportStatus.EMPTY
        }

        val isComplete = decoded.formatVersion >= 4 &&
            allCategoriesPresent &&
            missingAttachments.isEmpty() &&
            exactManifestMatch

        val incompleteReason = when {
            isComplete -> null
            decoded.formatVersion < 4 -> "Legacy LAB${decoded.formatVersion} backup does not include binary attachments or complete category flags."
            !allCategoriesPresent -> "Selective backup excludes one or more categories; full replacement is blocked to protect local data."
            missingAttachments.isNotEmpty() -> "Incomplete archive: ${missingAttachments.size} referenced attachment(s) are missing from the backup."
            else -> "Archive attachment manifest does not match selected records."
        }

        return BoundBackupPreview(
            inputSha256 = decoded.containerSha256,
            boundStoreRevision = currentRevision,
            boundStoreEpoch = currentEpoch,
            formatVersion = decoded.formatVersion,
            schemaVersion = rawSchema,
            createdAtEpochMs = decoded.manifest.createdAtEpochMs,
            appVersionName = decoded.manifest.appVersionName,
            categoryStatuses = statuses,
            categoryDiffs = diffs,
            isCompleteBackup = isComplete,
            incompleteReason = incompleteReason,
            attachmentsInArchiveCount = presentVerifiedIds.size,
            missingLegacyAttachmentIds = missingAttachments,
            verifiedAttachmentSha256ById = decoded.verifiedAttachmentSha256ById,
            stagedPreviewToken = stagedPreviewToken,
            profileCount = migratedBackupStore.networkProfiles.size,
            auditCount = migratedBackupStore.scanHistory.size,
            deviceCount = migratedBackupStore.devicePrefs.size,
            surveyCount = migratedBackupStore.signalSurveys.size + migratedBackupStore.heatmapPoints.size,
            assetCount = migratedBackupStore.personalAssets.size,
            outageCount = migratedBackupStore.outageEvents.size,
            maintenanceCount = migratedBackupStore.routerMaintenanceRecords.size,
            decodedStore = migratedBackupStore,
            attachmentsById = decoded.attachmentsById
        )
    }

    /**
     * Computes the target PersistedAuditStore for [mode], strictly enforcing:
     * - FULL_REPLACE is rejected unless [preview.isCompleteBackup] == true AND zero missing attachments AND all categories present (C1)!
     * - EXCLUDED and LEGACY_UNKNOWN categories ALWAYS preserve existing local data!
     * - Incomplete/legacy merges strip dangling incoming attachment references that are neither in archive nor already valid locally!
     * - Local security protections (biometric lock active, monitoring off, online diagnostics off)
     *   are NEVER silently weakened or turned on by a restored backup!
     */
    fun applyRestore(
        current: PersistedAuditStore,
        preview: BoundBackupPreview,
        mode: RestoreMode,
        existingLocalAttachmentIds: Set<String> = emptySet()
    ): Result<PersistedAuditStore> = runCatching {
        val allCatsPresent = BackupCategory.entries.all { cat ->
            val st = preview.categoryStatuses[cat]
            st == CategoryExportStatus.INCLUDED || st == CategoryExportStatus.EMPTY
        }
        val referencedInBackup = EncryptedAttachmentStore.collectReferencedIds(preview.decodedStore)
        val missingInBackup = referencedInBackup.filter { it !in preview.verifiedAttachmentSha256ById.keys }

        if (mode == RestoreMode.FULL_REPLACE) {
            require(preview.isCompleteBackup && preview.formatVersion >= 4 && allCatsPresent && preview.missingLegacyAttachmentIds.isEmpty() && missingInBackup.isEmpty()) {
                preview.incompleteReason
                    ?: "Full replacement is only permitted for a complete, verified LAB4 backup with all categories and referenced attachments intact."
            }
            return@runCatching preserveLocalSecurityGuards(current, preview.decodedStore)
        }

        val preferBackup = mode == RestoreMode.MERGE_PREFER_BACKUP
        // C1: Prevent dangling incoming links from being presented as recovered data on incomplete/legacy merges
        val validForIncoming = preview.verifiedAttachmentSha256ById.keys + existingLocalAttachmentIds
        val inc = if (missingInBackup.isNotEmpty()) {
            EncryptedAttachmentStore.stripUnavailableAttachmentReferences(preview.decodedStore, validForIncoming)
        } else {
            preview.decodedStore
        }
        val st = preview.categoryStatuses

        fun isIncluded(cat: BackupCategory): Boolean = st[cat] == CategoryExportStatus.INCLUDED

        val mergedProfiles = if (isIncluded(BackupCategory.PROFILES_AND_BASELINES)) {
            mergeById(current.networkProfiles, inc.networkProfiles, preferBackup) { it.id }
        } else current.networkProfiles

        val mergedRouterVer = if (isIncluded(BackupCategory.PROFILES_AND_BASELINES)) {
            mergeById(current.routerVerifications, inc.routerVerifications, preferBackup) { it.id }
        } else current.routerVerifications

        val mergedIpAlloc = if (isIncluded(BackupCategory.PROFILES_AND_BASELINES)) {
            mergeById(current.ipAllocations, inc.ipAllocations, preferBackup) { it.ipAddress }
        } else current.ipAllocations

        val rawMergedDevicePrefs = if (isIncluded(BackupCategory.DEVICE_PREFS)) {
            if (preferBackup) current.devicePrefs + inc.devicePrefs
            else inc.devicePrefs + current.devicePrefs
        } else current.devicePrefs

        val incomingSharedMacs = if (isIncluded(BackupCategory.DEVICE_PREFS) || isIncluded(BackupCategory.PROFILES_AND_BASELINES)) {
            inc.sharedMacs
        } else emptySet()
        val mergedSharedMacs = com.lanaudit.app.model.IdentityMemory.allSharedMacs(
            storedShared = current.sharedMacs,
            saved = rawMergedDevicePrefs,
            currentShared = incomingSharedMacs
        )
        val mergedDevicePrefs = if (mergedSharedMacs.isNotEmpty()) {
            com.lanaudit.app.model.IdentityMemory.migrateSharedMacPrefs(rawMergedDevicePrefs, mergedSharedMacs)
        } else rawMergedDevicePrefs

        val mergedHistory = if (isIncluded(BackupCategory.AUDIT_HISTORY_AND_TIMELINE)) {
            mergeById(current.scanHistory, inc.scanHistory, preferBackup) { it.id }
                .sortedByDescending { it.timestampEpochMs }
                .take(200)
        } else current.scanHistory

        val mergedTimeline = if (isIncluded(BackupCategory.AUDIT_HISTORY_AND_TIMELINE)) {
            mergeById(current.timelineEvents, inc.timelineEvents, preferBackup) { it.id }
                .sortedByDescending { it.timestampEpochMs }
                .take(1000)
        } else current.timelineEvents

        val mergedNotifs = if (isIncluded(BackupCategory.AUDIT_HISTORY_AND_TIMELINE)) {
            mergeById(current.notificationEvents, inc.notificationEvents, preferBackup) { it.id }
                .sortedByDescending { it.timestampEpochMs }
                .take(400)
        } else current.notificationEvents

        val mergedFaults = if (isIncluded(BackupCategory.AUDIT_HISTORY_AND_TIMELINE)) {
            mergeById(current.faultHistory, inc.faultHistory, preferBackup) { it.id }
                .sortedByDescending { it.timestampEpochMs }
                .take(100)
        } else current.faultHistory

        val mergedIncidents = if (isIncluded(BackupCategory.AUDIT_HISTORY_AND_TIMELINE)) {
            mergeById(current.incidentRecords, inc.incidentRecords, preferBackup) { it.id }
                .sortedByDescending { it.capturedAtEpochMs }
                .take(100)
        } else current.incidentRecords

        val mergedOutages = if (isIncluded(BackupCategory.OUTAGES_AND_MONITORING_DATA)) {
            mergeById(current.outageEvents, inc.outageEvents, preferBackup) { it.id }
                .sortedByDescending { it.startedAtEpochMs }
        } else current.outageEvents

        val mergedSpans = if (isIncluded(BackupCategory.OUTAGES_AND_MONITORING_DATA)) {
            mergeById(current.monitoringSpans, inc.monitoringSpans, preferBackup) { it.id }
                .sortedByDescending { it.startedAtEpochMs }
        } else current.monitoringSpans

        val mergedVpnEvents = if (isIncluded(BackupCategory.OUTAGES_AND_MONITORING_DATA)) {
            mergeById(current.vpnEvents, inc.vpnEvents, preferBackup) { it.id }
                .sortedByDescending { it.timestampEpochMs }
        } else current.vpnEvents

        val mergedVpnExp = if (isIncluded(BackupCategory.OUTAGES_AND_MONITORING_DATA) && preferBackup) {
            inc.vpnExpectation
        } else current.vpnExpectation

        val mergedSurveys = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.signalSurveys, inc.signalSurveys, preferBackup) { it.id }
                .sortedByDescending { it.recordedAtEpochMs }
        } else current.signalSurveys

        val mergedProps = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.surveyProperties, inc.surveyProperties, preferBackup) { it.id }
        } else current.surveyProperties

        val mergedHeat = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.heatmapPoints, inc.heatmapPoints, preferBackup) { it.id }
        } else current.heatmapPoints

        val mergedWalls = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.virtualFloorWalls, inc.virtualFloorWalls, preferBackup) { it.id }
        } else current.virtualFloorWalls

        val mergedAps = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.proposedApNodes, inc.proposedApNodes, preferBackup) { it.id }
        } else current.proposedApNodes

        val mergedSamples = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            (current.wifiSamples + inc.wifiSamples)
                .distinctBy { it.timestampEpochMs }
                .sortedBy { it.timestampEpochMs }
                .takeLast(5000)
        } else current.wifiSamples

        val mergedRoaming = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            mergeById(current.roamingEvents, inc.roamingEvents, preferBackup) { it.id }
        } else current.roamingEvents

        val mergedLatency = if (isIncluded(BackupCategory.WIFI_SURVEYS_AND_HEATMAPS)) {
            (current.latencyHistory + inc.latencyHistory)
                .distinctBy { "${it.gatewayIp}_${it.measuredAtEpochMs}" }
                .sortedByDescending { it.measuredAtEpochMs }
                .take(200)
        } else current.latencyHistory

        val mergedAssets = if (isIncluded(BackupCategory.PERSONAL_ASSETS)) {
            mergeById(current.personalAssets, inc.personalAssets, preferBackup) { it.id }
                .sortedBy { it.name.lowercase() }
        } else current.personalAssets

        val mergedMaint = if (isIncluded(BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND)) {
            mergeById(current.routerMaintenanceRecords, inc.routerMaintenanceRecords, preferBackup) { it.id }
                .sortedByDescending { it.updatedAtEpochMs }
        } else current.routerMaintenanceRecords

        val mergedBroadband = if (isIncluded(BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND)) {
            val mergedSpeeds = mergeById(current.broadbandAccount.speedSamples, inc.broadbandAccount.speedSamples, preferBackup) { it.id }
            val mergedPrices = mergeById(current.broadbandAccount.priceHistory, inc.broadbandAccount.priceHistory, preferBackup) { it.id }
            val baseAcc = if (preferBackup || current.broadbandAccount.provider.isBlank()) inc.broadbandAccount else current.broadbandAccount
            baseAcc.copy(speedSamples = mergedSpeeds, priceHistory = mergedPrices)
        } else current.broadbandAccount

        val mergedPowerEq = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            mergeById(current.powerEquipment, inc.powerEquipment, preferBackup) { it.id }
        } else current.powerEquipment

        val mergedBat = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            mergeById(current.batterySources, inc.batterySources, preferBackup) { it.id }
        } else current.batterySources

        val mergedResChecks = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            current.resilienceChecklistIds + inc.resilienceChecklistIds
        } else current.resilienceChecklistIds

        val mergedPlaybooks = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            current.playbookCompletedStepIds + inc.playbookCompletedStepIds
        } else current.playbookCompletedStepIds

        val mergedBookmarks = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            current.bookmarkedArticleIds + inc.bookmarkedArticleIds
        } else current.bookmarkedArticleIds

        val mergedHandsetChecks = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS)) {
            current.handsetGuidedCheckIds + inc.handsetGuidedCheckIds
        } else current.handsetGuidedCheckIds

        val mergedDash = if (isIncluded(BackupCategory.POWER_RESILIENCE_AND_PREFS) && preferBackup) {
            inc.dashboardPrefs
        } else current.dashboardPrefs

        val combined = current.copy(
            schemaVersion = MAX_SUPPORTED_SCHEMA_VERSION,
            devicePrefs = mergedDevicePrefs,
            sharedMacs = mergedSharedMacs,
            scanHistory = mergedHistory,
            networkProfiles = mergedProfiles,
            activeProfileId = current.activeProfileId ?: inc.activeProfileId ?: mergedProfiles.firstOrNull()?.id,
            timelineEvents = mergedTimeline,
            signalSurveys = mergedSurveys,
            latencyHistory = mergedLatency,
            routerVerifications = mergedRouterVer,
            dashboardPrefs = mergedDash,
            faultHistory = mergedFaults,
            outageEvents = mergedOutages,
            monitoringSpans = mergedSpans,
            wifiSamples = mergedSamples,
            roamingEvents = mergedRoaming,
            surveyProperties = mergedProps,
            heatmapPoints = mergedHeat,
            vpnExpectation = mergedVpnExp,
            vpnEvents = mergedVpnEvents,
            handsetGuidedCheckIds = mergedHandsetChecks,
            personalAssets = mergedAssets,
            routerMaintenanceRecords = mergedMaint,
            broadbandAccount = mergedBroadband,
            powerEquipment = mergedPowerEq,
            batterySources = mergedBat,
            resilienceChecklistIds = mergedResChecks,
            bookmarkedArticleIds = mergedBookmarks,
            notificationEvents = mergedNotifs,
            incidentRecords = mergedIncidents,
            ipAllocations = mergedIpAlloc,
            virtualFloorWalls = mergedWalls,
            proposedApNodes = mergedAps,
            playbookCompletedStepIds = mergedPlaybooks
        )
        preserveLocalSecurityGuards(current, combined)
    }

    /**
     * F3 security invariant: Restore NEVER silently weakens local security posture
     * (never disables active biometric lock, never silently enables background monitoring,
     * never silently enables optional online diagnostics).
     */
    private fun preserveLocalSecurityGuards(
        localBefore: PersistedAuditStore,
        candidate: PersistedAuditStore
    ): PersistedAuditStore {
        return candidate.copy(
            privacySettings = localBefore.privacySettings.copy(
                biometricLockEnabled = localBefore.privacySettings.biometricLockEnabled,
                screenshotProtectionEnabled = localBefore.privacySettings.screenshotProtectionEnabled,
                onlineDiagnosticsEnabled = localBefore.privacySettings.onlineDiagnosticsEnabled,
                masterBlockAllExternalChecks = localBefore.privacySettings.masterBlockAllExternalChecks,
                autoLockTimeout = localBefore.privacySettings.autoLockTimeout
            ),
            monitoringSettings = candidate.monitoringSettings.copy(
                enabled = false // NEVER auto-enable passive monitoring after restore!
            ),
            lastBackupWrittenEpochMs = localBefore.lastBackupWrittenEpochMs,
            lastBackupVerifiedEpochMs = localBefore.lastBackupVerifiedEpochMs,
            lastBackupDeliveryState = localBefore.lastBackupDeliveryState,
            lastBackupStatusNote = localBefore.lastBackupStatusNote,
            lastEncryptedBackupEpochMs = localBefore.lastEncryptedBackupEpochMs
        )
    }

    private fun statusFor(included: Boolean, empty: Boolean): CategoryExportStatus = when {
        !included -> CategoryExportStatus.EXCLUDED
        empty -> CategoryExportStatus.EMPTY
        else -> CategoryExportStatus.INCLUDED
    }

    private fun isCategoryNonEmpty(s: PersistedAuditStore, cat: BackupCategory): Boolean = when (cat) {
        BackupCategory.PROFILES_AND_BASELINES -> s.networkProfiles.isNotEmpty() || s.routerVerifications.isNotEmpty() || s.ipAllocations.isNotEmpty()
        BackupCategory.DEVICE_PREFS -> s.devicePrefs.isNotEmpty()
        BackupCategory.AUDIT_HISTORY_AND_TIMELINE -> s.scanHistory.isNotEmpty() || s.timelineEvents.isNotEmpty() || s.faultHistory.isNotEmpty() || s.incidentRecords.isNotEmpty() || s.notificationEvents.isNotEmpty()
        BackupCategory.OUTAGES_AND_MONITORING_DATA -> s.outageEvents.isNotEmpty() || s.monitoringSpans.isNotEmpty() || s.vpnEvents.isNotEmpty() || s.vpnExpectation != VpnProfileExpectation()
        BackupCategory.WIFI_SURVEYS_AND_HEATMAPS -> s.signalSurveys.isNotEmpty() || s.surveyProperties.isNotEmpty() || s.heatmapPoints.isNotEmpty() || s.wifiSamples.isNotEmpty() ||
            s.virtualFloorWalls.isNotEmpty() || s.proposedApNodes.isNotEmpty() || s.roamingEvents.isNotEmpty() || s.latencyHistory.isNotEmpty()
        BackupCategory.PERSONAL_ASSETS -> s.personalAssets.isNotEmpty()
        BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND -> s.routerMaintenanceRecords.isNotEmpty() || s.broadbandAccount != BroadbandAccount()
        BackupCategory.POWER_RESILIENCE_AND_PREFS -> s.powerEquipment.isNotEmpty() || s.batterySources.isNotEmpty() || s.bookmarkedArticleIds.isNotEmpty() ||
            s.resilienceChecklistIds.isNotEmpty() || s.playbookCompletedStepIds.isNotEmpty() || s.handsetGuidedCheckIds.isNotEmpty() || s.dashboardPrefs != DashboardPreferences()
    }

    private fun computeCategoryDiff(
        cat: BackupCategory,
        status: CategoryExportStatus,
        cur: PersistedAuditStore,
        inc: PersistedAuditStore
    ): CategoryMergeDiff {
        val (curIds, incIds) = when (cat) {
            BackupCategory.PROFILES_AND_BASELINES -> cur.networkProfiles.map { it.id }.toSet() to inc.networkProfiles.map { it.id }.toSet()
            BackupCategory.DEVICE_PREFS -> cur.devicePrefs.keys to inc.devicePrefs.keys
            BackupCategory.AUDIT_HISTORY_AND_TIMELINE -> cur.scanHistory.map { it.id }.toSet() to inc.scanHistory.map { it.id }.toSet()
            BackupCategory.OUTAGES_AND_MONITORING_DATA -> cur.outageEvents.map { it.id }.toSet() to inc.outageEvents.map { it.id }.toSet()
            BackupCategory.WIFI_SURVEYS_AND_HEATMAPS -> (cur.signalSurveys.map { it.id } + cur.heatmapPoints.map { it.id } + cur.surveyProperties.map { it.id }).toSet() to
                (inc.signalSurveys.map { it.id } + inc.heatmapPoints.map { it.id } + inc.surveyProperties.map { it.id }).toSet()
            BackupCategory.PERSONAL_ASSETS -> cur.personalAssets.map { it.id }.toSet() to inc.personalAssets.map { it.id }.toSet()
            BackupCategory.ROUTER_MAINTENANCE_AND_BROADBAND -> cur.routerMaintenanceRecords.map { it.id }.toSet() to inc.routerMaintenanceRecords.map { it.id }.toSet()
            BackupCategory.POWER_RESILIENCE_AND_PREFS -> (cur.powerEquipment.map { it.id } + cur.batterySources.map { it.id }).toSet() to
                (inc.powerEquipment.map { it.id } + inc.batterySources.map { it.id }).toSet()
        }
        return if (status != CategoryExportStatus.INCLUDED) {
            CategoryMergeDiff(
                category = cat,
                status = status,
                additions = 0,
                conflictsOrUpdates = 0,
                preservedLocalOnly = curIds.size,
                wouldRemoveOnFullReplace = if (status == CategoryExportStatus.EMPTY) curIds.size else 0
            )
        } else {
            val additions = (incIds - curIds).size
            val conflicts = (incIds intersect curIds).size
            val localOnly = (curIds - incIds).size
            CategoryMergeDiff(
                category = cat,
                status = status,
                additions = additions,
                conflictsOrUpdates = conflicts,
                preservedLocalOnly = localOnly,
                wouldRemoveOnFullReplace = localOnly
            )
        }
    }

    private fun <T> mergeById(
        local: List<T>,
        incoming: List<T>,
        preferIncoming: Boolean,
        idSelector: (T) -> String
    ): List<T> {
        val map = LinkedHashMap<String, T>()
        if (preferIncoming) {
            local.forEach { map[idSelector(it)] = it }
            incoming.forEach { map[idSelector(it)] = it }
        } else {
            incoming.forEach { map[idSelector(it)] = it }
            local.forEach { map[idSelector(it)] = it }
        }
        return map.values.toList()
    }
}

/**
 * Outcome of delivering an encrypted backup to a user-selected destination (F5 fix).
 */
data class BackupDeliveryOutcome(
    val state: BackupDeliveryState,
    val writtenEpochMs: Long?,
    val verifiedEpochMs: Long?,
    val message: String,
    val historyRecordUpdated: Boolean = false
)

/**
 * Strictly separates writing/flushing/closing, read-back verification, and updating
 * the local backup timestamp record (F5 fix). Testable with mock providers.
 */
object BackupDeliveryCoordinator {

    suspend fun deliverAndVerify(
        openOutput: () -> OutputStream?,
        openReadBackInput: () -> InputStream?,
        passphrase: CharArray,
        writePayload: (OutputStream) -> Result<Unit>,
        recordOutcome: suspend (BackupDeliveryState, Long?, Long?, String) -> Boolean,
        nowProvider: () -> Long = { System.currentTimeMillis() }
    ): BackupDeliveryOutcome {
        val out = try {
            openOutput()
        } catch (t: Throwable) {
            val msg = "Destination rejected write: ${t.message ?: t.javaClass.simpleName}"
            recordOutcome(BackupDeliveryState.FAILED, null, null, msg)
            return BackupDeliveryOutcome(BackupDeliveryState.FAILED, null, null, msg)
        }

        if (out == null) {
            val msg = "Backup cancelled or destination unavailable."
            recordOutcome(BackupDeliveryState.CANCELLED, null, null, msg)
            return BackupDeliveryOutcome(BackupDeliveryState.CANCELLED, null, null, msg)
        }

        // Step 1: Write, flush, AND explicitly close (capturing close errors!)
        var writeFailed: Throwable? = null
        var cancelled = false
        try {
            val writeRes = writePayload(out)
            if (writeRes.isFailure) {
                val err = writeRes.exceptionOrNull()!!
                if (err is InterruptedException || err is kotlinx.coroutines.CancellationException) {
                    cancelled = true
                } else {
                    writeFailed = err
                }
            } else {
                out.flush()
            }
        } catch (t: InterruptedException) {
            cancelled = true
        } catch (t: kotlinx.coroutines.CancellationException) {
            cancelled = true
        } catch (t: Throwable) {
            writeFailed = t
        } finally {
            try {
                out.close()
            } catch (closeErr: Throwable) {
                if (writeFailed == null && !cancelled) {
                    writeFailed = closeErr
                }
            }
        }

        if (cancelled) {
            val msg = "Backup export cancelled — previous backup status preserved."
            recordOutcome(BackupDeliveryState.CANCELLED, null, null, msg)
            return BackupDeliveryOutcome(BackupDeliveryState.CANCELLED, null, null, msg)
        }
        if (writeFailed != null) {
            val msg = "Backup write/close failed (${writeFailed.message ?: writeFailed.javaClass.simpleName}) — previous backup status preserved."
            recordOutcome(BackupDeliveryState.FAILED, null, null, msg)
            return BackupDeliveryOutcome(BackupDeliveryState.FAILED, null, null, msg)
        }

        val writtenTs = nowProvider()

        // Step 2: Reopen & verify read-back where provider supports it
        val readIn = runCatching { openReadBackInput() }.getOrNull()
        if (readIn == null) {
            val msg = "Backup written & closed, but storage provider does not allow read-back verification."
            val saved = recordOutcome(BackupDeliveryState.WRITTEN_UNVERIFIABLE, writtenTs, null, msg)
            return BackupDeliveryOutcome(
                state = BackupDeliveryState.WRITTEN_UNVERIFIABLE,
                writtenEpochMs = writtenTs,
                verifiedEpochMs = null,
                message = if (saved) msg else "$msg (Note: local status timestamp could not be updated.)",
                historyRecordUpdated = saved
            )
        }

        val verifyRes = readIn.use { stream ->
            PortableBackupContainer.readAndVerifyBackupStream(stream, passphrase.copyOf())
        }
        if (verifyRes.isFailure) {
            val msg = "Backup read-back verification failed (${verifyRes.exceptionOrNull()?.message ?: "corrupted or truncated"}) — previous verified backup preserved."
            val saved = recordOutcome(BackupDeliveryState.CORRUPT_ON_READBACK, null, null, msg)
            return BackupDeliveryOutcome(
                state = BackupDeliveryState.CORRUPT_ON_READBACK,
                writtenEpochMs = null,
                verifiedEpochMs = null,
                message = msg,
                historyRecordUpdated = saved
            )
        }

        val verifiedTs = nowProvider()
        val msg = "Portable encrypted backup written and verified (${verifyRes.getOrThrow().attachmentsById.size} attachment(s) checked)."
        val saved = recordOutcome(BackupDeliveryState.VERIFIED, writtenTs, verifiedTs, msg)
        return BackupDeliveryOutcome(
            state = BackupDeliveryState.VERIFIED,
            writtenEpochMs = writtenTs,
            verifiedEpochMs = verifiedTs,
            message = if (saved) msg else "$msg (Note: backup file succeeded, but local history timestamp could not be saved.)",
            historyRecordUpdated = saved
        )
    }
}
