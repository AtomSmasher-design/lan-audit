package com.lanaudit.app.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lanaudit.app.network.SignalDiagnosticsMath
import com.lanaudit.app.ui.theme.AuditColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class Radio(val name: String, val mhz: Int, val level: Int, val seen: Long, val connected: Boolean, val kind: WifiKind = WifiKind.OTHER, val exact: Boolean = false, val bssid: String? = null)
internal fun radioName(raw: String?): String = raw?.filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
    ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "Hidden network"
internal fun orderRadios(rows: List<Radio>) = rows.sortedWith(compareByDescending<Radio> { it.connected }.thenByDescending { it.level })

@Suppress("DEPRECATION", "MissingPermission")
private fun readRadios(wifi: WifiManager, bssid: String?): List<Radio>? = try {
    orderRadios(wifi.scanResults.map { row ->
        val label = if (Build.VERSION.SDK_INT >= 33) row.wifiSsid?.toString()?.removeSurrounding("\"") else row.SSID
        Radio(radioName(label), row.frequency, row.level, row.timestamp / 1000,
            !bssid.isNullOrBlank() && row.BSSID.equals(bssid, true),
            if (Build.VERSION.SDK_INT >= 33) wifiKind(row.securityTypes.toSet()) else wifiKindFromCapabilities(row.capabilities),
            if (Build.VERSION.SDK_INT >= 33) {
                row.wifiSsid?.bytes?.contentEquals(label?.toByteArray()) == true && exactName(label)
            } else {
                exactName(label)
            }, row.BSSID)
    })
} catch (_: SecurityException) { null } catch (_: RuntimeException) { null }

@Suppress("DEPRECATION", "MissingPermission")
@Composable
internal fun NearbyWifiCard(
    granted: Boolean,
    bssid: String?,
    request: () -> Unit,
    onBeforeExternalLaunch: () -> Unit = {},
    makerRevision: Int = 0,
    onSearchMakers: (List<String>) -> Unit = {}
) {
    val context = LocalContext.current.applicationContext
    val wifi = remember { context.getSystemService(Context.WIFI_SERVICE) as? WifiManager }
    var rows by remember(granted, bssid) { mutableStateOf<List<Radio>>(emptyList()) }
    var expanded by remember { mutableStateOf(false) }
    var status by remember(granted) { mutableStateOf("Reading Android Wi-Fi results…") }
    var busy by remember(granted) { mutableStateOf(false) }
    var trigger by remember(granted, bssid) { mutableIntStateOf(0) }
    var selected by remember(granted) { mutableStateOf<Radio?>(null) }
    var message by remember { mutableStateOf("") }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { trigger = 0; resumed++ }
    LaunchedEffect(rows) {
        val addresses = rows.mapNotNull { row -> row.bssid?.let(com.lanaudit.app.data.OuiDatabase::accessPointBase) }.distinct()
        if (addresses.isNotEmpty()) onSearchMakers(addresses)
    }
    WifiJoin(selected, { selected = null }, { message = it }, onBeforeExternalLaunch)
    LaunchedEffect(granted, bssid, trigger, resumed) {
        if (!granted || wifi == null) return@LaunchedEffect
        busy = true
        try {
            val locationOn = com.lanaudit.app.network.NetworkInfoProvider.isSystemLocationEnabled(context)
            val cached = withContext(Dispatchers.IO) { readRadios(wifi, wifi.connectionInfo?.bssid ?: bssid) }
            rows = cached.orEmpty()
            status = when {
                !wifi.isWifiEnabled -> "Wi-Fi is off. Results may be from an earlier scan."
                !locationOn -> "System Location is turned off. Enable Location in Android quick settings to scan nearby Wi-Fi."
                cached == null -> "Android withheld results. Check precise location access and the Location switch."
                rows.isEmpty() -> "No results yet. Tap Scan nearby Wi-Fi."
                else -> "Latest results supplied by Android."
            }
            if (trigger == 0 || !wifi.isWifiEnabled || !locationOn || cached == null) return@LaunchedEffect
            val before = SystemClock.elapsedRealtime()
            val accepted = withContext(Dispatchers.IO) { runCatching { wifi.startScan() }.getOrDefault(false) }
            if (!accepted) {
                status = "Android declined a new scan. Showing available results. Try again later."
                return@LaunchedEffect
            }
            status = "Waiting for fresh Wi-Fi results…"
            repeat(6) {
                delay(1500)
                val latest = withContext(Dispatchers.IO) { readRadios(wifi, wifi.connectionInfo?.bssid ?: bssid) }
                if (latest == null) {
                    rows = emptyList()
                    status = "Access unavailable. Check Location and app permissions."
                    return@LaunchedEffect
                }
                if (latest.any { it.seen >= before }) {
                    rows = latest
                    status = "Updated by Android. Multiple access points can share a name."
                    return@LaunchedEffect
                }
            }
            status = "No fresh results yet. Showing the last available list."
        } finally { busy = false }
    }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Nearby Wi-Fi", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
            WifiDirectShortcut()
            when {
                wifi == null -> Text("Wi-Fi is unavailable on this device.")
                !granted -> {
                    Text("Android requires precise location access to show nearby network names. This list stays on this screen.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = request) { Text("Allow Wi-Fi names") }
                }
                else -> {
                    if (message.isNotEmpty()) Text(message)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    OutlinedButton(enabled = !busy, onClick = { trigger++ }) { Text(if (busy) "Checking…" else "Scan nearby Wi-Fi") }
                    if (rows.isNotEmpty()) Text("${rows.size} access points · These are Wi-Fi broadcasts, not a count of devices in this room. Silent receivers are invisible.",
                        style = MaterialTheme.typography.bodySmall)
                    rows.take(if (expanded) rows.size else 4).forEach { row ->
                        HorizontalDivider(color = AuditColors.Border)
                        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Network details") {
                            message = ""
                            selected = row
                        }.padding(vertical = 8.dp)) {
                        Text(row.name, color = if (row.connected) AuditColors.Cyan else AuditColors.TextPrimary,
                            style = MaterialTheme.typography.titleSmall)
                        val maker = remember(row.bssid, makerRevision) { com.lanaudit.app.data.OuiDatabase.accessPointMaker(row.bssid) }
                        Text("Manufacturer: " + when {
                            maker == null -> "not identified"
                            maker.second -> "probably ${maker.first}"
                            else -> maker.first
                        }, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                        Text(if (row.connected) "Manage Wi-Fi ›" else "Connect ›", color = AuditColors.Cyan)
                        val channel = SignalDiagnosticsMath.frequencyToChannel(row.mhz)?.toString() ?: "?"
                        val band = SignalDiagnosticsMath.frequencyToBandLabel(row.mhz)
                        val age = ((SystemClock.elapsedRealtime() - row.seen).coerceAtLeast(0) / 1000)
                        val stamp = if (age < 60) "under 1 min" else "${age / 60} min ago"
                        Text((if (row.connected) "Connected · " else "") + "$band · Ch $channel · ${row.level} dBm · $stamp",
                            style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    }
                    }
                    if (rows.size > 4) TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Show fewer" else "Show all ${rows.size} access points")
                    }
                }
            }
        }
    }
}

@Composable
private fun WifiDirectShortcut() {
    val context = LocalContext.current
    val supported = remember(context) {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WIFI_DIRECT)
    }
    if (!supported) return
    var fallback by remember { mutableStateOf(false) }
    Text("Wi-Fi Direct can show discoverable peers without a shared router. They may be outside this room. LAN Audit does not pair or save them.",
        style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
    OutlinedButton(onClick = {
        val direct = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .setClassName("com.android.settings", "com.android.settings.Settings\$WifiP2pSettingsActivity")
        fallback = runCatching { context.startActivity(direct) }.isFailure
        if (fallback) {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
        }
    }) { Text("Open Wi-Fi Direct") }
    if (fallback) Text("Look for Wi-Fi Direct in Android Wi-Fi settings. Your phone may hide this option.",
        style = MaterialTheme.typography.bodySmall)
}
