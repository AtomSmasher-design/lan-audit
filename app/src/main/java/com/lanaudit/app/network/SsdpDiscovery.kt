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
        // Prefer the root <device> block before nested <deviceList> sub-devices (e.g. WANConnectionDevice)
        // so embedded sub-device metadata never overrides the physical router's own manufacturer/modelNumber.
        val rootOnly = stripNestedDeviceLists(xml)

        fun extractTag(source: String, tag: String): String? {
            val regex = Regex(
                "<(?:[A-Za-z0-9_-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_-]+:)?$tag>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            return regex.find(source)?.groupValues?.getOrNull(1)
                ?.let(::unescapeXmlEntities)
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        fun extractRootFirst(tag: String): String? =
            extractTag(rootOnly, tag) ?: extractTag(xml, tag)

        return base.copy(
            friendlyName = extractRootFirst("friendlyName") ?: base.friendlyName,
            manufacturer = extractRootFirst("manufacturer") ?: base.manufacturer,
            modelName = extractRootFirst("modelName") ?: base.modelName,
            modelNumber = extractRootFirst("modelNumber") ?: base.modelNumber,
            deviceType = extractRootFirst("deviceType") ?: base.deviceType
        )
    }

    private fun stripNestedDeviceLists(xml: String): String {
        return xml.replace(
            Regex("<(?:[A-Za-z0-9_-]+:)?deviceList(?:\\s[^>]*)?>.*?</(?:[A-Za-z0-9_-]+:)?deviceList>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
    }

    private fun unescapeXmlEntities(raw: String): String {
        var out = raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
        out = Regex("&#x([0-9A-Fa-f]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 32..0x10FFFF }?.let { String(Character.toChars(it)) } ?: ""
        }
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 32..0x10FFFF }?.let { String(Character.toChars(it)) } ?: ""
        }
        return out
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
                // Never follow redirects that could leave the local private LAN.
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LanAudit/1.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val xml = conn.inputStream.bufferedReader().use { reader ->
                        val sb = StringBuilder(4096)
                        val buf = CharArray(4096)
                        val maxChars = 32768
                        val deadline = System.nanoTime() + 4_000_000_000L
                        while (sb.length < maxChars && System.nanoTime() < deadline) {
                            val n = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
                            if (n <= 0) break
                            sb.append(buf, 0, n)
                        }
                        sb.toString()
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

    internal fun mergeSsdp(existing: SsdpInfo?, incoming: SsdpInfo): SsdpInfo {
        if (existing == null) return incoming
        // Prefer InternetGatewayDevice / upnp:rootdevice descriptions over auxiliary sub-services (e.g. MediaServer)
        val preferIncomingLocation = !incoming.locationUrl.isNullOrBlank() &&
            isHigherPriorityDeviceType(incoming.deviceType, existing.deviceType)
        return SsdpInfo(
            friendlyName = existing.friendlyName ?: incoming.friendlyName,
            manufacturer = existing.manufacturer ?: incoming.manufacturer,
            modelName = existing.modelName ?: incoming.modelName,
            modelNumber = existing.modelNumber ?: incoming.modelNumber,
            deviceType = if (preferIncomingLocation) incoming.deviceType ?: existing.deviceType else existing.deviceType ?: incoming.deviceType,
            serverHeader = existing.serverHeader ?: incoming.serverHeader,
            locationUrl = if (preferIncomingLocation) incoming.locationUrl else existing.locationUrl ?: incoming.locationUrl
        )
    }

    private fun isHigherPriorityDeviceType(candidate: String?, current: String?): Boolean {
        fun rank(st: String?): Int = when {
            st == null -> 0
            st.contains("InternetGatewayDevice", ignoreCase = true) -> 3
            st.contains("upnp:rootdevice", ignoreCase = true) -> 2
            st.contains("Basic:", ignoreCase = true) -> 1
            else -> 0
        }
        return rank(candidate) > rank(current)
    }
}
