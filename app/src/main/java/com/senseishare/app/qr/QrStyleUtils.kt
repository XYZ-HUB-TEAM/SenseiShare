package com.senseishare.app.qr

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder

/**
 * Pure Kotlin QR geometry & EC-Level-H encoding helpers for Sensei Share's branded QR.
 * Kept free of Android framework imports so unit tests can verify matrix encoding and scannability.
 */
object QrStyleUtils {

    const val QUIET_ZONE_MODULES = 3

    /** Encodes [content] into a crisp raw QR [ByteMatrix] using Error Correction Level H (30%). */
    fun encodeMatrix(content: String): ByteMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        return Encoder.encode(content, ErrorCorrectionLevel.H, hints).matrix
    }

    /**
     * Returns an odd module count for the centered logo badge (~20% of matrix width,
     * covering only ~4% of total QR area — comfortably inside Level H's 30% recovery budget).
     */
    fun computeCenterCutoutModules(matrixSize: Int): Int {
        if (matrixSize < 21) return 0
        val raw = (matrixSize * 0.20f).toInt().coerceIn(5, 11)
        val odd = if (raw % 2 == 0) raw + 1 else raw
        // Keep a comfortable safety margin away from the 7x7 finder eyes
        val maxAllowed = (matrixSize - 16).coerceAtLeast(5)
        val capped = odd.coerceAtMost(if (maxAllowed % 2 == 0) maxAllowed - 1 else maxAllowed)
        return if (matrixSize % 2 == 0 && capped % 2 == 1) (capped - 1).coerceAtLeast(4) else capped
    }

    /** True when `(x, y)` lies inside one of the 3 finder patterns (7x7) or their 1-module separator. */
    fun isInsideFinderZone(x: Int, y: Int, matrixSize: Int): Boolean {
        val topLeft = x in 0..7 && y in 0..7
        val topRight = x in (matrixSize - 8) until matrixSize && y in 0..7
        val bottomLeft = x in 0..7 && y in (matrixSize - 8) until matrixSize
        return topLeft || topRight || bottomLeft
    }

    /** True when `(x, y)` lies inside the centered circular/squircle emblem cutout zone. */
    fun isInsideCenterCutout(x: Int, y: Int, matrixSize: Int, cutoutModules: Int): Boolean {
        if (cutoutModules <= 0) return false
        val start = (matrixSize - cutoutModules) / 2
        val end = start + cutoutModules
        return x in start until end && y in start until end
    }

    /**
     * Builds an integer ARGB pixel preview where the finder zones remain intact and the center
     * logo cutout is cleared to light pixels — used to verify ZXing scannability in JVM tests.
     */
    fun renderTestPixelsWithCutout(
        matrix: ByteMatrix,
        scale: Int = 8,
        darkArgb: Int = 0xFF0A0A0C.toInt(),
        lightArgb: Int = 0xFFF4F4F6.toInt()
    ): Triple<Int, Int, IntArray> {
        val n = matrix.width
        val cutout = computeCenterCutoutModules(n)
        val quiet = QUIET_ZONE_MODULES
        val totalModules = n + quiet * 2
        val sizePx = totalModules * scale
        val pixels = IntArray(sizePx * sizePx) { lightArgb }

        for (my in 0 until n) {
            for (mx in 0 until n) {
                if (matrix[mx, my].toInt() != 1) continue
                if (!isInsideFinderZone(mx, my, n) && isInsideCenterCutout(mx, my, n, cutout)) {
                    continue
                }
                val startX = (mx + quiet) * scale
                val startY = (my + quiet) * scale
                for (dy in 0 until scale) {
                    val rowOff = (startY + dy) * sizePx + startX
                    for (dx in 0 until scale) {
                        pixels[rowOff + dx] = darkArgb
                    }
                }
            }
        }
        return Triple(sizePx, sizePx, pixels)
    }
}
