package com.lanaudit.app

import com.lanaudit.app.diagnostics.AndroidSecurityAssessor
import com.lanaudit.app.diagnostics.BroadbandValueCalculator
import com.lanaudit.app.diagnostics.PowerResilienceCalculator
import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.BroadbandAccount
import com.lanaudit.app.model.BroadbandSpeedSample
import com.lanaudit.app.model.PowerEquipmentItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V3BroadbandPowerAndHandsetTest {

    @Test
    fun broadbandCalculatorComputesUkValueAndMinimumGuarantee() {
        val account = BroadbandAccount(
            provider = "Zen Internet",
            packageName = "Full Fibre 100",
            advertisedDownloadMbps = 100.0,
            advertisedUploadMbps = 20.0,
            minimumGuaranteedMbps = 80.0,
            monthlyPriceGbp = 35.0,
            contractStartIso = "01/01/2026",
            contractEndIso = "01/07/2027",
            speedSamples = listOf(
                BroadbandSpeedSample("s1", 1000L, 92.0, 19.0),
                BroadbandSpeedSample("s2", 2000L, 88.0, 18.5)
            )
        )
        // Reference date: 01/01/2027 -> 6 months remaining
        val refTime = BroadbandValueCalculator.parseDateFlexible("01/01/2027")!!
        val metrics = BroadbandValueCalculator.calculate(account, monitoredReliabilityPercent = 99.6, nowEpochMs = refTime)
        assertEquals(420.0, metrics.annualCostGbp, 0.01)
        assertEquals(6, metrics.remainingContractMonths)
        assertEquals(210.0, metrics.remainingContractCostGbp, 0.01)
        assertEquals(0.35, metrics.costPerAdvertisedMbpsGbp!!, 0.001)
        assertEquals(90.0, metrics.averageMeasuredDownloadMbps!!, 0.01)
        assertEquals(true, metrics.meetsMinimumGuarantee)

        val summary = BroadbandValueCalculator.buildPerformanceSummary(account, metrics)
        assertTrue(summary.contains("£35.00"))
        assertTrue(summary.contains("£420.00"))
        assertTrue(summary.contains("99.6%"))
    }

    @Test
    fun powerResilienceCalculatorDistinguishesMahFromWhAndAppliesEfficiencyBands() {
        val eq = listOf(
            PowerEquipmentItem("r1", "Router", estimatedWatts = 12.0, measuredWatts = 8.0, essential = true),
            PowerEquipmentItem("m1", "Travel Router", estimatedWatts = 2.0, essential = true),
            PowerEquipmentItem("c1", "Non-essential Cam", estimatedWatts = 5.0, essential = false)
        )
        // 20,000 mAh @ 3.7V = 74.0 Wh; typical 80% = 59.2 Wh; load = 8 + 2 = 10W -> 5.92h typical
        val bat = listOf(
            BatterySourceItem("b1", "20k PowerBank", ratedMah = 20_000, cellVoltageV = 3.7, typicalEfficiencyPercent = 80.0)
        )
        val est = PowerResilienceCalculator.calculateRuntime(eq, bat)
        assertEquals(74.0, est.totalBatteryEnergyWh, 0.01)
        assertEquals(10.0, est.totalEssentialLoadWatts, 0.01)
        assertEquals(5.92, est.typicalHours, 0.01)
        assertTrue(est.conservativeHours < est.typicalHours)
        assertTrue(est.optimisticHours > est.typicalHours)
        assertTrue(est.assumptionsNote.contains("does NOT guarantee internet availability"))
    }

    @Test
    fun androidSecurityAssessorNeverPenalisesDeveloperOptionsOrUsbDebugging() {
        val withoutDev = AndroidSecurityAssessor.computeScoreAndReport(
            manufacturer = "ExampleOEM",
            model = "TestHandset",
            androidVersion = "13",
            apiLevel = 33,
            securityPatchDate = "2024-03-01",
            screenLockConfigured = true,
            biometricStatusLabel = "Available & enrolled",
            encryptionStatusLabel = "File-Based Encryption (Active)",
            vpnActive = true,
            privateDnsMode = "Strict",
            privateDnsHost = "dns.example-dot.net",
            developerOptionsEnabled = false,
            usbDebuggingEnabled = false,
            installSourceLabel = "Direct local APK install",
            permissionsSummary = emptyList(),
            verifiedGuidedIds = setOf("unknown_sources", "vpn_configuration")
        )
        val withDev = AndroidSecurityAssessor.computeScoreAndReport(
            manufacturer = "ExampleOEM",
            model = "TestHandset",
            androidVersion = "13",
            apiLevel = 33,
            securityPatchDate = "2024-03-01",
            screenLockConfigured = true,
            biometricStatusLabel = "Available & enrolled",
            encryptionStatusLabel = "File-Based Encryption (Active)",
            vpnActive = true,
            privateDnsMode = "Strict",
            privateDnsHost = "dns.example-dot.net",
            developerOptionsEnabled = true,
            usbDebuggingEnabled = true,
            installSourceLabel = "Direct local APK install",
            permissionsSummary = emptyList(),
            verifiedGuidedIds = setOf("unknown_sources", "vpn_configuration")
        )
        assertEquals("Developer options / ADB must NEVER reduce handset security score", withoutDev.score, withDev.score)
        assertTrue(withDev.observations.any { it.contains("no penalty", ignoreCase = true) })
        assertFalse(withoutDev.score == 0)
    }
}
