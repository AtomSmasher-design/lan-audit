package com.lanaudit.app.network

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.shizuku.ShizukuArpBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ArpEntry(
    val ip: String,
    val mac: String,
    val source: String
)

object ArpTableReader {

    private val ipNeighRegex = Regex(
        """^(\d{1,3}(?:\.\d{1,3}){3})\s+dev\s+\S+\s+lladdr\s+([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\s+(\S+)"""
    )

    private val procArpRegex = Regex(
        """^(\d{1,3}(?:\.\d{1,3}){3})\s+\S+\s+\S+\s+([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\s+"""
    )

    suspend fun readEntries(shizukuBridge: ShizukuArpBridge): Map<String, ArpEntry> =
        withContext(Dispatchers.IO) {
            val result = linkedMapOf<String, ArpEntry>()

            // 1. Shizuku privileged neighbor reader (works reliably on Android 10–15)
            val shizukuRaw = shizukuBridge.readNeighborTableRaw()
            if (!shizukuRaw.isNullOrBlank()) {
                for ((ip, mac) in parseCombinedNeighborOutput(shizukuRaw)) {
                    result[ip] = ArpEntry(ip, mac, "ARP/Shizuku")
                }
            }

            // 2. Fallback: direct `ip neigh show`
            runCatching {
                val proc = ProcessBuilder("ip", "neigh", "show")
                    .redirectErrorStream(true)
                    .start()
                val text = proc.inputStream.bufferedReader().use { it.readText() }
                proc.waitFor()
                for ((ip, mac) in parseIpNeighOutput(text)) {
                    result.putIfAbsent(ip, ArpEntry(ip, mac, "ARP"))
                }
            }

            // 3. Fallback: direct `/proc/net/arp` (Android <= 9 or permissive kernels)
            runCatching {
                val file = File("/proc/net/arp")
                if (file.exists() && file.canRead()) {
                    for ((ip, mac) in parseProcNetArp(file.readText())) {
                        result.putIfAbsent(ip, ArpEntry(ip, mac, "ARP"))
                    }
                }
            }

            result
        }

    fun parseCombinedNeighborOutput(raw: String): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        merged.putAll(parseIpNeighOutput(raw))
        for ((ip, mac) in parseProcNetArp(raw)) {
            merged.putIfAbsent(ip, mac)
        }
        return merged
    }

    fun parseIpNeighOutput(output: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            val match = ipNeighRegex.find(line) ?: return@forEach
            val ip = match.groupValues[1]
            val mac = OuiDatabase.normalizeMac(match.groupValues[2]) ?: return@forEach
            val state = match.groupValues[3].uppercase()
            if (state == "FAILED" || state == "INCOMPLETE") return@forEach
            if (mac == "00:00:00:00:00:00") return@forEach
            if (!RouterClientListParser.isPrivateIpv4(ip)) return@forEach
            map[ip] = mac
        }
        return map
    }

    fun parseProcNetArp(output: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            val match = procArpRegex.find(line) ?: return@forEach
            val ip = match.groupValues[1]
            val mac = OuiDatabase.normalizeMac(match.groupValues[2]) ?: return@forEach
            if (mac == "00:00:00:00:00:00") return@forEach
            if (!RouterClientListParser.isPrivateIpv4(ip)) return@forEach
            map[ip] = mac
        }
        return map
    }
}
