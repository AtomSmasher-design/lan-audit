package com.lanaudit.app.diagnostics

import com.lanaudit.app.export.PdfBlueprint
import com.lanaudit.app.export.PdfSectionBlock
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.BroadbandSpeedSample
import com.lanaudit.app.model.BroadbandSpeedStats
import com.lanaudit.app.model.BroadbandValueMetrics
import com.lanaudit.app.model.OutageEvent
import com.lanaudit.app.model.OutageReliabilitySummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Personal Broadband Cost & Value Calculator (Section 14).
 * Uses UK £ GBP conventions and honest measured-vs-advertised metrics.
 */
object BroadbandValueCalculator {

    fun calculate(
        account: BroadbandAccount,
        monitoredReliabilityPercent: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BroadbandValueMetrics {
        val monthly = account.monthlyPriceGbp.coerceAtLeast(0.0)
        val annual = round2(monthly * 12.0)

        val remainingMonths = computeRemainingContractMonths(account.contractEndIso, nowEpochMs)
        val remainingCost = round2(remainingMonths * monthly)

        val costPerAdvMbps = if (account.advertisedDownloadMbps > 0.0 && monthly > 0.0) {
            round3(monthly / account.advertisedDownloadMbps)
        } else null

        val avgMeasured = if (account.speedSamples.isNotEmpty()) {
            round2(account.speedSamples.map { it.downloadMbps }.average())
        } else null

        val costPerMeasuredMbps = if (avgMeasured != null && avgMeasured > 0.0 && monthly > 0.0) {
            round3(monthly / avgMeasured)
        } else null

        val meetsGuarantee = if (account.minimumGuaranteedMbps != null && avgMeasured != null) {
            avgMeasured >= account.minimumGuaranteedMbps
        } else null

        return BroadbandValueMetrics(
            annualCostGbp = annual,
            remainingContractMonths = remainingMonths,
            remainingContractCostGbp = remainingCost,
            costPerAdvertisedMbpsGbp = costPerAdvMbps,
            averageMeasuredDownloadMbps = avgMeasured,
            costPerMeasuredMbpsGbp = costPerMeasuredMbps,
            meetsMinimumGuarantee = meetsGuarantee,
            monitoredReliabilityPercent = monitoredReliabilityPercent
        )
    }

    /**
     * Computes descriptive speed statistics (median, mean, min, max, sample std-dev)
     * and strictly separates Wired Ethernet readings from Wi-Fi readings (Section 4G).
     */
    fun computeSpeedStats(samples: List<BroadbandSpeedSample>): BroadbandSpeedStats {
        if (samples.isEmpty()) {
            return BroadbandSpeedStats(
                sampleCount = 0,
                wiredCount = 0,
                wifiCount = 0,
                medianDownMbps = null,
                meanDownMbps = null,
                minDownMbps = null,
                maxDownMbps = null,
                variationStdDevMbps = null,
                wiredMeanDownMbps = null,
                wifiMeanDownMbps = null
            )
        }
        val downs = samples.map { it.downloadMbps }.sorted()
        val mean = downs.average()
        val median = if (downs.size % 2 == 1) {
            downs[downs.size / 2]
        } else {
            (downs[downs.size / 2 - 1] + downs[downs.size / 2]) / 2.0
        }
        val variance = if (downs.size > 1) {
            downs.sumOf { (it - mean).pow(2.0) } / downs.size.toDouble()
        } else 0.0
        val stdDev = sqrt(variance)

        val wired = samples.filter { it.connectionType.contains("wired", ignoreCase = true) || it.connectionType.contains("ethernet", ignoreCase = true) }
        val wifi = samples.filterNot { it in wired }

        return BroadbandSpeedStats(
            sampleCount = samples.size,
            wiredCount = wired.size,
            wifiCount = wifi.size,
            medianDownMbps = round2(median),
            meanDownMbps = round2(mean),
            minDownMbps = round2(downs.first()),
            maxDownMbps = round2(downs.last()),
            variationStdDevMbps = round2(stdDev),
            wiredMeanDownMbps = wired.takeIf { it.isNotEmpty() }?.map { it.downloadMbps }?.average()?.let(::round2),
            wifiMeanDownMbps = wifi.takeIf { it.isNotEmpty() }?.map { it.downloadMbps }?.average()?.let(::round2)
        )
    }

    /**
     * Builds an A4 ISP Evidence Dossier blueprint separating Wired vs Wi-Fi speed results
     * and observed interruptions vs proven provider faults (Section 4G).
     */
    fun buildIspDossierBlueprint(
        account: BroadbandAccount,
        metrics: BroadbandValueMetrics,
        stats: BroadbandSpeedStats,
        outageSummary: OutageReliabilitySummary?,
        outages: List<OutageEvent>,
        appVersion: String,
        currency: String = "£",
        generatedAtEpochMs: Long = System.currentTimeMillis()
    ): PdfBlueprint {
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        val sections = mutableListOf<PdfSectionBlock>()

        sections += PdfSectionBlock(
            "1. Executive Summary & Service Package",
            listOf(
                "Provider: ${account.provider.ifBlank { "Not specified" }}  •  Package: ${account.packageName.ifBlank { "Not specified" }}",
                "Monthly Price: $currency${"%.2f".format(Locale.UK, account.monthlyPriceGbp)}  •  Annual Cost: $currency${"%.2f".format(Locale.UK, metrics.annualCostGbp)}",
                "Contract Dates: ${account.contractStartIso.ifBlank { "Unspecified" }} to ${account.contractEndIso.ifBlank { "Unspecified" }} (${metrics.remainingContractMonths} months remaining; ~$currency${"%.2f".format(Locale.UK, metrics.remainingContractCostGbp)})",
                "Advertised Speeds: ${account.advertisedDownloadMbps} Mbps down / ${account.advertisedUploadMbps} Mbps up",
                "Minimum Guaranteed Speed: ${account.minimumGuaranteedMbps?.let { "$it Mbps (${when (metrics.meetsMinimumGuarantee) { true -> "Average meets guarantee"; false -> "Average BELOW guarantee"; null -> "Insufficient samples" }})" } ?: "Not recorded"}",
                "Cost per Advertised Mbps: ${metrics.costPerAdvertisedMbpsGbp?.let { "$currency${"%.3f".format(Locale.UK, it)}/Mbps" } ?: "N/A"}  •  Cost per Measured Mbps: ${metrics.costPerMeasuredMbpsGbp?.let { "$currency${"%.3f".format(Locale.UK, it)}/Mbps" } ?: "N/A"}"
            )
        )

        sections += PdfSectionBlock(
            "2. Speed Measurement Statistics (Wired vs Wi-Fi Separated)",
            if (stats.sampleCount == 0) {
                listOf("No speed test readings have been recorded yet.")
            } else {
                listOf(
                    "Total Recorded Samples: ${stats.sampleCount} (Wired Ethernet: ${stats.wiredCount}  •  Wi-Fi: ${stats.wifiCount})",
                    "Overall Download: Median ${stats.medianDownMbps} Mbps  •  Mean ${stats.meanDownMbps} Mbps  •  Range ${stats.minDownMbps}–${stats.maxDownMbps} Mbps  •  Std-Dev ±${stats.variationStdDevMbps} Mbps",
                    "Wired Ethernet Mean Download: ${stats.wiredMeanDownMbps?.let { "$it Mbps (${stats.wiredCount} sample(s))" } ?: "No wired Ethernet samples recorded"}",
                    "Wi-Fi Mean Download: ${stats.wifiMeanDownMbps?.let { "$it Mbps (${stats.wifiCount} sample(s))" } ?: "No Wi-Fi samples recorded"}",
                    "Note: Wi-Fi results reflect wireless link factors (walls, interference, handset radio) in addition to broadband throughput. For ISP guarantee claims, wired Ethernet tests directly into the router provide the strongest evidence."
                )
            }
        )

        val sampleLines = if (account.speedSamples.isEmpty()) {
            listOf("No individual readings recorded.")
        } else {
            account.speedSamples.sortedByDescending { it.recordedAtEpochMs }.take(40).map { s ->
                "${fmt.format(Date(s.recordedAtEpochMs))} | ${s.connectionType} | Down ${s.downloadMbps} Mbps | Up ${s.uploadMbps} Mbps | Lat ${s.latencyMs?.let { "$it ms" } ?: "N/A"} | ${s.sourceNote}"
            }
        }
        sections += PdfSectionBlock("3. Recent Speed Readings (Latest 40)", sampleLines)

        val relLines = if (outageSummary == null || outageSummary.totalMonitoredMs <= 0L) {
            listOf("Passive monitoring has not recorded sufficient observation time for availability calculations.")
        } else {
            listOf(
                "Observed Availability (Monitored Periods Only): ${outageSummary.reliabilityPercent?.let { "$it%" } ?: "Unavailable"}",
                "Observation Coverage of Window: ${outageSummary.observationCoveragePercent?.let { "$it%" } ?: "Unavailable"} (Unmonitored periods excluded from both uptime and downtime)",
                "Recorded Interruption Counts: Daily ${outageSummary.dailyCount}  •  Weekly ${outageSummary.weeklyCount}  •  Monthly ${outageSummary.monthlyCount}",
                "Total Observed Downtime: ${outageSummary.totalObservedDowntimeMs / 60_000L} min  •  Longest Interruption: ${outageSummary.longestInterruptionMs / 60_000L} min"
            )
        }
        sections += PdfSectionBlock("4. Observed Connectivity & Interruption Timeline", relLines + outages.sortedByDescending { it.startedAtEpochMs }.take(30).map { o ->
            val durSec = o.durationMs() / 1000L
            "${fmt.format(Date(o.startedAtEpochMs))} | ${o.category.displayLabel} | ${o.outcome.displayLabel} | ${durSec}s | ${o.note.ifBlank { "No note" }}"
        })

        sections += PdfSectionBlock(
            "5. Methodology & Honest Limitations",
            listOf(
                "Method: Combines owner-recorded speed readings (tagged by Wired Ethernet vs Wi-Fi) with optional passive Android ConnectivityManager observation logs.",
                "Distinction: Observed Wi-Fi or handset interruptions do NOT automatically prove an upstream ISP fault; local Wi-Fi interference, router reboots, VPN tunnels, or handset power states can also cause interruptions.",
                "Coverage Honesty: Periods when the handset was switched off, away from the network, or monitoring was disabled are excluded from availability percentages rather than assumed healthy or down.",
                "Privacy: Generated entirely offline on-device. Review before sharing with third parties."
            )
        )

        return PdfBlueprint(
            bannerTitle = "LAN AUDIT — BROADBAND & ISP EVIDENCE DOSSIER",
            bannerSubtitle = "Generated ${fmt.format(Date(generatedAtEpochMs))} • LAN Audit $appVersion • A4 Evidence Report",
            footerTag = "LAN Audit $appVersion • Broadband & Reliability Dossier • Private Owner Report",
            sections = sections
        )
    }

    fun computeRemainingContractMonths(contractEndIso: String, nowEpochMs: Long): Int {
        val parsed = parseDateFlexible(contractEndIso) ?: return 0
        if (parsed <= nowEpochMs) return 0
        val startCal = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
        val endCal = Calendar.getInstance().apply { timeInMillis = parsed }
        val yearDiff = endCal.get(Calendar.YEAR) - startCal.get(Calendar.YEAR)
        val monthDiff = endCal.get(Calendar.MONTH) - startCal.get(Calendar.MONTH)
        val dayBonus = if (endCal.get(Calendar.DAY_OF_MONTH) > startCal.get(Calendar.DAY_OF_MONTH)) 1 else 0
        return max(0, yearDiff * 12 + monthDiff + dayBonus)
    }

    fun parseDateFlexible(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val formats = listOf("dd/MM/yyyy", "yyyy-MM-dd", "dd-MM-yyyy")
        for (pattern in formats) {
            val sdf = SimpleDateFormat(pattern, Locale.UK).apply { isLenient = false }
            val parsed = runCatching { sdf.parse(clean)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    fun buildPerformanceSummary(
        account: BroadbandAccount,
        metrics: BroadbandValueMetrics,
        currency: String = "£"
    ): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        return buildString {
            appendLine("=== LAN AUDIT BROADBAND PERFORMANCE & VALUE SUMMARY ===")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("Provider: ${account.provider.ifBlank { "Not specified" }}")
            appendLine("Package: ${account.packageName.ifBlank { "Not specified" }}")
            appendLine("Monthly Price: $currency${"%.2f".format(Locale.UK, account.monthlyPriceGbp)} (Annual: $currency${"%.2f".format(Locale.UK, metrics.annualCostGbp)})")
            if (account.contractStartIso.isNotBlank() || account.contractEndIso.isNotBlank()) {
                appendLine("Contract: ${account.contractStartIso.ifBlank { "?" }} to ${account.contractEndIso.ifBlank { "?" }} (${metrics.remainingContractMonths} months remaining, ~$currency${"%.2f".format(Locale.UK, metrics.remainingContractCostGbp)})")
            }
            account.renewalPriceGbp?.let {
                appendLine("Expected Renewal Price: $currency${"%.2f".format(Locale.UK, it)}/month")
            }
            appendLine("Advertised Speeds: ${account.advertisedDownloadMbps} Mbps down / ${account.advertisedUploadMbps} Mbps up")
            account.minimumGuaranteedMbps?.let {
                val status = when (metrics.meetsMinimumGuarantee) {
                    true -> "Met"
                    false -> "BELOW GUARANTEE"
                    null -> "No measured samples recorded"
                }
                appendLine("Minimum Guaranteed Speed: $it Mbps ($status)")
            }
            metrics.averageMeasuredDownloadMbps?.let {
                appendLine("Average Recorded Download Speed (${account.speedSamples.size} entries): $it Mbps")
            }
            metrics.costPerAdvertisedMbpsGbp?.let {
                appendLine("Cost per Advertised Mbps: $currency${"%.3f".format(Locale.UK, it)}/Mbps")
            }
            metrics.costPerMeasuredMbpsGbp?.let {
                appendLine("Cost per Measured Mbps: $currency${"%.3f".format(Locale.UK, it)}/Mbps")
            }
            metrics.monitoredReliabilityPercent?.let {
                appendLine("Observed Reliability (Monitored Periods): $it%")
            }
            if (account.priceHistory.isNotEmpty()) {
                appendLine()
                appendLine("Price Change History:")
                account.priceHistory.forEach { p ->
                    appendLine(" - ${p.effectiveDateIso}: $currency${"%.2f".format(Locale.UK, p.monthlyPriceGbp)}/month ${p.note}".trimEnd())
                }
            }
        }
    }

    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
    private fun round3(v: Double): Double = (v * 1000.0).roundToInt() / 1000.0
}
