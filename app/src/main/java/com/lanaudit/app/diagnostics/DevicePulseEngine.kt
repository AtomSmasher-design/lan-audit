package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DevicePulseProfile
import com.lanaudit.app.model.PortDriftEvent
import com.lanaudit.app.model.ScanHistoryEntry

/**
 * LAN Audit v4.9.2 — Longitudinal Device Intelligence ("Device Pulse").
 *
 * Analyses local encrypted scan history for a single device to compute:
 *  - Presence consistency % across eligible audits on the same subnet/profile
 *  - IP stability & DHCP churn count
 *  - MAC randomisation / rotation behaviour
 *  - Chronological Port & Service Drift timeline (first-seen, last-seen, open/closed)
 *  - Cross-profile observation footprint
 */
object DevicePulseEngine {

    fun analyse(
        device: DeviceInfo,
        scanHistory: List<ScanHistoryEntry>
    ): DevicePulseProfile {
        val targetMac = device.mac?.uppercase()?.takeIf { it.isNotBlank() }
        val targetIp = device.ip

        // Chronological order (oldest -> newest) for accurate first-seen / last-seen & churn tracking
        val chronological = scanHistory.sortedBy { it.timestampEpochMs }

        val matchedObservations = mutableListOf<Pair<ScanHistoryEntry, DeviceInfo>>()
        val profileNames = LinkedHashSet<String>()
        val distinctIps = LinkedHashSet<String>()
        val distinctMacs = LinkedHashSet<String>()

        if (!targetMac.isNullOrBlank()) distinctMacs.add(targetMac)
        distinctIps.add(targetIp)
        device.ipHistory.forEach { if (it.isNotBlank()) distinctIps.add(it) }
        device.macHistory.forEach { if (it.isNotBlank()) distinctMacs.add(it.uppercase()) }

        var ipTransitions = 0
        var lastObservedIp: String? = null

        // Port history map: port -> (serviceName, firstSeen, lastSeen, count)
        data class PortAccum(var service: String, var first: Long, var last: Long, var count: Int)
        val portMap = LinkedHashMap<Int, PortAccum>()

        for (entry in chronological) {
            val hit = entry.devices.firstOrNull { d ->
                if (targetMac != null) {
                    d.mac?.equals(targetMac, ignoreCase = true) == true
                } else {
                    d.id == device.id && d.ip == targetIp && d.mac.isNullOrBlank()
                }
            }
            if (hit != null) {
                matchedObservations += entry to hit
                val profLabel = entry.networkProfileName?.ifBlank { null }
                    ?: entry.wifiSsid?.ifBlank { null }
                    ?: entry.subnetCidr
                profileNames.add(profLabel)

                distinctIps.add(hit.ip)
                if (lastObservedIp != null && lastObservedIp != hit.ip) {
                    ipTransitions++
                }
                lastObservedIp = hit.ip

                if (!hit.mac.isNullOrBlank()) distinctMacs.add(hit.mac.uppercase())

                for (p in hit.openPorts) {
                    val acc = portMap[p.port]
                    if (acc == null) {
                        portMap[p.port] = PortAccum(p.serviceName, entry.timestampEpochMs, entry.timestampEpochMs, 1)
                    } else {
                        acc.last = maxOf(acc.last, entry.timestampEpochMs)
                        acc.first = minOf(acc.first, entry.timestampEpochMs)
                        acc.count += 1
                        if (acc.service.isBlank() && p.serviceName.isNotBlank()) acc.service = p.serviceName
                    }
                }
            }
        }

        // Include current live open ports in drift timeline
        val liveOpenPortSet = device.openPorts.map { it.port }.toSet()
        val nowTs = device.lastSeenEpochMs ?: System.currentTimeMillis()
        for (p in device.openPorts) {
            val acc = portMap[p.port]
            if (acc == null) {
                portMap[p.port] = PortAccum(p.serviceName, nowTs, nowTs, 1)
            } else {
                acc.last = maxOf(acc.last, nowTs)
            }
        }

        val eligibleAudits = chronological.size
        val observedAudits = matchedObservations.size
        val presencePct = if (eligibleAudits == 0) 0 else ((observedAudits * 100.0) / eligibleAudits.toDouble()).toInt().coerceIn(0, 100)

        val ipStabilityLabel = when {
            observedAudits < 2 -> "Insufficient history"
            distinctIps.size <= 1 && ipTransitions == 0 -> "Static / Sticky IP"
            ipTransitions <= 1 -> "Mostly Stable (${distinctIps.size} IPs)"
            else -> "Dynamic DHCP Churn ($ipTransitions changes across ${distinctIps.size} IPs)"
        }

        val isLAA = distinctMacs.any { isLocallyAdministeredMac(it) }
        val macRotating = isLAA || distinctMacs.size > 1
        val macNote = when {
            isLAA && distinctMacs.size > 1 -> "Locally administered (randomised) MAC with ${distinctMacs.size} addresses observed — expected for modern phones/tablets."
            isLAA -> "Locally administered address. Rotation is unconfirmed."
            distinctMacs.size > 1 -> "${distinctMacs.size} distinct hardware MACs associated with this device record."
            distinctMacs.size == 1 -> "Consistent hardware MAC observed."
            else -> "MAC unavailable (Shizuku/ARP table not readable for this entry)."
        }

        val driftEvents = portMap.entries
            .sortedBy { it.key }
            .map { (port, acc) ->
                PortDriftEvent(
                    port = port,
                    serviceName = acc.service.ifBlank { "TCP/$port" },
                    firstSeenEpochMs = acc.first,
                    lastSeenEpochMs = acc.last,
                    currentlyOpen = port in liveOpenPortSet,
                    observationCount = acc.count
                )
            }

        val summary = if (eligibleAudits == 0) "No comparable audits" else "Observed in $observedAudits/$eligibleAudits local audit(s) ($presencePct%) • $ipStabilityLabel • ${driftEvents.size} unique port(s) tracked."

        return DevicePulseProfile(
            deviceKey = device.id,
            presencePercent = presencePct,
            observedAudits = observedAudits,
            eligibleAudits = eligibleAudits,
            distinctIps = distinctIps.toList(),
            ipChurnCount = ipTransitions,
            ipStabilityLabel = ipStabilityLabel,
            macRandomisedOrRotating = macRotating,
            macBehaviourNote = macNote,
            portDriftEvents = driftEvents,
            observedProfiles = profileNames.toList(),
            summaryLine = summary
        )
    }

    private fun isLocallyAdministeredMac(mac: String): Boolean {
        val firstByte = mac.split(':', '-').firstOrNull()?.toIntOrNull(16) ?: return false
        return (firstByte and 0x02) != 0
    }
}
