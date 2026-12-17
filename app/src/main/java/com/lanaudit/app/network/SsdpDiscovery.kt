package com.lanaudit.app.network

import android.content.Context
import android.net.wifi.WifiManager
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.model.SsdpInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

object SsdpDiscovery {

    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900

    private val mSearchPayload = (
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: ssdp:all\r\n" +
            "\r\n"
        ).toByteArray(Charsets.UTF_8)

    suspend fun discover(context: Context, listenDurationMs: Long = 2400L): Map<String, SsdpInfo> =
        withContext(Dispatchers.IO) {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("LanAuditSsdpLock")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }.getOrNull()

            val rawByIp = linkedMapOf<String, SsdpInfo>()

            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 450

                    val group = InetAddress.getByName(SSDP_ADDRESS)
                    repeat(2) {
                        val sendPacket = DatagramPacket(
                            mSearchPayload,
                            mSearchPayload.size,
                            group,
                            SSDP_PORT
                        )
                        runCatching { socket.send(sendPacket) }
                    }

                    val deadline = System.currentTimeMillis() + listenDurationMs
                    val buffer = ByteArray(4096)

                    while (System.currentTimeMillis() < deadline) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                            val ip = packet.address.hostAddress ?: continue
                            if (!RouterClientListParser.isPrivateIpv4(ip)) continue
                            val responseText = String(packet.data, 0, packet.length, Charsets.UTF_8)
                            val parsed = parseSsdpResponse(responseText)
                            val existing = rawByIp[ip]
                            rawByIp[ip] = mergeSsdp(existing, parsed)
                        } catch (_: SocketTimeoutException) {
                            // Continue until deadline
                        } catch (_: Throwable) {
                            break
                        }
                    }
                }
            } finally {
                runCatching {
                    if (multicastLock?.isHeld == true) multicastLock.release()
                }
            }

            // Enrich with local UPnP device XML descriptions (strictly private LAN hosts only)
            coroutineScope {
                rawByIp.entries.map { (ip, info) ->
                    async(Dispatchers.IO) {
                        val location = info.locationUrl
                        val enriched = if (!location.isNullOrBlank()) {
                            fetchAndMergeUpnpXml(location, info)
                        } else {
                            info
                        }
                        ip to enriched
                    }
                }.awaitAll().toMap()
            }
        }

    fun parseSsdpResponse(raw: String): SsdpInfo {
        val headers = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                if (value.isNotEmpty()) {
                    headers[key] = value
                }
            }
        }
        return SsdpInfo(
            serverHeader = headers["server"],
            locationUrl = headers["location"],
            deviceType = headers["st"]
        )
    }

    fun parseUpnpDeviceXml(xml: String, base: SsdpInfo = SsdpInfo()): SsdpInfo {
        fun extractTag(tag: String): String? {
            val regex = Regex(
                "<(?:[A-Za-z0-9_-]+:)?$tag[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?$tag>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            return regex.find(xml)?.groupValues?.getOrNull(1)
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        return base.copy(
            friendlyName = extractTag("friendlyName") ?: base.friendlyName,
            manufacturer = extractTag("manufacturer") ?: base.manufacturer,
            modelName = extractTag("modelName") ?: base.modelName,
            modelNumber = extractTag("modelNumber") ?: base.modelNumber,
            deviceType = extractTag("deviceType") ?: base.deviceType
        )
    }

    private fun fetchAndMergeUpnpXml(locationUrl: String, base: SsdpInfo): SsdpInfo {
        return runCatching {
            val url = URL(locationUrl)
            val protocol = url.protocol.lowercase()
            if (protocol != "http" && protocol != "https") return base
            val host = url.host
            if (!RouterClientListParser.isPrivateIpv4(host)) return base

            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1200
                readTimeout = 1500
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LanAudit/1.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val xml = conn.inputStream.bufferedReader().use { reader ->
                        val buf = CharArray(16384)
                        val count = reader.read(buf)
                        if (count > 0) String(buf, 0, count) else ""
                    }
                    if (xml.isNotBlank()) {
                        parseUpnpDeviceXml(xml, base)
                    } else {
                        base
                    }
                } else {
                    base
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(base)
    }

    private fun mergeSsdp(existing: SsdpInfo?, incoming: SsdpInfo): SsdpInfo {
        if (existing == null) return incoming
        return SsdpInfo(
            friendlyName = existing.friendlyName ?: incoming.friendlyName,
            manufacturer = existing.manufacturer ?: incoming.manufacturer,
            modelName = existing.modelName ?: incoming.modelName,
            modelNumber = existing.modelNumber ?: incoming.modelNumber,
            deviceType = existing.deviceType ?: incoming.deviceType,
            serverHeader = existing.serverHeader ?: incoming.serverHeader,
            locationUrl = existing.locationUrl ?: incoming.locationUrl
        )
    }
}
