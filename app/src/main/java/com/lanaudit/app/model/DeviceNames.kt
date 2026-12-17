package com.lanaudit.app.model

import com.lanaudit.app.data.OuiDatabase

/** Presentation hints only. Never used to assign trust or merge records. */
object DeviceNames {
    private const val PRIVATE = "Private / Randomised MAC"
    private val tp = Regex("""\btp[ -]?link\b|tplinkrepeater|tplinkextender""", RegexOption.IGNORE_CASE)
    private val extender = Regex("""\b(?:range[ -]?extender|wi-?fi[ -]?extender|repeater|extender|re\d{3,4}[a-z]{0,3}|tl-wa\d{3,4}re)\b|tplinkrepeater|tplinkextender""", RegexOption.IGNORE_CASE)
    private val fire = Regex("""\bfire[ -]?tv\b""", RegexOption.IGNORE_CASE)
    private fun evidence(d: DeviceInfo) = listOfNotNull(
        d.hostname, d.netBiosName, d.ssdpInfo?.modelName, d.ssdpInfo?.friendlyName,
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
        gatewayBrand(d)?.let { return "$it router" }
        InventoryNames.clean(d.ssdpInfo?.friendlyName)?.let { return it }
        if (!d.isGateway && d.mdnsNames.isNotEmpty()) {
            val local = InventoryNames.advertised(d)
            if (local?.second == "Local service name") return local.first
        }
        val hints = evidence(d)
        val tpLink = tp.containsMatchIn(hints) || brand?.let(tp::containsMatchIn) == true
        if (isExtender(d) && !d.categoryManuallySet) {
            return if (tpLink) "TP-Link Wi-Fi extender" else "Wi-Fi extender"
        }
        if (fire.containsMatchIn(hints) || Regex("""(?i)\bfire[ -]?(?:tv[ -]?)?stick\b""").containsMatchIn(hints)) return "Amazon Fire TV"
        if (Regex("""(?i)\bwyze[ _-]*cam(?:era)?\b""").containsMatchIn(hints)) return "Wyze camera"
        if (Regex("""(?i)\bring\b""").containsMatchIn(hints) && hints.contains("doorbell", true)) return "Ring doorbell"
        if (d.isGateway && d.hostname.equals("hirouter.net", true)) return "Home router"
        val advertised = InventoryNames.advertised(d)?.first
        if (advertised != null) return if (tpLink && !tp.containsMatchIn(advertised)) "TP-Link $advertised" else advertised
        if (d.isGateway) return "Home router"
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
        if (d.openPorts.any { it.port == 80 || it.port == 443 }) return "Device with a web page"
        return "Unnamed device"
    }

    fun reason(d: DeviceInfo): String = when {
        d.customLabel.isNotBlank() -> if (d.identityScope == null || IdentityMemory.mac(d.mac) == null)
            "Named by you for this audit" else "Named by you on this network"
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
