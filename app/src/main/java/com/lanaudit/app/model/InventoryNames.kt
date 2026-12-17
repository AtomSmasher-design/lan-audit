package com.lanaudit.app.model

import com.lanaudit.app.data.OuiDatabase

/** Local display hints only. No inferred trust and no requests or redirects. */
object InventoryNames {
    private val generic = setOf("unknown", "unknown device", "opening", "login", "log in", "admin", "localhost",
        "default", "none", "home", "index", "router", "welcome", "device", "null", "n/a", "android")
    private val numeric = Regex("""^(?:\d+\.){3}\d+$|^[a-f0-9]{12}$|^(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}$""", RegexOption.IGNORE_CASE)
    fun clean(input: String?): String? {
        val label = input?.filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
            ?.trim()?.trimEnd('.', '…')?.removeSuffix(".local")?.trim()?.take(80) ?: return null
        return label.takeIf { it.any(Char::isLetter) && it.lowercase() !in generic && !numeric.matches(it) && !it.contains("://") }
    }

    fun advertised(d: DeviceInfo): Pair<String,String>? {
        val choices = listOf(d.ssdpInfo?.friendlyName to "Device name", d.netBiosName to "Computer name") +
            d.mdnsNames.map { it.substringBefore("._") to "Local service name" } +
            listOf(d.hostname to if ("Imported" in d.discoverySources) "Router list" else "Host name",
                d.ssdpInfo?.modelName to "Reported model")
        for ((value, source) in choices) {
            val name = clean(value) ?: continue
            if (!name.startsWith("_") && !name.equals(d.mac, true) && name != d.ip) return name to source
        }
        return null
    }

    private val brands = listOf("TP-Link", "Huawei", "Netgear", "D-Link", "Zyxel", "Ubiquiti",
        "Synology", "QNAP", "Brother", "Epson", "Canon", "Wyze", "Sonos", "Linksys", "ASUS")
    private val tags = Regex("""(?i)<(?:img|meta)\b[^>]{1,512}>""")
    private val attribute = Regex("""(?i)\b(alt|content|name|property)\s*=\s*["']([^"']{1,100})["']""")
    fun pageLabel(html: String): String? {
        val sample = html.take(8192)
        if (Regex("""(?i)\b(?:tplinkrepeater|tplinkextender)\.net\b""").containsMatchIn(sample)) return "TP-Link extender"
        if (Regex("""(?i)>\s*Reliably Smart\s*<""").containsMatchIn(sample) &&
            Regex("""(?i)<img\b[^>]{0,512}\balt\s*=\s*["']logo["']""").containsMatchIn(sample)) return "TP-Link"
        for (tag in tags.findAll(sample)) {
            val attrs = attribute.findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val label = if (tag.value.startsWith("<img", true)) attrs["alt"] else {
                if ((attrs["name"] ?: attrs["property"])?.lowercase() !in listOf("application-name","og:site_name")) continue
                attrs["content"]
            } ?: continue
            val simple = label.lowercase().replace("-", "").replace(" ", "").removeSuffix("logo")
            brands.firstOrNull { it.lowercase().replace("-", "") == simple }?.let { return it }
        }
        return null
    }

    fun key(mac: String?): String? = mac?.let(OuiDatabase::normalizeMac)?.takeUnless {
        it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" || (it.take(2).toInt(16) and 1) != 0
    }

    fun sameGateway(current: List<DeviceInfo>, earlier: List<DeviceInfo>): Boolean {
        val gw = key(current.firstOrNull { it.isGateway }?.mac) ?: return false
        val currentScope = current.firstOrNull { it.isGateway }?.identityScope
        val previousScope = earlier.firstOrNull { it.isGateway }?.identityScope
        return currentScope == previousScope && gw == key(earlier.firstOrNull { it.isGateway }?.mac)
    }

    fun importedNames(rows: List<DeviceInfo>): Map<String,String> =
        rows.filter { "Imported" in it.discoverySources }.mapNotNull { d ->
            val mac = key(d.mac) ?: return@mapNotNull null
            val label = clean(d.hostname) ?: return@mapNotNull null
            mac to label
        }.groupBy({ it.first }, { it.second }).mapNotNull { (mac,names) ->
            names.distinct().singleOrNull()?.let { mac to it }
        }.toMap()

    data class Sighting(val name: String, val lastSeen: Long, val ambiguous: Boolean)

    fun previous(current: List<DeviceInfo>, history: List<ScanHistoryEntry>): List<Sighting> {
        val seen = current.mapNotNull { key(it.mac) }.toMutableSet()
        val unmatched = current.filter { key(it.mac) == null && !it.isLocalDevice }.map { it.ip }.toSet()
        val result = mutableListOf<Sighting>()
        for (scan in history.sortedByDescending { it.timestampEpochMs }.take(12)) {
            if (!sameGateway(current, scan.devices)) continue
            for (device in scan.devices) {
                if (device.isLocalDevice || device.isGateway) continue
                val mac = key(device.mac) ?: continue
                if (!seen.add(mac) || device.trust == TrustClassification.RETIRED) continue
                if (device.discoverySources == listOf("Imported")) continue
                val name = device.displayName
                val time = device.lastSeenEpochMs.takeIf { it > 0 } ?: scan.timestampEpochMs
                if (name !in setOf("Device with a web page", "Unnamed device"))
                    result.add(Sighting(name, time, device.ip in unmatched))
            }
        }
        return result.take(12)
    }
}