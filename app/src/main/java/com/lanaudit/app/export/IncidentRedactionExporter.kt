package com.lanaudit.app.export

import com.lanaudit.app.model.IncidentRecord
import com.lanaudit.app.model.SelfTestReport
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class RedactedIncidentRecord(
    val incidentAlias: String,
    val capturedDateUtc: String,
    val networkAlias: String,
    val transportBefore: String,
    val transportAfter: String,
    val gatewayConfigured: Boolean,
    val dnsServerCount: Int,
    val privateDnsMode: String,
    val vpnActive: Boolean,
    val rssiDbm: Int?,
    val batteryPercent: Int?,
    val isCharging: Boolean?,
    val gatewayAvgLatencyMs: Double?,
    val gatewayPacketLossPercent: Double?,
    val faultClassification: String,
    val recoveryRecorded: Boolean,
    val freeTextNotesRedacted: Boolean
)

@Serializable
data class RedactedIncidentBundle(
    val formatVersion: Int = 1,
    val redacted: Boolean = true,
    val exportedAtEpochMs: Long,
    val incidentCount: Int,
    val incidents: List<RedactedIncidentRecord>
)

/**
 * Strictly allow-listed Incident Recorder Redaction Exporter (Section 4D)
 * and Redacted Diagnostics Bundle Exporter (Section 4J).
 *
 * Guarantees zero raw SSIDs, gateway IPs, DNS server IPs, profile names,
 * user free-text notes, file paths, or account identifiers ever enter output.
 */
object IncidentRedactionExporter {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun toRedactedModel(incidents: List<IncidentRecord>): RedactedIncidentBundle {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.UK).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val profileMap = LinkedHashMap<String, String>()
        val mapped = incidents.mapIndexed { idx, rec ->
            val netAlias = if (rec.networkProfileName.isNullOrBlank()) {
                "Network-Unspecified"
            } else {
                profileMap.getOrPut(rec.networkProfileName.trim().lowercase()) {
                    "Network-${profileMap.size + 1}"
                }
            }
            RedactedIncidentRecord(
                incidentAlias = "INC-${(idx + 1).toString().padStart(3, '0')}",
                capturedDateUtc = dateFmt.format(Date(rec.capturedAtEpochMs)),
                networkAlias = netAlias,
                transportBefore = sanitiseTransport(rec.transportBefore),
                transportAfter = sanitiseTransport(rec.transportAfter),
                gatewayConfigured = !rec.gatewayIp.isNullOrBlank(),
                dnsServerCount = rec.dnsServers.size,
                privateDnsMode = sanitisePrivateDnsMode(rec.privateDnsMode),
                vpnActive = rec.vpnActive,
                rssiDbm = rec.rssiDbm,
                batteryPercent = rec.batteryPercent,
                isCharging = rec.isCharging,
                gatewayAvgLatencyMs = rec.gatewayAvgLatencyMs,
                gatewayPacketLossPercent = rec.gatewayPacketLossPercent,
                faultClassification = sanitiseClassification(rec.faultClassificationLabel),
                recoveryRecorded = rec.recoveryEvidence.isNotBlank(),
                freeTextNotesRedacted = rec.notes.isNotBlank() || rec.recoveryEvidence.isNotBlank()
            )
        }
        return RedactedIncidentBundle(
            exportedAtEpochMs = System.currentTimeMillis(),
            incidentCount = mapped.size,
            incidents = mapped
        )
    }

    fun toRedactedJson(incidents: List<IncidentRecord>): String {
        return prettyJson.encodeToString(toRedactedModel(incidents))
    }

    /**
     * Generates a privacy-safe Redacted Diagnostics Bundle (Section 4J):
     * Strictly excludes filesystem paths, account details, credentials, personal assets,
     * SSIDs, BSSIDs, IPs, MAC addresses, and free-text notes.
     */
    fun buildRedactedDiagnosticsBundle(
        appVersion: String,
        buildType: String,
        apiLevel: Int,
        schemaVersion: Int,
        storageHealthLabel: String,
        shizukuStateLabel: String,
        monitoringEnabled: Boolean,
        masterExternalChecksBlocked: Boolean,
        biometricLockEnabled: Boolean,
        backupDeliveryLabel: String,
        savedProfileCount: Int,
        savedAuditCount: Int,
        savedOutageCount: Int,
        savedIncidentCount: Int,
        selfTestReport: SelfTestReport?
    ): String {
        val dateFmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        return buildString {
            appendLine("=== LAN AUDIT REDACTED DIAGNOSTICS BUNDLE ===")
            appendLine("Generated: ${dateFmt.format(Date())}")
            appendLine("Application Version: $appVersion ($buildType)")
            appendLine("Android API Level: $apiLevel  •  Database Schema: v$schemaVersion")
            appendLine("Storage Health: $storageHealthLabel")
            appendLine("Biometric Lock: ${if (biometricLockEnabled) "Enabled" else "Disabled"}")
            appendLine("External Diagnostics Master Switch: ${if (masterExternalChecksBlocked) "Blocked (Offline-Only)" else "Permitted When User Initiates"}")
            appendLine("Shizuku Status: $shizukuStateLabel  •  Passive Monitoring: ${if (monitoringEnabled) "Enabled" else "Disabled"}")
            appendLine("Last Backup Delivery State: $backupDeliveryLabel")
            appendLine("Record Counts (Metadata Only): Profiles=$savedProfileCount, Audits=$savedAuditCount, Outages=$savedOutageCount, Incidents=$savedIncidentCount")
            appendLine("Exclusions: Zero file paths, zero account identifiers, zero credentials, zero personal asset details, zero SSIDs/IPs/MACs/notes.")
            if (selfTestReport != null) {
                appendLine()
                appendLine("Isolated Self-Test Summary: ${if (selfTestReport.allPassed) "ALL PASSED" else "FAILED"} (${selfTestReport.results.count { it.passed }}/${selfTestReport.results.size})")
                selfTestReport.results.forEach { r ->
                    appendLine(" - [${if (r.passed) "PASS" else "FAIL"}] ${r.name} (${r.durationMs} ms)")
                }
            }
        }
    }

    private fun sanitiseTransport(raw: String): String = when {
        raw.contains("Wi-Fi", ignoreCase = true) && raw.contains("VPN", ignoreCase = true) -> "Wi-Fi + VPN"
        raw.contains("Wi-Fi", ignoreCase = true) -> "Wi-Fi"
        raw.contains("Cellular", ignoreCase = true) || raw.contains("Mobile", ignoreCase = true) -> "Mobile Data"
        raw.contains("Ethernet", ignoreCase = true) -> "Ethernet"
        raw.contains("VPN", ignoreCase = true) -> "VPN"
        raw.equals("None", ignoreCase = true) -> "None"
        else -> "Other"
    }

    private fun sanitisePrivateDnsMode(raw: String): String = when {
        raw.contains("Strict", ignoreCase = true) -> "Strict"
        raw.contains("Automatic", ignoreCase = true) -> "Automatic"
        raw.contains("Off", ignoreCase = true) -> "Off"
        else -> "Unknown"
    }

    private fun sanitiseClassification(raw: String): String {
        val allowed = setOf(
            "Wi-Fi Disabled",
            "Weak Wireless Connection",
            "Local Address Assignment Problem",
            "Gateway Unavailable",
            "Local Network Instability",
            "Possible DNS Failure",
            "Possible VPN Connectivity Issue",
            "Captive Portal Detected",
            "Possible Upstream Internet Interruption",
            "Insufficient Evidence",
            "Connection Operating Normally",
            "Manual Snapshot"
        )
        return if (raw in allowed) raw else "Recorded Incident"
    }
}
