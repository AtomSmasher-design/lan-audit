package com.lanaudit.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper

/**
 * Says when a connection joins, drops or gets new addresses while the app is open, so Home never stays "Offline" with
 * Start Audit switched off after Wi-Fi comes back. It reads and keeps nothing, and stops when the app leaves the screen.
 */
class ConnectionWatcher(context: Context, private val onChange: () -> Unit) {

    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val callbacks = mutableListOf<ConnectivityManager.NetworkCallback>()

    fun start() {
        stop()
        val main = Handler(Looper.getMainLooper())
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        // The connection in use covers mobile data and VPNs. Wi-Fi can also join or drop underneath one of those.
        register { manager.registerDefaultNetworkCallback(it, main) }
        register { manager.registerNetworkCallback(wifi, it, main) }
    }

    fun stop() {
        callbacks.forEach { runCatching { manager.unregisterNetworkCallback(it) } }
        callbacks.clear()
    }

    private fun register(request: (ConnectivityManager.NetworkCallback) -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChange()
            override fun onLost(network: Network) = onChange()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = onChange()
        }
        if (runCatching { request(callback) }.isSuccess) callbacks += callback
    }
}
