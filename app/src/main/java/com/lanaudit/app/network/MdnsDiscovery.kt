package com.lanaudit.app.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

data class MdnsHostResult(
    val ip: String,
    val names: Set<String>,
    val services: Set<String>
)

class MdnsDiscovery(private val context: Context) {

    private val serviceTypes = listOf(
        "_http._tcp.",
        "_https._tcp.",
        "_rtsp._tcp.",
        "_airplay._tcp.",
        "_googlecast._tcp.",
        "_hap._tcp.",
        "_ipp._tcp.",
        "_smb._tcp.",
        "_ssh._tcp.",
        "_workstation._tcp."
    )

    suspend fun discover(durationMs: Long = 3000L): Map<String, MdnsHostResult> =
        withContext(Dispatchers.IO) {
            val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return@withContext emptyMap()
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("LanAuditMdnsLock")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }.getOrNull()

            val namesByIp = ConcurrentHashMap<String, MutableSet<String>>()
            val servicesByIp = ConcurrentHashMap<String, MutableSet<String>>()
            val listeners = mutableListOf<NsdManager.DiscoveryListener>()
            // Android can deliver callbacks after the audit ends; a shut-down pool would reject them and crash.
            val executor = Executor { it.run() }
            val callbacks = ConcurrentHashMap.newKeySet<NsdManager.ServiceInfoCallback>()
            val legacyQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
            val legacyBusy = AtomicBoolean(false)
            val finished = AtomicBoolean(false)
            val seenServices = ConcurrentHashMap.newKeySet<String>()

            fun recordResult(info: NsdServiceInfo) {
                val ipv4 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                } else {
                    @Suppress("DEPRECATION")
                    (info.host as? Inet4Address)?.hostAddress
                } ?: return

                val cleanName = info.serviceName?.trim().orEmpty()
                if (cleanName.isNotEmpty()) {
                    namesByIp.computeIfAbsent(ipv4) { ConcurrentHashMap.newKeySet() }.add(cleanName)
                }
                val cleanType = info.serviceType?.trim().orEmpty()
                if (cleanType.isNotEmpty()) {
                    servicesByIp.computeIfAbsent(ipv4) { ConcurrentHashMap.newKeySet() }.add(cleanType)
                }
            }

            // Before Android 14 only one NsdManager.resolveService may run at a time, so queue them sequentially.
            fun resolveNextLegacy() {
                if (finished.get() || !legacyBusy.compareAndSet(false, true)) return
                val next = legacyQueue.poll()
                if (next == null) {
                    legacyBusy.set(false)
                    if (legacyQueue.isNotEmpty()) resolveNextLegacy()
                    return
                }
                val started = runCatching {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(
                        next,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                                legacyBusy.set(false)
                                resolveNextLegacy()
                            }
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                recordResult(resolved)
                                legacyBusy.set(false)
                                resolveNextLegacy()
                            }
                        }
                    )
                }.isSuccess
                if (!started) {
                    legacyBusy.set(false)
                    resolveNextLegacy()
                }
            }

            fun resolveService(serviceInfo: NsdServiceInfo) {
                if (finished.get()) return
                val key = "${serviceInfo.serviceType}|${serviceInfo.serviceName}"
                if (!seenServices.add(key)) return

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching {
                        val callback = object : NsdManager.ServiceInfoCallback {
                            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                                callbacks.remove(this)
                            }
                            override fun onServiceUpdated(updated: NsdServiceInfo) = recordResult(updated)
                            override fun onServiceLost() = Unit
                            override fun onServiceInfoCallbackUnregistered() = Unit
                        }
                        nsdManager.registerServiceInfoCallback(serviceInfo, executor, callback)
                        callbacks.add(callback)
                    }
                } else {
                    legacyQueue.add(serviceInfo)
                    resolveNextLegacy()
                }
            }

            try {
                for (type in serviceTypes) {
                    val listener = object : NsdManager.DiscoveryListener {
                        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                        override fun onDiscoveryStarted(serviceType: String) = Unit
                        override fun onDiscoveryStopped(serviceType: String) = Unit
                        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                            resolveService(serviceInfo)
                        }
                        override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                    }
                    val started = runCatching {
                        nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                        true
                    }.getOrDefault(false)
                    if (started) {
                        listeners.add(listener)
                    }
                }

                delay(durationMs)
            } finally {
                for (listener in listeners) {
                    runCatching { nsdManager.stopServiceDiscovery(listener) }
                }
                finished.set(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    callbacks.forEach { cb -> runCatching { nsdManager.unregisterServiceInfoCallback(cb) } }
                }
                runCatching {
                    if (multicastLock?.isHeld == true) multicastLock.release()
                }
            }

            val allIps = namesByIp.keys + servicesByIp.keys
            allIps.associateWith { ip ->
                MdnsHostResult(
                    ip = ip,
                    names = namesByIp[ip]?.toSet().orEmpty(),
                    services = servicesByIp[ip]?.toSet().orEmpty()
                )
            }
        }
}
