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
import com.lanaudit.app.diagnostics.OutageAnalyticsEngine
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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

        /** Set when the stop came from the notification, so the saved setting is switched off too. */
        private const val EXTRA_TURN_OFF = "turn_off"
        private const val STILL_WORKING_INTERVAL_MS = 10 * 60_000L

        /** Outlives the service. Its own scope is cancelled straight after a stop, before the last records are saved. */
        private val closingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        fun currentBootId(context: Context): String {
            val bootCount = runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            }.getOrDefault(-1)
            return if (bootCount >= 0) "boot_$bootCount" else "boot_approx_${(System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L}"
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
    private var activeOutageOrigin: OutageOrigin? = null
    private var activeNetworkHandle: Long? = null
    private var callbackRegistered = false
    private val sessionClosed = AtomicBoolean(false)
    private val lastAlertTimestampByKey = ConcurrentHashMap<String, Long>()
    private var alertNotificationCounter = 2100

    internal enum class WifiState { ABSENT, NO_INTERNET, ONLINE }
    private var wifiWasDownBehindMobile = false
    private var wifiCallbackRegistered = false
    private val lastWifiValidated = ConcurrentHashMap<Long, Boolean>()
    private val wifiDownTracker = WifiDownBehindMobileTracker()
    private val wifiJoinRecheckTimers = WifiJoinRecheckTimers()

    private data class WifiReading(
        val state: WifiState,
        val gatewayIp: String?,
        val networkHandle: Long?
    )

    /** The home Wi-Fi itself, even when Android has moved the phone to mobile data. Also returns its gateway and handle. */
    private fun readWifi(): WifiReading {
        @Suppress("DEPRECATION")
        val wifi = connectivityManager.allNetworks.firstOrNull { net ->
            connectivityManager.getNetworkCapabilities(net)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        } ?: return WifiReading(WifiState.ABSENT, null, null)
        val online = connectivityManager.getNetworkCapabilities(wifi)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val gateway = connectivityManager.getLinkProperties(wifi)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet4Address }?.gateway?.hostAddress
        return WifiReading(if (online) WifiState.ONLINE else WifiState.NO_INTERNET, gateway, wifi.networkHandle)
    }

    // Reports only when Wi-Fi gains or loses internet, or disappears. Signal changes are ignored.
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val online = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (lastWifiValidated.put(network.networkHandle, online) != online) evaluateNetworkChange("Wi-Fi internet access changed")
        }

        override fun onLost(network: Network) {
            lastWifiValidated.remove(network.networkHandle)
            wifiDownTracker.onWifiLost(network.networkHandle)
            // Cancel ONLY this lost Wi-Fi connection's timer; never cancel a newer connection's timer.
            wifiJoinRecheckTimers.cancel(network.networkHandle)
            evaluateNetworkChange("Wi-Fi disconnected")
        }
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
                activeOutageOrigin = null
                wifiWasDownBehindMobile = false
                lastWifiValidated.clear()
                wifiJoinRecheckTimers.cancelAll()
                wifiDownTracker.reset()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoringCleanly(turnOff = intent.getBooleanExtra(EXTRA_TURN_OFF, false))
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
            sessionClosed.set(false)
            serviceScope.launch {
                evalMutex.withLock {
                    // C4 FIX: Capture sessionEpoch ONCE when session begins; bind ALL session & shutdown writes to it!
                    val epoch = repository.currentEpoch
                    activeSessionEpoch = epoch
                    val store = repository.loadStore()
                    val now = System.currentTimeMillis()
                    val elapsed = SystemClock.elapsedRealtime()
                    val boot = currentBootId(this@NetworkMonitorService)
                    val activeProfileName = store.networkProfiles.firstOrNull { it.id == store.activeProfileId }?.name

                    // Close whatever a previous reboot/kill left open honestly (never false recovery!)
                    if (OutageAnalyticsEngine.wasInterrupted(store)) {
                        repository.updateStoreResult(expectedEpoch = epoch) { OutageAnalyticsEngine.closeInterrupted(it, boot) }
                    }

                    val wifiReading = readWifi()
                    val initialWifiState = wifiReading.state
                    val initialWifiGateway = wifiReading.gatewayIp
                    val initialEval = wifiDownTracker.evaluate(
                        wifiState = initialWifiState,
                        wifiHandle = wifiReading.networkHandle,
                        current = initialNet,
                        elapsedMs = elapsed
                    )
                    val initialDownBehindMobile = initialEval.isDownBehindMobile
                    wifiWasDownBehindMobile = initialDownBehindMobile
                    if (initialEval.scheduleRecheckForHandle != null) {
                        scheduleWifiJoinRecheck(initialEval.scheduleRecheckForHandle, initialEval.recheckDelayMs)
                    }
                    val startedOffline = !initialNet.isValidated || initialNet.transportLabel == "None" || initialDownBehindMobile
                    val span = MonitoringSessionSpan(
                        id = UUID.randomUUID().toString(),
                        startedAtEpochMs = now,
                        endedAtEpochMs = null,
                        networkProfileName = activeProfileName,
                        startedElapsedRealtimeMs = elapsed,
                        bootId = boot,
                        startedOffline = startedOffline,
                        lastObservedAtEpochMs = now,
                        lastObservedElapsedRealtimeMs = elapsed
                    )
                    activeSpan = span
                    repository.upsertMonitoringSpan(span, expectedEpoch = epoch)

                    // F6: If monitoring started while already offline, open an active outage observation immediately
                    if (startedOffline) {
                        val origin = OutageRecoveryEvaluator.originWhenStartedOffline(
                            initialNet = initialNet,
                            wifiState = initialWifiState,
                            wifiGateway = initialWifiGateway,
                            downBehindMobile = initialDownBehindMobile
                        )
                        val outage = OutageEvent(
                            id = UUID.randomUUID().toString(),
                            startedAtEpochMs = now,
                            startedElapsedRealtimeMs = elapsed,
                            bootId = boot,
                            lastObservedAtEpochMs = now,
                            lastObservedElapsedRealtimeMs = elapsed,
                            outcome = OutageOutcome.ONGOING,
                            category = if (origin.transport == OutageOriginTransport.WIFI || initialNet.isWifiConnected) OutageCategory.ANDROID_VALIDATION_FAILURE else OutageCategory.CONFIRMED_DEVICE_DISCONNECTION,
                            networkProfileName = activeProfileName,
                            wifiConnectedAtStart = origin.transport == OutageOriginTransport.WIFI || initialNet.isWifiConnected,
                            gatewayIpAtStart = origin.gatewayIp,
                            vpnActiveAtStart = initialNet.vpnActive,
                            validatedAtStart = initialNet.isValidated && !initialDownBehindMobile,
                            rssiDbmAtStart = initialNet.rssiDbm,
                            note = if (initialDownBehindMobile) "Wi-Fi had no internet. The phone was using mobile data." else "Monitoring started while offline/unvalidated"
                        )
                        activeOutage = outage
                        activeOutageOrigin = origin
                        repository.recordOutageEvent(outage, expectedEpoch = epoch)
                    }
                }
            }
            serviceScope.launch {
                while (true) {
                    delay(STILL_WORKING_INTERVAL_MS)
                    evalMutex.withLock { activeSessionEpoch?.let(repository::epochFor)?.let { noteStillWorking(it) } }
                }
            }
            runCatching {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                callbackRegistered = true
            }
            runCatching {
                connectivityManager.registerNetworkCallback(
                    android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                    wifiCallback
                )
                wifiCallbackRegistered = true
            }
        }

        _isRunning.value = true
        return START_NOT_STICKY
    }

    private fun stopMonitoringCleanly(turnOff: Boolean = false) {
        _isRunning.value = false
        if (callbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
        if (wifiCallbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(wifiCallback) }
            wifiCallbackRegistered = false
        }
        lastWifiValidated.clear()
        wifiJoinRecheckTimers.cancelAll()
        wifiDownTracker.reset()
        closeSession(turnOff)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Saves the end of this session in one write. [evalMutex] is released first, because a restore can hold the store
     * while it waits for that lock. A check that is already running finishes before the session is taken over.
     */
    private fun closeSession(turnOff: Boolean) {
        if (!sessionClosed.compareAndSet(false, true)) return
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        closingScope.launch {
            val (session, span, outage) = evalMutex.withLock {
                val taken = Triple(activeSessionEpoch, activeSpan, activeOutage)
                activeSessionEpoch = null
                activeSpan = null
                activeOutage = null
                activeOutageOrigin = null
                wifiWasDownBehindMobile = false
                taken
            }
            // C4 FIX: A reset or restore since this session began ends it for good, so a late write can never bring it back.
            val epoch = session?.let(repository::epochFor) ?: return@launch
            val endedSpan = span?.copy(
                endedAtEpochMs = now,
                endedElapsedRealtimeMs = elapsed,
                lastObservedAtEpochMs = now,
                lastObservedElapsedRealtimeMs = elapsed
            )
            // F6 FIX: Stopping monitoring records monitoringEndedAtEpochMs & MONITORING_ENDED —
            // NEVER sets confirmedRecoveredAtEpochMs or restoredAtEpochMs!
            val endedOutage = outage?.takeIf { it.outcome == OutageOutcome.ONGOING }?.let {
                it.copy(
                    lastObservedAtEpochMs = now,
                    lastObservedElapsedRealtimeMs = elapsed,
                    monitoringEndedAtEpochMs = now,
                    monitoringEndedElapsedRealtimeMs = elapsed,
                    outcome = OutageOutcome.MONITORING_ENDED,
                    note = "${it.note} (Monitoring stopped — recovery not confirmed)".trim()
                )
            }
            runCatching {
                repository.updateStoreResult(expectedEpoch = epoch) { saved ->
                    saved.copy(
                        monitoringSpans = (listOfNotNull(endedSpan) + saved.monitoringSpans.filterNot { it.id == endedSpan?.id }).take(500),
                        outageEvents = (listOfNotNull(endedOutage) + saved.outageEvents.filterNot { it.id == endedOutage?.id }).take(500),
                        monitoringSettings = if (turnOff) saved.monitoringSettings.copy(enabled = false) else saved.monitoringSettings
                    )
                }
            }
        }
    }

    /** Saves that monitoring is still working, at most every ten minutes, so unwatched time is never counted. */
    private suspend fun noteStillWorking(epoch: Long) {
        val span = activeSpan ?: return
        val elapsed = SystemClock.elapsedRealtime()
        if (elapsed - (span.lastObservedElapsedRealtimeMs ?: 0L) < STILL_WORKING_INTERVAL_MS) return
        val seen = span.copy(lastObservedAtEpochMs = System.currentTimeMillis(), lastObservedElapsedRealtimeMs = elapsed)
        activeSpan = seen
        repository.upsertMonitoringSpan(seen, expectedEpoch = epoch)
    }

    override fun onDestroy() {
        _isRunning.value = false
        repository.registerMonitoringDrainHook(null)
        if (callbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
        if (wifiCallbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(wifiCallback) }
            wifiCallbackRegistered = false
        }
        lastWifiValidated.clear()
        wifiJoinRecheckTimers.cancelAll()
        wifiDownTracker.reset()
        closeSession(turnOff = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun scheduleWifiJoinRecheck(handle: Long, delayMs: Long) {
        wifiJoinRecheckTimers.scheduleIfAbsent(handle) {
            serviceScope.launch {
                val targetElapsed = SystemClock.elapsedRealtime() + delayMs
                while (true) {
                    val remaining = targetElapsed - SystemClock.elapsedRealtime()
                    if (remaining <= 0L) break
                    delay(remaining)
                }
                evaluateNetworkChange("Wi-Fi remained unvalidated after joining", callbackNetworkHandle = handle, isScheduledRecheck = true)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun evaluateNetworkChange(
        triggerReason: String,
        callbackNetworkHandle: Long? = null,
        isScheduledRecheck: Boolean = false
    ) {
        serviceScope.launch {
            evalMutex.withLock {
                // C4 FIX: Only a reset or restore ends the session. Choosing or deleting a saved network moves the epoch
                // on as well, and monitoring carries on under the new one.
                val session = activeSessionEpoch ?: return@withLock
                val epoch = repository.epochFor(session)
                if (epoch == null) {
                    stopMonitoringCleanly()
                    return@withLock
                }
                activeSessionEpoch = epoch
                val store = repository.loadStore()
                val settings = store.monitoringSettings
                if (!settings.enabled || settings.batteryMode == MonitoringBatteryMode.MANUAL_ONLY) {
                    stopMonitoringCleanly(turnOff = true)
                    return@withLock
                }
                noteStillWorking(epoch)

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
                val now = System.currentTimeMillis()
                val elapsed = SystemClock.elapsedRealtime()
                val wifiReading = readWifi()
                val wifiState = wifiReading.state
                val wifiGateway = wifiReading.gatewayIp
                val wasDownBehindMobile = wifiWasDownBehindMobile
                // Only treat Wi-Fi as down behind mobile data if this Wi-Fi connection was validated earlier
                // in this session, or remains unvalidated 30 seconds after joining (one scheduled re-check).
                val wifiEval = wifiDownTracker.evaluate(
                    wifiState = wifiState,
                    wifiHandle = wifiReading.networkHandle,
                    current = current,
                    elapsedMs = elapsed,
                    isScheduledRecheck = isScheduledRecheck
                )
                if (wifiState == WifiState.ONLINE && wifiReading.networkHandle != null) {
                    wifiJoinRecheckTimers.cancel(wifiReading.networkHandle)
                } else if (wifiState == WifiState.NO_INTERNET && wifiEval.scheduleRecheckForHandle != null) {
                    scheduleWifiJoinRecheck(wifiEval.scheduleRecheckForHandle, wifiEval.recheckDelayMs)
                }
                val downBehindMobile = wifiEval.isDownBehindMobile
                wifiWasDownBehindMobile = downBehindMobile
                if (previous == null) return@withLock

                val boot = currentBootId(this@NetworkMonitorService)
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
                val wasHealthy = previous.isValidated && previous.transportLabel != "None" && !wasDownBehindMobile
                val isHealthy = current.isValidated && current.transportLabel != "None" && !downBehindMobile

                if (wasHealthy && !isHealthy && activeOutage == null) {
                    val origin = OutageRecoveryEvaluator.originOnStart(
                        previous = previous,
                        current = current,
                        wifiState = wifiState,
                        wifiGateway = wifiGateway,
                        downBehindMobile = downBehindMobile
                    )
                    val cat = when {
                        downBehindMobile -> OutageCategory.ANDROID_VALIDATION_FAILURE
                        origin.transport == OutageOriginTransport.WIFI && !current.isWifiConnected -> OutageCategory.WIFI_INTERRUPTION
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
                        wifiConnectedAtStart = origin.transport == OutageOriginTransport.WIFI || current.isWifiConnected,
                        gatewayIpAtStart = origin.gatewayIp,
                        vpnActiveAtStart = current.vpnActive,
                        validatedAtStart = current.isValidated && !downBehindMobile,
                        rssiDbmAtStart = current.rssiDbm,
                        note = if (downBehindMobile) "Wi-Fi had no internet. The phone was using mobile data." else triggerReason
                    )
                    activeOutage = outage
                    activeOutageOrigin = origin
                    repository.recordOutageEvent(outage, expectedEpoch = epoch)
                } else if (activeOutage != null && !isHealthy) {
                    // Refresh lastObserved heartbeat while still observing outage
                    val refreshed = activeOutage!!.copy(lastObservedAtEpochMs = now, lastObservedElapsedRealtimeMs = elapsed)
                    activeOutage = refreshed
                    repository.recordOutageEvent(refreshed, expectedEpoch = epoch)
                } else if (activeOutage != null && isHealthy) {
                    // Decide recovery strictly from how the outage STARTED, never from the last transient snapshot.
                    val origin = activeOutageOrigin ?: OutageOrigin(
                        transport = if (activeOutage!!.wifiConnectedAtStart) OutageOriginTransport.WIFI else OutageOriginTransport.OTHER,
                        gatewayIp = activeOutage!!.gatewayIpAtStart
                    )
                    val outcome = OutageRecoveryEvaluator.evaluateRecoveryOutcome(
                        origin = origin,
                        current = current,
                        wifiState = wifiState,
                        wifiGateway = wifiGateway
                    )
                    val closed = if (outcome == OutageOutcome.CONFIRMED_RECOVERY) {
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
                    activeOutageOrigin = null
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
            Intent(this, NetworkMonitorService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_TURN_OFF, true),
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

enum class OutageOriginTransport { WIFI, ETHERNET, MOBILE_DATA, OTHER }

/**
 * Manages at most one active join-recheck timer per Wi-Fi network handle so losing an older
 * Wi-Fi connection never cancels a newer connection's pending timer.
 */
internal class WifiJoinRecheckTimers {
    private val jobs = ConcurrentHashMap<Long, Job>()

    fun scheduleIfAbsent(handle: Long, launch: () -> Job): Boolean {
        if (jobs[handle]?.isActive == true) return false
        val job = launch()
        val prev = jobs.putIfAbsent(handle, job)
        if (prev != null && prev.isActive) {
            job.cancel()
            return false
        }
        jobs[handle] = job
        job.invokeOnCompletion { jobs.remove(handle, job) }
        return true
    }

    fun cancel(handle: Long) {
        jobs.remove(handle)?.cancel()
    }

    fun cancelAll() {
        val keys = jobs.keys.toList()
        for (k in keys) jobs.remove(k)?.cancel()
    }

    fun hasActiveTimer(handle: Long): Boolean = jobs[handle]?.isActive == true
}

internal class WifiDownBehindMobileTracker(
    val graceMs: Long = 30_000L
) {
    data class Evaluation(
        val isDownBehindMobile: Boolean,
        val scheduleRecheckForHandle: Long? = null,
        val recheckDelayMs: Long = 0L
    )

    private val validatedHandles = HashSet<Long>()
    private val firstUnvalidatedAtMs = HashMap<Long, Long>()
    private val recheckScheduledHandles = HashSet<Long>()

    @Synchronized
    fun onWifiLost(handle: Long) {
        validatedHandles.remove(handle)
        firstUnvalidatedAtMs.remove(handle)
        recheckScheduledHandles.remove(handle)
    }

    @Synchronized
    fun reset() {
        validatedHandles.clear()
        firstUnvalidatedAtMs.clear()
        recheckScheduledHandles.clear()
    }

    @Synchronized
    fun evaluate(
        wifiState: NetworkMonitorService.WifiState,
        wifiHandle: Long?,
        current: NetworkContextInfo,
        elapsedMs: Long,
        isScheduledRecheck: Boolean = false
    ): Evaluation {
        if (wifiState == NetworkMonitorService.WifiState.ONLINE && wifiHandle != null) {
            validatedHandles.add(wifiHandle)
            firstUnvalidatedAtMs.remove(wifiHandle)
            recheckScheduledHandles.remove(wifiHandle)
            return Evaluation(isDownBehindMobile = false)
        }
        if (wifiState != NetworkMonitorService.WifiState.NO_INTERNET || wifiHandle == null) {
            return Evaluation(isDownBehindMobile = false)
        }
        // Only applies when the phone is still online on mobile data behind an unvalidated Wi-Fi link.
        if (current.isWifiConnected || !current.isValidated) {
            return Evaluation(isDownBehindMobile = false)
        }
        // Previously validated in this session -> real outage, report straight away.
        if (wifiHandle in validatedHandles) {
            return Evaluation(isDownBehindMobile = true)
        }
        // Freshly joined Wi-Fi -> wait graceMs (30s) and schedule at most one re-check.
        val firstSeen = firstUnvalidatedAtMs.getOrPut(wifiHandle) { elapsedMs }
        val waited = (elapsedMs - firstSeen).coerceAtLeast(0L)
        if (waited >= graceMs) {
            recheckScheduledHandles.remove(wifiHandle)
            return Evaluation(isDownBehindMobile = true)
        }
        val shouldSchedule = if (isScheduledRecheck) {
            recheckScheduledHandles.add(wifiHandle)
            true
        } else {
            recheckScheduledHandles.add(wifiHandle)
        }
        return Evaluation(
            isDownBehindMobile = false,
            scheduleRecheckForHandle = if (shouldSchedule) wifiHandle else null,
            recheckDelayMs = if (shouldSchedule) (graceMs - waited).coerceAtLeast(1L) else 0L
        )
    }
}

data class OutageOrigin(
    val transport: OutageOriginTransport,
    val gatewayIp: String? = null,
    val wifiSsid: String? = null
)

internal object OutageRecoveryEvaluator {

    private fun hasWifi(net: NetworkContextInfo): Boolean =
        net.transportLabel.contains("Wi-Fi", ignoreCase = true)

    private fun hasEthernet(net: NetworkContextInfo): Boolean =
        net.transportLabel.contains("Ethernet", ignoreCase = true)

    private fun hasMobileData(net: NetworkContextInfo): Boolean =
        net.transportLabel.contains("Mobile Data", ignoreCase = true) ||
            net.transportLabel.contains("Cellular", ignoreCase = true)

    fun originOnStart(
        previous: NetworkContextInfo,
        current: NetworkContextInfo,
        wifiState: NetworkMonitorService.WifiState,
        wifiGateway: String?,
        downBehindMobile: Boolean
    ): OutageOrigin {
        if (downBehindMobile) {
            return OutageOrigin(
                transport = OutageOriginTransport.WIFI,
                gatewayIp = wifiGateway ?: previous.gatewayIp,
                wifiSsid = previous.wifiSsid ?: current.wifiSsid
            )
        }
        return when {
            hasEthernet(previous) -> OutageOrigin(
                transport = OutageOriginTransport.ETHERNET,
                gatewayIp = previous.gatewayIp ?: current.gatewayIp
            )
            hasWifi(previous) -> OutageOrigin(
                transport = OutageOriginTransport.WIFI,
                gatewayIp = wifiGateway ?: previous.gatewayIp ?: current.gatewayIp,
                wifiSsid = previous.wifiSsid ?: current.wifiSsid
            )
            hasMobileData(previous) -> OutageOrigin(
                transport = OutageOriginTransport.MOBILE_DATA
            )
            previous.isWifiConnected && wifiState != NetworkMonitorService.WifiState.ABSENT -> OutageOrigin(
                transport = OutageOriginTransport.WIFI,
                gatewayIp = wifiGateway ?: previous.gatewayIp ?: current.gatewayIp,
                wifiSsid = previous.wifiSsid ?: current.wifiSsid
            )
            else -> OutageOrigin(
                transport = OutageOriginTransport.OTHER,
                gatewayIp = previous.gatewayIp ?: current.gatewayIp
            )
        }
    }

    fun originWhenStartedOffline(
        initialNet: NetworkContextInfo,
        wifiState: NetworkMonitorService.WifiState,
        wifiGateway: String?,
        downBehindMobile: Boolean
    ): OutageOrigin = when {
        downBehindMobile || hasWifi(initialNet) || wifiState == NetworkMonitorService.WifiState.NO_INTERNET -> OutageOrigin(
            transport = OutageOriginTransport.WIFI,
            gatewayIp = wifiGateway ?: initialNet.gatewayIp,
            wifiSsid = initialNet.wifiSsid
        )
        hasEthernet(initialNet) -> OutageOrigin(
            transport = OutageOriginTransport.ETHERNET,
            gatewayIp = initialNet.gatewayIp
        )
        hasMobileData(initialNet) -> OutageOrigin(
            transport = OutageOriginTransport.MOBILE_DATA
        )
        initialNet.isWifiConnected -> OutageOrigin(
            transport = OutageOriginTransport.WIFI,
            gatewayIp = wifiGateway ?: initialNet.gatewayIp,
            wifiSsid = initialNet.wifiSsid
        )
        else -> OutageOrigin(
            transport = OutageOriginTransport.OTHER,
            gatewayIp = initialNet.gatewayIp
        )
    }

    /**
     * Decides CONFIRMED_RECOVERY vs NETWORK_SWITCHED strictly from how the outage started ([origin]),
     * never from the last transient snapshot before connectivity returned.
     */
    fun evaluateRecoveryOutcome(
        origin: OutageOrigin,
        current: NetworkContextInfo,
        wifiState: NetworkMonitorService.WifiState,
        wifiGateway: String?
    ): OutageOutcome {
        return when (origin.transport) {
            OutageOriginTransport.WIFI -> {
                val wifiValidated = wifiState == NetworkMonitorService.WifiState.ONLINE
                if (!wifiValidated) return OutageOutcome.NETWORK_SWITCHED
                if (origin.wifiSsid != null && current.wifiSsid != null && origin.wifiSsid != current.wifiSsid) {
                    return OutageOutcome.NETWORK_SWITCHED
                }
                val gwNow = wifiGateway ?: if (hasWifi(current) || current.isWifiConnected) current.gatewayIp else null
                val sameGateway = if (origin.gatewayIp != null) {
                    gwNow != null && gwNow == origin.gatewayIp
                } else {
                    true
                }
                if (sameGateway) OutageOutcome.CONFIRMED_RECOVERY else OutageOutcome.NETWORK_SWITCHED
            }
            OutageOriginTransport.MOBILE_DATA -> {
                val mobileValidated = hasMobileData(current) && !hasWifi(current) && !hasEthernet(current) && current.isValidated
                if (mobileValidated) OutageOutcome.CONFIRMED_RECOVERY else OutageOutcome.NETWORK_SWITCHED
            }
            OutageOriginTransport.ETHERNET -> {
                val ethValidated = hasEthernet(current) && current.isValidated
                if (!ethValidated) return OutageOutcome.NETWORK_SWITCHED
                val sameGateway = origin.gatewayIp == null || current.gatewayIp == null || origin.gatewayIp == current.gatewayIp
                if (sameGateway) OutageOutcome.CONFIRMED_RECOVERY else OutageOutcome.NETWORK_SWITCHED
            }
            OutageOriginTransport.OTHER -> {
                if (!current.isValidated || current.transportLabel == "None") return OutageOutcome.NETWORK_SWITCHED
                val sameGateway = origin.gatewayIp == null || current.gatewayIp == null || origin.gatewayIp == current.gatewayIp
                if (sameGateway) OutageOutcome.CONFIRMED_RECOVERY else OutageOutcome.NETWORK_SWITCHED
            }
        }
    }
}
