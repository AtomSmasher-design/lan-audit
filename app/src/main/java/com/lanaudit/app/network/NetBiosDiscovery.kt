package com.lanaudit.app.network

import com.lanaudit.app.data.RouterClientListParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Standard RFC 1002 NetBIOS Node Status (NBSTAT, UDP/137) lookup for local LAN hosts.
 * Resolves Windows, Samba/NAS, and printer workstation names when mDNS/rDNS are absent.
 */
object NetBiosDiscovery {

    private const val NETBIOS_PORT = 137

    // Standard NBSTAT wildcard query (*)
    private val nbstatQuery = byteArrayOf(
        0xA2.toByte(), 0x48, // Transaction ID
        0x00, 0x00,          // Flags: standard query
        0x00, 0x01,          // Questions: 1
        0x00, 0x00,          // Answer RRs
        0x00, 0x00,          // Authority RRs
        0x00, 0x00,          // Additional RRs
        0x20,                // Name length: 32
        0x43, 0x4B,          // Encoded '*' followed by 15 null bytes ('A' = 0x41)
        0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
        0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
        0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
        0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
        0x00,                // Terminator
        0x00, 0x21,          // Type: NBSTAT (33)
        0x00, 0x01           // Class: IN (1)
    )

    suspend fun queryName(ip: String, timeoutMs: Int = 350): String? = withContext(Dispatchers.IO) {
        if (!RouterClientListParser.isPrivateIpv4(ip)) return@withContext null
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val target = InetAddress.getByName(ip)
                val packet = DatagramPacket(nbstatQuery, nbstatQuery.size, target, NETBIOS_PORT)
                socket.send(packet)

                val responseBuf = ByteArray(1024)
                val response = DatagramPacket(responseBuf, responseBuf.size)
                socket.receive(response)
                parseNbstatResponse(response.data, response.length)
            }
        }.getOrNull()
    }

    fun parseNbstatResponse(data: ByteArray, length: Int): String? {
        // Header (12) + Question/Answer prefix up to NUMBER_OF_NAMES byte at offset 56
        if (length < 57) return null
        val nameCount = data[56].toInt() and 0xFF
        var offset = 57
        var fallbackName: String? = null

        for (i in 0 until nameCount) {
            if (offset + 18 > length) break
            val rawName = String(data, offset, 15, Charsets.US_ASCII).trim()
            val suffix = data[offset + 15].toInt() and 0xFF
            val flags = ((data[offset + 16].toInt() and 0xFF) shl 8) or (data[offset + 17].toInt() and 0xFF)
            val isGroup = (flags and 0x8000) != 0

            val clean = rawName.filter { it.code in 32..126 }.trim()
            if (clean.isNotEmpty() && !clean.startsWith("__MSBROWSE__")) {
                // Prefer unique workstation name (suffix 0x00, non-group)
                if (!isGroup && suffix == 0x00) {
                    return clean
                }
                if (fallbackName == null && !isGroup) {
                    fallbackName = clean
                }
            }
            offset += 18
        }
        return fallbackName
    }
}
