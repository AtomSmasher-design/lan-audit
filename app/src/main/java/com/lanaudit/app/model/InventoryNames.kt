package com.lanaudit.app.model

import com.lanaudit.app.data.OuiDatabase

/** Local display hints only. No inferred trust and no requests or redirects. */
object InventoryNames {
    private val generic = setOf("unknown", "unknown device", "opening", "login", "log in", "admin", "localhost",
        "default", "none", "home", "index", "router", "welcome", "device", "null", "n/a", "android")
    private val genericModel = generic + setOf("internet gateway device", "igd", "wan device", "wandevice", "wanconnectiondevice", "0", "0.0", "1.0")
    private val numeric = Regex("""^(?:\d+\.){3}\d+$|^[a-f0-9]{12}$|^(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}$""", RegexOption.IGNORE_CASE)
    fun clean(input: String?): String? {
        val label = input?.filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
            ?.trim()?.trimEnd('.', '…')?.removeSuffix(".local")?.trim()?.take(80) ?: return null
        return label.takeIf { it.any(Char::isLetter) && it.lowercase() !in generic && !numeric.matches(it) && !it.contains("://") }
    }

    /**
     * Cleans device-reported hardware model names/numbers across all manufacturers.
     * Unlike [clean], permits purely numeric hardware model numbers (e.g. "7590", "5268")
     * while still rejecting IPv4/MAC addresses, URLs, and generic placeholder values.
     */
    fun cleanModel(input: String?): String? {
        val label = input?.filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
            ?.trim()?.trimEnd('.', '…')?.trim()?.take(80) ?: return null
        return label.takeIf {
            it.any(Char::isLetterOrDigit) &&
                it.lowercase() !in genericModel &&
                !numeric.matches(it) &&
                !it.contains("://")
        }
    }

    fun reportedManufacturer(ssdp: SsdpInfo?): String? = clean(ssdp?.manufacturer)

    fun reportedModelNumber(ssdp: SsdpInfo?): String? = cleanModel(ssdp?.modelNumber)

    fun reportedFriendlyName(ssdp: SsdpInfo?): String? = clean(ssdp?.friendlyName)

    /**
     * Combines device-reported [SsdpInfo.modelName] and [SsdpInfo.modelNumber] generically across
     * manufacturers without losing modelNumber and without duplicating overlapping strings.
     * Never falls back to arbitrary friendlyName, SSID, or MAC OUI vendor.
     */
    fun reportedModel(ssdp: SsdpInfo?): String? {
        val name = cleanModel(ssdp?.modelName)
        val number = cleanModel(ssdp?.modelNumber)
        return when {
            name == null && number == null -> null
            name == null -> number
            number == null -> name
            else -> {
                val nNorm = normaliseToken(name)
                val numNorm = normaliseToken(number)
                when {
                    nNorm == numNorm -> if (name.length >= number.length) name else number
                    nNorm.contains(numNorm) -> name
                    numNorm.contains(nNorm) -> number
                    else -> "$name ($number)"
                }
            }
        }
    }

    /**
     * Returns combined device-reported hardware identity (`manufacturer` + `reportedModel`)
     * strictly from device-reported hardware fields. Never reads SSID and never infers an
     * exact model from MAC OUI alone.
     */
    fun reportedHardware(ssdp: SsdpInfo?): String? {
        val model = reportedModel(ssdp) ?: return null
        val maker = reportedManufacturer(ssdp) ?: return model
        val makerPrimary = maker.split(Regex("[\\s,./()]+")).firstOrNull { it.length >= 2 } ?: maker
        val modelNorm = normaliseToken(model)
        val makerNorm = normaliseToken(maker)
        val makerPrimaryNorm = normaliseToken(makerPrimary)
        return if (modelNorm.contains(makerNorm) || (makerPrimaryNorm.length >= 3 && modelNorm.contains(makerPrimaryNorm))) {
            model
        } else {
            "$maker $model"
        }
    }

    private fun normaliseToken(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Structured hardware summary for Gateway/Router cards and dashboards — strictly separated
     * from Wi-Fi SSID and never inferring an exact model from MAC OUI alone.
     */
    data class GatewayHardwareSummary(
        val headline: String,
        val reportedManufacturer: String?,
        val reportedModel: String?,
        val reportedModelNumber: String?,
        val adapterVendor: String?,
        val friendlyName: String?,
        val hasObservedModel: Boolean
    )

    fun gatewayHardwareSummary(gateway: DeviceInfo): GatewayHardwareSummary {
        val ssdp = gateway.ssdpInfo
        val repMaker = reportedManufacturer(ssdp)
        val repModel = reportedModel(ssdp)
        val repModelNum = reportedModelNumber(ssdp)
        val repHardware = reportedHardware(ssdp)
        val adapter = DeviceNames.adapter(gateway)
        val friendly = reportedFriendlyName(ssdp)?.takeUnless { fn ->
            repHardware != null && normaliseToken(fn) == normaliseToken(repHardware) ||
                repModel != null && normaliseToken(fn) == normaliseToken(repModel)
        }
        val headline = when {
            repHardware != null -> repHardware
            repMaker != null -> "$repMaker router (model not reported)"
            adapter != null -> "$adapter router (adapter OUI only — model unknown)"
            else -> DeviceNames.gatewayBrand(gateway)?.let { "$it router (model unknown)" } ?: "Router / Local Gateway"
        }
        return GatewayHardwareSummary(
            headline = headline,
            reportedManufacturer = repMaker,
            reportedModel = repModel,
            reportedModelNumber = repModelNum,
            adapterVendor = adapter,
            friendlyName = friendly,
            hasObservedModel = repModel != null
        )
    }

    fun advertised(d: DeviceInfo): Pair<String,String>? {
        val hw = reportedHardware(d.ssdpInfo)
        val model = reportedModel(d.ssdpInfo)
        val choices = listOf(
            hw to "Reported hardware",
            model to "Reported model",
            d.netBiosName to "Computer name"
        ) +
            d.mdnsNames.map { it.substringBefore("._") to "Local service name" } +
            listOf(
                d.hostname to if ("Imported" in d.discoverySources) "Router list" else "Host name",
                d.ssdpInfo?.friendlyName to "Advertised name"
            )
        for ((value, source) in choices) {
            val name = if (source == "Reported hardware" || source == "Reported model") value else clean(value)
            if (name != null && !name.startsWith("_") && !name.equals(d.mac, true) && name != d.ip) return name to source
        }
        return null
    }

    private val brands = listOf("TP-Link", "Huawei", "Netgear", "D-Link", "Zyxel", "Ubiquiti",
        "Synology", "QNAP", "Brother", "Epson", "Canon", "Wyze", "Sonos", "Linksys", "ASUS")
    private val tags = Regex("""(?i)<(?:img|meta)\b[^>]{1,512}>""")
    private val attribute = Regex("""(?i)\b(alt|content|name|property)\s*=\s*["']([^"']{1,100})["']""")
    fun pageLabel(html: String): String? {
        val sample = html.take(8192)
        if (Regex("""(?i)\b(?:tplinkrepeater|tplinkextender)\.net\b""").containsMatchIn(sample)) return "TP-Link extender"
        if (Regex("""(?i)>\s*Reliably Smart\s*<""").containsMatchIn(sample) &&
            Regex("""(?i)<img\b[^>]{0,512}\balt\s*=\s*["']logo["']""").containsMatchIn(sample)) return "TP-Link"
        for (tag in tags.findAll(sample)) {
            val attrs = attribute.findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val label = if (tag.value.startsWith("<img", true)) attrs["alt"] else {
                if ((attrs["name"] ?: attrs["property"])?.lowercase() !in listOf("application-name","og:site_name")) continue
                attrs["content"]
            } ?: continue
            val simple = label.lowercase().replace("-", "").replace(" ", "").removeSuffix("logo")
            brands.firstOrNull { it.lowercase().replace("-", "") == simple }?.let { return it }
        }
        return null
    }

    fun key(mac: String?): String? = mac?.let(OuiDatabase::normalizeMac)?.takeUnless {
        it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" || (it.take(2).toInt(16) and 1) != 0
    }

    fun sameGateway(current: List<DeviceInfo>, earlier: List<DeviceInfo>): Boolean {
        val gw = key(current.firstOrNull { it.isGateway }?.mac) ?: return false
        val currentScope = current.firstOrNull { it.isGateway }?.identityScope
        val previousScope = earlier.firstOrNull { it.isGateway }?.identityScope
        return currentScope == previousScope && gw == key(earlier.firstOrNull { it.isGateway }?.mac)
    }

    fun importedNames(rows: List<DeviceInfo>): Map<String,String> =
        rows.filter { "Imported" in it.discoverySources }.mapNotNull { d ->
            val mac = key(d.mac) ?: return@mapNotNull null
            val label = clean(d.hostname) ?: return@mapNotNull null
            mac to label
        }.groupBy({ it.first }, { it.second }).mapNotNull { (mac,names) ->
            names.distinct().singleOrNull()?.let { mac to it }
        }.toMap()

    data class Sighting(val name: String, val lastSeen: Long, val ambiguous: Boolean)

    /**
     * Devices from recent audits of this network that the current audit did not see.
     * [net] lets phones without hardware addresses take part. Those entries are matched by name and IP only.
     */
    fun previous(current: List<DeviceInfo>, history: List<ScanHistoryEntry>, net: NetworkContextInfo? = null): List<Sighting> {
        val seen = current.mapNotNull { key(it.mac) }.toMutableSet()
        val unmatched = current.filter { key(it.mac) == null && !it.isLocalDevice }.map { it.ip }.toSet()
        val currentIps = current.map { it.ip }.toSet()
        val currentNames = current.mapNotNull { advertised(it)?.first?.lowercase() }.toSet()
        val currentNameByIp = current.associate { it.ip to advertised(it)?.first?.lowercase() }
        val gatewayMac = key(current.firstOrNull { it.isGateway }?.mac)
        val seenWithoutMac = mutableSetOf<String>()
        val result = mutableListOf<Sighting>()
        for (scan in history.sortedByDescending { it.timestampEpochMs }.take(12)) {
            val scanGatewayMac = key(scan.devices.firstOrNull { it.isGateway }?.mac)
            val gatewaysDiffer = gatewayMac != null && scanGatewayMac != null && gatewayMac != scanGatewayMac
            val sameNetwork = sameGateway(current, scan.devices) ||
                (net != null && !gatewaysDiffer && IdentityMemory.sameNetwork(net, gatewayMac, scan))
            if (!sameNetwork) continue
            for (device in scan.devices) {
                if (device.isLocalDevice || device.isGateway) continue
                if (device.discoverySources == listOf("Imported")) continue
                val mac = key(device.mac)
                val ambiguous: Boolean
                if (mac != null) {
                    if (!seen.add(mac) || device.trust == TrustClassification.RETIRED) continue
                    ambiguous = device.ip in unmatched
                } else {
                    if (device.trust == TrustClassification.RETIRED) continue
                    val label = advertised(device)?.first?.lowercase()
                    if (label != null && label in currentNames) continue
                    if (device.ip in currentIps) {
                        // Same IP is usually the same device. Only a different name at that IP is worth showing.
                        val now = currentNameByIp[device.ip]
                        if (label == null || now == null || label == now) continue
                    }
                    if (!seenWithoutMac.add(label ?: device.ip)) continue
                    ambiguous = device.ip in currentIps
                }
                val name = device.displayName
                val time = device.lastSeenEpochMs.takeIf { it > 0 } ?: scan.timestampEpochMs
                if (name !in setOf("Device with a web page", "Unnamed device"))
                    result.add(Sighting(name, time, ambiguous))
                else if (mac == null && !ambiguous)
                    result.add(Sighting("$name (${device.ip})", time, false))
            }
        }
        return result.take(12)
    }
}