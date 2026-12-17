package com.lanaudit.app.monitoring

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Deterministic monitoring session lifecycle coordinator (C4 fix).
 *
 * Binds every monitoring span, outage, and delayed shutdown write to the EXACT
 * `sessionEpoch` captured when the session started — NEVER re-reading `repository.currentEpoch`
 * inside a delayed shutdown coroutine!
 *
 * Also exposes [invalidateAndDrain] registered with [AuditRepository] so `deleteAllApplicationData`
 * and `commitBoundBackupRestore` synchronously invalidate the active session and drain in-flight
 * operations before mutating durable storage.
 */
class MonitoringSessionCoordinator(
    private val repository: AuditRepository
) {
    private val sessionMutex = Mutex()
    private var activeSessionEpoch: Long? = null
    private var activeSpan: MonitoringSessionSpan? = null
    private var activeOutage: OutageEvent? = null

    val currentSessionEpoch: Long? get() = activeSessionEpoch

    suspend fun startSession(
        nowEpochMs: Long,
        elapsedRealtimeMs: Long,
        bootId: String,
        startedOffline: Boolean,
        isWifiConnected: Boolean,
        gatewayIp: String?,
        vpnActive: Boolean,
        isValidated: Boolean,
        rssiDbm: Int?,
        activeProfileName: String?
    ): Long = sessionMutex.withLock {
        val capturedEpoch = repository.currentEpoch
        activeSessionEpoch = capturedEpoch
        val span = MonitoringSessionSpan(
            id = UUID.randomUUID().toString(),
            startedAtEpochMs = nowEpochMs,
            endedAtEpochMs = null,
            networkProfileName = activeProfileName,
            startedElapsedRealtimeMs = elapsedRealtimeMs,
            bootId = bootId,
            startedOffline = startedOffline
        )
        activeSpan = span
        repository.upsertMonitoringSpan(span, expectedEpoch = capturedEpoch)

        if (startedOffline) {
            val outage = OutageEvent(
                id = UUID.randomUUID().toString(),
                startedAtEpochMs = nowEpochMs,
                startedElapsedRealtimeMs = elapsedRealtimeMs,
                bootId = bootId,
                lastObservedAtEpochMs = nowEpochMs,
                lastObservedElapsedRealtimeMs = elapsedRealtimeMs,
                outcome = OutageOutcome.ONGOING,
                category = if (isWifiConnected) OutageCategory.ANDROID_VALIDATION_FAILURE else OutageCategory.CONFIRMED_DEVICE_DISCONNECTION,
                networkProfileName = activeProfileName,
                wifiConnectedAtStart = isWifiConnected,
                gatewayIpAtStart = gatewayIp,
                vpnActiveAtStart = vpnActive,
                validatedAtStart = isValidated,
                rssiDbmAtStart = rssiDbm,
                note = "Monitoring started while offline/unvalidated"
            )
            activeOutage = outage
            repository.recordOutageEvent(outage, expectedEpoch = capturedEpoch)
        }
        capturedEpoch
    }

    suspend fun openOutageIfAbsent(
        outage: OutageEvent,
        sessionEpoch: Long? = activeSessionEpoch
    ): Boolean = sessionMutex.withLock {
        val ep = sessionEpoch ?: return@withLock false
        if (activeSessionEpoch != ep) return@withLock false
        activeOutage = outage
        repository.recordOutageEvent(outage, expectedEpoch = ep) is com.lanaudit.app.model.PersistenceResult.Success
    }

    /**
     * Stops monitoring cleanly, closing the captured span and any ongoing outage strictly under
     * the ORIGINAL [sessionEpoch] (never claiming recovery and never resurrecting records after
     * a concurrent delete/restore bumped the repository epoch!).
     */
    suspend fun stopSessionCleanly(
        nowEpochMs: Long,
        elapsedRealtimeMs: Long,
        beforeWriteBarrier: (suspend () -> Unit)? = null
    ): Boolean = sessionMutex.withLock {
        val capturedEpoch = activeSessionEpoch
        val spanToClose = activeSpan
        val openOutage = activeOutage
        activeSessionEpoch = null
        activeSpan = null
        activeOutage = null

        beforeWriteBarrier?.invoke()

        if (capturedEpoch == null) return@withLock false

        var allAccepted = true
        if (spanToClose != null) {
            val res = repository.upsertMonitoringSpan(
                spanToClose.copy(endedAtEpochMs = nowEpochMs, endedElapsedRealtimeMs = elapsedRealtimeMs),
                expectedEpoch = capturedEpoch
            )
            if (res !is com.lanaudit.app.model.PersistenceResult.Success) allAccepted = false
        }
        if (openOutage != null && openOutage.outcome == OutageOutcome.ONGOING) {
            val res = repository.recordOutageEvent(
                openOutage.copy(
                    lastObservedAtEpochMs = nowEpochMs,
                    lastObservedElapsedRealtimeMs = elapsedRealtimeMs,
                    monitoringEndedAtEpochMs = nowEpochMs,
                    monitoringEndedElapsedRealtimeMs = elapsedRealtimeMs,
                    outcome = OutageOutcome.MONITORING_ENDED,
                    note = "${openOutage.note} (Monitoring stopped — recovery not confirmed)".trim()
                ),
                expectedEpoch = capturedEpoch
            )
            if (res !is com.lanaudit.app.model.PersistenceResult.Success) allAccepted = false
        }
        // Only disable monitoring setting if our session epoch is still valid (never clobber post-reset state)
        if (repository.currentEpoch == capturedEpoch) {
            repository.updateMonitoringSettings { it.copy(enabled = false) }
        }
        allAccepted
    }

    /**
     * Called by [AuditRepository.invalidateAndDrainMonitoring] before destructive delete or restore:
     * acquires [sessionMutex] to drain any in-flight callback/shutdown and clears all session references.
     */
    suspend fun invalidateAndDrain() = sessionMutex.withLock {
        activeSessionEpoch = null
        activeSpan = null
        activeOutage = null
    }
}
