package com.lanaudit.app.network

import android.content.Context
import com.lanaudit.app.data.ImportedClientRecord
import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.InventoryNames
import com.lanaudit.app.model.IdentityMemory
import com.lanaudit.app.model.DeviceUserPrefs
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.PersistedAuditStore
import com.lanaudit.app.model.ScanProgress
import com.lanaudit.app.shizuku.ShizukuArpBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class NetworkScannerEngine(
    private val context: Context,
    private val networkInfoProvider: NetworkInfoProvider,
    private val shizukuBridge: ShizukuArpBridge
) {

    private val mdnsDiscovery = MdnsDiscovery(context)

    data class ScanResult(
        val network: NetworkContextInfo,
        val devices: List<DeviceInfo>,
        val networkChangedDuringScan: Boolean = false
    )

    suspend fun runFullScan(
        deepScan: Boolean,
        store: PersistedAuditStore,
        existingImported: List<DeviceInfo> = emptyList(),
        onProgress: (ScanProgress) -> Unit
    ): ScanResult = withContext(Dispatchers.IO) {
        onProgress(ScanProgress(true, deepScan, "Inspecting local network & gateway...", 0.05f, 0))
        val network = networkInfoProvider.getCurrentNetworkInfo()
        val localIp = network.localIp
            ?: return@withContext ScanResult(network, emptyList())

        val hostsToScan = SubnetMath.generateScanHosts(localIp, network.prefixLength, network.gatewayIp)
        val aliveLatencies = ConcurrentHashMap<String, Long>()
        val sourcesByIp = ConcurrentHashMap<String, MutableSet<String>>()

        fun addSource(ip: String, source: String) {
            sourcesByIp.computeIfAbsent(ip) { ConcurrentHashMap.newKeySet() }.add(source)
        }

        addSource(localIp, "Local")
        network.gatewayIp?.let { addSource(it, "Gateway") }

        onProgress(
            ScanProgress(
                isScanning = true,
                isDeepScan = deepScan,
                phase = "Discovering hosts (Ping, mDNS, SSDP)...",
                fraction = 0.12f,
                discoveredCount = sourcesByIp.size
            )
        )

        var mdnsMap: Map<String, MdnsHostResult> = emptyMap()
        var ssdpMap: Map<String, com.lanaudit.app.model.SsdpInfo> = emptyMap()

        coroutineScope {
            val mdnsDeferred = async { runCatching { mdnsDiscovery.discover(2800L) }.getOrDefault(emptyMap()) }
            val ssdpDeferred = async { runCatching { SsdpDiscovery.discover(context, 2400L) }.getOrDefault(emptyMap()) }

            val sweepSemaphore = Semaphore(48)
            val completed = AtomicInteger(0)
            val totalHosts = hostsToScan.size.coerceAtLeast(1)

            val sweepJobs = hostsToScan.map { ip ->
                async(Dispatchers.IO) {
                    sweepSemaphore.withPermit {
                        val start = System.currentTimeMillis()
                        val reachable = probeHostAlive(ip)
                        if (reachable) {
                            aliveLatencies[ip] = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                            addSource(ip, "Reachable")
                        }
                        val done = completed.incrementAndGet()
                        if (done % 16 == 0 || done == totalHosts) {
                            val frac = 0.12f + (done.toFloat() / totalHosts) * 0.36f
                            onProgress(
                                ScanProgress(
                                    isScanning = true,
                                    isDeepScan = deepScan,
                                    phase = "Sweeping subnet ($done/$totalHosts)...",
                                    fraction = frac,
                                    discoveredCount = sourcesByIp.size
                                )
                            )
                        }
                    }
                }
            }

            sweepJobs.awaitAll()
            mdnsMap = mdnsDeferred.await()
            ssdpMap = ssdpDeferred.await()
        }

        mdnsMap.keys.forEach { addSource(it, "mDNS") }
        ssdpMap.keys.forEach { addSource(it, "SSDP") }

        onProgress(
            ScanProgress(
                isScanning = true,
                isDeepScan = deepScan,
                phase = "Reading ARP / neighbour table...",
                fraction = 0.52f,
                discoveredCount = sourcesByIp.size
            )
        )
        val arpMap = ArpTableReader.readEntries(shizukuBridge, network.gatewayIp)
        arpMap.forEach { (ip, entry) -> addSource(ip, entry.source) }

        val gatewayMac = network.gatewayIp?.let { arpMap[it]?.mac }
        val scope = IdentityMemory.scope(gatewayMac, network.wifiSsid, network.subnetCidr)
        val remembered = IdentityMemory.names(scope, store.scanHistory)
        val knownNames = if (scope != null) InventoryNames.importedNames(
            existingImported.filter { it.identityScope == scope }
        ) else emptyMap()
        val duplicateMacs = arpMap.values.mapNotNull { IdentityMemory.mac(it.mac) }
            .groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val discoveredIps = sourcesByIp.keys.toList()
        val now = System.currentTimeMillis()

        onProgress(
            ScanProgress(
                isScanning = true,
                isDeepScan = deepScan,
                phase = if (deepScan) {
                    "Deep-inspecting ${discoveredIps.size} devices..."
                } else {
                    "Checking ports & services on ${discoveredIps.size} devices..."
                },
                fraction = 0.60f,
                discoveredCount = discoveredIps.size
            )
        )

        val inspectSemaphore = Semaphore(8)
        val inspectedCount = AtomicInteger(0)
        val totalDiscovered = discoveredIps.size.coerceAtLeast(1)

        val devices = coroutineScope {
            discoveredIps.map { ip ->
                async(Dispatchers.IO) {
                    inspectSemaphore.withPermit {
                        val isGateway = ip == network.gatewayIp
                        val isLocal = ip == localIp
                        val arp = arpMap[ip]
                        val mac = arp?.mac
                        val deviceScope = scope.takeUnless { IdentityMemory.mac(mac)?.let { it in duplicateMacs } == true }
                        val savedName = IdentityMemory.mac(mac)?.takeIf { deviceScope != null }?.let { knownNames[it] }
                        if (savedName != null) addSource(ip, "Imported")
                        val mdns = mdnsMap[ip]
                        val ssdp = ssdpMap[ip]

                        val rdns = runCatching {
                            val addr = InetAddress.getByName(ip)
                            addr.canonicalHostName?.takeIf { it.isNotBlank() && it != ip }
                        }.getOrNull()?.let(InventoryNames::clean) ?: savedName

                        val netbios = if (!isLocal) NetBiosDiscovery.queryName(ip) else null
                        if (!netbios.isNullOrBlank()) addSource(ip, "NetBIOS")

                        val portsToProbe = if (deepScan) {
                            ServiceInspector.DEEP_SCAN_PORTS
                        } else {
                            ServiceInspector.STANDARD_PORTS
                        }

                        val ouiHint = OuiDatabase.lookup(mac)
                        val shouldFetchBanners = deepScan || isGateway || ouiHint?.cameraBrandHint != null

                        val openPorts = if (isLocal) {
                            emptyList()
                        } else {
                            ServiceInspector.scanPorts(
                                ip = ip,
                                ports = portsToProbe,
                                timeoutMs = if (deepScan) 340 else 240,
                                fetchBanners = shouldFetchBanners
                            )
                        }

                        val openRtspPort = openPorts.firstOrNull { it.port in ServiceInspector.RTSP_PORTS }?.port
                        val rtspProbe = openRtspPort?.let { port ->
                            ServiceInspector.probeRtspReachability(ip, port)
                        }

                        val openHttpForOnvif = openPorts
                            .map { it.port }
                            .filter { it in setOf(80, 8000, 8080, 8888) }
                        val onvifDetected = if ((deepScan || openRtspPort != null || ouiHint?.cameraBrandHint != null) && openHttpForOnvif.isNotEmpty()) {
                            openHttpForOnvif.any { port -> ServiceInspector.probeOnvifPresence(ip, port) }
                        } else {
                            false
                        }

                        val stableId = DeviceClassifier.stableDeviceKey(ip, mac)


                        val rawDevice = DeviceInfo(
                            id = stableId,
                            identityScope = deviceScope,
                            ip = ip,
                            mac = mac,
                            vendor = ouiHint?.vendor ?: ssdp?.manufacturer,
                            hostname = rdns,
                            netBiosName = netbios,
                            mdnsNames = mdns?.names?.toList().orEmpty(),
                            mdnsServices = mdns?.services?.toList().orEmpty(),
                            ssdpInfo = ssdp,
                            openPorts = openPorts,
                            rtspProbe = rtspProbe,
                            onvifDetected = onvifDetected,
                            isGateway = isGateway,
                            isLocalDevice = isLocal,
                            discoverySources = sourcesByIp[ip]?.sorted().orEmpty(),
                            latencyMs = aliveLatencies[ip],
                            firstSeenEpochMs = now,
                            lastSeenEpochMs = now
                        )

                        val classified = DeviceClassifier.classifyAndEnrich(
                            raw = rawDevice.copy(rememberedName = IdentityMemory.recall(rawDevice, remembered)),
                            prefs = lookupPrefs(store, rawDevice),
                            networkContext = network
                        )

                        val done = inspectedCount.incrementAndGet()
                        val frac = 0.60f + (done.toFloat() / totalDiscovered) * 0.38f
                        onProgress(
                            ScanProgress(
                                isScanning = true,
                                isDeepScan = deepScan,
                                phase = "Fingerprinting devices ($done/$totalDiscovered)...",
                                fraction = frac,
                                discoveredCount = totalDiscovered
                            )
                        )
                        classified
                    }
                }
            }.awaitAll()
        }

        // Verify the network did not switch mid-scan
        val postScanNet = networkInfoProvider.getCurrentNetworkInfo()
        val networkChanged = postScanNet.subnetCidr != network.subnetCidr ||
            postScanNet.gatewayIp != network.gatewayIp || postScanNet.wifiSsid != network.wifiSsid

        val sorted = DeviceClassifier.sortDevices(devices)
        onProgress(ScanProgress(false, deepScan, "Audit complete", 1f, sorted.size))
        ScanResult(network = network, devices = sorted, networkChangedDuringScan = networkChanged)
    }

    suspend fun deepInspectDevice(
        device: DeviceInfo,
        network: NetworkContextInfo,
        store: PersistedAuditStore
    ): DeviceInfo = withContext(Dispatchers.IO) {
        val openPorts = ServiceInspector.scanPorts(
            ip = device.ip,
            ports = ServiceInspector.DEEP_SCAN_PORTS,
            timeoutMs = 400,
            fetchBanners = true
        )
        val rtspPort = openPorts.firstOrNull { it.port in ServiceInspector.RTSP_PORTS }?.port
        val rtspProbe = rtspPort?.let { ServiceInspector.probeRtspReachability(device.ip, it) }
            ?: device.rtspProbe
        val onvif = openPorts
            .map { it.port }
            .filter { it in setOf(80, 8000, 8080, 8888) }
            .any { ServiceInspector.probeOnvifPresence(device.ip, it) }

        val updated = device.copy(
            openPorts = openPorts,
            rtspProbe = rtspProbe,
            onvifDetected = onvif || device.onvifDetected,
            lastSeenEpochMs = System.currentTimeMillis()
        )
        val prefs = lookupPrefs(store, updated)
        DeviceClassifier.classifyAndEnrich(updated, prefs, network)
    }

    suspend fun runRtspCheck(
        device: DeviceInfo,
        port: Int,
        network: NetworkContextInfo,
        store: PersistedAuditStore
    ): DeviceInfo = withContext(Dispatchers.IO) {
        val result = ServiceInspector.probeRtspReachability(device.ip, port)
        val updated = device.copy(rtspProbe = result)
        val prefs = lookupPrefs(store, updated)
        DeviceClassifier.classifyAndEnrich(updated, prefs, network)
    }

    fun mergeImportedClients(
        existingDevices: List<DeviceInfo>,
        importedRecords: List<ImportedClientRecord>,
        network: NetworkContextInfo,
        store: PersistedAuditStore
    ): List<DeviceInfo> {
        val scope = IdentityMemory.scope(existingDevices.singleOrNull { it.isGateway }?.mac, network.wifiSsid, network.subnetCidr)
        val byIp = existingDevices.associateBy { it.ip }.toMutableMap()
        val now = System.currentTimeMillis()

        for (rec in importedRecords) {
            val current = byIp[rec.ip]
            if (current?.mac != null && rec.mac != null &&
                InventoryNames.key(current.mac) != InventoryNames.key(rec.mac)) continue
            val mergedMac = current?.mac ?: rec.mac
            val mergedHost = InventoryNames.clean(rec.hostname) ?: InventoryNames.clean(current?.hostname)
            val sources = ((current?.discoverySources ?: emptyList()) + "Imported").distinct().sorted()
            val stableId = DeviceClassifier.stableDeviceKey(rec.ip, mergedMac)


            val raw = (current ?: DeviceInfo(
                id = stableId,
                ip = rec.ip,
                isGateway = rec.ip == network.gatewayIp,
                isLocalDevice = rec.ip == network.localIp,
                firstSeenEpochMs = now,
                lastSeenEpochMs = now
            )).copy(
                id = stableId,
                mac = mergedMac,
                identityScope = current?.identityScope ?: scope,
                rememberedName = null,
                hostname = mergedHost,
                discoverySources = sources,
                lastSeenEpochMs = now
            )

            byIp[rec.ip] = DeviceClassifier.classifyAndEnrich(raw, lookupPrefs(store, raw), network)
        }

        return DeviceClassifier.sortDevices(byIp.values.toList())
    }

    private fun probeHostAlive(ip: String): Boolean {
        val icmp = runCatching { InetAddress.getByName(ip).isReachable(280) }.getOrDefault(false)
        if (icmp) return true
        for (port in listOf(80, 443, 554, 445, 22, 8080)) {
            if (ServiceInspector.isTcpPortOpen(ip, port, timeoutMs = 150)) return true
        }
        return false
    }

    private fun lookupPrefs(store: PersistedAuditStore, device: DeviceInfo): DeviceUserPrefs =
        store.devicePrefs[IdentityMemory.key(device)] ?: DeviceUserPrefs()
}
