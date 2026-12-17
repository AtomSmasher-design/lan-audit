package com.lanaudit.app.network

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.AuditChecklistItem
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.DeviceSortOption
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.ExposureFlag
import com.lanaudit.app.model.ExposureSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.RtspCheckStatus
import com.lanaudit.app.model.TrustClassification

object DeviceClassifier {

    private val cameraKeywordBrands = listOf(
        "wyze" to "Wyze",
        "ring" to "Ring",
        "reolink" to "Reolink",
        "eufy" to "Eufy",
        "arlo" to "Arlo",
        "blink" to "Blink",
        "tapo" to "TP-Link Tapo",
        "kasa" to "TP-Link Kasa",
        "hikvision" to "Hikvision",
        "dahua" to "Dahua",
        "amcrest" to "Amcrest",
        "foscam" to "Foscam",
        "axis" to "Axis",
        "uniview" to "Uniview",
        "lorex" to "Lorex",
        "unifi-protect" to "UniFi Protect",
        "nest-cam" to "Nest",
        "dropcam" to "Nest"
    )

    private val genericCameraKeywords = listOf(
        "ipcam", "ipc-", "webcam", "camera", "doorbell", "chime", "nvr", "dvr", "onvif", "rtsp", "cctv"
    )

    private val routerKeywords = listOf(
        "router", "gateway", "openwrt", "dd-wrt", "asuswrt", "netgear", "tp-link", "archer",
        "deco", "linksys", "eero", "unifi", "ubnt", "mikrotik", "fritz", "orbi", "nighthawk",
        "arris", "technicolor", "sagemcom", "xfinity", "fios", "modem", "internetgatewaydevice"
    )

    private val printerKeywords = listOf("printer", "laserjet", "officejet", "deskjet", "epson", "canon", "brother", "_ipp._tcp")
    private val tvKeywords = listOf("bravia", "webos", "tizen", "roku", "firetv", "appletv", "chromecast", "googlecast", "smarttv", "androidtv", "_googlecast._tcp")
    private val speakerKeywords = listOf("sonos", "homepod", "echo", "nest-audio", "nest-mini", "alexa")
    private val consoleKeywords = listOf("playstation", "ps5", "ps4", "xbox", "nintendo", "switch", "steamdeck")
    private val nasKeywords = listOf("synology", "diskstation", "qnap", "truenas", "freenas", "proxmox", "raspberrypi", "homeassistant")
    private val meshKeywords = listOf("mesh", "eero", "deco", "orbi", "velop")
    private val apKeywords = listOf("uap", "unifi-ap", "accesspoint", "eap")

    fun classifyAndEnrich(
        raw: DeviceInfo,
        prefs: DeviceUserPrefs = DeviceUserPrefs(),
        networkContext: NetworkContextInfo? = null
    ): DeviceInfo {
        val ouiEntry = OuiDatabase.lookup(raw.mac)
        val vendor = raw.vendor ?: ouiEntry?.vendor ?: raw.ssdpInfo?.manufacturer

        val textCorpus = buildString {
            append(raw.hostname.orEmpty()).append(' ')
            append(raw.netBiosName.orEmpty()).append(' ')
            append(vendor.orEmpty()).append(' ')
            append(raw.mdnsNames.joinToString(" ")).append(' ')
            append(raw.mdnsServices.joinToString(" ")).append(' ')
            append(raw.ssdpInfo?.friendlyName.orEmpty()).append(' ')
            append(raw.ssdpInfo?.manufacturer.orEmpty()).append(' ')
            append(raw.ssdpInfo?.modelName.orEmpty()).append(' ')
            append(raw.ssdpInfo?.deviceType.orEmpty()).append(' ')
            append(raw.ssdpInfo?.serverHeader.orEmpty()).append(' ')
            raw.openPorts.forEach { port ->
                append(port.banner.orEmpty()).append(' ')
                append(port.httpTitle.orEmpty()).append(' ')
            }
            append(raw.rtspProbe?.serverHeader.orEmpty())
        }.lowercase()

        val openPortNums = raw.openPorts.map { it.port }.toSet()
        val hasRtspPort = openPortNums.any { it in ServiceInspector.RTSP_PORTS }
        val hasCameraMediaPort = 37777 in openPortNums
        val hasWebPort = openPortNums.any { it in ServiceInspector.HTTP_PORTS || it in ServiceInspector.HTTPS_PORTS }
        val hasRtspMdns = raw.mdnsServices.any { it.contains("rtsp", ignoreCase = true) }

        val brandFromKeyword = cameraKeywordBrands.firstOrNull { (kw, _) -> textCorpus.contains(kw) }?.second
        val cameraBrandHint = ouiEntry?.cameraBrandHint ?: brandFromKeyword
        val looksLikeGenericCamera = genericCameraKeywords.any { textCorpus.contains(it) } ||
            hasRtspPort || hasCameraMediaPort || hasRtspMdns || raw.onvifDetected

        val inferredCategory = when {
            raw.isGateway -> DeviceCategory.ROUTER
            cameraBrandHint != null -> DeviceCategory.CAMERA
            looksLikeGenericCamera -> DeviceCategory.CAMERA
            ouiEntry?.categoryHint == DeviceCategory.CAMERA -> DeviceCategory.CAMERA
            meshKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.MESH_NODE ->
                DeviceCategory.MESH_NODE
            apKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.ACCESS_POINT ->
                DeviceCategory.ACCESS_POINT
            printerKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.PRINTER ->
                DeviceCategory.PRINTER
            nasKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.NAS_OR_SERVER ->
                DeviceCategory.NAS_OR_SERVER
            consoleKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.GAMES_CONSOLE ->
                DeviceCategory.GAMES_CONSOLE
            speakerKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.SMART_SPEAKER ->
                DeviceCategory.SMART_SPEAKER
            tvKeywords.any { textCorpus.contains(it) } || ouiEntry?.categoryHint == DeviceCategory.SMART_TV ->
                DeviceCategory.SMART_TV
            textCorpus.contains("ipad") || textCorpus.contains("tablet") -> DeviceCategory.TABLET
            textCorpus.contains("macbook") || textCorpus.contains("laptop") -> DeviceCategory.LAPTOP
            routerKeywords.any { textCorpus.contains(it) } && ouiEntry?.categoryHint == DeviceCategory.ROUTER ->
                DeviceCategory.ROUTER
            ouiEntry != null && ouiEntry.categoryHint != DeviceCategory.UNKNOWN -> ouiEntry.categoryHint
            raw.isLocalDevice -> DeviceCategory.SMARTPHONE
            else -> DeviceCategory.UNKNOWN
        }

        val finalCategory = prefs.categoryOverride ?: inferredCategory
        val categoryManual = prefs.categoryOverride != null

        val notes = buildAutoNotes(
            raw = raw,
            category = finalCategory,
            cameraBrandHint = cameraBrandHint,
            hasRtspPort = hasRtspPort,
            hasWebPort = hasWebPort
        )

        val exposureFlags = buildExposureFlags(
            raw = raw,
            category = finalCategory,
            hasRtspPort = hasRtspPort,
            networkContext = networkContext
        )

        val checklist = buildChecklist(
            category = finalCategory,
            cameraBrandHint = cameraBrandHint,
            checkedIds = prefs.checkedChecklistIds
        )

        val effectiveTrust = when {
            prefs.trust != TrustClassification.UNKNOWN -> prefs.trust
            raw.isLocalDevice -> TrustClassification.TRUSTED
            else -> TrustClassification.UNKNOWN
        }

        val firstSeen = listOfNotNull(
            prefs.firstSeenEpochMs?.takeIf { it > 0L },
            raw.firstSeenEpochMs.takeIf { it > 0L },
            raw.lastSeenEpochMs.takeIf { it > 0L }
        ).minOrNull() ?: System.currentTimeMillis()

        val lastSeen = maxOf(
            prefs.lastSeenEpochMs ?: 0L,
            raw.lastSeenEpochMs
        )

        val mergedIps = (prefs.ipHistory + raw.ip).filter { it.isNotBlank() }.distinct().takeLast(12)
        val mergedMacs = (prefs.macHistory + listOfNotNull(raw.mac)).filter { it.isNotBlank() }.distinct().takeLast(12)

        return raw.copy(
            vendor = vendor,
            category = finalCategory,
            categoryManuallySet = categoryManual,
            cameraBrandHint = cameraBrandHint,
            notes = notes,
            exposureFlags = exposureFlags,
            isFavorite = prefs.isFavorite,
            trust = effectiveTrust,
            customLabel = prefs.customLabel,
            customIconKey = prefs.customIconKey,
            ownerLabel = prefs.ownerLabel,
            locationRoom = prefs.locationRoom,
            userNotes = prefs.userNotes,
            checklist = checklist,
            firstSeenEpochMs = firstSeen,
            lastSeenEpochMs = lastSeen,
            ipHistory = mergedIps,
            macHistory = mergedMacs
        )
    }

    private fun buildAutoNotes(
        raw: DeviceInfo,
        category: DeviceCategory,
        cameraBrandHint: String?,
        hasRtspPort: Boolean,
        hasWebPort: Boolean
    ): List<String> {
        val notes = mutableListOf<String>()
        val openPorts = raw.openPorts.map { it.port }.toSet()

        if (raw.isGateway) notes.add("Default network gateway")
        if (raw.isLocalDevice) notes.add("This Android device")

        if (cameraBrandHint != null) {
            notes.add("Possible $cameraBrandHint camera / doorbell")
        } else if (category == DeviceCategory.CAMERA) {
            notes.add("Possible CCTV / IP camera")
        }

        if (554 in openPorts) notes.add("RTSP port open (554)")
        if (8554 in openPorts) notes.add("Alternate RTSP port open (8554)")
        if (raw.onvifDetected) notes.add("ONVIF service observed")
        if (raw.ssdpInfo != null) notes.add("UPnP / SSDP advertised")

        val webTitle = raw.openPorts.firstNotNullOfOrNull { it.httpTitle }
        if (!webTitle.isNullOrBlank()) {
            notes.add("Web UI: $webTitle")
        } else if (!hasWebPort && (category == DeviceCategory.CAMERA || category == DeviceCategory.IOT)) {
            notes.add("No obvious web interface")
        }

        if (raw.mac != null && OuiDatabase.isLocallyAdministered(raw.mac)) {
            notes.add("Randomised / private MAC")
        }

        if (hasRtspPort && raw.rtspProbe != null) {
            when (raw.rtspProbe.status) {
                RtspCheckStatus.AUTH_REQUIRED -> notes.add("RTSP authentication enforced (401)")
                RtspCheckStatus.OPEN_NO_AUTH -> notes.add("RTSP root responded without auth")
                else -> Unit
            }
        }

        return notes.distinct()
    }

    private fun buildExposureFlags(
        raw: DeviceInfo,
        category: DeviceCategory,
        hasRtspPort: Boolean,
        networkContext: NetworkContextInfo?
    ): List<ExposureFlag> {
        val flags = mutableListOf<ExposureFlag>()
        val openPorts = raw.openPorts.map { it.port }.toSet()

        if (raw.rtspProbe?.status == RtspCheckStatus.OPEN_NO_AUTH) {
            flags.add(
                ExposureFlag(
                    title = "Unauthenticated RTSP Response",
                    detail = "RTSP DESCRIBE returned 200 OK without authentication on port ${raw.rtspProbe.port}.",
                    recommendation = "Enable RTSP password protection or disable RTSP in the camera settings, and isolate cameras on a Guest Wi-Fi or IoT VLAN.",
                    severity = ExposureSeverity.WARNING
                )
            )
        } else if (hasRtspPort) {
            flags.add(
                ExposureFlag(
                    title = "RTSP Stream Port Open on LAN",
                    detail = "Port ${if (554 in openPorts) 554 else 8554} is accepting connections on your local network.",
                    recommendation = "Verify RTSP authentication is enabled, disable RTSP if unused, and confirm this port is not forwarded on your router.",
                    severity = ExposureSeverity.REVIEW
                )
            )
        }

        if (23 in openPorts) {
            flags.add(
                ExposureFlag(
                    title = "Telnet Port Open (23)",
                    detail = "Unencrypted legacy Telnet service is reachable on TCP port 23.",
                    recommendation = "Disable Telnet in the device configuration and use SSH or HTTPS instead.",
                    severity = ExposureSeverity.WARNING
                )
            )
        }

        if (21 in openPorts) {
            flags.add(
                ExposureFlag(
                    title = "Unencrypted FTP Open (21)",
                    detail = "FTP transmits credentials and data in plaintext on the local network.",
                    recommendation = "Disable FTP if unused or switch to SFTP/FTPS.",
                    severity = ExposureSeverity.REVIEW
                )
            )
        }

        if (raw.ssdpInfo != null) {
            val isIgd = raw.ssdpInfo.deviceType?.contains("InternetGatewayDevice", ignoreCase = true) == true
            flags.add(
                ExposureFlag(
                    title = if (isIgd) "Router UPnP IGD Active" else "UPnP / SSDP Active",
                    detail = if (isIgd) {
                        "Your router is advertising UPnP Internet Gateway Device services, which allow LAN devices to request automatic port forwards."
                    } else {
                        "This device responds to SSDP/UPnP discovery on the LAN."
                    },
                    recommendation = if (isIgd) {
                        "Disable UPnP in your router administration panel unless specifically required, and review any active port-forwarding rules."
                    } else {
                        "Review your router's port-forwarding and UPnP mapping table to confirm this device has not exposed ports externally."
                    },
                    severity = ExposureSeverity.REVIEW
                )
            )
        }

        if ((80 in openPorts || 8080 in openPorts) && (raw.isGateway || category == DeviceCategory.CAMERA)) {
            val hasHttps = 443 in openPorts || 8443 in openPorts
            flags.add(
                ExposureFlag(
                    title = "Unencrypted HTTP Admin Port Open",
                    detail = "HTTP management port (${if (80 in openPorts) 80 else 8080}) is open on this ${if (raw.isGateway) "router" else "camera"}.",
                    recommendation = if (hasHttps) {
                        "Prefer the HTTPS administration URL and confirm remote WAN administration is disabled."
                    } else {
                        "Confirm this administration interface is strictly LAN-only and never forwarded externally."
                    },
                    severity = ExposureSeverity.INFO
                )
            )
        }

        if (3389 in openPorts) {
            flags.add(
                ExposureFlag(
                    title = "Remote Desktop (RDP) Open",
                    detail = "TCP port 3389 (RDP) is reachable on the local network.",
                    recommendation = "Confirm RDP is not port-forwarded to the internet and requires Network Level Authentication (NLA).",
                    severity = ExposureSeverity.REVIEW
                )
            )
        }

        if (445 in openPorts && !raw.isLocalDevice) {
            flags.add(
                ExposureFlag(
                    title = "SMB File Sharing Open (445)",
                    detail = "File-sharing port 445 is open on the LAN.",
                    recommendation = "Confirm SMBv1 is disabled, shares require authentication, and port 445 is never forwarded externally.",
                    severity = ExposureSeverity.INFO
                )
            )
        }

        if (raw.isGateway && networkContext?.wifiSecurityLabel != null) {
            val sec = networkContext.wifiSecurityLabel
            if (sec.contains("Open", ignoreCase = true) || sec.contains("WEP", ignoreCase = true)) {
                flags.add(
                    ExposureFlag(
                        title = "Weak Wi-Fi Security ($sec)",
                        detail = "Current Wi-Fi security mode does not provide strong modern encryption.",
                        recommendation = "Switch your router's Wi-Fi security to WPA3-Personal or WPA2-AES with a long unique passphrase.",
                        severity = ExposureSeverity.WARNING
                    )
                )
            }
        }

        return flags
    }

    /**
     * Comprehensive 15-item router checklist matching Section 06 specifications.
     */
    val routerChecklistTemplates: List<AuditChecklistItem> = listOf(
        AuditChecklistItem(
            id = "gw_admin_pass",
            title = "Unique administrator password configured",
            description = "Confirm the router login uses a strong, unique password not reused on any other service."
        ),
        AuditChecklistItem(
            id = "gw_factory_replaced",
            title = "Factory administrator password replaced",
            description = "Verify that any sticker or default factory router password has been changed."
        ),
        AuditChecklistItem(
            id = "gw_firmware",
            title = "Firmware reviewed and updated",
            description = "Check the router administration page for the latest security firmware and enable automatic updates where available."
        ),
        AuditChecklistItem(
            id = "gw_remote_mgmt",
            title = "Remote administration disabled where unnecessary",
            description = "Keep web, SSH, and Telnet administration restricted to the local LAN rather than accessible from the WAN."
        ),
        AuditChecklistItem(
            id = "gw_wifi_enc",
            title = "WPA2-AES or WPA3 configured",
            description = "Avoid Open, WEP, or legacy TKIP encryption; prefer WPA3-Personal or WPA2-AES with a long passphrase."
        ),
        AuditChecklistItem(
            id = "gw_wps",
            title = "WPS disabled where unnecessary",
            description = "Wi-Fi Protected Setup (PIN/push-button) introduces avoidable risk on many routers; disable if unused."
        ),
        AuditChecklistItem(
            id = "gw_upnp",
            title = "UPnP reviewed",
            description = "Disable Universal Plug and Play unless specifically needed so IoT devices cannot open WAN ports automatically."
        ),
        AuditChecklistItem(
            id = "gw_port_forwards",
            title = "Port forwarding rules reviewed",
            description = "Inspect manual port forwards and DMZ settings and remove any outdated or unintended external rules."
        ),
        AuditChecklistItem(
            id = "gw_guest_net",
            title = "Guest network configured where appropriate",
            description = "Provide a separate wireless SSID for visitors so they do not share credentials or LAN access with personal devices."
        ),
        AuditChecklistItem(
            id = "gw_guest_iso",
            title = "Guest network isolation reviewed",
            description = "Confirm AP/client isolation is enabled on the guest network so guests cannot reach your primary LAN."
        ),
        AuditChecklistItem(
            id = "gw_iot_sep",
            title = "IoT device separation reviewed",
            description = "Place CCTV cameras, smart plugs, and smart appliances on an isolated IoT VLAN or guest wireless network."
        ),
        AuditChecklistItem(
            id = "gw_dns",
            title = "DNS configuration reviewed",
            description = "Verify the router's upstream DNS servers are intentional (ISP or trusted encrypted resolver) and have not been altered."
        ),
        AuditChecklistItem(
            id = "gw_firewall",
            title = "Firewall configuration reviewed",
            description = "Ensure the router's built-in stateful IPv4/IPv6 firewall is enabled with unsolicited inbound connections blocked."
        ),
        AuditChecklistItem(
            id = "gw_backup",
            title = "Router configuration backup reviewed",
            description = "Keep an offline copy of known-good router settings in case a factory reset or replacement is required."
        ),
        AuditChecklistItem(
            id = "gw_isp_mgmt",
            title = "ISP management requirements reviewed",
            description = "Review TR-069 / CWMP or ISP remote-support settings on ISP-supplied gateways and understand what your provider manages."
        )
    )

    fun buildChecklist(
        category: DeviceCategory,
        cameraBrandHint: String?,
        checkedIds: Set<String>
    ): List<AuditChecklistItem> {
        val base = when {
            category == DeviceCategory.ROUTER || category == DeviceCategory.ACCESS_POINT || category == DeviceCategory.MESH_NODE ->
                routerChecklistTemplates
            cameraBrandHint.equals("Wyze", ignoreCase = true) -> listOf(
                AuditChecklistItem("wyze_firmware", "Wyze firmware up to date", "Open the Wyze app -> Account -> Firmware Update and verify this camera is current."),
                AuditChecklistItem("wyze_2fa", "Wyze account 2FA enabled", "Enable Two-Factor Authentication (authenticator app preferred) in Wyze Account Security."),
                AuditChecklistItem("wyze_password", "Unique Wyze account password", "Confirm a strong password not reused on any other website."),
                AuditChecklistItem("wyze_rtsp", "RTSP & privacy settings reviewed", "Disable RTSP if unused, or ensure strong unique RTSP credentials are set."),
                AuditChecklistItem("wyze_retention", "Recording retention & privacy zones reviewed", "Verify cloud/SD retention duration and disable unnecessary sharing."),
                AuditChecklistItem("wyze_isolation", "Isolated on Guest Wi-Fi or IoT VLAN", "Keep cameras separated from laptops, phones, and local NAS storage."),
                AuditChecklistItem("wyze_exposure", "No router port forwards / UPnP mappings", "Confirm no WAN port forwarding rules point to this camera IP.")
            )
            cameraBrandHint.equals("Ring", ignoreCase = true) -> listOf(
                AuditChecklistItem("ring_2fa", "Ring Two-Step Verification enabled", "Use an authenticator app in Ring Control Centre -> Account Verification."),
                AuditChecklistItem("ring_devices", "Authorised clients & shared users reviewed", "Remove unrecognised sessions or old shared users in Ring Control Centre."),
                AuditChecklistItem("ring_e2ee", "Firmware & video encryption reviewed", "Check Device Health in the Ring app and review Video End-to-End Encryption."),
                AuditChecklistItem("ring_retention", "Recording retention & privacy settings reviewed", "Review video storage periods, privacy zones, and linked accounts."),
                AuditChecklistItem("ring_isolation", "Isolated on Guest Wi-Fi or IoT VLAN", "Place doorbells and cameras on a dedicated IoT or guest wireless network."),
                AuditChecklistItem("ring_exposure", "No router port forwards / UPnP mappings", "Confirm this device is not exposed via router port forwarding or UPnP.")
            )
            category == DeviceCategory.CAMERA -> listOf(
                AuditChecklistItem("cam_creds", "Account security & unique passwords", "Replace any factory default camera, NVR, ONVIF, or RTSP passwords with unique passphrases."),
                AuditChecklistItem("cam_2fa", "Multifactor authentication enabled", "Enable MFA on any associated vendor cloud viewing account."),
                AuditChecklistItem("cam_firmware", "Camera firmware reviewed & updated", "Install the latest vendor security firmware for this camera."),
                AuditChecklistItem("cam_privacy", "Privacy & RTSP/ONVIF settings reviewed", "Disable unused streaming protocols and review camera privacy zones."),
                AuditChecklistItem("cam_retention", "Recording retention reviewed", "Confirm local SD/NVR or cloud retention length matches your privacy preferences."),
                AuditChecklistItem("cam_isolation", "Network separation configured", "Isolate CCTV cameras on a Guest Wi-Fi or IoT VLAN without LAN access to personal devices.")
            )
            category == DeviceCategory.SMART_TV || category == DeviceCategory.MEDIA -> listOf(
                AuditChecklistItem("tv_firmware", "Television firmware up to date", "Check system settings for the latest security and OS updates."),
                AuditChecklistItem("tv_ads", "Advertising & tracking preferences reviewed", "Opt out of personalised advertising IDs and interest-based ad tracking."),
                AuditChecklistItem("tv_voice", "Voice assistant & microphone settings reviewed", "Disable always-listening microphones or remote voice recording if unused."),
                AuditChecklistItem("tv_acr", "Automatic Content Recognition (ACR) reviewed", "Review and disable viewing-data / ACR telemetry options in privacy settings."),
                AuditChecklistItem("tv_isolation", "Network separation considered", "Consider placing media devices on an IoT network if local casting is not required.")
            )
            category == DeviceCategory.COMPUTER || category == DeviceCategory.LAPTOP || category == DeviceCategory.DESKTOP -> listOf(
                AuditChecklistItem("pc_os", "Operating system updates current", "Verify automatic OS and browser security patches are enabled and up to date."),
                AuditChecklistItem("pc_firewall", "Host firewall status reviewed", "Ensure the built-in OS firewall is enabled and set to Private/Public appropriately."),
                AuditChecklistItem("pc_backup", "Backup configuration reviewed", "Verify regular encrypted backups are running and tested."),
                AuditChecklistItem("pc_sharing", "File-sharing & remote access reviewed", "Disable unused SMB shares, SSH, or RDP services and enforce strong account credentials.")
            )
            category == DeviceCategory.IOT || category == DeviceCategory.SMART_APPLIANCE || category == DeviceCategory.SMART_SPEAKER -> listOf(
                AuditChecklistItem("iot_account", "Vendor account security & 2FA", "Use a unique account password and enable multifactor authentication where supported."),
                AuditChecklistItem("iot_firmware", "Device firmware up to date", "Check the companion app for firmware updates."),
                AuditChecklistItem("iot_cloud", "Unnecessary cloud integrations removed", "Revoke unused third-party skills, webhooks, or voice-assistant links."),
                AuditChecklistItem("iot_isolation", "Network separation configured", "Place smart-home appliances on a Guest Wi-Fi or IoT VLAN.")
            )
            category == DeviceCategory.NAS_OR_SERVER -> listOf(
                AuditChecklistItem("nas_firmware", "NAS OS & packages updated", "Apply security updates promptly and remove unused add-on packages."),
                AuditChecklistItem("nas_2fa", "Admin 2FA & default admin disabled", "Disable generic default admin accounts and enforce 2FA for administrative logins."),
                AuditChecklistItem("nas_exposure", "LAN-only access (no WAN exposure)", "Avoid exposing SMB or admin ports directly to the internet; use a VPN if remote access is required."),
                AuditChecklistItem("nas_backup", "3-2-1 backup & snapshots reviewed", "Confirm immutable snapshots or offline encrypted backups protect against data loss.")
            )
            else -> listOf(
                AuditChecklistItem("host_firmware", "OS / firmware up to date", "Confirm security patches and firmware updates are applied."),
                AuditChecklistItem("host_password", "Strong unique credentials & 2FA", "Verify default logins are removed and MFA is enabled where supported."),
                AuditChecklistItem("host_ports", "Open LAN services reviewed", "Disable unused ports or legacy protocols (Telnet, FTP, unnecessary UPnP)."),
                AuditChecklistItem("host_isolation", "Appropriate network segment", "Confirm this device belongs on the current network segment.")
            )
        }

        return base.map { item -> item.copy(checked = item.id in checkedIds) }
    }

    fun sortDevices(
        devices: List<DeviceInfo>,
        sortOption: DeviceSortOption = DeviceSortOption.DEFAULT
    ): List<DeviceInfo> {
        return when (sortOption) {
            DeviceSortOption.DEFAULT -> devices.sortedWith(
                compareByDescending<DeviceInfo> { it.isFavorite }
                    .thenByDescending { it.isGateway }
                    .thenBy { it.trust == TrustClassification.RETIRED }
                    .thenByDescending { it.category == DeviceCategory.CAMERA }
                    .thenByDescending { it.needsReview }
                    .thenBy { SubnetMath.ipv4ToInt(it.ip)?.toUInt() ?: UInt.MAX_VALUE }
            )
            DeviceSortOption.IP -> devices.sortedWith(
                compareBy<DeviceInfo> { SubnetMath.ipv4ToInt(it.ip)?.toUInt() ?: UInt.MAX_VALUE }
            )
            DeviceSortOption.NAME -> devices.sortedBy { it.displayName.lowercase() }
            DeviceSortOption.TRUST -> devices.sortedWith(
                compareBy<DeviceInfo> { trustSortRank(it.trust) }
                    .thenBy { it.displayName.lowercase() }
            )
            DeviceSortOption.CATEGORY -> devices.sortedWith(
                compareBy<DeviceInfo> { it.category.displayLabel }
                    .thenBy { it.displayName.lowercase() }
            )
            DeviceSortOption.LAST_SEEN -> devices.sortedByDescending { it.lastSeenEpochMs }
        }
    }

    private fun trustSortRank(trust: TrustClassification): Int = when (trust) {
        TrustClassification.REQUIRES_REVIEW -> 0
        TrustClassification.UNKNOWN -> 1
        TrustClassification.GUEST -> 2
        TrustClassification.TRUSTED -> 3
        TrustClassification.RETIRED -> 4
    }

    fun stableDeviceKey(ip: String, mac: String?): String {
        return mac?.uppercase()?.takeIf { it.isNotBlank() } ?: ip
    }
}
