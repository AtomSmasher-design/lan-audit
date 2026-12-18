package com.lanaudit.app.export

import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.WifiLiveMetrics
import kotlinx.serialization.Serializable

/**
 * Strictly allow-listed redacted export schema (DEFECT 003 fix).
 * Contains ONLY explicitly approved non-identifying fields — no raw SSIDs, BSSIDs, IPs, MACs,
 * hostnames, mDNS/NetBIOS/UPnP names, HTTP page titles, service banners, profile names, owners,
 * rooms, personal notes, or historical before/after strings can exist in this model.
 */
@Serializable
data class RedactedNetworkOverview(
    val networkAlias: String,
    val subnetAlias: String,
    val gatewayIpAlias: String,
    val localIpAlias: String,
    val wifiSecurityCategory: String,
    val wifiBandLabel: String,
    val vpnStateLabel: String,
    val privateDnsStateLabel: String,
    val dnsServerAliases: List<String>,
    val ipv4Available: Boolean,
    val ipv6Available: Boolean,
    val isValidated: Boolean,
    val isCaptivePortal: Boolean
)

@Serializable
data class RedactedDeviceRecord(
    val devicePseudonym: String,
    val ipAlias: String,
    val macAlias: String,
    val categoryLabel: String,
    val trustLabel: String,
    val vendorClass: String,
    val isGateway: Boolean,
    val isFavourite: Boolean,
    val openPortServices: List<String>,
    val rtspAuthState: String,
    val exposureCategories: List<String>,
    val checklistProgress: String
)

@Serializable
data class RedactedFindingRecord(
    val findingCode: String,
    val categoryLabel: String,
    val severityLabel: String,
    val verificationStateLabel: String,
    val genericTitle: String,
    val pointsDeducted: Int,
    val genericRecommendation: String
)

@Serializable
data class RedactedBaselineDeviceDiff(
    val devicePseudonym: String,
    val ipAlias: String,
    val confidenceLabel: String,
    val changedFieldCategories: List<String>
)

@Serializable
data class RedactedBaselineSummary(
    val profileAlias: String,
    val totalObserved: Int,
    val unchangedTrustedCount: Int,
    val unchangedOtherCount: Int,
    val newlyObservedPseudonyms: List<String>,
    val notVisiblePseudonyms: List<String>,
    val changedDevices: List<RedactedBaselineDeviceDiff>,
    val changedConfigCategories: List<String>
)

@Serializable
data class RedactedSurveyRecord(
    val areaAlias: String,
    val avgRssiDbm: Int,
    val minRssiDbm: Int,
    val maxRssiDbm: Int,
    val bandLabel: String
)

@Serializable
data class RedactedWifiSummary(
    val signalQualityLabel: String,
    val rssiDbm: Int?,
    val bandLabel: String,
    val channel: Int?,
    val wifiStandardLabel: String,
    val linkSpeedMbps: Int?
)

@Serializable
data class RedactedReportModel(
    val formatVersion: String = "2.0.1-redacted",
    val generatedAtEpochMs: Long,
    val redacted: Boolean = true,
    val network: RedactedNetworkOverview,
    val securityScore: Int? = null,
    val coveragePercent: Int? = null,
    val insufficientData: Boolean = false,
    val highSeverityCount: Int = 0,
    val recommendationCount: Int = 0,
    val manualVerificationPendingCount: Int = 0,
    val devices: List<RedactedDeviceRecord> = emptyList(),
    val findings: List<RedactedFindingRecord> = emptyList(),
    val baselineSummary: RedactedBaselineSummary? = null,
    val wifiSummary: RedactedWifiSummary? = null,
    val surveys: List<RedactedSurveyRecord> = emptyList(),
    val previewSummaryLines: List<String> = emptyList()
)

/**
 * Deterministic collision-free pseudonym generator supporting 10,000+ hosts cleanly.
 */
class PseudonymRegistry(private val sharedMacs: Set<String> = emptySet()) {
    private val ipMap = linkedMapOf<String, String>()
    private val macMap = linkedMapOf<String, String>()
    private val deviceMap = linkedMapOf<String, String>()
    private val areaMap = linkedMapOf<String, String>()
    private var ipCounter = 1
    private var macCounter = 1
    private var deviceCounter = 1
    private var areaCounter = 1

    fun pseudonymForIp(ip: String?): String {
        if (ip.isNullOrBlank()) return "Unavailable"
        return ipMap.getOrPut(ip.trim()) {
            val idx = ipCounter++
            when {
                idx <= 254 -> "192.0.2.$idx"
                idx <= 508 -> "198.51.100.${idx - 254}"
                idx <= 762 -> "203.0.113.${idx - 508}"
                else -> "HOST-%05d".format(idx)
            }
        }
    }

    fun pseudonymForMac(mac: String?): String {
        if (mac.isNullOrBlank()) return "Unavailable"
        return macMap.getOrPut(mac.trim().uppercase()) {
            val n = macCounter++
            val b3 = (n shr 16) and 0xFF
            val b4 = (n shr 8) and 0xFF
            val b5 = n and 0xFF
            "02:00:00:%02X:%02X:%02X".format(b3, b4, b5)
        }
    }

    fun pseudonymForDevice(device: DeviceInfo): String {
        // Two devices can share one MAC. Each keeps its own name, while their MAC column still shows it is the same.
        // Placeholder MACs (e.g. 02:00:00:00:00:00) normalize to null so distinct hosts never collapse onto one label.
        val mac = IdentityMemory.mac(device.mac)
        val stable = when {
            mac == null -> device.id.takeIf { it.isNotBlank() && !it.equals("02:00:00:00:00:00", ignoreCase = true) } ?: device.ip
            mac in sharedMacs || device.id.equals("$mac@${device.ip}", ignoreCase = true) -> "$mac@${device.ip}"
            else -> mac
        }
        return deviceMap.getOrPut(stable) {
            val num = "%04d".format(deviceCounter++)
            if (device.isGateway) "Gateway-$num" else "Device-$num"
        }
    }

    fun pseudonymForArea(roomName: String): String {
        return areaMap.getOrPut(roomName.trim().lowercase()) {
            "Area-%02d".format(areaCounter++)
        }
    }

    val uniqueIpCount: Int get() = ipMap.size
    val uniqueMacCount: Int get() = macMap.size
}

/**
 * Allow-list-only redaction engine producing RedactedReportModel with zero pass-through
 * of user-defined, network-identifying, or historical sensitive fields.
 */
object RedactionEngine {

    fun buildRedactedModel(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        assessment: SecurityAssessment? = null,
        comparison: BaselineComparisonResult? = null,
        wifiMetrics: WifiLiveMetrics? = null,
        surveys: List<SignalSurveyEntry> = emptyList(),
        generatedAtEpochMs: Long = System.currentTimeMillis()
    ): RedactedReportModel {
        val everyDevice = devices + comparison?.notCurrentlyVisible.orEmpty()
        val reg = PseudonymRegistry(IdentityMemory.detectSharedMacs(everyDevice.map { it.ip to it.mac }))

        // Reserve consistent pseudonyms for gateway and local IP first
        val gwAlias = reg.pseudonymForIp(network.gatewayIp)
        val localAlias = reg.pseudonymForIp(network.localIp)

        val redactedDevices = devices.map { d ->
            val vendorClass = when {
                d.vendor.isNullOrBlank() -> "Unknown"
                d.vendor.contains("Random", ignoreCase = true) -> "Private / Randomised MAC"
                else -> "Hardware OUI Recorded (Redacted)"
            }
            RedactedDeviceRecord(
                devicePseudonym = reg.pseudonymForDevice(d),
                ipAlias = reg.pseudonymForIp(d.ip),
                macAlias = reg.pseudonymForMac(d.mac),
                categoryLabel = d.category.displayLabel,
                trustLabel = d.trust.displayLabel,
                vendorClass = vendorClass,
                isGateway = d.isGateway,
                isFavourite = d.isFavorite,
                openPortServices = d.openPorts.map { "${it.port}/${it.serviceName}" },
                rtspAuthState = d.rtspProbe?.status?.name ?: "NOT_CHECKED",
                exposureCategories = d.exposureFlags.map { "${it.severity.name}:${classifySafeExposureCode(it.title)}" },
                checklistProgress = if (d.checklist.isNotEmpty()) "${d.completedChecklistCount}/${d.checklist.size}" else "0/0"
            )
        }

        val redactedNet = RedactedNetworkOverview(
            networkAlias = "Network-01",
            subnetAlias = if (network.subnetCidr != null) "192.0.2.0/24" else "Unavailable",
            gatewayIpAlias = gwAlias,
            localIpAlias = localAlias,
            wifiSecurityCategory = sanitiseWifiSecurity(network.wifiSecurityLabel),
            wifiBandLabel = when {
                (network.wifiFrequencyMhz ?: 0) >= 5925 -> "6 GHz"
                (network.wifiFrequencyMhz ?: 0) >= 4900 -> "5 GHz"
                (network.wifiFrequencyMhz ?: 0) in 2400..2500 -> "2.4 GHz"
                else -> "Unknown"
            },
            vpnStateLabel = if (network.vpnActive) "Device VPN Active" else "Device VPN Not Detected",
            privateDnsStateLabel = sanitisePrivateDnsMode(network.privateDnsMode),
            dnsServerAliases = network.dnsServers.indices.map { "DNS-${it + 1}" },
            ipv4Available = network.ipv4Available,
            ipv6Available = network.ipv6Available,
            isValidated = network.isValidated,
            isCaptivePortal = network.isCaptivePortal
        )

        val redactedFindings = assessment?.findings.orEmpty().map { f ->
            val (safeTitle, safeRec) = safeFindingCopy(f.id, f.category.displayLabel)
            RedactedFindingRecord(
                findingCode = f.id,
                categoryLabel = f.category.displayLabel,
                severityLabel = f.severity.displayLabel,
                verificationStateLabel = f.verificationState.displayLabel,
                genericTitle = safeTitle,
                pointsDeducted = f.pointsDeducted,
                genericRecommendation = safeRec
            )
        }

        val redactedBaseline = comparison?.let { comp ->
            RedactedBaselineSummary(
                profileAlias = "Profile-01",
                totalObserved = comp.totalObserved,
                unchangedTrustedCount = comp.unchangedTrustedCount,
                unchangedOtherCount = comp.unchangedOtherCount,
                newlyObservedPseudonyms = comp.newlyObserved.map { reg.pseudonymForDevice(it) },
                notVisiblePseudonyms = comp.notCurrentlyVisible.map { reg.pseudonymForDevice(it) },
                changedDevices = comp.deviceChanges.map { ch ->
                    RedactedBaselineDeviceDiff(
                        devicePseudonym = reg.pseudonymForDevice(ch.currentDevice),
                        ipAlias = reg.pseudonymForIp(ch.currentDevice.ip),
                        confidenceLabel = ch.confidence.name,
                        changedFieldCategories = ch.changes.map { mapConfigCategory(it.label) }.distinct()
                    )
                },
                changedConfigCategories = comp.configChanges.map { mapConfigCategory(it.label) }.distinct()
            )
        }

        val redactedWifi = wifiMetrics?.takeIf { it.isConnected }?.let { w ->
            RedactedWifiSummary(
                signalQualityLabel = w.signalQualityLabel,
                rssiDbm = w.rssiDbm,
                bandLabel = w.bandLabel,
                channel = w.channel,
                wifiStandardLabel = w.wifiStandardLabel,
                linkSpeedMbps = w.linkSpeedMbps
            )
        }

        val redactedSurveys = surveys.map { s ->
            RedactedSurveyRecord(
                areaAlias = reg.pseudonymForArea(s.roomName),
                avgRssiDbm = s.avgRssiDbm,
                minRssiDbm = s.minRssiDbm,
                maxRssiDbm = s.maxRssiDbm,
                bandLabel = when {
                    (s.frequencyMhz ?: 0) >= 5925 -> "6 GHz"
                    (s.frequencyMhz ?: 0) >= 4900 -> "5 GHz"
                    (s.frequencyMhz ?: 0) in 2400..2500 -> "2.4 GHz"
                    else -> "Unknown"
                }
            )
        }

        val previewLines = listOf(
            "Allow-listed export schema used: only safe pseudonymised structure is serialised.",
            "Network profile names, SSIDs, BSSIDs, DNS IPs & Private DNS hostnames -> Replaced with generic labels.",
            "IPv4 addresses (${reg.uniqueIpCount}) -> RFC 5737 documentation range / sequential opaque IDs.",
            "MAC addresses (${reg.uniqueMacCount}) -> Sequential locally administered IDs (02:00:00:xx:xx:xx).",
            "Device aliases, hostnames, mDNS, NetBIOS, UPnP names, HTTP page titles, raw banners, owners, rooms & notes -> Excluded completely.",
            "Baseline before/after history -> Exported as generic change categories only (no historical strings).",
            "Export filename & PDF metadata -> Generic timestamped identifier with zero network/owner identifiers."
        )

        return RedactedReportModel(
            generatedAtEpochMs = generatedAtEpochMs,
            network = redactedNet,
            securityScore = assessment?.score,
            coveragePercent = assessment?.coveragePercent,
            insufficientData = assessment?.insufficientData ?: false,
            highSeverityCount = assessment?.highSeverityCount ?: 0,
            recommendationCount = assessment?.recommendationCount ?: 0,
            manualVerificationPendingCount = assessment?.manualVerificationPendingCount ?: 0,
            devices = redactedDevices,
            findings = redactedFindings,
            baselineSummary = redactedBaseline,
            wifiSummary = redactedWifi,
            surveys = redactedSurveys,
            previewSummaryLines = previewLines
        )
    }

    private fun sanitiseWifiSecurity(raw: String?): String = when {
        raw.isNullOrBlank() -> "Unavailable"
        raw.contains("WPA3", true) -> "WPA3"
        raw.contains("WPA2", true) -> "WPA2"
        raw.contains("WEP", true) -> "WEP (Weak)"
        raw.contains("Enhanced Open", true) -> "Enhanced Open (OWE)"
        raw.contains("Open", true) -> "Open (Unencrypted)"
        else -> "Other"
    }

    private fun sanitisePrivateDnsMode(raw: String): String = when {
        raw.contains("Strict", true) -> "Strict Private DNS (Hostname Redacted)"
        raw.contains("Active", true) || raw.contains("Opportunistic", true) -> "Active (Automatic)"
        raw.contains("Off", true) -> "Off / Standard DNS"
        else -> "Unknown"
    }

    private fun classifySafeExposureCode(title: String): String = when {
        title.contains("Unauthenticated RTSP", true) -> "UNAUTH_RTSP"
        title.contains("RTSP", true) -> "RTSP_PORT_OPEN"
        title.contains("Telnet", true) -> "TELNET_OPEN"
        title.contains("FTP", true) -> "FTP_OPEN"
        title.contains("UPnP", true) -> "UPNP_ACTIVE"
        title.contains("HTTP", true) -> "HTTP_ADMIN_OPEN"
        title.contains("RDP", true) -> "RDP_OPEN"
        title.contains("SMB", true) -> "SMB_OPEN"
        title.contains("Wi-Fi", true) -> "WEAK_WIFI_SECURITY"
        else -> "CONFIG_REVIEW"
    }

    private fun mapConfigCategory(label: String): String = when {
        label.contains("SSID", true) -> "SSID_CHANGED"
        label.contains("Gateway MAC", true) -> "GATEWAY_MAC_CHANGED"
        label.contains("Gateway", true) -> "GATEWAY_IP_CHANGED"
        label.contains("DNS", true) -> "DNS_CONFIG_CHANGED"
        label.contains("Wi-Fi Security", true) -> "WIFI_SECURITY_CHANGED"
        label.contains("VPN", true) -> "VPN_STATE_CHANGED"
        label.contains("Subnet", true) -> "SUBNET_CHANGED"
        label.contains("IP", true) -> "IP_ADDRESS_CHANGED"
        label.contains("MAC", true) -> "MAC_ADDRESS_CHANGED"
        label.contains("Name", true) -> "DEVICE_NAME_CHANGED"
        label.contains("Service", true) -> "OBSERVED_SERVICES_CHANGED"
        else -> "CONFIGURATION_CHANGED"
    }

    private fun safeFindingCopy(id: String, categoryLabel: String): Pair<String, String> = when {
        id == "gw_telnet_open" -> "Telnet port observed on gateway" to "Disable Telnet in router settings and use HTTPS or SSH."
        id == "gw_upnp_active" -> "UPnP / SSDP observed on gateway" to "Review or disable UPnP and inspect port-forwarding rules."
        id == "wifi_open" -> "Open unencrypted Wi-Fi detected" to "Enable WPA3-Personal or WPA2-AES encryption."
        id == "wifi_wep" -> "Legacy WEP encryption detected" to "Upgrade immediately to WPA3-Personal or WPA2-AES."
        id == "wifi_sec_unavailable" -> "Wi-Fi security not automatically readable" to "Verify WPA3 or WPA2-AES manually in router settings."
        id == "wifi_guest_iso_unknown" -> "Guest / IoT isolation awaiting manual check" to "Confirm Guest Wi-Fi isolation and IoT segmentation."
        id == "dev_no_baseline" -> "No trusted network baseline saved" to "Save a trusted baseline once known devices are reviewed."
        id == "dev_unclassified" -> "Unclassified devices present in inventory" to "Review and assign Trust classifications to local devices."
        id == "dev_baseline_new" -> "Newly observed device(s) since baseline" to "Review baseline diff and classify newly observed devices."
        id == "net_rtsp_no_auth" -> "Unauthenticated RTSP response observed" to "Enable RTSP authentication or disable RTSP and isolate cameras."
        id == "net_legacy_plaintext" -> "Legacy plaintext service observed on LAN" to "Disable unused Telnet/FTP services."
        id == "dns_private_off" -> "Android Private DNS not active" to "Consider enabling Android Private DNS."
        id == "net_captive_portal" -> "Captive portal detected" to "Avoid sensitive logins without a trusted VPN on captive portals."
        id.startsWith("manual_") -> "$categoryLabel item awaiting manual verification" to "Verify this setting directly on your router administration page."
        else -> "$categoryLabel assessment finding" to "Review this configuration category in LAN Audit."
    }
}
