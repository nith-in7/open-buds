// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import org.openbuds.protocol.UiFormFactor
import kotlin.math.PI
import kotlin.math.sin

/**
 * Offscreen Android [Canvas] renderer producing Nothing OS industrial 3D hardware scenes
 * (TWS case + independent L/R dock states, 3D Magnetic Neckband, Over-Ear headphones) and
 * segmented battery gauges for home screen [android.widget.RemoteViews].
 */
object HardwareBitmapRenderer {

    private data class Palette(
        val shellHighlight: Int,
        val shellLight: Int,
        val shellMid: Int,
        val shellDark: Int,
        val glassTop: Int,
        val glassBottom: Int,
        val cradleDeep: Int,
        val cradleWall: Int,
        val metalBright: Int,
        val metalMid: Int,
        val metalDark: Int,
        val rimSpec: Int,
        val shadow: Int,
        val studioGlow: Int,
        val dotTint: Int,
        val ringTint: Int,
        val onSurface: Int,
    )

    private fun palette(isDark: Boolean): Palette = if (isDark) {
        Palette(
            shellHighlight = 0xFF5A5A60.toInt(),
            shellLight = 0xFF343438.toInt(),
            shellMid = 0xFF1F1F23.toInt(),
            shellDark = 0xFF0E0E11.toInt(),
            glassTop = 0x66404046,
            glassBottom = 0x22101014,
            cradleDeep = 0xFF09090B.toInt(),
            cradleWall = 0xFF28282E.toInt(),
            metalBright = 0xFFCCCCCC.toInt(),
            metalMid = 0xFF888890.toInt(),
            metalDark = 0xFF424248.toInt(),
            rimSpec = 0x99FFFFFF.toInt(),
            shadow = 0xB8000000.toInt(),
            studioGlow = 0x26FFFFFF,
            dotTint = 0x16FFFFFF,
            ringTint = 0x48585862,
            onSurface = 0xFFF4F4F6.toInt(),
        )
    } else {
        Palette(
            shellHighlight = 0xFFFFFFFF.toInt(),
            shellLight = 0xFFF6F6F9.toInt(),
            shellMid = 0xFFE3E3E8.toInt(),
            shellDark = 0xFFC8C8D0.toInt(),
            glassTop = 0x80FFFFFF.toInt(),
            glassBottom = 0x33D4D4DC,
            cradleDeep = 0xFFD4D4DC.toInt(),
            cradleWall = 0xFFECECF2.toInt(),
            metalBright = 0xFFF2F2F5.toInt(),
            metalMid = 0xFFA4A4AE.toInt(),
            metalDark = 0xFF6E6E78.toInt(),
            rimSpec = 0xE6FFFFFF.toInt(),
            shadow = 0x38000000,
            studioGlow = 0x38FFFFFF,
            dotTint = 0x18121218,
            ringTint = 0x489A9AA4,
            onSurface = 0xFF121216.toInt(),
        )
    }

    private const val NOTHING_RED = 0xFFD71921.toInt()
    private const val STATUS_ACTIVE = 0xFF32D74B.toInt()
    private const val STATUS_INACTIVE = 0xFF73737C.toInt()

    fun renderHardwareScene(
        formFactor: UiFormFactor,
        isConnected: Boolean,
        isChargingCase: Boolean,
        leftInCase: Boolean,
        rightInCase: Boolean,
        leftWorn: Boolean?,
        rightWorn: Boolean?,
        isDark: Boolean,
        widthPx: Int,
        heightPx: Int,
        compact: Boolean = false,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(64)
        val h = heightPx.coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val mat = palette(isDark)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val u = minOf(wf / 280f, hf / 164f)
        val cx = wf / 2f

        if (!compact) {
            drawDotBackdropAndRings(canvas, wf, hf, cx, u, mat)
        } else {
            val glowR = minOf(wf, hf) * 0.48f
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx, hf * 0.5f, glowR, mat.studioGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            canvas.drawCircle(cx, hf * 0.5f, glowR, glowPaint)
        }

        val ledColor = when {
            isChargingCase -> NOTHING_RED
            isConnected -> STATUS_ACTIVE
            else -> STATUS_INACTIVE
        }

        when (formFactor) {
            UiFormFactor.NECKBAND -> drawNeckbandScene(
                canvas = canvas,
                cx = cx,
                h = hf,
                u = u * if (compact) 1.15f else 1f,
                isConnected = isConnected,
                ledColor = ledColor,
                isDark = isDark,
                mat = mat,
            )

            UiFormFactor.OVER_EAR -> drawHeadphonesScene(
                canvas = canvas,
                cx = cx,
                h = hf,
                u = u * if (compact) 1.15f else 1f,
                isConnected = isConnected,
                ledColor = ledColor,
                mat = mat,
            )

            else -> drawTwsScene(
                canvas = canvas,
                w = wf,
                h = hf,
                cx = cx,
                u = u * if (compact) 1.15f else 1f,
                isConnected = isConnected,
                leftInCase = leftInCase,
                rightInCase = rightInCase,
                leftWorn = leftWorn == true,
                rightWorn = rightWorn == true,
                ledColor = ledColor,
                isDark = isDark,
                mat = mat,
                compact = compact,
            )
        }

        return bmp
    }

    /**
     * Renders Nothing OS segmented pill gauge bars horizontally (Single/Neckband) or vertically (L/C/R).
     */
    fun renderSegmentedGauge(
        percent: Int?,
        isDark: Boolean,
        isActive: Boolean,
        horizontal: Boolean,
        widthPx: Int,
        heightPx: Int,
        segments: Int = 10,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(16)
        val h = heightPx.coerceAtLeast(12)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val p = percent?.coerceIn(0, 100)
        val filledCount = if (p == null) 0 else ((p / 100f) * segments).toInt().coerceIn(if (p > 0) 1 else 0, segments)
        val fillColor = when {
            p == null || !isActive -> if (isDark) 0xFF3E3E46.toInt() else 0xFFB0B0B8.toInt()
            p <= 20 -> NOTHING_RED
            isDark -> 0xFFF4F4F6.toInt()
            else -> 0xFF141418.toInt()
        }
        val emptyColor = if (isDark) 0xFF23232A.toInt() else 0xFFE2E2EA.toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        if (horizontal) {
            val gap = (w * 0.025f).coerceAtLeast(2f)
            val segW = ((w - gap * (segments - 1)) / segments).coerceAtLeast(2f)
            val r = minOf(segW, h.toFloat()) * 0.45f
            for (i in 0 until segments) {
                val left = i * (segW + gap)
                paint.color = if (i < filledCount) fillColor else emptyColor
                canvas.drawRoundRect(RectF(left, 0f, left + segW, h.toFloat()), r, r, paint)
            }
        } else {
            val gap = (h * 0.045f).coerceAtLeast(2f)
            val segH = ((h - gap * (segments - 1)) / segments).coerceAtLeast(2f)
            val r = minOf(w.toFloat(), segH) * 0.45f
            for (i in 0 until segments) {
                val idxFromBottom = segments - 1 - i
                val top = i * (segH + gap)
                paint.color = if (idxFromBottom < filledCount) fillColor else emptyColor
                canvas.drawRoundRect(RectF(0f, top, w.toFloat(), top + segH), r, r, paint)
            }
        }
        return bmp
    }

    private fun drawDotBackdropAndRings(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        u: Float,
        mat: Palette,
    ) {
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mat.dotTint
            style = Paint.Style.FILL
        }
        val step = (14f * u).coerceAtLeast(10f)
        var x = step * 0.6f
        while (x < w) {
            var y = step * 0.6f
            while (y < h) {
                canvas.drawCircle(x, y, (1.1f * u).coerceAtLeast(1f), dotPaint)
                y += step
            }
            x += step
        }

        val spotR = minOf(w * 0.44f, h * 0.48f)
        val spotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, h * 0.48f, spotR, mat.studioGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(cx, h * 0.48f, spotR, spotPaint)

        val ringCy = h * 0.52f
        val rOuter = 64f * u
        val rInner = 47f * u
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (1.2f * u).coerceAtLeast(1f)
            color = mat.ringTint
            pathEffect = DashPathEffect(floatArrayOf(5f * u, 9f * u), 0f)
        }
        canvas.drawCircle(cx, ringCy, rOuter, ringPaint)
        ringPaint.pathEffect = DashPathEffect(floatArrayOf(9f * u, 7f * u), 0f)
        canvas.drawCircle(cx, ringCy, rInner, ringPaint)
    }

    private fun drawTwsScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        u: Float,
        isConnected: Boolean,
        leftInCase: Boolean,
        rightInCase: Boolean,
        leftWorn: Boolean,
        rightWorn: Boolean,
        ledColor: Int,
        isDark: Boolean,
        mat: Palette,
        compact: Boolean,
    ) {
        val caseScale = (if (!isConnected) 1.02f else 0.90f) * u
        val caseW = 96f * caseScale
        val bodyH = 44f * caseScale
        val lidH = 22f * caseScale
        val caseCy = h * 0.56f + if (isConnected) 5f * u else 0f
        val caseTop = caseCy - 4f * caseScale
        val caseBottom = caseTop + bodyH
        val left = cx - caseW / 2f
        val right = cx + caseW / 2f
        val cornerR = 14f * caseScale

        // Studio floor shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, caseBottom + 10f * u, caseW * 0.65f, mat.shadow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawOval(RectF(cx - caseW * 0.62f, caseBottom + 2f * u, cx + caseW * 0.62f, caseBottom + 18f * u), shadowPaint)

        if (!isConnected) {
            // Closed pebble charging case
            val fullTop = caseBottom - (bodyH + lidH)
            val fullRect = RectF(left, fullTop, right, caseBottom)
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(cx, fullTop, cx, caseBottom, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
            }
            canvas.drawRoundRect(fullRect, cornerR, cornerR, bodyPaint)

            // Frosted upper lid glass reflection
            val lidRect = RectF(left + 2f * caseScale, fullTop + 2f * caseScale, right - 2f * caseScale, fullTop + lidH + 4f * caseScale)
            val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(cx, lidRect.top, cx, lidRect.bottom, mat.glassTop, mat.glassBottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRoundRect(lidRect, cornerR * 0.85f, cornerR * 0.85f, glassPaint)

            // Horizontal lid seam & specular border
            val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mat.cradleDeep
                strokeWidth = 1.4f * caseScale
            }
            canvas.drawLine(left + 3f * caseScale, fullTop + lidH + 2f * caseScale, right - 3f * caseScale, fullTop + lidH + 2f * caseScale, seamPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.1f * caseScale
                color = mat.rimSpec
            }
            canvas.drawRoundRect(fullRect, cornerR, cornerR, borderPaint)

            // Center pairing dimple + status LED
            drawCaseLed(canvas, cx, fullTop + lidH + 12f * caseScale, caseScale, ledColor)
            return
        }

        // Open clamshell lid tilted back behind cradle
        val openLidTop = caseTop - lidH * 1.42f
        val openLidRect = RectF(left + 4f * caseScale, openLidTop, right - 4f * caseScale, caseTop + 4f * caseScale)
        val lidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(cx, openLidTop, cx, caseTop, mat.glassTop, mat.shellMid, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(openLidRect, cornerR * 0.9f, cornerR * 0.9f, lidPaint)
        val lidStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * caseScale
            color = mat.rimSpec
        }
        canvas.drawRoundRect(openLidRect, cornerR * 0.9f, cornerR * 0.9f, lidStroke)

        // Metallic hinge bar
        val hingePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(cx - 18f * caseScale, caseTop, cx + 18f * caseScale, caseTop, mat.metalDark, mat.metalBright, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(cx - 18f * caseScale, caseTop - 2.4f * caseScale, cx + 18f * caseScale, caseTop + 2.4f * caseScale), 2f * caseScale, 2f * caseScale, hingePaint)

        // Interior dark cradle deck + L / R wells
        val cradleRect = RectF(left + 4f * caseScale, caseTop, right - 4f * caseScale, caseTop + 24f * caseScale)
        val cradlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mat.cradleDeep }
        canvas.drawRoundRect(cradleRect, cornerR * 0.78f, cornerR * 0.78f, cradlePaint)

        // Docked earbuds seated inside cradle BEFORE front translucent shell renders
        if (leftInCase) {
            draw3dEarbud(
                canvas = canvas,
                centerX = cx - 19f * caseScale,
                centerY = caseTop + 5f * caseScale,
                u = 0.80f * caseScale,
                isLeft = true,
                tiltDeg = -6f,
                isWorn = false,
                isDark = isDark,
                mat = mat,
            )
        }
        if (rightInCase) {
            draw3dEarbud(
                canvas = canvas,
                centerX = cx + 19f * caseScale,
                centerY = caseTop + 5f * caseScale,
                u = 0.80f * caseScale,
                isLeft = false,
                tiltDeg = 6f,
                isWorn = false,
                isDark = isDark,
                mat = mat,
            )
        }

        // Front pebble case shell + glass highlight rim
        val bodyRect = RectF(left, caseTop + 8f * caseScale, right, caseBottom)
        val frontPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(cx, bodyRect.top, cx, bodyRect.bottom, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(bodyRect, cornerR, cornerR, frontPaint)
        canvas.drawRoundRect(bodyRect, cornerR, cornerR, lidStroke)
        drawCaseLed(canvas, cx, bodyRect.top + 10f * caseScale, caseScale, ledColor)

        // Undocked floating earbuds outside to left / right
        val spreadX = if (compact) (w * 0.34f).coerceIn(58f * u, 82f * u) else (w * 0.33f).coerceIn(74f * u, 102f * u)
        val budY = h * 0.44f
        if (!leftInCase) {
            draw3dEarbud(
                canvas = canvas,
                centerX = cx - spreadX,
                centerY = budY,
                u = 1.04f * u,
                isLeft = true,
                tiltDeg = -11f,
                isWorn = leftWorn,
                isDark = isDark,
                mat = mat,
            )
        }
        if (!rightInCase) {
            draw3dEarbud(
                canvas = canvas,
                centerX = cx + spreadX,
                centerY = budY,
                u = 1.04f * u,
                isLeft = false,
                tiltDeg = 11f,
                isWorn = rightWorn,
                isDark = isDark,
                mat = mat,
            )
        }
    }

    private fun drawCaseLed(canvas: Canvas, x: Float, y: Float, scale: Float, ledColor: Int) {
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, 6f * scale, (ledColor and 0x00FFFFFF) or 0x66000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(x, y, 6f * scale, glow)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ledColor }
        canvas.drawCircle(x, y, 2.0f * scale, dot)
    }

    private fun draw3dEarbud(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        u: Float,
        isLeft: Boolean,
        tiltDeg: Float,
        isWorn: Boolean,
        isDark: Boolean,
        mat: Palette,
    ) {
        val dir = if (isLeft) -1f else 1f
        canvas.save()
        canvas.rotate(tiltDeg, centerX, centerY)

        if (isWorn) {
            val wornRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.4f * u
                color = (STATUS_ACTIVE and 0x00FFFFFF) or 0x77000000
            }
            canvas.drawCircle(centerX, centerY - 3f * u, 19f * u, wornRing)
        }

        // Translucent stem with internal PCB & metallic base cap
        val stemW = 6.2f * u
        val stemH = 22f * u
        val stemLeft = centerX - stemW / 2f
        val stemTop = centerY - 2f * u
        val stemRect = RectF(stemLeft, stemTop, stemLeft + stemW, stemTop + stemH)
        val stemFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xD818181D.toInt() else 0xD8F2F2F6.toInt()
        }
        canvas.drawRoundRect(stemRect, stemW * 0.48f, stemW * 0.48f, stemFill)
        val stemEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f * u
            color = mat.rimSpec
        }
        canvas.drawRoundRect(stemRect, stemW * 0.48f, stemW * 0.48f, stemEdge)

        // Internal circuit strip + L/R indicator dot
        val circuitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mat.metalDark }
        canvas.drawRoundRect(RectF(stemLeft + 1.5f * u, stemTop + 5f * u, stemLeft + stemW - 1.5f * u, stemTop + stemH - 4f * u), u, u, circuitPaint)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLeft) mat.onSurface else NOTHING_RED
        }
        canvas.drawCircle(stemLeft + stemW * 0.5f, stemTop + 7f * u, 1.8f * u, dotPaint)

        // Angled silicone eartip
        val headCx = centerX - dir * 2.2f * u
        val headCy = centerY - 7.5f * u
        val tipCx = headCx - dir * 10.5f * u
        val tipCy = headCy - 0.5f * u
        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(tipCx + dir * 1.5f * u, tipCy - 2f * u, 8.5f * u, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.rotate(dir * -14f, tipCx, tipCy)
        canvas.drawOval(RectF(tipCx - 5.2f * u, tipCy - 7.2f * u, tipCx + 5.2f * u, tipCy + 7.2f * u), tipPaint)
        canvas.restore()

        // Ergonomic sculpted acoustic head
        val headRect = RectF(headCx - 11.2f * u, headCy - 10.4f * u, headCx + 11.2f * u, headCy + 10.4f * u)
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(headCx - 3f * u, headCy - 4f * u, 16f * u, mat.shellHighlight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawOval(headRect, headPaint)
        canvas.drawOval(headRect, stemEdge)

        // Dark acoustic mesh vent
        val ventPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isDark) 0xFF060608.toInt() else 0xFF34343B.toInt() }
        val ventCx = headCx + dir * 2.8f * u
        canvas.drawOval(RectF(ventCx - 2.4f * u, headCy - 4.2f * u, ventCx + 2.4f * u, headCy + 2.2f * u), ventPaint)

        canvas.restore()
    }

    private fun drawNeckbandScene(
        canvas: Canvas,
        cx: Float,
        h: Float,
        u: Float,
        isConnected: Boolean,
        ledColor: Int,
        isDark: Boolean,
        mat: Palette,
    ) {
        val unsnapT = if (isConnected) 1f else 0f
        val tipHalfW = (50f + 3f * unsnapT) * u
        val collarTipY = h * 0.56f
        val crownY = h * 0.14f
        val shoulderW = (62f + 3f * unsnapT) * u

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, h * 0.87f, 54f * u, mat.shadow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawOval(RectF(cx - 54f * u, h * 0.80f, cx + 54f * u, h * 0.94f), shadowPaint)

        val collarPath = Path().apply {
            moveTo(cx - tipHalfW, collarTipY)
            cubicTo(cx - shoulderW, h * 0.34f, cx - 34f * u, crownY, cx, crownY)
            cubicTo(cx + 34f * u, crownY, cx + shoulderW, h * 0.34f, cx + tipHalfW, collarTipY)
        }
        val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9.4f * u
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            shader = LinearGradient(cx, crownY, cx, collarTipY, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(collarPath, collarPaint)

        val spinePath = Path().apply {
            moveTo(cx - 18f * u, crownY + 2f * u)
            cubicTo(cx - 7f * u, crownY, cx + 7f * u, crownY, cx + 18f * u, crownY + 2f * u)
        }
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9.8f * u
            shader = LinearGradient(cx - 18f * u, crownY, cx + 18f * u, crownY, mat.metalDark, mat.metalBright, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(spinePath, spinePaint)

        val leftPodEndX = cx - tipHalfW + 11.5f * u
        val rightPodEndX = cx + tipHalfW - 11.5f * u
        val podEndY = collarTipY + 17.5f * u

        val podPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7.4f * u
            strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(cx, collarTipY, cx, podEndY, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawLine(cx - tipHalfW, collarTipY, leftPodEndX, podEndY, podPaint)
        canvas.drawLine(cx + tipHalfW, collarTipY, rightPodEndX, podEndY, podPaint)

        // Right control pod accents (CMF dial/dot + LED)
        val btnX = cx + tipHalfW - 11.5f * u * 0.56f
        val btnY = collarTipY + 17.5f * u * 0.56f
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NOTHING_RED }
        canvas.drawCircle(btnX, btnY, 1.6f * u, accentPaint)
        drawCaseLed(canvas, cx + tipHalfW - 11.5f * u * 0.80f, collarTipY + 17.5f * u * 0.80f, u * 0.85f, ledColor)

        val claspCy = h * 0.72f
        val budXOff = (7.8f + (28.5f - 7.8f) * unsnapT) * u
        val leftBudX = cx - budXOff
        val rightBudX = cx + budXOff
        val budY = claspCy - 3.5f * u * unsnapT
        val budTilt = 16f - 11f * unsnapT

        // Flex wires
        val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.0f * u
            strokeCap = Paint.Cap.ROUND
            color = mat.shellDark
        }
        val wireL = Path().apply {
            moveTo(leftPodEndX, podEndY)
            cubicTo(leftPodEndX - 10f * u, podEndY + 18f * u, leftBudX - 14f * u, budY + 14f * u, leftBudX - 4f * u, budY + 5f * u)
        }
        val wireR = Path().apply {
            moveTo(rightPodEndX, podEndY)
            cubicTo(rightPodEndX + 10f * u, podEndY + 18f * u, rightBudX + 14f * u, budY + 14f * u, rightBudX + 4f * u, budY + 5f * u)
        }
        canvas.drawPath(wireL, wirePaint)
        canvas.drawPath(wireR, wirePaint)

        drawMagneticNeckbandBud(canvas, leftBudX, budY, u, isLeft = true, tiltDeg = budTilt, isDark = isDark, mat = mat)
        drawMagneticNeckbandBud(canvas, rightBudX, budY, u, isLeft = false, tiltDeg = -budTilt, isDark = isDark, mat = mat)
    }

    private fun drawMagneticNeckbandBud(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        u: Float,
        isLeft: Boolean,
        tiltDeg: Float,
        isDark: Boolean,
        mat: Palette,
    ) {
        val inward = if (isLeft) 1f else -1f
        val outward = -inward
        canvas.save()
        canvas.rotate(tiltDeg, centerX, centerY)

        val tipCx = centerX + outward * 10.5f * u
        val tipCy = centerY - 3.5f * u
        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(tipCx, tipCy, 7.5f * u, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.rotate(outward * 24f, tipCx, tipCy)
        canvas.drawOval(RectF(tipCx - 4.4f * u, tipCy - 6.0f * u, tipCx + 4.4f * u, tipCy + 6.0f * u), tipPaint)
        canvas.restore()

        val housingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(centerX - 2f * u, centerY - 3f * u, 11f * u, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawOval(RectF(centerX - 8.2f * u, centerY - 7.8f * u, centerX + 8.2f * u, centerY + 7.8f * u), housingPaint)

        val claspCx = centerX + inward * 4.4f * u
        val claspPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(claspCx, centerY - 6.8f * u, claspCx, centerY + 6.8f * u, mat.metalBright, mat.metalDark, Shader.TileMode.CLAMP)
        }
        canvas.drawOval(RectF(claspCx - 3.3f * u, centerY - 6.6f * u, claspCx + 3.3f * u, centerY + 6.6f * u), claspPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLeft) (if (isDark) 0xFFF4F4F6.toInt() else 0xFF141418.toInt()) else NOTHING_RED
        }
        canvas.drawCircle(centerX - inward * 1.2f * u, centerY - 3.6f * u, 1.45f * u, dotPaint)

        canvas.restore()
    }

    private fun drawHeadphonesScene(
        canvas: Canvas,
        cx: Float,
        h: Float,
        u: Float,
        isConnected: Boolean,
        ledColor: Int,
        mat: Palette,
    ) {
        val cy = h * 0.52f
        val bandPath = Path().apply {
            moveTo(cx - 38f * u, cy + 4f * u)
            cubicTo(cx - 38f * u, cy - 42f * u, cx + 38f * u, cy - 42f * u, cx + 38f * u, cy + 4f * u)
        }
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f * u
            strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(cx, cy - 42f * u, cx, cy, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(bandPath, bandPaint)

        val cupPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx - 38f * u, cy + 8f * u, 24f * u, mat.shellLight, mat.shellDark, Shader.TileMode.CLAMP)
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * u
            color = mat.rimSpec
        }
        val leftCup = RectF(cx - 48f * u, cy - 4f * u, cx - 28f * u, cy + 28f * u)
        val rightCup = RectF(cx + 28f * u, cy - 4f * u, cx + 48f * u, cy + 28f * u)
        canvas.drawRoundRect(leftCup, 10f * u, 10f * u, cupPaint)
        canvas.drawRoundRect(leftCup, 10f * u, 10f * u, strokePaint)
        canvas.drawRoundRect(rightCup, 10f * u, 10f * u, cupPaint)
        canvas.drawRoundRect(rightCup, 10f * u, 10f * u, strokePaint)

        if (isConnected) {
            drawCaseLed(canvas, cx + 38f * u, cy + 16f * u, u * 0.95f, ledColor)
        }
    }
}
