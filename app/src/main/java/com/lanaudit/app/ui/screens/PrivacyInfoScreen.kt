package com.lanaudit.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyInfoScreen(
    storageSummary: String,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background, titleContentColor = AuditColors.TextPrimary),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                title = { Text("Privacy Information", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                PrivacySection(
                    title = "1. Offline-First Design",
                    body = "LAN Audit contains zero advertising SDKs, zero analytics libraries, zero Crashlytics/telemetry, and zero cloud accounts. Device discovery, baseline comparison, security scoring, and PDF/CSV report generation run on your device.\n• Reverse DNS: During an audit, local IP addresses are looked up through the DNS server your phone uses.\n• Manufacturer search: Only while it is switched on in Settings, the first 6 to 9 characters of each new MAC address are sent to maclookup.app over HTTPS to find its maker. That service also sees your internet address. Full MAC addresses, IP addresses on your network, device names and Wi-Fi names are never sent. The built-in manufacturer list works without it."
                )
            }
            item {
                PrivacySection(
                    title = "2. Exactly What Is Stored Locally",
                    body = "• Storage status: $storageSummary\n• Stored data: Saved network profiles and trusted baselines, completed audit snapshots, device aliases/owners/rooms/notes, trust classifications, security checklists, room-by-room signal survey samples, local latency measurements, and timeline logs.\n• Never stored: Router login passwords, RTSP stream passwords (kept transiently in memory only during external player launch), or advertising IDs."
                )
            }
            item {
                PrivacySection(
                    title = "3. Encryption & Android Backup Exclusions",
                    body = "• Local persistent audit files are stored in private app storage and encrypted with AES-256-GCM using a hardware-backed Android Keystore key.\n• Android Auto Backup is explicitly disabled (android:allowBackup=\"false\") with both legacy fullBackupContent and Android 12+ dataExtractionRules excluding cloud backup and device-to-device transfer so your network inventory is never uploaded to Google Drive."
                )
            }
            item {
                PrivacySection(
                    title = "4. Permissions & Optional Features",
                    body = "• Network & Wi-Fi state: Required to read local subnet, gateway, DNS, and run local LAN discovery.\n• Location (Optional): Required by Android only if you choose to view Wi-Fi SSID/BSSID or nearby channel congestion.\n• Notifications & Foreground Service (Optional): Used only if you explicitly start local passive network change monitoring.\n• Shizuku (Optional): Used solely to read local neighbour table entries (ip neigh) for MAC addresses on Android 10+.\n• Optional Online Diagnostics (Disabled by default): Requires opting in under Settings and confirming a pre-flight disclosure before contacting any external endpoint."
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun PrivacySection(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, AuditColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = AuditColors.Cyan)
            Text(body, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
        }
    }
}
