package com.lanaudit.app.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AnalyticsChartPoint(
    val timestampEpochMs: Long,
    val value: Double,
    val label: String = ""
)

/**
 * Renders local historical analytics charts to high-contrast PNG images
 * and CSV files for offline personal archival (Section 16).
 */
object AnalyticsChartExporter {

    fun toCsv(seriesTitle: String, unit: String, points: List<AnalyticsChartPoint>): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.UK)
        return buildString {
            appendLine("# LAN Audit Local Historical Analytics — $seriesTitle")
            appendLine("# Samples: ${points.size}")
            appendLine("Timestamp (UK),Value ($unit),Label")
            points.sortedBy { it.timestampEpochMs }.forEach { pt ->
                appendLine("${fmt.format(Date(pt.timestampEpochMs))},${pt.value},${pt.label.replace(",", ";")}")
            }
        }
    }

    fun toPngBytes(
        title: String,
        subtitle: String,
        unit: String,
        points: List<AnalyticsChartPoint>
    ): ByteArray {
        val w = 1080
        val h = 640
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(11, 16, 24)) // Obsidian dark background

        val titlePaint = Paint().apply {
            color = Color.rgb(241, 245, 249)
            textSize = 30f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.rgb(148, 163, 184)
            textSize = 20f
            isAntiAlias = true
        }
        val gridPaint = Paint().apply {
            color = Color.rgb(34, 48, 68)
            strokeWidth = 2f
        }
        val linePaint = Paint().apply {
            color = Color.rgb(56, 189, 248) // Cyan accent
            strokeWidth = 5f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
        val dotPaint = Paint().apply {
            color = Color.rgb(52, 211, 153) // Emerald dot
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        canvas.drawText("LAN Audit — $title", 48f, 64f, titlePaint)
        canvas.drawText(subtitle, 48f, 98f, subPaint)

        val left = 96f
        val top = 140f
        val right = w - 48f
        val bottom = h - 88f

        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4f
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        if (points.size >= 2) {
            val sorted = points.sortedBy { it.timestampEpochMs }
            val minV = sorted.minOf { it.value }
            val maxV = sorted.maxOf { it.value }
            val span = (maxV - minV).let { if (it < 0.001) 1.0 else it }

            canvas.drawText("${"%.1f".format(maxV)} $unit", 12f, top + 10f, subPaint)
            canvas.drawText("${"%.1f".format(minV)} $unit", 12f, bottom, subPaint)

            val path = Path()
            sorted.forEachIndexed { idx, pt ->
                val x = left + (right - left) * (idx.toFloat() / (sorted.size - 1).toFloat())
                val normY = ((pt.value - minV) / span).toFloat().coerceIn(0f, 1f)
                val y = bottom - (bottom - top) * normY
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)
            sorted.forEachIndexed { idx, pt ->
                val x = left + (right - left) * (idx.toFloat() / (sorted.size - 1).toFloat())
                val normY = ((pt.value - minV) / span).toFloat().coerceIn(0f, 1f)
                val y = bottom - (bottom - top) * normY
                canvas.drawCircle(x, y, 6f, dotPaint)
            }
        } else {
            canvas.drawText("At least 2 real recorded samples are required to render a trend chart.", left + 20f, (top + bottom) / 2f, subPaint)
        }

        val dateFmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK)
        canvas.drawText("Exported locally ${dateFmt.format(Date())} • Samples: ${points.size}", 48f, h - 28f, subPaint)

        return ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, baos)
            bmp.recycle()
            baos.toByteArray()
        }
    }
}
