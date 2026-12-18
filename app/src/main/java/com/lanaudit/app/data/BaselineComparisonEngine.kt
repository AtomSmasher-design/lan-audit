package com.lanaudit.app.data

import com.lanaudit.app.model.AmbiguousMatchCandidate
import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.DeviceChangeEntry
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.FieldDiff
import com.lanaudit.app.model.MatchConfidence
import com.lanaudit.app.model.NetworkBaseline
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.TrustClassification
import com.lanaudit.app.network.ServiceInspector

/**
 * Confidence-based network baseline comparison engine.
 * Accounts for DHCP reassignment, MAC randomisation, sleeping devices,
 * missing Shizuku/location permissions, and mesh/multi-AP environments.
 * Never silently merges ambiguous devices or labels unfamiliar devices as malicious.
 */
object BaselineComparisonEngine {

    fun createBaseline(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        shizukuAvailable: Boolean,
        locationPermissionGranted: Boolean,
        nowEpochMs: Long = System.currentTimeMillis()
    ): NetworkBaseline {
        val gateway = devices.firstOrNull { it.isGateway }
        val macCount = devices.count { !it.mac.isNullOrBlank() }
        val coverageNote = buildString {
            append("${devices.size} devices recorded; ")
            append(if (shizukuAvailable) "Shizuku active ($macCount MAC addresses captured)." else "Shizuku inactive ($macCount MAC addresses captured).")
            if (!locationPermissionGranted) {
                append(" Location permission not granted (SSID/BSSID may be unavailable).")
            }
        }

        return NetworkBaseline(
            savedAtEpochMs = nowEpochMs,
            ssid = network.wifiSsid,
            bssid = network.wifiBssid,
            gatewayIp = network.gatewayIp ?: gateway?.ip,
            gatewayMac = gateway?.mac,
            gatewayVendor = gateway?.vendor,
            localIp = network.localIp,
            subnetCidr = network.subnetCidr,
            dnsServers = network.dnsServers,
            privateDnsMode = network.privateDnsMode,
            privateDnsHost = network.privateDnsHost,
            wifiSecurityLabel = network.wifiSecurityLabel,
            wifiFrequencyMhz = network.wifiFrequencyMhz,
            vpnActive = network.vpnActive,
            devices = devices,
            shizukuAvailable = shizukuAvailable,
            locationPermissionGranted = locationPermissionGranted,
            discoveryCoverageNote = coverageNote
        )
    }

    fun compare(
        profile: NetworkProfile,
        currentNetwork: NetworkContextInfo,
        currentDevices: List<DeviceInfo>,
        shizukuAvailable: Boolean,
        locationPermissionGranted: Boolean,
        manualResolutions: Map<String, String> = emptyMap(), // currentDevice.id -> baselineDevice.id
        nowEpochMs: Long = System.currentTimeMillis()
    ): BaselineComparisonResult? {
        val baseline = profile.baseline ?: return null

        val configChanges = compareNetworkConfig(baseline, currentNetwork, currentDevices)
        val coverageNotes = buildCoverageWarnings(
            baseline = baseline,
            currentNetwork = currentNetwork,
            currentDevices = currentDevices,
            shizukuAvailable = shizukuAvailable,
            locationPermissionGranted = locationPermissionGranted
        )

        val matchedBaselineIndices = mutableSetOf<Int>()
        val matchedCurrentIndices = mutableSetOf<Int>()
        val deviceChanges = mutableListOf<DeviceChangeEntry>()
        val ambiguousMatches = mutableListOf<AmbiguousMatchCandidate>()
        var unchangedTrusted = 0
        var unchangedOther = 0

        val baseDevices = baseline.devices
        // Detect any MAC shared across 2+ IPs in either baseline or current devices, or already keyed as MAC@IP.
        val sharedMacs = HashSet<String>().apply {
            addAll(com.lanaudit.app.model.IdentityMemory.detectSharedMacs(currentDevices.map { it.ip to it.mac }))
            addAll(com.lanaudit.app.model.IdentityMemory.detectSharedMacs(baseDevices.map { it.ip to it.mac }))
            for (d in currentDevices + baseDevices) {
                val norm = com.lanaudit.app.model.IdentityMemory.mac(d.mac) ?: continue
                if (d.id.equals("$norm@${d.ip}", ignoreCase = true)) add(norm)
            }
        }

        val baselineIndicesByMac = mutableMapOf<String, MutableList<Int>>()
        baseDevices.forEachIndexed { idx, d ->
            com.lanaudit.app.model.IdentityMemory.mac(d.mac)?.let { mac ->
                baselineIndicesByMac.getOrPut(mac) { mutableListOf() }.add(idx)
            }
        }

        fun recordMatch(currIdx: Int, baseIdx: Int, confidence: MatchConfidence) {
            if (!matchedCurrentIndices.add(currIdx)) return
            matchedBaselineIndices.add(baseIdx)
            val current = currentDevices[currIdx]
            val base = baseDevices[baseIdx]
            val diffs = diffDevice(base, current)
            if (diffs.isEmpty()) {
                if (current.trust == TrustClassification.TRUSTED || base.trust == TrustClassification.TRUSTED) {
                    unchangedTrusted++
                } else {
                    unchangedOther++
                }
            } else {
                deviceChanges.add(
                    DeviceChangeEntry(
                        deviceKey = "${current.id}@${current.ip}#$currIdx",
                        displayName = current.displayName,
                        confidence = confidence,
                        changes = diffs,
                        currentDevice = current,
                        baselineDevice = base
                    )
                )
            }
        }

        fun recordAmbiguous(currIdx: Int, baseIdx: Int, reason: String) {
            if (!matchedCurrentIndices.add(currIdx)) return
            matchedBaselineIndices.add(baseIdx)
            val current = currentDevices[currIdx]
            val base = baseDevices[baseIdx]
            ambiguousMatches.add(
                AmbiguousMatchCandidate(
                    candidateId = "${current.id}@${current.ip}->${base.id}@${base.ip}#${currIdx}_${baseIdx}",
                    currentDevice = current,
                    baselineDevice = base,
                    reason = reason
                )
            )
        }

        fun isSharedMac(d: DeviceInfo): Boolean {
            val norm = com.lanaudit.app.model.IdentityMemory.mac(d.mac) ?: return false
            return norm in sharedMacs
        }

        // Pass 0: Explicit manual resolutions chosen by the user (supports both "id|ip" and legacy "id" keys)
        currentDevices.forEachIndexed { currIdx, curr ->
            val resolvedKey = manualResolutions["${curr.id}|${curr.ip}"] ?: manualResolutions[curr.id] ?: return@forEachIndexed
            val baseIdx = baseDevices.indexOfFirst { base ->
                (resolvedKey == "${base.id}|${base.ip}" || resolvedKey == base.id)
            }
            if (baseIdx >= 0 && baseIdx !in matchedBaselineIndices) {
                recordMatch(currIdx, baseIdx, MatchConfidence.HIGH)
            }
        }

        // Pass 0.5: Shared MAC devices match strictly by exact (MAC + IP)
        currentDevices.forEachIndexed { currIdx, curr ->
            if (currIdx in matchedCurrentIndices || !isSharedMac(curr)) return@forEachIndexed
            val mac = com.lanaudit.app.model.IdentityMemory.mac(curr.mac) ?: return@forEachIndexed
            val candidates = baselineIndicesByMac[mac].orEmpty()
                .filter { it !in matchedBaselineIndices && baseDevices[it].ip == curr.ip }
            if (candidates.size == 1) {
                recordMatch(currIdx, candidates.first(), MatchConfidence.HIGH)
            }
        }

        // Pass 1: High-confidence exact non-randomised MAC match (non-shared MACs only)
        currentDevices.forEachIndexed { currIdx, curr ->
            if (currIdx in matchedCurrentIndices || isSharedMac(curr)) return@forEachIndexed
            val mac = com.lanaudit.app.model.IdentityMemory.mac(curr.mac) ?: return@forEachIndexed
            if (OuiDatabase.isLocallyAdministered(mac)) return@forEachIndexed
            val candidates = baselineIndicesByMac[mac].orEmpty().filter { it !in matchedBaselineIndices }
            if (candidates.size == 1) {
                recordMatch(currIdx, candidates.first(), MatchConfidence.HIGH)
            }
        }

        // Pass 2: Exact randomised MAC match (non-shared MACs only, same device if MAC has not rotated yet)
        currentDevices.forEachIndexed { currIdx, curr ->
            if (currIdx in matchedCurrentIndices || isSharedMac(curr)) return@forEachIndexed
            val mac = com.lanaudit.app.model.IdentityMemory.mac(curr.mac) ?: return@forEachIndexed
            val candidates = baselineIndicesByMac[mac].orEmpty().filter { it !in matchedBaselineIndices }
            if (candidates.size == 1) {
                recordMatch(currIdx, candidates.first(), MatchConfidence.MEDIUM)
            }
        }

        // Pass 3: Gateway-to-gateway match (if MAC unavailable or gateway swapped)
        val currGwIdx = currentDevices.indices.firstOrNull { currentDevices[it].isGateway && it !in matchedCurrentIndices }
        val baseGwIdx = baseDevices.indices.firstOrNull { baseDevices[it].isGateway && it !in matchedBaselineIndices }
        if (currGwIdx != null && baseGwIdx != null) {
            val currGw = currentDevices[currGwIdx]
            val baseGw = baseDevices[baseGwIdx]
            if (currGw.mac == null || baseGw.mac == null || currGw.mac.equals(baseGw.mac, true)) {
                recordMatch(currGwIdx, baseGwIdx, MatchConfidence.HIGH)
            } else {
                recordAmbiguous(
                    currGwIdx,
                    baseGwIdx,
                    "Gateway IP matches (${currGw.ip}), but hardware MAC changed (${baseGw.mac} -> ${currGw.mac}). Confirm whether the router or mesh node changed."
                )
            }
        }

        // Pass 4 & 5: Hostname/mDNS/SSDP name matching & IP fallback
        currentDevices.forEachIndexed { currIdx, curr ->
            if (currIdx in matchedCurrentIndices) return@forEachIndexed
            val remainingBaseIndices = baseDevices.indices.filter { it !in matchedBaselineIndices }

            if (!isSharedMac(curr)) {
                val strongNameMatches = remainingBaseIndices.filter { bIdx ->
                    val base = baseDevices[bIdx]
                    !isSharedMac(base) &&
                        sharesMeaningfulName(curr, base) &&
                        (curr.mac == null || base.mac == null ||
                            OuiDatabase.isLocallyAdministered(curr.mac) ||
                            OuiDatabase.isLocallyAdministered(base.mac))
                }

                if (strongNameMatches.size == 1) {
                    val baseIdx = strongNameMatches.first()
                    val base = baseDevices[baseIdx]
                    if (curr.ip == base.ip || sameKnownMaker(curr, base)) {
                        recordMatch(currIdx, baseIdx, MatchConfidence.MEDIUM)
                    } else {
                        recordAmbiguous(
                            currIdx,
                            baseIdx,
                            "Name matches (${curr.displayName}), but IP/MAC differs and manufacturer cannot confirm identity. Could be DHCP reassignment or MAC randomisation."
                        )
                    }
                    return@forEachIndexed
                }
            }

            // Pass 5: Same IP address when MAC is unavailable on either side, or MAC changed at the same IP
            val ipMatches = remainingBaseIndices.filter { baseDevices[it].ip == curr.ip }
            if (ipMatches.size == 1) {
                val baseIdx = ipMatches.first()
                val base = baseDevices[baseIdx]
                val macsConflict = curr.mac != null && base.mac != null &&
                    !curr.mac.equals(base.mac, ignoreCase = true)
                if (!macsConflict) {
                    recordMatch(currIdx, baseIdx, MatchConfidence.MEDIUM)
                } else {
                    val bothRandom = OuiDatabase.isLocallyAdministered(curr.mac!!) ||
                        OuiDatabase.isLocallyAdministered(base.mac!!)
                    recordAmbiguous(
                        currIdx,
                        baseIdx,
                        if (bothRandom) {
                            "Same IP (${curr.ip}) with rotated private/randomised MAC address. Confirm whether this is the same device."
                        } else {
                            "Same IP (${curr.ip}) now held by a different MAC (${base.mac} -> ${curr.mac}). Could be DHCP reassignment."
                        }
                    )
                }
            }
        }

        val newlyObserved = currentDevices.filterIndexed { idx, _ -> idx !in matchedCurrentIndices }
        val notCurrentlyVisible = baseDevices.filterIndexed { idx, _ -> idx !in matchedBaselineIndices }

        return BaselineComparisonResult(
            profileId = profile.id,
            profileName = profile.name,
            baselineSavedAtMs = baseline.savedAtEpochMs,
            comparedAtMs = nowEpochMs,
            totalObserved = currentDevices.size,
            unchangedTrustedCount = unchangedTrusted,
            unchangedOtherCount = unchangedOther,
            newlyObserved = newlyObserved,
            notCurrentlyVisible = notCurrentlyVisible,
            deviceChanges = deviceChanges,
            ambiguousMatches = ambiguousMatches,
            configChanges = configChanges,
            coverageNotes = coverageNotes
        )
    }

    private fun compareNetworkConfig(
        baseline: NetworkBaseline,
        current: NetworkContextInfo,
        currentDevices: List<DeviceInfo>
    ): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()
        val currentGw = currentDevices.firstOrNull { it.isGateway }

        if (!baseline.ssid.isNullOrBlank() && !current.wifiSsid.isNullOrBlank() && baseline.ssid != current.wifiSsid) {
            diffs.add(FieldDiff("Wi-Fi SSID", baseline.ssid, current.wifiSsid))
        }
        if (!baseline.gatewayIp.isNullOrBlank() && !current.gatewayIp.isNullOrBlank() && baseline.gatewayIp != current.gatewayIp) {
            diffs.add(FieldDiff("Gateway IP", baseline.gatewayIp, current.gatewayIp))
        }
        val currentGwMac = currentGw?.mac
        if (!baseline.gatewayMac.isNullOrBlank() && !currentGwMac.isNullOrBlank() &&
            !baseline.gatewayMac.equals(currentGwMac, ignoreCase = true)
        ) {
            diffs.add(FieldDiff("Gateway MAC", baseline.gatewayMac, currentGwMac))
        }
        if (!baseline.subnetCidr.isNullOrBlank() && !current.subnetCidr.isNullOrBlank() &&
            baseline.subnetCidr != current.subnetCidr
        ) {
            diffs.add(FieldDiff("Subnet", baseline.subnetCidr, current.subnetCidr))
        }
        val baseDns = baseline.dnsServers.sorted().joinToString(", ").ifBlank { "Unavailable" }
        val currDns = current.dnsServers.sorted().joinToString(", ").ifBlank { "Unavailable" }
        if (baseline.dnsServers.isNotEmpty() && current.dnsServers.isNotEmpty() && baseDns != currDns) {
            diffs.add(FieldDiff("DNS Servers", baseDns, currDns))
        }
        if (!baseline.wifiSecurityLabel.isNullOrBlank() && !current.wifiSecurityLabel.isNullOrBlank() &&
            baseline.wifiSecurityLabel != current.wifiSecurityLabel
        ) {
            diffs.add(FieldDiff("Wi-Fi Security", baseline.wifiSecurityLabel, current.wifiSecurityLabel))
        }
        if (baseline.vpnActive != current.vpnActive) {
            diffs.add(
                FieldDiff(
                    "Device VPN State",
                    if (baseline.vpnActive) "Active" else "Not Detected",
                    if (current.vpnActive) "Active" else "Not Detected"
                )
            )
        }
        if (baseline.privateDnsMode != "Unknown" && current.privateDnsMode != "Unknown" &&
            (baseline.privateDnsMode != current.privateDnsMode || baseline.privateDnsHost != current.privateDnsHost)
        ) {
            val before = listOfNotNull(baseline.privateDnsMode, baseline.privateDnsHost).joinToString(" • ")
            val after = listOfNotNull(current.privateDnsMode, current.privateDnsHost).joinToString(" • ")
            diffs.add(FieldDiff("Private DNS", before, after))
        }

        return diffs
    }

    private fun diffDevice(base: DeviceInfo, curr: DeviceInfo): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()
        if (base.ip != curr.ip) {
            diffs.add(FieldDiff("IP Address", base.ip, curr.ip))
        }
        if (!base.mac.isNullOrBlank() && !curr.mac.isNullOrBlank() && !base.mac.equals(curr.mac, ignoreCase = true)) {
            diffs.add(FieldDiff("MAC Address", base.mac, curr.mac))
        }
        val baseName = base.hostname?.takeIf { it != base.ip } ?: base.mdnsNames.firstOrNull() ?: base.ssdpInfo?.friendlyName
        val currName = curr.hostname?.takeIf { it != curr.ip } ?: curr.mdnsNames.firstOrNull() ?: curr.ssdpInfo?.friendlyName
        if (!baseName.isNullOrBlank() && !currName.isNullOrBlank() && baseName != currName) {
            diffs.add(FieldDiff("Device Name", baseName, currName))
        }
        // Only compare ports that both audits actually probed (prevents false port-drift alerts across standard vs deep scans).
        val sameDepth = base.deepProbed != null && base.deepProbed == curr.deepProbed
        fun comparable(d: DeviceInfo) = d.openPorts.map { it.port }
            .filter { sameDepth || it in ServiceInspector.STANDARD_PORTS }.sorted()
        val basePorts = comparable(base)
        val currPorts = comparable(curr)
        if (basePorts != currPorts) {
            diffs.add(
                FieldDiff(
                    "Observed Services",
                    basePorts.joinToString(", ").ifBlank { "None" },
                    currPorts.joinToString(", ").ifBlank { "None" }
                )
            )
        }
        return diffs
    }

    private fun sharesMeaningfulName(a: DeviceInfo, b: DeviceInfo): Boolean {
        val aNames = collectNames(a)
        val bNames = collectNames(b)
        return aNames.any { it in bNames }
    }

    private fun knownMaker(d: DeviceInfo): String? =
        com.lanaudit.app.model.DeviceNames.maker(d)
            ?.trim()
            ?.takeIf {
                it.isNotEmpty() &&
                    !it.equals("Unknown", ignoreCase = true) &&
                    !it.equals("Private / Randomised MAC", ignoreCase = true)
            }
            ?.lowercase()

    private fun sameKnownMaker(a: DeviceInfo, b: DeviceInfo): Boolean {
        val ma = knownMaker(a) ?: return false
        val mb = knownMaker(b) ?: return false
        return ma == mb
    }

    private fun collectNames(d: DeviceInfo): Set<String> {
        val set = mutableSetOf<String>()
        d.hostname?.takeIf { it.isNotBlank() && it != d.ip }?.let { set.add(it.lowercase()) }
        d.netBiosName?.takeIf { it.isNotBlank() }?.let { set.add(it.lowercase()) }
        d.ssdpInfo?.friendlyName?.takeIf { it.isNotBlank() }?.let { set.add(it.lowercase()) }
        d.mdnsNames.forEach { if (it.isNotBlank()) set.add(it.lowercase()) }
        return set
    }

    private fun buildCoverageWarnings(
        baseline: NetworkBaseline,
        currentNetwork: NetworkContextInfo,
        currentDevices: List<DeviceInfo>,
        shizukuAvailable: Boolean,
        locationPermissionGranted: Boolean
    ): List<String> {
        val notes = mutableListOf<String>()
        if (!shizukuAvailable) {
            notes.add("Shizuku is not active: MAC addresses may be unavailable on Android 10+, reducing device matching confidence.")
        } else if (!baseline.shizukuAvailable) {
            notes.add("Baseline was recorded without Shizuku; some matches rely on IP or hostname rather than hardware MAC.")
        }
        if (!locationPermissionGranted) {
            notes.add("Location permission is not granted: SSID/BSSID cannot be verified to confirm you are on the exact same Wi-Fi network.")
        }
        if (baseline.bssid != null && currentNetwork.wifiBssid != null &&
            !baseline.bssid.equals(currentNetwork.wifiBssid, ignoreCase = true) &&
            baseline.ssid == currentNetwork.wifiSsid
        ) {
            notes.add("Connected to a different access point BSSID on the same SSID (normal on Mesh Wi-Fi or multi-AP networks).")
        }
        val randomizedCount = currentDevices.count { it.mac != null && OuiDatabase.isLocallyAdministered(it.mac) }
        if (randomizedCount > 0) {
            notes.add("$randomizedCount device(s) use private/randomised MAC addresses, which can appear as newly observed after rotation.")
        }
        notes.add("Devices not visible in a single audit may simply be asleep, powered off, or blocking discovery — not necessarily removed or offline.")
        return notes
    }
}
