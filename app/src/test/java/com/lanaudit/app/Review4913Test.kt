package com.lanaudit.app

import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.inventory.QrCodeEngine
import com.lanaudit.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Review4913Test {
    private val home = NetworkContextInfo(localIp = "192.168.1.20", prefixLength = 24, subnetCidr = "192.168.1.0/24",
        gatewayIp = "192.168.1.1", wifiSsid = "Example", isWifiConnected = true)

    @Test fun localHttpDescriptionsAreAllowed() {
        // UPnP make and model come from http:// pages on the LAN. Android blocks those without this flag.
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }
        assertTrue(manifest.readText().contains("android:usesCleartextTraffic=\"true\""))
    }
    @Test fun registeredManufacturerIsNeverReplacedByACameraBrand() {
        fun vendor(prefix: String) = OuiDatabase.lookup("$prefix:00:00:01")!!
        assertTrue(vendor("28:80:88").vendor.contains("NETGEAR", true))
        assertTrue(vendor("0C:47:C9").vendor.contains("Amazon", true))
        assertTrue(vendor("F4:B8:5E").vendor.contains("Texas Instruments", true))
        // The possible-camera hint is kept alongside the real manufacturer.
        assertEquals("Arlo", vendor("28:80:88").cameraBrandHint)
        assertEquals("Blink", vendor("F4:B8:5E").cameraBrandHint)
        assertEquals("Eufy", vendor("8C:85:80").cameraBrandHint)
        assertEquals("Wyze", vendor("7C:78:B2").cameraBrandHint)
    }
    @Test fun anotherNetworkNeverUsesTheHomeBaseline() {
        val profile = NetworkProfile("p", "Home", 1, 1, BaselineComparisonEngine.createBaseline(
            home, listOf(DeviceInfo("g", "192.168.1.1", isGateway = true)), false, true))
        assertNull(IdentityMemory.matchingProfile(null, listOf(profile), "p", "10.0.0.1", "10.0.0.0/24"))
        assertEquals(profile, IdentityMemory.matchingProfile(null, listOf(profile), "p", "192.168.1.1", "192.168.1.0/24"))
        assertNull(IdentityMemory.fallbackProfile(home.copy(wifiSsid = "Cafe"), null, listOf(profile), "p"))
        // Back home with the Wi-Fi name hidden, the remembered profile is used again.
        assertEquals(profile, IdentityMemory.fallbackProfile(home.copy(wifiSsid = null), null, listOf(profile), "p"))
    }
    @Test fun assetLabelsTheScannerUsedToMissAreRead() {
        for (hex in listOf("F618EA9746C1D490", "B96057D421038490", "D3931B87E3E46C07", "12547B2273992E54")) {
            val matrix = QrCodeEngine.encodeMatrix("LA-ASSET-$hex", 240)
            assertEquals("LA-ASSET-$hex", QrCodeEngine.decodeFromRgbPixels(
                matrix.width, matrix.height, QrCodeEngine.matrixToRgbPixels(matrix)).getOrNull())
        }
    }
}
