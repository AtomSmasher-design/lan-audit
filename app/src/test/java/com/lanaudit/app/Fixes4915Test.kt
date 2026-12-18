package com.lanaudit.app

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.OnlineMaker
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.monitoring.NetworkMonitorService
import com.lanaudit.app.monitoring.OutageOriginTransport
import com.lanaudit.app.monitoring.OutageRecoveryEvaluator
import com.lanaudit.app.network.MakerSearch
import com.lanaudit.app.network.MakerSearchQueue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Fixes4915Test {

    @After
    fun tearDown() {
        OuiDatabase.online = emptyMap()
    }

    private fun findMissingUnicastMac(skip: Int = 0): String {
        return generateSequence(0x0C0000) { it + 4 }
            .map { "%06X".format(it).chunked(2).joinToString(":") + ":12:34:56" }
            .filter { !OuiDatabase.hasBuiltIn(it) && MakerSearch.prefix(it)?.length == 6 }
            .drop(skip)
            .first()
    }

    // -------------------------------------------------------------------------
    // FIX 1: Outage recovery depends on how the outage started (Wi-Fi, Mobile, Ethernet)
    // -------------------------------------------------------------------------
    @Test
    fun outageRecoveryDependsOnOriginAcrossWifiMobileAndEthernet() {
        val homeWifi = NetworkContextInfo(
            gatewayIp = "192.168.8.1",
            wifiSsid = "Home-WiFi",
            isValidated = true,
            transportLabel = "Wi-Fi",
            isWifiConnected = true
        )
        val mobileOnline = NetworkContextInfo(
            gatewayIp = null,
            isValidated = true,
            transportLabel = "Mobile Data",
            isWifiConnected = false
        )
        val offline = NetworkContextInfo(
            gatewayIp = null,
            isValidated = false,
            transportLabel = "None",
            isWifiConnected = false
        )
        val ethHome = NetworkContextInfo(
            gatewayIp = "192.168.1.1",
            isValidated = true,
            transportLabel = "Ethernet",
            isWifiConnected = true
        )

        // 1a. Wi-Fi down behind mobile data -> walking away (Wi-Fi ABSENT, still on Mobile Data) MUST be NETWORK_SWITCHED
        val wifiBehindMobileOrigin = OutageRecoveryEvaluator.originOnStart(
            previous = homeWifi,
            current = mobileOnline,
            wifiState = NetworkMonitorService.WifiState.NO_INTERNET,
            wifiGateway = "192.168.8.1",
            downBehindMobile = true
        )
        assertEquals(OutageOriginTransport.WIFI, wifiBehindMobileOrigin.transport)
        assertEquals("192.168.8.1", wifiBehindMobileOrigin.gatewayIp)
        assertEquals(
            OutageOutcome.NETWORK_SWITCHED,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = wifiBehindMobileOrigin,
                current = mobileOnline,
                wifiState = NetworkMonitorService.WifiState.ABSENT,
                wifiGateway = null
            )
        )

        // 1b. Same Wi-Fi becomes validated again with same gateway -> CONFIRMED_RECOVERY
        assertEquals(
            OutageOutcome.CONFIRMED_RECOVERY,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = wifiBehindMobileOrigin,
                current = homeWifi,
                wifiState = NetworkMonitorService.WifiState.ONLINE,
                wifiGateway = "192.168.8.1"
            )
        )

        // 1c. Different Wi-Fi gateway (or null gateway) -> NETWORK_SWITCHED
        assertEquals(
            OutageOutcome.NETWORK_SWITCHED,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = wifiBehindMobileOrigin,
                current = homeWifi.copy(gatewayIp = "10.0.0.1", wifiSsid = "Office"),
                wifiState = NetworkMonitorService.WifiState.ONLINE,
                wifiGateway = "10.0.0.1"
            )
        )
        assertEquals(
            OutageOutcome.NETWORK_SWITCHED,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = wifiBehindMobileOrigin,
                current = homeWifi.copy(gatewayIp = null),
                wifiState = NetworkMonitorService.WifiState.ONLINE,
                wifiGateway = null
            )
        )

        // 1d. Mobile data dropping to None and returning while out -> CONFIRMED_RECOVERY; switching to Wi-Fi -> NETWORK_SWITCHED
        val mobileOrigin = OutageRecoveryEvaluator.originOnStart(
            previous = mobileOnline,
            current = offline,
            wifiState = NetworkMonitorService.WifiState.ABSENT,
            wifiGateway = null,
            downBehindMobile = false
        )
        assertEquals(OutageOriginTransport.MOBILE_DATA, mobileOrigin.transport)
        assertEquals(
            OutageOutcome.CONFIRMED_RECOVERY,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = mobileOrigin,
                current = mobileOnline,
                wifiState = NetworkMonitorService.WifiState.ABSENT,
                wifiGateway = null
            )
        )
        assertEquals(
            OutageOutcome.NETWORK_SWITCHED,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = mobileOrigin,
                current = homeWifi,
                wifiState = NetworkMonitorService.WifiState.ONLINE,
                wifiGateway = "192.168.8.1"
            )
        )

        // 1e. Ethernet dropping to None and returning with same gateway -> CONFIRMED_RECOVERY; switching to Wi-Fi -> NETWORK_SWITCHED
        val ethOrigin = OutageRecoveryEvaluator.originOnStart(
            previous = ethHome,
            current = offline,
            wifiState = NetworkMonitorService.WifiState.ABSENT,
            wifiGateway = null,
            downBehindMobile = false
        )
        assertEquals(OutageOriginTransport.ETHERNET, ethOrigin.transport)
        assertEquals(
            OutageOutcome.CONFIRMED_RECOVERY,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = ethOrigin,
                current = ethHome,
                wifiState = NetworkMonitorService.WifiState.ABSENT,
                wifiGateway = null
            )
        )
        assertEquals(
            OutageOutcome.NETWORK_SWITCHED,
            OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                origin = ethOrigin,
                current = homeWifi,
                wifiState = NetworkMonitorService.WifiState.ONLINE,
                wifiGateway = "192.168.8.1"
            )
        )
    }

    // -------------------------------------------------------------------------
    // FIX 2: Missing-first device order, nearby missing-only, 429 Retry-After,
    // bad prefix isolation, 250 ms pacing, and never clearing queue on failure
    // -------------------------------------------------------------------------
    @Test
    fun macSearchPrioritisesMissingNearbyMissingOnlyHandles429BadPrefixAndKeepsQueue() = runBlocking {
        val builtInDevice = "88:F8:72:00:00:01" // Huawei in lan-vendors.tsv
        val builtInNearby = "7C:78:B2:00:00:01" // Wyze in lan-vendors.tsv
        val missing1 = findMissingUnicastMac(0)
        val missing2 = findMissingUnicastMac(1)
        val missingNearby = findMissingUnicastMac(2)
        val pBuiltInDev = MakerSearch.prefix(builtInDevice)!!
        val pBuiltInNearby = MakerSearch.prefix(builtInNearby)!!
        val pMissing1 = MakerSearch.prefix(missing1)!!
        val pMissing2 = MakerSearch.prefix(missing2)!!
        val pMissingNearby = MakerSearch.prefix(missingNearby)!!

        assertEquals(250L, MakerSearch.REQUEST_DELAY_MS)
        assertEquals(3_000L, MakerSearch.parseRetryAfterMs("3"))
        assertEquals(MakerSearch.DEFAULT_RETRY_AFTER_MS, MakerSearch.parseRetryAfterMs(null))
        assertEquals(
            5_000L,
            MakerSearch.parseRetryAfterMs(
                "Fri, 18 Dec 2026 06:10:05 GMT",
                nowMs = java.time.ZonedDateTime.parse(
                    "Fri, 18 Dec 2026 06:10:00 GMT",
                    java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
                ).toInstant().toEpochMilli()
            )
        )

        val queue = MakerSearchQueue()
        // Device list: built-in listed BEFORE missing; queue must drain missing first, then built-in.
        queue.enqueue(listOf(builtInDevice, missing1, missing2), emptyMap(), now = 1000L, missingOnly = false)
        // Nearby Wi-Fi: built-in MUST be skipped, only missingNearby added.
        queue.enqueue(listOf(builtInNearby, missingNearby), emptyMap(), now = 1000L, missingOnly = true)

        assertFalse("Nearby built-in prefix must not be queued", pBuiltInNearby in queue.pendingPrefixes())
        assertEquals(listOf(pMissing1, pMissing2, pMissingNearby, pBuiltInDev), queue.pendingPrefixes())

        val order = mutableListOf<String>()
        val sleeps = mutableListOf<Long>()
        var missing1Attempts = 0

        // Run 1: missing1 hits 429 (Retry-After 1500ms) then succeeds; missing2 is BadPrefix (must not block);
        // missingNearby + builtInDev simulate phone going offline (Unavailable x2) -> MUST stay in queue!
        val run1 = queue.drain(
            cache = emptyMap(),
            isAllowed = { true },
            lookup = { p ->
                order += p
                when (p) {
                    pMissing1 -> if (missing1Attempts++ == 0) MakerSearch.Reply.RateLimited(1500L) else MakerSearch.Reply.Answer("Alpha Corp")
                    pMissing2 -> MakerSearch.Reply.BadPrefix
                    else -> MakerSearch.Reply.Unavailable
                }
            },
            sleep = { sleeps += it },
            clock = { 1000L }
        )

        assertEquals("Alpha Corp", run1[pMissing1]?.maker)
        assertEquals(listOf(pMissing1, pMissing1, pMissing2, pMissingNearby, pBuiltInDev), order)
        assertTrue("Expected Retry-After wait of 1500ms", 1500L in sleeps)
        assertTrue("Expected 250ms request delay", MakerSearch.REQUEST_DELAY_MS in sleeps)
        // Failure must NEVER clear remaining items!
        assertTrue(queue.hasPending())
        assertEquals(listOf(pMissingNearby, pBuiltInDev), queue.pendingPrefixes())

        // Run 2 (next audit with unchanged device list, now back online): retries remaining items cleanly!
        val run2 = queue.drain(
            cache = run1,
            isAllowed = { true },
            lookup = { p -> MakerSearch.Reply.Answer("Resolved-$p") },
            sleep = {},
            clock = { 2000L }
        )
        assertEquals("Resolved-$pMissingNearby", run2[pMissingNearby]?.maker)
        assertEquals("Resolved-$pBuiltInDev", run2[pBuiltInDev]?.maker)
        assertFalse(queue.hasPending())
    }

    // -------------------------------------------------------------------------
    // FIX 3: Shared IEEE range queues 9-character prefix in the SAME run
    // -------------------------------------------------------------------------
    @Test
    fun sharedRangeQueuesNineCharacterPrefixInSameRun() = runBlocking {
        val mac = findMissingUnicastMac(5)
        val prefix6 = MakerSearch.prefix(mac)!!
        val prefix9 = MakerSearch.extendedPrefix(mac)!!
        assertEquals(6, prefix6.length)
        assertEquals(9, prefix9.length)

        val queue = MakerSearchQueue()
        queue.enqueue(listOf(mac), emptyMap(), now = 1000L, missingOnly = false)

        val queried = mutableListOf<String>()
        val answers = queue.drain(
            cache = emptyMap(),
            isAllowed = { true },
            lookup = { p ->
                queried += p
                when (p) {
                    prefix6 -> MakerSearch.Reply.Answer("IEEE Registration Authority")
                    prefix9 -> MakerSearch.Reply.Answer("Acme Small Block Ltd")
                    else -> MakerSearch.Reply.Answer(null)
                }
            },
            sleep = {},
            clock = { 1000L }
        )

        assertEquals(listOf(prefix6, prefix9), queried)
        assertEquals("IEEE Registration Authority", answers[prefix6]?.maker)
        assertEquals("Acme Small Block Ltd", answers[prefix9]?.maker)

        OuiDatabase.online = answers
        assertEquals("Acme Small Block Ltd", OuiDatabase.lookup(mac)?.vendor)
    }

    // -------------------------------------------------------------------------
    // FIX 4: Enabling manufacturer search in Settings searches nearby Wi-Fi too
    // -------------------------------------------------------------------------
    @Test
    fun enablingSearchInSettingsSearchesNearbyMissingWifiSameAsPrompt() = runBlocking {
        // Behavioural check: nearby Wi-Fi collected while off gets searched (missing only) once enabled.
        val missingNearby = findMissingUnicastMac(8)
        val builtInNearby = "88:F8:72:00:00:09"
        val deviceMac = findMissingUnicastMac(9)
        val pMissingNearby = MakerSearch.prefix(missingNearby)!!
        val pBuiltInNearby = MakerSearch.prefix(builtInNearby)!!
        val pDevice = MakerSearch.prefix(deviceMac)!!

        val queue = MakerSearchQueue()
        // When Settings turns search ON, triggerSearchForDevicesAndNearby enqueues devices (all) + nearby (missing only).
        queue.enqueue(listOf(deviceMac), emptyMap(), now = 1000L, missingOnly = false)
        queue.enqueue(listOf(builtInNearby, missingNearby), emptyMap(), now = 1000L, missingOnly = true)

        val pending = queue.pendingPrefixes()
        assertTrue(pDevice in pending)
        assertTrue(pMissingNearby in pending)
        assertFalse(pBuiltInNearby in pending)

        // Wiring check: SettingsScreen routes through onSetManufacturerSearch -> viewModel.setManufacturerSearch
        // and PRIVACY.md matches the nearby Wi-Fi missing-only behaviour.
        fun locate(rel: String) = listOf(rel, "app/$rel", "../$rel").map(::File).first { it.exists() }
        val settingsSrc = locate("src/main/java/com/lanaudit/app/ui/screens/SettingsScreen.kt").readText()
        val navSrc = locate("src/main/java/com/lanaudit/app/ui/LanAuditNavApp.kt").readText()
        val privacyMd = locate("PRIVACY.md").readText()

        assertTrue(settingsSrc.contains("onSetManufacturerSearch(v)"))
        assertTrue(navSrc.contains("onSetManufacturerSearch = { viewModel.setManufacturerSearch(it) }"))
        assertTrue(privacyMd.contains("nearby Wi-Fi access points, only makers missing from the built-in offline list"))
    }
}
