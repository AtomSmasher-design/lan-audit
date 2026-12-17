package com.lanaudit.app.monitoring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.lanaudit.app.MainActivity
import com.lanaudit.app.data.AuditRepository
import com.lanaudit.app.model.MonitoringBatteryMode
import com.lanaudit.app.model.MonitoringSessionSpan
import com.lanaudit.app.model.MonitoringSettings
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NotificationEventItem
import com.lanaudit.app.model.OutageCategory
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageOutcome
import com.lanaudit.app.model.TimelineEventType
import com.lanaudit.app.model.VpnConnectionEvent
import com.lanaudit.app.model.WifiRoamingEvent
import com.lanaudit.app.network.NetworkInfoProvider
import com.lanaudit.app.network.SignalDiagnosticsMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Optional, user-initiated passive network configuration & reliability monitor (F1 & F6 hardened).
 *
 * Key guarantees:
 * - Shares the single Application-scoped [AuditRepository.getInstance] singleton (F1 fix — zero stale caches!).
 * - Tags writes with captured repository epoch so destructive resets/restores reject stale callbacks (F1 fix).
 * - Uses monotonic [SystemClock.elapsedRealtime] + boot session ID for durations (F6 fix).
 * - Stopping monitoring, switching networks, or losing service NEVER claims confirmed recovery (F6 fix).
 * - Handles starting while already offline honestly (`startedOffline = true`, opens outage immediately).
 * - Ignores stale callbacks from non-active networks and serialises callback evaluations cleanly.
 */
class NetworkMonitorService : Service() {

    companion object {
        const val ACTION_START = "com.lanaudit.app.monitoring.START"
        const val ACTION_STOP = "com.lanaudit.app.monitoring.STOP"

        private const val CHANNEL_STATUS = "lan_audit_monitor_status"
        private const val CHANNEL_ALERTS = "lan_audit_monitor_alerts"
        private const val GROUP_ALERTS = "com.lanaudit.app.ALERTS_GROUP"
        private const val FOREGROUND_NOTIFICATION_ID = 2001

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, NetworkMonitorService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, NetworkMonitorService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }

        fun isWithinQuietHours(settings: MonitoringSettings, hourOfDay: Int): Boolean {
            if (!settings.quietHoursEnabled) return false
            val start = settings.quietStartHour.coerceIn(0, 23)
            val end = settings.quietEndHour.coerceIn(0, 23)
            return if (start <= end) {
                hourOfDay in start until end
            } else {
                hourOfDay >= start || hourOfDay < end
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val evalMutex = Mutex()
    private lateinit var repository: AuditRepository
    private lateinit var networkInfoProvider: NetworkInfoProvider
    private lateinit var connectivityManager: ConnectivityManager

    private var lastSnapshot: NetworkContextInfo? = null
    private var activeSessionEpoch: Long? = null
    private var activeSpan: MonitoringSessionSpan? = null
    private var activeOutage: OutageEvent? = null
    private var activeNetworkHandle: Long? = null
    private var callbackRegistered = false
    private val lastAlertTimestampByKey = ConcurrentHashMap<String, Long>()
    private var alertNotificationCounter = 2100

    private fun currentBootId(): String {
        val bootCount = runCatching {
            Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
        return if (bootCount >= 0) "boot_$bootCount" else "boot_approx_${(System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L}"
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            activeNetworkHandle = network.networkHandle
            evaluateNetworkChange("Default network available", callbackNetworkHandle = network.networkHandle)
        }

        override fun onLost(network: Network) {
            // Ignore stale onLost from an older already-superseded network handle (F6 competing transports)
            val currentHandle = activeNetworkHandle
            if (currentHandle != null && currentHandle != network.networkHandle && connectivityManager.activeNetwork != null) {
                return
            }
            evaluateNetworkChange("Network connection lost", callbackNetworkHandle = network.networkHandle)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            evaluateNetworkChange("Link properties updated", callbackNetworkHandle = network.networkHandle)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            evaluateNetworkChange("Network capabilities updated", callbackNetworkHandle = network.networkHandle)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // F1 FIX: Always share the single Application-scoped AuditRepository singleton!
        repository = AuditRepository.getInstance(applicationContext)
        networkInfoProvider = NetworkInfoProvider(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        ensureNotificationChannels()
        // C4 FIX: Register drain/invalidation hook so deleteAllApplicationData & restore drain active monitoring first!
        repository.registerMonitoringDrainHook {
            evalMutex.withLock {
                activeSessionEpoch = null
                activeSpan = null
                activeOutage = null
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoringCleanly()
            return START_NOT_STICKY
        }

        val notification = buildOngoingNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification)
        }

        if (!callbackRegistered) {
            val initialNet = networkInfoProvider.getCurrentNetworkInfo()
            lastSnapshot = initialNet
            activeNetworkHandle = connectivityManager.activeNetwork?.networkHandle
            serviceScope.launch {
                evalMutex.withLock {
                    // C4 FIX: Capture sessionEpoch ONCE when session begins; bind ALL session & shutdown writes to it!
                    val epoch = repository.currentEpoch
                    activeSessionEpoch = epoch
                    val store = repository.loadStore()
                    val now = System.currentTimeMillis()
                    val elapsed = SystemClock.elapsedRealtime()
                    val boot = currentBootId()
                    val activeProfileName = store.networkProfiles.firstOrNull { it.id == store.activeProfileId }?.name

                    // Close any orphaned ONGOING outage left from a previous reboot/kill honestly (never false recovery!)
                    store.outageEvents.filter { it.outcome == OutageOutcome.ONGOING }.forEach { orphan ->
                        val outcome = if (orphan.bootId != null && orphan.bootId != boot) {
                            OutageOutcome.REBOOT_INTERRUPTED
                        } else {
                            OutageOutcome.PERMISSION_OR_SYSTEM_INTERRUPTED
                        }
                        val closedOrphan = orphan.copy(
                            monitoringEndedAtEpochMs = orphan.lastObservedAtEpochMs ?: orphan.startedAtEpochMs,
                            monitoringEndedElapsedRealtimeMs = orphan.lastObservedElapsedRealtimeMs ?: orphan.startedElapsedRealtimeMs,
                            outcome = outcome
                        )
                        repository.recordOutageEvent(closedOrphan, expectedEpoch = epoch)
                    }

                    val startedOffline = !initialNet.isValidated || initialNet.transportLabel == "None"
                    val span = MonitoringSessionSpan(
                        id = UUID.randomUUID().toString(),
                        startedAtEpochMs = now,
                        endedAtEpochMs = null,
                        networkProfileName = activeProfileName,
                        startedElapsedRealtimeMs = elapsed,
                        bootId = boot,
                        startedOffline = startedOffline
                    )
                    activeSpan = span
                    repository.upsertMonitoringSpan(span, expectedEpoch = epoch)

                    // F6: If monitoring started while already offline, open an active outage observation immediately
                    if (startedOffline) {
                        val outage = OutageEvent(
                            id = UUID.randomUUID().toString(),
                            startedAtEpochMs = now,
                            startedElapsedRealtimeMs = elapsed,
                            bootId = boot,
                            lastObservedAtEpochMs = now,
                            lastObservedElapsedRealtimeMs = elapsed,
                            outcome = OutageOutcome.ONGOING,
                            category = if (initialNet.isWifiConnected) OutageCategory.ANDROID_VALIDATION_FAILURE else OutageCategory.CONFIRMED_DEVICE_DISCONNECTION,
                            networkProfileName = activeProfileName,
                            wifiConnectedAtStart = initialNet.isWifiConnected,
                            gatewayIpAtStart = initialNet.gatewayIp,
                            vpnActiveAtStart = initialNet.vpnActive,
                            validatedAtStart = initialNet.isValidated,
                            rssiDbmAtStart = initialNet.rssiDbm,
                            note = "Monitoring started while offline/unvalidated"
                        )
                        activeOutage = outage
                        repository.recordOutageEvent(outage, expectedEpoch = epoch)
                    }
                }
            }
            runCatching {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                callbackRegistered = true
            }
        }

        _isRunning.value = true
        return START_NOT_STICKY
    }

    private fun stopMonitoringCleanly() {
        _isRunning.value = false
        if (callbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val capturedSessionEpoch = activeSessionEpoch
        val spanToClose = activeSpan
        val openOutage = activeOutage
        activeSessionEpoch = null
        activeSpan = null
        activeOutage = null
        serviceScope.launch {
            evalMutex.withLock {
                // C4 FIX: Use ONLY the original capturedSessionEpoch — NEVER re-read repository.currentEpoch here!
                // If delete/restore already bumped the repository epoch, stale writes are rejected cleanly.
                val epoch = capturedSessionEpoch ?: return@withLock
                if (spanToClose != null) {
                    repository.upsertMonitoringSpan(
                        spanToClose.copy(endedAtEpochMs = now, endedElapsedRealtimeMs = elapsed),
                        expectedEpoch = epoch
                    )
                }
                // F6 FIX: Stopping monitoring records monitoringEndedAtEpochMs & MONITORING_ENDED —
                // NEVER sets confirmedRecoveredAtEpochMs or restoredAtEpochMs!
                if (openOutage != null && openOutage.outcome == OutageOutcome.ONGOING) {
                    repository.recordOutageEvent(
                        openOutage.copy(
                            lastObservedAtEpochMs = now,
                            lastObservedElapsedRealtimeMs = elapsed,
                            monitoringEndedAtEpochMs = now,
                            monitoringEndedElapsedRealtimeMs = elapsed,
                            outcome = OutageOutcome.MONITORING_ENDED,
                            note = "${openOutage.note} (Monitoring stopped — recovery not confirmed)".trim()
                        ),
                        expectedEpoch = epoch
                    )
                }
                if (repository.currentEpoch == epoch) {
                    repository.updateMonitoringSettings { it.copy(enabled = false) }
                }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        _isRunning.value = false
        repository.registerMonitoringDrainHook(null)
        if (callbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun evaluateNetworkChange(triggerReason: String, callbackNetworkHandle: Long? = null) {
        serviceScope.launch {
            evalMutex.withLock {
                // C4 FIX: Bind callback writes strictly to the active session's original epoch!
                val epoch = activeSessionEpoch ?: return@withLock
                if (repository.currentEpoch != epoch) {
                    stopMonitoringCleanly()
                    return@withLock
                }
                val store = repository.loadStore()
                val settings = store.monitoringSettings
                if (!settings.enabled || settings.batteryMode == MonitoringBatteryMode.MANUAL_ONLY) {
                    stopMonitoringCleanly()
                    return@withLock
                }

                // Passive battery threshold inspection (Section 4E)
                val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }
                val isCharging = bm?.isCharging ?: false
                val suppressNonEssentialAlerts = when (settings.batteryMode) {
                    MonitoringBatteryMode.STANDARD -> false
                    MonitoringBatteryMode.BATTERY_SAVER -> batteryPct != null && batteryPct <= settings.lowBatteryPausePercent && !isCharging
                    MonitoringBatteryMode.CHARGING_PREFERRED -> !isCharging
                    MonitoringBatteryMode.MANUAL_ONLY -> true
                }

                val current = networkInfoProvider.getCurrentNetworkInfo()
                val previous = lastSnapshot
                lastSnapshot = current
                if (previous == null) return@withLock

                val now = System.currentTimeMillis()
                val elapsed = SystemClock.elapsedRealtime()
                val boot = currentBootId()
                val activeProfile = store.networkProfiles.firstOrNull { it.id == store.activeProfileId }
                val knownSsids = store.networkProfiles.mapNotNull { it.baseline?.ssid?.lowercase() }.toSet()

                // Track BSSID roaming on the same SSID
                if (current.isWifiConnected && previous.isWifiConnected &&
                    !previous.wifiSsid.isNullOrBlank() &&
                    previous.wifiSsid == current.wifiSsid &&
                    !previous.wifiBssid.isNullOrBlank() &&
                    !current.wifiBssid.isNullOrBlank() &&
                    !previous.wifiBssid.equals(current.wifiBssid, ignoreCase = true)
                ) {
                    repository.addRoamingEvent(
                        WifiRoamingEvent(
                            id = UUID.randomUUID().toString(),
                            timestampEpochMs = now,
                            fromBssid = previous.wifiBssid,
                            toBssid = current.wifiBssid,
                            fromChannel = SignalDiagnosticsMath.frequencyToChannel(previous.wifiFrequencyMhz),
                            toChannel = SignalDiagnosticsMath.frequencyToChannel(current.wifiFrequencyMhz),
                            ssid = current.wifiSsid
                        ),
                        expectedEpoch = epoch
                    )
                }

                // F6 FIX: Honest outage observation state transitions
                val wasHealthy = previous.isValidated && previous.transportLabel != "None"
                val isHealthy = current.isValidated && current.transportLabel != "None"
                val networkChanged = previous.transportLabel != current.transportLabel ||
                    (previous.wifiSsid != null && current.wifiSsid != null && previous.wifiSsid != current.wifiSsid)

                if (wasHealthy && !isHealthy && activeOutage == null) {
                    val cat = when {
                        previous.isWifiConnected && !current.isWifiConnected -> OutageCategory.WIFI_INTERRUPTION
                        previous.vpnActive && !current.vpnActive -> OutageCategory.VPN_INTERRUPTION
                        current.isWifiConnected && !current.isValidated -> OutageCategory.ANDROID_VALIDATION_FAILURE
                        else -> OutageCategory.CONFIRMED_DEVICE_DISCONNECTION
                    }
                    val outage = OutageEvent(
                        id = UUID.randomUUID().toString(),
                        startedAtEpochMs = now,
                        startedElapsedRealtimeMs = elapsed,
                        bootId = boot,
                        lastObservedAtEpochMs = now,
                        lastObservedElapsedRealtimeMs = elapsed,
                        outcome = OutageOutcome.ONGOING,
                        category = cat,
                        networkProfileName = activeProfile?.name,
                        wifiConnectedAtStart = current.isWifiConnected,
                        gatewayIpAtStart = current.gatewayIp,
                        vpnActiveAtStart = current.vpnActive,
                        validatedAtStart = current.isValidated,
                        rssiDbmAtStart = current.rssiDbm,
                        note = triggerReason
                    )
                    activeOutage = outage
                    repository.recordOutageEvent(outage, expectedEpoch = epoch)
                } else if (activeOutage != null && !isHealthy) {
                    // Refresh lastObserved heartbeat while still observing outage
                    val refreshed = activeOutage!!.copy(lastObservedAtEpochMs = now, lastObservedElapsedRealtimeMs = elapsed)
                    activeOutage = refreshed
                    repository.recordOutageEvent(refreshed, expectedEpoch = epoch)
                } else if (activeOutage != null && isHealthy) {
                    // Switching to a completely different network/transport does NOT prove original network recovered!
                    val sameOriginalNetwork = !networkChanged &&
                        (activeOutage!!.gatewayIpAtStart == null || current.gatewayIp == null || activeOutage!!.gatewayIpAtStart == current.gatewayIp)
                    val closed = if (sameOriginalNetwork) {
                        activeOutage!!.copy(
                            lastObservedAtEpochMs = now,
                            lastObservedElapsedRealtimeMs = elapsed,
                            confirmedRecoveredAtEpochMs = now,
                            confirmedRecoveredElapsedRealtimeMs = elapsed,
                            restoredAtEpochMs = now,
                            outcome = OutageOutcome.CONFIRMED_RECOVERY
                        )
                    } else {
                        activeOutage!!.copy(
                            lastObservedAtEpochMs = now,
                            lastObservedElapsedRealtimeMs = elapsed,
                            monitoringEndedAtEpochMs = now,
                            monitoringEndedElapsedRealtimeMs = elapsed,
                            outcome = OutageOutcome.NETWORK_SWITCHED,
                            note = "${activeOutage!!.note} (Handed over to ${current.transportLabel}; original network recovery unconfirmed)".trim()
                        )
                    }
                    activeOutage = null
                    repository.recordOutageEvent(closed, expectedEpoch = epoch)
                }

                // 1. Wi-Fi disconnected / restored
                if (!suppressNonEssentialAlerts) {
                    if (settings.alertWifiLoss && previous.isWifiConnected && !current.isWifiConnected) {
                        emitAlert("wifi_lost", "Wi-Fi", "High", TimelineEventType.MONITORING_ALERT, "Wi-Fi connection lost", "Local Wi-Fi transport became unavailable (active transport: ${current.transportLabel}).", "Network state changed. Open LAN Audit for details.", settings, activeProfile?.name, epoch)
                    } else if (settings.alertWifiRestored && !previous.isWifiConnected && current.isWifiConnected) {
                        emitAlert("wifi_restored", "Wi-Fi", "Normal", TimelineEventType.MONITORING_ALERT, "Wi-Fi connection restored", "Wi-Fi transport restored (${current.subnetCidr ?: current.localIp ?: "address pending"}).", "Wi-Fi connection restored.", settings, activeProfile?.name, epoch)
                    }

                    // 2. Default network transport / subnet changed
                    if (settings.alertDefaultNetworkChange &&
                        (previous.transportLabel != current.transportLabel || previous.subnetCidr != current.subnetCidr)
                    ) {
                        emitAlert("default_net_${current.transportLabel}_${current.subnetCidr}", "Network", "Normal", TimelineEventType.MONITORING_ALERT, "Default network changed", "Transport: ${previous.transportLabel} -> ${current.transportLabel}; Subnet: ${previous.subnetCidr ?: "None"} -> ${current.subnetCidr ?: "None"}.", "Default network configuration changed.", settings, activeProfile?.name, epoch)
                    }
                }

                // 3. Gateway changed
                if (settings.alertGatewayChange &&
                    !previous.gatewayIp.isNullOrBlank() &&
                    !current.gatewayIp.isNullOrBlank() &&
                    previous.gatewayIp != current.gatewayIp
                ) {
                    emitAlert("gw_${current.gatewayIp}", "Gateway", "High", TimelineEventType.GATEWAY_CHANGED, "Gateway configuration changed", "Local gateway changed from ${previous.gatewayIp} to ${current.gatewayIp}.", "Gateway configuration change observed.", settings, activeProfile?.name, epoch)
                }

                // 4. DNS servers changed
                val prevDns = previous.dnsServers.sorted().joinToString(", ")
                val currDns = current.dnsServers.sorted().joinToString(", ")
                if (settings.alertDnsChange && prevDns.isNotBlank() && currDns.isNotBlank() && prevDns != currDns) {
                    emitAlert("dns_$currDns", "DNS", "High", TimelineEventType.DNS_CHANGED, "DNS configuration changed", "Active DNS servers changed from [$prevDns] to [$currDns].", "DNS configuration change observed.", settings, activeProfile?.name, epoch)
                }

                // 5. Device VPN disconnected / restored
                if (previous.vpnActive != current.vpnActive) {
                    repository.addVpnEvent(
                        VpnConnectionEvent(
                            id = UUID.randomUUID().toString(),
                            timestampEpochMs = now,
                            connected = current.vpnActive,
                            transportLabel = current.transportLabel,
                            note = if (current.vpnActive) "Device VPN transport active" else "Device VPN transport disconnected ($triggerReason)"
                        ),
                        expectedEpoch = epoch
                    )
                }
                if (settings.alertVpnDisconnect && previous.vpnActive && !current.vpnActive) {
                    emitAlert("vpn_disconnect", "VPN", "High", TimelineEventType.MONITORING_ALERT, "Device VPN disconnected", "Android no longer reports an active device-level VPN transport ($triggerReason).", "Device VPN status changed.", settings, activeProfile?.name, epoch)
                } else if (settings.alertVpnRestored && !previous.vpnActive && current.vpnActive) {
                    emitAlert("vpn_restored", "VPN", "Normal", TimelineEventType.MONITORING_ALERT, "Device VPN restored", "Android reports an active device-level VPN transport.", "Device VPN restored.", settings, activeProfile?.name, epoch)
                }

                // 6. Wi-Fi security changed
                if (settings.alertWifiSecurityChange &&
                    !previous.wifiSecurityLabel.isNullOrBlank() &&
                    !current.wifiSecurityLabel.isNullOrBlank() &&
                    previous.wifiSecurityLabel != current.wifiSecurityLabel
                ) {
                    emitAlert("wifi_sec_${current.wifiSecurityLabel}", "Wi-Fi Security", "High", TimelineEventType.MONITORING_ALERT, "Wi-Fi security mode changed", "Observed Wi-Fi security changed from ${previous.wifiSecurityLabel} to ${current.wifiSecurityLabel}.", "Wi-Fi security configuration changed.", settings, activeProfile?.name, epoch)
                }

                // 7. Connected to unfamiliar network
                val currentSsid = current.wifiSsid
                if (settings.alertUnfamiliarNetwork &&
                    current.isWifiConnected &&
                    !currentSsid.isNullOrBlank() &&
                    currentSsid != previous.wifiSsid &&
                    knownSsids.isNotEmpty() &&
                    currentSsid.lowercase() !in knownSsids
                ) {
                    emitAlert("unfamiliar_$currentSsid", "Network", "High", TimelineEventType.MONITORING_ALERT, "Connected to an unfamiliar Wi-Fi network", "Joined Wi-Fi network '$currentSsid', which does not match any saved trusted network profile.", "Connected to an unfamiliar network.", settings, currentSsid, epoch)
                }
            }
        }
    }

    private suspend fun emitAlert(
        key: String,
        category: String,
        priority: String,
        eventType: TimelineEventType,
        title: String,
        detail: String,
        publicPreview: String,
        settings: MonitoringSettings,
        networkName: String?,
        expectedEpoch: Long
    ) {
        val now = System.currentTimeMillis()
        val windowMs = settings.suppressDuplicatesMinutes.coerceAtLeast(1) * 60_000L
        val lastSent = lastAlertTimestampByKey[key]
        if (lastSent != null && (now - lastSent) < windowMs) return
        lastAlertTimestampByKey[key] = now

        repository.appendTimelineEvent(
            type = eventType,
            title = title,
            detail = detail,
            networkName = networkName,
            expectedEpoch = expectedEpoch
        )
        repository.addNotificationEvent(
            NotificationEventItem(
                id = UUID.randomUUID().toString(),
                timestampEpochMs = now,
                category = category,
                priority = priority,
                title = title,
                detail = detail
            ),
            expectedEpoch = expectedEpoch
        )

        if (settings.snoozeUntilEpochMs > now) return
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (isWithinQuietHours(settings, currentHour)) return

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val publicVersion = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("LAN Audit")
            .setContentText(publicPreview)
            .build()

        val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("Open LAN Audit to inspect the recorded event.")
            .setPublicVersion(publicVersion)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setGroup(GROUP_ALERTS)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(alertNotificationCounter++, notification) }
    }

    private fun buildOngoingNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, NetworkMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("LAN Audit monitoring active")
            .setContentText("Passively recording network changes and outages (no active scanning).")
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(0, "Stop Monitoring", stopIntent)
            .build()
    }

    private fun ensureNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            "Network Monitoring Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent indicator while passive network change monitoring is turned on."
        }
        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Network Configuration Alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Local alerts when gateway, DNS, VPN, or Wi-Fi network state changes."
        }
        nm.createNotificationChannel(statusChannel)
        nm.createNotificationChannel(alertsChannel)
    }
}
