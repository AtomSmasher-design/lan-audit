package com.lanaudit.app.data

import com.lanaudit.app.export.RedactedReportModel
import com.lanaudit.app.export.RedactionEngine
import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.DeviceCategory
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.WifiLiveMetrics
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class JsonAuditExportPayload(
    val formatVersion: String = "2.0.1",
    val generatedAtEpochMs: Long,
    val redacted: Boolean = false,
    val network: NetworkContextInfo,
    val assessment: SecurityAssessment? = null,
    val baselineComparison: BaselineComparisonResult? = null,
    val devices: List<DeviceInfo>
)

object ExportFormatter {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun toCsv(devices: List<DeviceInfo>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "IP,MAC,Vendor,Display Name,Hostname,Category,Trust,Owner,Location,Gateway,Favourite,Open Ports,RTSP Status,Exposure Flags,Notes,Checklist Progress,Discovery Sources"
        )
        for (d in devices) {
            val ports = d.openPorts.joinToString(";") { "${it.port}/${it.serviceName}" }
            val rtsp = d.rtspProbe?.summary ?: ""
            val flags = d.exposureFlags.joinToString(";") { "${it.severity}:${it.title}" }
            val notes = (d.notes + listOfNotNull(d.userNotes.takeIf { it.isNotBlank() }))
                .joinToString("; ")
            val checklist = if (d.checklist.isNotEmpty()) "${d.completedChecklistCount}/${d.checklist.size}" else ""
            val sources = d.discoverySources.joinToString(";")
            val row = listOf(
                d.ip,
                d.mac ?: "",
                d.vendor ?: "",
                d.displayName,
                d.hostname ?: "",
                d.category.displayLabel,
                d.trust.displayLabel,
                d.ownerLabel,
                d.locationRoom,
                d.isGateway.toString(),
                d.isFavorite.toString(),
                ports,
                rtsp,
                flags,
                notes,
                checklist,
                sources
            ).joinToString(",") { csvEscape(it) }
            sb.appendLine(row)
        }
        return sb.toString()
    }

    /**
     * Generates Redacted CSV strictly from the allow-listed RedactedReportModel (DEFECT 003 fix).
     */
    fun toRedactedCsv(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        assessment: SecurityAssessment? = null,
        comparison: BaselineComparisonResult? = null
    ): String {
        val model = RedactionEngine.buildRedactedModel(network, devices, assessment, comparison)
        return toRedactedCsvFromModel(model)
    }

    fun toRedactedCsvFromModel(model: RedactedReportModel): String {
        val sb = StringBuilder()
        sb.appendLine(
            "Device Pseudonym,IP Alias,MAC Alias,Category,Trust,Vendor Class,Gateway,Favourite,Open Ports,RTSP Auth State,Exposure Categories,Checklist Progress"
        )
        for (d in model.devices) {
            val row = listOf(
                d.devicePseudonym,
                d.ipAlias,
                d.macAlias,
                d.categoryLabel,
                d.trustLabel,
                d.vendorClass,
                d.isGateway.toString(),
                d.isFavourite.toString(),
                d.openPortServices.joinToString(";"),
                d.rtspAuthState,
                d.exposureCategories.joinToString(";"),
                d.checklistProgress
            ).joinToString(",") { csvEscape(it) }
            sb.appendLine(row)
        }
        return sb.toString()
    }

    fun toJsonExport(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        assessment: SecurityAssessment? = null,
        comparison: BaselineComparisonResult? = null,
        wifiMetrics: WifiLiveMetrics? = null,
        surveys: List<SignalSurveyEntry> = emptyList(),
        redacted: Boolean = false,
        generatedAtEpochMs: Long = System.currentTimeMillis()
    ): String {
        return if (redacted) {
            val model = RedactionEngine.buildRedactedModel(
                network = network,
                devices = devices,
                assessment = assessment,
                comparison = comparison,
                wifiMetrics = wifiMetrics,
                surveys = surveys,
                generatedAtEpochMs = generatedAtEpochMs
            )
            prettyJson.encodeToString(model)
        } else {
            val payload = JsonAuditExportPayload(
                generatedAtEpochMs = generatedAtEpochMs,
                redacted = false,
                network = network,
                assessment = assessment,
                baselineComparison = comparison,
                devices = devices
            )
            prettyJson.encodeToString(payload)
        }
    }

    fun toRedactedSummary(model: RedactedReportModel): String = buildString {
        appendLine("=== LAN Audit Summary (redacted) ===")
        model.securityScore?.let { appendLine("Security Score: $it/100 (Coverage: ${model.coveragePercent ?: 0}%)") }
        appendLine("Wi-Fi Security: ${model.network.wifiSecurityCategory}")
        appendLine("Devices: ${model.devices.size}")
        appendLine()
        for (d in model.devices) {
            val ports = d.openPortServices.joinToString(", ").ifBlank { "none seen" }
            appendLine("${d.devicePseudonym} | ${d.categoryLabel} | ${d.trustLabel} | ${d.vendorClass} | Ports: $ports")
        }
        if (model.findings.isNotEmpty()) {
            appendLine()
            appendLine("Findings:")
            for (f in model.findings) appendLine("- [${f.severityLabel}] ${f.genericTitle}")
        }
    }

    fun toSummaryReport(
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        assessment: SecurityAssessment? = null,
        generatedAtEpochMs: Long = System.currentTimeMillis()
    ): String {
        val timestamp = SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.UK).format(Date(generatedAtEpochMs))
        val gateway = devices.firstOrNull { it.isGateway }
        val cameras = devices.filter { it.category == DeviceCategory.CAMERA }
        val reviewDevices = devices.filter { it.needsReview }

        return buildString {
            appendLine("=== LAN Audit Summary ===")
            appendLine("Generated: $timestamp")
            appendLine("Subnet: ${network.subnetCidr ?: "Unknown"}")
            if (!network.wifiSsid.isNullOrBlank()) appendLine("Wi-Fi SSID: ${network.wifiSsid}")
            if (!network.wifiSecurityLabel.isNullOrBlank()) appendLine("Wi-Fi Security: ${network.wifiSecurityLabel}")
            if (assessment != null) {
                appendLine("Security Score: ${assessment.score}/100 (Assessment Coverage: ${assessment.coveragePercent}%)")
            }
            appendLine("Devices Discovered: ${devices.size}")
            appendLine("Likely Cameras: ${cameras.size}")
            appendLine("Devices Flagged for Review: ${reviewDevices.size}")
            appendLine()

            if (gateway != null) {
                appendLine("--- Gateway / Router ---")
                appendLine("IP: ${gateway.ip}")
                val gwHw = com.lanaudit.app.model.InventoryNames.gatewayHardwareSummary(gateway)
                appendLine("Hardware: ${gwHw.headline}")
                gwHw.reportedModelNumber?.let { appendLine("Model Number: $it") }
                if (!gateway.mac.isNullOrBlank()) appendLine("MAC: ${gateway.mac}")
                val gwPorts = gateway.openPorts.joinToString(", ") { "${it.port} (${it.serviceName})" }
                appendLine("Open Ports: ${gwPorts.ifBlank { "None observed" }}")
                appendLine("Checklist: ${gateway.completedChecklistCount}/${gateway.checklist.size} verified")
                appendLine()
            }

            if (cameras.isNotEmpty()) {
                appendLine("--- Cameras / Smart Video Devices ---")
                for (cam in cameras) {
                    val ports = cam.openPorts.joinToString(", ") { it.port.toString() }
                    appendLine("* ${cam.displayName} (${cam.ip}) | Trust: ${cam.trust.displayLabel} | MAC: ${cam.mac ?: "N/A"} | Ports: ${ports.ifBlank { "none" }}")
                    if (cam.notes.isNotEmpty()) appendLine("  Notes: ${cam.notes.joinToString("; ")}")
                    cam.rtspProbe?.let { appendLine("  RTSP Check: ${it.summary}") }
                    appendLine("  Checklist: ${cam.completedChecklistCount}/${cam.checklist.size} completed")
                }
                appendLine()
            }

            if (reviewDevices.isNotEmpty()) {
                appendLine("--- Configuration Review Highlights ---")
                for (dev in reviewDevices) {
                    appendLine("* ${dev.displayName} (${dev.ip})")
                    for (flag in dev.exposureFlags) {
                        appendLine("  [${flag.severity}] ${flag.title}: ${flag.recommendation}")
                    }
                }
                appendLine()
            }

            appendLine("--- Full Device Inventory ---")
            for (d in devices) {
                val star = if (d.isFavorite) "[Pinned] " else ""
                val ports = d.openPorts.joinToString(",") { it.port.toString() }
                appendLine(
                    "$star${d.ip} | ${d.displayName} | ${d.category.displayLabel} | ${d.trust.displayLabel} | MAC: ${d.mac ?: "N/A"} | Ports: ${ports.ifBlank { "-" }}"
                )
            }
        }
    }

    /**
     * Neutralises CSV formula injection (=, +, -, @, TAB, CR) and quotes RFC 4180 fields cleanly.
     */
    fun csvEscape(value: String): String {
        val neutralised = if (value.isNotEmpty() && value[0] in setOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        val needsQuoting = neutralised.contains(',') || neutralised.contains('"') ||
            neutralised.contains('\n') || neutralised.contains('\r')
        return if (needsQuoting) {
            "\"${neutralised.replace("\"", "\"\"")}\""
        } else {
            neutralised
        }
    }
}
