package com.lanaudit.app.data

data class ImportedClientRecord(
    val ip: String,
    val mac: String? = null,
    val hostname: String? = null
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

        val byIp = linkedMapOf<String, ImportedClientRecord>()
        val lines = rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        for (line in lines) {
            val ipMatch = ipv4Regex.find(line) ?: continue
            val ip = ipMatch.value
            if (!isPrivateIpv4(ip)) continue

            val macMatch = macRegex.find(line)
            val normalizedMac = macMatch?.value?.let { OuiDatabase.normalizeMac(it) }
            val hostname = extractHostname(line, ip, macMatch?.value)

            val existing = byIp[ip]
            byIp[ip] = ImportedClientRecord(
                ip = ip,
                mac = normalizedMac ?: existing?.mac,
                hostname = hostname ?: existing?.hostname
            )
        }

        // Also support multi-line router blocks where IP and MAC appear on adjacent lines
        if (byIp.values.all { it.mac == null } && lines.size >= 2) {
            var pendingIp: String? = null
            for (line in lines) {
                val ip = ipv4Regex.find(line)?.value?.takeIf { isPrivateIpv4(it) }
                val mac = macRegex.find(line)?.value?.let { OuiDatabase.normalizeMac(it) }
                if (ip != null && mac == null) {
                    pendingIp = ip
                } else if (mac != null && ip == null && pendingIp != null) {
                    val existing = byIp[pendingIp]
                    if (existing != null && existing.mac == null) {
                        byIp[pendingIp] = existing.copy(mac = mac)
                    }
                    pendingIp = null
                }
            }
        }

        return byIp.values.toList()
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
