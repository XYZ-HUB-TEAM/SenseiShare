package com.senseishare.app.qr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom-branded Sensei Share QR bitmap generator (100% offline, ISO-compliant, Level H EC):
 * - Smooth liquid-connected rounded-dot modules with subtle obsidian-titanium gradient
 * - Custom rounded enso-style finder eyes in top-left, top-right, and bottom-left corners
 * - High-contrast dark-on-pearl palette (>14:1 contrast) so stock cameras scan instantaneously
 * - Centered obsidian badge housing the brushed-titanium Sensei Share emblem (or crisp Wi-Fi glyph)
 */
object QrCodeGenerator {

    enum class CenterBadge {
        SENSEI_EMBLEM,
        WIFI_ICON
    }

    fun generate(
        content: String,
        sizePx: Int = 680,
        centerLogo: Bitmap? = null,
        badge: CenterBadge = CenterBadge.SENSEI_EMBLEM
    ): Bitmap? {
        if (content.isBlank() || sizePx <= 64) return null
        return try {
            val matrix = QrStyleUtils.encodeMatrix(content)
            val n = matrix.width
            val quiet = QrStyleUtils.QUIET_ZONE_MODULES
            val cutoutModules = QrStyleUtils.computeCenterCutoutModules(n)
            val totalModules = n + quiet * 2
            val modSize = sizePx.toFloat() / totalModules.toFloat()
            val origin = quiet * modSize

            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // 1. Matte pearl-titanium background card (high contrast for instant real-phone scans)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F4F4F6")
                style = Paint.Style.FILL
            }
            val bgRadius = modSize * 2.2f
            canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), bgRadius, bgRadius, bgPaint)

            // Subtle hairline metallic border on the QR tile itself
            val tileStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#18000000")
                style = Paint.Style.STROKE
                strokeWidth = (sizePx * 0.004f).coerceAtLeast(1.5f)
            }
            canvas.drawRoundRect(
                RectF(1.5f, 1.5f, sizePx - 1.5f, sizePx - 1.5f),
                bgRadius,
                bgRadius,
                tileStroke
            )

            // 2. Shared obsidian-to-graphite diagonal gradient paint for data modules
            val modulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                    intArrayOf(
                        Color.parseColor("#08080A"),
                        Color.parseColor("#1C1C23"),
                        Color.parseColor("#09090C")
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            fun isDarkData(x: Int, y: Int): Boolean {
                if (x < 0 || y < 0 || x >= n || y >= n) return false
                if (QrStyleUtils.isInsideFinderZone(x, y, n)) return false
                if (QrStyleUtils.isInsideCenterCutout(x, y, n, cutoutModules)) return false
                return matrix[x, y].toInt() == 1
            }

            // 3. Render smooth liquid-connected rounded modules
            val rCorner = modSize * 0.44f
            val pad = modSize * 0.055f
            val rect = RectF()

            for (y in 0 until n) {
                for (x in 0 until n) {
                    if (!isDarkData(x, y)) continue
                    val left = origin + x * modSize
                    val top = origin + y * modSize
                    val cx = left + modSize / 2f
                    val cy = top + modSize / 2f

                    val hasRight = isDarkData(x + 1, y)
                    val hasLeft = isDarkData(x - 1, y)
                    val hasDown = isDarkData(x, y + 1)
                    val hasUp = isDarkData(x, y - 1)

                    if (!hasRight && !hasLeft && !hasDown && !hasUp) {
                        // Isolated module -> crisp obsidian dot
                        canvas.drawCircle(cx, cy, modSize * 0.43f, modulePaint)
                    } else {
                        // Core rounded dot
                        rect.set(left + pad, top + pad, left + modSize - pad, top + modSize - pad)
                        canvas.drawRoundRect(rect, rCorner, rCorner, modulePaint)

                        // Smooth bridges connecting horizontal/vertical neighbors for sleek liquid flow
                        if (hasRight) {
                            rect.set(cx, top + pad, cx + modSize, top + modSize - pad)
                            canvas.drawRect(rect, modulePaint)
                        }
                        if (hasDown) {
                            rect.set(left + pad, cy, left + modSize - pad, cy + modSize)
                            canvas.drawRect(rect, modulePaint)
                        }
                    }
                }
            }

            // 4. Custom rounded enso-style Finder Eyes (TL, TR, BL)
            val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                    Color.parseColor("#060608"),
                    Color.parseColor("#18181E"),
                    Shader.TileMode.CLAMP
                )
            }
            val eyeHolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F4F4F6")
                style = Paint.Style.FILL
            }
            val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#09090C")
                style = Paint.Style.FILL
            }

            val finderPositions = listOf(
                0 to 0,
                (n - 7) to 0,
                0 to (n - 7)
            )
            finderPositions.forEach { (fx, fy) ->
                val el = origin + fx * modSize
                val et = origin + fy * modSize
                val eyeW = 7f * modSize

                // Outer thick rounded frame
                canvas.drawRoundRect(
                    RectF(el, et, el + eyeW, et + eyeW),
                    modSize * 2.05f,
                    modSize * 2.05f,
                    eyePaint
                )
                // Inner light ring cutout (5x5)
                canvas.drawRoundRect(
                    RectF(el + modSize, et + modSize, el + 6f * modSize, et + 6f * modSize),
                    modSize * 1.4f,
                    modSize * 1.4f,
                    eyeHolePaint
                )
                // Inner solid rounded pupil (3x3)
                canvas.drawRoundRect(
                    RectF(el + 2f * modSize, et + 2f * modSize, el + 5f * modSize, et + 5f * modSize),
                    modSize * 1.05f,
                    modSize * 1.05f,
                    pupilPaint
                )
            }

            // 5. Centered Obsidian Sensei Emblem Badge
            if (cutoutModules > 0) {
                val badgeStart = (n - cutoutModules) / 2f
                val badgeOuterSize = cutoutModules * modSize
                val bl = origin + badgeStart * modSize
                val bt = origin + badgeStart * modSize
                val bcx = bl + badgeOuterSize / 2f
                val bcy = bt + badgeOuterSize / 2f

                // Outer matte pearl halo clearing any neighboring ink smoothly
                val haloPad = modSize * 0.25f
                canvas.drawRoundRect(
                    RectF(bl - haloPad, bt - haloPad, bl + badgeOuterSize + haloPad, bt + badgeOuterSize + haloPad),
                    badgeOuterSize * 0.30f,
                    badgeOuterSize * 0.30f,
                    eyeHolePaint
                )

                // Sculpted obsidian badge surface
                val badgeRect = RectF(bl + modSize * 0.22f, bt + modSize * 0.22f, bl + badgeOuterSize - modSize * 0.22f, bt + badgeOuterSize - modSize * 0.22f)
                val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = LinearGradient(
                        badgeRect.left, badgeRect.top, badgeRect.right, badgeRect.bottom,
                        Color.parseColor("#18181F"),
                        Color.parseColor("#08080A"),
                        Shader.TileMode.CLAMP
                    )
                }
                val badgeCorner = badgeRect.width() * 0.28f
                canvas.drawRoundRect(badgeRect, badgeCorner, badgeCorner, badgeBg)

                // Subtle brushed-silver metallic border around the badge
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (modSize * 0.16f).coerceAtLeast(1.8f)
                    shader = SweepGradient(
                        bcx, bcy,
                        intArrayOf(
                            Color.parseColor("#6E6E78"),
                            Color.parseColor("#E4E4E7"),
                            Color.parseColor("#3A3A44"),
                            Color.parseColor("#D4D4D8"),
                            Color.parseColor("#6E6E78")
                        ),
                        null
                    )
                }
                canvas.drawRoundRect(badgeRect, badgeCorner, badgeCorner, rimPaint)

                if (badge == CenterBadge.WIFI_ICON) {
                    drawWifiGlyph(canvas, bcx, bcy, badgeRect.width() * 0.56f)
                } else if (centerLogo != null && !centerLogo.isRecycled) {
                    val innerPad = badgeRect.width() * 0.14f
                    val dst = RectF(
                        badgeRect.left + innerPad,
                        badgeRect.top + innerPad,
                        badgeRect.right - innerPad,
                        badgeRect.bottom - innerPad
                    )
                    val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(centerLogo, null, dst, logoPaint)
                } else {
                    drawFallbackEnsoGlyph(canvas, bcx, bcy, badgeRect.width() * 0.56f)
                }
            }

            bitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun drawWifiGlyph(canvas: Canvas, cx: Float, cy: Float, span: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F4F4F6")
            style = Paint.Style.STROKE
            strokeWidth = (span * 0.11f).coerceAtLeast(2.2f)
            strokeCap = Paint.Cap.ROUND
        }
        val baseY = cy + span * 0.28f
        val radii = listOf(span * 0.30f, span * 0.52f, span * 0.74f)
        radii.forEach { r ->
            val rect = RectF(cx - r, baseY - r, cx + r, baseY + r)
            canvas.drawArc(rect, -135f, 90f, false, paint)
        }
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, baseY, (span * 0.085f).coerceAtLeast(2.2f), paint)
    }

    private fun drawFallbackEnsoGlyph(canvas: Canvas, cx: Float, cy: Float, span: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F4F4F6")
            style = Paint.Style.STROKE
            strokeWidth = (span * 0.13f).coerceAtLeast(2.5f)
            strokeCap = Paint.Cap.ROUND
        }
        val r = span * 0.42f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(oval, -150f, 120f, false, p)
        canvas.drawArc(oval, 30f, 120f, false, p)

        // Diagonal slash accent
        val slash = Path().apply {
            val dx = (cos(Math.toRadians(-45.0)) * r * 1.15f).toFloat()
            val dy = (sin(Math.toRadians(-45.0)) * r * 1.15f).toFloat()
            moveTo(cx - dx, cy - dy)
            lineTo(cx + dx, cy + dy)
        }
        p.color = Color.parseColor("#D4D4D8")
        p.strokeWidth = (span * 0.09f).coerceAtLeast(1.8f)
        canvas.drawPath(slash, p)
    }
}
