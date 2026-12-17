package com.lanaudit.app.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.model.GatewayLatencyResult
import com.lanaudit.app.model.OnlineDiagnosticResult
import com.lanaudit.app.model.WifiLiveMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure diagnostic calculation helpers (unit-tested independently of Android framework).
 */
object SignalDiagnosticsMath {

    fun frequencyToChannel(frequencyMhz: Int?): Int? {
        if (frequencyMhz == null) return null
        return when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
            frequencyMhz in 5170..5885 -> (frequencyMhz - 5000) / 5
            frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
            else -> null
        }
    }

    fun frequencyToBandLabel(frequencyMhz: Int?): String {
        if (frequencyMhz == null) return "Unknown"
        return when {
            frequencyMhz >= 5925 -> "6 GHz"
            frequencyMhz >= 4900 -> "5 GHz"
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            else -> "${frequencyMhz} MHz"
        }
    }

    fun rssiToQualityLabel(rssiDbm: Int?): String {
        if (rssiDbm == null) return "Unavailable"
        return when {
            rssiDbm >= -50 -> "Excellent"
            rssiDbm >= -60 -> "Very Good"
            rssiDbm >= -67 -> "Good"
            rssiDbm >= -75 -> "Fair"
            rssiDbm >= -85 -> "Weak"
            else -> "Very Weak"
        }
    }

    fun rssiToScoreFraction(rssiDbm: Int?): Float {
        if (rssiDbm == null) return 0f
        return ((rssiDbm + 95).coerceIn(0, 55) / 55f)
    }

    /**
     * Computes mean absolute consecutive-sample jitter (RFC-style IPDV average) in milliseconds.
     */
    fun calculateJitterMs(samplesMs: List<Double>): Double? {
        if (samplesMs.size < 2) return null
        var sumDiffs = 0.0
        for (i in 1 until samplesMs.size) {
            sumDiffs += abs(samplesMs[i] - samplesMs[i - 1])
        }
        return (sumDiffs / (samplesMs.size - 1) * 100.0).roundToInt() / 100.0
    }

    fun summariseLatency(
        gatewayIp: String,
        sentCount: Int,
        samplesMs: List<Double>,
        methodNote: String,
        measuredAtEpochMs: Long = System.currentTimeMillis()
    ): GatewayLatencyResult {
        val received = samplesMs.size
        val loss = if (sentCount > 0) {
            (((sentCount - received).toDouble() / sentCount.toDouble()) * 1000.0).roundToInt() / 10.0
        } else {
            0.0
        }
        return GatewayLatencyResult(
            gatewayIp = gatewayIp,
            sentCount = sentCount,
            receivedCount = received,
            minMs = samplesMs.minOrNull()?.let { (it * 100.0).roundToInt() / 100.0 },
            avgMs = if (samplesMs.isNotEmpty()) ((samplesMs.average() * 100.0).roundToInt() / 100.0) else null,
            maxMs = samplesMs.maxOrNull()?.let { (it * 100.0).roundToInt() / 100.0 },
            jitterMs = calculateJitterMs(samplesMs),
            packetLossPercent = loss.coerceIn(0.0, 100.0),
            measuredAtEpochMs = measuredAtEpochMs,
            methodNote = methodNote,
            samplesMs = samplesMs
        )
    }
}

class WifiDiagnosticsProvider(
    private val context: Context,
    private val networkInfoProvider: NetworkInfoProvider
) {

    fun captureLiveMetrics(): WifiLiveMetrics {
        val net = networkInfoProvider.getCurrentNetworkInfo()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }

        val wifiInfo: WifiInfo? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeCaps?.transportInfo is WifiInfo ->
                activeCaps.transportInfo as WifiInfo
            wm != null -> @Suppress("DEPRECATION") runCatching { wm.connectionInfo }.getOrNull()
            else -> null
        }

        val rssi = runCatching { wifiInfo?.rssi }.getOrNull()?.takeIf { it in -120..-1 } ?: net.rssiDbm
        val freq = runCatching { wifiInfo?.frequency }.getOrNull()?.takeIf { it > 0 } ?: net.wifiFrequencyMhz
        val channel = SignalDiagnosticsMath.frequencyToChannel(freq)
        val band = SignalDiagnosticsMath.frequencyToBandLabel(freq)

        val rxSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { wifiInfo?.rxLinkSpeedMbps }.getOrNull()?.takeIf { it > 0 }
        } else null

        val txSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { wifiInfo?.txLinkSpeedMbps }.getOrNull()?.takeIf { it > 0 }
        } else null

        val standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wifiInfo != null) {
            mapWifiStandard(wifiInfo.wifiStandard, freq)
        } else {
            "Unavailable (Android 11+)"
        }

        // Read cached scan results ONLY if location permission is already granted (respecting Android restrictions)
        var channelWidthMhz: Int? = null
        var nearbyCount: Int? = null
        var congestionNote: String? = null

        val hasLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasLocation && wm != null && freq != null) {
            val scanResults = runCatching { @Suppress("MissingPermission") wm.scanResults }.getOrNull().orEmpty()
            if (scanResults.isNotEmpty()) {
                val matchingCurrent = scanResults.firstOrNull {
                    net.wifiBssid != null && it.BSSID.equals(net.wifiBssid, ignoreCase = true)
                }
                channelWidthMhz = matchingCurrent?.let { mapChannelWidth(it.channelWidth) }

                val sameChannel = scanResults.count { res ->
                    val resCh = SignalDiagnosticsMath.frequencyToChannel(res.frequency)
                    resCh != null && resCh == channel && !res.BSSID.equals(net.wifiBssid, ignoreCase = true)
                }
                nearbyCount = sameChannel
                congestionNote = when {
                    sameChannel == 0 -> "No other visible APs on channel ${channel ?: "?"} (low congestion)"
                    sameChannel <= 2 -> "$sameChannel other visible AP(s) sharing channel ${channel ?: "?"} (moderate)"
                    else -> "$sameChannel other visible APs sharing channel ${channel ?: "?"} (congested — consider changing channel)"
                }
            }
        } else if (!hasLocation && net.isWifiConnected) {
            congestionNote = "Location permission required by Android to inspect nearby channel congestion."
        }

        return WifiLiveMetrics(
            timestampMs = System.currentTimeMillis(),
            ssid = net.wifiSsid,
            bssid = net.wifiBssid,
            rssiDbm = rssi,
            signalQualityLabel = SignalDiagnosticsMath.rssiToQualityLabel(rssi),
            frequencyMhz = freq,
            channel = channel,
            bandLabel = band,
            channelWidthMhz = channelWidthMhz,
            linkSpeedMbps = net.linkSpeedMbps,
            rxLinkSpeedMbps = rxSpeed,
            txLinkSpeedMbps = txSpeed,
            wifiStandardLabel = standard,
            securityLabel = net.wifiSecurityLabel,
            localIp = net.localIp,
            gatewayIp = net.gatewayIp,
            subnetCidr = net.subnetCidr,
            dnsServers = net.dnsServers,
            ipv4Available = net.ipv4Available,
            ipv6Available = net.ipv6Available,
            ipv6Addresses = net.ipv6Addresses,
            isValidated = net.isValidated,
            isCaptivePortal = net.isCaptivePortal,
            privateDnsMode = net.privateDnsMode,
            privateDnsHost = net.privateDnsHost,
            vpnActive = net.vpnActive,
            transportLabel = net.transportLabel,
            nearbyNetworkCountOnChannel = nearbyCount,
            nearbyChannelCongestionNote = congestionNote,
            isConnected = net.isWifiConnected
        )
    }

    /**
     * User-initiated, rate-limited, time-limited, cancellable local-gateway latency diagnostic.
     * Restricted strictly to the currently detected private gateway IP.
     */
    suspend fun measureGatewayLatency(
        expectedGatewayIp: String,
        probeCount: Int = 8,
        onProbeSample: (index: Int, total: Int, rttMs: Double?) -> Unit = { _, _, _ -> }
    ): GatewayLatencyResult = withContext(Dispatchers.IO) {
        val currentNet = networkInfoProvider.getCurrentNetworkInfo()
        val activeGateway = currentNet.gatewayIp
        val safeCount = probeCount.coerceIn(3, 10)

        if (activeGateway == null || activeGateway != expectedGatewayIp || !RouterClientListParser.isPrivateIpv4(activeGateway)) {
            return@withContext SignalDiagnosticsMath.summariseLatency(
                gatewayIp = expectedGatewayIp,
                sentCount = 0,
                samplesMs = emptyList(),
                methodNote = "Diagnostic skipped: target does not match the active local private gateway."
            )
        }

        // Determine the best non-disruptive local probe port (TCP connect RTT) or ICMP isReachable
        val candidateTcpPort = listOf(80, 443, 53, 8080).firstOrNull { port ->
            ServiceInspector.isTcpPortOpen(activeGateway, port, timeoutMs = 400)
        }

        val samples = mutableListOf<Double>()
        var sent = 0

        for (i in 1..safeCount) {
            if (!isActive) break
            // Section 4D: Cancel immediately if network/gateway changes mid-measurement
            val liveGateway = networkInfoProvider.getCurrentNetworkInfo().gatewayIp
            if (liveGateway != activeGateway) {
                break
            }
            sent++
            val rtt = if (candidateTcpPort != null) {
                measureTcpRttMs(activeGateway, candidateTcpPort, timeoutMs = 1000)
            } else {
                measureReachableRttMs(activeGateway, timeoutMs = 1000)
            }
            if (rtt != null) samples.add(rtt)
            onProbeSample(i, safeCount, rtt)
            if (i < safeCount) delay(250L) // Rate-limited, non-disruptive pacing
        }

        val methodNote = when {
            candidateTcpPort != null ->
                "Measured via local TCP handshake RTT on gateway port $candidateTcpPort ($sent probes, 250 ms spacing). Unanswered probes do not definitively prove the gateway is offline."
            else ->
                "Measured via Java InetAddress.isReachable ($sent probes, 250 ms spacing). Some routers rate-limit or ignore ICMP/echo probes even while online."
        }

        SignalDiagnosticsMath.summariseLatency(
            gatewayIp = activeGateway,
            sentCount = sent,
            samplesMs = samples,
            methodNote = methodNote
        )
    }

    private fun measureTcpRttMs(ip: String, port: Int, timeoutMs: Int): Double? {
        return runCatching {
            val startNs = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
            }
            (System.nanoTime() - startNs) / 1_000_000.0
        }.getOrNull()
    }

    private fun measureReachableRttMs(ip: String, timeoutMs: Int): Double? {
        return runCatching {
            val addr = InetAddress.getByName(ip)
            val startNs = System.nanoTime()
            val ok = addr.isReachable(timeoutMs)
            if (ok) (System.nanoTime() - startNs) / 1_000_000.0 else null
        }.getOrNull()
    }

    private fun mapWifiStandard(standard: Int, freqMhz: Int?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "Unknown"
        return when (standard) {
            ScanResult.WIFI_STANDARD_LEGACY -> "Legacy (802.11a/b/g)"
            ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4 (802.11n)"
            ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5 (802.11ac)"
            ScanResult.WIFI_STANDARD_11AX -> if ((freqMhz ?: 0) >= 5925) "Wi-Fi 6E (802.11ax 6 GHz)" else "Wi-Fi 6 (802.11ax)"
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && standard == ScanResult.WIFI_STANDARD_11BE) {
                    "Wi-Fi 7 (802.11be)"
                } else {
                    "Unknown"
                }
            }
        }
    }

    private fun mapChannelWidth(width: Int): Int? = when (width) {
        ScanResult.CHANNEL_WIDTH_20MHZ -> 20
        ScanResult.CHANNEL_WIDTH_40MHZ -> 40
        ScanResult.CHANNEL_WIDTH_80MHZ -> 80
        ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
        else -> null
    }
}

/**
 * Strictly opt-in, user-initiated external connectivity checks.
 * Never called automatically; core LAN Audit features never depend on this object.
 */
object OptionalOnlineDiagnostics {

    /**
     * Master privacy guard (Section 3): blocks ALL external diagnostics whenever the master kill-switch
     * is active, optional online diagnostics are disabled, or the device has silently fallen back to
     * metered mobile data while expecting Wi-Fi.
     */
    fun verifyExternalCheckAllowed(
        masterBlockAllExternalChecks: Boolean,
        onlineDiagnosticsEnabled: Boolean,
        requireUnmeteredWifi: Boolean = false,
        isWifiConnected: Boolean = true
    ): String? {
        if (masterBlockAllExternalChecks) {
            return "Blocked by Master External Diagnostics Kill-Switch in Privacy Centre."
        }
        if (!onlineDiagnosticsEnabled) {
            return "Optional external diagnostics are turned off by default. Enable them explicitly in Privacy Centre first."
        }
        if (requireUnmeteredWifi && !isWifiConnected) {
            return "Skipped to avoid silently falling back to metered mobile data. Connect to Wi-Fi and retry."
        }
        return null
    }

    suspend fun checkPublicIp(
        masterBlockAllExternalChecks: Boolean = false,
        onlineDiagnosticsEnabled: Boolean = true
    ): OnlineDiagnosticResult = withContext(Dispatchers.IO) {
        val service = "api.ipify.org (HTTPS)"
        val now = System.currentTimeMillis()
        verifyExternalCheckAllowed(masterBlockAllExternalChecks, onlineDiagnosticsEnabled)?.let { reason ->
            return@withContext OnlineDiagnosticResult(
                checkName = "Public IP Address Check",
                serviceContacted = service,
                success = false,
                summary = reason,
                caveats = "No external network request was sent.",
                timestampEpochMs = now
            )
        }
        runCatching {
            val conn = (URL("https://api.ipify.org?format=text").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LanAudit/4.0")
            }
            try {
                val code = conn.responseCode
                val body = conn.inputStream.bufferedReader().use { it.readText().trim() }
                if (code in 200..299 && body.isNotBlank()) {
                    OnlineDiagnosticResult(
                        checkName = "Public IP Address Check",
                        serviceContacted = service,
                        success = true,
                        summary = "Observed public IP: $body",
                        caveats = "Shows the egress IP seen by $service (this reflects a router-level or device-level VPN if active). Does not identify your exact ISP account or prove absence of leaks.",
                        timestampEpochMs = now
                    )
                } else {
                    OnlineDiagnosticResult(
                        checkName = "Public IP Address Check",
                        serviceContacted = service,
                        success = false,
                        summary = "Endpoint responded with HTTP $code.",
                        caveats = "Could not determine public IP.",
                        timestampEpochMs = now
                    )
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            OnlineDiagnosticResult(
                checkName = "Public IP Address Check",
                serviceContacted = service,
                success = false,
                summary = "Unable to reach $service (${err.javaClass.simpleName}).",
                caveats = "Network may be offline, behind a strict firewall, or blocking outbound HTTPS.",
                timestampEpochMs = now
            )
        }
    }

    suspend fun checkInternetConnectivity(
        masterBlockAllExternalChecks: Boolean = false,
        onlineDiagnosticsEnabled: Boolean = true
    ): OnlineDiagnosticResult = withContext(Dispatchers.IO) {
        val service = "connectivitycheck.gstatic.com/generate_204 (HTTPS)"
        val now = System.currentTimeMillis()
        verifyExternalCheckAllowed(masterBlockAllExternalChecks, onlineDiagnosticsEnabled)?.let { reason ->
            return@withContext OnlineDiagnosticResult(
                checkName = "Internet Connectivity Check",
                serviceContacted = service,
                success = false,
                summary = reason,
                caveats = "No external network request was sent.",
                timestampEpochMs = now
            )
        }
        runCatching {
            val start = System.currentTimeMillis()
            val conn = (URL("https://connectivitycheck.gstatic.com/generate_204").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            try {
                val code = conn.responseCode
                val elapsed = System.currentTimeMillis() - start
                val ok = code == 204
                OnlineDiagnosticResult(
                    checkName = "Internet Connectivity Check",
                    serviceContacted = service,
                    success = ok,
                    summary = if (ok) {
                        "Internet reachable (HTTP 204 in ${elapsed} ms)."
                    } else {
                        "Unexpected response HTTP $code in ${elapsed} ms (possible captive portal or proxy)."
                    },
                    caveats = "Confirms outbound HTTPS reachability only; does not measure broadband download speed.",
                    timestampEpochMs = now
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            OnlineDiagnosticResult(
                checkName = "Internet Connectivity Check",
                serviceContacted = service,
                success = false,
                summary = "Outbound check failed (${err.javaClass.simpleName}).",
                caveats = "Local LAN auditing continues to work fully offline.",
                timestampEpochMs = now
            )
        }
    }

    suspend fun checkDnsResolution(
        currentPrivateDnsMode: String,
        masterBlockAllExternalChecks: Boolean = false,
        onlineDiagnosticsEnabled: Boolean = true
    ): OnlineDiagnosticResult = withContext(Dispatchers.IO) {
        val service = "System / Configured DNS resolver (resolving example.com)"
        val now = System.currentTimeMillis()
        verifyExternalCheckAllowed(masterBlockAllExternalChecks, onlineDiagnosticsEnabled)?.let { reason ->
            return@withContext OnlineDiagnosticResult(
                checkName = "DNS Resolution Diagnostic",
                serviceContacted = service,
                success = false,
                summary = reason,
                caveats = "No external DNS query was sent.",
                timestampEpochMs = now
            )
        }
        runCatching {
            val start = System.currentTimeMillis()
            val addresses = InetAddress.getAllByName("example.com")
            val elapsed = System.currentTimeMillis() - start
            val resolvedList = addresses.mapNotNull { it.hostAddress }.distinct().joinToString(", ")
            OnlineDiagnosticResult(
                checkName = "DNS Resolution Diagnostic",
                serviceContacted = service,
                success = addresses.isNotEmpty(),
                summary = "Resolved example.com -> $resolvedList in ${elapsed} ms (Android Private DNS: $currentPrivateDnsMode).",
                caveats = "Confirms working DNS resolution via the device's active resolver. Cannot definitively prove or disprove a router-side DNS leak.",
                timestampEpochMs = now
            )
        }.getOrElse { err ->
            OnlineDiagnosticResult(
                checkName = "DNS Resolution Diagnostic",
                serviceContacted = service,
                success = false,
                summary = "DNS resolution failed (${err.javaClass.simpleName}).",
                caveats = "Verify your DNS servers or Private DNS hostname in Android settings.",
                timestampEpochMs = now
            )
        }
    }

    /**
     * Optional, explicitly authorised bounded download throughput measurement (~2 MB transfer).
     * Never runs automatically; blocks cellular fallback unless explicitly permitted.
     */
    suspend fun measureOptionalDownloadSpeed(
        masterBlockAllExternalChecks: Boolean,
        onlineDiagnosticsEnabled: Boolean,
        isWifiConnected: Boolean,
        allowMeteredCellular: Boolean = false
    ): Result<Double> = withContext(Dispatchers.IO) {
        val blockReason = verifyExternalCheckAllowed(
            masterBlockAllExternalChecks = masterBlockAllExternalChecks,
            onlineDiagnosticsEnabled = onlineDiagnosticsEnabled,
            requireUnmeteredWifi = !allowMeteredCellular,
            isWifiConnected = isWifiConnected
        )
        if (blockReason != null) {
            return@withContext Result.failure(IllegalStateException(blockReason))
        }
        runCatching {
            val transferBytes = 2_000_000
            val conn = (URL("https://speed.cloudflare.com/__down?bytes=$transferBytes").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 15000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LanAudit/4.0")
            }
            try {
                require(conn.responseCode in 200..299) { "Endpoint returned HTTP ${conn.responseCode}" }
                val startNs = System.nanoTime()
                val buf = ByteArray(16 * 1024)
                var totalRead = 0L
                conn.inputStream.use { inp ->
                    while (isActive) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        totalRead += n
                        if (totalRead > 4_000_000L) break // strict safety cap
                    }
                }
                val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                require(totalRead >= 64_000L) { "Insufficient bytes transferred ($totalRead bytes)." }
                val mbps = (totalRead * 8.0) / (elapsedSec * 1_000_000.0)
                (mbps * 100.0).roundToInt() / 100.0
            } finally {
                conn.disconnect()
            }
        }
    }
}
