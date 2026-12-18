package com.lanaudit.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.model.ShizukuState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlinx.coroutines.sync.withLock
import com.lanaudit.app.network.ArpTableReader

class ShizukuArpBridge(private val context: Context) {

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_PLAY_STORE_URL =
            "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api"
        private const val REQUEST_CODE_SHIZUKU = 4107
    }

    private val lock = kotlinx.coroutines.sync.Mutex()
    private val _lookup = MutableStateFlow(MacLookup())
    val lookup = _lookup.asStateFlow()
    private val readerPrefs = context.getSharedPreferences("local_reader_choice", Context.MODE_PRIVATE)
    @Volatile private var preferCompatibility = readerPrefs.getBoolean("compatibility", false)

    private val _state = MutableStateFlow(computeState())
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshState()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshState()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                refreshState()
            }
        }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refreshState()
    }

    fun refreshState(): ShizukuState {
        val next = computeState()
        if (next != ShizukuState.READY) {
            _lookup.value = MacLookup()
        }
        _state.value = next
        return next
    }

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
                } else {
                    refreshState()
                }
            }
        }
    }

    fun isShizukuInstalled(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun computeState(): ShizukuState {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) {
            return if (isShizukuInstalled()) {
                ShizukuState.NOT_RUNNING
            } else {
                ShizukuState.NOT_INSTALLED
            }
        }
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            return ShizukuState.NOT_RUNNING
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) ShizukuState.READY else ShizukuState.PERMISSION_REQUIRED
    }

    // Fixed, read-only fallback for Shizuku versions exposing the older process API.
    // Requires the same user-granted Shizuku permission as the regular service.
    private fun compatibilityRead(): String? {
        val server = moe.shizuku.server.IShizukuService.Stub.asInterface(Shizuku.getBinder()) ?: return null
        val combined = StringBuilder()
        fun runCmd(header: String, vararg cmd: String) {
            runCatching {
                val process = server.newProcess(cmd, null, null) ?: return
                try {
                    val text = android.os.ParcelFileDescriptor.AutoCloseInputStream(process.inputStream)
                        .bufferedReader().use { it.readText() }
                    if (process.waitFor() == 0 && text.isNotBlank()) {
                        combined.appendLine(header)
                        combined.appendLine(text)
                    }
                } finally {
                    runCatching { process.destroy() }
                }
            }
        }
        runCmd("#IP_NEIGH", "/system/bin/ip", "neigh", "show")
        runCmd("#PROC_ARP", "/system/bin/cat", "/proc/net/arp")
        val result = combined.toString()
        return result.takeIf { it.isNotBlank() && (it.contains("HW address") || it.contains("#IP_NEIGH")) }
    }

    suspend fun readNeighborTableRaw(gateway: String?): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (refreshState() != ShizukuState.READY) return@withLock null
            _lookup.value = MacLookup(busy = true)
            var failure = "Reader disconnected"
            var raw: String? = null
            var compatibility = false
            try {
                for (legacy in listOf(preferCompatibility, !preferCompatibility)) {
                    if (refreshState() != ShizukuState.READY) return@withLock null
                    val attempt = try {
                        if (legacy) compatibilityRead() else readService()
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        if (!legacy) failure = when (e) {
                            is SecurityException -> "Reader permission denied"
                            is ReaderTimeout -> "Reader timed out after 30 s"
                            else -> "Reader connection failed"
                        }
                        null
                    }
                    if (!attempt.isNullOrBlank()) {
                        val entries = ArpTableReader.parseCombinedNeighborOutput(attempt)
                        if (entries.isNotEmpty() || attempt.contains("HW address") || attempt.contains("#IP_NEIGH")) {
                            if (raw == null || entries.isNotEmpty()) {
                                raw = if (raw == null) attempt else raw + "\n" + attempt
                                compatibility = compatibility || legacy
                            }
                            if (entries.isNotEmpty() && (!legacy || gateway.isNullOrBlank() || gateway in entries)) {
                                preferCompatibility = legacy
                                readerPrefs.edit().putBoolean("compatibility", legacy).apply()
                                break
                            }
                        } else if (!legacy) failure = "Neighbour table unavailable"
                    }
                }
                if (refreshState() != ShizukuState.READY) return@withLock null
                _lookup.value = MacLookup.result(raw, gateway, compatibility, failure)
                raw
            } finally {
                if (_lookup.value.busy) _lookup.value = MacLookup()
            }
        }
    }

    private class ReaderTimeout : Exception()
    private suspend fun readService(): String? {
        val deferred = CompletableDeferred<IArpReaderService?>()
        val args = Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ArpReaderUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("arp_reader")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
            .tag("lan_audit_arp_reader")

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = if (binder != null && binder.pingBinder()) {
                    IArpReaderService.Stub.asInterface(binder)
                } else {
                    null
                }
                if (!deferred.isCompleted) deferred.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!deferred.isCompleted) deferred.complete(null)
            }
        }

        return try {
            Shizuku.bindUserService(args, connection)
            val connected = withTimeoutOrNull(30_000L) { Result.success(deferred.await()) }
                ?: throw ReaderTimeout()
            connected.getOrNull()?.readNeighborTable()
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }

    fun release() {
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
    }
}

