package com.lanaudit.app.model

/** Interpret names and service announcements already in the inventory. */
object DeviceEvidence {
    private fun rule(category: DeviceCategory, pattern: String) =
        category to Regex("""(?i)(?:^|[^a-z0-9])(?:$pattern)(?:[^a-z0-9]|$)""")
    private val rules = listOf(
        rule(DeviceCategory.PRINTER, "ipp|ipps|printer|pdl-datastream|laserjet|deskjet|officejet|airprint"),
        rule(DeviceCategory.CAMERA, "camera|doorbell|ipcam|webcam|cctv|wyze[ -]?cam|nest[ -]?cam|networkvideotransmitter"),
        rule(DeviceCategory.GAMES_CONSOLE, "playstation[ -]?[345]?|ps[345]|xbox|nintendo[ -]?switch|steam[ -]?deck"),
        rule(DeviceCategory.SMART_SPEAKER, "homepod|sonos|echo[ -]?(dot|studio)|nest[ -]?(mini|audio)"),
        rule(DeviceCategory.MEDIA, "fire[ -]?tv(?:[ -]?stick)?|apple[ -]?tv|chromecast|roku|firestick|media[ -]?renderer"),
        rule(DeviceCategory.SMART_TV, "smart[ -]?tv|bravia|android[ -]?tv|webos|television|tv"),
        rule(DeviceCategory.TABLET, "ipad|tablet|galaxy[ -]?tab"),
        rule(DeviceCategory.SMARTPHONE, "iphone|smartphone|pixel[ -]?[0-9]+[a-z]?|poco[ -]?[fx][0-9]+"),
        rule(DeviceCategory.LAPTOP, "macbook|laptop|thinkpad|notebook|chromebook"),
        rule(DeviceCategory.DESKTOP, "desktop|imac|workstation"),
        rule(DeviceCategory.NAS_OR_SERVER, "diskstation|truenas|freenas|nas|homeserver"),
        rule(DeviceCategory.MESH_NODE, "mesh|eero|deco|orbi|velop"),
        rule(DeviceCategory.ACCESS_POINT, "access[ -]?point|unifi-ap|wirelessaccesspoint"),
        rule(DeviceCategory.IOT, "smart[ -]?(plug|bulb|switch)|thermostat|lightbulb|hue[ -]?bridge")
    )
    fun category(d: DeviceInfo): DeviceCategory? {
        val evidence = listOfNotNull(d.netBiosName, d.hostname, d.ssdpInfo?.friendlyName,
            d.ssdpInfo?.modelName,d.ssdpInfo?.deviceType).plus(d.mdnsNames).plus(d.mdnsServices)
            .plus(d.openPorts.mapNotNull { it.httpTitle }).joinToString(" ") { it.take(160) }.replace('_',' ')
        return rules.firstOrNull { it.second.containsMatchIn(evidence) }?.first
            ?: if (InventoryNames.clean(d.netBiosName) != null) DeviceCategory.COMPUTER else null
    }

    fun confidence(d: DeviceInfo): String = when {
        d.customLabel.isNotBlank() -> "Named by you"
        d.isLocalDevice -> "Confirmed"
        d.isGateway -> "Confirmed gateway"
        InventoryNames.advertised(d) != null -> "Reported"
        d.rememberedName != null -> "Remembered"
        d.categoryManuallySet -> "Your category"
        d.category != DeviceCategory.UNKNOWN || d.openPorts.any { it.pageBrand != null } || DeviceNames.isExtender(d) -> "Probable"
        DeviceNames.adapter(d) != null -> "Adapter only"
        DeviceNames.maker(d) != null -> "Reported manufacturer"
        else -> "Unidentified"
    }
}
