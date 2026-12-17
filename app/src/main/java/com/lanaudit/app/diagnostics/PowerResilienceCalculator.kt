package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.BatterySourceItem
import com.lanaudit.app.model.PowerEquipmentItem
import com.lanaudit.app.model.PowerRuntimeEstimate
import kotlin.math.roundToInt

data class ResilienceChecklistStep(
    val id: String,
    val title: String,
    val detail: String
)

/**
 * Pure Power & Connectivity Resilience Calculator (Section 18 & v4 Section 4I).
 *
 * Uses correct electrical physics without double-counting losses:
 * - Distinguishes mAh (charge at nominal cell voltage, typically 3.6–3.7V for Li-ion) from Wh (energy).
 * - Converts rated mAh to nominal cell energy via `Wh = (mAh * cellVoltageV) / 1000.0`.
 * - Applies battery health (0.30..1.00) and reserve capacity (0.00..0.50) to compute usable cell Wh,
 *   then applies DC-DC boost / inverter conversion efficiency once (conservative, typical, optimistic bands).
 * - Explicitly cautions that local backup power for a router/ONT does NOT guarantee upstream ISP availability.
 */
object PowerResilienceCalculator {

    val defaultEquipmentTemplates: List<PowerEquipmentItem> = listOf(
        PowerEquipmentItem("eq_home_router", "Home Wi-Fi Router", estimatedWatts = 12.0, essential = true),
        PowerEquipmentItem("eq_ont_modem", "Fibre ONT / Broadband Modem", estimatedWatts = 7.0, essential = true),
        PowerEquipmentItem("eq_travel_router", "Compact Travel Router (5V USB)", estimatedWatts = 2.5, essential = true),
        PowerEquipmentItem("eq_camera", "Indoor Wi-Fi Camera (5V USB)", estimatedWatts = 3.0, essential = false)
    )

    val defaultBatteryTemplates: List<BatterySourceItem> = listOf(
        BatterySourceItem("bat_pbank", "20,000 mAh USB Power Bank", ratedMah = 20_000, cellVoltageV = 3.7, typicalEfficiencyPercent = 82.0, isUps = false),
        BatterySourceItem("bat_ups", "Compact Router Mini-UPS (100 Wh)", ratedWh = 100.0, typicalEfficiencyPercent = 85.0, isUps = true)
    )

    val recoveryChecklist: List<ResilienceChecklistStep> = listOf(
        ResilienceChecklistStep(
            id = "res_confirm_outage_scope",
            title = "Confirm local circuit vs wider grid outage",
            detail = "Check your consumer unit (fuse box) before connecting backup power so a tripped breaker isn't mistaken for a grid failure."
        ),
        ResilienceChecklistStep(
            id = "res_prioritise_ont_router",
            title = "Power ONT/modem and essential router only",
            detail = "Disconnect non-essential switches, NAS units, or smart home hubs to maximise battery runtime for essential communications."
        ),
        ResilienceChecklistStep(
            id = "res_verify_voltage",
            title = "Verify DC output voltage and polarity",
            detail = "Confirm router/ONT input voltage (typically 12V DC or 5V USB) and centre-positive polarity before plugging in a DC UPS cable."
        ),
        ResilienceChecklistStep(
            id = "res_mobile_fallback",
            title = "Test cellular / travel router fallback",
            detail = "Local backup power does not guarantee ISP street-cabinet power. Keep a charged phone or travel router tethering plan ready."
        ),
        ResilienceChecklistStep(
            id = "res_surge_recovery",
            title = "Wait 2 minutes after mains restoration",
            detail = "Allow mains power to stabilise before reconnecting surge-sensitive electronics, then verify ONT optical sync before restarting the router."
        ),
        ResilienceChecklistStep(
            id = "res_post_outage_audit",
            title = "Run a LAN Audit check after restoration",
            detail = "Confirm gateway IP, DNS settings, VPN status, and cameras came back online cleanly after power returns."
        )
    )

    fun effectiveEnergyWh(battery: BatterySourceItem): Double {
        if (battery.ratedWh != null && battery.ratedWh > 0.0) {
            return round2(battery.ratedWh)
        }
        val mah = battery.ratedMah ?: return 0.0
        if (mah <= 0) return 0.0
        val v = battery.cellVoltageV.coerceIn(1.2, 48.0)
        return round2((mah.toDouble() * v) / 1000.0)
    }

    fun calculateRuntime(
        equipment: List<PowerEquipmentItem>,
        batteries: List<BatterySourceItem>
    ): PowerRuntimeEstimate {
        val essentialLoad = equipment
            .filter { it.essential && it.effectiveWatts > 0.0 }
            .sumOf { it.effectiveWatts }

        var totalNominalWh = 0.0
        var conservativeUsableWh = 0.0
        var typicalUsableWh = 0.0
        var optimisticUsableWh = 0.0

        for (bat in batteries) {
            val nominalWh = effectiveEnergyWh(bat)
            if (nominalWh <= 0.0) continue
            totalNominalWh += nominalWh
            val healthFactor = (bat.batteryHealthPercent / 100.0).coerceIn(0.30, 1.00)
            val usableFraction = (1.0 - (bat.reservePercent / 100.0).coerceIn(0.0, 0.50))
            val deratedCellWh = nominalWh * healthFactor * usableFraction

            // Apply conversion efficiency once (no double-counting of health/reserve inside efficiency!)
            val typEff = (bat.typicalEfficiencyPercent / 100.0).coerceIn(0.45, 0.95)
            val consEff = (typEff - 0.12).coerceAtLeast(0.40)
            val optEff = (typEff + 0.06).coerceAtMost(0.95)

            conservativeUsableWh += deratedCellWh * consEff
            typicalUsableWh += deratedCellWh * typEff
            optimisticUsableWh += deratedCellWh * optEff
        }

        if (essentialLoad <= 0.0 || totalNominalWh <= 0.0) {
            return PowerRuntimeEstimate(
                totalBatteryEnergyWh = round2(totalNominalWh),
                totalEssentialLoadWatts = round2(essentialLoad),
                conservativeHours = 0.0,
                typicalHours = 0.0,
                optimisticHours = 0.0,
                assumptionsNote = "Add at least one essential equipment load (W) and one battery source (mAh or Wh) to calculate estimated runtime."
            )
        }

        val consHours = round2(conservativeUsableWh / essentialLoad)
        val typHours = round2(typicalUsableWh / essentialLoad)
        val optHours = round2(optimisticUsableWh / essentialLoad)

        val measuredCount = equipment.count { it.essential && it.measuredWatts != null }
        val totalEssentialCount = equipment.count { it.essential }

        val note = buildString {
            append("Calculated from nominal energy (Wh = mAh × cell voltage ÷ 1000 where mAh is entered) adjusted for conversion efficiency (conservative −12%, typical, optimistic +6%). ")
            append("Using measured wattage for $measuredCount/$totalEssentialCount essential device(s). ")
            append("Important: Powering your local router and ONT does NOT guarantee internet availability if the ISP street cabinet or exchange loses power.")
        }

        return PowerRuntimeEstimate(
            totalBatteryEnergyWh = round2(totalNominalWh),
            totalEssentialLoadWatts = round2(essentialLoad),
            conservativeHours = consHours,
            typicalHours = typHours,
            optimisticHours = optHours,
            assumptionsNote = note
        )
    }

    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
}
