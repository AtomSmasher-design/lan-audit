package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.IpAllocationNote
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.SubnetZone
import com.lanaudit.app.model.TrustClassification

enum class IpSlotState(val displayLabel: String) {
    GATEWAY("Gateway"),
    THIS_HANDSET("This Handset"),
    LIVE_TRUSTED("Last audit - Trusted"),
    LIVE_IOT_CAMERA("Last audit - Camera / IoT"),
    LIVE_UNKNOWN_REVIEW("Last audit - Unknown / Review"),
    RESERVED_OFFLINE("Reserved (Unseen)"),
    HISTORICAL_ONLY("Historical Only"),
    FREE("Unobserved")
}

data class SubnetSlot(
    val hostOctet: Int,
    val ipAddress: String,
    val state: IpSlotState,
    val recommendedZone: SubnetZone,
    val liveDevice: DeviceInfo? = null,
    val reservation: IpAllocationNote? = null,
    val historicalMacs: List<String> = emptyList(),
    val historicalNames: List<String> = emptyList(),
    val hasCollisionWarning: Boolean = false
)

data class SubnetCollisionAlert(
    val ipAddress: String,
    val distinctMacs: List<String>,
    val summary: String
)

data class SubnetIpamReport(
    val subnetPrefix: String,
    val subnetCidr: String,
    val slots: List<SubnetSlot>,
    val liveCount: Int,
    val reservedCount: Int,
    val historicalOnlyCount: Int,
    val freeCount: Int,
    val utilisationPercent: Int,
    val largestContiguousFreeBlock: String,
    val collisionAlerts: List<SubnetCollisionAlert>,
    val zoneBreakdown: Map<SubnetZone, Int>
)

/**
 * LAN Audit v4.9.2 — Offline Visual /24 Subnet & IPAM Planner Engine.
 *
 * Maps live devices, historical audit observations, and owner static reservations across
 * the 254 usable host addresses of the active /24 subnet, detects multi-MAC IP collisions,
 * recommends clean allocation zones, and generates CSV/redacted IP plans safely.
 */
object SubnetIpamEngine {

    fun recommendedZoneForOctet(octet: Int): SubnetZone = when (octet) {
        1 -> SubnetZone.GATEWAY
        in 2..19 -> SubnetZone.INFRASTRUCTURE
        in 20..49 -> SubnetZone.SERVERS_PRINTERS
        in 50..99 -> SubnetZone.CAMERAS_IOT
        in 100..220 -> SubnetZone.CLIENT_DHCP
        else -> SubnetZone.RESERVED_STATIC
    }

    fun supportsPlan(network: NetworkContextInfo): Boolean {
        val ip = network.localIp ?: return false
        val parts = ip.split('.')
        return network.isWifiConnected && network.prefixLength == 24 &&
            parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } &&
            network.subnetCidr == ip.substringBeforeLast('.') + ".0/24"
    }

    fun extractSlash24Prefix(network: NetworkContextInfo, devices: List<DeviceInfo>): String {
        val candidate = network.localIp
            ?: network.gatewayIp
            ?: devices.firstOrNull()?.ip
            ?: "192.168.1.1"
        val parts = candidate.split('.')
        return if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            "${parts[0]}.${parts[1]}.${parts[2]}"
        } else {
            "192.168.1"
        }
    }

    fun buildReport(
        network: NetworkContextInfo,
        liveDevices: List<DeviceInfo>,
        scanHistory: List<ScanHistoryEntry>,
        allocations: List<IpAllocationNote>
    ): SubnetIpamReport {
        val prefix = extractSlash24Prefix(network, liveDevices)
        val liveByIp = liveDevices.associateBy { it.ip }
        val allocByIp = allocations.associateBy { it.ipAddress }

        // Gather historical MACs & names per IP within this /24 prefix
        val histMacsByIp = LinkedHashMap<String, LinkedHashSet<String>>()
        val histNamesByIp = LinkedHashMap<String, LinkedHashSet<String>>()

        fun recordObs(dev: DeviceInfo) {
            if (!dev.ip.startsWith("$prefix.")) return
            if (!dev.mac.isNullOrBlank()) {
                histMacsByIp.getOrPut(dev.ip) { LinkedHashSet() }.add(dev.mac.uppercase())
            }
            histNamesByIp.getOrPut(dev.ip) { LinkedHashSet() }.add(dev.displayName)
        }

        liveDevices.forEach(::recordObs)
        scanHistory.forEach { entry -> entry.devices.forEach(::recordObs) }

        val collisions = mutableListOf<SubnetCollisionAlert>()
        val slots = (1..254).map { octet ->
            val ip = "$prefix.$octet"
            val live = liveByIp[ip]
            val res = allocByIp[ip]
            val macs = histMacsByIp[ip]?.toList().orEmpty()
            val names = histNamesByIp[ip]?.toList().orEmpty()
            val collision = macs.size >= 2
            if (collision) {
                collisions += SubnetCollisionAlert(
                    ipAddress = ip,
                    distinctMacs = macs,
                    summary = "$ip has been observed with ${macs.size} distinct MAC addresses across local audits (DHCP lease reuse, MAC randomisation, or static conflict)."
                )
            }

            val state = when {
                ip == network.gatewayIp || live?.isGateway == true -> IpSlotState.GATEWAY
                ip == network.localIp -> IpSlotState.THIS_HANDSET
                live != null && (live.category == DeviceCategory.CAMERA || live.category == DeviceCategory.IOT || live.category == DeviceCategory.SMART_APPLIANCE) ->
                    IpSlotState.LIVE_IOT_CAMERA
                live != null && live.trust == TrustClassification.TRUSTED -> IpSlotState.LIVE_TRUSTED
                live != null -> IpSlotState.LIVE_UNKNOWN_REVIEW
                res != null -> IpSlotState.RESERVED_OFFLINE
                names.isNotEmpty() -> IpSlotState.HISTORICAL_ONLY
                else -> IpSlotState.FREE
            }

            SubnetSlot(
                hostOctet = octet,
                ipAddress = ip,
                state = state,
                recommendedZone = res?.zone ?: recommendedZoneForOctet(octet),
                liveDevice = live,
                reservation = res,
                historicalMacs = macs,
                historicalNames = names,
                hasCollisionWarning = collision
            )
        }

        val liveCount = slots.count { it.liveDevice != null }
        val reservedCount = slots.count { it.reservation != null }
        val historicalOnlyCount = slots.count { it.state == IpSlotState.HISTORICAL_ONLY }
        val freeCount = slots.count { it.state == IpSlotState.FREE }
        val occupied = 254 - freeCount
        val utilPct = if (occupied == 0) 0 else kotlin.math.ceil((occupied * 100.0) / 254.0).toInt().coerceIn(1, 100)

        // Find largest contiguous FREE range for clean DHCP / static block planning
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        var runLen = 0
        for (slot in slots) {
            if (slot.state == IpSlotState.FREE) {
                if (runStart == -1) runStart = slot.hostOctet
                runLen++
                if (runLen > bestLen) {
                    bestLen = runLen
                    bestStart = runStart
                }
            } else {
                runStart = -1
                runLen = 0
            }
        }
        val freeBlockStr = if (bestLen > 0) {
            "$prefix.$bestStart – $prefix.${bestStart + bestLen - 1} ($bestLen addresses)"
        } else {
            "None (subnet fully allocated)"
        }

        val zoneCounts = SubnetZone.entries.associateWith { z ->
            slots.count { it.state != IpSlotState.FREE && it.recommendedZone == z }
        }

        return SubnetIpamReport(
            subnetPrefix = prefix,
            subnetCidr = "$prefix.0/24",
            slots = slots,
            liveCount = liveCount,
            reservedCount = reservedCount,
            historicalOnlyCount = historicalOnlyCount,
            freeCount = freeCount,
            utilisationPercent = utilPct,
            largestContiguousFreeBlock = freeBlockStr,
            collisionAlerts = collisions,
            zoneBreakdown = zoneCounts
        )
    }

    /**
     * Formula-injection-safe CSV export of occupied & reserved subnet slots.
     * When [redacted] is true, masks subnet prefix, MACs, and device labels consistently.
     */
    fun exportPlanCsv(report: SubnetIpamReport, redacted: Boolean = false): String {
        val sb = StringBuilder()
        sb.appendLine("IP Address,State,Zone,Device / Label,MAC Count,Collision Warning,Notes")
        val relevant = report.slots.filter { it.state != IpSlotState.FREE }
        relevant.forEachIndexed { idx, slot ->
            val ipOut = if (redacted) "198.51.100.${slot.hostOctet}" else slot.ipAddress
            val labelOut = if (redacted) {
                "HOST-${(idx + 1).toString().padStart(3, '0')}"
            } else {
                slot.reservation?.label?.ifBlank { null }
                    ?: slot.liveDevice?.displayName
                    ?: slot.historicalNames.firstOrNull()
                    ?: ""
            }
            val notesOut = if (redacted) {
                if (slot.reservation != null) "[REDACTED-RESERVATION]" else ""
            } else {
                slot.reservation?.notes ?: ""
            }
            sb.appendLine(
                listOf(
                    csvSafe(ipOut),
                    csvSafe(slot.state.displayLabel),
                    csvSafe(slot.recommendedZone.displayLabel),
                    csvSafe(labelOut),
                    slot.historicalMacs.size.toString(),
                    if (slot.hasCollisionWarning) "YES" else "NO",
                    csvSafe(notesOut)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun csvSafe(raw: String): String {
        val cleaned = raw.replace("\r", " ").replace("\n", " ").trim()
        val guarded = if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$cleaned"
        } else {
            cleaned
        }
        return if (guarded.contains(',') || guarded.contains('"')) {
            "\"${guarded.replace("\"", "\"\"")}\""
        } else {
            guarded
        }
    }
}
