package com.lanaudit.app.inventory

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.lanaudit.app.model.PersonalAsset
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WifiQrSecurityType(val qrCodeToken: String, val displayLabel: String) {
    WPA("WPA", "WPA / WPA2 / WPA3 (SAE)"),
    WEP("WEP", "WEP (Legacy)"),
    NOPASS("nopass", "Open (No Password)")
}

data class QrMatrixData(
    val width: Int,
    val height: Int,
    val modules: BooleanArray
) {
    fun get(x: Int, y: Int): Boolean = modules[y * width + x]
}

sealed class AssetQrScanValidation {
    data class ValidOpaqueAssetId(val opaqueId: String) : AssetQrScanValidation()
    data class Rejected(val reason: String) : AssetQrScanValidation()
}

/**
 * Entirely local QR Code Engine (Sections 11 & 12) powered by ZXing Core (Apache 2.0).
 *
 * Security & privacy invariants:
 * - Asset QR codes contain ONLY a random opaque local asset ID (`LA-ASSET-<16 uppercase hex>`).
 *   They NEVER contain MAC addresses, IPs, serial numbers, passwords, SSIDs, or owner names.
 * - Scanned QR validation strictly rejects URLs (`http://`, `https://`), shell commands,
 *   deep-link intents, or anything outside the `LA-ASSET-[0-9A-F]{16}` grammar.
 * - Guest Wi-Fi QR formatting properly escapes special characters (`\`, `;`, `,`, `:`, `"`)
 *   and operates purely in transient memory without logging or persisting credentials.
 */
object QrCodeEngine {

    private val OPAQUE_ID_REGEX = Regex("^LA-ASSET-[0-9A-F]{16}$")
    private val secureRandom = SecureRandom()

    fun generateOpaqueAssetId(): String {
        val bytes = ByteArray(8)
        secureRandom.nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02X".format(it) }
        return "LA-ASSET-$hex"
    }

    /**
     * Strictly validates a scanned or manually typed QR payload before lookup.
     * Never opens URLs or executes arbitrary strings.
     */
    fun validateAssetQrPayload(rawPayload: String?): AssetQrScanValidation {
        val trimmed = rawPayload?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return AssetQrScanValidation.Rejected("No QR payload detected.")
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("intent:") || lower.startsWith("javascript:") ||
            lower.startsWith("tel:") || lower.startsWith("smsto:") ||
            lower.startsWith("wifi:")
        ) {
            return AssetQrScanValidation.Rejected("Rejected non-asset QR payload (URLs, intents, and Wi-Fi payloads are never executed automatically).")
        }
        val upper = trimmed.uppercase(Locale.ROOT)
        return if (OPAQUE_ID_REGEX.matches(upper)) {
            AssetQrScanValidation.ValidOpaqueAssetId(upper)
        } else {
            AssetQrScanValidation.Rejected("Unrecognised QR code format. Expected a LAN Audit opaque asset ID (LA-ASSET-XXXXXXXXXXXXXXXX).")
        }
    }

    /**
     * Builds a standards-compliant Wi-Fi configuration QR string (ZXing/Android format).
     * Credentials remain strictly in memory — never logged.
     */
    fun buildGuestWifiQrPayload(
        ssid: String,
        password: String,
        security: WifiQrSecurityType,
        hidden: Boolean
    ): Result<String> {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isEmpty()) {
            return Result.failure(IllegalArgumentException("Network name (SSID) is required."))
        }
        if (security != WifiQrSecurityType.NOPASS && password.isEmpty()) {
            return Result.failure(IllegalArgumentException("Password is required for ${security.displayLabel} networks."))
        }
        val escapedSsid = escapeWifiQrField(cleanSsid)
        val escapedPass = if (security == WifiQrSecurityType.NOPASS) "" else escapeWifiQrField(password)
        val hiddenFlag = if (hidden) "true" else "false"
        return Result.success("WIFI:T:${security.qrCodeToken};S:$escapedSsid;P:$escapedPass;H:$hiddenFlag;;")
    }

    fun escapeWifiQrField(value: String): String {
        val sb = StringBuilder(value.length + 4)
        for (ch in value) {
            if (ch == '\\' || ch == ';' || ch == ',' || ch == ':' || ch == '"') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    /**
     * Pure JVM QR matrix encoder (works identically in Android runtime & JVM unit tests).
     */
    fun encodeMatrix(payload: String, sizePx: Int = 256): QrMatrixData {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix: BitMatrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val modules = BooleanArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                modules[y * matrix.width + x] = matrix.get(x, y)
            }
        }
        return QrMatrixData(matrix.width, matrix.height, modules)
    }

    /**
     * Pure JVM QR decoder operating on raw ARGB pixel array (unit-testable without Android Bitmap!).
     */
    fun decodeFromRgbPixels(width: Int, height: Int, pixels: IntArray): Result<String> {
        return runCatching {
            val source = RGBLuminanceSource(width, height, pixels)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
            )
            try {
                MultiFormatReader().decode(bitmap, hints).text
            } catch (_: com.google.zxing.NotFoundException) {
                // ZXing misses a few clean, computer-drawn codes. Read those again as a plain barcode image.
                MultiFormatReader().decode(bitmap, hints + (DecodeHintType.PURE_BARCODE to true)).text
            }
        }
    }

    fun matrixToRgbPixels(data: QrMatrixData): IntArray {
        val pixels = IntArray(data.width * data.height)
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        for (i in data.modules.indices) {
            pixels[i] = if (data.modules[i]) black else white
        }
        return pixels
    }

    fun renderQrBitmap(payload: String, sizePx: Int = 512): Bitmap {
        val matrix = encodeMatrix(payload, sizePx)
        val pixels = matrixToRgbPixels(matrix)
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }

    fun decodeFromBitmap(bitmap: Bitmap): Result<String> {
        val scaled = if (bitmap.width > 1200 || bitmap.height > 1200) {
            val ratio = 1200f / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        return decodeFromRgbPixels(scaled.width, scaled.height, pixels)
    }

    /**
     * Generates a printable A4 QR Label Sheet PDF (3 columns x 4 rows per page)
     * containing strictly opaque asset IDs + user display label (no serials/MACs/IPs/owners).
     */
    fun generateA4AssetLabelSheetPdf(assets: List<PersonalAsset>): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val cols = 3
        val rows = 4
        val perPage = cols * rows
        val pages = if (assets.isEmpty()) 1 else ((assets.size + perPage - 1) / perPage)

        val borderPaint = Paint().apply {
            color = Color.rgb(180, 190, 200)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val titlePaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.rgb(71, 85, 105)
            textSize = 8.5f
            isAntiAlias = true
        }
        val headerPaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 13f
            isFakeBoldText = true
            isAntiAlias = true
        }

        val marginX = 32f
        val topMargin = 54f
        val cellW = (pageWidth - marginX * 2) / cols
        val cellH = (pageHeight - topMargin - 36f) / rows

        for (pageIdx in 0 until pages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIdx + 1).create()
            val page = doc.startPage(pageInfo)
            val canvas: Canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            canvas.drawText(
                "LAN Audit — Opaque Personal Asset QR Labels (Page ${pageIdx + 1}/$pages)",
                marginX,
                34f,
                headerPaint
            )

            val slice = assets.drop(pageIdx * perPage).take(perPage)
            slice.forEachIndexed { idx, asset ->
                val col = idx % cols
                val row = idx / cols
                val left = marginX + col * cellW
                val top = topMargin + row * cellH
                canvas.drawRect(left + 4f, top + 4f, left + cellW - 4f, top + cellH - 4f, borderPaint)

                val qrSize = 108
                val qrBmp = renderQrBitmap(asset.qrOpaqueId, qrSize)
                val qrLeft = left + (cellW - qrSize) / 2f
                val qrTop = top + 12f
                canvas.drawBitmap(qrBmp, qrLeft, qrTop, null)
                qrBmp.recycle()

                val safeTitle = asset.name.take(24)
                canvas.drawText(safeTitle, left + 10f, top + qrSize + 28f, titlePaint)
                canvas.drawText(asset.category.displayLabel, left + 10f, top + qrSize + 41f, subPaint)
                canvas.drawText(asset.qrOpaqueId, left + 10f, top + qrSize + 54f, subPaint)
            }
            doc.finishPage(page)
        }

        return ByteArrayOutputStream().use { baos ->
            doc.writeTo(baos)
            doc.close()
            baos.toByteArray()
        }
    }

    /**
     * Generates a printable A4 Guest Wi-Fi Access Card PDF with an explicit security warning
     * noting that the printed/exported card contains the network credentials.
     */
    fun generateGuestWifiAccessCardPdf(
        displayTitle: String,
        ssid: String,
        password: String,
        security: WifiQrSecurityType,
        hidden: Boolean,
        expiryReminderNote: String
    ): Result<ByteArray> {
        val payloadRes = buildGuestWifiQrPayload(ssid, password, security, hidden)
        if (payloadRes.isFailure) return Result.failure(payloadRes.exceptionOrNull()!!)

        return runCatching {
            val payload = payloadRes.getOrThrow()
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val cardPaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            val titlePaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                textSize = 22f
                isFakeBoldText = true
                isAntiAlias = true
            }
            val labelPaint = Paint().apply {
                color = Color.rgb(71, 85, 105)
                textSize = 12f
                isAntiAlias = true
            }
            val valuePaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                textSize = 15f
                isFakeBoldText = true
                isAntiAlias = true
            }
            val warnPaint = Paint().apply {
                color = Color.rgb(180, 83, 9)
                textSize = 10f
                isAntiAlias = true
            }

            canvas.drawRect(56f, 68f, 539f, 680f, cardPaint)
            canvas.drawText(displayTitle.ifBlank { "Guest Wi-Fi Access" }, 84f, 118f, titlePaint)
            canvas.drawText("Scan this QR code with your phone camera to connect:", 84f, 146f, labelPaint)

            val qrBmp = renderQrBitmap(payload, 260)
            canvas.drawBitmap(qrBmp, 167f, 170f, null)
            qrBmp.recycle()

            canvas.drawText("Network Name (SSID)", 84f, 466f, labelPaint)
            canvas.drawText(ssid.trim(), 84f, 488f, valuePaint)

            canvas.drawText("Security Type", 84f, 520f, labelPaint)
            canvas.drawText("${security.displayLabel}${if (hidden) " • Hidden Network" else ""}", 84f, 542f, valuePaint)

            if (security != WifiQrSecurityType.NOPASS) {
                canvas.drawText("Password", 84f, 574f, labelPaint)
                canvas.drawText(password, 84f, 596f, valuePaint)
            }

            if (expiryReminderNote.isNotBlank()) {
                canvas.drawText("Reminder: $expiryReminderNote", 84f, 628f, warnPaint)
                canvas.drawText("(Note: Reminders do NOT revoke Wi-Fi access automatically — rotate the password on your router.)", 84f, 644f, warnPaint)
            }

            val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK).format(Date())
            canvas.drawText("Security notice: This exported card contains Wi-Fi credentials. Store or share responsibly. Generated $dateStr.", 56f, 712f, warnPaint)

            doc.finishPage(page)
            ByteArrayOutputStream().use { baos ->
                doc.writeTo(baos)
                doc.close()
                baos.toByteArray()
            }
        }
    }
}
