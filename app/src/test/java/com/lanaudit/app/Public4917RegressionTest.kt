package com.lanaudit.app

import com.lanaudit.app.model.*
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.liveDevicesForImport
import com.lanaudit.app.ui.inventoryAfterSync
import com.lanaudit.app.ui.PastAuditExportResolver
import org.junit.Assert.*
import org.junit.Test

class Public4917RegressionTest {
    private val a = DeviceInfo("old", "192.168.1.9", mac = "02:11:22:33:44:66")
    private val b = a.copy(id = "other", ip = "192.168.1.10")
    private val audit = ScanHistoryEntry("past", 1L, "192.168.1.0/24", devices = listOf(a))
    private val state = LanAuditUiState(devices = listOf(a), loadedHistoryEntry = audit)

    @Test fun returningAddressOwnsLegacyTrustWhenMacSplits() {
        val history = IdentityMemory.recordIp(listOf(a.ip, b.ip), a.ip)
        assertEquals(listOf(b.ip, a.ip), history)
        val prefs = DeviceUserPrefs(customLabel = "Test", trust = TrustClassification.TRUSTED, ipHistory = history)
        val shared = setOf(a.mac!!)
        val split = IdentityMemory.migrateSharedMacPrefs(mapOf(IdentityMemory.key(a) to prefs), shared)
        assertEquals(prefs, IdentityMemory.lookupPrefs(a, split, shared))
        assertNull(IdentityMemory.lookupPrefs(b, split, shared))
    }

    @Test fun deletingViewedAuditCannotLeaveItsInventoryAsLive() {
        assertTrue(inventoryAfterSync(state, null, null).isEmpty())
        assertEquals(listOf(a), inventoryAfterSync(state, audit, null))
        assertEquals(listOf(b), inventoryAfterSync(state, null, listOf(b)))
        assertEquals(listOf(a), inventoryAfterSync(state.copy(loadedHistoryEntry = null), null, null))
    }

    @Test fun historicalExportUsesOriginalDetailsAfterLaterEdits() {
        val edited = state.copy(devices = listOf(a.copy(customLabel = "Later name")))
        assertEquals(audit.devices, PastAuditExportResolver.resolve(edited).devices)
    }

    @Test fun routerImportExcludesHistoricalInventoryButKeepsLiveDevices() {
        assertTrue(state.liveDevicesForImport().isEmpty())
        assertEquals(listOf(a), state.copy(loadedHistoryEntry = null).liveDevicesForImport())
    }

    @Test fun cachedStoreCannotStartCollectorsBeforeMakerFieldsExist() {
        val path = "src/main/java/com/lanaudit/app/ui/LanAuditViewModel.kt"
        val src = listOf(path, "app/$path").map { java.io.File(it) }.first { it.isFile }
            .readText().substringAfter("class LanAuditViewModel(")
        val startup = src.indexOf("    init {")
        assertTrue(startup > 0)
        for (field in listOf("val makerQueue =", "val nearbyMacs =", "var makerJob:")) {
            assertTrue("$field must be initialised before startup", src.indexOf(field) in 0 until startup)
        }
    }
}
