package com.lanaudit.app

import com.lanaudit.app.model.*
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.ui.screens.coverageLabel
import org.junit.Assert.*
import org.junit.Test

class Corrective4910Test {
    private val device = DeviceInfo("a","192.168.1.10",mac="84:1B:77:00:00:01",identityScope="first")

    @Test fun securityCoverageCannotBecomeFormatString() {
        for (percent in 0..100) assertEquals("Coverage $percent% \u00b7 2.5/8", coverageLabel(percent,2.5,8))
    }
    @Test fun adapterRegistrationIsNotComputerBrand() {
        assertEquals("Device with Intel adapter",device.displayName)
        assertEquals("Laptop",device.copy(category=DeviceCategory.LAPTOP,categoryManuallySet=true).displayName)
        assertEquals("Intel",DeviceNames.adapter(device))
    }
    @Test fun ambiguousManufacturerOffersReview() {
        val camera = device.copy(mac="7C:78:B2:00:00:01")
        assertTrue(DeviceNames.possibleCamera(camera))
        assertEquals("Wyze device",camera.displayName)
        assertFalse(DeviceNames.possibleCamera(camera.copy(categoryManuallySet=true,category=DeviceCategory.IOT)))
        assertFalse(DeviceNames.possibleCamera(camera.copy(category=DeviceCategory.CAMERA)))
        assertFalse(DeviceNames.possibleCamera(camera.copy(isGateway=true)))
    }
    @Test fun restoreNameAfterRestartByMacRegardlessOfScope() {
        val saved = mapOf(IdentityMemory.key(device) to DeviceUserPrefs(customLabel = "Work PC", categoryOverride = DeviceCategory.LAPTOP))
        val restored = IdentityMemory.restoreEdits(device.copy(ip = "192.168.1.22"), saved)
        assertEquals("Work PC", restored.displayName)
        assertEquals(DeviceCategory.LAPTOP, restored.category)
        assertEquals(TrustClassification.UNKNOWN, restored.trust)
        // Same MAC ID restores even when scope/SSID changes or is null
        assertEquals("Work PC", IdentityMemory.restoreEdits(device.copy(identityScope = "other"), saved).customLabel)
        assertEquals("Work PC", IdentityMemory.restoreEdits(device.copy(identityScope = null), saved).customLabel)
        // Missing MAC does not inherit
        assertEquals("", IdentityMemory.restoreEdits(device.copy(mac = null), saved).customLabel)
    }
    @Test fun routerBrandFallbackIsLabelOnly() {
        val g = device.copy(isGateway=true,mac=null,hostname="hirouter.net")
        assertEquals("Huawei",DeviceNames.gatewayBrand(g))
        assertEquals("Huawei router",g.displayName)
        assertNull(DeviceNames.adapter(g))
        assertNull(DeviceNames.gatewayBrand(g.copy(isGateway=false)))
    }
    @Test fun noBlanketFireOrExtenderGuess() {
        assertEquals("Amazon Fire TV",device.copy(hostname="Firestick").displayName)
        assertEquals("TP-Link extender",InventoryNames.pageLabel("<title>Opening...</title>tplinkrepeater.net"))
        assertNull(InventoryNames.pageLabel("<title>Opening...</title>"))
        assertNotEquals("Amazon Fire TV",device.copy(hostname="Fireplace").displayName)
    }
    @Test fun selfTestCount() { assertEquals(12,AppSelfTestRunner.CHECK_COUNT) }
}
