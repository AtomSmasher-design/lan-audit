package com.lanaudit.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiInfo
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lanaudit.app.network.SignalDiagnosticsMath

internal enum class WifiKind(val label: String) {
    OPEN("Open • no encryption"), PSK("WPA/WPA2 Personal"), SAE("WPA3 Personal"),
    OTHER("Check security in Android")
}

internal fun wifiKind(types: Set<Int>): WifiKind {
    if (types.isEmpty()) return WifiKind.OTHER
    // Never downgrade OWE (Enhanced Open), Enterprise (EAP), WAPI, or WEP
    if (WifiInfo.SECURITY_TYPE_OWE in types ||
        WifiInfo.SECURITY_TYPE_EAP in types ||
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE in types ||
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT in types ||
        WifiInfo.SECURITY_TYPE_WEP in types
    ) return WifiKind.OTHER
    return when {
        WifiInfo.SECURITY_TYPE_SAE in types -> WifiKind.SAE
        WifiInfo.SECURITY_TYPE_PSK in types -> WifiKind.PSK
        types == setOf(WifiInfo.SECURITY_TYPE_OPEN) -> WifiKind.OPEN
        else -> WifiKind.OTHER
    }
}

internal fun wifiKindFromCapabilities(caps: String?): WifiKind {
    if (caps.isNullOrBlank()) return WifiKind.OTHER
    val u = caps.uppercase()
    if ("EAP" in u || "OWE" in u || "WEP" in u || "WAPI" in u) return WifiKind.OTHER
    return when {
        "SAE" in u -> WifiKind.SAE
        "PSK" in u -> WifiKind.PSK
        else -> WifiKind.OPEN
    }
}

internal fun exactName(raw: String?) = raw != null && raw.isNotBlank() &&
    raw != "<unknown ssid>" && raw == radioName(raw) && raw.toByteArray().size <= 32 && '\uFFFD' !in raw

internal fun canSubmit(kind: WifiKind, key: String) = when (kind) {
    WifiKind.OPEN -> key.isEmpty()
    WifiKind.OTHER -> false
    else -> key.length in 8..63 && key.all { it.code in 32..126 }
}

@RequiresApi(30)
private fun saveIntent(context: Context, row: Radio, key: String): Intent {
    require(row.exact && !row.connected && canSubmit(row.kind, key))
    val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
    val target = requireNotNull(context.packageManager.resolveActivity(intent,
        PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo)
    intent.setClassName(target.packageName, target.name)
    val builder = WifiNetworkSuggestion.Builder().setSsid(row.name)
    when (row.kind) {
        WifiKind.PSK -> builder.setWpa2Passphrase(key)
        WifiKind.SAE -> builder.setWpa3Passphrase(key)
        WifiKind.OPEN -> Unit
        else -> error("Unsupported network")
    }
    return intent.putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(builder.build()))
}

@Composable
internal fun WifiJoin(
    row: Radio?,
    close: () -> Unit,
    report: (String) -> Unit,
    onBeforeExternalLaunch: () -> Unit = {}
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val result = if (Build.VERSION.SDK_INT >= 30)
            response.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)?.firstOrNull() else null
        report(when {
            response.resultCode != Activity.RESULT_OK -> "Request cancelled or declined."
            result == Settings.ADD_WIFI_RESULT_SUCCESS -> "Network saved. Check the Connected label to confirm the switch."
            result == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS -> "Already saved. Choose this network in Android Wi-Fi settings."
            else -> "Save unconfirmed. Check Android Wi-Fi settings."
        })
    }
    if (row == null) return
    var key by remember(row) { mutableStateOf("") }
    var error by remember(row) { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { key = "" }
    val direct = Build.VERSION.SDK_INT >= 30 && row.exact && !row.connected && row.kind != WifiKind.OTHER
    val settings = {
        key = ""
        close()
        onBeforeExternalLaunch()
        try {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        } catch (_: RuntimeException) { report("Open Wi-Fi from your phone settings.") }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { key = ""; close() },
        title = { Text(row.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text((if (row.connected) "Connected • " else "") + row.kind.label)
                Text(SignalDiagnosticsMath.frequencyToBandLabel(row.mhz) + " • Channel " +
                    (SignalDiagnosticsMath.frequencyToChannel(row.mhz) ?: "?") + " • " + row.level + " dBm")
                if (direct) {
                    Text("Android will ask to save this network and try to connect. This can update an existing password. Android chooses the access point.")
                    if (row.kind == WifiKind.OPEN) Text("Only join an open network you trust.")
                    else {
                        OutlinedTextField(value = key, onValueChange = { key = it; error = null },
                            label = { Text("Wi-Fi password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                        Text("LAN Audit passes the password to Android without saving it.", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = settings) { Text("Already saved? Open Wi-Fi settings") }
                } else Text(when {
                    row.connected -> "Manage automatic connection and view connection details in Android."
                    !row.exact -> "Choose the network by its full name in Android. For a hidden name, use Add network."
                    else -> "Select this network in Android Wi-Fi settings to connect."
                })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (direct && Build.VERSION.SDK_INT >= 30) {
                Button(onClick = {
                    if (!canSubmit(row.kind, key)) {
                        error = "Use 8–63 printable ASCII characters or open Wi-Fi settings for other formats."
                    } else try {
                        val intent = saveIntent(context, row, key)
                        key = ""
                        onBeforeExternalLaunch()
                        launcher.launch(intent)
                        close()
                    } catch (_: RuntimeException) {
                        key = ""
                        error = "Android could not open the confirmation. Use Wi-Fi settings instead."
                    }
                }) { Text("Save & connect") }
            } else Button(onClick = settings) { Text("Wi-Fi settings") }
        },
        dismissButton = { TextButton(onClick = { key = ""; close() }) { Text("Cancel") } }
    )
}
