package com.lanaudit.app.network

import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.location.LocationManagerCompat
import com.lanaudit.app.model.NetworkContextInfo
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface

class NetworkInfoProvider(private val context: Context) {

    fun getCurrentNetworkInfo(): NetworkContextInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

        val activeNetwork = cm.activeNetwork
        val capabilities = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isEthernet = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val isCellular = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isVpn = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val isValidated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val isCaptivePortal = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

        val transportLabel = buildList {
            if (isWifi) add("Wi-Fi")
            if (isEthernet) add("Ethernet")
            if (isCellular) add("Mobile Data")
            if (isVpn) add("Device VPN")
        }.joinToString(" + ").ifBlank { "None" }

        val linkProperties = activeNetwork?.let { cm.getLinkProperties(it) }

        var localIp: String? = null
        var prefixLength = 24
        var gatewayIp: String? = null
        var ipv4Available = false
        val ipv6Addresses = mutableListOf<String>()
        var dnsServers = emptyList<String>()
        var privateDnsMode = "Unknown"
        var privateDnsHost: String? = null

        if (linkProperties != null) {
            val ipv4Link = linkProperties.linkAddresses.firstOrNull {
                it.address is Inet4Address && !it.address.isLoopbackAddress
            }
            if (ipv4Link != null) {
                localIp = ipv4Link.address.hostAddress
                prefixLength = ipv4Link.prefixLength.coerceIn(16, 30)
                ipv4Available = true
            }
            linkProperties.linkAddresses
                .filter { it.address is Inet6Address && !it.address.isLoopbackAddress }
                .mapNotNull { it.address.hostAddress?.substringBefore('%') }
                .forEach { ipv6Addresses.add(it) }

            val defaultRoute = linkProperties.routes.firstOrNull { route ->
                route.isDefaultRoute && route.gateway is Inet4Address
            }
            gatewayIp = defaultRoute?.gateway?.hostAddress

            dnsServers = linkProperties.dnsServers
                .mapNotNull { it.hostAddress?.substringBefore('%') }
                .distinct()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                privateDnsHost = linkProperties.privateDnsServerName?.takeIf { it.isNotBlank() }
                privateDnsMode = when {
                    !privateDnsHost.isNullOrBlank() && !linkProperties.isPrivateDnsActive -> "Configured but inactive"
                    !privateDnsHost.isNullOrBlank() -> "Strict (Private DNS Hostname)"
                    linkProperties.isPrivateDnsActive -> "Active (Opportunistic / Automatic)"
                    else -> "Off / Standard DNS"
                }
            }
        }

        // If device VPN is active, ALWAYS prefer the underlying Wi-Fi/Ethernet network for LAN IP,
        // prefix length, and gateway IP so local subnet discovery and IPAM scan the real LAN (not tun0 /32!).
        if (isVpn) {
            @Suppress("DEPRECATION")
            val lanNet = cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
            }
            val lanLp = lanNet?.let { cm.getLinkProperties(it) }
            if (lanLp != null) {
                val v4 = lanLp.linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
                if (v4 != null) {
                    localIp = v4.address.hostAddress
                    prefixLength = v4.prefixLength.coerceIn(16, 30)
                    ipv4Available = true
                }
                val lanGw = lanLp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                    ?.gateway?.hostAddress
                if (lanGw != null) {
                    gatewayIp = lanGw
                }
            }
        }

        // Fallback via WifiManager DHCP info if gateway or IP missing
        if (wm != null && (localIp == null || gatewayIp == null)) {
            @Suppress("DEPRECATION")
            val dhcp = runCatching { wm.dhcpInfo }.getOrNull()
            if (dhcp != null) {
                if (localIp == null && dhcp.ipAddress != 0) {
                    localIp = intToIpv4(dhcp.ipAddress)
                    ipv4Available = true
                }
                if (gatewayIp == null && dhcp.gateway != 0) {
                    gatewayIp = intToIpv4(dhcp.gateway)
                }
                if (dnsServers.isEmpty()) {
                    val dhcpDns = listOf(dhcp.dns1, dhcp.dns2)
                        .filter { it != 0 }
                        .map { intToIpv4(it) }
                    if (dhcpDns.isNotEmpty()) dnsServers = dhcpDns
                }
            }
        }

        // Fallback via NetworkInterface enumeration (for Wi-Fi/Ethernet only, avoiding cellular CG-NAT)
        if (localIp == null && !isCellular) {
            localIp = findLocalIpv4Fallback()
            if (localIp != null) ipv4Available = true
        }

        val wifiInfo: WifiInfo? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && capabilities?.transportInfo is WifiInfo ->
                capabilities.transportInfo as WifiInfo
            wm != null -> @Suppress("DEPRECATION") runCatching { wm.connectionInfo }.getOrNull()
            else -> null
        }

        val permission = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION")
        val fallbackInfo = if (permission && (isWifi || isVpn)) runCatching { wm?.connectionInfo }.getOrNull() else null
        // Android 12+ strips SSID/BSSID from plain capabilities reads; WifiNameMonitor supplies them via FLAG_INCLUDE_LOCATION_INFO.
        val monitored = if (permission) {
            val handle = when {
                isWifi && !isVpn -> activeNetwork?.networkHandle
                else -> @Suppress("DEPRECATION") cm.allNetworks.firstOrNull { net ->
                    cm.getNetworkCapabilities(net)?.let {
                        it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    } == true
                }?.networkHandle
            }
            if (isWifi || isVpn) WifiNameMonitor.current(handle) else null
        } else null
        val rawSsid = if (permission) listOf(wifiInfo, fallbackInfo).firstNotNullOfOrNull { info ->
            runCatching { info?.ssid }.getOrNull()?.takeIf { it.isNotBlank() && !it.equals("<unknown ssid>", true) && it != "\"\"" }
        } else null
        val cleanSsid = rawSsid
            ?.removePrefix("\"")
            ?.removeSuffix("\"")
            ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            ?: monitored?.ssid

        val rawBssid = if (permission) listOf(wifiInfo, fallbackInfo).firstNotNullOfOrNull { info ->
            runCatching { info?.bssid }.getOrNull()?.takeUnless { it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
        } else null
        val cleanBssid = rawBssid
            ?.uppercase()
            ?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" && it != "00:00:00:00:00:00" }
            ?: monitored?.bssid

        val securityLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wifiInfo != null) {
            mapWifiSecurityType(wifiInfo.currentSecurityType)
        } else {
            null
        }

        val freq = runCatching { wifiInfo?.frequency }.getOrNull()?.takeIf { it > 0 }
        val speed = runCatching { wifiInfo?.linkSpeed }.getOrNull()?.takeIf { it > 0 }
        val rssi = runCatching { wifiInfo?.rssi }.getOrNull()?.takeIf { it in -120..-1 }
        val cidr = localIp?.let { SubnetMath.toSubnetCidr(it, prefixLength) }

        val localLanConnected = (isWifi || isEthernet || (isVpn && localIp != null && gatewayIp != null)) &&
            !isCellular

        return NetworkContextInfo(
            localIp = localIp,
            prefixLength = prefixLength,
            subnetCidr = cidr,
            gatewayIp = gatewayIp,
            wifiSsid = cleanSsid,
            wifiBssid = cleanBssid,
            wifiSecurityLabel = securityLabel,
            wifiFrequencyMhz = freq,
            linkSpeedMbps = speed,
            rssiDbm = rssi,
            dnsServers = dnsServers,
            privateDnsMode = privateDnsMode,
            privateDnsHost = privateDnsHost,
            vpnActive = isVpn,
            ipv4Available = ipv4Available,
            ipv6Available = ipv6Addresses.isNotEmpty(),
            ipv6Addresses = ipv6Addresses,
            isValidated = isValidated,
            isCaptivePortal = isCaptivePortal,
            transportLabel = transportLabel,
            isWifiConnected = localLanConnected
        )
    }

    private fun mapWifiSecurityType(type: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return when (type) {
            WifiInfo.SECURITY_TYPE_OPEN -> "Open (Unencrypted)"
            WifiInfo.SECURITY_TYPE_WEP -> "WEP (Legacy / Weak)"
            WifiInfo.SECURITY_TYPE_PSK -> "WPA2-Personal (PSK)"
            WifiInfo.SECURITY_TYPE_EAP -> "WPA2-Enterprise (EAP)"
            WifiInfo.SECURITY_TYPE_SAE -> "WPA3-Personal (SAE)"
            WifiInfo.SECURITY_TYPE_OWE -> "Enhanced Open (OWE)"
            WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE,
            WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> "WPA3-Enterprise"
            else -> null
        }
    }

    private fun intToIpv4(ipInt: Int): String {
        return "${ipInt and 0xFF}.${(ipInt shr 8) and 0xFF}.${(ipInt shr 16) and 0xFF}.${(ipInt shr 24) and 0xFF}"
    }

    private fun findLocalIpv4Fallback(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    companion object {
        fun isSystemLocationEnabled(context: Context): Boolean {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
            return runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(true)
        }
    }
}

object SubnetMath {

    fun ipv4ToInt(ip: String): Int? {
        val parts = ip.split(".")
        if (parts.size != 4) return null
        var result = 0
        for (part in parts) {
            val octet = part.toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            result = (result shl 8) or octet
        }
        return result
    }

    fun intToIpv4(value: Int): String {
        return "${(value ushr 24) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 8) and 0xFF}.${value and 0xFF}"
    }

    fun toSubnetCidr(ip: String, prefixLength: Int): String {
        val ipInt = ipv4ToInt(ip) ?: return "$ip/$prefixLength"
        val safePrefix = prefixLength.coerceIn(1, 32)
        val mask = if (safePrefix == 0) 0 else (-1 shl (32 - safePrefix))
        val network = ipInt and mask
        return "${intToIpv4(network)}/$safePrefix"
    }

    fun generateScanHosts(localIp: String, prefixLength: Int, gatewayIp: String? = null): List<String> {
        val ipInt = ipv4ToInt(localIp) ?: return emptyList()
        val effectivePrefix = prefixLength.coerceIn(24, 30)
        val mask = -1 shl (32 - effectivePrefix)
        val network = ipInt and mask
        val broadcast = network or mask.inv()
        val hosts = ArrayList<String>((broadcast - network).coerceAtMost(256))
        for (addr in (network + 1) until broadcast) {
            hosts.add(intToIpv4(addr))
        }
        if (gatewayIp != null && gatewayIp !in hosts && ipv4ToInt(gatewayIp) != null) {
            hosts.add(0, gatewayIp)
        }
        return hosts
    }
}
