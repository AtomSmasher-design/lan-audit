package com.lanaudit.app

import com.lanaudit.app.data.AtomicFileBackend
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.BaselineComparisonEngine
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.RestoreMode
import com.lanaudit.app.data.SecurityScoringEngine
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.diagnostics.NetworkBriefingEngine
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
import com.lanaudit.app.diagnostics.VpnPrivacyEngine
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.model.VpnProfileExpectation
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.PastAuditExportResolver
import com.lanaudit.app.ui.auditsOf
import com.lanaudit.app.ui.baselineNetworkProblem
import com.lanaudit.app.ui.isAwayFromList
import com.lanaudit.app.ui.lastAuditHere
import com.lanaudit.app.ui.liveDevicesForImport
import com.lanaudit.app.ui.networkOfImport
import com.lanaudit.app.ui.nextInventory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** v4.9.18: the newest audit is the normal device list, wherever the phone is and after every restart. */
class Fixes4918Test {

    private val home = NetworkContextInfo(
        localIp = "192.168.1.20", subnetCidr = "192.168.1.0/24", gatewayIp = "192.168.1.254", wifiSsid = "Home",
        ipv4Available = true, transportLabel = "Wi-Fi", isWifiConnected = true
    )
    private val mobile = NetworkContextInfo(localIp = "10.44.1.7", subnetCidr = "10.44.1.4/30", transportLabel = "Mobile Data")
    private val router = DeviceInfo("D8:0D:17:00:00:01", "192.168.1.254", mac = "D8:0D:17:00:00:01", isGateway = true)
    private val tv = DeviceInfo(
        "00:1A:11:00:00:02", "192.168.1.30", mac = "00:1A:11:00:00:02",
        customLabel = "Lounge TV", trust = TrustClassification.TRUSTED
    )
    private val noMac = DeviceInfo("192.168.1.40", "192.168.1.40")
    private val newest = ScanHistoryEntry(
        "new", 2_000L, "192.168.1.0/24", wifiSsid = "Home", gatewayIp = "192.168.1.254", devices = listOf(router, tv, noMac)
    )
    private val hotelTv = DeviceInfo("10.0.0.42", "10.0.0.42", hostname = "Hotel-TV")
    private val older = ScanHistoryEntry(
        "old", 1_000L, "10.0.0.0/24", wifiSsid = "Hotel", gatewayIp = "10.0.0.1", devices = listOf(hotelTv)
    )
    private val history = listOf(newest, older)
    private val profile = NetworkProfile(
        "p1", "Home", 1L, 1L,
        baseline = BaselineComparisonEngine.createBaseline(home, newest.devices, shizukuAvailable = true, locationPermissionGranted = true, nowEpochMs = 1L)
    )

    /** What the app shows after being closed and opened again with the phone on [network]. */
    private fun reopened(network: NetworkContextInfo, saved: List<ScanHistoryEntry> = history): LanAuditUiState {
        val next = nextInventory(LanAuditUiState(), saved, showLatestAudit = true)
        return LanAuditUiState(
            network = network, devices = next.devices.orEmpty(), loadedHistoryEntry = next.openedAudit,
            inventoryNetwork = next.network, inventoryAuditId = next.auditId, history = saved,
            networkProfiles = listOf(profile), activeProfileId = profile.id
        )
    }

    private fun opened(entry: ScanHistoryEntry, network: NetworkContextInfo = home) = reopened(network).copy(
        devices = entry.devices, loadedHistoryEntry = entry,
        inventoryNetwork = entry.toAuditNetworkContext(), inventoryAuditId = entry.id
    )

    @Test
    fun reopeningAtHomeShowsTheNewestAuditAsTheNormalList() {
        val state = reopened(home)
        assertFalse("The newest audit is not a past audit", state.isViewingPastAudit)
        assertEquals(newest.devices, state.devices)
        assertEquals("The saved network must be found so the comparison shows", profile, state.activeProfile)
        assertTrue(state.canSaveBaseline)
        assertNull(state.baselineNetworkProblem())
        assertFalse(state.isAwayFromList())
        assertEquals(home, state.listNetwork)
        val exported = PastAuditExportResolver.resolve(state)
        assertEquals(home, exported.network)
        assertEquals("Lounge TV", exported.devices.single { it.ip == tv.ip }.customLabel)
        assertEquals(TrustClassification.TRUSTED, exported.devices.single { it.ip == tv.ip }.trust)
    }

    @Test
    fun reopeningAwayFromWifiKeepsTheListAndItsOwnNetwork() {
        val state = reopened(mobile)
        assertFalse(state.isViewingPastAudit)
        assertEquals(newest.devices, state.devices)
        assertEquals(profile, state.activeProfile)
        assertFalse("Mobile data details must never go into a baseline", state.canSaveBaseline)
        assertNotNull(state.baselineNetworkProblem())
        assertTrue(state.isAwayFromList())
        val exported = PastAuditExportResolver.resolve(state).network
        assertEquals("192.168.1.0/24", exported.subnetCidr)
        assertEquals("Home", exported.wifiSsid)
        assertEquals("Not recorded", exported.transportLabel)
    }

    @Test
    fun anotherNetworkIsRecognisedByAnyKnownDifferenceAndNeverByAMissingDetail() {
        val elsewhere = listOf(
            home.copy(subnetCidr = "192.168.0.0/24"),
            home.copy(gatewayIp = "192.168.1.1"),
            home.copy(wifiSsid = "Cafe")
        )
        for (net in elsewhere) {
            val state = reopened(net)
            assertTrue("$net", state.isListFromAnotherNetwork)
            assertFalse(state.canSaveBaseline)
            assertTrue(state.baselineNetworkProblem()!!.contains("different network"))
            assertTrue(state.isAwayFromList())
            assertTrue("A router list from here must not join the other network's devices", state.liveDevicesForImport().isEmpty())
            assertEquals("Home", PastAuditExportResolver.resolve(state).network.wifiSsid)
            assertEquals("The list is still from home", profile, state.activeProfile)
        }
        for (net in listOf(home.copy(wifiSsid = null), home.copy(gatewayIp = null), home.copy(subnetCidr = null))) {
            assertFalse("$net", reopened(net).isListFromAnotherNetwork)
            assertTrue(reopened(net).canSaveBaseline)
        }
        val nameless = reopened(home, listOf(newest.copy(wifiSsid = null, subnetCidr = "Local LAN")))
        assertFalse(nameless.isListFromAnotherNetwork)
    }

    @Test
    fun anOpenedOlderAuditStaysOpenUntilItIsClosedDeletedOrTheNewestLeft() {
        val viewing = opened(older)
        assertTrue(viewing.isViewingPastAudit)
        assertFalse(viewing.canSaveBaseline)
        assertEquals("Hotel", viewing.listNetwork.wifiSsid)

        val kept = nextInventory(viewing, history)
        assertEquals(older, kept.openedAudit)
        assertNull("Nothing about the list changes", kept.devices)
        assertEquals("Hotel", kept.network?.wifiSsid)

        for (back in listOf(
            nextInventory(viewing, listOf(newest)),
            nextInventory(viewing, history, closeOpenedAudit = true),
            nextInventory(viewing, history, showLatestAudit = true)
        )) {
            assertNull(back.openedAudit)
            assertEquals(newest.devices, back.devices)
            assertEquals("Home", back.network?.wifiSsid)
            assertEquals("new", back.auditId)
        }

        val nowNewest = nextInventory(viewing, listOf(older))
        assertNull("Once it is the newest audit it is the normal list", nowNewest.openedAudit)
        assertEquals(older.devices, nowNewest.devices)

        val cleared = nextInventory(viewing, emptyList(), closeOpenedAudit = true)
        assertEquals(emptyList<DeviceInfo>(), cleared.devices)
        assertNull(cleared.network)
        assertNull(cleared.auditId)
    }

    @Test
    fun deletingTheAuditOnScreenNeverLeavesItsDevicesBehind() {
        val state = reopened(home)
        assertNull("An unrelated save changes nothing", nextInventory(state, history).devices)

        val next = nextInventory(state, listOf(older))
        assertEquals(older.devices, next.devices)
        assertEquals("Hotel", next.network?.wifiSsid)
        assertEquals("old", next.auditId)
        assertEquals(emptyList<DeviceInfo>(), nextInventory(state, emptyList()).devices)

        val unsaved = state.copy(inventoryAuditId = null)
        assertNull("A list that is not from a saved audit stays", nextInventory(unsaved, listOf(older)).devices)
    }

    @Test
    fun aNewAuditReplacesTheListAndAnEditKeepsIt() {
        val found = listOf(router, noMac)
        val audited = newest.copy(id = "latest", devices = found)
        val after = nextInventory(opened(older), listOf(audited) + history, found, home, closeOpenedAudit = true)
        assertNull(after.openedAudit)
        assertEquals(found, after.devices)
        assertEquals(home, after.network)
        assertEquals("latest", after.auditId)

        val edited = listOf(hotelTv.copy(customLabel = "Room 4"))
        val edit = nextInventory(opened(older), history, edited)
        assertEquals("Editing a device must not close the audit being viewed", older, edit.openedAudit)
        assertEquals(edited, edit.devices)
        assertEquals("Hotel", edit.network?.wifiSsid)
        assertEquals("old", edit.auditId)
    }

    @Test
    fun routerListJoinsOnlyTheNetworkItBelongsTo() {
        assertEquals(newest.devices, reopened(home).liveDevicesForImport(listOf("192.168.1.77")))
        assertEquals("A guest range on the same router still joins", newest.devices, reopened(home).liveDevicesForImport(listOf("192.168.5.2")))
        assertTrue(opened(newest.copy(id = "x")).liveDevicesForImport(listOf("192.168.1.77")).isEmpty())

        val away = reopened(mobile)
        assertEquals(newest.devices, away.liveDevicesForImport(listOf("192.168.1.77", "192.168.5.2")))
        assertTrue("None of these addresses are on the list's network", away.liveDevicesForImport(listOf("192.168.0.5")).isEmpty())

        val cafe = home.copy(localIp = "10.9.9.2", subnetCidr = "10.9.9.0/24", gatewayIp = "10.9.9.1", wifiSsid = "Cafe")
        assertEquals("Plainly the home router's list", newest.devices, reopened(cafe).liveDevicesForImport(listOf("192.168.1.77")))
        assertTrue(reopened(cafe).liveDevicesForImport(listOf("10.9.9.7")).isEmpty())
        val twin = home.copy(wifiSsid = "Cafe")
        assertTrue("Same addresses at another place cannot be told apart", reopened(twin).liveDevicesForImport(listOf("192.168.1.77")).isEmpty())
    }

    @Test
    fun aListFromPastedAddressesIsNeverSavedAsAnotherNetwork() {
        assertEquals(home, networkOfImport(home, listOf("192.168.1.77", "192.168.5.2")))
        val pastedOnMobile = networkOfImport(mobile, listOf("192.168.1.77"))
        assertEquals("192.168.1.0/24", pastedOnMobile.subnetCidr)
        assertNull("The phone's mobile details do not describe that network", pastedOnMobile.gatewayIp)

        val imported = LanAuditUiState(network = home, devices = listOf(noMac), inventoryNetwork = networkOfImport(home, listOf("172.16.0.9")))
        assertFalse("These devices are not on the Wi-Fi the phone is using", imported.canSaveBaseline)
        assertTrue(imported.copy(inventoryNetwork = pastedOnMobile).canSaveBaseline)
    }

    /** The score of the same list must not move just because the phone left the house. */
    @Test
    fun theScoreStaysTheSameAwayFromTheNetwork() {
        val live = home.copy(wifiSecurityLabel = "WPA2-Personal (PSK)", privateDnsMode = "Off / Standard DNS")
        val recorded = newest.copy(wifiSecurityLabel = live.wifiSecurityLabel, privateDnsMode = live.privateDnsMode)
        fun score(state: LanAuditUiState) = SecurityScoringEngine.evaluate(state.listNetwork, state.devices, emptySet(), true, null, nowEpochMs = 5L)
        assertEquals(score(reopened(live, listOf(recorded))), score(reopened(mobile, listOf(recorded))))
        assertEquals("Older audits did not record it", "Unknown", newest.toAuditNetworkContext().privateDnsMode)
    }

    @Test
    fun confirmedMatchesNeverPassToAnotherDevice() {
        val shared = DeviceInfo("00:1A:11:00:00:09@192.168.1.50", "192.168.1.50", mac = "00:1A:11:00:00:09")
        fun key(d: DeviceInfo) = "${d.id}|${d.ip}"
        val confirmed = mapOf(key(tv) to "a", key(noMac) to "b", key(shared) to "c")
        val found = listOf(router, tv, noMac, shared)
        val state = reopened(home).copy(devices = found, manualBaselineResolutions = confirmed)

        assertEquals("Edits keep every match", confirmed, nextInventory(state, history, found).manualMatches)
        assertEquals(confirmed, nextInventory(state, history).manualMatches)

        val audited = listOf(newest.copy(id = "latest", devices = found)) + history
        assertEquals(
            "By the next audit an address may belong to another device, a MAC of its own does not",
            mapOf(key(tv) to "a"),
            nextInventory(state, audited, found, home, closeOpenedAudit = true).manualMatches
        )
        assertTrue(nextInventory(state, audited, found, home.copy(wifiSsid = "Cafe"), closeOpenedAudit = true).manualMatches.isEmpty())
        assertTrue(nextInventory(state, history, showLatestAudit = true).manualMatches.isEmpty())
    }

    @Test
    fun theSavedNetworkFollowsTheListOnScreen() {
        assertNull("A hotel audit must not be shown as the home network", opened(older).activeProfile)
        assertEquals(profile, opened(newest.copy(id = "earlier")).activeProfile)
        assertNull(reopened(home, listOf(older)).activeProfile)
        val newRouter = router.copy(id = "D8:0D:17:00:00:99", mac = "D8:0D:17:00:00:99")
        assertNull("Same addresses, different router", reopened(home, listOf(newest.copy(devices = listOf(newRouter, tv)))).activeProfile)
        assertEquals("Renamed Wi-Fi, same router", profile, reopened(home, listOf(newest.copy(wifiSsid = "New name"))).activeProfile)
    }

    /** Most people start without location access or Shizuku. Their first audit must not show up as no devices at all. */
    @Test
    fun theAddressPlannerCountsTheAuditOnScreen() {
        val nameless = newest.copy(wifiSsid = null, devices = listOf(router.copy(mac = null), noMac))
        val here = home.copy(wifiSsid = null)
        assertEquals(nameless.devices, reopened(here, listOf(nameless)).lastAuditHere())
        assertTrue("Without a name or router MAC, older audits stay unconfirmed", reopened(here, listOf(nameless)).auditsOf(here).isEmpty())

        val beforeSaving = newest.copy(id = "first", networkProfileId = null)
        val afterSaving = newest.copy(id = "second", networkProfileId = profile.id)
        val otherNetwork = newest.copy(id = "third", networkProfileId = "someone else")
        val state = reopened(home, listOf(afterSaving, otherNetwork, beforeSaving))
        assertEquals("Saving a baseline must not hide the audits before it", listOf("second", "first"), state.auditsOf(home).map { it.id })

        val cafe = home.copy(subnetCidr = "10.9.9.0/24", gatewayIp = "10.9.9.1", wifiSsid = "Cafe")
        assertTrue("Home's devices never fill a café's address plan", reopened(cafe).lastAuditHere().isEmpty())
        assertTrue(reopened(mobile).lastAuditHere().isEmpty())
    }

    /** Away from home, the phone's live details say nothing about home, so they never raise an alarm against its baseline. */
    @Test
    fun liveDetailsAreOnlyComparedWithTheNetworkThePhoneIsOn() {
        val atHome = home.copy(dnsServers = listOf("192.168.1.254"))
        val saved = profile.copy(baseline = profile.baseline!!.copy(dnsServers = atHome.dnsServers))
        val cafe = NetworkContextInfo(
            localIp = "10.9.9.2", subnetCidr = "10.9.9.0/24", gatewayIp = "10.9.9.1", wifiSsid = "Cafe",
            dnsServers = listOf("10.9.9.1"), transportLabel = "Wi-Fi", isWifiConnected = true
        )
        val onMobile = mobile.copy(dnsServers = listOf("10.44.0.1"))
        fun at(net: NetworkContextInfo, list: List<ScanHistoryEntry> = history) = reopened(net, list).copy(networkProfiles = listOf(saved))
        fun alarms(state: LanAuditUiState) =
            VpnPrivacyEngine.evaluate(state.network, VpnProfileExpectation(), state.connectedProfile?.baseline, emptyList()).deviations
        fun briefing(state: LanAuditUiState) = NetworkBriefingEngine.buildBriefing(
            NetworkBriefingEngine.Inputs(
                network = state.network, activeProfile = state.activeProfile, devices = state.devices, comparison = null,
                securityAssessment = null, vpnEvaluation = null, outageSummary = null, personalAssets = emptyList(),
                routerMaintenance = emptyList(), lastBackupVerifiedEpochMs = null, persistenceBlocked = false, memoryOnlyMode = false,
                routerVerificationNeedsReview = false, connectedProfile = state.connectedProfile, listNetwork = state.listNetwork
            )
        )
        fun warnsOfUnknownWifi(state: LanAuditUiState) = briefing(state).items.any { it.id == "brief_travel" }

        assertEquals(saved, at(atHome).connectedProfile)
        assertTrue(alarms(at(atHome)).isEmpty())
        assertEquals("A changed resolver at home is still reported", 1, alarms(at(atHome.copy(dnsServers = listOf("6.6.6.6")))).size)
        assertFalse(warnsOfUnknownWifi(at(atHome)))

        for (away in listOf(cafe, onMobile)) {
            assertNull(at(away).connectedProfile)
            assertTrue("No false alarm away from home", alarms(at(away)).isEmpty())
            assertEquals("The list is still from home", saved, at(away).activeProfile)
            assertTrue(briefing(at(away)).subheadline.contains("192.168.1.0/24"))
        }
        assertTrue("An unknown Wi-Fi is pointed out even while the home list is showing", warnsOfUnknownWifi(at(cafe)))
        assertFalse("Mobile data is not an unknown Wi-Fi", warnsOfUnknownWifi(at(onMobile)))
        assertEquals("Back home before the next audit", saved, at(atHome, listOf(older)).connectedProfile)
    }

    /** Whatever saved network an audit picks must also be the one shown for its list. */
    @Test
    fun aSavedNetworkMatchedByAnAuditIsNeverHidden() {
        val random = Random(4918)
        val subnets = listOf(null, "", "192.168.1.0/24", "192.168.0.0/24")
        val gateways = listOf(null, "", "192.168.1.1", "192.168.1.254")
        val names = listOf(null, "", "Home", "Cafe")
        val macs = listOf(null, "", "02:00:00:00:00:00", "D8:0D:17:00:00:01", "d8:0d:17:00:00:01", "D8:0D:17:00:00:02")
        var matched = 0
        repeat(60_000) {
            val profiles = List(random.nextInt(1, 4)) { index ->
                val baseline = if (random.nextInt(8) == 0) null else NetworkBaseline(
                    savedAtEpochMs = 1L, ssid = names.random(random), gatewayIp = gateways.random(random),
                    gatewayMac = macs.random(random), subnetCidr = subnets.random(random), devices = emptyList()
                )
                NetworkProfile("p$index", "P$index", 1L, 1L, baseline = baseline)
            }
            val active = (profiles.map { it.id } + null).random(random)
            val net = home.copy(wifiSsid = names.random(random), gatewayIp = gateways.random(random), subnetCidr = subnets.random(random))
            val gatewayMac = macs.random(random)
            val scope = IdentityMemory.scope(gatewayMac, net.wifiSsid, net.subnetCidr)
            val chosen = (if (scope != null) {
                IdentityMemory.matchingProfile(scope, profiles, active, net.gatewayIp, net.subnetCidr)
            } else null) ?: IdentityMemory.fallbackProfile(net, gatewayMac, profiles, active)
            if (chosen != null) {
                matched++
                assertFalse("$net $gatewayMac hides $chosen", IdentityMemory.conflicts(chosen, net, gatewayMac))
            }
        }
        assertTrue("The test must exercise real matches, found $matched", matched > 2_000)
    }

    // ------------------------------------------------------------------ outage records

    private val minute = 60_000L
    private val t0 = 1_760_000_000_000L

    private fun outage(id: String, start: Long, seen: Long, boot: String? = "boot_1") = OutageEvent(
        id = id, startedAtEpochMs = start, bootId = boot, lastObservedAtEpochMs = seen,
        outcome = OutageOutcome.ONGOING, category = OutageCategory.ANDROID_VALIDATION_FAILURE
    )

    /** A reboot, an update or a closed app ends a session without warning. The days after it are not proof of good service. */
    @Test
    fun timeAfterMonitoringWasCutShortNeverCountsAsMonitored() {
        val threeDaysOn = t0 + 3 * 24 * 60 * minute
        fun monitored(span: MonitoringSessionSpan, vararg events: OutageEvent, now: Boolean = false) =
            OutageAnalyticsEngine.summarise(events.toList(), listOf(span), nowEpochMs = threeDaysOn, monitoringNow = now)

        val open = MonitoringSessionSpan("s", t0, bootId = "boot_1")
        assertEquals(0L, monitored(open).totalMonitoredMs)
        assertNull("Nothing is known, so no percentage is claimed", monitored(open).reliabilityPercent)

        val seen = open.copy(lastObservedAtEpochMs = t0 + 20 * minute)
        assertEquals(20 * minute, monitored(seen).totalMonitoredMs)
        assertEquals(100.0, monitored(seen).reliabilityPercent!!, 0.001)

        val down = monitored(seen, outage("o", t0 + 24 * minute, t0 + 25 * minute))
        assertEquals("An outage seen later proves the session was still working", 25 * minute, down.totalMonitoredMs)
        assertEquals("The outage itself must stay in the report", minute, down.totalObservedDowntimeMs)
        assertEquals(96.0, down.reliabilityPercent!!, 0.001)

        assertEquals("While monitoring is running the session is still being watched", threeDaysOn - t0, monitored(seen, now = true).totalMonitoredMs)
    }

    @Test
    fun aCutShortSessionEndsBeforeTheNextOneAndIgnoresClockChanges() {
        val first = MonitoringSessionSpan("a", t0, bootId = "boot_1", startedElapsedRealtimeMs = 1_000L, lastObservedAtEpochMs = t0 + 500 * minute, lastObservedElapsedRealtimeMs = 1_000L + 10 * minute)
        val second = MonitoringSessionSpan("b", t0 + 300 * minute, bootId = "boot_1")
        val later = outage("o", t0 + 360 * minute, t0 + 370 * minute)
        fun closed(vararg spans: MonitoringSessionSpan) = OutageAnalyticsEngine.closeInterrupted(
            PersistedAuditStore(monitoringSpans = spans.toList(), outageEvents = listOf(later)), "boot_1"
        ).monitoringSpans.associateBy { it.id }
        val both = closed(second, first)
        assertEquals("Uptime decides, not a clock that jumped", t0 + 10 * minute, both.getValue("a").endedAtEpochMs)
        assertEquals("A later session's outage belongs to that session", t0 + 370 * minute, both.getValue("b").endedAtEpochMs)
        val done = first.copy(endedAtEpochMs = t0 + minute)
        assertEquals("A recorded end is never changed", done, closed(done).getValue("a"))
    }

    @Test
    fun anOutageNobodyIsWatchingIsNeverCalledOngoingOrRecovered() {
        val restored = outage("ok", t0 - minute, t0).copy(outcome = OutageOutcome.CONFIRMED_RECOVERY, confirmedRecoveredAtEpochMs = t0)
        val store = PersistedAuditStore(outageEvents = listOf(outage("before", t0, t0 + minute, "boot_1"), outage("now", t0, t0 + minute, "boot_2"), restored))
        assertTrue(OutageAnalyticsEngine.wasInterrupted(store))
        val closed = OutageAnalyticsEngine.closeInterrupted(store, "boot_2")
        assertFalse(OutageAnalyticsEngine.wasInterrupted(closed))
        val byId = closed.outageEvents.associateBy { it.id }
        assertEquals(OutageOutcome.REBOOT_INTERRUPTED, byId.getValue("before").outcome)
        assertEquals(OutageOutcome.PERMISSION_OR_SYSTEM_INTERRUPTED, byId.getValue("now").outcome)
        assertEquals("A finished outage is left alone", restored, byId.getValue("ok"))
        for (id in listOf("before", "now")) {
            assertFalse(byId.getValue(id).isRecoveryConfirmed)
            assertEquals(minute, byId.getValue(id).durationMs(nowEpochMs = t0 + 5_000 * minute))
        }
    }

    private fun <T> withStore(files: AtomicFileBackend = DefaultAtomicFileBackend, block: suspend CoroutineScope.(AuditRepository) -> T): T {
        val dir = Files.createTempDirectory("lan4918").toFile()
        return try {
            runBlocking { block(AuditRepository(dir, AppSelfTestRunner.createEphemeralSelfTestCrypto(), files)) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun choosingAnotherSavedNetworkNeverEndsOutageMonitoringButAResetDoes() = withStore { store ->
        store.saveNetworkProfile(profile)
        store.saveNetworkProfile(profile.copy(id = "p2", name = "Office"))
        val session = store.currentEpoch
        store.setActiveProfile("p1")
        store.deleteNetworkProfile("p2")
        val now = store.epochFor(session)
        assertNotNull("The session carries on under the new epoch", now)
        assertTrue(store.recordOutageEvent(outage("o", t0, t0), expectedEpoch = now) is PersistenceResult.Success<*>)
        assertTrue("Other work begun before the change is still refused", store.updateStoreResult(expectedEpoch = session) { it } is PersistenceResult.Failure)

        store.deleteAllApplicationData()
        assertNull("Nothing from before a reset may be written again", store.epochFor(session))
        assertNull(store.epochFor(now!!))
        assertTrue(store.loadStore().outageEvents.isEmpty())
    }

    /** The monitoring service holds its own lock while it reads the store, and a restore needs that lock. Neither may wait for ever. */
    @Test
    fun aRestoreNeverFreezesWhileMonitoringIsCheckingTheNetwork() {
        val restoring = CountDownLatch(1)
        val checkIsWaiting = CountDownLatch(1)
        var gated = false
        val files = object : AtomicFileBackend by DefaultAtomicFileBackend {
            override fun writeAtomically(target: File, data: ByteArray, previousBackup: File?): Result<Unit> {
                if (gated) {
                    restoring.countDown()
                    checkIsWaiting.await(5, TimeUnit.SECONDS)
                }
                return DefaultAtomicFileBackend.writeAtomically(target, data, previousBackup)
            }
        }
        withStore(files) { store ->
            store.saveNetworkProfile(profile)
            val backup = ByteArrayOutputStream()
            store.streamPortableBackupTo(backup, "Restore-4918!".toCharArray()).getOrThrow()
            val preview = store.previewPortableBackupStream(ByteArrayInputStream(backup.toByteArray()), "Restore-4918!".toCharArray()).getOrThrow()
            val serviceLock = Mutex()
            store.registerMonitoringDrainHook { serviceLock.withLock { } }
            gated = true
            val restore = async(Dispatchers.IO) { store.commitBoundBackupRestore(preview, RestoreMode.MERGE_KEEP_LOCAL) }
            val checked = CompletableDeferred<Unit>()
            val check = launch(Dispatchers.IO) {
                restoring.await(5, TimeUnit.SECONDS)
                serviceLock.withLock {
                    launch { delay(200); checkIsWaiting.countDown() }
                    store.loadStore()
                    checked.complete(Unit)
                }
            }
            val result = withTimeoutOrNull(8_000) { checked.await(); restore.await() }
            check.cancel()
            restore.cancel()
            assertTrue("Restore and monitoring waited for each other: $result", result is PersistenceResult.Success<*>)
        }
    }
}
