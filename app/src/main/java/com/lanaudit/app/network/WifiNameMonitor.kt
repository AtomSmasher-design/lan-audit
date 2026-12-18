package com.lanaudit.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reads the connected Wi-Fi SSID & BSSID reliably on Android 12+ (API 31+).
 *
 * From Android 12+, plain getNetworkCapabilities().transportInfo strips SSID/BSSID even with
 * fine location granted. Android supplies them to a NetworkCallback registered with
 * FLAG_INCLUDE_LOCATION_INFO. Held in memory only.
 */
object WifiNameMonitor {

    data class Reading(val networkHandle: Long, val ssid: String?, val bssid: String?) {
        override fun toString() = "Reading(named=${ssid != null})"
    }

    private val _reading = MutableStateFlow<Reading?>(null)
    val reading: StateFlow<Reading?> = _reading.asStateFlow()

    private var callback: ConnectivityManager.NetworkCallback? = null

    /** Re-registers each time, because Android fixes what a callback may see when registered. */
    @Synchronized
    fun refresh(context: Context, permissionGranted: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        stop(cm)
        if (!permissionGranted) {
            _reading.value = null
            return
        }
        val next = createCallback()
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        if (runCatching { cm.registerNetworkCallback(request, next) }.isSuccess) callback = next
    }

    /** Stops listening while backgrounded. Keeps last reading for the same handle until network is lost. */
    @Synchronized
    fun pause(context: Context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        stop(cm)
    }

    private fun stop(cm: ConnectivityManager) {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
    }

    /** The reading for [networkHandle], or null when it belongs to another connection. */
    fun current(networkHandle: Long?): Reading? = _reading.value?.takeIf { it.networkHandle == networkHandle }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun createCallback() = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val info = caps.transportInfo as? WifiInfo ?: return
            accept(network.networkHandle, info.ssid, info.bssid)
        }
        override fun onLost(network: Network) {
            if (_reading.value?.networkHandle == network.networkHandle) _reading.value = null
        }
    }

    internal fun accept(handle: Long, rawSsid: String?, rawBssid: String?) {
        val ssid = cleanSsid(rawSsid)
        val old = _reading.value
        // A hidden name on the same connection never replaces one Android already supplied.
        if (ssid == null && old?.networkHandle == handle && old.ssid != null) return
        _reading.value = Reading(handle, ssid, cleanBssid(rawBssid))
    }

    fun cleanSsid(raw: String?): String? = raw
        ?.takeUnless { it.equals("<unknown ssid>", true) }
        ?.removeSurrounding("\"")
        ?.takeIf { it.isNotBlank() }

    fun cleanBssid(raw: String?): String? = raw?.uppercase()
        ?.takeUnless { it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
}
