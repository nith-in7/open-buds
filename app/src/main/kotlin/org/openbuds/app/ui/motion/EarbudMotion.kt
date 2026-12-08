// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.UiFormFactor
import kotlin.math.PI
import kotlin.math.sin

fun parseAccentHex(raw: String?, fallback: Color): Color {
    if (raw.isNullOrBlank()) return fallback
    val hex = raw.trim().removePrefix("#")
    val parsed = hex.toLongOrNull(16) ?: return fallback
    return when (hex.length) {
        6 -> Color((0xFF000000L or parsed).toInt())
        8 -> Color(parsed.toInt())
        else -> fallback
    }
}

/**
 * Animated radar ring for ConnectScreen header when scanning or opening RFCOMM/GATT.
 */
@Composable
fun ScanningRadarIndicator(
    connected: Boolean,
    modifier: Modifier = Modifier,
    connecting: Boolean = false,
) {
    val pal = LocalPalette.current
    val active = connected || connecting
    val pulse = if (active) {
        val transition = rememberInfiniteTransition(label = "radar")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "radar_pulse",
        )
        anim
    } else {
        0f
    }

    Box(modifier = modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(28.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseColor = when {
                connected -> Color(0xFF28CD41)
                connecting -> pal.accent
                else -> pal.dotInactive
            }
            if (active) {
                drawCircle(
                    color = baseColor.copy(alpha = (1f - pulse) * 0.45f),
                    radius = (size.minDimension / 2f) * (0.35f + 0.65f * pulse),
                    center = center,
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
            drawCircle(
                color = baseColor,
                radius = 4.5.dp.toPx(),
                center = center,
            )
        }
    }
}

/**
 * Adaptive form-factor hero visual with spring battery arcs, charging shimmer,
 * in-ear wear halo rings, and spatial sound orbit waves.
 */
@Composable
fun FormFactorHeroScene(
    state: EarbudState,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    val brandAccent = parseAccentHex(state.accentHex, pal.accent)

    val singleFrac by animateFloatAsState(
        targetValue = (state.battery.single.percent ?: state.battery.left.percent ?: 0) / 100f,
        animationSpec = spring(stiffness = 220f, dampingRatio = 0.78f),
        label = "single_batt_arc",
    )
    val leftFrac by animateFloatAsState(
        targetValue = (state.battery.left.percent ?: state.battery.single.percent ?: 0) / 100f,
        animationSpec = spring(stiffness = 220f, dampingRatio = 0.78f),
        label = "left_batt_arc",
    )
    val rightFrac by animateFloatAsState(
        targetValue = (state.battery.right.percent ?: state.battery.single.percent ?: 0) / 100f,
        animationSpec = spring(stiffness = 220f, dampingRatio = 0.78f),
        label = "right_batt_arc",
    )
    val caseFrac by animateFloatAsState(
        targetValue = (state.battery.case.percent ?: 0) / 100f,
        animationSpec = spring(stiffness = 220f, dampingRatio = 0.78f),
        label = "case_batt_arc",
    )

    val orbitPhase = if (state.spatialAudio) {
        val inf = rememberInfiniteTransition(label = "hero_orbit")
        val anim by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
            label = "orbit_phase",
        )
        anim
    } else {
        0f
    }
    val hasBreathGlow = state.leftWorn == true || state.rightWorn == true || state.battery.case.charging
    val breath = if (hasBreathGlow) {
        val inf = rememberInfiniteTransition(label = "hero_breath")
        val anim by inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breath",
        )
        anim
    } else {
        1f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(pal.surface)
            .border(1.dp, pal.hairline, RoundedCornerShape(18.dp)),
    ) {
        val w = size.width
        val h = size.height
        val cy = h * 0.52f

        // Subtle dotted Nothing matrix backdrop
        val cols = 16
        val rows = 6
        for (c in 1 until cols) {
            for (r in 1 until rows) {
                drawCircle(
                    color = pal.dotInactive.copy(alpha = 0.32f),
                    radius = 1.dp.toPx(),
                    center = Offset((w / cols) * c, (h / rows) * r),
                )
            }
        }

        // Spatial audio orbit rings
        if (state.spatialAudio) {
            for (ring in 0..1) {
                val p = ((orbitPhase + ring * 0.5f) % 1f)
                drawCircle(
                    color = brandAccent.copy(alpha = (1f - p) * 0.25f),
                    radius = (h * 0.22f) + p * (w * 0.24f),
                    center = Offset(w / 2f, cy),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        val healthyColor = Color(0xFF28CD41)
        val lowColor = pal.accent
        val singlePct = state.battery.single.percent ?: state.battery.left.percent ?: 0
        val leftPct = state.battery.left.percent ?: state.battery.single.percent ?: 0
        val rightPct = state.battery.right.percent ?: state.battery.single.percent ?: 0
        val casePct = state.battery.case.percent ?: 0

        when (state.formFactor) {
            UiFormFactor.NECKBAND, UiFormFactor.OVER_EAR -> {
                val cx = w / 2f
                val r = h * 0.32f
                // Outer battery ring
                drawArc(
                    color = pal.dotInactive,
                    startAngle = 140f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    color = if (singlePct in 1..20) lowColor else healthyColor,
                    startAngle = 140f,
                    sweepAngle = 260f * singleFrac,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                )
                // Ear-cup or neckband nodes
                val cupOffset = r * 0.65f
                drawCircle(pal.textPrimary, 7.dp.toPx(), Offset(cx - cupOffset, cy + 8.dp.toPx()))
                drawCircle(pal.textPrimary, 7.dp.toPx(), Offset(cx + cupOffset, cy + 8.dp.toPx()))
            }

            else -> {
                val isCompact = state.formFactor == UiFormFactor.TWS_COMPACT
                val isOpenEar = state.formFactor == UiFormFactor.OPEN_EAR
                val leftX = w * 0.24f
                val caseX = w * 0.5f
                val rightX = w * 0.76f
                val budR = h * 0.23f
                val leftRingColor = if (leftPct in 1..20) lowColor else if (state.leftWorn == true) healthyColor else pal.textPrimary
                val rightRingColor = if (rightPct in 1..20) lowColor else if (state.rightWorn == true) healthyColor else pal.textPrimary
                val caseColor = when {
                    casePct in 1..20 -> lowColor
                    state.battery.case.charging -> healthyColor
                    caseFrac > 0f -> pal.textPrimary
                    else -> pal.hairline
                }

                // Left Bud + In-Ear glow + battery ring
                if (state.leftWorn == true) {
                    drawCircle(
                        color = healthyColor.copy(alpha = 0.22f * breath),
                        radius = budR + 10.dp.toPx(),
                        center = Offset(leftX, cy),
                    )
                }
                drawBudGlyph(
                    center = Offset(leftX, cy),
                    radius = budR,
                    isCompact = isCompact,
                    isOpenEar = isOpenEar,
                    batteryFraction = leftFrac,
                    fill = pal.textPrimary,
                    track = pal.dotInactive,
                    accent = leftRingColor,
                    stemRight = false,
                )

                // Center Charging Case
                val cw = 52.dp.toPx()
                val ch = 40.dp.toPx()
                if (state.battery.case.charging) {
                    drawRoundRect(
                        color = healthyColor.copy(alpha = 0.22f * breath),
                        topLeft = Offset(caseX - cw / 2f - 5.dp.toPx(), cy - ch / 2f - 5.dp.toPx()),
                        size = Size(cw + 10.dp.toPx(), ch + 10.dp.toPx()),
                        cornerRadius = CornerRadius(14.dp.toPx()),
                    )
                }
                drawRoundRect(
                    color = pal.surfaceElevated,
                    topLeft = Offset(caseX - cw / 2f, cy - ch / 2f),
                    size = Size(cw, ch),
                    cornerRadius = CornerRadius(11.dp.toPx()),
                )
                drawRoundRect(
                    color = caseColor,
                    topLeft = Offset(caseX - cw / 2f, cy - ch / 2f),
                    size = Size(cw, ch),
                    cornerRadius = CornerRadius(11.dp.toPx()),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                // Case charge bar
                drawLine(
                    color = pal.dotInactive,
                    start = Offset(caseX - 14.dp.toPx(), cy + 6.dp.toPx()),
                    end = Offset(caseX + 14.dp.toPx(), cy + 6.dp.toPx()),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                if (caseFrac > 0f) {
                    drawLine(
                        color = caseColor,
                        start = Offset(caseX - 14.dp.toPx(), cy + 6.dp.toPx()),
                        end = Offset(caseX - 14.dp.toPx() + 28.dp.toPx() * caseFrac, cy + 6.dp.toPx()),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Right Bud + In-Ear glow + battery ring
                if (state.rightWorn == true) {
                    drawCircle(
                        color = healthyColor.copy(alpha = 0.22f * breath),
                        radius = budR + 10.dp.toPx(),
                        center = Offset(rightX, cy),
                    )
                }
                drawBudGlyph(
                    center = Offset(rightX, cy),
                    radius = budR,
                    isCompact = isCompact,
                    isOpenEar = isOpenEar,
                    batteryFraction = rightFrac,
                    fill = pal.textPrimary,
                    track = pal.dotInactive,
                    accent = rightRingColor,
                    stemRight = true,
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBudGlyph(
    center: Offset,
    radius: Float,
    isCompact: Boolean,
    isOpenEar: Boolean,
    batteryFraction: Float,
    fill: Color,
    track: Color,
    accent: Color,
    stemRight: Boolean,
) {
    // Battery progress arc around bud
    drawArc(
        color = track,
        startAngle = -90f,
        sweepAngle = 360f,
        useCenter = false,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2f, radius * 2f),
        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
    )
    if (batteryFraction > 0f) {
        drawArc(
            color = accent,
            startAngle = -90f,
            sweepAngle = 360f * batteryFraction,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    if (isOpenEar) {
        // Distinct open-ear clip / ear-hook arc + acoustic capsule
        val hookR = 11.dp.toPx()
        val startAngle = if (stemRight) -140f else -220f
        val sweepAngle = if (stemRight) 200f else -200f
        drawArc(
            color = fill,
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset(center.x - hookR, center.y - hookR),
            size = Size(hookR * 2f, hookR * 2f),
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round),
        )
        val podOffsetX = if (stemRight) -4.dp.toPx() else 4.dp.toPx()
        drawCircle(
            color = fill,
            radius = 5.5.dp.toPx(),
            center = Offset(center.x + podOffsetX, center.y + 3.dp.toPx()),
        )
    } else {
        // Stylized bud capsule & optional stem
        val headCenter = Offset(center.x, center.y - if (isCompact) 0f else 5.dp.toPx())
        drawCircle(color = fill, radius = 7.dp.toPx(), center = headCenter)
        if (!isCompact) {
            val stemX = headCenter.x + if (stemRight) 2.5.dp.toPx() else -2.5.dp.toPx()
            drawLine(
                color = fill,
                start = Offset(stemX, headCenter.y),
                end = Offset(stemX, headCenter.y + 15.dp.toPx()),
                strokeWidth = 3.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Acoustic waveform animation illustrating ANC suppression vs open Transparency waves.
 */
@Composable
fun AncAtmosphereWave(
    noiseMode: NoiseMode,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    val phase = if (noiseMode != NoiseMode.OFF) {
        val inf = rememberInfiniteTransition(label = "anc_wave")
        val anim by inf.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
            label = "anc_phase",
        )
        anim
    } else {
        0f
    }
    val ampTarget = when (noiseMode) {
        NoiseMode.OFF -> 0.08f
        NoiseMode.ANC -> 0.28f
        NoiseMode.TRANSPARENCY -> 0.85f
    }
    val amp by animateFloatAsState(
        targetValue = ampTarget,
        animationSpec = spring(stiffness = 260f, dampingRatio = 0.8f),
        label = "anc_amp",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp),
    ) {
        val midY = size.height / 2f
        val maxAmp = (size.height * 0.38f) * amp
        val path = Path()
        val steps = 40
        for (i in 0..steps) {
            val x = (size.width / steps) * i
            val t = i.toFloat() / steps
            val env = sin(t * PI).toFloat()
            val y = midY + sin(t * 4f * PI.toFloat() + phase) * maxAmp * env
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = if (noiseMode == NoiseMode.OFF) pal.dotInactive else pal.accent,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private val NothingEnterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Staggered slide-up + fade entrance matching the Nothing OS hardware instrumentation cadence.
 */
@Composable
fun NothingStaggeredEntrance(
    index: Int,
    modifier: Modifier = Modifier,
    baseDelayMs: Long = 45L,
    content: @Composable () -> Unit,
) {
    val inspection = LocalInspectionMode.current
    val progress = remember(index) { Animatable(if (inspection) 1f else 0f) }
    LaunchedEffect(index) {
        if (!inspection) {
            delay(index.coerceIn(0, 8) * baseDelayMs)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = NothingEnterEasing),
            )
        }
    }
    val offsetPx = with(LocalDensity.current) { 14.dp.toPx() }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            translationY = (1f - p) * offsetPx
            val scale = 0.97f + 0.03f * p
            scaleX = scale
            scaleY = scale
        },
    ) {
        content()
    }
}

/**
 * Five-bar dot-matrix handshake LED beat shown while establishing an RFCOMM/GATT session.
 */
@Composable
fun HandshakeBeatBars(
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
) {
    val inspection = LocalInspectionMode.current
    val phase = if (inspection) {
        0.5f
    } else {
        val inf = rememberInfiniteTransition(label = "handshakeBeat")
        val anim by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "beatPhase",
        )
        anim
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until 5) {
            val wave = (sin((phase * 2.0 * PI) - i * 0.85) + 1.0).toFloat() * 0.5f
            val h = 6.dp + (8.dp * wave)
            val dotColor = if (wave > 0.45f) activeColor else inactiveColor.copy(alpha = 0.55f)
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(CircleShape)
                    .background(dotColor, CircleShape),
            )
        }
    }
}
