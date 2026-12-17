package com.lanaudit.app

import com.lanaudit.app.data.RouterIdentityMatchState
import com.lanaudit.app.data.RouterIdentityMatcher
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.RouterIdentityKey
import com.lanaudit.app.model.RouterVerificationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterIsolationDefect004Test {

    private val homeProfile = NetworkProfile("home-1", "Home", 1000L, 1000L)
    private val travelProfile = NetworkProfile("travel-2", "Travel Router B", 1000L, 1000L)

    @Test
    fun homeRouterVerificationsNeverLeakToTravelRouterWithIdenticalGatewayIp() {
        val homeRecord = RouterVerificationRecord(
            id = "rec-home",
            profileId = homeProfile.id,
            routerIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "50:C7:BF:11:11:11", ssid = "HomeWiFi"),
            checkedIds = setOf("gw_admin_pass", "gw_firmware", "gw_upnp")
        )

        // Travel router uses the exact same 192.168.1.1 IP on a different profile/hardware
        val travelIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "94:83:C4:22:22:22", ssid = "TravelRouterNet")
        val travelRes = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = travelProfile,
            allRecords = listOf(homeRecord),
            currentIdentity = travelIdentity
        )
        assertTrue(travelRes.activeCheckedIds.isEmpty())
        assertEquals(RouterIdentityMatchState.NO_RECORD, travelRes.matchState)
    }

    @Test
    fun detectsRouterHardwareReplacementAndDoesNotInheritOldChecks() {
        val oldRouter = RouterVerificationRecord(
            id = "rec-home",
            profileId = homeProfile.id,
            routerIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "50:C7:BF:11:11:11", ssid = "HomeWiFi"),
            checkedIds = setOf("gw_admin_pass", "gw_firmware")
        )
        val replacementRouter = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "04:D4:C4:99:99:99", ssid = "HomeWiFi")

        val res = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = homeProfile,
            allRecords = listOf(oldRouter),
            currentIdentity = replacementRouter
        )
        assertEquals(RouterIdentityMatchState.HARDWARE_CHANGED, res.matchState)
        assertTrue(res.activeCheckedIds.isEmpty())
    }

    @Test
    fun isolatesIdenticalGatewayIpAcrossDifferentSsidsWhenMacUnavailable() {
        val homeRecord = RouterVerificationRecord(
            id = "rec-home",
            profileId = homeProfile.id,
            routerIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = null, ssid = "HomeWiFi"),
            checkedIds = setOf("gw_admin_pass")
        )
        val hotelSameIp = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = null, ssid = "HotelGuestWiFi")

        val res = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = homeProfile,
            allRecords = listOf(homeRecord),
            currentIdentity = hotelSameIp
        )
        assertEquals(RouterIdentityMatchState.DIFFERENT_NETWORK, res.matchState)
        assertTrue(res.activeCheckedIds.isEmpty())
    }

    @Test
    fun requiresManualConfirmationWhenBothMacAndSsidAreMissing() {
        val record = RouterVerificationRecord(
            id = "rec-home",
            profileId = homeProfile.id,
            routerIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = null, ssid = null),
            checkedIds = setOf("gw_admin_pass", "gw_upnp")
        )
        val unknownNet = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = null, ssid = null)

        val unconfirmed = RouterIdentityMatcher.resolveForCurrentGateway(homeProfile, listOf(record), unknownNet)
        assertEquals(RouterIdentityMatchState.IP_ONLY_UNCERTAIN, unconfirmed.matchState)
        assertTrue(unconfirmed.activeCheckedIds.isEmpty())

        val confirmed = RouterIdentityMatcher.resolveForCurrentGateway(
            activeProfile = homeProfile,
            allRecords = listOf(record),
            currentIdentity = unknownNet,
            manualIdentityConfirmedForKey = "${homeProfile.id}|192.168.1.1"
        )
        assertEquals(RouterIdentityMatchState.EXACT_MATCH, confirmed.matchState)
        assertEquals(setOf("gw_admin_pass", "gw_upnp"), confirmed.activeCheckedIds)
    }

    @Test
    fun marksMigratedChecksAsRequiringReviewRatherThanAutoVerified() {
        val migrated = RouterVerificationRecord(
            id = "rec-mig",
            profileId = homeProfile.id,
            routerIdentity = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "50:C7:BF:11:11:11", ssid = "HomeWiFi"),
            checkedIds = setOf("gw_admin_pass"),
            migratedRequiresReview = true
        )
        val curr = RouterIdentityKey(gatewayIp = "192.168.1.1", gatewayMac = "50:C7:BF:11:11:11", ssid = "HomeWiFi")

        val res = RouterIdentityMatcher.resolveForCurrentGateway(homeProfile, listOf(migrated), curr)
        assertEquals(RouterIdentityMatchState.MIGRATED_REQUIRES_REVIEW, res.matchState)
        assertTrue(res.activeCheckedIds.isEmpty())
    }
}
