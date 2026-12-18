package com.lanaudit.app.network

import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.model.PortFinding
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.RtspProbeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Strictly read-only local LAN service reachability & passive header inspector.
 * Never attempts authentication, never sends credentials, enforces private LAN IPs only,
 * and NEVER globally disables TLS certificate validation (DEFECT 006 fix).
 */
object ServiceInspector {

    val STANDARD_PORTS = listOf(21, 22, 23, 53, 80, 443, 554, 8000, 8080, 8443, 8554)

    val DEEP_SCAN_PORTS = listOf(
        21, 22, 23, 53, 80, 139, 443, 445, 554, 1900,
        3389, 5000, 5001, 7000, 8000, 8008, 8080, 8443, 8554, 8888, 9000, 37777
    )

    val HTTP_PORTS = setOf(80, 5000, 8000, 8008, 8080, 8888, 9000)
    val HTTPS_PORTS = setOf(443, 5001, 8443)
    val RTSP_PORTS = setOf(554, 8554)

    private val serviceNames = mapOf(
        21 to "FTP",
        22 to "SSH",
        23 to "Telnet",
        53 to "DNS",
        80 to "HTTP",
        139 to "NetBIOS",
        443 to "HTTPS",
        445 to "SMB",
        554 to "RTSP",
        1900 to "UPnP",
        3389 to "RDP",
        5000 to "UPnP/Web",
        5001 to "HTTPS-Alt",
        7000 to "AirPlay",
        8000 to "HTTP-Alt",
        8008 to "HTTP/Cast",
        8080 to "HTTP-Alt",
        8443 to "HTTPS-Alt",
        8554 to "RTSP-Alt",
        8888 to "HTTP-Alt",
        9000 to "Web-Admin",
        37777 to "Camera-Media"
    )

    private val titleRegex = Regex(
        "<title[^>]*>(.*?)</title>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val systemDefaultTrustManager: X509TrustManager? by lazy {
        runCatching {
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        }.getOrNull()
    }

    /** A device that trickles its reply for ever must not hold up the whole audit. */
    private const val MAX_REPLY_NANOS = 3_000_000_000L

    fun serviceNameForPort(port: Int): String = serviceNames[port] ?: "TCP/$port"

    suspend fun scanPorts(
        ip: String,
        ports: List<Int>,
        timeoutMs: Int = 260,
        fetchBanners: Boolean = false
    ): List<PortFinding> = withContext(Dispatchers.IO) {
        if (!RouterClientListParser.isPrivateIpv4(ip)) return@withContext emptyList()
        val semaphore = Semaphore(12)

        val openPorts = coroutineScope {
            ports.map { port ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (isTcpPortOpen(ip, port, timeoutMs)) port else null
                    }
                }
            }.awaitAll().filterNotNull().sorted()
        }

        openPorts.map { port ->
            val encrypted = port in HTTPS_PORTS || port == 22
            if (!fetchBanners) {
                PortFinding(
                    port = port,
                    serviceName = serviceNameForPort(port),
                    isEncrypted = encrypted
                )
            } else {
                inspectOpenPort(ip, port)
            }
        }
    }

    fun isTcpPortOpen(ip: String, port: Int, timeoutMs: Int = 260): Boolean {
        if (!RouterClientListParser.isPrivateIpv4(ip)) return false
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    suspend fun inspectOpenPort(ip: String, port: Int): PortFinding = withContext(Dispatchers.IO) {
        val serviceName = serviceNameForPort(port)
        if (!RouterClientListParser.isPrivateIpv4(ip)) {
            return@withContext PortFinding(port, serviceName)
        }
        return@withContext when {
            port in HTTP_PORTS -> readHttpFingerprint(ip, port, useTls = false)
            port in HTTPS_PORTS -> readHttpFingerprint(ip, port, useTls = true)
            port == 22 -> PortFinding(
                port = port,
                serviceName = serviceName,
                banner = readLineBanner(ip, port),
                isEncrypted = true
            )
            port in RTSP_PORTS -> {
                val rtsp = probeRtspReachability(ip, port)
                PortFinding(
                    port = port,
                    serviceName = serviceName,
                    banner = rtsp.serverHeader ?: rtsp.summary,
                    isEncrypted = false
                )
            }
            else -> PortFinding(port = port, serviceName = serviceName, isEncrypted = false)
        }
    }

    private fun readLineBanner(ip: String, port: Int): String? {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 500)
                socket.soTimeout = 500
                val input = socket.getInputStream()
                val line = StringBuilder()
                val deadline = System.nanoTime() + MAX_REPLY_NANOS
                while (line.length < 240 && System.nanoTime() < deadline) {
                    val next = input.read()
                    if (next < 0 || next == '\n'.code) break
                    line.append(next.toChar())
                }
                line.toString().trim().take(120).takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    /**
     * Reads passive HTTP Server header and <title> from a private local LAN host.
     * For HTTPS ports, uses standard Android TLS certificate verification first.
     * If a local router/device presents a self-signed or unverified certificate, marks
     * tlsVerified = false explicitly and never sends authentication data.
     */
    private fun readHttpFingerprint(ip: String, port: Int, useTls: Boolean): PortFinding {
        val serviceName = serviceNameForPort(port)
        if (!useTls) {
            return readHttpOverPlainSocket(ip, port, serviceName)
        }

        // First attempt strictly with Android's default verified TLS TrustManager
        val verifiedResult = runCatching {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val raw = Socket()
            raw.connect(InetSocketAddress(ip, port), 800)
            val ssl = factory.createSocket(raw, ip, port, true) as SSLSocket
            ssl.soTimeout = 1000
            ssl.use { s ->
                s.startHandshake()
                val (server, title, brand) = sendReadOnlyGet(s, ip)
                PortFinding(
                    port = port,
                    serviceName = serviceName,
                    banner = server,
                    pageBrand = brand,
                    httpTitle = title,
                    isEncrypted = true,
                    tlsVerified = true,
                    tlsCertificateNote = "Verified by Android system CA trust store"
                )
            }
        }
        if (verifiedResult.isSuccess) {
            return verifiedResult.getOrThrow()
        }

        // Standard TLS verification rejected the certificate (typical for home routers with self-signed certs).
        // Report explicitly as unverified without trusting globally or sending any sensitive headers.
        val failure = verifiedResult.exceptionOrNull()
        val certNote = if (failure is SSLHandshakeException) {
            "Unverified / self-signed local TLS certificate (not trusted by system CAs; no credentials sent)"
        } else {
            "TLS port open; certificate not verified (${failure?.javaClass?.simpleName ?: "handshake error"})"
        }
        return PortFinding(
            port = port,
            serviceName = serviceName,
            isEncrypted = true,
            tlsVerified = false,
            tlsCertificateNote = certNote
        )
    }

    private fun readHttpOverPlainSocket(ip: String, port: Int, serviceName: String): PortFinding {
        var serverHeader: String? = null
        var title: String? = null
        var pageBrand: String? = null
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), 700)
                s.soTimeout = 900
                val pair = sendReadOnlyGet(s, ip)
                serverHeader = pair.first
                title = pair.second
                pageBrand = pair.third
            }
        }
        return PortFinding(
            port = port,
            serviceName = serviceName,
            banner = serverHeader,
            pageBrand = pageBrand,
            httpTitle = title,
            isEncrypted = false
        )
    }

    private fun sendReadOnlyGet(socket: Socket, ip: String): Triple<String?, String?, String?> {
        var serverHeader: String? = null
        var title: String? = null
        var pageBrand: String? = null
        val request = "GET / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: LanAudit/2.0\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
        socket.getOutputStream().flush()

        val bytes = ByteArray(8192)
        val input = socket.getInputStream()
        var totalRead = 0
        val deadline = System.nanoTime() + MAX_REPLY_NANOS
        while (totalRead < bytes.size && System.nanoTime() < deadline) {
            val n = runCatching { input.read(bytes, totalRead, bytes.size - totalRead) }.getOrDefault(-1)
            if (n <= 0) break
            totalRead += n
        }

        if (totalRead > 0) {
            val response = String(bytes, 0, totalRead, Charsets.UTF_8)
            val headerEnd = response.indexOf("\r\n\r\n").takeIf { it >= 0 } ?: response.length
            val headerBlock = response.substring(0, headerEnd)
            headerBlock.lineSequence().forEach { line ->
                if (line.startsWith("server:", ignoreCase = true)) {
                    serverHeader = line.substringAfter(':').trim().take(100)
                }
            }
            val body = if (headerEnd < response.length) response.substring(headerEnd) else ""
            pageBrand = com.lanaudit.app.model.InventoryNames.pageLabel(body)
            title = titleRegex.find(body)?.groupValues?.getOrNull(1)
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.take(100)
                ?.takeIf { it.isNotEmpty() }
        }
        return Triple(serverHeader, title, pageBrand)
    }

    suspend fun probeRtspReachability(ip: String, port: Int = 554): RtspProbeResult =
        withContext(Dispatchers.IO) {
            if (!RouterClientListParser.isPrivateIpv4(ip)) {
                return@withContext RtspProbeResult(
                    port = port,
                    status = RtspCheckStatus.UNREACHABLE,
                    summary = "Only local private LAN addresses can be checked."
                )
            }

            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(ip, port), 1000)
                    socket.soTimeout = 1200

                    val optionsReq = "OPTIONS rtsp://$ip:$port/ RTSP/1.0\r\n" +
                        "CSeq: 1\r\n" +
                        "User-Agent: LanAudit/2.0\r\n\r\n"
                    val out = socket.getOutputStream()
                    val inp = socket.getInputStream()

                    out.write(optionsReq.toByteArray(Charsets.US_ASCII))
                    out.flush()

                    val optionsResp = readRtspResponse(inp)
                    if (optionsResp.isBlank()) {
                        return@withContext RtspProbeResult(
                            port = port,
                            status = RtspCheckStatus.RESPONDED_OTHER,
                            summary = "TCP port $port is open, but no RTSP response banner was returned."
                        )
                    }

                    val optionsCode = extractRtspStatusCode(optionsResp)
                    val serverHeader = extractHeader(optionsResp, "Server")
                    val methods = extractHeader(optionsResp, "Public")
                        ?.split(",")
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()

                    if (optionsCode == 401) {
                        return@withContext RtspProbeResult(
                            port = port,
                            status = RtspCheckStatus.AUTH_REQUIRED,
                            serverHeader = serverHeader,
                            methods = methods,
                            summary = "RTSP active on port $port — authentication required (401)."
                        )
                    }

                    val describeReq = "DESCRIBE rtsp://$ip:$port/ RTSP/1.0\r\n" +
                        "CSeq: 2\r\n" +
                        "Accept: application/sdp\r\n" +
                        "User-Agent: LanAudit/2.0\r\n\r\n"
                    out.write(describeReq.toByteArray(Charsets.US_ASCII))
                    out.flush()

                    val describeResp = readRtspResponse(inp)
                    val describeCode = extractRtspStatusCode(describeResp)
                    val effectiveServer = serverHeader ?: extractHeader(describeResp, "Server")

                    when (describeCode) {
                        401 -> RtspProbeResult(
                            port = port,
                            status = RtspCheckStatus.AUTH_REQUIRED,
                            serverHeader = effectiveServer,
                            methods = methods,
                            summary = "RTSP active on port $port — authentication required (401)."
                        )
                        200 -> RtspProbeResult(
                            port = port,
                            status = RtspCheckStatus.OPEN_NO_AUTH,
                            serverHeader = effectiveServer,
                            methods = methods,
                            summary = "RTSP responded 200 OK without authentication on root path — review stream protection."
                        )
                        else -> RtspProbeResult(
                            port = port,
                            status = RtspCheckStatus.RESPONDED_OTHER,
                            serverHeader = effectiveServer,
                            methods = methods,
                            summary = buildString {
                                append("RTSP service responded on port $port")
                                if (optionsCode != null) append(" (OPTIONS $optionsCode")
                                if (describeCode != null) append(", DESCRIBE $describeCode")
                                if (optionsCode != null) append(")")
                                append(".")
                            }
                        )
                    }
                }
            }.getOrElse {
                RtspProbeResult(
                    port = port,
                    status = RtspCheckStatus.UNREACHABLE,
                    summary = "Port $port did not respond to RTSP check."
                )
            }
        }

    suspend fun probeOnvifPresence(ip: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        if (!RouterClientListParser.isPrivateIpv4(ip)) return@withContext false
        if (port !in HTTP_PORTS) return@withContext false

        val soapBody = """
            <?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
              <s:Body xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                <tds:GetSystemDateAndTime/>
              </s:Body>
            </s:Envelope>
        """.trimIndent()

        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 650)
                socket.soTimeout = 900
                val payloadBytes = soapBody.toByteArray(Charsets.UTF_8)
                val req = "POST /onvif/device_service HTTP/1.1\r\n" +
                    "Host: $ip:$port\r\n" +
                    "Content-Type: application/soap+xml; charset=utf-8\r\n" +
                    "Content-Length: ${payloadBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().write(payloadBytes)
                socket.getOutputStream().flush()

                val buf = ByteArray(2048)
                val n = socket.getInputStream().read(buf)
                if (n <= 0) return@use false
                val text = String(buf, 0, n, Charsets.UTF_8).lowercase()
                text.contains("onvif") || text.contains("getsystemdateandtimeresponse")
            }
        }.getOrDefault(false)
    }

    private fun readRtspResponse(input: java.io.InputStream): String {
        val buf = ByteArray(4096)
        val n = runCatching { input.read(buf) }.getOrDefault(-1)
        return if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
    }

    private fun extractRtspStatusCode(response: String): Int? {
        val firstLine = response.lineSequence().firstOrNull()?.trim() ?: return null
        val match = Regex("""^RTSP/\d\.\d\s+(\d{3})""").find(firstLine) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun extractHeader(response: String, name: String): String? {
        return response.lineSequence()
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.take(120)
            ?.takeIf { it.isNotEmpty() }
    }
}
