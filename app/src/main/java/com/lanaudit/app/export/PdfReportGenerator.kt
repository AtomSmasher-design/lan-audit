package com.lanaudit.app.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.lanaudit.app.BuildConfig
import com.lanaudit.app.model.BaselineComparisonResult
import com.lanaudit.app.model.DeviceInfo
import com.lanaudit.app.model.FindingSeverity
import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SignalSurveyEntry
import com.lanaudit.app.model.VerificationState
import com.lanaudit.app.model.WifiLiveMetrics
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PdfSectionBlock(
    val title: String,
    val lines: List<String>
)

data class PdfBlueprint(
    val bannerTitle: String,
    val bannerSubtitle: String,
    val footerTag: String,
    val sections: List<PdfSectionBlock>
)

/**
 * Generates multi-page A4 PDF audit reports (595 x 842 pt) in British English.
 * Redacted PDFs are constructed EXCLUSIVELY from the allow-listed RedactedReportModel
 * (DEFECT 003 fix) so no raw network/device identifiers can ever reach the PDF canvas or metadata.
 */
object PdfReportGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 40f
    private const val MARGIN_TOP = 44f
    private const val MARGIN_BOTTOM = 46f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    fun buildRedactedBlueprint(
        model: RedactedReportModel,
        appVersion: String = BuildConfig.VERSION_NAME
    ): PdfBlueprint {
        val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK).format(Date(model.generatedAtEpochMs))
        val sections = mutableListOf<PdfSectionBlock>()

        sections.add(
            PdfSectionBlock(
                "1. Redacted Network Overview",
                listOf(
                    "Network Profile: ${model.network.networkAlias}",
                    "Subnet Alias: ${model.network.subnetAlias}  •  Local IP Alias: ${model.network.localIpAlias}",
                    "Gateway IP Alias: ${model.network.gatewayIpAlias}",
                    "Wi-Fi Security: ${model.network.wifiSecurityCategory}  •  Band: ${model.network.wifiBandLabel}",
                    "Device VPN: ${model.network.vpnStateLabel}",
                    "Private DNS: ${model.network.privateDnsStateLabel}",
                    "DNS Server Aliases: ${model.network.dnsServerAliases.joinToString(", ").ifBlank { "Unavailable" }}",
                    "IPv4: ${if (model.network.ipv4Available) "Yes" else "No"}  •  IPv6: ${if (model.network.ipv6Available) "Yes" else "No"}  •  Captive Portal: ${if (model.network.isCaptivePortal) "Yes" else "No"}"
                )
            )
        )

        sections.add(
            PdfSectionBlock(
                "2. Security Score & Assessment Coverage",
                listOf(
                    "Security Score: ${model.securityScore?.let { "$it/100" } ?: "Unavailable"}${if (model.insufficientData) " (Insufficient Coverage)" else ""}",
                    "Assessment Coverage: ${model.coveragePercent?.let { "$it%" } ?: "Unavailable"}",
                    "Actionable Recommendations: ${model.recommendationCount}",
                    "Pending Manual Verifications: ${model.manualVerificationPendingCount}",
                    "Confirmed High-Severity Findings: ${model.highSeverityCount}"
                )
            )
        )

        val devLines = if (model.devices.isEmpty()) {
            listOf("No devices recorded.")
        } else {
            model.devices.map { d ->
                val ports = d.openPortServices.take(5).joinToString(", ").ifBlank { "None" }
                "${d.devicePseudonym} | ${d.ipAlias} | ${d.macAlias} | ${d.categoryLabel} | ${d.trustLabel} | Ports: $ports | RTSP: ${d.rtspAuthState} | Checklist: ${d.checklistProgress}"
            }
        }
        sections.add(PdfSectionBlock("3. Pseudonymised Device Inventory (${model.devices.size})", devLines))

        val baseLines = model.baselineSummary?.let { b ->
            buildList {
                add("Baseline Alias: ${b.profileAlias}")
                add("Observed: ${b.totalObserved}  •  Trusted Unchanged: ${b.unchangedTrustedCount}  •  Other Unchanged: ${b.unchangedOtherCount}")
                add("Newly Observed (${b.newlyObservedPseudonyms.size}): ${b.newlyObservedPseudonyms.joinToString(", ").ifBlank { "None" }}")
                add("Not Currently Visible (${b.notVisiblePseudonyms.size}): ${b.notVisiblePseudonyms.joinToString(", ").ifBlank { "None" }}")
                add("Configuration Changes: ${b.changedConfigCategories.joinToString(", ").ifBlank { "None" }}")
                b.changedDevices.forEach { ch ->
                    add("Changed ${ch.devicePseudonym} (${ch.ipAlias}): ${ch.changedFieldCategories.joinToString(", ")}")
                }
            }
        } ?: listOf("No baseline comparison attached.")
        sections.add(PdfSectionBlock("4. Baseline Changes Summary", baseLines))

        val wifiLines = buildList {
            model.wifiSummary?.let { w ->
                add("Signal Quality: ${w.signalQualityLabel} (${w.rssiDbm ?: 0} dBm)")
                add("Band / Channel: ${w.bandLabel} • Ch ${w.channel ?: "?"} • Standard: ${w.wifiStandardLabel}")
                add("Negotiated Link Speed: ${w.linkSpeedMbps?.let { "$it Mbps" } ?: "Unavailable"}")
            } ?: add("Live Wi-Fi metrics unavailable.")
            model.surveys.forEach { s ->
                add("${s.areaAlias}: avg ${s.avgRssiDbm} dBm (${s.minRssiDbm} to ${s.maxRssiDbm} dBm, ${s.bandLabel})")
            }
        }
        sections.add(PdfSectionBlock("5. Wi-Fi & Area Survey Summary", wifiLines))

        val findingLines = if (model.findings.isEmpty()) {
            listOf("No deductions recorded across assessed checks.")
        } else {
            model.findings.map { f ->
                "[${f.severityLabel.uppercase()}] (${f.verificationStateLabel}) ${f.genericTitle} — ${f.genericRecommendation}"
            }
        }
        sections.add(PdfSectionBlock("6. Findings & Recommendations", findingLines))

        sections.add(
            PdfSectionBlock(
                "7. Redaction & Assessment Limitations",
                listOf(
                    "Exported from strict allow-listed RedactedReportModel: all SSIDs, BSSIDs, real IPs, MACs, hostnames, UPnP/mDNS names, HTTP titles, raw banners, owners, rooms, and notes were excluded.",
                    "Android restricts ARP access on Android 10+ unless Shizuku or client-list import is used.",
                    "Router internal settings require manual owner verification."
                )
            )
        )

        return PdfBlueprint(
            bannerTitle = "LAN Audit — Redacted Network Security Report",
            bannerSubtitle = "Version $appVersion  •  Generated $dateStr  •  Strict Allow-Listed Redaction",
            footerTag = "LAN Audit v$appVersion (Redacted)",
            sections = sections
        )
    }

    /**
     * Pure JVM PDF 1.4 generator for deterministic automated testing of actual PDF text streams
     * and fallback rendering outside Android framework instrumentation.
     */
    fun generateStandardPdfBytesFromBlueprint(blueprint: PdfBlueprint): ByteArray {
        val linesPerPage = 44
        val allLines = mutableListOf<String>()
        allLines.add(blueprint.bannerTitle)
        allLines.add(blueprint.bannerSubtitle)
        allLines.add("")
        for (section in blueprint.sections) {
            allLines.add(section.title)
            for (line in section.lines) {
                wrapPlain(line, 86).forEach { allLines.add("  $it") }
            }
            allLines.add("")
        }
        val pageChunks = allLines.chunked(linesPerPage).ifEmpty { listOf(listOf(blueprint.bannerTitle)) }

        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        val totalPages = pageChunks.size
        // Object layout: 1=Catalog, 2=Pages, 3=Helvetica Font, then for each page: (4 + 2*i)=Page, (5 + 2*i)=Content
        val fontObjNum = 3
        val pageObjNums = (0 until totalPages).map { 4 + it * 2 }

        offsets.add(out.size())
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        offsets.add(out.size())
        val kids = pageObjNums.joinToString(" ") { "$it 0 R" }
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count $totalPages >>\nendobj\n")

        offsets.add(out.size())
        writeAscii("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

        pageChunks.forEachIndexed { idx, chunk ->
            val pageObj = 4 + idx * 2
            val contentObj = 5 + idx * 2

            val streamBuilder = StringBuilder()
            streamBuilder.append("BT\n/F1 10 Tf\n40 800 Td\n16 TL\n")
            for (line in chunk) {
                val safe = pdfEscape(line)
                streamBuilder.append("($safe) Tj T*\n")
            }
            val footer = pdfEscape("${blueprint.footerTag}  -  Page ${idx + 1} of $totalPages")
            streamBuilder.append("ET\nBT\n/F1 8 Tf\n40 24 Td\n($footer) Tj\nET\n")
            val streamBytes = streamBuilder.toString().toByteArray(Charsets.ISO_8859_1)

            offsets.add(out.size())
            writeAscii("$pageObj 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 $fontObjNum 0 R >> >> /Contents $contentObj 0 R >>\nendobj\n")

            offsets.add(out.size())
            writeAscii("$contentObj 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n")
            out.write(streamBytes)
            writeAscii("endstream\nendobj\n")
        }

        val xrefStart = out.size()
        writeAscii("xref\n0 ${offsets.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (off in offsets) {
            writeAscii("%010d 00000 n \n".format(off))
        }
        writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
        return out.toByteArray()
    }

    fun writeBlueprintPdf(outputStream: OutputStream, blueprint: PdfBlueprint) {
        val bytes = generateStandardPdfBytesFromBlueprint(blueprint)
        outputStream.write(bytes)
        outputStream.flush()
    }

    fun writePdfReport(
        outputStream: OutputStream,
        network: NetworkContextInfo,
        devices: List<DeviceInfo>,
        assessment: SecurityAssessment?,
        comparison: BaselineComparisonResult?,
        wifiMetrics: WifiLiveMetrics?,
        surveys: List<SignalSurveyEntry>,
        redacted: Boolean,
        generatedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        if (redacted) {
            val model = RedactionEngine.buildRedactedModel(
                network = network,
                devices = devices,
                assessment = assessment,
                comparison = comparison,
                wifiMetrics = wifiMetrics,
                surveys = surveys,
                generatedAtEpochMs = generatedAtEpochMs
            )
            val blueprint = buildRedactedBlueprint(model)
            renderBlueprintToAndroidPdf(outputStream, blueprint)
            return
        }

        val doc = PdfDocument()
        val writer = PdfPageWriter(doc, redacted = false)
        val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK).format(Date(generatedAtEpochMs))

        writer.drawHeaderBanner(
            title = "LAN Audit — Personal Network Security Report",
            subtitle = "Version ${BuildConfig.VERSION_NAME}  •  Generated $dateStr  •  Offline Local Assessment"
        )

        writer.drawSectionTitle("1. Network Overview")
        writer.drawKeyValue("Wi-Fi SSID", network.wifiSsid ?: "Unavailable / Permission not granted")
        writer.drawKeyValue("Local IP / Subnet", "${network.localIp ?: "Unavailable"} (${network.subnetCidr ?: "Unknown"})")
        writer.drawKeyValue("Gateway IP", network.gatewayIp ?: "Not detected")
        writer.drawKeyValue("Wi-Fi Security", network.wifiSecurityLabel ?: "Unavailable")
        writer.drawKeyValue("Active Transport", network.transportLabel)
        writer.drawKeyValue("Device VPN", if (network.vpnActive) "Active (device-level)" else "Not detected on Android device")

        writer.drawSectionTitle("2. Executive Summary, Security Score & Coverage")
        if (assessment != null) {
            val scoreText = if (assessment.insufficientData) {
                "${assessment.score}/100 (Insufficient Coverage — ${assessment.coveragePercent}%)"
            } else {
                "${assessment.score}/100"
            }
            writer.drawKeyValue("Security Score", scoreText)
            writer.drawKeyValue("Assessment Coverage", "${assessment.coveragePercent}%")
            writer.drawKeyValue("Actionable Recommendations", "${assessment.recommendationCount}")
            writer.drawKeyValue("Awaiting Manual Verification", "${assessment.manualVerificationPendingCount}")
            writer.drawKeyValue("Confirmed High-Severity Findings", "${assessment.highSeverityCount}")
            writer.addGap(4f)
            for (cat in assessment.categorySummaries) {
                writer.drawBodyLine(
                    "• ${cat.category.displayLabel} (Weight ${cat.weight}%): Coverage ${cat.coveragePercent}%, Assessed %.1f/%.0f pts"
                        .format(cat.earnedPoints, cat.weight.toDouble())
                )
            }
        } else {
            writer.drawBodyLine("No security score available for this snapshot.")
        }

        writer.drawSectionTitle("3. Router Assessment")
        val gateway = devices.firstOrNull { it.isGateway }
        if (gateway != null) {
            writer.drawKeyValue("Gateway IP", gateway.ip)
            writer.drawKeyValue("MAC / Vendor", "${gateway.mac ?: "Unavailable"} • ${gateway.vendor ?: "Unknown"}")
            writer.drawKeyValue("UPnP / SSDP", gateway.ssdpInfo?.let { "${it.manufacturer ?: ""} ${it.modelName ?: it.friendlyName ?: "Active"}".trim() } ?: "Not observed")
            val ports = gateway.openPorts.joinToString(", ") { "${it.port}/${it.serviceName}" }.ifBlank { "None observed" }
            writer.drawKeyValue("Observed Admin Ports", ports)
            writer.drawKeyValue("Router Checklist Progress", "${gateway.completedChecklistCount}/${gateway.checklist.size} verified by owner")
        } else {
            writer.drawBodyLine("No gateway device record was present in this inventory.")
        }

        writer.drawSectionTitle("4. Device Inventory (${devices.size} devices)")
        if (devices.isEmpty()) {
            writer.drawBodyLine("No devices recorded.")
        } else {
            writer.drawInventoryHeader()
            for (d in devices) {
                val portsSummary = d.openPorts.take(4).joinToString(",") { it.port.toString() }.ifBlank { "-" }
                writer.drawInventoryRow(
                    name = d.displayName.take(26),
                    ip = d.ip,
                    category = d.category.displayLabel.take(15),
                    trust = d.trust.displayLabel,
                    ports = portsSummary
                )
            }
        }

        writer.drawSectionTitle("5. Network Changes Since Trusted Baseline")
        if (comparison != null) {
            writer.drawKeyValue("Baseline Profile", comparison.profileName)
            writer.drawKeyValue("Observed / Unchanged Trusted", "${comparison.totalObserved} observed • ${comparison.unchangedTrustedCount} trusted unchanged")
            writer.drawKeyValue("Newly Observed Devices", "${comparison.newlyObserved.size}")
            writer.drawKeyValue("Previously Observed Not Visible", "${comparison.notCurrentlyVisible.size}")
            for (cfg in comparison.configChanges) {
                writer.drawBodyLine("• ${cfg.label}: ${cfg.beforeValue} -> ${cfg.afterValue}")
            }
            for (dev in comparison.newlyObserved.take(15)) {
                writer.drawBodyLine("• Newly observed: ${dev.displayName} (${dev.ip})")
            }
        } else {
            writer.drawBodyLine("No trusted baseline comparison attached.")
        }

        writer.drawSectionTitle("6. Wi-Fi Diagnostics & Signal Survey")
        if (wifiMetrics != null && wifiMetrics.isConnected) {
            writer.drawKeyValue("Signal Strength", wifiMetrics.rssiDbm?.let { "$it dBm (${wifiMetrics.signalQualityLabel})" } ?: "Unavailable")
            writer.drawKeyValue("Band / Channel", "${wifiMetrics.bandLabel} • Ch ${wifiMetrics.channel ?: "?"} (${wifiMetrics.frequencyMhz ?: 0} MHz)")
            writer.drawKeyValue("Wi-Fi Standard", wifiMetrics.wifiStandardLabel)
            writer.drawKeyValue("Negotiated Link Speed", wifiMetrics.linkSpeedMbps?.let { "$it Mbps (wireless PHY rate, not broadband throughput)" } ?: "Unavailable")
        } else {
            writer.drawBodyLine("Live Wi-Fi metrics were unavailable when generating this report.")
        }
        if (surveys.isNotEmpty()) {
            writer.addGap(4f)
            for (s in surveys.take(12)) {
                writer.drawBodyLine("• ${s.roomName}: ${s.avgRssiDbm} dBm (range ${s.minRssiDbm} to ${s.maxRssiDbm} dBm, Ch ${s.channel ?: "?"})")
            }
        }

        writer.drawSectionTitle("7. DNS, VPN & Privacy Assessment")
        writer.drawKeyValue("DNS Servers", network.dnsServers.joinToString(", ").ifBlank { "Unavailable" })
        writer.drawKeyValue("Android Private DNS", listOfNotNull(network.privateDnsMode, network.privateDnsHost).joinToString(" • "))
        writer.drawKeyValue("IPv4 / IPv6", "IPv4: ${if (network.ipv4Available) "Yes" else "No"}  •  IPv6: ${if (network.ipv6Available) "Yes" else "No"}")
        writer.drawBodyLine("Note: Absence of an Android device-level VPN transport does not exclude a router-level VPN.")

        writer.drawSectionTitle("8. Security Recommendations")
        val actionable = assessment?.findings?.filter {
            it.severity == FindingSeverity.HIGH || it.severity == FindingSeverity.MEDIUM || it.severity == FindingSeverity.LOW
        }.orEmpty()
        if (actionable.isEmpty()) {
            writer.drawBodyLine("No confirmed high, medium, or low severity deductions recorded in assessed categories.")
        } else {
            for (f in actionable) {
                writer.drawFindingBlock(f.severity, f.title, "${f.evidence} Recommendation: ${f.recommendation}")
            }
        }

        writer.drawSectionTitle("9. Outstanding Manual Verification Items")
        val manualItems = assessment?.findings?.filter {
            it.verificationState == VerificationState.UNKNOWN || it.verificationState == VerificationState.UNAVAILABLE
        }.orEmpty()
        if (manualItems.isEmpty()) {
            writer.drawBodyLine("All tracked manual verification items are completed.")
        } else {
            for (item in manualItems) {
                writer.drawBodyLine("• [ ] ${item.title} — ${item.recommendation}")
            }
        }

        writer.drawSectionTitle("10. Assessment Limitations")
        writer.drawBodyLine("• Android restricts direct access to ARP tables on Android 10+ unless optional Shizuku access or router client-list import is used.")
        writer.drawBodyLine("• Devices sleeping, powered off, or blocking local discovery probes may not appear in a single audit.")
        writer.drawBodyLine("• OUI manufacturer lookups identify the network interface vendor and do not guarantee a specific device model.")
        writer.drawBodyLine("• Router internal configuration settings require manual confirmation by the network owner.")

        writer.finishCurrentPage()
        doc.writeTo(outputStream)
        doc.close()
    }

    private fun renderBlueprintToAndroidPdf(outputStream: OutputStream, blueprint: PdfBlueprint) {
        val doc = PdfDocument()
        val writer = PdfPageWriter(doc, redacted = true)
        writer.drawHeaderBanner(blueprint.bannerTitle, blueprint.bannerSubtitle)
        for (section in blueprint.sections) {
            writer.drawSectionTitle(section.title)
            for (line in section.lines) {
                writer.drawBodyLine("• $line")
            }
        }
        writer.finishCurrentPage()
        doc.writeTo(outputStream)
        doc.close()
    }

    private fun pdfEscape(text: String): String {
        return text
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
            .map { if (it.code in 32..126) it else '-' }
            .joinToString("")
    }

    private fun wrapPlain(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val out = mutableListOf<String>()
        var rem = text
        while (rem.length > maxChars) {
            val cut = rem.lastIndexOf(' ', maxChars).takeIf { it > maxChars / 2 } ?: maxChars
            out.add(rem.substring(0, cut).trim())
            rem = rem.substring(cut).trimStart()
        }
        if (rem.isNotEmpty()) out.add(rem)
        return out
    }

    private class PdfPageWriter(
        private val doc: PdfDocument,
        private val redacted: Boolean
    ) {
        private var currentPage: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN_TOP
        private var pageNumber = 0

        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 9.5f
        }
        private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 9.2f
        }
        private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 8.4f
            typeface = Typeface.MONOSPACE
        }
        private val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 8f
        }
        private val headerBgPaint = Paint().apply { color = Color.rgb(15, 23, 42) }
        private val accentLinePaint = Paint().apply {
            color = Color.rgb(14, 165, 233)
            strokeWidth = 2f
        }
        private val dividerPaint = Paint().apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 0.8f
        }
        private val tableHeaderBg = Paint().apply { color = Color.rgb(241, 245, 249) }

        init {
            startNewPage()
        }

        private fun startNewPage() {
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            currentPage = doc.startPage(info)
            canvas = currentPage!!.canvas
            y = MARGIN_TOP
        }

        fun finishCurrentPage() {
            val page = currentPage ?: return
            val c = canvas ?: return
            c.drawLine(MARGIN_X, PAGE_HEIGHT - 32f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 32f, dividerPaint)
            val tag = if (redacted) "LAN Audit v${BuildConfig.VERSION_NAME} (Redacted)" else "LAN Audit v${BuildConfig.VERSION_NAME} — Offline Local Report"
            c.drawText(tag, MARGIN_X, PAGE_HEIGHT - 18f, footerPaint)
            c.drawText("Page $pageNumber", PAGE_WIDTH - MARGIN_X - 40f, PAGE_HEIGHT - 18f, footerPaint)
            doc.finishPage(page)
            currentPage = null
            canvas = null
        }

        private fun ensureSpace(heightNeeded: Float) {
            if (y + heightNeeded > PAGE_HEIGHT - MARGIN_BOTTOM) {
                finishCurrentPage()
                startNewPage()
            }
        }

        fun addGap(dp: Float) {
            y += dp
        }

        fun drawHeaderBanner(title: String, subtitle: String) {
            ensureSpace(64f)
            val c = canvas ?: return
            c.drawRect(MARGIN_X, y - 12f, PAGE_WIDTH - MARGIN_X, y + 42f, headerBgPaint)
            c.drawLine(MARGIN_X, y + 42f, PAGE_WIDTH - MARGIN_X, y + 42f, accentLinePaint)
            c.drawText(title, MARGIN_X + 12f, y + 10f, titlePaint)
            c.drawText(subtitle, MARGIN_X + 12f, y + 28f, subtitlePaint)
            y += 58f
        }

        fun drawSectionTitle(title: String) {
            ensureSpace(28f)
            val c = canvas ?: return
            y += 6f
            c.drawText(title, MARGIN_X, y, sectionPaint)
            y += 5f
            c.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, dividerPaint)
            y += 13f
        }

        fun drawKeyValue(key: String, value: String) {
            val wrapped = wrapText(value, bodyPaint, CONTENT_WIDTH - 145f)
            ensureSpace(wrapped.size * 12.5f + 4f)
            val c = canvas ?: return
            c.drawText("$key:", MARGIN_X, y, labelPaint)
            for (line in wrapped) {
                c.drawText(line, MARGIN_X + 145f, y, bodyPaint)
                y += 12.5f
            }
        }

        fun drawBodyLine(text: String) {
            val wrapped = wrapText(text, bodyPaint, CONTENT_WIDTH)
            ensureSpace(wrapped.size * 12.5f + 2f)
            val c = canvas ?: return
            for (line in wrapped) {
                c.drawText(line, MARGIN_X, y, bodyPaint)
                y += 12.5f
            }
        }

        fun drawFindingBlock(severity: FindingSeverity, title: String, detail: String) {
            val detailLines = wrapText(detail, bodyPaint, CONTENT_WIDTH - 10f)
            ensureSpace(16f + detailLines.size * 12f + 8f)
            val c = canvas ?: return
            val sevPaint = Paint(labelPaint).apply {
                color = when (severity) {
                    FindingSeverity.HIGH -> Color.rgb(190, 18, 60)
                    FindingSeverity.MEDIUM -> Color.rgb(180, 83, 9)
                    FindingSeverity.LOW -> Color.rgb(3, 105, 161)
                    else -> Color.rgb(71, 85, 105)
                }
            }
            c.drawText("[${severity.displayLabel.uppercase()}] $title", MARGIN_X, y, sevPaint)
            y += 13f
            for (line in detailLines) {
                c.drawText(line, MARGIN_X + 8f, y, bodyPaint)
                y += 12f
            }
            y += 4f
        }

        fun drawInventoryHeader() {
            ensureSpace(20f)
            val c = canvas ?: return
            c.drawRect(MARGIN_X, y - 10f, PAGE_WIDTH - MARGIN_X, y + 6f, tableHeaderBg)
            c.drawText("Device", MARGIN_X + 4f, y, labelPaint)
            c.drawText("IP Address", MARGIN_X + 155f, y, labelPaint)
            c.drawText("Category", MARGIN_X + 250f, y, labelPaint)
            c.drawText("Trust", MARGIN_X + 355f, y, labelPaint)
            c.drawText("Ports", MARGIN_X + 430f, y, labelPaint)
            y += 14f
        }

        fun drawInventoryRow(name: String, ip: String, category: String, trust: String, ports: String) {
            val prevPage = pageNumber
            ensureSpace(15f)
            if (pageNumber != prevPage) {
                // Repeat inventory table column headers on every new page (Section 4J)
                drawInventoryHeader()
            }
            val c = canvas ?: return
            c.drawText(name, MARGIN_X + 4f, y, bodyPaint)
            c.drawText(ip, MARGIN_X + 155f, y, monoPaint)
            c.drawText(category, MARGIN_X + 250f, y, bodyPaint)
            c.drawText(trust, MARGIN_X + 355f, y, bodyPaint)
            c.drawText(ports.take(16), MARGIN_X + 430f, y, monoPaint)
            y += 4f
            c.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, dividerPaint)
            y += 11f
        }

        private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
            if (text.isBlank()) return listOf("")
            val words = text.split(" ")
            val lines = mutableListOf<String>()
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) lines.add(current.toString())
                    if (paint.measureText(word) <= maxWidth) {
                        current = StringBuilder(word)
                    } else {
                        // Break excessively long unbroken names cleanly across lines
                        var chunk = StringBuilder()
                        for (ch in word) {
                            val next = chunk.toString() + ch
                            if (paint.measureText(next) <= maxWidth || chunk.isEmpty()) {
                                chunk.append(ch)
                            } else {
                                lines.add(chunk.toString())
                                chunk = StringBuilder().append(ch)
                            }
                        }
                        current = chunk
                    }
                }
            }
            if (current.isNotEmpty()) lines.add(current.toString())
            return lines
        }
    }
}
