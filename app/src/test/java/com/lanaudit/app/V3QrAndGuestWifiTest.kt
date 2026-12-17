package com.lanaudit.app

import com.lanaudit.app.inventory.AssetQrScanValidation
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.inventory.WifiQrSecurityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V3QrAndGuestWifiTest {

    @Test
    fun opaqueAssetIdFormatAndRoundTripQrDecode() {
        val id1 = QrCodeEngine.generateOpaqueAssetId()
        val id2 = QrCodeEngine.generateOpaqueAssetId()
        assertTrue(id1.matches(Regex("^LA-ASSET-[0-9A-F]{16}$")))
        assertTrue(id1 != id2)

        val matrix = QrCodeEngine.encodeMatrix(id1, 260)
        val rgb = QrCodeEngine.matrixToRgbPixels(matrix)
        val decoded = QrCodeEngine.decodeFromRgbPixels(matrix.width, matrix.height, rgb)
        assertTrue(decoded.isSuccess)
        assertEquals(id1, decoded.getOrThrow())

        val validated = QrCodeEngine.validateAssetQrPayload(decoded.getOrThrow())
        assertTrue(validated is AssetQrScanValidation.ValidOpaqueAssetId)
        assertEquals(id1, (validated as AssetQrScanValidation.ValidOpaqueAssetId).opaqueId)
    }

    @Test
    fun assetQrScannerRejectsUrlsIntentsCommandsAndWifiPayloads() {
        val rejectedSamples = listOf(
            "https://malicious.example/payload",
            "http://192.168.1.1/admin",
            "intent://scan/#Intent;scheme=app;end",
            "javascript:alert(1)",
            "WIFI:T:WPA;S:Guest;P:secret;H:false;;",
            "AA:BB:CC:DD:EE:FF",
            "LA-ASSET-SHORT"
        )
        rejectedSamples.forEach { sample ->
            val res = QrCodeEngine.validateAssetQrPayload(sample)
            assertTrue("Must reject '$sample'", res is AssetQrScanValidation.Rejected)
        }
    }

    @Test
    fun guestWifiQrEscapesSpecialCharactersAndEncodesCleanly() {
        val res = QrCodeEngine.buildGuestWifiQrPayload(
            ssid = "Guest's;Office:Wi-Fi",
            password = """P@ss;word\12,"3""",
            security = WifiQrSecurityType.WPA,
            hidden = true
        )
        assertTrue(res.isSuccess)
        val payload = res.getOrThrow()
        assertEquals(
            """WIFI:T:WPA;S:Guest's\;Office\:Wi-Fi;P:P@ss\;word\\12\,\"3;H:true;;""",
            payload
        )

        // Verify real ZXing QR round-trip of the guest payload
        val matrix = QrCodeEngine.encodeMatrix(payload, 300)
        val decoded = QrCodeEngine.decodeFromRgbPixels(matrix.width, matrix.height, QrCodeEngine.matrixToRgbPixels(matrix))
        assertEquals(payload, decoded.getOrThrow())
    }

    @Test
    fun guestWifiQrRejectsMissingSsidOrMissingWpaPassword() {
        assertTrue(QrCodeEngine.buildGuestWifiQrPayload("", "pass", WifiQrSecurityType.WPA, false).isFailure)
        assertTrue(QrCodeEngine.buildGuestWifiQrPayload("GuestNet", "", WifiQrSecurityType.WPA, false).isFailure)
        assertTrue(QrCodeEngine.buildGuestWifiQrPayload("OpenCafe", "", WifiQrSecurityType.NOPASS, false).isSuccess)
    }
}
