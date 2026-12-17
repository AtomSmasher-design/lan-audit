package com.lanaudit.app

import com.lanaudit.app.data.ExportFormatter
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.monitoring.NetworkMonitorService
import com.lanaudit.app.security.BackupMetadataHeader
import com.lanaudit.app.security.EncryptedStoreCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionAndBackupTest {

    @Test
    fun redactsAllSensitiveNetworkAndDeviceIdentifiersConsistently() {
        val net = NetworkContextInfo(
            localIp = "192.168.1.50",
            subnetCidr = "192.168.1.0/24",
            gatewayIp = "192.168.1.1",
            wifiSsid = "CanaryHomeWiFi-901",
            wifiBssid = "AA:BB:CC:DD:EE:FF",
            dnsServers = listOf("192.168.1.1", "9.9.9.9"),
            privateDnsHost = "dns.example-private.net"
        )
        val devices = listOf(
            DeviceInfo(
                id = "2C:AA:8E:11:22:33",
                ip = "192.168.1.42",
                mac = "2C:AA:8E:11:22:33",
                hostname = "camera-front-door.local",
                customLabel = "Front Door Camera",
                ownerLabel = "CanaryOwner-Alpha",
                locationRoom = "Hallway",
                userNotes = "Serial 12345",
                category = DeviceCategory.CAMERA
            )
        )

        val model = RedactionEngine.buildRedactedModel(net, devices)
        val redactedCsv = ExportFormatter.toRedactedCsvFromModel(model)
        val redactedJson = ExportFormatter.toJsonExport(net, devices, redacted = true)

        assertEquals("Network-01", model.network.networkAlias)
        assertTrue(model.devices.first().ipAlias.startsWith("192.0.2."))
        assertTrue(model.devices.first().macAlias.startsWith("02:00:00:"))

        for (secret in listOf("CanaryHomeWiFi-901", "192.168.1.42", "2C:AA:8E:11:22:33", "Front Door Camera", "CanaryOwner-Alpha", "Hallway", "Serial 12345", "dns.example-private.net")) {
            assertFalse("Redacted CSV leaked $secret", redactedCsv.contains(secret, ignoreCase = true))
            assertFalse("Redacted JSON leaked $secret", redactedJson.contains(secret, ignoreCase = true))
        }
    }

    @Test
    fun passphraseEncryptedV3BackupRoundTripsWithMetadataAndRejectsWrongPassword() {
        val payload = "{\"schemaVersion\":3,\"test\":\"ok\"}".toByteArray(Charsets.UTF_8)
        val meta = BackupMetadataHeader(formatVersion = 3, appVersionName = "2.0.1", profileCount = 2, auditCount = 5)
        val encrypted = EncryptedStoreCipher.encryptBackupWithPassphrase(payload, "CorrectHorseBattery99".toCharArray(), meta)

        val decrypted = EncryptedStoreCipher.decryptBackupWithPassphraseDetailed(encrypted, "CorrectHorseBattery99".toCharArray())
        assertTrue(decrypted.isSuccess)
        assertEquals(3, decrypted.getOrThrow().formatVersion)
        assertNotNull(decrypted.getOrThrow().metadata)
        assertEquals(2, decrypted.getOrThrow().metadata?.profileCount)
        assertEquals("{\"schemaVersion\":3,\"test\":\"ok\"}", String(decrypted.getOrThrow().payloadBytes, Charsets.UTF_8))

        val wrong = EncryptedStoreCipher.decryptBackupWithPassphrase(encrypted, "WrongPassphrase99".toCharArray())
        assertTrue(wrong.isFailure)
    }

    @Test
    fun evaluatesQuietHoursAcrossMidnightCorrectly() {
        val settings = MonitoringSettings(quietHoursEnabled = true, quietStartHour = 22, quietEndHour = 7)
        assertTrue(NetworkMonitorService.isWithinQuietHours(settings, 23))
        assertTrue(NetworkMonitorService.isWithinQuietHours(settings, 2))
        assertFalse(NetworkMonitorService.isWithinQuietHours(settings, 7))
        assertFalse(NetworkMonitorService.isWithinQuietHours(settings, 14))
    }
}
