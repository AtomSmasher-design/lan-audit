package com.lanaudit.app.model

import com.lanaudit.app.data.OuiDatabase

/** Presentation hints only. Never used to assign trust or merge records. */
object DeviceNames {
    private const val PRIVATE = "Private / Randomised MAC"
    private val tp = Regex("""\btp[ -]?link\b|tplinkrepeater|tplinkextender""", RegexOption.IGNORE_CASE)
    private val extender = Regex("""\b(?:range[ -]?extender|wi-?fi[ -]?extender|repeater|extender|re\d{3,4}[a-z]{0,3}|tl-wa\d{3,4}re)\b|tplinkrepeater|tplinkextender""", RegexOption.IGNORE_CASE)
    private val fire = Regex("""\bfire[ -]?tv\b""", RegexOption.IGNORE_CASE)
    private fun evidence(d: DeviceInfo) = listOfNotNull(
        d.hostname, d.netBiosName, d.ssdpInfo?.modelName, d.ssdpInfo?.modelNumber, d.ssdpInfo?.friendlyName,
        d.ssdpInfo?.manufacturer, d.mdnsNames.joinToString(" "),
        d.openPorts.joinToString(" ") { it.httpTitle.orEmpty() + " " + it.pageBrand.orEmpty() }
    ).joinToString(" ").replace('_', ' ')

    fun adapter(d: DeviceInfo) = OuiDatabase.lookup(d.mac)?.vendor?.takeUnless { it == PRIVATE }

    fun possibleCamera(d: DeviceInfo): Boolean =
        !d.isLocalDevice && !d.isGateway && !d.categoryManuallySet && d.category == DeviceCategory.UNKNOWN &&
            d.trust != TrustClassification.RETIRED && OuiDatabase.lookup(d.mac)?.cameraBrandHint != null

    fun gatewayBrand(d: DeviceInfo): String? = if (!d.isGateway) null else
        InventoryNames.clean(d.ssdpInfo?.manufacturer) ?: adapter(d) ?:
            d.openPorts.firstNotNullOfOrNull { InventoryNames.clean(it.pageBrand) } ?:
            (if (d.hostname.equals("hirouter.net", true)) "Huawei" else InventoryNames.clean(d.vendor)?.takeUnless { it == PRIVATE })

    fun maker(d: DeviceInfo): String? {
        val reported = InventoryNames.clean(d.ssdpInfo?.manufacturer)
        return reported ?: adapter(d) ?: d.vendor?.takeUnless { it == PRIVATE || it.isBlank() }
    }

    /** Plain answer to "who made this?", for every device. */
    fun manufacturer(d: DeviceInfo): String {
        val reported = InventoryNames.clean(d.ssdpInfo?.manufacturer)
        val chip = adapter(d)
        if (d.isLocalDevice) return d.vendor?.takeUnless { it == PRIVATE || it.isBlank() } ?: chip ?: "This phone"
        if (reported != null) {
            val same = chip != null && (reported.contains(chip, true) || chip.contains(reported, true) ||
                reported.substringBefore(' ').equals(chip.substringBefore(' '), true))
            return if (chip == null || same) reported else "$reported (network chip by $chip)"
        }
        if (chip != null) return chip
        d.openPorts.firstNotNullOfOrNull { InventoryNames.clean(it.pageBrand) }?.let { return "$it (from its web page)" }
        return when {
            InventoryNames.key(d.mac) == null -> "needs MAC access (see Home)"
            OuiDatabase.isLocallyAdministered(d.mac!!) -> "hidden by a private MAC address"
            else -> "no public maker for this MAC"
        }
    }

    private val sshHints = listOf(
        "raspbian" to "Raspberry Pi", "openssh_for_windows" to "Windows computer", "ubuntu" to "Ubuntu Linux device",
        "debian" to "Debian Linux device", "freebsd" to "FreeBSD device", "rosssh" to "MikroTik device",
        "dropbear" to "Small Linux device")
    private val dullTitle = Regex("""(?i)^(?:\d{3}\b|error|not found|bad request|forbidden|unauthori[sz]ed|access denied|welcome to nginx|""" +
        """index of|apache2?\b|it works|document|untitled|loading|redirect|please wait|sign in|web server|test page|iis\b|index\b|main\b|home\b)""")

    /** What the device says about itself over SSH or on its own web page, for devices with no maker. */
    fun selfDescription(d: DeviceInfo): String? {
        val ssh = d.openPorts.firstOrNull { it.port == 22 || it.port == 2222 }?.banner?.lowercase()
        if (ssh != null) sshHints.firstOrNull { ssh.contains(it.first) }?.let { return it.second }
        return d.openPorts.firstNotNullOfOrNull { port ->
            InventoryNames.clean(port.httpTitle)?.takeUnless { dullTitle.containsMatchIn(it) }?.take(40)
        }?.let { "$it (web page)" }
    }

    fun isExtender(d: DeviceInfo) = extender.containsMatchIn(evidence(d))

    fun refresh(d: DeviceInfo): DeviceInfo {
        val category = when {
            d.categoryManuallySet -> d.category
            d.isGateway -> DeviceCategory.ROUTER
            d.isLocalDevice -> DeviceCategory.SMARTPHONE
            isExtender(d) -> DeviceCategory.ACCESS_POINT
            d.category == DeviceCategory.PHONE_OR_TABLET && d.mac?.let(OuiDatabase::isLocallyAdministered) == true -> DeviceCategory.UNKNOWN
            else -> d.category
        }
        val vendor = maker(d)
        return if (d.vendor == vendor && category == d.category) d else d.copy(vendor = vendor, category = category)
    }

    fun name(d: DeviceInfo): String {
        if (d.customLabel.isNotBlank()) return d.customLabel
        if (d.isLocalDevice) return "This Android device"
        val brand = maker(d)
        val hints = evidence(d)
        val tpLink = tp.containsMatchIn(hints) || brand?.let(tp::containsMatchIn) == true
        // Prioritise device-reported manufacturer + model/modelNumber for gateways (independent of SSID or friendlyName)
        if (d.isGateway) {
            InventoryNames.reportedHardware(d.ssdpInfo)?.let { return it }
            gatewayBrand(d)?.let { return "$it router" }
            if (d.hostname.equals("hirouter.net", true)) return "Home router"
            return "Home router"
        }
        if (isExtender(d) && !d.categoryManuallySet) {
            return if (tpLink) "TP-Link Wi-Fi extender" else "Wi-Fi extender"
        }
        // Prioritise device-reported manufacturer + model/modelNumber over arbitrary friendlyName
        InventoryNames.reportedHardware(d.ssdpInfo)?.let { return it }
        if (d.mdnsNames.isNotEmpty()) {
            val local = InventoryNames.advertised(d)
            if (local?.second == "Local service name") return local.first
        }
        if (fire.containsMatchIn(hints) || Regex("""(?i)\bfire[ -]?(?:tv[ -]?)?stick\b""").containsMatchIn(hints)) return "Amazon Fire TV"
        if (Regex("""(?i)\bwyze[ _-]*cam(?:era)?\b""").containsMatchIn(hints)) return "Wyze camera"
        if (Regex("""(?i)\bring\b""").containsMatchIn(hints) && hints.contains("doorbell", true)) return "Ring doorbell"
        val advertised = InventoryNames.advertised(d)?.first
        if (advertised != null) return if (tpLink && !tp.containsMatchIn(advertised)) "TP-Link $advertised" else advertised
        InventoryNames.clean(d.rememberedName)?.let { return it }
        if (d.categoryManuallySet) return d.category.displayLabel
        if (possibleCamera(d)) return "${OuiDatabase.lookup(d.mac)?.cameraBrandHint} device"
        if (d.cameraBrandHint != null) return "${d.cameraBrandHint} camera"
        if (tpLink) return "TP-Link device"
        d.openPorts.firstNotNullOfOrNull { it.pageBrand }?.let { return "$it device" }
        if (d.category == DeviceCategory.UNKNOWN && brand != null)
            return if (adapter(d) == brand) "Device with $brand adapter" else "$brand device"
        if (d.category != DeviceCategory.UNKNOWN && (d.categoryManuallySet || d.category != DeviceCategory.PHONE_OR_TABLET))
            return d.category.displayLabel
        selfDescription(d)?.let { return it }
        if (d.openPorts.any { it.port == 80 || it.port == 443 }) return "Device with a web page"
        return "Unnamed device"
    }

    fun reason(d: DeviceInfo): String = when {
        d.customLabel.isNotBlank() -> if (IdentityMemory.mac(d.mac) == null)
            "Named by you for this audit" else "Named by you (saved by MAC)"
        possibleCamera(d) -> "Possible camera \u00b7 Confirm the device type"
        d.isGateway -> adapter(d)?.let { "Confirmed gateway \u00b7 Adapter registered to $it" } ?: "Confirmed default gateway"
        else -> DeviceEvidence.confidence(d) + " \u00b7 " + detail(d)
    }

    private fun detail(d: DeviceInfo): String = when {
        d.customLabel.isNotBlank() -> "Name saved by you"
        d.isLocalDevice -> "This is the phone running LAN Audit"
        d.categoryManuallySet -> "Device type chosen by you"
        d.isGateway && adapter(d) != null -> "Default gateway · Adapter registered to "+adapter(d)
        d.isGateway -> "Your network's default gateway"
        d.rememberedName != null && InventoryNames.advertised(d) == null -> "Same network and address in an earlier audit"
        isExtender(d) -> "Extender suggested by its name, model or web page"
        InventoryNames.advertised(d) != null -> InventoryNames.advertised(d)!!.second
        d.openPorts.any { it.pageBrand != null } -> "Brand suggested by the local web page"
        DeviceEvidence.category(d) != null -> "Suggested by a name or service announcement"
        adapter(d) != null -> "Adapter registered to "+adapter(d)
        d.mac?.let(OuiDatabase::isLocallyAdministered) == true -> "Private address. Tap to give it a name."
        else -> "Tap to give this device a name"
    }
}
