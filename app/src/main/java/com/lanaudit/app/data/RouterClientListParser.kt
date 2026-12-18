package com.lanaudit.app.data

data class ImportedClientRecord(
    val ip: String,
    val mac: String? = null,
    val hostname: String? = null,
    /** The list gave this address to two different MACs, so neither its MAC nor its name can be relied on. */
    val conflicting: Boolean = false
)

/**
 * Parses pasted DHCP client / attached-device lists copied from common router admin web pages
 * (CSV, TSV, space/pipe-separated tables, or free-form lines containing IPv4 + MAC + hostname).
 */
object RouterClientListParser {

    private val ipv4Regex = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b""")
    private val macRegex = Regex("""\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\b""")
    private val hostnameTokenRegex = Regex("""^[A-Za-z0-9][A-Za-z0-9._-]{1,62}$""")

    private val ignoredWords = setOf(
        "static", "dynamic", "dhcp", "active", "online", "offline", "wired", "wireless",
        "wifi", "wi-fi", "lan", "wan", "2.4g", "5g", "2.4ghz", "5ghz", "6ghz", "eth",
        "ethernet", "guest", "main", "connected", "disconnected", "unknown", "none",
        "n/a", "yes", "no", "true", "false", "ip", "mac", "hostname", "host", "device",
        "name", "address", "status", "lease", "interface", "br0", "br-lan", "wlan0", "eth0"
    )

    fun parse(rawText: String): List<ImportedClientRecord> {
        if (rawText.isBlank()) return emptyList()

        // Every device is read in full first, on one line or with its MAC on a line below, and only then compared by address.
        val found = mutableListOf<ImportedClientRecord>()
        var waitingForMac = -1
        for (line in rawText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }) {
            val ip = ipv4Regex.find(line)?.value
            val rawMac = macRegex.find(line)?.value
            val mac = rawMac?.let { OuiDatabase.normalizeMac(it) }
            if (ip != null) {
                waitingForMac = -1
                if (!isPrivateIpv4(ip)) continue
                found += ImportedClientRecord(ip, mac, extractHostname(line, ip, rawMac))
                if (mac == null) waitingForMac = found.lastIndex
            } else if (mac != null && waitingForMac >= 0) {
                found[waitingForMac] = found[waitingForMac].copy(mac = mac)
                waitingForMac = -1
            }
        }
        return found.groupBy { it.ip }.map { (ip, rows) -> merge(ip, rows) }
    }

    /** Rows for one address. Two MACs mean two devices, so neither is picked. A name listed with the MAC beats one without. */
    private fun merge(ip: String, rows: List<ImportedClientRecord>): ImportedClientRecord {
        val macs = rows.mapNotNull { it.mac }.distinct()
        if (macs.size > 1) return ImportedClientRecord(ip, conflicting = true)
        val name = rows.lastOrNull { it.mac != null && it.hostname != null } ?: rows.lastOrNull { it.hostname != null }
        return ImportedClientRecord(ip, macs.firstOrNull(), name?.hostname)
    }

    private fun extractHostname(line: String, ip: String, rawMac: String?): String? {
        var cleaned = line.replace(ip, " ")
        if (rawMac != null) {
            cleaned = cleaned.replace(rawMac, " ")
        }
        val tokens = cleaned
            .split(',', '\t', ';', '|', ' ')
            .map { it.trim().trim('"', '\'', '(', ')', '[', ']') }
            .filter { it.isNotBlank() }

        for (token in tokens) {
            val lower = token.lowercase()
            if (lower in ignoredWords) continue
            if (token.all { it.isDigit() || it == ':' || it == '.' || it == '-' }) continue
            if (token.endsWith("mbps", ignoreCase = true) || token.endsWith("dbm", ignoreCase = true)) continue
            if (hostnameTokenRegex.matches(token) && token.any { it.isLetter() }) {
                return token
            }
        }
        return null
    }

    fun isPrivateIpv4(ip: String): Boolean {
        val parts = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return when {
            parts[0] == 10 -> true
            parts[0] == 172 && parts[1] in 16..31 -> true
            parts[0] == 192 && parts[1] == 168 -> true
            parts[0] == 169 && parts[1] == 254 -> true
            else -> false
        }
    }
}
