package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.FieldDiff
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.PeriodDeltaComparison
import com.lanaudit.app.model.RouterMaintenanceRecord
import com.lanaudit.app.model.ScanHistoryEntry
import com.lanaudit.app.model.WifiSamplePoint
import kotlin.math.roundToInt

data class ProfileComparisonReport(
    val leftProfileName: String,
    val rightProfileName: String,
    val configDiffs: List<FieldDiff>,
    val sharedDeviceCount: Int,
    val onlyInLeftNames: List<String>,
    val onlyInRightNames: List<String>,
    val missingBaselineNote: String? = null
)

data class MaintenanceComparisonReport(
    val beforeTitle: String,
    val afterTitle: String,
    val changes: List<FieldDiff>
)

/**
 * Pure comparison engine for v4 Section 4B (Two Saved Profiles, Before/After Maintenance)
 * and Section 4E (Previous-Period Analytics Delta Comparison).
 */
object MultiComparisonEngine {

    fun compareProfiles(left: NetworkProfile, right: NetworkProfile): ProfileComparisonReport {
        val lb = left.baseline
        val rb = right.baseline
        if (lb == null || rb == null) {
            val missing = buildList {
                if (lb == null) add("'${left.name}' has no saved baseline")
                if (rb == null) add("'${right.name}' has no saved baseline")
            }.joinToString("; ")
            return ProfileComparisonReport(
                leftProfileName = left.name,
                rightProfileName = right.name,
                configDiffs = emptyList(),
                sharedDeviceCount = 0,
                onlyInLeftNames = emptyList(),
                onlyInRightNames = emptyList(),
                missingBaselineNote = "Incomplete comparison: $missing."
            )
        }

        val diffs = mutableListOf<FieldDiff>()
        fun addIfDiff(label: String, a: String?, b: String?) {
            val cleanA = a?.ifBlank { "Unavailable" } ?: "Unavailable"
            val cleanB = b?.ifBlank { "Unavailable" } ?: "Unavailable"
            if (cleanA != cleanB) diffs += FieldDiff(label, cleanA, cleanB)
        }

        addIfDiff("SSID", lb.ssid, rb.ssid)
        addIfDiff("Gateway IP", lb.gatewayIp, rb.gatewayIp)
        addIfDiff("Gateway MAC", lb.gatewayMac, rb.gatewayMac)
        addIfDiff("Subnet CIDR", lb.subnetCidr, rb.subnetCidr)
        addIfDiff("Wi-Fi Security", lb.wifiSecurityLabel, rb.wifiSecurityLabel)
        addIfDiff("DNS Servers", lb.dnsServers.sorted().joinToString(", "), rb.dnsServers.sorted().joinToString(", "))
        addIfDiff("Private DNS", lb.privateDnsMode, rb.privateDnsMode)
        addIfDiff("Device VPN Active", if (lb.vpnActive) "Yes" else "No", if (rb.vpnActive) "Yes" else "No")
        addIfDiff("Observed Devices", lb.devices.size.toString(), rb.devices.size.toString())

        val leftKeys = lb.devices.associateBy { d -> d.mac?.uppercase()?.takeIf { it.isNotBlank() } ?: d.ip }
        val rightKeys = rb.devices.associateBy { d -> d.mac?.uppercase()?.takeIf { it.isNotBlank() } ?: d.ip }
        val shared = (leftKeys.keys intersect rightKeys.keys).size
        val onlyLeft = (leftKeys.keys - rightKeys.keys).mapNotNull { leftKeys[it]?.displayName }.sorted()
        val onlyRight = (rightKeys.keys - leftKeys.keys).mapNotNull { rightKeys[it]?.displayName }.sorted()

        return ProfileComparisonReport(
            leftProfileName = left.name,
            rightProfileName = right.name,
            configDiffs = diffs,
            sharedDeviceCount = shared,
            onlyInLeftNames = onlyLeft,
            onlyInRightNames = onlyRight
        )
    }

    fun compareMaintenanceRecords(
        before: RouterMaintenanceRecord,
        after: RouterMaintenanceRecord
    ): MaintenanceComparisonReport {
        val diffs = mutableListOf<FieldDiff>()
        fun addIfChanged(label: String, a: String?, b: String?) {
            val ca = a?.trim()?.ifBlank { "Not recorded" } ?: "Not recorded"
            val cb = b?.trim()?.ifBlank { "Not recorded" } ?: "Not recorded"
            if (ca != cb) diffs += FieldDiff(label, ca, cb)
        }
        addIfChanged("Manufacturer", before.manufacturer, after.manufacturer)
        addIfChanged("Model", before.model, after.model)
        addIfChanged("Firmware Version", before.firmwareVersion, after.firmwareVersion)
        addIfChanged("Firmware Review Date", before.firmwareReviewDateIso, after.firmwareReviewDateIso)
        addIfChanged("Admin Password Changed Date", before.adminPasswordChangedDateIso, after.adminPasswordChangedDateIso)
        addIfChanged("Wi-Fi Password Changed Date", before.wifiPasswordChangedDateIso, after.wifiPasswordChangedDateIso)
        addIfChanged("Config Backup Date", before.configBackupDateIso, after.configBackupDateIso)
        addIfChanged("Firewall Review Date", before.firewallReviewDateIso, after.firewallReviewDateIso)
        addIfChanged("Guest Network Review Date", before.guestNetworkReviewDateIso, after.guestNetworkReviewDateIso)
        addIfChanged("DNS Configuration Notes", before.dnsConfigNotes, after.dnsConfigNotes)
        addIfChanged("VPN Review Date", before.vpnReviewDateIso, after.vpnReviewDateIso)
        addIfChanged("ISP / Package", "${before.ispName} ${before.broadbandPackage}".trim(), "${after.ispName} ${after.broadbandPackage}".trim())
        addIfChanged(
            "Monthly Cost",
            before.monthlyCostGbp?.let { "£%.2f".format(it) },
            after.monthlyCostGbp?.let { "£%.2f".format(it) }
        )

        return MaintenanceComparisonReport(
            beforeTitle = before.routerName,
            afterTitle = after.routerName,
            changes = diffs
        )
    }

    /**
     * Computes current period vs immediately preceding equal-length period averages (Section 4E).
     * Never fabricates averages when sample count is 0.
     */
    fun computePreviousPeriodDeltas(
        wifiSamples: List<WifiSamplePoint>,
        scanHistory: List<ScanHistoryEntry>,
        windowMs: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<PeriodDeltaComparison> {
        val currentStart = nowEpochMs - windowMs
        val prevStart = currentStart - windowMs

        val curWifi = wifiSamples.filter { it.timestampEpochMs in currentStart..nowEpochMs }
        val prevWifi = wifiSamples.filter { it.timestampEpochMs in prevStart until currentStart }

        val curScans = scanHistory.filter { it.timestampEpochMs in currentStart..nowEpochMs }
        val prevScans = scanHistory.filter { it.timestampEpochMs in prevStart until currentStart }

        fun build(label: String, unit: String, curVals: List<Double>, prevVals: List<Double>): PeriodDeltaComparison {
            val curAvg = curVals.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
            val prevAvg = prevVals.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
            val delta = if (curAvg != null && prevAvg != null) round2(curAvg - prevAvg) else null
            return PeriodDeltaComparison(
                metricLabel = label,
                unit = unit,
                currentPeriodAvg = curAvg,
                previousPeriodAvg = prevAvg,
                delta = delta,
                currentSampleCount = curVals.size,
                previousSampleCount = prevVals.size
            )
        }

        return listOf(
            build("Average Wi-Fi Signal", "dBm", curWifi.map { it.rssiDbm.toDouble() }, prevWifi.map { it.rssiDbm.toDouble() }),
            build("Average Security Score", "/100", curScans.mapNotNull { it.securityScore?.toDouble() }, prevScans.mapNotNull { it.securityScore?.toDouble() }),
            build("Average Observed Devices", "devices", curScans.map { it.deviceCount.toDouble() }, prevScans.map { it.deviceCount.toDouble() }),
            build("Average Assessment Coverage", "%", curScans.mapNotNull { it.coveragePercent?.toDouble() }, prevScans.mapNotNull { it.coveragePercent?.toDouble() })
        )
    }

    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
}
