package com.lanaudit.app.data

import com.lanaudit.app.model.DeviceCategory

data class OuiEntry(
    val vendor: String,
    val categoryHint: DeviceCategory = DeviceCategory.UNKNOWN,
    val cameraBrandHint: String? = null
)

data class OuiDatabaseMetadata(
    val source: String,
    val licence: String,
    val version: String,
    val date: String,
    val attribution: String,
    val entryCount: Int
)

/**
 * Offline IEEE registry with curated hints for some device categories.
 * Matching here is local. [online] holds answers from the separate, switchable manufacturer search
 * (MakerSearch), which fills gaps and never sends a full MAC address. OUI indicates the network interface manufacturer and does not
 * guarantee an exact end-product model.
 */
object OuiDatabase {

    private val entries: Map<String, OuiEntry> = buildMap {
        fun add(
            vendor: String,
            category: DeviceCategory = DeviceCategory.UNKNOWN,
            cameraBrand: String? = null,
            vararg prefixes: String
        ) {
            val entry = OuiEntry(vendor, category, cameraBrand)
            for (prefix in prefixes) {
                put(normalizePrefix(prefix), entry)
            }
        }

        // CCTV Cameras & Smart Doorbells
        add("Wyze Labs", DeviceCategory.CAMERA, "Wyze", "2C:AA:8E", "7C:78:B2", "D0:3F:27", "80:48:2C", "A4:DA:22")
        add(
            "Ring (Amazon)",
            DeviceCategory.CAMERA,
            "Ring",
            "54:E0:19", "34:3E:A4", "B0:09:DA", "9C:76:13", "90:48:6C", "0C:47:C9", "64:9A:63", "24:2B:D6", "C4:DB:AD"
        )
        add("Reolink", DeviceCategory.CAMERA, "Reolink", "EC:71:DB")
        add("Eufy / Anker", DeviceCategory.CAMERA, "Eufy", "8C:85:80", "98:8E:79", "E4:AA:EC", "04:17:B6")
        add("Arlo Technologies", DeviceCategory.CAMERA, "Arlo", "A4:11:62", "9C:3D:CF", "CC:40:D0", "28:80:88")
        add("Blink (Immedia)", DeviceCategory.CAMERA, "Blink", "F4:B8:5E", "B8:5F:98", "3C:A0:70")
        add(
            "Hikvision",
            DeviceCategory.CAMERA,
            "Hikvision",
            "4C:BD:8F", "54:C4:15", "C0:56:E3", "44:19:B6", "28:57:BE",
            "BC:AD:28", "A4:14:37", "C4:2F:90", "B4:A3:82", "18:68:CB", "E0:CA:3C"
        )
        add(
            "Dahua Technology",
            DeviceCategory.CAMERA,
            "Dahua",
            "3C:EF:8C", "A0:BD:1D", "E0:50:8B", "4C:11:BF", "90:02:A9", "B4:4C:3B", "14:A7:8B", "D4:43:0E"
        )
        add("Axis Communications", DeviceCategory.CAMERA, "Axis", "00:40:8C", "AC:CC:8E", "B8:A4:4F", "E8:27:25")
        add("Amcrest", DeviceCategory.CAMERA, "Amcrest", "9C:8E:CD")
        add("Foscam", DeviceCategory.CAMERA, "Foscam", "C4:D6:55", "00:62:6E", "E8:AB:FA")
        add("Uniview", DeviceCategory.CAMERA, "Uniview", "48:EA:63", "6C:F1:7E")
        add("Hanwha / Wisenet", DeviceCategory.CAMERA, "Hanwha", "00:16:6C", "E4:30:22")
        add("Lorex / FLIR", DeviceCategory.CAMERA, "Lorex", "00:40:7F", "00:1B:86")

        // Routers, Gateways, Access Points & Mesh Nodes
        add(
            "TP-Link",
            DeviceCategory.ROUTER,
            null,
            "50:C7:BF", "B0:BE:76", "98:DA:C4", "C0:06:C3", "D8:0D:17", "EC:08:6B", "F4:F2:6D",
            "60:32:B1", "54:AF:97", "1C:3B:F3", "3C:84:6A", "78:8C:B5", "A8:42:A1", "C4:E9:84",
            "14:EB:B6", "6C:5A:B0", "B0:A7:B9", "30:DE:4B", "00:31:92", "E8:48:B8", "9C:A2:F4", "34:60:F9"
        )
        add(
            "ASUS",
            DeviceCategory.ROUTER,
            null,
            "04:D4:C4", "08:60:6E", "10:BF:48", "1C:87:2C", "2C:4D:54", "38:D5:47", "50:46:5D",
            "60:45:CB", "74:D0:2B", "AC:9E:17", "B0:6E:BF", "D4:5D:64", "F0:2F:74", "04:42:1A",
            "24:4B:FE", "FC:34:97", "7C:10:C9"
        )
        add(
            "NETGEAR",
            DeviceCategory.ROUTER,
            null,
            "C0:3F:0E", "A0:40:A0", "B0:39:56", "E0:46:9A", "44:94:FC", "20:4E:7F", "08:36:C9",
            "28:C6:8E", "84:1B:5E", "10:0C:6B", "6C:B0:CE", "A4:2B:8C", "E4:F4:C6"
        )
        add(
            "Ubiquiti",
            DeviceCategory.ACCESS_POINT,
            null,
            "FC:EC:DA", "78:8A:20", "80:2A:A8", "44:D9:E7", "24:5A:4C", "68:D7:9A", "74:83:C2",
            "B4:FB:E4", "E0:63:DA", "F0:9F:C2", "04:18:D6", "18:E8:29", "70:A7:41", "D0:21:F9", "60:22:32"
        )
        add(
            "Linksys",
            DeviceCategory.ROUTER,
            null,
            "00:18:39", "00:25:9C", "20:AA:4B", "58:EF:68", "60:38:E0", "C0:56:27", "E8:9F:80",
            "14:91:82", "30:23:03", "C4:41:1E"
        )
        add(
            "eero",
            DeviceCategory.MESH_NODE,
            null,
            "40:8D:5C", "50:14:79", "68:4A:76", "78:D6:DC", "B4:2E:99", "E8:E7:32", "F0:B0:40", "90:09:17"
        )
        add("D-Link", DeviceCategory.ROUTER, null, "00:1B:11", "1C:7E:E5", "28:10:7B", "B8:A3:86", "C8:BE:19", "F0:7D:68", "14:D6:4D", "C0:A0:BB", "78:54:2E")
        add("MikroTik", DeviceCategory.ROUTER, null, "4C:5E:0C", "64:D1:54", "74:4D:28", "B8:69:F4", "CC:2D:E0", "D4:CA:6D", "E4:8D:8C", "DC:2C:6E", "48:8F:5A", "18:FD:74")
        add("ARRIS / Motorola", DeviceCategory.ROUTER, null, "00:1D:D4", "34:38:B7", "5C:B0:66", "88:F7:C7", "AC:B3:13", "D4:0A:A9", "20:3D:66", "B0:77:AC")
        add("Technicolor", DeviceCategory.ROUTER, null, "10:13:31", "58:98:35", "A4:B1:E9", "C4:EA:1D", "80:C6:AB")
        add("Sagemcom", DeviceCategory.ROUTER, null, "04:70:56", "34:8A:AE", "68:15:90", "A0:1B:29", "E8:AD:A6", "D0:84:B0")
        add("BT / Arcadyan", DeviceCategory.ROUTER, null, "00:1A:2A", "74:31:70", "88:03:55", "E4:F4:C6", "00:26:4D", "94:6A:B0")
        add("Sky / Virgin Media Hub", DeviceCategory.ROUTER, null, "C0:3E:0F", "7C:4C:A5", "90:21:06", "AC:F8:CC")
        add("AVM (FRITZ!Box)", DeviceCategory.ROUTER, null, "00:04:0E", "34:31:C4", "44:4E:6D", "98:9B:CB", "CC:CE:1E", "DC:39:6F")
        add("Actiontec", DeviceCategory.ROUTER, null, "00:24:7B", "20:76:00", "70:F1:96")
        add("Nokia", DeviceCategory.ROUTER, null, "28:C0:DA", "84:26:2B", "B0:AC:D2")
        add("Cisco / Meraki", DeviceCategory.ROUTER, null, "00:18:0A", "0C:8D:DB", "34:56:FE", "88:15:44", "E0:CB:BC")
        add("GL.iNet", DeviceCategory.ROUTER, null, "94:83:C4")
        add("Huawei", DeviceCategory.UNKNOWN, null, "00:E0:FC", "48:46:FB", "70:72:3C", "CC:A2:23")
        add("ZTE", DeviceCategory.ROUTER, null, "54:22:F8", "74:A7:8E", "DC:02:8E")
        add("ZyXEL", DeviceCategory.ROUTER, null, "00:13:49", "00:19:CB", "50:67:F0", "B0:B2:DC", "CC:5D:4E")
        add("DrayTek", DeviceCategory.ROUTER, null, "00:50:7F", "00:1D:AA", "14:49:BC")

        // Smart Home, Speakers & IoT
        add(
            "Google / Nest",
            DeviceCategory.SMART_SPEAKER,
            null,
            "F4:F5:D8", "54:60:09", "18:B4:30", "64:16:66", "D8:EB:46", "3C:5A:B4",
            "48:D6:D5", "A4:77:33", "E4:F0:42", "30:FD:38", "7C:D9:5C", "20:DF:B9"
        )
        add(
            "Amazon",
            DeviceCategory.SMART_SPEAKER,
            null,
            "44:65:0D", "FC:65:DE", "74:C2:46", "68:54:FD", "18:74:2E", "50:DC:E7",
            "A0:02:DC", "38:F7:3D", "40:B4:CD", "84:D6:D0"
        )
        add(
            "Espressif (IoT)",
            DeviceCategory.IOT,
            null,
            "24:0A:C4", "30:AE:A4", "84:CC:A8", "A4:CF:12", "B4:E6:2D", "CC:50:E3",
            "DC:4F:22", "EC:FA:BC", "7C:9E:BD", "40:F5:20", "94:B9:7E", "E8:DB:84",
            "C8:C9:A3", "34:85:18", "08:3A:F2"
        )
        add("Tuya Smart", DeviceCategory.IOT, null, "10:D5:61", "D8:1F:12", "50:8A:06", "70:89:76", "84:E3:42")
        add("Philips Hue / Signify", DeviceCategory.IOT, null, "00:17:88", "EC:B5:FA")
        add("Ecobee", DeviceCategory.SMART_APPLIANCE, null, "44:61:32")
        add("Hive / Centrica", DeviceCategory.SMART_APPLIANCE, null, "00:1E:5E", "B4:E6:2A")
        add("Shelly / Allterco", DeviceCategory.IOT, null, "E8:68:E7", "C4:5B:BE", "A8:03:2A")
        add("Xiaomi / Aqara", DeviceCategory.IOT, null, "28:6C:07", "34:CE:00", "50:EC:50", "64:90:C1", "78:11:DC", "54:EF:44", "04:CF:8C")
        add("Meross", DeviceCategory.IOT, null, "48:E1:E9")
        add("Chamberlain / myQ", DeviceCategory.SMART_APPLIANCE, null, "64:52:99")
        add("Dyson", DeviceCategory.SMART_APPLIANCE, null, "C8:FF:77")
        add("iRobot", DeviceCategory.SMART_APPLIANCE, null, "50:14:79", "80:A5:89")

        // Smart TVs, Media & Games Consoles
        add("Roku", DeviceCategory.SMART_TV, null, "B8:3E:59", "D8:31:34", "AC:3A:7A", "84:EA:ED", "DC:3A:5E", "C8:3A:6B")
        add("Sonos", DeviceCategory.SMART_SPEAKER, null, "00:0E:58", "34:7E:5C", "48:A6:B8", "5C:AA:FD", "78:28:CA", "B8:E9:37", "94:9F:3E")
        add("LG Electronics", DeviceCategory.SMART_TV, null, "00:1E:75", "14:C9:13", "38:8C:50", "58:A2:B5", "A8:23:FE", "CC:2D:8C")
        add("Hisense / TCL", DeviceCategory.SMART_TV, null, "18:82:19", "40:CD:7A", "8C:C8:4B", "BC:83:A7")
        add("Sony", DeviceCategory.GAMES_CONSOLE, null, "00:1D:BA", "30:52:CB", "78:C8:81", "AC:9B:0A", "FC:0F:E6", "28:3F:69")
        add("Nintendo", DeviceCategory.GAMES_CONSOLE, null, "00:1F:32", "58:2F:40", "7C:BB:8A", "98:B6:E9", "B8:AE:6E", "DC:68:EB")
        add("Valve (Steam Deck)", DeviceCategory.GAMES_CONSOLE, null, "E0:51:D8")

        // NAS & Servers
        add("Synology", DeviceCategory.NAS_OR_SERVER, null, "00:11:32", "90:09:D0")
        add("QNAP", DeviceCategory.NAS_OR_SERVER, null, "00:08:9B", "24:5E:BE")
        add("Western Digital", DeviceCategory.NAS_OR_SERVER, null, "00:90:A9", "00:14:EE")
        add("Raspberry Pi", DeviceCategory.NAS_OR_SERVER, null, "B8:27:EB", "DC:A6:32", "E4:5F:01", "D8:3A:DD", "2C:CF:67")
        add("Proxmox / QEMU", DeviceCategory.NAS_OR_SERVER, null, "52:54:00")

        // Printers
        add("HP", DeviceCategory.PRINTER, null, "00:1E:0B", "10:60:4B", "3C:D9:2B", "6C:3B:E5", "94:57:A5", "D4:C9:EF")
        add("Brother", DeviceCategory.PRINTER, null, "00:1B:A9", "30:05:5C", "54:13:79", "B4:22:00")
        add("Epson", DeviceCategory.PRINTER, null, "00:00:48", "00:26:AB", "44:D2:44", "64:EB:8C", "A4:D7:3C")
        add("Canon", DeviceCategory.PRINTER, null, "00:1E:8F", "18:0C:AC", "88:87:17", "F4:81:39")

        // Smartphones, Tablets & Computers
        add(
            "Apple",
            DeviceCategory.SMARTPHONE,
            null,
            "00:1C:B3", "04:0C:CE", "14:10:9F", "28:CF:E9", "3C:15:C2", "40:A6:D9", "54:26:96",
            "68:AB:1E", "7C:D1:C3", "88:66:A5", "A4:83:E7", "BC:52:B7", "D0:23:DB", "E0:AC:CB",
            "F0:18:98", "F4:5C:89", "AC:BC:32", "DC:A9:04"
        )
        add(
            "Samsung",
            DeviceCategory.SMARTPHONE,
            null,
            "00:1A:8A", "10:1D:C0", "24:4B:81", "34:23:BA", "50:CC:F8", "68:EB:AE", "84:25:DB",
            "9C:E6:E7", "B4:EF:39", "CC:07:AB", "E4:92:FB", "F4:09:D8", "A0:82:1F"
        )
        add("Xiaomi", DeviceCategory.SMARTPHONE, null, "18:59:36", "34:80:B3", "64:CC:2E", "7C:1D:D9", "98:FA:E3", "C4:0B:CB", "F0:B4:29")
        add("OnePlus / OPPO", DeviceCategory.SMARTPHONE, null, "94:65:2D", "A0:91:69", "C0:EE:FB", "E8:B4:C8")
        add("Motorola Mobility", DeviceCategory.SMARTPHONE, null, "1C:56:FE", "60:BE:B5", "80:6C:1B", "CC:C3:EA")
        add(
            "Intel",
            DeviceCategory.LAPTOP,
            null,
            "00:1B:21", "18:56:80", "3C:A9:F4", "48:51:B7", "60:57:18", "7C:B0:C2",
            "8C:EC:4B", "A4:4C:C8", "B4:B6:86", "DC:53:60", "E8:B1:FC", "F8:63:3F"
        )
        add("Dell", DeviceCategory.LAPTOP, null, "00:14:22", "18:03:73", "34:17:EB", "54:9F:35", "B8:CA:3A", "F8:BC:12")
        add("Lenovo", DeviceCategory.LAPTOP, null, "00:21:86", "28:D2:44", "54:EE:75", "8C:16:45", "C8:5B:76")
        add("Microsoft", DeviceCategory.COMPUTER, null, "00:50:F2", "28:18:78", "50:1A:C5", "7C:1E:52", "C8:3F:26", "D8:E2:DF")
        add("Realtek", DeviceCategory.COMPUTER, null, "00:E0:4C", "74:DA:38")
        add("ASRock / Gigabyte / MSI", DeviceCategory.DESKTOP, null, "70:85:C2", "B4:2E:99", "D8:CB:8A", "4C:CC:6A")
    }

    // One immutable registry per process. All keys are IEEE assignments, never client records.
    private val registry by lazy {
        val result = HashMap<String, String>(80000)
        OuiDatabase::class.java.getResourceAsStream("/lan-vendors.tsv")?.bufferedReader()?.useLines { lines ->
            for (line in lines) {
                val pos = line.indexOf('\t')
                if (pos > 0) result[line.substring(0, pos)] = line.substring(pos + 1)
            }
        }
        result
    }

    val metadata: OuiDatabaseMetadata by lazy {
        OuiDatabaseMetadata(
            source = "IEEE Registration Authority MA-L, MA-M, MA-S and IAB",
            licence = "Public assignment facts from the IEEE Registration Authority",
            version = "4.9.6-offline",
            date = "2026-12",
            attribution = "IEEE Registration Authority public assignments. Identifies the adapter registrant, which may differ from the product brand.",
            entryCount = registry.size
        )
    }

    /** Answers from the online manufacturer search, keyed by the prefix that was sent. */
    @Volatile
    var online: Map<String, com.lanaudit.app.model.OnlineMaker> = emptyMap()

    /** True when IEEE splits this 6-character range between several makers, so a longer prefix is needed. */
    fun isSharedRange(prefix6: String): Boolean =
        prefix6 in sharedRanges || isRegistryPlaceholder(registry[prefix6]) || isRegistryPlaceholder(online[prefix6]?.maker)

    private val sharedRanges by lazy { registry.keys.filter { it.length > 6 }.mapTo(HashSet()) { it.take(6) } }

    fun isRegistryPlaceholder(owner: String?): Boolean =
        owner?.startsWith("IEEE Registration Authority", true) == true

    /** True when the built-in offline IEEE registry (`lan-vendors.tsv`) already resolves this MAC. */
    fun hasBuiltIn(mac: String?): Boolean {
        val hex = normalizeMac(mac ?: return false)?.replace(":", "") ?: return false
        if ((hex.take(2).toInt(16) and 3) != 0 || hex == "000000000000") return false
        val owner = registry[hex.take(9)] ?: registry[hex.take(7)]
            ?: registry[hex.take(6)]?.takeUnless { isRegistryPlaceholder(it) }
        return owner != null
    }

    /** What the online search said about this address, or null if it has not been searched. */
    fun onlineAnswer(mac: String?): com.lanaudit.app.model.OnlineMaker? {
        val hex = normalizeMac(mac ?: return null)?.replace(":", "") ?: return null
        return online[hex.take(9)] ?: online[hex.take(6)]?.takeUnless { isRegistryPlaceholder(it.maker) }
    }

    /**
     * Maker of a Wi-Fi access point. Many routers make extra network addresses by setting the "private" bit on
     * their real one, so the original maker can be worked out by clearing it. The flag is true for that guess.
     */
    fun accessPointMaker(bssid: String?): Pair<String, Boolean>? {
        val mac = normalizeMac(bssid ?: return null) ?: return null
        if (!isLocallyAdministered(mac)) return lookup(mac)?.vendor?.let { it to false }
        return lookup(accessPointBase(mac))?.vendor?.let { it to true }
    }

    fun accessPointBase(bssid: String): String? {
        val mac = normalizeMac(bssid) ?: return null
        if (!isLocallyAdministered(mac)) return mac
        return "%02X".format(mac.take(2).toInt(16) and 0xFD) + mac.drop(2)
    }

    /** Pre-warms the offline IEEE vendor registry off the main thread at app startup. */
    fun prewarm() {
        registry.size
    }

    fun lookup(mac: String?): OuiEntry? {
        val normal = normalizeMac(mac ?: return null) ?: return null
        if (isLocallyAdministered(normal)) return OuiEntry("Private / Randomised MAC")
        val hex = normal.replace(":", "")
        if ((hex.take(2).toInt(16) and 1) != 0 || hex == "000000000000") return null
        val hint = entries[normal.take(8)]
        val owner = registry[hex.take(9)] ?: registry[hex.take(7)]
            ?: registry[hex.take(6)]?.takeUnless { isRegistryPlaceholder(it) }
            ?: onlineAnswer(normal)?.maker
            ?: return if (registry.isEmpty()) hint else null
        val name = owner.lowercase()
        val base = when {
            name.startsWith("tp-link") || name.startsWith("tplink") -> OuiEntry("TP-Link")
            name.startsWith("huawei ") -> OuiEntry("Huawei")
            name.startsWith("wyze labs") -> OuiEntry("Wyze Labs", DeviceCategory.CAMERA, "Wyze")
            name == "ring llc" || name.startsWith("ring of security") -> OuiEntry("Ring (Amazon)", DeviceCategory.CAMERA, "Ring")
            name.startsWith("amazon ") || name.startsWith("amazon.") -> OuiEntry("Amazon")
            name.startsWith("apple,") || name.startsWith("apple ") -> OuiEntry("Apple")
            name.startsWith("samsung electronics") -> OuiEntry("Samsung")
            name.startsWith("xiaomi ") -> OuiEntry("Xiaomi")
            name.startsWith("intel ") -> OuiEntry("Intel")
            else -> OuiEntry(owner)
        }
        // Preserve curated camera-brand hints (e.g. Eufy/Anker, Blink/Immedia, Lorex/FLIR, Hikvision, Dahua)
        // even when the IEEE legal registrant string differs from the consumer camera brand name.
        // The manufacturer shown stays the registered one; the brand hint only marks a possible camera.
        return if (base.cameraBrandHint == null && hint?.cameraBrandHint != null) {
            base.copy(
                categoryHint = hint.categoryHint,
                cameraBrandHint = hint.cameraBrandHint
            )
        } else {
            base
        }
    }

    fun isLocallyAdministered(mac: String): Boolean {
        val cleaned = mac.trim().replace("-", ":").uppercase()
        val firstOctet = cleaned.split(":").firstOrNull()?.toIntOrNull(16) ?: return false
        return (firstOctet and 0x02) != 0 && (firstOctet and 0x01) == 0
    }

    fun normalizeMac(mac: String): String? {
        val hex = mac.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        if (hex.length != 12) return null
        return hex.chunked(2).joinToString(":")
    }

    private fun normalizePrefix(input: String): String {
        val hex = input.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        if (hex.length < 6) return ""
        return "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}"
    }
}
