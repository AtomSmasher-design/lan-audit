package com.lanaudit.app

import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.ExposureSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.RtspProbeResult
import com.lanaudit.app.model.SsdpInfo
import com.lanaudit.app.network.DeviceClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceClassifierTest {

    @Test
    fun classifiesWyzeCameraWithTailoredChecklistAndNotes() {
        val raw = DeviceInfo(
            id = "2C:AA:8E:11:22:33",
            ip = "192.168.1.45",
            mac = "2C:AA:8E:11:22:33",
            openPorts = listOf(PortFinding(554, "RTSP"))
        )
        val result = DeviceClassifier.classifyAndEnrich(
            raw = raw,
            prefs = DeviceUserPrefs(checkedChecklistIds = setOf("wyze_2fa"))
        )

        assertEquals(DeviceCategory.CAMERA, result.category)
        assertEquals("Wyze", result.cameraBrandHint)
        assertTrue(result.notes.any { it.contains("Wyze", ignoreCase = true) })
        assertTrue(result.notes.any { it.contains("RTSP port open", ignoreCase = true) })
        assertTrue(result.notes.any { it.contains("No obvious web interface", ignoreCase = true) })
        assertTrue(result.needsReview)
        assertEquals(1, result.completedChecklistCount)
        assertTrue(result.checklist.any { it.id == "wyze_2fa" && it.checked })
    }

    @Test
    fun flagsUnauthenticatedRtspAsWarning() {
        val raw = DeviceInfo(
            id = "192.168.1.60",
            ip = "192.168.1.60",
            openPorts = listOf(PortFinding(554, "RTSP")),
            rtspProbe = RtspProbeResult(
                port = 554,
                status = RtspCheckStatus.OPEN_NO_AUTH,
                summary = "RTSP returned 200 without auth"
            )
        )
        val result = DeviceClassifier.classifyAndEnrich(raw)
        assertEquals(ExposureSeverity.WARNING, result.maxExposureSeverity)
    }

    @Test
    fun flagsRouterWithUpnpAndWeakWifiSecurity() {
        val gateway = DeviceInfo(
            id = "50:C7:BF:AA:BB:CC",
            ip = "192.168.1.1",
            mac = "50:C7:BF:AA:BB:CC",
            isGateway = true,
            ssdpInfo = SsdpInfo(
                friendlyName = "Archer AX55",
                manufacturer = "TP-Link",
                deviceType = "urn:schemas-upnp-org:device:InternetGatewayDevice:1"
            ),
            openPorts = listOf(PortFinding(80, "HTTP", httpTitle = "TP-Link Router"))
        )
        val net = NetworkContextInfo(
            localIp = "192.168.1.100",
            gatewayIp = "192.168.1.1",
            wifiSecurityLabel = "Open (Unencrypted)"
        )
        val result = DeviceClassifier.classifyAndEnrich(gateway, networkContext = net)
        assertEquals(DeviceCategory.ROUTER, result.category)
        assertEquals(ExposureSeverity.WARNING, result.maxExposureSeverity)
        assertTrue(result.exposureFlags.any { it.title.contains("UPnP IGD") })
        assertTrue(result.exposureFlags.any { it.title.contains("Weak Wi-Fi") })
        assertTrue(result.checklist.any { it.id == "gw_upnp" })
    }

    @Test
    fun sortsFavoritesFirstThenGatewayThenCameras() {
        val phone = DeviceInfo(id = "p", ip = "192.168.1.20", category = DeviceCategory.PHONE_OR_TABLET)
        val gateway = DeviceInfo(id = "g", ip = "192.168.1.1", isGateway = true, category = DeviceCategory.ROUTER)
        val pinnedCam = DeviceInfo(id = "c", ip = "192.168.1.88", category = DeviceCategory.CAMERA, isFavorite = true)
        val otherCam = DeviceInfo(id = "c2", ip = "192.168.1.89", category = DeviceCategory.CAMERA)

        val sorted = DeviceClassifier.sortDevices(listOf(phone, otherCam, gateway, pinnedCam))
        assertEquals(listOf("c", "g", "c2", "p"), sorted.map { it.id })
    }
}
