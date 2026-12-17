package com.lanaudit.app.model

import java.security.MessageDigest

/** Indexes local preferences only. Network identifiers are hints, never authentication. */
object IdentityMemory {
    fun mac(value: String?) = InventoryNames.key(value)?.takeUnless { it == "02:00:00:00:00:00" }

    fun scope(gateway: String?, ssid: String?, subnet: String?): String? {
        if (subnet.isNullOrBlank()) return null
        val gw = mac(gateway) ?: return null
        val name = ssid?.takeUnless { it.isBlank() || it.equals("<unknown ssid>", true) } ?: return null
        val bytes = MessageDigest.getInstance("SHA-256").digest("$gw|$subnet|$name".toByteArray())
        return bytes.take(16).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }

    fun key(d: DeviceInfo): String {
        val address = mac(d.mac)
        return if (address != null && d.identityScope != null) "lan/${d.identityScope}/$address"
        else "audit/${d.firstSeenEpochMs}/${d.ip}/${address.orEmpty()}"
    }

    fun restoreEdits(d: DeviceInfo, saved: Map<String,DeviceUserPrefs>): DeviceInfo {
        val p = saved[key(d)] ?: return d
        return d.copy(customLabel = p.customLabel, ownerLabel = p.ownerLabel, locationRoom = p.locationRoom,
            userNotes = p.userNotes, customIconKey = p.customIconKey, isFavorite = p.isFavorite,
            category = p.categoryOverride ?: d.category, categoryManuallySet = p.categoryOverride != null,
            trust = if (d.isLocalDevice && p.trust == TrustClassification.UNKNOWN) TrustClassification.TRUSTED else p.trust)
    }

    fun matchingProfile(scope: String?, profiles: List<NetworkProfile>, active: String?): NetworkProfile? {
        if (scope == null) return null
        val matches = profiles.filter { profile ->
            val b = profile.baseline ?: return@filter false
            scope == IdentityMemory.scope(b.gatewayMac, b.ssid, b.subnetCidr)
        }
        return matches.singleOrNull() ?: matches.firstOrNull { it.id == active }
    }

    fun previousScore(scope: String?, history: List<ScanHistoryEntry>): Int? {
        if (scope == null) return null
        return history.firstOrNull { scan ->
            val gw = scan.devices.singleOrNull { it.isGateway }
            scope == IdentityMemory.scope(gw?.mac, scan.wifiSsid, scan.subnetCidr)
        }?.securityScore
    }

    fun names(scope: String?, history: List<ScanHistoryEntry>): Map<String,String> {
        if (scope == null) return emptyMap()
        val names = mutableMapOf<String,MutableSet<String>>()
        for (scan in history.sortedByDescending { it.timestampEpochMs }.take(24)) {
            val gateway = scan.devices.singleOrNull { it.isGateway } ?: continue
            if (scope != IdentityMemory.scope(gateway.mac,scan.wifiSsid,scan.subnetCidr)) continue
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

    fun recall(d: DeviceInfo, names: Map<String,String>): String? {
        if (d.isGateway || d.isLocalDevice || d.identityScope == null || InventoryNames.advertised(d) != null) return null
        return names[mac(d.mac) ?: return null]
    }
}
