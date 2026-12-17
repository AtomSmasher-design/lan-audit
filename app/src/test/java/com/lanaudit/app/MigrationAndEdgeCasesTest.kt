package com.lanaudit.app

import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.model.AppPrivacySettings
import com.lanaudit.app.model.AuditTimelineEvent
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.network.DeviceClassifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationAndEdgeCasesTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun deserializesLegacyV1StoreWithoutDataLoss() {
        val legacyV1Json = """
            {
              "devicePrefs": {
                "2C:AA:8E:11:22:33": {
                  "isFavorite": true,
                  "customLabel": "Porch Wyze",
                  "userNotes": "Updated Dec",
                  "checkedChecklistIds": ["wyze_2fa", "wyze_firmware"]
                }
              },
              "scanHistory": [
                {
                  "id": "old-scan-1",
                  "timestampEpochMs": 1700000000000,
                  "subnetCidr": "192.168.1.0/24",
                  "wifiSsid": "HomeNet",
                  "gatewayIp": "192.168.1.1",
                  "isDeepScan": false,
                  "deviceCount": 1,
                  "cameraCount": 1,
                  "reviewCount": 0,
                  "devices": [
                    {
                      "id": "2C:AA:8E:11:22:33",
                      "ip": "192.168.1.42",
                      "mac": "2C:AA:8E:11:22:33",
                      "category": "CAMERA",
                      "isFavorite": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val migrated = json.decodeFromString<PersistedAuditStore>(legacyV1Json)
        assertEquals(1, migrated.scanHistory.size)
        assertEquals("Porch Wyze", migrated.devicePrefs["2C:AA:8E:11:22:33"]?.customLabel)
        assertTrue(migrated.devicePrefs["2C:AA:8E:11:22:33"]?.isFavorite == true)
        assertEquals(DeviceCategory.CAMERA, migrated.scanHistory.first().devices.first().category)
        // Confirm optional online diagnostics default to false after migration
        assertEquals(false, migrated.privacySettings.onlineDiagnosticsEnabled)
        assertEquals(false, migrated.monitoringSettings.enabled)
    }

    @Test
    fun manualCategoryOverridePersistsOverAutomaticClassification() {
        val raw = DeviceInfo(
            id = "2C:AA:8E:11:22:33",
            ip = "192.168.1.42",
            mac = "2C:AA:8E:11:22:33" // Normally inferred as CAMERA
        )
        val prefs = DeviceUserPrefs(categoryOverride = DeviceCategory.SMART_APPLIANCE)
        val classified = DeviceClassifier.classifyAndEnrich(raw, prefs)

        assertEquals(DeviceCategory.SMART_APPLIANCE, classified.category)
        assertTrue(classified.categoryManuallySet)
    }

    @Test
    fun emptyInventoryAndDisconnectedWifiMarksInsufficientData() {
        val offlineNet = NetworkContextInfo(isWifiConnected = false)
        val assessment = SecurityScoringEngine.evaluate(
            network = offlineNet,
            devices = emptyList(),
            routerChecklistCheckedIds = emptySet(),
            baselineExists = false,
            baselineComparison = null
        )
        assertTrue(assessment.insufficientData)
        assertTrue(assessment.coveragePercent < 35)
    }

    @Test
    fun handlesCorruptedAndEmptyImportedRouterDataSafely() {
        assertTrue(RouterClientListParser.parse("").isEmpty())
        assertTrue(RouterClientListParser.parse("not-an-ip 999.999.999.999 zz:zz:zz:zz:zz:zz").isEmpty())
        assertTrue(RouterClientListParser.parse("ExternalServer 1.1.1.1 00:11:22:33:44:55").isEmpty())
    }

    @Test
    fun retentionCutoffLogicRemovesExpiredEntriesAndPreservesRecentOnes() {
        val now = 1_800_000_000_000L
        val oldTs = now - (120L * 24L * 60L * 60L * 1000L) // 120 days old
        val recentTs = now - (5L * 24L * 60L * 60L * 1000L) // 5 days old

        val store = PersistedAuditStore(
            privacySettings = AppPrivacySettings(historyRetentionDays = 90),
            scanHistory = listOf(
                ScanHistoryEntry("old", oldTs, "192.168.1.0/24"),
                ScanHistoryEntry("recent", recentTs, "192.168.1.0/24")
            ),
            timelineEvents = listOf(
                AuditTimelineEvent("e1", oldTs, TimelineEventType.AUDIT_COMPLETED, title = "Old", detail = ""),
                AuditTimelineEvent("e2", recentTs, TimelineEventType.AUDIT_COMPLETED, title = "Recent", detail = "")
            ),
            latencyHistory = listOf(
                GatewayLatencyResult("192.168.1.1", 8, 8, measuredAtEpochMs = oldTs),
                GatewayLatencyResult("192.168.1.1", 8, 8, measuredAtEpochMs = recentTs)
            )
        )

        val cutoff = now - store.privacySettings.historyRetentionDays.toLong() * 24L * 60L * 60L * 1000L
        val prunedHistory = store.scanHistory.filter { it.timestampEpochMs >= cutoff }
        val prunedEvents = store.timelineEvents.filter { it.timestampEpochMs >= cutoff }
        val prunedLatency = store.latencyHistory.filter { it.measuredAtEpochMs >= cutoff }

        assertEquals(listOf("recent"), prunedHistory.map { it.id })
        assertEquals(listOf("e2"), prunedEvents.map { it.id })
        assertEquals(1, prunedLatency.size)
    }
}
