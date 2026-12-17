package com.lanaudit.app.diagnostics

import com.lanaudit.app.model.HeatmapPoint
import com.lanaudit.app.model.ProposedApNode
import com.lanaudit.app.model.VirtualFloorWall
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SimulatedRoomGain(
    val roomName: String,
    val measuredAvgDbm: Int,
    val simulatedDbm: Int,
    val deltaDb: Int,
    val crossedWallsCount: Int
)

data class RfSimulationResult(
    val gridDbm: List<List<Float>>,
    val cols: Int,
    val rows: Int,
    val floorWidthMetres: Float,
    val pathLossExponent: Double,
    val calibratedFromMeasurements: Boolean,
    val roomComparisons: List<SimulatedRoomGain>,
    val measuredDeadZoneRooms: Int,
    val simulatedDeadZoneRooms: Int,
    val averageSimulatedDbm: Int,
    val disclaimer: String = "MODELLED ESTIMATE ONLY — Log-distance path loss + wall attenuation approximation, NOT a physical RF site measurement."
)

/**
 * LAN Audit v4.9.2 — Offline RF Attenuation & AP Placement Simulator.
 *
 * Uses a calibrated Log-Distance Path Loss model with exact 2D wall-segment intersection
 * attenuation (Drywall -3 dB, Wood/Glass -4 dB, Brick -8 dB, Reinforced Concrete -14 dB)
 * so the owner can evaluate candidate router / mesh node locations before drilling or rewiring.
 */
object RfCoverageSimulator {

    private const val DEAD_ZONE_THRESHOLD_DBM = -75

    fun simulateFloor(
        proposedAps: List<ProposedApNode>,
        walls: List<VirtualFloorWall>,
        measuredPoints: List<HeatmapPoint>,
        floorWidthMetres: Float = 12f,
        cols: Int = 22,
        rows: Int = 16
    ): RfSimulationResult {
        val safeWidth = floorWidthMetres.coerceIn(4f, 60f)
        val aspectHeightMetres = safeWidth * (rows.toFloat() / cols.toFloat())

        // If user has not placed an AP yet, return an empty neutral structure cleanly
        if (proposedAps.isEmpty()) {
            return RfSimulationResult(
                gridDbm = emptyList(),
                cols = cols,
                rows = rows,
                floorWidthMetres = safeWidth,
                pathLossExponent = 2.8,
                calibratedFromMeasurements = false,
                roomComparisons = emptyList(),
                measuredDeadZoneRooms = 0,
                simulatedDeadZoneRooms = 0,
                averageSimulatedDbm = -95
            )
        }

        // Calibrate path-loss exponent gently if we have >= 2 real measured points and >= 1 AP
        val (pathLossN, calibrated) = calibratePathLossExponent(proposedAps.first(), walls, measuredPoints, safeWidth, aspectHeightMetres)

        val grid = MutableList(rows) { r ->
            val py = (r + 0.5f) / rows.toFloat()
            MutableList(cols) { c ->
                val px = (c + 0.5f) / cols.toFloat()
                predictBestRssiAt(px, py, proposedAps, walls, safeWidth, aspectHeightMetres, pathLossN).first
            }
        }

        val avgGrid = grid.flatten().average().roundToInt().coerceIn(-98, -25)

        // Compare simulated signal against actual measured room averages
        val byRoom = measuredPoints.groupBy { it.roomName.trim().ifBlank { "Unnamed Room" } }
        val roomRows = byRoom.map { (room, pts) ->
            val measuredAvg = pts.map { it.avgRssiDbm }.average().roundToInt()
            val cx = pts.map { it.xNorm }.average().toFloat()
            val cy = pts.map { it.yNorm }.average().toFloat()
            val (simRssi, crossed) = predictBestRssiAt(cx, cy, proposedAps, walls, safeWidth, aspectHeightMetres, pathLossN)
            val simInt = simRssi.roundToInt()
            SimulatedRoomGain(
                roomName = room,
                measuredAvgDbm = measuredAvg,
                simulatedDbm = simInt,
                deltaDb = simInt - measuredAvg,
                crossedWallsCount = crossed
            )
        }.sortedByDescending { it.deltaDb }

        val measuredDead = roomRows.count { it.measuredAvgDbm < DEAD_ZONE_THRESHOLD_DBM }
        val simulatedDead = roomRows.count { it.simulatedDbm < DEAD_ZONE_THRESHOLD_DBM }

        return RfSimulationResult(
            gridDbm = grid,
            cols = cols,
            rows = rows,
            floorWidthMetres = safeWidth,
            pathLossExponent = pathLossN,
            calibratedFromMeasurements = calibrated,
            roomComparisons = roomRows,
            measuredDeadZoneRooms = measuredDead,
            simulatedDeadZoneRooms = simulatedDead,
            averageSimulatedDbm = avgGrid
        )
    }

    /**
     * Predicts best received signal strength (in dBm) at normalised point (xNorm, yNorm)
     * across all proposed AP nodes, returning (bestRssiDbm, wallsCrossedForBestAp).
     */
    fun predictBestRssiAt(
        xNorm: Float,
        yNorm: Float,
        aps: List<ProposedApNode>,
        walls: List<VirtualFloorWall>,
        widthMetres: Float,
        heightMetres: Float,
        pathLossExponent: Double
    ): Pair<Float, Int> {
        var bestRssi = -98.0
        var bestWalls = 0

        for (ap in aps) {
            val dx = (xNorm - ap.xNorm) * widthMetres
            val dy = (yNorm - ap.yNorm) * heightMetres
            val distM = max(1.0, hypot(dx.toDouble(), dy.toDouble()))

            var wallLoss = 0.0
            var crossed = 0
            for (wall in walls) {
                if (segmentsIntersect(ap.xNorm, ap.yNorm, xNorm, yNorm, wall.x1Norm, wall.y1Norm, wall.x2Norm, wall.y2Norm)) {
                    wallLoss += wall.material.attenuationDb
                    crossed++
                }
            }

            val bandBias = if (ap.bandLabel.contains("2.4")) 3.0 else 0.0
            val rssi = ap.txReferenceDbmAt1m.toDouble() + bandBias - 10.0 * pathLossExponent * log10(distM) - wallLoss
            if (rssi > bestRssi) {
                bestRssi = rssi
                bestWalls = crossed
            }
        }

        return bestRssi.toFloat().coerceIn(-98f, -25f) to bestWalls
    }

    /**
     * Calibrates indoor path-loss exponent n in [2.1, 3.8] from measured pins when available,
     * falling back transparently to 2.8 (5 GHz indoor typical) or 2.4 (2.4 GHz).
     */
    private fun calibratePathLossExponent(
        primaryAp: ProposedApNode,
        walls: List<VirtualFloorWall>,
        measuredPoints: List<HeatmapPoint>,
        widthMetres: Float,
        heightMetres: Float
    ): Pair<Double, Boolean> {
        val defaultN = if (primaryAp.bandLabel.contains("2.4")) 2.4 else 2.8
        if (measuredPoints.size < 2) return defaultN to false

        val estimates = mutableListOf<Double>()
        for (pt in measuredPoints) {
            val dx = (pt.xNorm - primaryAp.xNorm) * widthMetres
            val dy = (pt.yNorm - primaryAp.yNorm) * heightMetres
            val distM = hypot(dx.toDouble(), dy.toDouble())
            if (distM < 1.8) continue
            var wallLoss = 0.0
            for (w in walls) {
                if (segmentsIntersect(primaryAp.xNorm, primaryAp.yNorm, pt.xNorm, pt.yNorm, w.x1Norm, w.y1Norm, w.x2Norm, w.y2Norm)) {
                    wallLoss += w.material.attenuationDb
                }
            }
            val denom = 10.0 * log10(distM)
            if (denom > 0.5) {
                val estN = (primaryAp.txReferenceDbmAt1m.toDouble() + (if (primaryAp.bandLabel.contains("2.4")) 3.0 else 0.0) - wallLoss - pt.avgRssiDbm.toDouble()) / denom
                if (estN in 1.8..4.5) estimates += estN
            }
        }
        return if (estimates.size >= 2) {
            estimates.average().coerceIn(2.1, 3.8) to true
        } else {
            defaultN to false
        }
    }

    /**
     * Exact 2D closed segment intersection test between P1(x1,y1)-P2(x2,y2) and Q1(x3,y3)-Q2(x4,y4).
     */
    fun segmentsIntersect(
        x1: Float, y1: Float, x2: Float, y2: Float,
        x3: Float, y3: Float, x4: Float, y4: Float
    ): Boolean {
        val d1 = cross(x3, y3, x4, y4, x1, y1)
        val d2 = cross(x3, y3, x4, y4, x2, y2)
        val d3 = cross(x1, y1, x2, y2, x3, y3)
        val d4 = cross(x1, y1, x2, y2, x4, y4)

        if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
        ) {
            return true
        }
        val eps = 1e-5f
        if (abs(d1) < eps && onSegment(x3, y3, x4, y4, x1, y1)) return true
        if (abs(d2) < eps && onSegment(x3, y3, x4, y4, x2, y2)) return true
        if (abs(d3) < eps && onSegment(x1, y1, x2, y2, x3, y3)) return true
        if (abs(d4) < eps && onSegment(x1, y1, x2, y2, x4, y4)) return true
        return false
    }

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float =
        (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    private fun onSegment(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Boolean =
        px >= min(ax, bx) - 1e-5f && px <= max(ax, bx) + 1e-5f &&
            py >= min(ay, by) - 1e-5f && py <= max(ay, by) + 1e-5f
}
