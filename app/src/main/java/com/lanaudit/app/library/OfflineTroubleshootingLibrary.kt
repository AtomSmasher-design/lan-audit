package com.lanaudit.app.library

data class TroubleshootingArticle(
    val id: String,
    val title: String,
    val category: String,
    val symptoms: List<String>,
    val probableCauses: List<String>,
    val verificationSteps: List<String>,
    val safeCorrectiveActions: List<String>,
    val whenToContactSupport: String
)

/**
 * Searchable, entirely offline 26-article defensive technical reference library (v4 Section 4I).
 * Written in British English. Neutral and publication-safe; never fabricates manufacturer procedures.
 */
object OfflineTroubleshootingLibrary {

    val articles: List<TroubleshootingArticle> = listOf(
        TroubleshootingArticle(
            id = "wifi_no_internet",
            title = "Wi-Fi Connected Without Internet",
            category = "Connectivity",
            symptoms = listOf("Wi-Fi icon shows an exclamation mark or 'Connected without internet'.", "Local router page loads, but websites do not."),
            probableCauses = listOf("Upstream broadband / ONT sync loss.", "DNS resolution failure or strict Private DNS outage.", "Active VPN tunnel or router kill-switch blocking traffic.", "Captive portal login awaiting acceptance."),
            verificationSteps = listOf("Run 'Diagnose My Connection' in LAN Audit to separate local gateway health from upstream failure.", "Check whether another device on the same Wi-Fi also lacks internet.", "Inspect the WAN / Internet / PON LEDs on your router and ONT."),
            safeCorrectiveActions = listOf("If a captive portal is detected, complete sign-in via browser.", "Temporarily switch Android Private DNS to Automatic to test DNS resolution.", "If a VPN kill switch is active, reconnect to a working VPN location.", "Wait 2 minutes, then restart the router only if all devices are offline."),
            whenToContactSupport = "Contact your ISP if your local gateway responds cleanly across devices while the ONT/modem WAN indicator shows a line fault or prolonged red/flashing status."
        ),
        TroubleshootingArticle(
            id = "slow_wifi",
            title = "Slow Wi-Fi Performance",
            category = "Wi-Fi",
            symptoms = listOf("Web pages buffer or video calls drop quality while connected to Wi-Fi.", "Negotiated link speed is much lower than usual."),
            probableCauses = listOf("Weak signal strength (below -72 dBm) forcing lower Wi-Fi modulation rates.", "Congested 2.4 GHz channel shared with neighbouring access points.", "Background cloud uploads (backups or CCTV streams) saturating upload bandwidth."),
            verificationSteps = listOf("Open Wi-Fi Performance Lab to check live RSSI, band (2.4 GHz vs 5 GHz), and channel congestion.", "Compare link speed near the router versus in the affected room.", "Remember: Wi-Fi link speed is the local wireless PHY rate, not your broadband internet speed."),
            safeCorrectiveActions = listOf("Use 5 GHz in rooms near the router for higher throughput and cleaner channels.", "Select a non-overlapping 2.4 GHz channel (1, 6, or 11) in your router settings if congested.", "Elevate the router away from metal cabinets, thick walls, and microwave ovens."),
            whenToContactSupport = "Contact your ISP if a wired Ethernet test directly into the router is also well below your minimum guaranteed speed."
        ),
        TroubleshootingArticle(
            id = "intermittent_drops",
            title = "Intermittent Disconnections",
            category = "Connectivity",
            symptoms = listOf("Brief dropouts lasting seconds to minutes before reconnecting automatically.", "Video calls freeze or VPN tunnels repeatedly re-handshake."),
            probableCauses = listOf("Marginal Wi-Fi signal causing repeated roaming between 2.4 GHz and 5 GHz or mesh nodes.", "Router thermal throttling or unstable power supply.", "Intermittent upstream broadband line errors or micro-outages."),
            verificationSteps = listOf("Enable Passive Network Monitoring in LAN Audit to log exact outage timestamps and durations.", "Check Gateway Latency & Jitter in Wi-Fi Lab for local packet loss.", "Review Roaming History to see if your phone is bouncing between BSSIDs."),
            safeCorrectiveActions = listOf("Ensure router vents are unobstructed and cables are seated firmly.", "Check whether drops coincide with a single room (wireless issue) or affect wired devices too (router/ISP issue).", "Export the Broadband Reliability Report once several events are captured."),
            whenToContactSupport = "Share your exported timestamped outage log with your ISP if drops also affect wired equipment or coincide with ONT/modem resyncs."
        ),
        TroubleshootingArticle(
            id = "weak_signal",
            title = "Weak Wi-Fi Signal & Dead Zones",
            category = "Wi-Fi",
            symptoms = listOf("Signal consistently weaker than -75 dBm in bedrooms, study, or garden.", "Frequent drops back to mobile data."),
            probableCauses = listOf("Distance and solid brick, foil-backed insulation, or concrete floors attenuating 5 GHz.", "Router tucked inside a cupboard, behind a TV, or at one extreme edge of the home."),
            verificationSteps = listOf("Run a Room-by-Room Wi-Fi Survey in LAN Audit and map each room on a floor plan.", "Measure signal with the router in its current position before making changes so you can compare objectively."),
            safeCorrectiveActions = listOf("Move the router to a central, open, elevated position if cabling permits.", "Use Ethernet backhaul to add a dedicated access point in the weak wing of the property.", "Repeat the survey under a new router-position label to confirm improvement."),
            whenToContactSupport = "Contact your equipment manufacturer if signal is weak even 2 metres away with clear line of sight (possible damaged internal antenna or radio fault)."
        ),
        TroubleshootingArticle(
            id = "dns_problems",
            title = "DNS Resolution Problems",
            category = "DNS & Privacy",
            symptoms = listOf("Browser reports 'DNS_PROBE_FINISHED_NXDOMAIN' or 'Server IP address could not be found'.", "IP addresses respond locally, but domain names fail to resolve."),
            probableCauses = listOf("Invalid or unreachable Private DNS hostname.", "Upstream ISP DNS resolver outage.", "Router DNS forwarder stuck after a WAN IP change."),
            verificationSteps = listOf("Open Privacy & DNS Centre to inspect configured DNS servers and Android Private DNS state.", "Compare active DNS servers against your Trusted Network Baseline.", "Optionally run the explicit DNS Resolution diagnostic."),
            safeCorrectiveActions = listOf("Verify spelling of any custom Private DNS hostname (e.g. a DoT hostname, not an IP address unless supported).", "Test switching Private DNS temporarily to Automatic.", "Restart the router's DNS service or update router WAN DNS to a reputable resolver."),
            whenToContactSupport = "Contact your ISP if their default DNS servers fail across multiple devices while third-party encrypted DNS works immediately."
        ),
        TroubleshootingArticle(
            id = "captive_portals",
            title = "Captive Portals (Hotels, Trains & Public Wi-Fi)",
            category = "Connectivity",
            symptoms = listOf("Android displays 'Sign in to Wi-Fi network'.", "HTTPS websites show certificate warnings or time out before portal login."),
            probableCauses = listOf("Guest network intercepts DNS/HTTP until terms are accepted or a voucher is entered.", "Strict Private DNS or an active Always-On VPN blocking the portal redirect."),
            verificationSteps = listOf("Check Android Validation / Captive Portal status in Connection Fault Finder.", "Confirm whether the portal login page opens in Android's captive portal viewer."),
            safeCorrectiveActions = listOf("Temporarily pause Always-On VPN ONLY long enough to accept the captive portal splash page, then immediately re-enable your VPN.", "Never reuse personal passwords on public Wi-Fi portals.", "Consider using a dedicated travel router in repeater mode to isolate your devices."),
            whenToContactSupport = "Ask the venue front desk or network operator if the portal page never loads or rejects valid guest access codes."
        ),
        TroubleshootingArticle(
            id = "router_restart",
            title = "Router Restart Considerations",
            category = "Maintenance",
            symptoms = listOf("Multiple unrelated devices lose connectivity or DHCP stops handing out addresses.", "Router admin interface becomes unresponsive."),
            probableCauses = listOf("Memory exhaustion in router firmware after long uptime.", "Stalled PPPoE/DHCP WAN renewal after upstream ISP maintenance."),
            verificationSteps = listOf("Check whether the problem affects more than one device before restarting.", "Note the exact LED states on the router and ONT first — they disappear after reboot."),
            safeCorrectiveActions = listOf("Prefer a clean reboot from the router admin interface over pulling the power plug.", "Wait at least 30 seconds before powering back on, and allow 3–5 minutes for full WAN/Wi-Fi recovery.", "Avoid repeated rapid reboots on VDSL/FTTC lines, as Dynamic Line Management (DLM) may interpret them as line instability."),
            whenToContactSupport = "Contact the router manufacturer or ISP if the router requires frequent restarts (weekly or more) to stay stable."
        ),
        TroubleshootingArticle(
            id = "isp_interruptions",
            title = "Internet Provider (ISP) Interruptions",
            category = "Connectivity",
            symptoms = listOf("All wired and wireless devices lose internet simultaneously while local gateway pings succeed.", "ONT shows red LOS/Alarm LED or modem cannot establish upstream sync."),
            probableCauses = listOf("Planned overnight ISP maintenance.", "Local street cabinet, exchange, or fibre splice fault.", "Account/PPPoE authentication outage at the ISP."),
            verificationSteps = listOf("Confirm local gateway latency is healthy in LAN Audit while Android validation fails.", "Use mobile data to check your ISP's official status page.", "Check physical fibre patch lead / phone cable for accidental knocks."),
            safeCorrectiveActions = listOf("Do not factory-reset your router during a suspected ISP outage — you may wipe PPPoE settings needlessly.", "Record the interruption in LAN Audit's Outage Recorder for an accurate timeline."),
            whenToContactSupport = "Contact your ISP with the ONT LED colours, exact start time, and your Broadband Reliability Report if the outage persists beyond announced maintenance."
        ),
        TroubleshootingArticle(
            id = "vpn_failures",
            title = "VPN Connection Failures (WireGuard / OpenVPN)",
            category = "DNS & Privacy",
            symptoms = listOf("VPN app stuck on 'Connecting' or internet stops when kill-switch is enabled.", "Works on mobile data but fails on specific Wi-Fi networks."),
            probableCauses = listOf("Host Wi-Fi firewall blocking standard WireGuard UDP port 51820.", "Expired VPN subscription time or revoked WireGuard key.", "MTU fragmentation issues or stale peer endpoint."),
            verificationSteps = listOf("Open VPN Privacy Centre to check active profile expectations and recent disconnect events.", "Check whether direct connectivity works on another device or via mobile data."),
            safeCorrectiveActions = listOf("Switch to a different nearby VPN server location in your VPN app.", "Try alternate WireGuard ports (e.g. UDP 53/443/51820) or multihop/TCP obfuscation supported by your provider.", "Ensure handset date and time are set accurately via network time (skewed clocks break handshakes)."),
            whenToContactSupport = "Contact your VPN provider if multiple server locations fail across both Wi-Fi and mobile data while your account is active."
        ),
        TroubleshootingArticle(
            id = "router_vs_device_vpn",
            title = "Router-Level VPN vs Device-Level VPN",
            category = "DNS & Privacy",
            symptoms = listOf("Android shows 'No device VPN active' while connected to an upstream WireGuard router.", "Uncertainty over whether traffic is double-tunnelled or unprotected."),
            probableCauses = listOf("Android APIs can only observe VPN transports terminating on the handset itself, never tunnels inside an upstream router."),
            verificationSteps = listOf("Select the 'Router VPN' profile in LAN Audit's VPN Privacy Centre.", "Verify your local gateway IP matches your travel router's subnet.", "Optionally run the explicit Public IP Check to confirm your egress IP belongs to your VPN provider."),
            safeCorrectiveActions = listOf("Avoid running both handset VPN and router VPN simultaneously unless you intentionally want double-hop encryption (it reduces speed and MTU).", "Check your travel router's own admin interface to confirm its WireGuard kill-switch is active."),
            whenToContactSupport = "Consult your travel router or VPN provider's official documentation if the router tunnel fails to handshake."
        ),
        TroubleshootingArticle(
            id = "dhcp_assignment",
            title = "DHCP Address Assignment Issues",
            category = "Networking",
            symptoms = listOf("Device shows 'Obtaining IP address...' indefinitely or assigns a 169.254.x.x link-local address.", "Duplicate IP conflict messages on computers."),
            probableCauses = listOf("Router DHCP pool exhausted by short-lived or randomised MAC addresses.", "A second rogue/accidental DHCP server (e.g. misconfigured secondary router) on the same LAN.", "Static IP configured manually inside the router's dynamic DHCP range."),
            verificationSteps = listOf("Inspect local IP and gateway IP in Connection Fault Finder.", "Run a LAN Audit scan and look for unexpected router/access-point devices."),
            safeCorrectiveActions = listOf("Ensure secondary access points operate in Access Point / Bridge mode with their own DHCP server disabled.", "Use DHCP address reservations on the main router instead of uncoordinated static IPs.", "Check DHCP lease duration and pool size in router LAN settings."),
            whenToContactSupport = "Contact your router manufacturer if the DHCP server repeatedly stops assigning leases despite free pool space."
        ),
        TroubleshootingArticle(
            id = "ipv4_ipv6_fundamentals",
            title = "IPv4 and IPv6 Fundamentals on Home Networks",
            category = "Networking",
            symptoms = listOf("Some services load quickly while others stall, or IPv6 shows unavailable on home broadband."),
            probableCauses = listOf("Not all UK ISPs or VPN tunnels enable IPv6 by default.", "Broken IPv6 router advertisements or partially blocked ICMPv6 causing 'Happy Eyeballs' fallback delays."),
            verificationSteps = listOf("Inspect IPv4 and IPv6 availability on the Privacy & DNS screen.", "Check whether your ISP and VPN profile intentionally provide IPv6."),
            safeCorrectiveActions = listOf("Do not disable IPv6 blindly if your ISP and firewall support it cleanly — modern Android and ISPs rely on dual-stack.", "Ensure your router firewall permits essential ICMPv6 neighbour discovery/PMTUD while blocking unsolicited inbound IPv6 connections."),
            whenToContactSupport = "Ask your ISP whether native IPv6 Prefix Delegation (PD) is supported on your broadband package."
        ),
        TroubleshootingArticle(
            id = "private_dns",
            title = "Android Private DNS (DNS-over-TLS)",
            category = "DNS & Privacy",
            symptoms = listOf("Private DNS shows 'Couldn't connect' on certain Wi-Fi networks.", "Local `.local` or router hostnames do not resolve as expected."),
            probableCauses = listOf("Restrictive guest Wi-Fi blocking outbound TCP port 853 (DNS-over-TLS).", "Typo in custom Private DNS provider hostname."),
            verificationSteps = listOf("Check Private DNS mode and hostname in LAN Audit's Privacy & DNS Centre.", "Test whether port 853 works on mobile data versus the problematic Wi-Fi."),
            safeCorrectiveActions = listOf("Use a reputable, reliable DoT hostname or keep Private DNS on Automatic when travelling on restrictive guest Wi-Fi.", "Access local router admin pages via their private IP address (e.g. 192.168.x.1) rather than relying on ISP DNS hijacking."),
            whenToContactSupport = "Check your chosen DNS provider's status page if Private DNS fails across all networks."
        ),
        TroubleshootingArticle(
            id = "camera_problems",
            title = "CCTV & Smart Camera Connection Problems",
            category = "IoT & Cameras",
            symptoms = listOf("Camera shows offline in its mobile app or RTSP stream stops responding.", "Camera fails during initial Wi-Fi setup."),
            probableCauses = listOf("Many smart cameras require 2.4 GHz Wi-Fi and cannot join 5 GHz-only SSIDs.", "Weak outdoor signal (-78 dBm or lower) through exterior masonry.", "WPA3-only mode incompatible with older IoT Wi-Fi chipsets."),
            verificationSteps = listOf("Check the camera's IP, status, and notes in LAN Audit's Devices watchlist.", "Measure signal strength at the camera mounting spot using the Wi-Fi Survey tool."),
            safeCorrectiveActions = listOf("Provide a WPA2-AES (or WPA2/WPA3 transitional) 2.4 GHz guest or IoT network for legacy cameras.", "Keep camera firmware updated, enable account 2FA, and avoid forwarding camera ports to the public internet.", "Check USB power adapters and outdoor cables for moisture or voltage drop."),
            whenToContactSupport = "Contact the camera manufacturer if the camera fails to pair right next to a 2.4 GHz WPA2 router with a known-good power supply."
        ),
        TroubleshootingArticle(
            id = "smart_tv_problems",
            title = "Smart Television Connectivity & Privacy",
            category = "IoT & Entertainment",
            symptoms = listOf("Streaming apps buffer or the TV loses Wi-Fi after waking from standby.", "Excessive ad/telemetry banners in TV menus."),
            probableCauses = listOf("TV positioned flat against a wall where its rear Wi-Fi antenna is shielded.", "Outdated TV OS firmware or DHCP renewal glitch after standby."),
            verificationSteps = listOf("Check whether the TV appears in LAN Audit and review its category checklist.", "Measure Wi-Fi signal directly behind the TV."),
            safeCorrectiveActions = listOf("Use wired Ethernet for stationary Smart TVs wherever possible — it frees up Wi-Fi airtime and improves reliability.", "Review TV privacy menus to disable Automatic Content Recognition (ACR) and personalised ad tracking.", "Keep TV firmware patched and avoid installing untrusted sideloaded apps."),
            whenToContactSupport = "Contact the TV manufacturer if the built-in Wi-Fi module consistently fails to see any nearby SSIDs."
        ),
        TroubleshootingArticle(
            id = "printer_connectivity",
            title = "Network Printer Connectivity",
            category = "IoT & Entertainment",
            symptoms = listOf("Laptop or phone cannot find the printer, or print jobs queue indefinitely.", "Printer works one week then disappears after a router reboot."),
            probableCauses = listOf("Router assigned the printer a new DHCP IP address after reboot.", "Printer connected to Guest Wi-Fi with AP isolation enabled (blocking local LAN discovery).", "Deep sleep mode causing mDNS / AirPrint announcements to stop."),
            verificationSteps = listOf("Scan with LAN Audit to locate the printer's current IP and confirm mDNS/IPP ports (631/9100).", "Compare against your Trusted Network Baseline to see if the printer's IP changed."),
            safeCorrectiveActions = listOf("Create a DHCP reservation on your router so the printer always receives the same private IP.", "Ensure the printer is on the same non-isolated LAN/SSID as the devices printing to it (not Guest Wi-Fi).", "Disable unnecessary remote cloud print services if you only print locally."),
            whenToContactSupport = "Contact the printer manufacturer if the printer fails its built-in self-test or refuses to hold Wi-Fi credentials."
        ),
        TroubleshootingArticle(
            id = "guest_network",
            title = "Guest Network & IoT Separation Configuration",
            category = "Security",
            symptoms = listOf("Visitors or smart home devices share the same trust zone as your personal laptop and NAS."),
            probableCauses = listOf("Single flat home SSID used for everything by default."),
            verificationSteps = listOf("Review your Router Security Dashboard checklist items for Guest Network and AP Isolation.", "Connect a test phone to Guest Wi-Fi and run LAN Audit to confirm local LAN devices are isolated."),
            safeCorrectiveActions = listOf("Enable a separate Guest Wi-Fi SSID with client/AP isolation turned on and a distinct passphrase.", "Place untrusted smart plugs/appliances on a separate IoT or Guest network where they do not need local LAN access.", "Use LAN Audit's Guest Wi-Fi QR Generator to share temporary guest access cleanly — and rotate the passphrase on the router afterwards."),
            whenToContactSupport = "Consult your router manufacturer's manual if you need VLAN tagging or multiple isolated SSIDs."
        ),
        TroubleshootingArticle(
            id = "firmware_maintenance",
            title = "Router & Device Firmware Maintenance",
            category = "Maintenance",
            symptoms = listOf("Uncertain when router or camera firmware was last checked.", "Known stability bugs or security patches missed."),
            probableCauses = listOf("Many consumer routers require periodic manual checks in the admin console."),
            verificationSteps = listOf("Review your Router Maintenance Log in LAN Audit to see the last firmware review date.", "Visit the manufacturer's official support page or router admin update screen."),
            safeCorrectiveActions = listOf("Back up your router configuration BEFORE applying a major firmware upgrade.", "Never interrupt power during a firmware flash.", "Schedule a quarterly reminder to check firmware for your router, travel router, NAS, and cameras — and replace end-of-life routers that no longer receive security fixes."),
            whenToContactSupport = "Contact the manufacturer if a firmware update fails or if a device is past its security-support window."
        ),
        TroubleshootingArticle(
            id = "router_replacement",
            title = "Replacing a Router Safely",
            category = "Maintenance",
            symptoms = listOf("Upgrading from an ISP router to new hardware or swapping a failed unit."),
            probableCauses = listOf("Planned hardware upgrade, Wi-Fi 6 upgrade, or hardware failure."),
            verificationSteps = listOf("Record current ISP settings (PPPoE username/VLAN ID if applicable) and DHCP reservations before disconnecting the old router.", "Note how LAN Audit isolates router security verifications by router MAC/identity so a new router prompts fresh verification."),
            safeCorrectiveActions = listOf("Change the new router's default admin password immediately before connecting it to the internet.", "Update firmware, disable WPS and unnecessary remote administration, and configure WPA2-AES or WPA3.", "Run a fresh LAN Audit scan and explicitly review before replacing your Trusted Network Baseline."),
            whenToContactSupport = "Contact your ISP if you need third-party router PPPoE credentials or optical/VLAN tagging settings."
        ),
        TroubleshootingArticle(
            id = "power_recovery",
            title = "Network Recovery Following a Power Interruption",
            category = "Resilience",
            symptoms = listOf("Mains power has returned, but Wi-Fi has no internet or smart devices remain offline."),
            probableCauses = listOf("Router booted faster than the fibre ONT/modem and failed its initial WAN DHCP/PPPoE request.", "Power surge damaged a low-cost wall adapter."),
            verificationSteps = listOf("Check ONT optical/power lights first, then router WAN status.", "Run a LAN Audit scan and compare with your Trusted Baseline to see which devices failed to come back online."),
            safeCorrectiveActions = listOf("Power on equipment in order: ONT/modem first (wait until sync LED is solid), then main router, then access points/switches.", "Verify clock-sensitive devices (cameras, NAS) have synchronised accurate time.", "Consider a surge protector and compact DC UPS for your ONT and router."),
            whenToContactSupport = "Contact your ISP if the ONT stays on a red LOS/Alarm light after mains restoration across the neighbourhood."
        ),
        TroubleshootingArticle(
            id = "personal_data_protection",
            title = "Personal Data Protection on Your Home Network",
            category = "Security",
            symptoms = listOf("Desire to minimise unnecessary telemetry, cloud leaks, and exposed local services."),
            probableCauses = listOf("Default UPnP port mapping, unencrypted local services, or cloud-backed app logs."),
            verificationSteps = listOf("Inspect LAN Audit's Security Score, Exposure Flags, and Privacy Centre.", "Check your router for active UPnP mappings and manual port forwards."),
            safeCorrectiveActions = listOf("Disable UPnP on your router unless specifically needed for a console or application you understand.", "Use Redacted Exports whenever sharing network diagnostics externally.", "Keep regular passphrase-encrypted LAN Audit backups stored offline in a location you control."),
            whenToContactSupport = "Review each device manufacturer's official privacy documentation to opt out of optional diagnostics and cloud recordings."
        ),
        TroubleshootingArticle(
            id = "equipment_maintenance",
            title = "Personal Network Equipment Maintenance",
            category = "Maintenance",
            symptoms = listOf("Dust build-up, failing wall-wart power bricks, tangled cables, or expiring warranties going unnoticed."),
            probableCauses = listOf("Network gear runs 24/7 out of sight and is easily forgotten until failure."),
            verificationSteps = listOf("Track purchase dates, warranty expiries, and inspection dates in LAN Audit's Personal Asset Register.", "Label physical hardware with LAN Audit's opaque QR labels (zero sensitive data printed on labels)."),
            safeCorrectiveActions = listOf("Inspect router and UPS ventilation twice a year and keep them dust-free.", "Test UPS/power-bank battery charge every 3–6 months.", "Log firmware checks and password rotation dates in Router Maintenance without ever recording the actual passwords."),
            whenToContactSupport = "Contact the retailer or manufacturer promptly while a device is still within warranty if it exhibits overheating, buzzing power adapters, or persistent drops."
        ),
        TroubleshootingArticle(
            id = "shizuku_setup",
            title = "Optional Shizuku Setup & MAC Address Visibility",
            category = "App & Android",
            symptoms = listOf("LAN Audit lists device IPs and hostnames, but MAC addresses and manufacturers show as unavailable on Android 11+.", "Shizuku card shows 'Not Installed', 'Not Running', or 'Permission Required'."),
            probableCauses = listOf("Android 11+ restricts unprivileged apps from reading the system ARP neighbour table (/proc/net/arp or ip neigh).", "Shizuku service stops automatically after a phone reboot until restarted via Wireless Debugging."),
            verificationSteps = listOf("Open LAN Audit Home or Settings and check the Shizuku status card.", "Open the Shizuku app to verify whether its ADB wireless service is running and LAN Audit is authorised."),
            safeCorrectiveActions = listOf("LAN Audit remains useful without Shizuku — use standard mDNS/SSDP/port discovery or paste your router's client list.", "If you choose to use Shizuku, start it via Android Wireless Debugging and grant permission strictly to LAN Audit.", "LAN Audit only requests read-only local neighbour table lookups via Shizuku and never modifies device settings."),
            whenToContactSupport = "Consult the official Shizuku documentation if Wireless Debugging pairing fails on your handset ROM."
        ),
        TroubleshootingArticle(
            id = "battery_monitoring",
            title = "Passive Monitoring & Battery Management",
            category = "App & Android",
            symptoms = listOf("Passive network monitoring paused unexpectedly overnight or while battery was low.", "Unsure how monitoring affects handset battery life."),
            probableCauses = listOf("Aggressive OEM battery optimisation stopped the foreground monitoring service.", "LAN Audit's Battery Saver or Charging Preferred mode paused non-essential alert notifications below the configured low-battery threshold."),
            verificationSteps = listOf("Open Settings -> Passive Monitoring to inspect the active battery mode (Standard, Battery Saver, Charging Preferred, or Manual Only).", "Verify whether the ongoing monitoring notification is visible when monitoring is enabled."),
            safeCorrectiveActions = listOf("LAN Audit uses passive OS ConnectivityManager callbacks with zero continuous background LAN scanning.", "Choose Battery Saver or Charging Preferred if you want lower background activity while unplugged.", "If you need uninterrupted reliability logs on aggressive Android ROMs, exempt LAN Audit from battery killing in Android App Info."),
            whenToContactSupport = "Check your handset manufacturer's battery settings guide if foreground services are terminated immediately on screen lock."
        ),
        TroubleshootingArticle(
            id = "android_permissions",
            title = "Understanding Android Permissions in LAN Audit",
            category = "App & Android",
            symptoms = listOf("Wi-Fi SSID, BSSID, or nearby channel congestion show as 'Permission Required'.", "Unsure why Android links Location permission to Wi-Fi details."),
            probableCauses = listOf("Android classifies Wi-Fi SSID/BSSID and scan results under Fine Location because nearby access points can approximate physical location.", "POST_NOTIFICATIONS is required on Android 13+ solely when you explicitly turn on Passive Monitoring."),
            verificationSteps = listOf("Open Privacy Centre in LAN Audit to review every permission's current status and purpose.", "Confirm that core LAN discovery, baselines, scoring, and encrypted backups continue working without Location permission."),
            safeCorrectiveActions = listOf("Grant Fine Location only if you want SSID/BSSID detection, roaming logs, or cached channel congestion.", "Revoke any optional permission at any time in Android Settings — LAN Audit degrades gracefully without crashing or penalising your security score."),
            whenToContactSupport = "Review Android's system privacy dashboard if you wish to audit permission access history."
        ),
        TroubleshootingArticle(
            id = "emergency_connectivity",
            title = "Emergency & Off-Grid Connectivity Resilience",
            category = "Resilience",
            symptoms = listOf("Extended mains power cut or simultaneous fixed-line broadband outage.", "Need reliable low-power communication while conserving battery."),
            probableCauses = listOf("Grid power loss at home or upstream street cabinet / fibre exchange battery depletion.", "Local cellular mast congestion during wide-area incidents."),
            verificationSteps = listOf("Open LAN Audit Power & Connectivity Resilience to calculate realistic conservative runtime from your batteries and essential loads.", "Check whether your ISP's ONT optical sync remains green when powered by a mini-UPS."),
            safeCorrectiveActions = listOf("Disconnect non-essential electronics so battery energy serves only the ONT/router or a low-wattage USB travel router.", "Keep a fallback mobile SIM/tethering plan ready because local battery backup cannot guarantee upstream ISP infrastructure.", "Switch unused radios off on your phone and keep an offline copy of critical network and ISP support details."),
            whenToContactSupport = "Use cellular data or SMS (which often works under mast congestion better than voice/video) to check utility and ISP status updates."
        )
    )

    fun search(query: String, bookmarkedOnly: Boolean = false, bookmarkedIds: Set<String> = emptySet()): List<TroubleshootingArticle> {
        val base = if (bookmarkedOnly) articles.filter { it.id in bookmarkedIds } else articles
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base
        return base.filter { a ->
            a.title.lowercase().contains(q) ||
                a.category.lowercase().contains(q) ||
                a.symptoms.any { it.lowercase().contains(q) } ||
                a.probableCauses.any { it.lowercase().contains(q) } ||
                a.safeCorrectiveActions.any { it.lowercase().contains(q) }
        }
    }

    fun findById(id: String): TroubleshootingArticle? = articles.firstOrNull { it.id == id }
}
