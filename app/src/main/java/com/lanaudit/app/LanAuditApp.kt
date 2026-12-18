package com.lanaudit.app

import android.app.Application
import com.lanaudit.app.data.AuditRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point owning the single process-wide AuditRepository source of truth (F1 fix).
 * All ViewModels, Services (NetworkMonitorService), imports, and background jobs share this exact
 * repository instance so concurrent writes are strictly serialised and never read stale caches.
 */
class LanAuditApp : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val auditRepository: AuditRepository by lazy {
        AuditRepository(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        // Reconcile any abandoned staged attachment files left by an interrupted write/crash (F2 fix)
        applicationScope.launch {
            runCatching {
                com.lanaudit.app.data.OuiDatabase.prewarm()
                com.lanaudit.app.data.OuiDatabase.online = auditRepository.loadStore().manufacturerCache
                auditRepository.cleanupAbandonedStagedAttachments()
            }
        }
    }
}
