package com.lanaudit.app.model

import java.security.MessageDigest

/**
 * MAC-first local identity index (v4.9.11).
 *
 * Identifies devices strictly by their normalised MAC ID — NEVER requiring Wi-Fi SSID
 * (so saved names, trust classifications, favourites, categories, and checklists remain
 * intact even when Android Location is off or SSID is hidden).
 *
 * Network scopes are likewise anchored on Gateway MAC + Subnet CIDR (SSID optional).
 */
object IdentityMemory {

    /** Most recent observation must be last, even after returning to an earlier address. */
    fun recordIp(history: List<String>, ip: String): List<String> =
        (history.filter { it.isNotBlank() && it != ip }.distinct() + ip).takeLast(12)

    fun mac(value: String?): String? =
        InventoryNames.key(value)?.takeUnless { it == "02:00:00:00:00:00" }

    /**
     * Identifies a physical network by Gateway MAC + Subnet CIDR (independent of SSID).
     * Returns null only if gateway MAC or subnet CIDR is unavailable.
     */
    fun scope(gateway: String?, ssid: String?, subnet: String?): String? {
        if (subnet.isNullOrBlank()) return null
        val gw = mac(gateway) ?: return null
        val bytes = MessageDigest.getInstance("SHA-256").digest("$gw|$subnet".toByteArray())
        return bytes.take(16).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }

    /** Finds normalised MAC addresses shared by 2+ distinct IPs within a single audit or device list. */
    fun detectSharedMacs(ipMacPairs: Iterable<Pair<String, String?>>): Set<String> {
        val ipsByMac = mutableMapOf<String, MutableSet<String>>()
        for ((ip, rawMac) in ipMacPairs) {
            if (ip.isBlank()) continue
            val norm = mac(rawMac) ?: continue
            ipsByMac.getOrPut(norm) { mutableSetOf() }.add(ip)
        }
        return ipsByMac.filterValues { it.size >= 2 }.keys
    }

    /**
     * All MACs that must be keyed per `(MAC + IP)`: previously persisted [storedShared],
     * any MAC already split under `"mac:<MAC>@<IP>"` in [saved], plus any [currentShared].
     */
    fun allSharedMacs(
        storedShared: Set<String> = emptySet(),
        saved: Map<String, DeviceUserPrefs> = emptyMap(),
        currentShared: Set<String> = emptySet()
    ): Set<String> {
        val result = HashSet<String>()
        storedShared.mapNotNullTo(result) { mac(it) }
        currentShared.mapNotNullTo(result) { mac(it) }
        for (k in saved.keys) {
            if (k.startsWith("mac:") && '@' in k) {
                mac(k.removePrefix("mac:").substringBefore('@'))?.let { result.add(it) }
            }
        }
        return result
    }

    /**
     * Canonical preference key for a device:
     * - Shared MACs (seen on 2+ IPs) are keyed per `(MAC + IP)` as `"mac:<MAC>@<IP>"`.
     * - Single-IP MACs are keyed directly by `"mac:<MAC>"`.
     * - Devices without a readable MAC stay audit-scoped so unrelated MAC-less IPs never collide.
     */
    fun key(d: DeviceInfo, sharedMacs: Set<String> = emptySet()): String {
        val address = mac(d.mac)
        return when {
            address == null -> "audit/${d.firstSeenEpochMs}/${d.ip}/"
            address in sharedMacs || d.id.equals("$address@${d.ip}", ignoreCase = true) -> "mac:$address@${d.ip}"
            else -> "mac:$address"
        }
    }

    /** Marks details kept from a split that belong to neither device for certain. They are never shown or trusted. */
    private const val HELD = "held/"

    /** What the user entered, without the app's own dates and addresses. */
    private fun details(p: DeviceUserPrefs) =
        p.copy(firstSeenEpochMs = null, lastSeenEpochMs = null, ipHistory = emptyList(), macHistory = emptyList())

    private fun hasDetails(p: DeviceUserPrefs) = details(p) != DeviceUserPrefs()

    private fun lastIp(p: DeviceUserPrefs) = p.ipHistory.lastOrNull()?.takeIf { it.isNotBlank() }

    /**
     * Records for this MAC from before v4.9.11, which kept one per Wi-Fi name. The best comes first, whatever order
     * they were stored in: one with details the user entered, then the most recently seen.
     */
    private fun olderRecords(address: String, saved: Map<String, DeviceUserPrefs>): List<DeviceUserPrefs> =
        saved.entries.filter { it.key.startsWith("lan/") && it.key.endsWith("/$address") }
            .sortedWith(
                compareByDescending<Map.Entry<String, DeviceUserPrefs>> { hasDetails(it.value) }
                    .thenByDescending { it.value.lastSeenEpochMs ?: 0L }
                    .thenBy { it.key }
            )
            .map { it.value }

    /**
     * Which address each record goes to when a MAC turns out to be shared: the last one it was seen on. The current
     * record replaced the older ones, so they count only without it. If two disagree about trust, neither is believed.
     */
    private fun splitByLastIp(address: String, saved: Map<String, DeviceUserPrefs>): Map<String, DeviceUserPrefs> {
        val records = saved["mac:$address"]?.let { listOf(it) } ?: olderRecords(address, saved)
        return records.filter { lastIp(it) != null }.groupBy { lastIp(it)!! }.mapValues { (_, same) ->
            val best = same.first()
            val disagree = same.any { hasDetails(it) && it.trust != best.trust }
            if (disagree) best.copy(trust = TrustClassification.UNKNOWN) else best
        }
    }

    /**
     * Looks up saved [DeviceUserPrefs] by MAC ID (or MAC+IP when [sharedMacs] contains the MAC).
     * When a MAC becomes shared, existing unsplit saved details stay ONLY with the last IP recorded
     * in their `ipHistory`; all other IPs sharing that MAC receive `null` (starting as Unknown).
     */
    fun lookupPrefs(
        d: DeviceInfo,
        saved: Map<String, DeviceUserPrefs>,
        sharedMacs: Set<String> = emptySet()
    ): DeviceUserPrefs? {
        val address = mac(d.mac) ?: return saved[key(d)]
        val effectiveShared = allSharedMacs(sharedMacs, saved)
        val isShared = address in effectiveShared || d.id.equals("$address@${d.ip}", ignoreCase = true)
        if (isShared) {
            return saved["mac:$address@${d.ip}"] ?: splitByLastIp(address, saved)[d.ip]
        }
        return saved["mac:$address"]
            ?: d.identityScope?.let { saved["lan/$it/$address"] }?.takeIf(::hasDetails)
            ?: olderRecords(address, saved).firstOrNull()
    }

    /** Looks up legacy pre-4.9.11 preferences for a non-shared `"mac:<MAC>"` key when no [DeviceInfo] was supplied. */
    fun lookupLegacyByKey(
        deviceKey: String,
        saved: Map<String, DeviceUserPrefs>,
        sharedMacs: Set<String> = emptySet()
    ): DeviceUserPrefs? {
        if (!deviceKey.startsWith("mac:") || '@' in deviceKey) return null
        val address = mac(deviceKey.removePrefix("mac:")) ?: return null
        if (address in allSharedMacs(sharedMacs, saved)) return null
        return saved["mac:$address"] ?: olderRecords(address, saved).firstOrNull()
    }

    /** True when forgetting a non-shared MAC key should also remove an older/legacy-keyed timeline event for that MAC. */
    fun shouldForgetTimelineKey(deviceKey: String, eventKey: String): Boolean {
        if (!deviceKey.startsWith("mac:") || '@' in deviceKey) return eventKey == deviceKey
        val address = mac(deviceKey.removePrefix("mac:")) ?: return eventKey == deviceKey
        val plain = eventKey.removePrefix(HELD).substringBefore('#')
        val candidateMac = when {
            plain.startsWith("mac:") -> mac(plain.removePrefix("mac:").substringBefore('@'))
            '/' in plain -> mac(plain.substringAfterLast('/'))
            else -> mac(plain)
        }
        return candidateMac == address
    }

    /**
     * Moves the `"mac:<MAC>"` / `"lan/<scope>/<MAC>"` records of any MAC in [sharedMacs] onto
     * `"mac:<MAC>@<lastRecordedIp>"`, so details stay on their last recorded IP and never reach another device that
     * shares the MAC. Details with no clear owner are held back, not lost and not trusted.
     */
    fun migrateSharedMacPrefs(
        saved: Map<String, DeviceUserPrefs>,
        sharedMacs: Set<String>
    ): Map<String, DeviceUserPrefs> {
        val updated = saved.toMutableMap()
        for (address in sharedMacs.mapNotNullTo(sortedSetOf()) { mac(it) }) {
            val unsplit = saved.filterKeys { it == "mac:$address" || (it.startsWith("lan/") && it.endsWith("/$address")) }
            if (unsplit.isEmpty()) continue
            for ((ip, record) in splitByLastIp(address, saved)) updated.putIfAbsent("mac:$address@$ip", record)
            val kept = updated.filterKeys { it.startsWith("mac:$address@") }.values.map(::details)
            for ((key, record) in unsplit.toSortedMap()) {
                if (hasDetails(record) && details(record) !in kept) {
                    var place = HELD + key
                    var copy = 2
                    while (updated[place]?.let { details(it) != details(record) } == true) place = "$HELD$key#${copy++}"
                    updated[place] = record
                }
                updated.remove(key)
            }
        }
        return updated
    }

    /**
     * Everything saved under [deviceKey], or that would stand in for it once it is gone. A MAC names one device on
     * every network, so its older per-network copies go too. For a shared MAC only the device at that address goes.
     * [saved] must already be split for a shared MAC.
     */
    fun keysToForget(deviceKey: String, saved: Map<String, DeviceUserPrefs>): Set<String> {
        val address = mac(deviceKey.removePrefix("mac:").substringBefore('@'))
        if (!deviceKey.startsWith("mac:") || address == null) return setOf(deviceKey)
        fun isFor(key: String): Boolean {
            val plain = key.removePrefix(HELD).substringBefore('#')
            return plain == address || plain.substringBefore('@') == "mac:$address" || plain.endsWith("/$address")
        }
        val all = saved.keys.filterTo(HashSet()) { isFor(it) }
        if ('@' !in deviceKey) return all + deviceKey
        val ip = deviceKey.substringAfter('@')
        val others = all.any { it != deviceKey && it.startsWith("mac:") }
        return all.filterTo(hashSetOf(deviceKey)) { it.startsWith(HELD) && (!others || lastIp(saved.getValue(it)) == ip) }
    }

    fun restoreEdits(
        d: DeviceInfo,
        saved: Map<String, DeviceUserPrefs>,
        sharedMacs: Set<String> = emptySet()
    ): DeviceInfo {
        val p = lookupPrefs(d, saved, sharedMacs) ?: return d
        val updatedChecklist = if (d.isGateway) {
            d.checklist
        } else {
            d.checklist.map { item -> item.copy(checked = item.id in p.checkedChecklistIds) }
        }
        return d.copy(
            customLabel = p.customLabel,
            ownerLabel = p.ownerLabel,
            locationRoom = p.locationRoom,
            userNotes = p.userNotes,
            customIconKey = p.customIconKey,
            isFavorite = p.isFavorite,
            category = p.categoryOverride ?: d.category,
            categoryManuallySet = p.categoryOverride != null,
            trust = if (d.isLocalDevice && p.trust == TrustClassification.UNKNOWN) TrustClassification.TRUSTED else p.trust,
            checklist = updatedChecklist,
            firstSeenEpochMs = listOfNotNull(
                p.firstSeenEpochMs?.takeIf { it > 0L },
                d.firstSeenEpochMs.takeIf { it > 0L }
            ).minOrNull() ?: d.firstSeenEpochMs,
            lastSeenEpochMs = maxOf(p.lastSeenEpochMs ?: 0L, d.lastSeenEpochMs),
            ipHistory = recordIp(p.ipHistory + d.ipHistory, d.ip),
            macHistory = (p.macHistory + d.macHistory + listOfNotNull(d.mac)).filter { it.isNotBlank() }.distinct().takeLast(12)
        )
    }

    /**
     * Matches saved network profile primarily by Gateway MAC + Subnet (never requiring SSID).
     * Falls back cleanly to the currently selected profile when MAC scope is unavailable so
     * baselines and router checks remain usable without Shizuku or Location.
     */
    fun matchingProfile(
        scope: String?,
        profiles: List<NetworkProfile>,
        active: String?,
        gatewayIp: String? = null,
        subnetCidr: String? = null
    ): NetworkProfile? {
        if (scope != null) {
            val matches = profiles.filter { profile ->
                val b = profile.baseline ?: return@filter false
                scope == IdentityMemory.scope(b.gatewayMac, b.ssid, b.subnetCidr)
            }
            if (matches.size == 1) return matches.single()
            if (matches.size > 1) return matches.firstOrNull { it.id == active }
        }
        // Fallback: preserve active profile if it matches current subnet/gateway, or if no gateway MAC was readable
        val currentActive = profiles.firstOrNull { it.id == active }
        if (currentActive != null) {
            val b = currentActive.baseline
            val elsewhere = b != null && (
                (!subnetCidr.isNullOrBlank() && !b.subnetCidr.isNullOrBlank() && b.subnetCidr != subnetCidr) ||
                    (!gatewayIp.isNullOrBlank() && !b.gatewayIp.isNullOrBlank() && b.gatewayIp != gatewayIp)
                )
            if (b == null || (scope == null && !elsewhere)) return currentActive
            if (b.gatewayMac == null && !subnetCidr.isNullOrBlank() && b.subnetCidr == subnetCidr &&
                (gatewayIp.isNullOrBlank() || b.gatewayIp == gatewayIp)
            ) {
                return currentActive
            }
        }
        if (scope == null && !subnetCidr.isNullOrBlank()) {
            val subnetMatches = profiles.filter { p ->
                val b = p.baseline ?: return@filter false
                b.subnetCidr == subnetCidr && (gatewayIp.isNullOrBlank() || b.gatewayIp == gatewayIp)
            }
            if (subnetMatches.size == 1) return subnetMatches.single()
        }
        return null
    }

    /**
     * Baseline lookup when the gateway MAC or the Wi-Fi name cannot be read (no Shizuku, or Location off).
     * A known MAC or name that differs always rules a profile out. A matching MAC is accepted without a name.
     * With neither, only the active profile qualifies.
     */
    fun fallbackProfile(
        net: NetworkContextInfo,
        gatewayMac: String?,
        profiles: List<NetworkProfile>,
        active: String?
    ): NetworkProfile? {
        if (net.subnetCidr.isNullOrBlank() || net.gatewayIp.isNullOrBlank()) return null
        val matches = profiles.filter { profile ->
            val b = profile.baseline ?: return@filter false
            if (b.subnetCidr != net.subnetCidr || b.gatewayIp != net.gatewayIp) return@filter false
            val nowMac = mac(gatewayMac)
            val baseMac = mac(b.gatewayMac)
            if (nowMac != null && baseMac != null && nowMac != baseMac) return@filter false
            val ssidUnknown = b.ssid.isNullOrBlank() || net.wifiSsid.isNullOrBlank()
            if (!ssidUnknown) return@filter b.ssid == net.wifiSsid
            (nowMac != null && nowMac == baseMac) || profile.id == active
        }
        return matches.singleOrNull() ?: matches.firstOrNull { it.id == active }
    }

    /**
     * True when the latest audit [scan] clearly came from a different network than [profile]. Used so that the
     * remembered home profile is never shown or compared against while you are somewhere else.
     */
    fun conflicts(profile: NetworkProfile, scan: ScanHistoryEntry?): Boolean {
        val b = profile.baseline ?: return false
        if (scan == null || scan.networkProfileId == profile.id) return false
        val nowMac = mac(scan.devices.singleOrNull { it.isGateway }?.mac)
        val baseMac = mac(b.gatewayMac)
        fun differs(x: String?, y: String?) = !x.isNullOrBlank() && !y.isNullOrBlank() && x != y
        if (differs(b.subnetCidr, scan.subnetCidr.takeIf { it.any(Char::isDigit) }) || differs(b.gatewayIp, scan.gatewayIp)) return true
        if (nowMac != null && baseMac != null) return nowMac != baseMac
        return differs(b.ssid, scan.wifiSsid)
    }

    private fun differ(a: String?, b: String?) = !a.isNullOrBlank() && !b.isNullOrBlank() && a != b

    /**
     * True only when two connections are clearly different networks: another subnet, gateway or Wi-Fi name.
     * Anything not known on both sides never counts as a difference.
     */
    fun clearlyDifferent(a: NetworkContextInfo, b: NetworkContextInfo): Boolean =
        differ(a.subnetCidr, b.subnetCidr) || differ(a.gatewayIp, b.gatewayIp) || differ(a.wifiSsid, b.wifiSsid)

    /**
     * True when [profile] was saved on a different network than the one a device list came from ([list], [gatewayMac]).
     * Follows the same rules as matching an audit to a profile: gateway MACs decide when both are known, and the
     * Wi-Fi name only counts when there is no gateway MAC to go by.
     */
    fun conflicts(profile: NetworkProfile, list: NetworkContextInfo, gatewayMac: String?): Boolean {
        val b = profile.baseline ?: return false
        if (differ(b.subnetCidr, list.subnetCidr)) return true
        val nowMac = mac(gatewayMac)
        val baseMac = mac(b.gatewayMac)
        if (nowMac != null && baseMac != null) return nowMac != baseMac
        if (differ(b.gatewayIp, list.gatewayIp)) return true
        return nowMac == null && differ(b.ssid, list.wifiSsid)
    }

    /**
     * True when an earlier audit is from this network:
     * - If both gateway MACs are known and differ, always false (never cross-contaminate routers).
     * - If both SSIDs are known, they must match.
     * - If either SSID is hidden, matches by gateway MAC.
     */
    fun sameNetwork(net: NetworkContextInfo, gatewayMac: String?, scan: ScanHistoryEntry): Boolean {
        if (net.subnetCidr.isNullOrBlank() || scan.subnetCidr != net.subnetCidr || scan.gatewayIp != net.gatewayIp) return false
        val now = mac(gatewayMac)
        val prev = mac(scan.devices.singleOrNull { it.isGateway }?.mac)
        if (now != null && prev != null && now != prev) return false
        if (!net.wifiSsid.isNullOrBlank() && !scan.wifiSsid.isNullOrBlank()) return scan.wifiSsid == net.wifiSsid
        return now != null && now == prev
    }

    fun previousScore(scope: String?, history: List<ScanHistoryEntry>): Int? {
        if (scope == null) return null
        return history.firstOrNull { scan ->
            val gw = scan.devices.singleOrNull { it.isGateway }
            scope == IdentityMemory.scope(gw?.mac, scan.wifiSsid, scan.subnetCidr)
        }?.securityScore
    }

    fun names(scope: String?, history: List<ScanHistoryEntry>): Map<String, String> {
        val names = mutableMapOf<String, MutableSet<String>>()
        for (scan in history.sortedByDescending { it.timestampEpochMs }.take(24)) {
            if (scope != null) {
                val gateway = scan.devices.singleOrNull { it.isGateway } ?: continue
                if (scope != IdentityMemory.scope(gateway.mac, scan.wifiSsid, scan.subnetCidr)) continue
            }
            val duplicates = scan.devices.mapNotNull { mac(it.mac) }.groupingBy { it }.eachCount()
            for (d in scan.devices) {
                if (d.isLocalDevice || d.isGateway || d.trust == TrustClassification.RETIRED) continue
                val address = mac(d.mac) ?: continue
                if (duplicates[address] != 1) continue
                val label = InventoryNames.advertised(d)?.first ?: continue
                names.getOrPut(address) { mutableSetOf() }.add(label)
            }
        }
        return names.mapNotNull { (address, labels) -> labels.singleOrNull()?.let { address to it } }.toMap()
    }

    fun recall(d: DeviceInfo, names: Map<String, String>): String? {
        if (d.isGateway || d.isLocalDevice || InventoryNames.advertised(d) != null) return null
        return names[mac(d.mac) ?: return null]
    }
}
