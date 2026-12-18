package com.lanaudit.app

import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.data.DefaultAtomicFileBackend
import com.lanaudit.app.data.ImportedClientRecord
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.diagnostics.AppSelfTestRunner
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.export.openToReplace
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PersistenceResult
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.SecondaryScreen
import com.lanaudit.app.ui.importWarnings
import com.lanaudit.app.ui.nextInventory
import com.lanaudit.app.ui.rowForCheck
import com.lanaudit.app.ui.withSavedDetails
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files

/** v4.9.19: saved details are deleted for good, split without loss, and checks and exports never mix two things up. */
class Fixes4919Test {

    private val mac = "02:11:22:33:44:66"
    private val other = "02:11:22:33:44:77"
    private val shared = setOf(mac)
    private val one = DeviceInfo("$mac@192.168.1.7", "192.168.1.7", mac = mac)
    private val two = DeviceInfo("$mac@192.168.1.8", "192.168.1.8", mac = mac)
    private val single = DeviceInfo(mac, "192.168.1.7", mac = mac, identityScope = "home")
    private val net = NetworkContextInfo(
        localIp = "192.168.1.3", subnetCidr = "192.168.1.0/24", gatewayIp = "192.168.1.1", wifiSsid = "Lab",
        isWifiConnected = true, ipv4Available = true
    )

    private fun saved(name: String, ip: String? = null, trust: TrustClassification = TrustClassification.TRUSTED, seen: Long? = null) =
        DeviceUserPrefs(customLabel = name, userNotes = "Note $name", trust = trust, ipHistory = listOfNotNull(ip), lastSeenEpochMs = seen)

    /** Runs [block], then hands the store as it is after a restart to [afterRestart]. */
    private fun withStore(block: suspend (AuditRepository) -> Unit, afterRestart: (Map<String, DeviceUserPrefs>, Set<String>) -> Unit) {
        val dir = Files.createTempDirectory("lan4919").toFile()
        try {
            val crypto = AppSelfTestRunner.createEphemeralSelfTestCrypto()
            runBlocking {
                block(AuditRepository(dir, crypto, DefaultAtomicFileBackend))
                val store = AuditRepository(dir, crypto, DefaultAtomicFileBackend).loadStore()
                afterRestart(store.devicePrefs, store.sharedMacs)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private suspend fun AuditRepository.put(vararg records: Pair<String, DeviceUserPrefs>, sharedMacs: Set<String> = emptySet()) =
        assertTrue(updateStoreResult { it.copy(devicePrefs = it.devicePrefs + records, sharedMacs = sharedMacs) } is PersistenceResult.Success)

    // ------------------------------------------------------------------ deleting saved details

    @Test
    fun deletedDetailsNeverComeBackFromAnOlderRecord() = withStore({ repo ->
        repo.put(
            "lan/home/$mac" to saved("Old name"), "lan/cafe/$mac" to saved("Old name elsewhere"),
            "mac:$mac" to saved("Updated"), "mac:$other" to saved("Another device")
        )
        assertTrue(repo.deleteDeviceHistory("mac:$mac") is PersistenceResult.Success)
    }) { prefs, _ ->
        assertNull(IdentityMemory.lookupPrefs(single, prefs))
        assertNull("Not at another address either", IdentityMemory.lookupPrefs(single.copy(ip = "192.168.1.99", identityScope = "cafe"), prefs))
        assertEquals(setOf("mac:$other"), prefs.keys)
    }

    @Test
    fun detailsKnownOnlyFromAnOlderVersionCanBeDeleted() = withStore({ repo ->
        repo.put("lan/home/$mac" to saved("Old name"))
        repo.deleteDeviceHistory(IdentityMemory.key(single))
    }) { prefs, _ -> assertTrue("${prefs.keys}", prefs.isEmpty()) }

    @Test
    fun deletingOneOfTwoDevicesOnASharedMacKeepsTheOther() = withStore({ repo ->
        repo.put("mac:$mac@${one.ip}" to saved("One", one.ip), "mac:$mac@${two.ip}" to saved("Two", two.ip), sharedMacs = shared)
        repo.deleteDeviceHistory(IdentityMemory.key(one, shared))
    }) { prefs, macs ->
        assertNull(IdentityMemory.lookupPrefs(one, prefs, macs))
        assertEquals("Two", IdentityMemory.lookupPrefs(two, prefs, macs)?.customLabel)
    }

    /** Every audit records the names of the time, so a restart used to bring a deleted name and its trust back. */
    @Test
    fun deletedDetailsDoNotReturnWithTheLatestAuditAfterARestart() {
        val recorded = single.copy(
            customLabel = "Lounge TV", userNotes = "Private", trust = TrustClassification.TRUSTED, isFavorite = true, categoryManuallySet = true
        )
        val shown = withSavedDetails(recorded, emptyMap(), emptySet(), net)
        assertEquals("", shown.customLabel)
        assertEquals("", shown.userNotes)
        assertEquals(TrustClassification.UNKNOWN, shown.trust)
        assertFalse(shown.isFavorite || shown.categoryManuallySet)

        val known = withSavedDetails(recorded, mapOf("mac:$mac" to saved("Kitchen TV")), emptySet(), net)
        assertEquals("Kitchen TV", known.customLabel)
        assertEquals(TrustClassification.TRUSTED, known.trust)
        val noMac = recorded.copy(id = "192.168.1.7", mac = null)
        assertEquals("Without a MAC nothing says that it was deleted", "Lounge TV", withSavedDetails(noMac, emptyMap(), emptySet(), net).customLabel)
    }

    // ------------------------------------------------------------------ editing and splitting

    @Test
    fun theFirstEditAfterAnUpdateKeepsTheOlderDetails() = withStore({ repo ->
        repo.put("lan/home/$mac" to saved("Lounge TV"))
        repo.updateDevicePrefs("mac:$mac", device = single) { it.copy(isFavorite = true) }
    }) { prefs, _ ->
        val now = IdentityMemory.lookupPrefs(single, prefs)!!
        assertTrue(now.isFavorite)
        assertEquals("Lounge TV", now.customLabel)
        assertEquals(TrustClassification.TRUSTED, now.trust)
    }

    private fun <T> bothOrders(records: Map<String, DeviceUserPrefs>, check: (Map<String, DeviceUserPrefs>) -> T): T {
        val forwards = IdentityMemory.migrateSharedMacPrefs(records, shared)
        val backwards = IdentityMemory.migrateSharedMacPrefs(records.entries.reversed().associate { it.toPair() }, shared)
        assertEquals("The order records are stored in must not matter", forwards, backwards)
        assertEquals("Splitting twice changes nothing", forwards, IdentityMemory.migrateSharedMacPrefs(forwards, shared))
        return check(forwards)
    }

    private fun Map<String, DeviceUserPrefs>.names() = values.map { it.customLabel }.sorted()

    @Test
    fun splittingASharedMacGivesEachOlderRecordToItsOwnAddress() {
        bothOrders(mapOf("lan/home/$mac" to saved("One", one.ip), "lan/away/$mac" to saved("Two", two.ip))) { split ->
            assertEquals("One", IdentityMemory.lookupPrefs(one, split, shared)?.customLabel)
            assertEquals("Two", IdentityMemory.lookupPrefs(two, split, shared)?.customLabel)
            assertEquals(2, split.size)
        }
    }

    @Test
    fun splittingNeverLosesDetailsItCannotPlaceAndNeverTrustsThem() {
        val cases = listOf(
            mapOf("mac:$mac" to saved("No address")),
            mapOf("mac:$mac" to saved("Current", one.ip), "lan/home/$mac" to saved("Replaced long ago", two.ip)),
            mapOf("mac:$mac" to saved("Older", one.ip), "mac:$mac@${one.ip}" to saved("Already there", one.ip)),
            mapOf("held/mac:$mac" to saved("Held before"), "mac:$mac" to saved("Held now"))
        )
        val shownAtOne = listOf(null, "Current", "Already there", null)
        cases.forEachIndexed { i, records ->
            bothOrders(records) { split ->
                assertEquals("Nothing may be lost", records.names(), split.names())
                assertEquals(shownAtOne[i], IdentityMemory.lookupPrefs(one, split, shared)?.customLabel)
                assertNull("$records", IdentityMemory.lookupPrefs(two, split, shared))
                assertEquals("Before and after the split agree", shownAtOne[i], IdentityMemory.lookupPrefs(one, records, shared)?.customLabel)
                assertNull(IdentityMemory.lookupPrefs(two, records, shared))
            }
        }
    }

    @Test
    fun recordsThatDisagreeAboutTrustAreNotBelieved() {
        val records = mapOf(
            "lan/home/$mac" to saved("Newer", one.ip, TrustClassification.TRUSTED, seen = 20L),
            "lan/away/$mac" to saved("Older", one.ip, TrustClassification.REQUIRES_REVIEW, seen = 10L)
        )
        bothOrders(records) { split ->
            val now = IdentityMemory.lookupPrefs(one, split, shared)!!
            assertEquals("Newer", now.customLabel)
            assertEquals(TrustClassification.UNKNOWN, now.trust)
            assertEquals(records["lan/away/$mac"], split["held/lan/away/$mac"])
            assertEquals(records["lan/home/$mac"], split["held/lan/home/$mac"])
        }
    }

    @Test
    fun heldDetailsAreDeletedWithTheLastDeviceOnThatMac() = withStore({ repo ->
        repo.put("mac:$mac" to saved("No address"), "mac:$mac@${one.ip}" to saved("One", one.ip), sharedMacs = shared)
        repo.deleteDeviceHistory("mac:$mac@${one.ip}")
    }) { prefs, _ -> assertTrue("${prefs.keys}", prefs.isEmpty()) }

    /** Intended: a MAC is the device's own, so its name and trust stay with it on any Wi-Fi and when the Wi-Fi name is hidden. */
    @Test
    fun aDeviceKeepsItsNameAndTrustOnEveryNetwork() {
        val prefs = mapOf("mac:$mac" to saved("My phone"))
        for (scope in listOf("home", "away", null)) {
            assertEquals(TrustClassification.TRUSTED, IdentityMemory.lookupPrefs(single.copy(identityScope = scope, ip = "10.0.0.9"), prefs)?.trust)
        }
    }

    // ------------------------------------------------------------------ exports

    /** A storage app that refuses to empty files and, on a plain write, leaves whatever it did not reach. */
    private class StubbornFile(private val file: File) {
        var plainWrites = 0
        fun open(): OutputStream? = openToReplace(
            emptied = { throw IllegalArgumentException("Unsupported mode wt") },
            hasContents = { file.length() > 0 },
            plain = {
                plainWrites++
                val raw = RandomAccessFile(file, "rw")
                object : OutputStream() {
                    override fun write(b: Int) = raw.write(b)
                    override fun close() = raw.close()
                }
            }
        )
    }

    @Test
    fun aRedactedExportNeverKeepsTheEndOfAnOlderOne() {
        val file = File.createTempFile("export", ".csv")
        try {
            val old = "x".repeat(5_000) + "SECRET-NAME"
            file.writeText(old)
            val target = StubbornFile(file)
            val refused = runCatching { target.open()?.use { it.write("short".toByteArray()) } }
            assertTrue(refused.exceptionOrNull()!!.message!!.contains("new name"))
            assertEquals("The old file is left exactly as it was", old, file.readText())
            assertEquals(0, target.plainWrites)

            file.writeText("")
            target.open()!!.use { it.write("short".toByteArray()) }
            assertEquals("An empty file is safe to write to", "short", file.readText())

            file.writeText(old)
            openToReplace({ file.outputStream() }, { error("must not be asked") }, { error("must not be used") })!!.use { it.write("short".toByteArray()) }
            assertEquals("short", file.readText())
        } finally {
            file.delete()
        }
        assertNull(openToReplace({ null }, { false }, { null }))
        assertNotNull(openToReplace({ null }, { false }, { ByteArrayOutputStream() }))
    }

    @Test
    fun twoDevicesOnOneMacGetTheirOwnNamesInARedactedReport() {
        fun names(devices: List<DeviceInfo>) = RedactionEngine.buildRedactedModel(net, devices).devices.map { it.devicePseudonym to it.macAlias }
        for (pair in listOf(listOf(one, two), listOf(one.copy(id = mac), two.copy(id = mac)))) {
            val (a, b) = names(pair)
            assertNotEquals(a.first, b.first)
            assertEquals("The MAC column still shows that they share one", a.second, b.second)
        }
        val (x, y) = names(listOf(single, single.copy(id = other, ip = "192.168.1.9", mac = other)))
        assertNotEquals(x, y)
    }

    // ------------------------------------------------------------------ router lists

    @Test
    fun anAddressListedWithTwoMacsIsFlaggedAndNeverGuessed() {
        val list = "192.168.1.9 00:11:22:33:44:55 One\n192.168.1.9 00:11:22:33:44:66 Two\n192.168.1.9 00:11:22:33:44:66 Two\n192.168.1.10 00:11:22:33:44:77 Three"
        val parsed = RouterClientListParser.parse(list)
        assertEquals(ImportedClientRecord("192.168.1.9", conflicting = true), parsed[0])
        assertEquals("00:11:22:33:44:77", parsed[1].mac)
        val state = LanAuditUiState(devices = listOf(one), network = net, inventoryNetwork = net)
        assertTrue(importWarnings(parsed, state).contains("192.168.1.9 was listed with two different MACs"))
        val repeated = RouterClientListParser.parse("192.168.1.9 00:11:22:33:44:55 One\n192.168.1.9 00:11:22:33:44:55")
        assertEquals(listOf(ImportedClientRecord("192.168.1.9", "00:11:22:33:44:55", "One")), repeated)
        assertEquals("", importWarnings(repeated, state))
    }

    @Test
    fun aListFromAnotherRangeIsPointedOutButNotBlocked() {
        val state = LanAuditUiState(devices = listOf(one), network = net, inventoryNetwork = net)
        assertTrue(importWarnings(RouterClientListParser.parse("10.55.0.24 Printer"), state).contains("192.168.1.0/24"))
        assertEquals("", importWarnings(RouterClientListParser.parse("10.55.0.24 Printer\n192.168.1.20 Laptop"), state))
        assertEquals("Nothing to mix it with", "", importWarnings(RouterClientListParser.parse("10.55.0.24 Printer"), state.copy(devices = emptyList())))
    }

    // ------------------------------------------------------------------ late results

    @Test
    fun aLateCheckNeverLandsOnAnotherDevice() {
        val started = LanAuditUiState(devices = listOf(single), network = net, secondaryScreen = SecondaryScreen.DeviceDetail(single.id, single.ip))
        assertEquals(single, started.rowForCheck(single, started.listRevision))
        assertEquals(single, started.selectedDevice)

        val stranger = single.copy(id = other, mac = other)
        val replaced = started.copy(devices = listOf(stranger))
        assertNull(replaced.rowForCheck(single, started.listRevision))
        assertNull("The open page must not turn into the stranger", replaced.selectedDevice)

        val unnamed = DeviceInfo("192.168.1.7", "192.168.1.7")
        val learned = started.copy(devices = listOf(single), secondaryScreen = SecondaryScreen.DeviceDetail(unnamed.id, unnamed.ip))
        assertEquals("Learning a device's MAC keeps it the same device", single, learned.rowForCheck(unnamed, started.listRevision))
        assertEquals(single, learned.selectedDevice)
        assertNull("Another list, even with nothing to tell the two apart", learned.copy(listRevision = 1L).rowForCheck(unnamed, 0L))
    }

    @Test
    fun onlyAnotherAuditCountsAsANewList() {
        val audit = ScanHistoryEntry("a", 1L, "192.168.1.0/24", devices = listOf(single))
        val state = LanAuditUiState(devices = audit.devices, inventoryAuditId = "a", inventoryNetwork = net, history = listOf(audit))
        assertFalse(nextInventory(state, listOf(audit)).isNewList)
        assertFalse("An edit", nextInventory(state, listOf(audit), listOf(single.copy(customLabel = "TV"))).isNewList)
        assertTrue("A new audit", nextInventory(state, listOf(audit.copy(id = "b"), audit), listOf(one), net, closeOpenedAudit = true).isNewList)
        assertTrue("The audit on screen was deleted", nextInventory(state, emptyList()).isNewList)
    }
}
