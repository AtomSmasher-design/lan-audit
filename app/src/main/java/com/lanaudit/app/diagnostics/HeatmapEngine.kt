package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.SurveyDeltaRow
import com.lanaudit.app.network.SignalDiagnosticsMath
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

data class RoomComparisonRow(
    val roomName: String,
    val sampleCount: Int,
    val avgRssiDbm: Int,
    val minRssiDbm: Int,
    val maxRssiDbm: Int,
    val variationDb: Int,
    val qualityLabel: String,
    val bandsObserved: List<String>
)

data class RouterPositionComparisonRow(
    val positionLabel: String,
    val pointCount: Int,
    val overallAvgRssiDbm: Int,
    val weakestRoom: String?,
    val weakestRssiDbm: Int?
)

/**
 * Pure Room-by-Room Wi-Fi Survey & Approximate Heatmap Engine (Section 07).
 *
 * Uses Inverse Distance Weighting (IDW, power = 2.0) strictly to produce visual
 * colour-coded approximations between measured pins. Always distinguishes actual
 * measured locations from interpolated zones and never presents estimates as exact
 * physical RF measurements.
 */
object HeatmapEngine {

    /**
     * Generates a [cols] x [rows] approximate RSSI grid over normalised coordinates (0..1, 0..1).
     * Returns null entries for cells that are too far (> [maxInfluenceRadius]) from any measured point,
     * so unmeasured areas stay honestly transparent instead of fabricated.
     */
    fun generateIdwGrid(
        points: List<HeatmapPoint>,
        cols: Int = 24,
        rows: Int = 18,
        maxInfluenceRadius: Float = 0.45f,
        power: Double = 2.0
    ): Array<Array<Int?>> {
        val grid = Array(rows) { arrayOfNulls<Int>(cols) }
        if (points.isEmpty() || cols <= 0 || rows <= 0) return grid

        for (r in 0 until rows) {
            val y = (r + 0.5f) / rows.toFloat()
            for (c in 0 until cols) {
                val x = (c + 0.5f) / cols.toFloat()
                var weightSum = 0.0
                var weightedRssi = 0.0
                var exactMatch: Int? = null
                var nearestDist = Float.MAX_VALUE

                for (p in points) {
                    val dist = hypot((x - p.xNorm).toDouble(), (y - p.yNorm).toDouble()).toFloat()
                    if (dist < nearestDist) nearestDist = dist
                    if (dist < 0.015f) {
                        exactMatch = p.avgRssiDbm
                        break
                    }
                    if (dist <= maxInfluenceRadius) {
                        val w = 1.0 / dist.toDouble().pow(power)
                        weightSum += w
                        weightedRssi += w * p.avgRssiDbm
                    }
                }

                grid[r][c] = when {
                    exactMatch != null -> exactMatch
                    nearestDist <= maxInfluenceRadius && weightSum > 0.0 -> (weightedRssi / weightSum).roundToInt()
                    else -> null
                }
            }
        }
        return grid
    }

    fun buildRoomComparison(points: List<HeatmapPoint>): List<RoomComparisonRow> {
        return points.groupBy { it.roomName.trim().ifBlank { "Unnamed Room" } }
            .map { (room, list) ->
                val avg = list.map { it.avgRssiDbm }.average().roundToInt()
                val min = list.minOf { it.minRssiDbm }
                val max = list.maxOf { it.maxRssiDbm }
                val bands = list.mapNotNull { it.frequencyMhz }
                    .map { SignalDiagnosticsMath.frequencyToBandLabel(it) }
                    .distinct()
                    .sorted()
                RoomComparisonRow(
                    roomName = room,
                    sampleCount = list.size,
                    avgRssiDbm = avg,
                    minRssiDbm = min,
                    maxRssiDbm = max,
                    variationDb = (max - min).coerceAtLeast(0),
                    qualityLabel = SignalDiagnosticsMath.rssiToQualityLabel(avg),
                    bandsObserved = bands
                )
            }
            .sortedByDescending { it.avgRssiDbm }
    }

    fun compareRouterPositions(points: List<HeatmapPoint>): List<RouterPositionComparisonRow> {
        return points.groupBy { it.routerPositionLabel.trim().ifBlank { "Default Position" } }
            .map { (pos, list) ->
                val avg = list.map { it.avgRssiDbm }.average().roundToInt()
                val weakest = list.minByOrNull { it.avgRssiDbm }
                RouterPositionComparisonRow(
                    positionLabel = pos,
                    pointCount = list.size,
                    overallAvgRssiDbm = avg,
                    weakestRoom = weakest?.roomName,
                    weakestRssiDbm = weakest?.avgRssiDbm
                )
            }
            .sortedByDescending { it.overallAvgRssiDbm }
    }

    fun generatePracticalRecommendations(rows: List<RoomComparisonRow>): List<String> {
        if (rows.isEmpty()) {
            return listOf("Record measurement points across at least 2–3 rooms to generate placement recommendations.")
        }
        val recs = mutableListOf<String>()
        val weakRooms = rows.filter { it.avgRssiDbm <= -72 }
        if (weakRooms.isEmpty()) {
            recs += "All measured rooms recorded -71 dBm or stronger — current router placement provides solid coverage."
        } else {
            val names = weakRooms.joinToString(", ") { "${it.roomName} (${it.avgRssiDbm} dBm)" }
            recs += "Weakest measured areas: $names. Consider raising the router off the floor, placing it more centrally, or adding a wired access point."
        }
        val highSpread = rows.filter { it.variationDb >= 14 }
        if (highSpread.isNotEmpty()) {
            recs += "High signal variation observed in ${highSpread.joinToString(", ") { it.roomName }} — check for reflections, appliances, or co-channel interference."
        }
        val onlyFiveGhzWeak = weakRooms.filter { it.bandsObserved == listOf("5 GHz") }
        if (onlyFiveGhzWeak.isNotEmpty()) {
            recs += "Rooms measured only on 5 GHz (${onlyFiveGhzWeak.joinToString(", ") { it.roomName }}) may gain stronger range on 2.4 GHz through solid walls."
        }
        return recs
    }

    /**
     * Compares two repeated surveys (e.g. before vs after router repositioning) strictly in linear dB
     * difference — NEVER computes misleading percentages on logarithmic dBm readings (Section 4F).
     */
    fun compareSurveysDeltaDb(
        beforePoints: List<HeatmapPoint>,
        afterPoints: List<HeatmapPoint>
    ): List<SurveyDeltaRow> {
        val beforeByRoom = buildRoomComparison(beforePoints).associateBy { it.roomName.lowercase() }
        val afterByRoom = buildRoomComparison(afterPoints).associateBy { it.roomName.lowercase() }
        val commonKeys = (beforeByRoom.keys intersect afterByRoom.keys).sorted()
        return commonKeys.mapNotNull { key ->
            val b = beforeByRoom[key] ?: return@mapNotNull null
            val a = afterByRoom[key] ?: return@mapNotNull null
            val delta = a.avgRssiDbm - b.avgRssiDbm
            val interp = when {
                delta >= 6 -> "Marked improvement (+$delta dB; ~4× stronger RF power)"
                delta >= 3 -> "Noticeable improvement (+$delta dB; ~2× stronger RF power)"
                delta > 0 -> "Slight improvement (+$delta dB)"
                delta == 0 -> "Unchanged (0 dB)"
                delta <= -6 -> "Marked reduction ($delta dB)"
                delta <= -3 -> "Noticeable reduction ($delta dB)"
                else -> "Slight reduction ($delta dB)"
            }
            SurveyDeltaRow(
                roomName = a.roomName,
                beforeAvgDbm = b.avgRssiDbm,
                afterAvgDbm = a.avgRssiDbm,
                deltaDb = delta,
                interpretation = interp
            )
        }
    }
}
