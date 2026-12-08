// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.motion

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openbuds.app.ui.components.DotMatrixBackdrop
import org.openbuds.app.ui.components.NothingSurfaceTokens
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.MonoFont
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.UiFormFactor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val SpinEasing = CubicBezierEasing(0.22f, 0.86f, 0.20f, 1.0f)
private val LidOpenEasing = CubicBezierEasing(0.16f, 0.90f, 0.22f, 1.0f)
private val SlowLiftEasing = CubicBezierEasing(0.32f, 0.0f, 0.22f, 1.0f)
private val SlowGlideEasing = CubicBezierEasing(0.24f, 0.08f, 0.20f, 1.0f)

private data class CaseMaterialPalette(
    val shellHighlight: Color,
    val shellLight: Color,
    val shellMid: Color,
    val shellDark: Color,
    val shellDeep: Color,
    val glassTintTop: Color,
    val glassTintBottom: Color,
    val deckLight: Color,
    val deckMid: Color,
    val deckDark: Color,
    val rimLight: Color,
    val rimSubtle: Color,
    val seamDark: Color,
    val cavityDeep: Color,
    val cavityMid: Color,
    val cavityWall: Color,
    val wellVoid: Color,
    val metalBright: Color,
    val metalMid: Color,
    val metalDark: Color,
    val pinBright: Color,
    val pinDark: Color,
    val shadowColor: Color,
    val studioGlow: Color,
)

/**
 * Pure achromatic Nothing OS industrial material palette (zero blue/purple tint):
 * smoked translucent acrylic lid, matte obsidian/alabaster shell, stark contrasting inner
 * charging deck, brushed titanium hardware, and Nothing Signal Red accents.
 */
private fun casePaletteFor(isDark: Boolean): CaseMaterialPalette = if (isDark) {
    CaseMaterialPalette(
        shellHighlight = Color(0xFF444444),
        shellLight = Color(0xFF282828),
        shellMid = Color(0xFF191919),
        shellDark = Color(0xFF111111),
        shellDeep = Color(0xFF080808),
        glassTintTop = Color(0x52FFFFFF),
        glassTintBottom = Color(0x1CFFFFFF),
        deckLight = Color(0xFFE6E6E6),
        deckMid = Color(0xFFC8C8C8),
        deckDark = Color(0xFF9E9E9E),
        rimLight = Color(0xD8FFFFFF),
        rimSubtle = Color(0x38FFFFFF),
        seamDark = Color(0xFF040404),
        cavityDeep = Color(0xFF0C0C0C),
        cavityMid = Color(0xFF161616),
        cavityWall = Color(0xFF232323),
        wellVoid = Color(0xFF050505),
        metalBright = Color(0xFFD6D6D6),
        metalMid = Color(0xFF848484),
        metalDark = Color(0xFF383838),
        pinBright = Color(0xFFE8E8E8),
        pinDark = Color(0xFF8C8C8C),
        shadowColor = Color(0xD0000000),
        studioGlow = Color(0x14FFFFFF),
    )
} else {
    CaseMaterialPalette(
        shellHighlight = Color(0xFFFFFFFF),
        shellLight = Color(0xFFF5F5F5),
        shellMid = Color(0xFFE5E5E5),
        shellDark = Color(0xFFD0D0D0),
        shellDeep = Color(0xFFB4B4B4),
        glassTintTop = Color(0x78FFFFFF),
        glassTintBottom = Color(0x28000000),
        deckLight = Color(0xFF2A2A2A),
        deckMid = Color(0xFF1C1C1C),
        deckDark = Color(0xFF101010),
        rimLight = Color(0xF5FFFFFF),
        rimSubtle = Color(0x48000000),
        seamDark = Color(0xFF8A8A8A),
        cavityDeep = Color(0xFFC8C8C8),
        cavityMid = Color(0xFFDADADA),
        cavityWall = Color(0xFFEAEAEA),
        wellVoid = Color(0xFF0E0E0E),
        metalBright = Color(0xFFF2F2F2),
        metalMid = Color(0xFFB8B8B8),
        metalDark = Color(0xFF7A7A7A),
        pinBright = Color(0xFFE4E4E4),
        pinDark = Color(0xFF8A8A8A),
        shadowColor = Color(0x38000000),
        studioGlow = Color(0x38FFFFFF),
    )
}

/**
 * Studio-lit 3D charging case & earbuds reveal choreography:
 * 1. Smooth 180° Y-axis 3D rotation from the backside (brushed metallic hinge, pairing button,
 *    USB-C port, extruded 3D side wall) to the frontside (clasp groove, diffused status LED).
 * 2. 3D perspective clamshell lid opening around the rear hinge, exposing the recessed charging
 *    cradle and twin gold pogo pins.
 * 3. Sculpted 3D earbuds rising vertically out from inside the charging wells (true z-order
 *    behind the front case shell) and gliding along smooth arcs to their Left & Right positions.
 */
@Composable
fun NothingCaseOpenStage(
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    height: Dp = 168.dp,
    replayKey: Any = Unit,
    isConnected: Boolean = true,
    isChargingCase: Boolean = false,
    leftInCase: Boolean = false,
    rightInCase: Boolean = false,
    leftWorn: Boolean? = null,
    rightWorn: Boolean? = null,
    showTelemetryRings: Boolean = true,
    previewProgress: Float = 1f,
    keepClosed: Boolean = false,
    startSettled: Boolean = false,
    telemetryRingAlphaBoost: Float = 0f,
    reverse: Boolean = false,
    onReverseFinished: (() -> Unit)? = null,
) {
    val inspection = LocalInspectionMode.current
    val isDark = LocalPalette.current.dark
    val settledOnEntry = !inspection && !reverse && !keepClosed && startSettled

    val previewClamped = previewProgress.coerceIn(0f, 1f)
    val previewEmerge = ((previewClamped - 0.58f) / 0.20f).coerceIn(0f, 1f)
    val previewSpread = ((previewClamped - 0.72f) / 0.28f).coerceIn(0f, 1f)

    val spinProgress = remember {
        Animatable(
            when {
                inspection -> if (keepClosed) 1f else (previewClamped / 0.42f).coerceIn(0f, 1f)
                settledOnEntry || keepClosed || reverse -> 1f
                else -> 0f
            },
        )
    }
    val lidProgress = remember {
        Animatable(
            when {
                inspection -> if (keepClosed) 0f else ((previewClamped - 0.38f) / 0.27f).coerceIn(0f, 1f)
                keepClosed -> 0f
                settledOnEntry || reverse -> 1f
                else -> 0f
            },
        )
    }
    val leftEmerge = remember {
        Animatable(
            when {
                keepClosed -> 0f
                inspection -> if (leftInCase) 0f else previewEmerge
                settledOnEntry || reverse -> if (leftInCase) 0f else 1f
                else -> 0f
            },
        )
    }
    val leftSpread = remember {
        Animatable(
            when {
                keepClosed -> 0f
                inspection -> if (leftInCase) 0f else previewSpread
                settledOnEntry || reverse -> if (leftInCase) 0f else 1f
                else -> 0f
            },
        )
    }
    val rightEmerge = remember {
        Animatable(
            when {
                keepClosed -> 0f
                inspection -> if (rightInCase) 0f else previewEmerge
                settledOnEntry || reverse -> if (rightInCase) 0f else 1f
                else -> 0f
            },
        )
    }
    val rightSpread = remember {
        Animatable(
            when {
                keepClosed -> 0f
                inspection -> if (rightInCase) 0f else previewSpread
                settledOnEntry || reverse -> if (rightInCase) 0f else 1f
                else -> 0f
            },
        )
    }
    val shockwave = remember { Animatable(0f) }
    var lidReadyForLiveBuds by remember(replayKey, reverse, keepClosed, settledOnEntry) {
        mutableStateOf(settledOnEntry)
    }

    LaunchedEffect(replayKey, reverse, keepClosed, startSettled) {
        if (inspection) return@LaunchedEffect
        if (settledOnEntry) {
            spinProgress.snapTo(1f)
            lidProgress.snapTo(1f)
            leftEmerge.snapTo(if (leftInCase) 0f else 1f)
            leftSpread.snapTo(if (leftInCase) 0f else 1f)
            rightEmerge.snapTo(if (rightInCase) 0f else 1f)
            rightSpread.snapTo(if (rightInCase) 0f else 1f)
            shockwave.snapTo(0f)
            lidReadyForLiveBuds = true
            return@LaunchedEffect
        }
        if (keepClosed) {
            lidReadyForLiveBuds = false
            shockwave.snapTo(0f)
            // If previously open, smoothly retract buds and close the lid; otherwise sit closed facing front.
            coroutineScope {
                if (leftSpread.value > 0.01f) {
                    launch { leftSpread.animateTo(0f, tween(340, easing = SlowGlideEasing)) }
                }
                if (rightSpread.value > 0.01f) {
                    launch { rightSpread.animateTo(0f, tween(340, easing = SlowGlideEasing)) }
                }
            }
            coroutineScope {
                if (leftEmerge.value > 0.01f) {
                    launch { leftEmerge.animateTo(0f, tween(360, easing = SlowLiftEasing)) }
                }
                if (rightEmerge.value > 0.01f) {
                    launch { rightEmerge.animateTo(0f, tween(360, easing = SlowLiftEasing)) }
                }
            }
            if (lidProgress.value > 0.01f) {
                lidProgress.animateTo(0f, tween(360, easing = LidOpenEasing))
            }
            spinProgress.snapTo(1f)
            return@LaunchedEffect
        }
        if (reverse) {
            lidReadyForLiveBuds = false
            // Reverse choreography: whichever buds are out glide back to center ->
            // lower into open case -> lid closes -> case rotates 180° back to backside.
            shockwave.snapTo(0f)
            coroutineScope {
                if (leftSpread.value > 0.01f) {
                    launch {
                        leftSpread.animateTo(0f, tween(durationMillis = 520, easing = SlowGlideEasing))
                    }
                }
                if (rightSpread.value > 0.01f) {
                    launch {
                        rightSpread.animateTo(0f, tween(durationMillis = 520, easing = SlowGlideEasing))
                    }
                }
            }
            coroutineScope {
                if (leftEmerge.value > 0.01f) {
                    launch {
                        leftEmerge.animateTo(0f, tween(durationMillis = 540, easing = SlowLiftEasing))
                    }
                }
                if (rightEmerge.value > 0.01f) {
                    launch {
                        rightEmerge.animateTo(0f, tween(durationMillis = 540, easing = SlowLiftEasing))
                    }
                }
            }
            delay(140L)
            if (lidProgress.value > 0.01f) {
                lidProgress.animateTo(0f, tween(durationMillis = 440, easing = LidOpenEasing))
            }
            if (spinProgress.value > 0.01f) {
                spinProgress.animateTo(0f, tween(durationMillis = 560, easing = SpinEasing))
            }
            delay(80L)
            onReverseFinished?.invoke()
            return@LaunchedEffect
        }

        lidReadyForLiveBuds = false
        spinProgress.snapTo(0f)
        lidProgress.snapTo(0f)
        leftEmerge.snapTo(0f)
        leftSpread.snapTo(0f)
        rightEmerge.snapTo(0f)
        rightSpread.snapTo(0f)
        shockwave.snapTo(0f)

        delay(80L)

        // Act 1: 180° 3D rotation from backside of case -> frontside
        launch {
            spinProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 900, easing = SpinEasing),
            )
        }

        // Act 2: Clamshell lid opens completely, revealing seated earbuds inside the open case
        delay(820L)
        launch {
            shockwave.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            )
        }
        lidProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 580, easing = LidOpenEasing),
        )

        // Hold briefly with the case open so seated buds are clearly visible inside the cradle
        delay(420L)
        // Hand off to per-bud reactive animations (only buds outside the case emerge & glide out)
        lidReadyForLiveBuds = true
    }

    // Independent Left Bud live docking / undocking animation
    LaunchedEffect(leftInCase, lidReadyForLiveBuds, reverse) {
        if (inspection || reverse || !lidReadyForLiveBuds) return@LaunchedEffect
        if (!leftInCase) {
            if (leftEmerge.value < 0.99f) {
                launch {
                    leftEmerge.animateTo(1f, tween(durationMillis = 400, easing = SlowLiftEasing))
                }
                delay(260L)
            }
            leftSpread.animateTo(1f, tween(durationMillis = 420, easing = SlowGlideEasing))
        } else {
            if (leftSpread.value > 0.01f) {
                leftSpread.animateTo(0f, tween(durationMillis = 300, easing = SlowGlideEasing))
            }
            if (leftEmerge.value > 0.01f) {
                leftEmerge.animateTo(0f, tween(durationMillis = 320, easing = SlowLiftEasing))
            }
        }
    }

    // Independent Right Bud live docking / undocking animation
    LaunchedEffect(rightInCase, lidReadyForLiveBuds, reverse) {
        if (inspection || reverse || !lidReadyForLiveBuds) return@LaunchedEffect
        if (!rightInCase) {
            if (rightEmerge.value < 0.99f) {
                launch {
                    rightEmerge.animateTo(1f, tween(durationMillis = 400, easing = SlowLiftEasing))
                }
                delay(260L)
            }
            rightSpread.animateTo(1f, tween(durationMillis = 420, easing = SlowGlideEasing))
        } else {
            if (rightSpread.value > 0.01f) {
                rightSpread.animateTo(0f, tween(durationMillis = 300, easing = SlowGlideEasing))
            }
            if (rightEmerge.value > 0.01f) {
                rightEmerge.animateTo(0f, tween(durationMillis = 320, easing = SlowLiftEasing))
            }
        }
    }

    val inf = rememberInfiniteTransition(label = "caseOpenAmbient")
    val cwAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(22000, easing = LinearEasing), RepeatMode.Restart),
        label = "ringCw",
    )
    val ccwAngle by inf.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(28000, easing = LinearEasing), RepeatMode.Restart),
        label = "ringCcw",
    )
    val hoverWave by inf.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "budHover",
    )
    val ledGlow by inf.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "caseLedGlow",
    )

    val outerDash = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 11f), 0f) }
    val innerDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }
    val wingDash = remember { PathEffect.dashPathEffect(floatArrayOf(3f, 8f), 0f) }

    val statusLedColor = when {
        isChargingCase -> tokens.nothingRed
        isConnected -> tokens.statusActive
        else -> tokens.statusInactive
    }
    val mat = remember(isDark) { casePaletteFor(isDark) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val u = minOf(w / 280f, h / 164f)

        val spinT = spinProgress.value.coerceIn(0f, 1f)
        val lidT = lidProgress.value.coerceIn(0f, 1f)
        val leftEmergeT = leftEmerge.value.coerceIn(0f, 1f)
        val leftSpreadT = leftSpread.value
        val leftSpreadClamped = leftSpreadT.coerceIn(0f, 1f)
        val rightEmergeT = rightEmerge.value.coerceIn(0f, 1f)
        val rightSpreadT = rightSpread.value
        val rightSpreadClamped = rightSpreadT.coerceIn(0f, 1f)
        val maxSpreadClamped = maxOf(leftSpreadClamped, rightSpreadClamped)
        val waveT = shockwave.value
        val liveLed = if (inspection) 1f else ledGlow

        // 3D Y-axis rotation: 180° (backside) -> 0° (frontside)
        val yawDeg = 180f * (1f - spinT)
        val yawRad = (yawDeg * PI / 180.0).toFloat()
        val cosY = cos(yawRad) // -1 at back, 0 at 90° edge, +1 at front
        val sinY = sin(yawRad) // 0 at back, +1 at 90° edge, 0 at front
        val faceScaleX = abs(cosY).coerceAtLeast(0.015f)
        val showingBack = cosY < 0f

        // As either bud glides out, case gently steps back slightly into center pedestal
        val caseScale = (0.94f + 0.08f * spinT - 0.10f * maxSpreadClamped) * u
        val caseCy = h * 0.56f + 6f * u * maxSpreadClamped

        // Seamless overhead studio spotlight pool (radius fits inside bounds so zero clipping edge)
        val spotR = minOf(w * 0.42f, h * 0.46f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mat.studioGlow, Color.Transparent),
                center = Offset(cx, h * 0.46f),
                radius = spotR,
            ),
            radius = spotR,
            center = Offset(cx, h * 0.46f),
        )

        // Layer 0: Subtle concentric telemetry rings & horizon guide lines
        if (showTelemetryRings) {
            val rOuter = 62f * u
            val rInner = 46f * u
            val ringCy = h * 0.52f
            val wingColor = tokens.outlineVariant.copy(alpha = 0.32f)
            drawLine(
                color = wingColor,
                start = Offset(14f * u, ringCy),
                end = Offset((cx - rOuter - 8f * u).coerceAtLeast(14f * u), ringCy),
                strokeWidth = 1.dp.toPx(),
                pathEffect = wingDash,
            )
            drawLine(
                color = wingColor,
                start = Offset((cx + rOuter + 8f * u).coerceAtMost(w - 14f * u), ringCy),
                end = Offset(w - 14f * u, ringCy),
                strokeWidth = 1.dp.toPx(),
                pathEffect = wingDash,
            )
            rotate(degrees = if (inspection) 0f else cwAngle, pivot = Offset(cx, ringCy)) {
                drawCircle(
                    color = tokens.outlineVariant.copy(alpha = (0.36f + telemetryRingAlphaBoost).coerceAtMost(0.75f)),
                    radius = rOuter,
                    center = Offset(cx, ringCy),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = outerDash),
                )
            }
            rotate(degrees = if (inspection) 0f else ccwAngle, pivot = Offset(cx, ringCy)) {
                drawCircle(
                    color = tokens.outlineVariant.copy(alpha = (0.28f + telemetryRingAlphaBoost * 0.8f).coerceAtMost(0.65f)),
                    radius = rInner,
                    center = Offset(cx, ringCy),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = innerDash),
                )
            }
        }

        // Subtle neutral acoustic pulse as lid unlocks (no colored glare)
        if (waveT in 0.01f..0.99f && !inspection) {
            val maxWaveR = 78f * u
            val waveAlpha = (1f - waveT) * 0.16f
            drawCircle(
                color = tokens.onSurface.copy(alpha = waveAlpha),
                radius = 26f * u + maxWaveR * waveT,
                center = Offset(cx, caseCy - 6f * u),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        // Physical Nothing Ear squared-pebble case dimensions (in scaled units)
        val fullCaseW = 96f * caseScale
        val bodyH = 44f * caseScale
        val lidH = 22f * caseScale
        val totalClosedH = bodyH + lidH
        val depthThickness = 32f * caseScale

        // Projected widths for true 3D capsule rotation
        val faceW = fullCaseW * faceScaleX
        val sideExtrude = depthThickness * sinY
        val totalProjW = faceW + sideExtrude
        val caseTop = caseCy - 4f * caseScale
        val caseBottom = caseTop + bodyH
        val cornerR = (13.5f * caseScale).coerceAtMost(faceW * 0.44f)
        val bodyCornerR = (14.5f * caseScale).coerceAtMost(totalProjW * 0.46f)

        // Subtle vertical lift during the mid-spin peak (feels buoyant & physical)
        val spinLift = sinY * 4.5f * u
        val adjCaseTop = caseTop - spinLift
        val adjCaseBottom = caseBottom - spinLift

        // Realistic multi-layered ground shadow beneath the charging case
        val shadowW = (totalProjW * 1.24f).coerceAtLeast(52f * u)
        val shadowY = caseBottom + 11f * u
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(mat.shadowColor.copy(alpha = if (isDark) 0.72f else 0.24f), Color.Transparent),
                center = Offset(cx, shadowY),
                radius = shadowW * 0.56f,
            ),
            topLeft = Offset(cx - shadowW * 0.56f, shadowY - 7f * u),
            size = Size(shadowW * 1.12f, 16f * u),
        )
        // Tight contact shadow directly under base
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(mat.shadowColor.copy(alpha = if (isDark) 0.85f else 0.32f), Color.Transparent),
                center = Offset(cx, adjCaseBottom + 2.5f * u),
                radius = totalProjW * 0.46f,
            ),
            topLeft = Offset(cx - totalProjW * 0.46f, adjCaseBottom - 2f * u),
            size = Size(totalProjW * 0.92f, 9f * u),
        )

        // Independent Left & Right bud trajectories & z-order state:
        // A bud docked in the case stays seated behind the opaque front shell (Layer 3),
        // while an active bud lifts out and glides to its side showcase position (Layer 6).
        val leftHover = if (inspection) 0f else hoverWave * (leftSpreadClamped * 2.6f * u)
        val rightHover = if (inspection) 0f else -hoverWave * (rightSpreadClamped * 2.6f * u)

        val targetSpreadX = (w * 0.34f).coerceIn(76f * u, 108f * u)
        val startBudXOffset = 19.5f * caseScale
        val startBudY = adjCaseTop + 4.5f * caseScale
        val emergeApexY = adjCaseTop - 33f * caseScale
        val finalBudY = h * 0.45f

        val leftArcLift = sin(leftSpreadClamped * PI).toFloat() * 14f * u
        val leftBudY = lerpFloat(lerpFloat(startBudY, emergeApexY, leftEmergeT), finalBudY, leftSpreadClamped) - leftArcLift
        val leftBudX = cx - lerpFloat(startBudXOffset, targetSpreadX, leftSpreadT)
        val leftBudScale = lerpFloat(0.80f, 1.08f, leftSpreadClamped) * u
        val leftBudTilt = -lerpFloat(0f, 11f, leftSpreadClamped)

        val rightArcLift = sin(rightSpreadClamped * PI).toFloat() * 14f * u
        val rightBudY = lerpFloat(lerpFloat(startBudY, emergeApexY, rightEmergeT), finalBudY, rightSpreadClamped) - rightArcLift
        val rightBudX = cx + lerpFloat(startBudXOffset, targetSpreadX, rightSpreadT)
        val rightBudScale = lerpFloat(0.80f, 1.08f, rightSpreadClamped) * u
        val rightBudTilt = lerpFloat(0f, 11f, rightSpreadClamped)

        val budFloorY = caseBottom + 10f * u
        if (leftSpreadClamped > 0.15f) {
            val sideShadowAlpha = ((leftSpreadClamped - 0.15f) / 0.85f).coerceIn(0f, 1f)
            val leftShadowScale = 1f - (leftHover / (24f * u))
            drawBudFloorShadow(
                center = Offset(leftBudX, budFloorY),
                radiusX = 20f * u * leftShadowScale,
                radiusY = 5.5f * u * leftShadowScale,
                alpha = sideShadowAlpha * (if (isDark) 0.62f else 0.22f),
                shadowColor = mat.shadowColor,
            )
        }
        if (rightSpreadClamped > 0.15f) {
            val sideShadowAlpha = ((rightSpreadClamped - 0.15f) / 0.85f).coerceIn(0f, 1f)
            val rightShadowScale = 1f - (rightHover / (24f * u))
            drawBudFloorShadow(
                center = Offset(rightBudX, budFloorY),
                radiusX = 20f * u * rightShadowScale,
                radiusY = 5.5f * u * rightShadowScale,
                alpha = sideShadowAlpha * (if (isDark) 0.62f else 0.22f),
                shadowColor = mat.shadowColor,
            )
        }

        // Clamshell lid phases (only active once case faces front)
        val lidFrontPhase = ((0.38f - lidT) / 0.38f).coerceIn(0f, 1f)
        val lidBackPhase = ((lidT - 0.38f) / 0.62f).coerceIn(0f, 1f)
        val lidSin = sin((lidBackPhase * 90.0) * PI / 180.0).toFloat()

        // =========================================================================
        // CASE RENDERING: True 3D back-to-front rotation vs Front Clamshell Open
        // =========================================================================
        if (lidT < 0.01f) {
            // Closed case rotating in 3D from Back (180°) -> Edge (90°) -> Front (0°)
            drawRotatingClosedCase3d(
                cx = cx,
                topY = adjCaseTop - lidH,
                bodySplitY = adjCaseTop,
                totalH = totalClosedH,
                faceW = faceW,
                sideExtrude = sideExtrude,
                totalProjW = totalProjW,
                cornerR = bodyCornerR,
                showingBack = showingBack,
                cosY = cosY,
                sinY = sinY,
                u = caseScale,
                mat = mat,
                statusLedColor = statusLedColor,
                liveLed = liveLed,
                tokens = tokens,
            )
        } else {
            // Front-facing case with 3D clamshell lid opening & true z-ordered buds
            val caseLeft = cx - fullCaseW / 2f

            // Layer 1: Open 3D Back Lid Dome (behind buds once lid passes top-dead-center)
            if (lidBackPhase > 0.01f) {
                drawOpenCaseLid3d(
                    cx = cx,
                    caseLeft = caseLeft,
                    caseW = fullCaseW,
                    caseTop = adjCaseTop,
                    lidH = lidH,
                    lidSin = lidSin,
                    u = caseScale,
                    mat = mat,
                )
            }

            // Layer 2: Recessed 3D Cradle Bay, Molded Charging Wells & Gold Pogo Pins
            if (lidBackPhase > 0.02f) {
                drawCaseInteriorCradle3d(
                    cx = cx,
                    caseLeft = caseLeft,
                    caseW = fullCaseW,
                    caseTop = adjCaseTop,
                    lidSin = lidSin,
                    u = caseScale,
                    mat = mat,
                    tokens = tokens,
                )
            }

            // Layer 3: Seated & Emerging Earbuds (each bud independently z-ordered behind front shell until its stem clears)
            val leftClearedFront = leftEmergeT >= 0.85f || leftSpreadClamped > 0.10f
            val rightClearedFront = rightEmergeT >= 0.85f || rightSpreadClamped > 0.10f
            val seatedBudAlpha = (lidBackPhase / 0.22f).coerceIn(0f, 1f)
            if (!leftClearedFront && (lidBackPhase > 0.04f || leftEmergeT > 0.01f)) {
                drawPhotoreal3dEarbud(
                    center = Offset(leftBudX, leftBudY + leftHover),
                    u = leftBudScale,
                    isLeft = true,
                    tiltDegrees = leftBudTilt,
                    alpha = seatedBudAlpha,
                    isWorn = leftWorn == true,
                    isDark = isDark,
                    ledAlpha = liveLed,
                    tokens = tokens,
                )
            }
            if (!rightClearedFront && (lidBackPhase > 0.04f || rightEmergeT > 0.01f)) {
                drawPhotoreal3dEarbud(
                    center = Offset(rightBudX, rightBudY + rightHover),
                    u = rightBudScale,
                    isLeft = false,
                    tiltDegrees = rightBudTilt,
                    alpha = seatedBudAlpha,
                    isWorn = rightWorn == true,
                    isDark = isDark,
                    ledAlpha = liveLed,
                    tokens = tokens,
                )
            }

            // Layer 4: Opaque Sculpted 3D Front Case Body (clips emerging stems naturally!)
            drawFrontCaseBody3d(
                cx = cx,
                caseLeft = caseLeft,
                caseTop = adjCaseTop,
                caseW = fullCaseW,
                bodyH = bodyH,
                cornerR = cornerR,
                u = caseScale,
                mat = mat,
                statusLedColor = statusLedColor,
                liveLed = liveLed,
                lidOpenAmount = lidBackPhase,
            )

            // Layer 5: Closing/Opening Front Lid Shell (before lid passes top-dead-center)
            if (lidFrontPhase > 0.01f) {
                drawFrontClosingLid3d(
                    caseLeft = caseLeft,
                    caseTop = adjCaseTop,
                    caseW = fullCaseW,
                    lidH = lidH,
                    frontPhase = lidFrontPhase,
                    cornerR = cornerR,
                    u = caseScale,
                    mat = mat,
                )
            }

            // Layer 6: Gliding & Settled Earbuds (each bud rendered in front once it clears the rim)
            if (leftClearedFront) {
                drawPhotoreal3dEarbud(
                    center = Offset(leftBudX, leftBudY + leftHover),
                    u = leftBudScale,
                    isLeft = true,
                    tiltDegrees = leftBudTilt,
                    alpha = 1f,
                    isWorn = leftWorn == true,
                    isDark = isDark,
                    ledAlpha = liveLed,
                    tokens = tokens,
                )
            }
            if (rightClearedFront) {
                drawPhotoreal3dEarbud(
                    center = Offset(rightBudX, rightBudY + rightHover),
                    u = rightBudScale,
                    isLeft = false,
                    tiltDegrees = rightBudTilt,
                    alpha = 1f,
                    isWorn = rightWorn == true,
                    isDark = isDark,
                    ledAlpha = liveLed,
                    tokens = tokens,
                )
            }
        }
    }
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

private fun DrawScope.drawBudFloorShadow(
    center: Offset,
    radiusX: Float,
    radiusY: Float,
    alpha: Float,
    shadowColor: Color,
) {
    if (alpha <= 0.01f) return
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(shadowColor.copy(alpha = alpha), Color.Transparent),
            center = center,
            radius = radiusX,
        ),
        topLeft = Offset(center.x - radiusX, center.y - radiusY),
        size = Size(radiusX * 2f, radiusY * 2f),
    )
}

/**
 * Draws the closed charging case rotating in true 3D from backside (180°) to frontside (0°).
 * Renders the extruded 3D side wall, dynamic sweeping studio specular reflection, brushed-metal
 * rear hinge & pairing button on the back, and clasp groove & diffused LED on the front.
 */
private fun DrawScope.drawRotatingClosedCase3d(
    cx: Float,
    topY: Float,
    bodySplitY: Float,
    totalH: Float,
    faceW: Float,
    sideExtrude: Float,
    totalProjW: Float,
    cornerR: Float,
    showingBack: Boolean,
    cosY: Float,
    sinY: Float,
    u: Float,
    mat: CaseMaterialPalette,
    statusLedColor: Color,
    liveLed: Float,
    tokens: NothingSurfaceTokens,
) {
    val outerLeft = cx - totalProjW / 2f
    val outerRect = Rect(outerLeft, topY, outerLeft + totalProjW, topY + totalH)
    val outerPath = Path().apply {
        addRoundRect(RoundRect(outerRect, CornerRadius(cornerR, cornerR)))
    }

    // 1. Extruded 3D Side-Wall Capsule (provides genuine physical thickness during rotation)
    val sideGradient = Brush.horizontalGradient(
        colors = listOf(mat.shellDeep, mat.shellDark, mat.shellMid, mat.shellDark, mat.shellDeep),
        startX = outerLeft,
        endX = outerLeft + totalProjW,
    )
    drawPath(path = outerPath, brush = sideGradient)

    // Side-wall vertical studio sheen (flashes subtly as the rounded edge sweeps past 90°)
    if (sinY > 0.12f) {
        val sideSheenX = if (showingBack) outerLeft + sideExtrude * 0.42f else outerLeft + totalProjW - sideExtrude * 0.42f
        drawPath(
            path = outerPath,
            brush = Brush.radialGradient(
                colors = listOf(mat.shellHighlight.copy(alpha = 0.42f * sinY), Color.Transparent),
                center = Offset(sideSheenX, topY + totalH * 0.36f),
                radius = (sideExtrude * 0.9f).coerceAtLeast(14f * u),
            ),
        )
    }

    // 2. Active Face Panel (offset horizontally inside the extruded capsule for 3D perspective)
    // When rotating clockwise from back -> front, back face recedes to the right while front emerges from the left.
    val faceLeft = if (showingBack) {
        outerLeft + sideExtrude
    } else {
        outerLeft
    }
    val faceCornerR = cornerR.coerceAtMost(faceW * 0.48f)
    val faceRect = Rect(faceLeft, topY, faceLeft + faceW, topY + totalH)
    val facePath = Path().apply {
        addRoundRect(RoundRect(faceRect, CornerRadius(faceCornerR, faceCornerR)))
    }

    // Dynamic studio light position shifts across the curved face as yaw changes
    val lightFrac = (0.32f + 0.36f * sinY * (if (showingBack) -1f else 1f)).coerceIn(0.12f, 0.88f)
    val faceCenterX = faceLeft + faceW / 2f
    val specX = faceLeft + faceW * lightFrac

    clipPath(facePath) {
        // Base curved shell vertical + horizontal shading
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(mat.shellLight, mat.shellMid, mat.shellDark, mat.shellDeep),
                startY = topY,
                endY = topY + totalH,
            ),
            topLeft = Offset(faceLeft, topY),
            size = Size(faceW, totalH),
        )
        // Cylindrical horizontal wrap shading (darkens curving edges)
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    mat.shellDeep.copy(alpha = 0.65f),
                    Color.Transparent,
                    mat.shellHighlight.copy(alpha = 0.34f),
                    Color.Transparent,
                    mat.shellDeep.copy(alpha = 0.70f),
                ),
                startX = faceLeft,
                endX = faceLeft + faceW,
            ),
            topLeft = Offset(faceLeft, topY),
            size = Size(faceW, totalH),
        )
        // Sweeping glossy studio specular highlight pill
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(mat.shellHighlight.copy(alpha = 0.45f), Color.Transparent),
                center = Offset(specX, topY + totalH * 0.24f),
                radius = (faceW * 0.55f).coerceAtLeast(10f * u),
            ),
            topLeft = Offset(specX - faceW * 0.48f, topY - totalH * 0.12f),
            size = Size(faceW * 0.96f, totalH * 0.68f),
        )

        // Lid-to-body precision seam wrapping across the face
        drawLine(
            color = mat.seamDark.copy(alpha = 0.85f),
            start = Offset(faceLeft, bodySplitY),
            end = Offset(faceLeft + faceW, bodySplitY),
            strokeWidth = 1.6f * u,
        )
        drawLine(
            color = mat.rimLight.copy(alpha = 0.28f),
            start = Offset(faceLeft, bodySplitY + 1.3f * u),
            end = Offset(faceLeft + faceW, bodySplitY + 1.3f * u),
            strokeWidth = 0.9f * u,
        )

        // Nothing signature smoked-glass translucent top lid sheen
        val lidZoneH = (bodySplitY - topY).coerceAtLeast(1f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(mat.glassTintTop, mat.glassTintBottom),
                startY = topY,
                endY = bodySplitY,
            ),
            topLeft = Offset(faceLeft, topY),
            size = Size(faceW, lidZoneH),
        )
        // Subtle internal monochrome deck band glimpsed through the smoked glass lid
        if (!showingBack) {
            val frontVis = abs(cosY).coerceIn(0f, 1f)
            val deckPeekW = faceW * 0.78f
            drawRoundRect(
                color = mat.deckMid.copy(alpha = 0.18f * frontVis),
                topLeft = Offset(faceCenterX - deckPeekW / 2f, bodySplitY - 5.2f * u),
                size = Size(deckPeekW, 4.2f * u),
                cornerRadius = CornerRadius(2f * u, 2f * u),
            )
            // Iconic Nothing circular thumb-dimple etched in the translucent lid
            val dimpleRx = 6.2f * u * frontVis
            val dimpleRy = 3.2f * u
            if (dimpleRx > 1.2f) {
                drawOval(
                    color = mat.rimLight.copy(alpha = 0.24f * frontVis),
                    topLeft = Offset(faceCenterX - dimpleRx, topY + lidZoneH * 0.42f - dimpleRy),
                    size = Size(dimpleRx * 2f, dimpleRy * 2f),
                    style = Stroke(width = 0.9f * u),
                )
            }
        }

        if (showingBack) {
            // ================= BACKSIDE DETAILS =================
            val backVisibility = abs(cosY).coerceIn(0f, 1f)

            // Brushed anodized aluminum rear hinge bar
            val hingeW = 36f * u * backVisibility
            val hingeH = 7.2f * u
            val hingeLeft = faceCenterX - hingeW / 2f
            val hingeTop = bodySplitY - hingeH / 2f
            // Recessed hinge pocket shadow
            drawRoundRect(
                color = mat.seamDark.copy(alpha = 0.85f),
                topLeft = Offset(hingeLeft - 1.2f * u, hingeTop - 1.0f * u),
                size = Size(hingeW + 2.4f * u, hingeH + 2.2f * u),
                cornerRadius = CornerRadius(4f * u, 4f * u),
            )
            // Machined metallic hinge cylinder
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(mat.metalDark, mat.metalBright, mat.metalMid, mat.metalDark),
                    startY = hingeTop,
                    endY = hingeTop + hingeH,
                ),
                topLeft = Offset(hingeLeft, hingeTop),
                size = Size(hingeW, hingeH),
                cornerRadius = CornerRadius(3.2f * u, 3.2f * u),
            )
            // Moving metallic specular glint on hinge
            val glintX = hingeLeft + hingeW * lightFrac
            drawLine(
                color = Color.White.copy(alpha = 0.65f * backVisibility),
                start = Offset(glintX - 4f * u * backVisibility, hingeTop + 1.6f * u),
                end = Offset(glintX + 4f * u * backVisibility, hingeTop + 1.6f * u),
                strokeWidth = 1.1f * u,
                cap = StrokeCap.Round,
            )

            // Flush circular Bluetooth pairing button on lower back
            val btnR = 5.4f * u
            val btnRx = btnR * backVisibility
            val btnCy = bodySplitY + (totalH - (bodySplitY - topY)) * 0.46f
            if (btnRx > 1.2f) {
                drawOval(
                    color = mat.seamDark.copy(alpha = 0.52f),
                    topLeft = Offset(faceCenterX - btnRx - 0.8f * u, btnCy - btnR - 0.8f * u),
                    size = Size((btnRx + 0.8f * u) * 2f, (btnR + 0.8f * u) * 2f),
                )
                drawOval(
                    brush = Brush.verticalGradient(
                        colors = listOf(mat.shellLight, mat.shellMid, mat.shellDark),
                        startY = btnCy - btnR,
                        endY = btnCy + btnR,
                    ),
                    topLeft = Offset(faceCenterX - btnRx, btnCy - btnR),
                    size = Size(btnRx * 2f, btnR * 2f),
                )
                drawOval(
                    color = mat.rimLight.copy(alpha = 0.35f * backVisibility),
                    topLeft = Offset(faceCenterX - btnRx, btnCy - btnR),
                    size = Size(btnRx * 2f, btnR * 2f),
                    style = Stroke(width = 0.9f * u),
                )
            }

            // Bottom recessed USB-C charging port detail
            val usbW = 14f * u * backVisibility
            val usbH = 3.2f * u
            if (usbW > 2f) {
                drawRoundRect(
                    color = mat.metalMid.copy(alpha = 0.7f),
                    topLeft = Offset(faceCenterX - usbW / 2f - 0.8f * u, topY + totalH - 5.2f * u),
                    size = Size(usbW + 1.6f * u, usbH + 1.4f * u),
                    cornerRadius = CornerRadius(2f * u, 2f * u),
                )
                drawRoundRect(
                    color = mat.wellVoid,
                    topLeft = Offset(faceCenterX - usbW / 2f, topY + totalH - 4.5f * u),
                    size = Size(usbW, usbH),
                    cornerRadius = CornerRadius(1.6f * u, 1.6f * u),
                )
            }
        } else {
            // ================= FRONTSIDE DETAILS =================
            val frontVisibility = abs(cosY).coerceIn(0f, 1f)

            // Precision thumb-notch clasp indentation just below the lid seam
            val notchW = 24f * u * frontVisibility
            val notchH = 2.8f * u
            if (notchW > 2f) {
                drawRoundRect(
                    color = mat.seamDark.copy(alpha = 0.72f),
                    topLeft = Offset(faceCenterX - notchW / 2f, bodySplitY + 3.2f * u),
                    size = Size(notchW, notchH),
                    cornerRadius = CornerRadius(1.4f * u, 1.4f * u),
                )
                drawLine(
                    color = mat.rimLight.copy(alpha = 0.35f * frontVisibility),
                    start = Offset(faceCenterX - notchW * 0.42f, bodySplitY + 6.4f * u),
                    end = Offset(faceCenterX + notchW * 0.42f, bodySplitY + 6.4f * u),
                    strokeWidth = 0.8f * u,
                    cap = StrokeCap.Round,
                )
            }

            // Refined pin-hole Status LED (minimal glare)
            val ledCy = bodySplitY + (totalH - (bodySplitY - topY)) * 0.52f
            val ledRx = 1.9f * u * frontVisibility
            val ledRy = 1.9f * u
            if (ledRx > 0.5f) {
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(statusLedColor.copy(alpha = 0.16f * liveLed * frontVisibility), Color.Transparent),
                        center = Offset(faceCenterX, ledCy),
                        radius = 4.6f * u,
                    ),
                    topLeft = Offset(faceCenterX - 4.6f * u * frontVisibility, ledCy - 4.6f * u),
                    size = Size(9.2f * u * frontVisibility, 9.2f * u),
                )
                drawOval(
                    color = statusLedColor.copy(alpha = 0.90f * liveLed * frontVisibility),
                    topLeft = Offset(faceCenterX - ledRx, ledCy - ledRy),
                    size = Size(ledRx * 2f, ledRy * 2f),
                )
                drawOval(
                    color = Color.White.copy(alpha = 0.60f * liveLed * frontVisibility),
                    topLeft = Offset(faceCenterX - ledRx * 0.40f, ledCy - ledRy * 0.40f),
                    size = Size(ledRx * 0.80f, ledRy * 0.80f),
                )
            }
        }
    }

    // Precision seam wrapping around the visible 3D side-wall too
    if (sinY > 0.08f) {
        drawLine(
            color = mat.seamDark.copy(alpha = 0.72f),
            start = Offset(outerLeft + 1f * u, bodySplitY),
            end = Offset(outerLeft + totalProjW - 1f * u, bodySplitY),
            strokeWidth = 1.4f * u,
        )
    }

    // Razor-thin Fresnel rim catch-light around outer 3D silhouette (no heavy cartoon stroke!)
    drawPath(
        path = outerPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                mat.rimLight.copy(alpha = 0.55f),
                mat.rimSubtle,
                mat.seamDark.copy(alpha = 0.45f),
            ),
            startY = topY,
            endY = topY + totalH,
        ),
        style = Stroke(width = 1.1f * u),
    )
}

/**
 * Draws the open 3D clamshell lid flipped back behind the tray with a visible rear metallic
 * hinge joint, thick bright rim bevel, recessed dual dome pockets, and center divider ridge.
 */
private fun DrawScope.drawOpenCaseLid3d(
    cx: Float,
    caseLeft: Float,
    caseW: Float,
    caseTop: Float,
    lidH: Float,
    lidSin: Float,
    u: Float,
    mat: CaseMaterialPalette,
) {
    // Anchor the open lid at the rear rim of the open tray so the clamshell opening reads unmistakably
    val hingeY = caseTop - 9.5f * u * lidSin
    val openLidRise = lidH * (0.30f + 1.48f * lidSin)
    val openTopY = hingeY - openLidRise
    val topNarrow = 5.5f * u * lidSin
    val baseNarrow = 3.5f * u * lidSin

    val outerLidPath = Path().apply {
        moveTo(caseLeft + baseNarrow, hingeY + 4f * u)
        lineTo(caseLeft + topNarrow + 1.5f * u, openTopY + 14f * u * lidSin)
        cubicTo(
            caseLeft + topNarrow + 1.5f * u,
            openTopY,
            caseLeft + caseW - topNarrow - 1.5f * u,
            openTopY,
            caseLeft + caseW - topNarrow - 1.5f * u,
            openTopY + 14f * u * lidSin,
        )
        lineTo(caseLeft + caseW - baseNarrow, hingeY + 4f * u)
        close()
    }

    // Nothing smoked-translucent acrylic outer shell of the flipped-open lid
    drawPath(
        path = outerLidPath,
        brush = Brush.verticalGradient(
            colors = listOf(mat.glassTintTop, mat.shellLight.copy(alpha = 0.72f), mat.shellMid.copy(alpha = 0.85f)),
            startY = openTopY,
            endY = hingeY + 4f * u,
        ),
    )

    // Recessed smoked-glass interior cavity of the open lid
    val inset = 3.8f * u
    val innerLidPath = Path().apply {
        moveTo(caseLeft + baseNarrow + inset, hingeY + 2f * u)
        lineTo(caseLeft + topNarrow + inset + 1.2f * u, openTopY + 14.5f * u * lidSin)
        cubicTo(
            caseLeft + topNarrow + inset + 1.2f * u,
            openTopY + 4.8f * u * lidSin,
            caseLeft + caseW - topNarrow - inset - 1.2f * u,
            openTopY + 4.8f * u * lidSin,
            caseLeft + caseW - topNarrow - inset - 1.2f * u,
            openTopY + 14.5f * u * lidSin,
        )
        lineTo(caseLeft + caseW - baseNarrow - inset, hingeY + 2f * u)
        close()
    }
    drawPath(
        path = innerLidPath,
        brush = Brush.verticalGradient(
            colors = listOf(mat.cavityWall.copy(alpha = 0.78f), mat.cavityMid.copy(alpha = 0.85f), mat.cavityDeep),
            startY = openTopY + 4f * u,
            endY = hingeY + 2f * u,
        ),
    )

    // Iconic Nothing Ear circular recessed thumb-dimple & dual molded dome pockets inside lid
    if (lidSin > 0.2f) {
        val pocketAlpha = ((lidSin - 0.2f) / 0.8f).coerceIn(0f, 1f)
        val pocketY = openTopY + openLidRise * 0.48f
        for (dir in listOf(-1f, 1f)) {
            val px = cx + dir * 19f * u
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(mat.wellVoid.copy(alpha = 0.55f * pocketAlpha), Color.Transparent),
                    center = Offset(px, pocketY),
                    radius = 12f * u,
                ),
                topLeft = Offset(px - 11.5f * u, pocketY - 8f * u * lidSin),
                size = Size(23f * u, 16f * u * lidSin),
            )
            drawOval(
                color = mat.rimLight.copy(alpha = 0.14f * pocketAlpha),
                topLeft = Offset(px - 10f * u, pocketY - 6.6f * u * lidSin),
                size = Size(20f * u, 13.2f * u * lidSin),
                style = Stroke(width = 0.75f * u),
            )
        }
        // Central Nothing circular dimple ring etched in the transparent lid
        val dimpleR = 6.5f * u
        drawCircle(
            color = mat.rimLight.copy(alpha = 0.26f * pocketAlpha),
            radius = dimpleR * lidSin,
            center = Offset(cx, pocketY),
            style = Stroke(width = 1.0f * u),
        )
        drawCircle(
            color = mat.rimLight.copy(alpha = 0.12f * pocketAlpha),
            radius = dimpleR * 0.52f * lidSin,
            center = Offset(cx, pocketY),
            style = Stroke(width = 0.8f * u),
        )
    }

    // Crisp bright rim along the open lid edge so the lid silhouette clearly pops
    drawPath(
        path = outerLidPath,
        brush = Brush.verticalGradient(
            colors = listOf(mat.rimLight.copy(alpha = 0.82f), mat.rimSubtle.copy(alpha = 0.45f)),
            startY = openTopY,
            endY = hingeY + 2f * u,
        ),
        style = Stroke(width = 1.25f * u, join = StrokeJoin.Round),
    )

    // Visible brushed-metal hinge bar connecting the open lid to the rear of the cradle
    if (lidSin > 0.18f) {
        val hingeW = 34f * u
        val hingeH = 4.2f * u * lidSin
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(mat.metalDark, mat.metalBright, mat.metalDark),
                startY = hingeY - hingeH * 0.5f,
                endY = hingeY + hingeH * 0.5f,
            ),
            topLeft = Offset(cx - hingeW / 2f, hingeY - hingeH * 0.5f),
            size = Size(hingeW, hingeH),
            cornerRadius = CornerRadius(2f * u, 2f * u),
        )
    }
}

/**
 * Draws the wide 3D perspective open cradle deck with a bright chamfered lip, contrasting
 * recessed interior tray, deep pitch-black earbud charging sockets, and gleaming gold pogo pins.
 */
private fun DrawScope.drawCaseInteriorCradle3d(
    cx: Float,
    caseLeft: Float,
    caseW: Float,
    caseTop: Float,
    lidSin: Float,
    u: Float,
    mat: CaseMaterialPalette,
    tokens: NothingSurfaceTokens,
) {
    val bayH = 22f * u * lidSin.coerceIn(0f, 1f)
    val bayTop = caseTop - bayH * 0.54f

    // 1. Crisp outer chamfered rim of the open lower case
    drawOval(
        brush = Brush.verticalGradient(
            colors = listOf(mat.rimLight.copy(alpha = 0.72f), mat.shellLight, mat.shellMid),
            startY = bayTop,
            endY = bayTop + bayH + 6f * u,
        ),
        topLeft = Offset(caseLeft + 0.8f * u, bayTop),
        size = Size(caseW - 1.6f * u, bayH + 6f * u),
    )

    // 2. Signature Nothing high-contrast monochrome inner cradle deck (stark matte alabaster / obsidian)
    drawOval(
        brush = Brush.verticalGradient(
            colors = listOf(mat.deckDark, mat.deckMid, mat.deckLight),
            startY = bayTop + 2.2f * u,
            endY = bayTop + bayH + 3.8f * u,
        ),
        topLeft = Offset(caseLeft + 3.8f * u, bayTop + 2.0f * u),
        size = Size(caseW - 7.6f * u, bayH + 2.4f * u),
    )

    // Subtle crisp inner deck rim stroke
    drawOval(
        color = mat.rimLight.copy(alpha = 0.42f * lidSin),
        topLeft = Offset(caseLeft + 3.8f * u, bayTop + 2.0f * u),
        size = Size(caseW - 7.6f * u, bayH + 2.4f * u),
        style = Stroke(width = 0.9f * u),
    )

    // 3. Left & Right deep matte-black charging wells + brushed titanium pogo pins
    val wellOffset = 20f * u
    val wellY = caseTop - 0.5f * u * lidSin
    val wellH = (bayH * 0.56f).coerceAtLeast(3.5f * u)
    for (isLeft in listOf(true, false)) {
        val wx = cx + (if (isLeft) -wellOffset else wellOffset)
        // Outer recessed well shadow bevel
        drawOval(
            color = mat.cavityDeep,
            topLeft = Offset(wx - 12.4f * u, wellY - wellH * 0.50f),
            size = Size(24.8f * u, wellH * 1.04f),
        )
        // Deep matte-black socket hole where the bud stem sits
        drawOval(
            color = mat.wellVoid,
            topLeft = Offset(wx - 11.0f * u, wellY - wellH * 0.42f),
            size = Size(22.0f * u, wellH * 0.86f),
        )
        // Twin brushed-silver pogo pins at bottom of socket
        if (lidSin > 0.3f) {
            val pinAlpha = ((lidSin - 0.3f) / 0.7f).coerceIn(0f, 1f)
            for (pinDx in listOf(-2.6f * u, 2.6f * u)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(mat.pinBright.copy(alpha = pinAlpha), mat.pinDark.copy(alpha = pinAlpha)),
                        center = Offset(wx + pinDx - 0.4f * u, wellY - 0.4f * u),
                        radius = 1.7f * u,
                    ),
                    radius = 1.3f * u,
                    center = Offset(wx + pinDx, wellY),
                )
            }
        }
        // Signature Nothing L (crisp white) / R (Nothing Signal Red #D71921) micro dot on tray
        drawCircle(
            color = (if (isLeft) mat.wellVoid else tokens.nothingRed).copy(alpha = 0.92f * lidSin),
            radius = 1.45f * u,
            center = Offset(wx, wellY - wellH * 0.64f),
        )
    }
}

/**
 * Draws the sculpted 3D front lower case shell with a perspective-curved open top lip,
 * cylindrical studio shading, clasp groove, and refined low-glare pin-hole status LED.
 */
private fun DrawScope.drawFrontCaseBody3d(
    cx: Float,
    caseLeft: Float,
    caseTop: Float,
    caseW: Float,
    bodyH: Float,
    cornerR: Float,
    u: Float,
    mat: CaseMaterialPalette,
    statusLedColor: Color,
    liveLed: Float,
    lidOpenAmount: Float,
) {
    // When open, the front lip curves gently downward in the center to match the 3D ellipse of the open mouth
    val lipDip = 4.6f * u * lidOpenAmount
    val bodyBottom = caseTop + bodyH
    val bodyPath = Path().apply {
        moveTo(caseLeft, caseTop + 1.5f * u)
        cubicTo(
            caseLeft + caseW * 0.26f,
            caseTop + 1.5f * u + lipDip,
            caseLeft + caseW * 0.74f,
            caseTop + 1.5f * u + lipDip,
            caseLeft + caseW,
            caseTop + 1.5f * u,
        )
        lineTo(caseLeft + caseW, bodyBottom - cornerR)
        cubicTo(
            caseLeft + caseW,
            bodyBottom,
            caseLeft + caseW - cornerR,
            bodyBottom,
            caseLeft + caseW - cornerR,
            bodyBottom,
        )
        lineTo(caseLeft + cornerR, bodyBottom)
        cubicTo(
            caseLeft,
            bodyBottom,
            caseLeft,
            bodyBottom - cornerR,
            caseLeft,
            bodyBottom - cornerR,
        )
        close()
    }

    clipPath(bodyPath) {
        // Multi-stop vertical curvature shading
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(mat.shellLight, mat.shellMid, mat.shellDark, mat.shellDeep),
                startY = caseTop,
                endY = bodyBottom,
            ),
            topLeft = Offset(caseLeft, caseTop),
            size = Size(caseW, bodyH),
        )
        // Cylindrical horizontal wrap shading
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    mat.shellDeep.copy(alpha = 0.62f),
                    Color.Transparent,
                    mat.shellHighlight.copy(alpha = 0.28f),
                    Color.Transparent,
                    mat.shellDeep.copy(alpha = 0.68f),
                ),
                startX = caseLeft,
                endX = caseLeft + caseW,
            ),
            topLeft = Offset(caseLeft, caseTop),
            size = Size(caseW, bodyH),
        )
        // Soft studio top-left reflection sweep
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(mat.shellHighlight.copy(alpha = 0.34f), Color.Transparent),
                center = Offset(caseLeft + caseW * 0.32f, caseTop + bodyH * 0.28f),
                radius = caseW * 0.45f,
            ),
            topLeft = Offset(caseLeft, caseTop),
            size = Size(caseW * 0.72f, bodyH * 0.72f),
        )
        // Subtle ambient bounce reflection on bottom belly
        drawLine(
            color = mat.rimLight.copy(alpha = 0.20f),
            start = Offset(caseLeft + cornerR * 0.9f, bodyBottom - 2.2f * u),
            end = Offset(caseLeft + caseW - cornerR * 0.9f, bodyBottom - 2.2f * u),
            strokeWidth = 1.6f * u,
            cap = StrokeCap.Round,
        )
    }

    // Crisp specular front lip curve separating the open cradle mouth from the front shell
    val lipPath = Path().apply {
        moveTo(caseLeft + 2f * u, caseTop + 1.8f * u)
        cubicTo(
            caseLeft + caseW * 0.26f,
            caseTop + 1.8f * u + lipDip,
            caseLeft + caseW * 0.74f,
            caseTop + 1.8f * u + lipDip,
            caseLeft + caseW - 2f * u,
            caseTop + 1.8f * u,
        )
    }
    drawPath(
        path = lipPath,
        brush = Brush.horizontalGradient(
            colors = listOf(
                mat.rimSubtle.copy(alpha = 0.25f),
                mat.rimLight.copy(alpha = 0.55f + 0.30f * lidOpenAmount),
                mat.rimSubtle.copy(alpha = 0.25f),
            ),
            startX = caseLeft,
            endX = caseLeft + caseW,
        ),
        style = Stroke(width = 1.4f * u, cap = StrokeCap.Round),
    )

    // Sculpted thumb-notch clasp indentation following the curved front lip
    val notchW = 24f * u
    val notchH = 2.6f * u
    val notchY = caseTop + 4.0f * u + lipDip * 0.78f
    drawRoundRect(
        color = mat.seamDark.copy(alpha = 0.72f),
        topLeft = Offset(cx - notchW / 2f, notchY),
        size = Size(notchW, notchH),
        cornerRadius = CornerRadius(1.3f * u, 1.3f * u),
    )
    drawLine(
        color = mat.rimLight.copy(alpha = 0.32f),
        start = Offset(cx - notchW * 0.42f, notchY + 3.0f * u),
        end = Offset(cx + notchW * 0.42f, notchY + 3.0f * u),
        strokeWidth = 0.8f * u,
        cap = StrokeCap.Round,
    )

    // Refined pin-hole Status LED (minimal glare, crisp hardware pinpoint)
    val ledCenter = Offset(cx, caseTop + bodyH * 0.58f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(statusLedColor.copy(alpha = 0.16f * liveLed), Color.Transparent),
            center = ledCenter,
            radius = 4.6f * u,
        ),
        radius = 4.6f * u,
        center = ledCenter,
    )
    drawCircle(
        color = statusLedColor.copy(alpha = 0.90f * liveLed),
        radius = 1.9f * u,
        center = ledCenter,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.62f * liveLed),
        radius = 0.75f * u,
        center = Offset(ledCenter.x - 0.35f * u, ledCenter.y - 0.35f * u),
    )

    // Razor-thin Fresnel rim catch-light
    drawPath(
        path = bodyPath,
        brush = Brush.verticalGradient(
            colors = listOf(mat.rimLight.copy(alpha = 0.48f), mat.rimSubtle, mat.seamDark.copy(alpha = 0.45f)),
            startY = caseTop,
            endY = bodyBottom,
        ),
        style = Stroke(width = 1.0f * u),
    )
}

/**
 * Draws the front lid shell foreshortening smoothly upward as it begins opening.
 */
private fun DrawScope.drawFrontClosingLid3d(
    caseLeft: Float,
    caseTop: Float,
    caseW: Float,
    lidH: Float,
    frontPhase: Float,
    cornerR: Float,
    u: Float,
    mat: CaseMaterialPalette,
) {
    val curH = lidH * sin((frontPhase * 90.0) * PI / 180.0).toFloat()
    val lidTop = caseTop - curH + 1.2f * u
    val lidPath = Path().apply {
        moveTo(caseLeft, caseTop + 1.2f * u)
        lineTo(caseLeft, lidTop + cornerR * 0.75f * frontPhase)
        cubicTo(
            caseLeft,
            lidTop,
            caseLeft + caseW,
            lidTop,
            caseLeft + caseW,
            lidTop + cornerR * 0.75f * frontPhase,
        )
        lineTo(caseLeft + caseW, caseTop + 1.2f * u)
        close()
    }
    clipPath(lidPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(mat.shellHighlight, mat.shellLight, mat.shellMid),
                startY = lidTop,
                endY = caseTop + 2f * u,
            ),
            topLeft = Offset(caseLeft, lidTop),
            size = Size(caseW, curH + 2f * u),
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    mat.shellDeep.copy(alpha = 0.58f),
                    Color.Transparent,
                    mat.shellHighlight.copy(alpha = 0.35f),
                    Color.Transparent,
                    mat.shellDeep.copy(alpha = 0.62f),
                ),
                startX = caseLeft,
                endX = caseLeft + caseW,
            ),
            topLeft = Offset(caseLeft, lidTop),
            size = Size(caseW, curH + 2f * u),
        )
    }
    drawPath(
        path = lidPath,
        color = mat.rimLight.copy(alpha = 0.45f),
        style = Stroke(width = 1.0f * u, join = StrokeJoin.Round),
    )
    drawLine(
        color = mat.seamDark.copy(alpha = 0.85f),
        start = Offset(caseLeft + 1f * u, caseTop + 0.8f * u),
        end = Offset(caseLeft + caseW - 1f * u, caseTop + 0.8f * u),
        strokeWidth = 1.5f * u,
    )
}

/**
 * Draws a studio-lit photorealistic 3D earbud with:
 * - Translucent cylindrical stem showing internal metallic circuit spine & chrome charging ring
 * - Sculpted 3D ergonomic acoustic head with glossy studio catchlight & dark sensor vent
 * - Angled matte-silicone eartip with translucent highlight and acoustic bore
 * - Signature L (white) / R (Nothing red) indicator dot & optional wear-detection aura
 */
private fun DrawScope.drawPhotoreal3dEarbud(
    center: Offset,
    u: Float,
    isLeft: Boolean,
    tiltDegrees: Float,
    alpha: Float,
    isWorn: Boolean,
    isDark: Boolean,
    ledAlpha: Float,
    tokens: NothingSurfaceTokens,
) {
    if (alpha <= 0.01f) return
    val dir = if (isLeft) -1f else 1f

    // Pure achromatic Nothing Ear materials (zero blue/purple tint: matte obsidian & alabaster)
    val ceramicHighlight = (if (isDark) Color(0xFF565656) else Color(0xFFFFFFFF)).copy(alpha = alpha)
    val ceramicLight = (if (isDark) Color(0xFF333333) else Color(0xFFF6F6F6)).copy(alpha = alpha)
    val ceramicMid = (if (isDark) Color(0xFF1D1D1D) else Color(0xFFE4E4E4)).copy(alpha = alpha)
    val ceramicShadow = (if (isDark) Color(0xFF0B0B0B) else Color(0xFFC2C2C2)).copy(alpha = alpha)
    val rimSpec = (if (isDark) Color(0xCCFFFFFF) else Color(0xF0FFFFFF)).copy(alpha = 0.72f * alpha)
    val edgeDark = (if (isDark) Color(0xFF040404) else Color(0xFF8C8C8C)).copy(alpha = 0.65f * alpha)

    // Signature Nothing transparent polycarbonate stem shell
    val stemGlassEdge = (if (isDark) Color(0xFF666666) else Color(0xFFD6D6D6)).copy(alpha = 0.78f * alpha)
    val stemGlassCenter = (if (isDark) Color(0xFF151515) else Color(0xFFF2F2F2)).copy(alpha = 0.88f * alpha)
    val circuitMetal = (if (isDark) Color(0xFF9A9A9A) else Color(0xFF6E6E6E)).copy(alpha = 0.72f * alpha)
    val chromeCap = (if (isDark) Color(0xFFD4D4D4) else Color(0xFFB8B8B8)).copy(alpha = alpha)

    // Matte neutral silicone eartip
    val tipLight = (if (isDark) Color(0xFF2E2E2E) else Color(0xFFEBEBEB)).copy(alpha = 0.96f * alpha)
    val tipMid = (if (isDark) Color(0xFF1B1B1B) else Color(0xFFD4D4D4)).copy(alpha = 0.96f * alpha)
    val tipDark = (if (isDark) Color(0xFF0A0A0A) else Color(0xFFACACAC)).copy(alpha = 0.98f * alpha)

    val accentDot = (if (isLeft) tokens.onSurface else tokens.nothingRed).copy(alpha = ledAlpha * alpha)

    rotate(degrees = tiltDegrees, pivot = center) {
        // Optional subtle wear-detection acoustic halo
        if (isWorn) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tokens.statusActive.copy(alpha = 0.22f * ledAlpha * alpha), Color.Transparent),
                    center = Offset(center.x, center.y - 4f * u),
                    radius = 24f * u,
                ),
                radius = 24f * u,
                center = Offset(center.x, center.y - 4f * u),
            )
            drawCircle(
                color = tokens.statusActive.copy(alpha = 0.34f * ledAlpha * alpha),
                radius = 19f * u,
                center = Offset(center.x, center.y - 4f * u),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        // -------------------------------------------------------------------------
        // 1. Angled Silicone Eartip & Acoustic Nozzle (drawn behind head for depth)
        // -------------------------------------------------------------------------
        val headCenter = Offset(center.x - dir * 2.2f * u, center.y - 7.5f * u)
        val tipCenter = Offset(headCenter.x - dir * 10.5f * u, headCenter.y - 0.5f * u)

        // Short nozzle neck connecting head to silicone dome
        drawLine(
            color = ceramicShadow,
            start = Offset(headCenter.x - dir * 5f * u, headCenter.y - 0.5f * u),
            end = tipCenter,
            strokeWidth = 6.2f * u,
            cap = StrokeCap.Round,
        )

        // Translucent silicone umbrella dome
        rotate(degrees = dir * -14f, pivot = tipCenter) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(tipLight, tipMid, tipDark),
                    center = Offset(tipCenter.x + dir * 1.5f * u, tipCenter.y - 2.5f * u),
                    radius = 8.5f * u,
                ),
                topLeft = Offset(tipCenter.x - 5.2f * u, tipCenter.y - 7.4f * u),
                size = Size(10.4f * u, 14.8f * u),
            )
            // Soft silicone specular rim highlight
            drawOval(
                color = rimSpec.copy(alpha = 0.35f * alpha),
                topLeft = Offset(tipCenter.x - 4.8f * u, tipCenter.y - 7.0f * u),
                size = Size(9.6f * u, 14.0f * u),
                style = Stroke(width = 0.8f * u),
            )
            // Dark acoustic sound-bore tunnel on inner face of eartip
            drawOval(
                color = Color.Black.copy(alpha = 0.65f * alpha),
                topLeft = Offset(tipCenter.x - dir * 2.4f * u - 1.6f * u, tipCenter.y - 3.0f * u),
                size = Size(3.2f * u, 6.0f * u),
            )
        }

        // -------------------------------------------------------------------------
        // 2. Translucent-Tech Cylindrical Stem with Internal Circuitry & Chrome Tip
        // -------------------------------------------------------------------------
        val stemW = 8.2f * u
        val stemH = 27.5f * u
        val stemLeft = center.x - stemW / 2f + dir * 2.4f * u
        val stemTop = center.y - 3.5f * u
        val stemRect = Rect(stemLeft, stemTop, stemLeft + stemW, stemTop + stemH)
        val stemPath = Path().apply {
            addRoundRect(RoundRect(stemRect, CornerRadius(4.1f * u, 4.1f * u)))
        }

        clipPath(stemPath) {
            // Cylindrical glass-polycarbonate shading
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        ceramicShadow,
                        stemGlassEdge,
                        stemGlassCenter,
                        ceramicHighlight.copy(alpha = 0.55f * alpha),
                        ceramicShadow,
                    ),
                    startX = stemLeft,
                    endX = stemLeft + stemW,
                ),
                topLeft = Offset(stemLeft, stemTop),
                size = Size(stemW, stemH),
            )
            // Internal recessed circuit spine & micro-capacitors (Nothing translucent hardware DNA)
            val spineX = stemLeft + stemW * 0.50f
            drawLine(
                color = circuitMetal,
                start = Offset(spineX, stemTop + 7.5f * u),
                end = Offset(spineX, stemTop + stemH - 6.5f * u),
                strokeWidth = 2.0f * u,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = (if (isDark) Color(0xFF0E0F14) else Color(0xFF5D5A68)).copy(alpha = 0.55f * alpha),
                topLeft = Offset(spineX - 1.6f * u, stemTop + 12.5f * u),
                size = Size(3.2f * u, 5.2f * u),
                cornerRadius = CornerRadius(0.8f * u, 0.8f * u),
            )
            // Vertical glossy studio reflection stripe along stem
            drawLine(
                color = Color.White.copy(alpha = (if (isDark) 0.42f else 0.78f) * alpha),
                start = Offset(stemLeft + stemW * 0.28f, stemTop + 4f * u),
                end = Offset(stemLeft + stemW * 0.28f, stemTop + stemH - 4.5f * u),
                strokeWidth = 1.3f * u,
                cap = StrokeCap.Round,
            )
            // Machined chrome charging contact tip at bottom of stem
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(ceramicShadow, chromeCap, Color.White.copy(alpha = 0.8f * alpha), ceramicShadow),
                    startX = stemLeft,
                    endX = stemLeft + stemW,
                ),
                topLeft = Offset(stemLeft, stemTop + stemH - 3.6f * u),
                size = Size(stemW, 3.6f * u),
            )
        }

        // Crisp glass Fresnel rim on stem
        drawPath(
            path = stemPath,
            brush = Brush.horizontalGradient(
                colors = listOf(rimSpec.copy(alpha = 0.55f * alpha), edgeDark),
                startX = stemLeft,
                endX = stemLeft + stemW,
            ),
            style = Stroke(width = 0.85f * u),
        )

        // Signature L (white) / R (Nothing Signal Red) micro dot on stem
        drawCircle(
            color = accentDot,
            radius = 1.85f * u,
            center = Offset(stemLeft + stemW * 0.5f, stemTop + 7.2f * u),
        )

        // -------------------------------------------------------------------------
        // 3. Sculpted 3D Ergonomic Acoustic Head (Teardrop Contour + Studio Specular)
        // -------------------------------------------------------------------------
        val headRx = 11.4f * u
        val headRy = 10.6f * u
        val headRect = Rect(
            headCenter.x - headRx,
            headCenter.y - headRy,
            headCenter.x + headRx,
            headCenter.y + headRy,
        )

        // Base 3D spherical shading with offset key-light
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(ceramicHighlight, ceramicLight, ceramicMid, ceramicShadow),
                center = Offset(headCenter.x - 3.4f * u, headCenter.y - 4.2f * u),
                radius = headRx * 1.48f,
            ),
            topLeft = headRect.topLeft,
            size = headRect.size,
        )

        // Soft glossy studio catchlight reflection on upper-left crown
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = (if (isDark) 0.44f else 0.85f) * alpha), Color.Transparent),
                center = Offset(headCenter.x - 3.6f * u, headCenter.y - 4.5f * u),
                radius = 5.4f * u,
            ),
            topLeft = Offset(headCenter.x - 7.8f * u, headCenter.y - 8.2f * u),
            size = Size(8.8f * u, 6.2f * u),
        )

        // Recessed dark acoustic mesh grille & optical wear sensor
        val ventCenter = Offset(headCenter.x + dir * 2.8f * u, headCenter.y - 1.2f * u)
        drawOval(
            color = (if (isDark) Color(0xFF07070A) else Color(0xFF34323A)).copy(alpha = 0.90f * alpha),
            topLeft = Offset(ventCenter.x - 2.6f * u, ventCenter.y - 3.4f * u),
            size = Size(5.2f * u, 6.8f * u),
        )
        drawOval(
            color = rimSpec.copy(alpha = 0.30f * alpha),
            topLeft = Offset(ventCenter.x - 2.6f * u, ventCenter.y - 3.4f * u),
            size = Size(5.2f * u, 6.8f * u),
            style = Stroke(width = 0.7f * u),
        )

        // Subtle Fresnel contour catch-light around acoustic head
        drawOval(
            brush = Brush.verticalGradient(
                colors = listOf(rimSpec.copy(alpha = 0.65f * alpha), Color.Transparent, edgeDark),
                startY = headRect.top,
                endY = headRect.bottom,
            ),
            topLeft = headRect.topLeft,
            size = headRect.size,
            style = Stroke(width = 0.95f * u),
        )
    }
}

/**
 * Full-screen Nothing OS Hardware Connection Reveal shown briefly when buds connect,
 * playing the 3D back-to-front spin, case-open & earbuds-emerge choreography before settling into HomeScreen.
 */
@Composable
fun ConnectionRevealOverlay(
    state: EarbudState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = 4_300L,
    reverse: Boolean = false,
) {
    val tokens = rememberNothingSurfaceTokens()
    val type = LocalType.current
    val inspection = LocalInspectionMode.current

    val progressBar = remember(reverse) { Animatable(if (inspection) 0.65f else if (reverse) 1f else 0f) }

    LaunchedEffect(state.deviceName, reverse) {
        if (inspection) return@LaunchedEffect
        if (reverse) {
            progressBar.snapTo(1f)
            progressBar.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 2_280, easing = LinearEasing),
            )
        } else {
            progressBar.snapTo(0f)
            progressBar.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = autoDismissMs.toInt(), easing = LinearEasing),
            )
            onDismiss()
        }
    }

    val isSingleUnit = state.formFactor == UiFormFactor.NECKBAND ||
        state.formFactor == UiFormFactor.OVER_EAR
    val accentColor = if (reverse) tokens.nothingRed else tokens.statusActive

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = tokens.surfaceLow,
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
            shadowElevation = 24.dp,
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth(),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                DotMatrixBackdrop(tokens.dotMatrixTint)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Header status pill & protocol badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = tokens.surfaceContainer,
                            border = BorderStroke(1.dp, tokens.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(accentColor, CircleShape),
                                )
                                Text(
                                    text = if (reverse) "DISCONNECTED" else "CONNECTED",
                                    style = type.monoLabel,
                                    color = tokens.onSurface,
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = tokens.surfaceContainer,
                            border = BorderStroke(1.dp, tokens.outlineVariant),
                        ) {
                            Text(
                                text = state.protocolName.uppercase(),
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    // Hero 3D Case-Spin, Open & Earbuds Glide Stage
                    if (state.formFactor == UiFormFactor.NECKBAND) {
                        NothingNeckbandStage(
                            tokens = tokens,
                            height = 204.dp,
                            replayKey = state.deviceName,
                            isConnected = !reverse && state.connected,
                            keepClosed = false,
                            showTelemetryRings = true,
                            previewProgress = 1f,
                            reverse = reverse,
                            onReverseFinished = if (reverse) onDismiss else null,
                        )
                    } else if (!isSingleUnit) {
                        val (leftInCase, rightInCase) = resolveDockState(state)
                        NothingCaseOpenStage(
                            tokens = tokens,
                            height = 204.dp,
                            replayKey = state.deviceName,
                            isConnected = !reverse && state.connected,
                            isChargingCase = state.battery.case.charging,
                            leftInCase = leftInCase,
                            rightInCase = rightInCase,
                            leftWorn = state.leftWorn,
                            rightWorn = state.rightWorn,
                            showTelemetryRings = true,
                            previewProgress = 1f,
                            reverse = reverse,
                            onReverseFinished = if (reverse) onDismiss else null,
                        )
                    } else {
                        FormFactorHeroScene(
                            state = state,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }

                    // Device Name + Telemetry Summary
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = state.deviceName.ifBlank { state.modelName }.uppercase(),
                            fontFamily = DotoFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 26.sp,
                            lineHeight = 30.sp,
                            letterSpacing = 1.6.sp,
                            color = tokens.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val battText = if (reverse) {
                            "BLUETOOTH LINK CLOSED"
                        } else {
                            buildList {
                                state.battery.left.percent?.let { add("L $it%") }
                                state.battery.right.percent?.let { add("R $it%") }
                                state.battery.case.percent?.let { add("CASE $it%") }
                                if (isEmpty()) {
                                    state.battery.single.percent?.let { add("BATTERY $it%") }
                                }
                            }.joinToString(" · ").ifEmpty { "AUDIO CONTROLS READY" }
                        }

                        Text(
                            text = battText,
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // Auto-continue sleek progress rail
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(tokens.outlineVariant.copy(alpha = 0.5f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressBar.value.coerceIn(0f, 1f))
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(accentColor),
                            )
                        }
                        Text(
                            text = if (reverse) "RETURNING TO DEVICES" else "TAP TO ENTER CONTROLS",
                            fontFamily = MonoFont,
                            fontSize = 10.sp,
                            letterSpacing = 1.4.sp,
                            color = tokens.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ConnectionRevealOverlayPreview() {
    OpenBudsTheme(darkTheme = true) {
        ConnectionRevealOverlay(
            state = EarbudState(
                connected = true,
                deviceName = "SANDY",
                brand = "Jabra",
                modelName = "Jabra Elite 10",
                protocolName = "Jabra GNP",
                battery = BatteryStatus(
                    left = BatteryUnit(92),
                    right = BatteryUnit(88),
                    case = BatteryUnit(65),
                ),
                capabilities = DeviceCapabilities(hasAnc = true, hasTransparency = true),
            ),
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 300)
@Composable
private fun NothingCaseOpenMidwayLightPreview() {
    OpenBudsTheme(darkTheme = false) {
        val tokens = rememberNothingSurfaceTokens()
        Surface(color = tokens.surfaceLow, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NothingCaseOpenStage(
                    tokens = tokens,
                    height = 180.dp,
                    previewProgress = 0.72f,
                )
                Text(
                    text = "CASE OPENING · BUDS EMERGING",
                    style = LocalType.current.monoLabel,
                    color = tokens.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 260)
@Composable
private fun NothingCaseBacksideDarkPreview() {
    OpenBudsTheme(darkTheme = true) {
        val tokens = rememberNothingSurfaceTokens()
        Surface(color = tokens.surfaceLow, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NothingCaseOpenStage(
                    tokens = tokens,
                    height = 172.dp,
                    previewProgress = 0.08f,
                )
                Text(
                    text = "BACKSIDE 3D ROTATION START",
                    style = LocalType.current.monoLabel,
                    color = tokens.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Shared dock-state resolver used by Home (`ConnectScreen`), Device (`HardwareShowcaseCard`),
 * and `ConnectionRevealOverlay` so both screens render identical L/R in-case 3D positions.
 */
fun resolveDockState(state: EarbudState): Pair<Boolean, Boolean> {
    val leftInCase = state.battery.left.isInCase
        ?: (state.battery.left.charging || (state.battery.left.percent == null && state.battery.right.percent != null))
    val rightInCase = state.battery.right.isInCase
        ?: (state.battery.right.charging || (state.battery.right.percent == null && state.battery.left.percent != null))
    return leftInCase to rightInCase
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal val HeroCardBoundsTransform = BoundsTransform { _, _ ->
    tween(durationMillis = 420, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))
}

/**
 * Reusable 3D Nothing OS Neckband Stage rendered entirely in hardware-accelerated Compose Canvas.
 *
 * Models a floating U-collar neckband with inline control pods, right status LED & tactile button,
 * dynamic cubic-Bézier flex cables, and 3D magnetic earbuds with metallic rear clasps:
 * - Disconnected / standby (`keepClosed = true`): buds stay magnetically snapped together at center.
 * - Connected reveal (`isConnected = true`): Act 1 3D tilt-in rotation -> Act 2 magnetic unsnap
 *   with center acoustic shockwave pulse -> Act 3 buoyant lateral separation & telemetry ring orbit.
 * - Disconnect (`reverse = true`): buds glide back inward and snap magnetically together before
 *   invoking [onReverseFinished].
 */
@Composable
fun NothingNeckbandStage(
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    height: Dp = 164.dp,
    replayKey: Any? = Unit,
    isConnected: Boolean = true,
    keepClosed: Boolean = false,
    showTelemetryRings: Boolean = true,
    previewProgress: Float = 1f,
    startSettled: Boolean = false,
    telemetryRingAlphaBoost: Float = 0f,
    reverse: Boolean = false,
    onReverseFinished: (() -> Unit)? = null,
) {
    val inspection = LocalInspectionMode.current
    val targetPreview = previewProgress.coerceIn(0f, 1f)
    val isDark = LocalPalette.current.dark
    val settledOnEntry = !inspection && !reverse && !keepClosed && isConnected && startSettled

    val initialSpin = when {
        inspection -> 1f
        settledOnEntry || keepClosed || reverse -> 1f
        isConnected -> 0f
        else -> 1f
    }
    val initialUnsnap = when {
        inspection -> if (keepClosed) 0f else targetPreview
        settledOnEntry -> 1f
        reverse && isConnected -> 1f
        else -> 0f
    }

    val spinProgress = remember { Animatable(initialSpin) }
    val unsnapProgress = remember { Animatable(initialUnsnap) }
    val shockwave = remember { Animatable(0f) }

    LaunchedEffect(replayKey, keepClosed, isConnected, reverse, inspection, targetPreview, startSettled) {
        if (inspection) {
            spinProgress.snapTo(1f)
            unsnapProgress.snapTo(if (keepClosed) 0f else targetPreview)
            shockwave.snapTo(0f)
            return@LaunchedEffect
        }
        if (settledOnEntry) {
            spinProgress.snapTo(1f)
            unsnapProgress.snapTo(1f)
            shockwave.snapTo(0f)
            return@LaunchedEffect
        }
        if (keepClosed || (!isConnected && !reverse)) {
            shockwave.snapTo(0f)
            if (unsnapProgress.value > 0.01f) {
                unsnapProgress.animateTo(0f, tween(durationMillis = 420, easing = SlowGlideEasing))
            } else {
                unsnapProgress.snapTo(0f)
            }
            if (spinProgress.value < 0.99f) {
                spinProgress.animateTo(1f, tween(durationMillis = 420, easing = SpinEasing))
            } else {
                spinProgress.snapTo(1f)
            }
            return@LaunchedEffect
        }
        if (reverse) {
            shockwave.snapTo(0f)
            if (unsnapProgress.value > 0.01f) {
                unsnapProgress.animateTo(0f, tween(durationMillis = 520, easing = SlowGlideEasing))
            }
            delay(100L)
            if (spinProgress.value > 0.01f) {
                spinProgress.animateTo(0f, tween(durationMillis = 540, easing = SpinEasing))
            }
            delay(80L)
            onReverseFinished?.invoke()
            return@LaunchedEffect
        }

        // Act 1: 3D rotation into front hero angle with magnetic clasp locked
        spinProgress.snapTo(0f)
        unsnapProgress.snapTo(0f)
        shockwave.snapTo(0f)
        delay(80L)

        spinProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 760, easing = SpinEasing),
        )

        // Act 2: Magnetic clasp unlocks with shockwave ripple & buds glide smoothly apart
        delay(80L)
        launch {
            shockwave.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 780, easing = FastOutSlowInEasing),
            )
        }
        unsnapProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 680, easing = SlowGlideEasing),
        )
    }

    val infinite = rememberInfiniteTransition(label = "neckbandLiveLoops")
    val cwAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "neckbandRingCw",
    )
    val ccwAngle by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
        label = "neckbandRingCcw",
    )
    val floatL by infinite.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "neckbandFloatL",
    )
    val floatR by infinite.animateFloat(
        initialValue = 2.2f,
        targetValue = -2.2f,
        animationSpec = infiniteRepeatable(tween(3100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "neckbandFloatR",
    )
    val ledGlow by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "neckbandLedGlow",
    )

    val outerDash = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 11f), 0f) }
    val innerDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }
    val wingDash = remember { PathEffect.dashPathEffect(floatArrayOf(3f, 8f), 0f) }

    val statusLedColor = if (isConnected) tokens.statusActive else tokens.statusInactive
    val mat = remember(isDark) { casePaletteFor(isDark) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val u = minOf(w / 280f, h / 164f)

        val spinT = spinProgress.value.coerceIn(0f, 1f)
        val unsnapT = unsnapProgress.value.coerceIn(0f, 1f)
        val waveT = shockwave.value.coerceIn(0f, 1f)
        val liveLed = if (inspection) 1f else ledGlow

        // 3D yaw from angled silhouette (-78 deg -> 0 deg front) for neckband spin-in
        val yawDeg = 180f * (1f - spinT)
        val yawRad = (yawDeg * PI / 180.0).toFloat()
        val cosY = cos(yawRad)
        val faceScaleX = abs(cosY).coerceAtLeast(0.18f)

        // Ambient overhead spotlight
        val spotR = minOf(w * 0.42f, h * 0.46f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mat.studioGlow, Color.Transparent),
                center = Offset(cx, h * 0.46f),
                radius = spotR,
            ),
            radius = spotR,
            center = Offset(cx, h * 0.46f),
        )

        // Subtle dual dashed telemetry rings + horizon guide wings
        if (showTelemetryRings) {
            val rOuter = 62f * u
            val rInner = 46f * u
            val ringCy = h * 0.52f
            val wingColor = tokens.outlineVariant.copy(alpha = 0.32f)
            drawLine(
                color = wingColor,
                start = Offset(14f * u, ringCy),
                end = Offset((cx - rOuter - 8f * u).coerceAtLeast(14f * u), ringCy),
                strokeWidth = 1.dp.toPx(),
                pathEffect = wingDash,
            )
            drawLine(
                color = wingColor,
                start = Offset((cx + rOuter + 8f * u).coerceAtMost(w - 14f * u), ringCy),
                end = Offset(w - 14f * u, ringCy),
                strokeWidth = 1.dp.toPx(),
                pathEffect = wingDash,
            )
            rotate(degrees = if (inspection) 0f else cwAngle, pivot = Offset(cx, ringCy)) {
                drawCircle(
                    color = tokens.outlineVariant.copy(alpha = (0.36f + telemetryRingAlphaBoost).coerceAtMost(0.75f)),
                    radius = rOuter,
                    center = Offset(cx, ringCy),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = outerDash),
                )
            }
            rotate(degrees = if (inspection) 0f else ccwAngle, pivot = Offset(cx, ringCy)) {
                drawCircle(
                    color = tokens.outlineVariant.copy(alpha = (0.28f + telemetryRingAlphaBoost * 0.8f).coerceAtMost(0.65f)),
                    radius = rInner,
                    center = Offset(cx, ringCy),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = innerDash),
                )
            }
        }

        // Acoustic magnetic-unlock pulse radiating from clasp center
        val claspCy = h * 0.72f
        if (waveT in 0.01f..0.99f && !inspection) {
            val ringRadius = (10f + 54f * waveT) * u
            drawCircle(
                color = tokens.onSurface.copy(alpha = 0.24f * (1f - waveT)),
                radius = ringRadius,
                center = Offset(cx, claspCy),
                style = Stroke(width = (1.6f * (1f - waveT * 0.5f)).dp.toPx()),
            )
        }

        val liveFloatL = if (unsnapT > 0.85f && !inspection) floatL * unsnapT else 0f
        val liveFloatR = if (unsnapT > 0.85f && !inspection) floatR * unsnapT else 0f

        drawNeckband3dAssembly(
            cx = cx,
            h = h,
            u = u,
            faceScaleX = faceScaleX,
            unsnapT = unsnapT,
            floatL = liveFloatL,
            floatR = liveFloatR,
            isDark = isDark,
            isConnected = isConnected,
            ledAlpha = liveLed,
            statusLedColor = statusLedColor,
            mat = mat,
            tokens = tokens,
        )
    }
}

private fun DrawScope.drawNeckband3dAssembly(
    cx: Float,
    h: Float,
    u: Float,
    faceScaleX: Float,
    unsnapT: Float,
    floatL: Float,
    floatR: Float,
    isDark: Boolean,
    isConnected: Boolean,
    ledAlpha: Float,
    statusLedColor: Color,
    mat: CaseMaterialPalette,
    tokens: NothingSurfaceTokens,
) {
    // Soft floor shadow directly beneath collar & clasp
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(mat.shadowColor.copy(alpha = 0.42f), Color.Transparent),
            center = Offset(cx, h * 0.88f),
            radius = 56f * u,
        ),
        topLeft = Offset(cx - 56f * u, h * 0.81f),
        size = Size(112f * u, 16f * u),
    )

    // U-shaped collar geometry sweeping gracefully across upper-mid stage
    val tipHalfW = (50f + 3f * unsnapT) * u * faceScaleX
    val collarTipY = h * 0.57f - 1.5f * u * unsnapT
    val crownY = h * 0.14f
    val shoulderW = (62f + 3f * unsnapT) * u * faceScaleX
    val leftTip = Offset(cx - tipHalfW, collarTipY)
    val rightTip = Offset(cx + tipHalfW, collarTipY)

    val collarPath = Path().apply {
        moveTo(leftTip.x, leftTip.y)
        cubicTo(
            cx - shoulderW, h * 0.34f,
            cx - 34f * u * faceScaleX, crownY,
            cx, crownY,
        )
        cubicTo(
            cx + 34f * u * faceScaleX, crownY,
            cx + shoulderW, h * 0.34f,
            rightTip.x, rightTip.y,
        )
    }

    // 1. Collar drop edge shadow & matte elastomer body
    drawPath(
        path = collarPath,
        color = mat.seamDark.copy(alpha = 0.55f),
        style = Stroke(width = 11.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = collarPath,
        brush = Brush.verticalGradient(
            colors = listOf(mat.shellLight, mat.shellMid, mat.shellDark),
            startY = crownY,
            endY = collarTipY,
        ),
        style = Stroke(width = 9.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // 2. Brushed-metal rear spine sleeve at top center of collar
    val spinePath = Path().apply {
        moveTo(cx - 18f * u * faceScaleX, crownY + 2.2f * u)
        cubicTo(
            cx - 7f * u * faceScaleX, crownY,
            cx + 7f * u * faceScaleX, crownY,
            cx + 18f * u * faceScaleX, crownY + 2.2f * u,
        )
    }
    drawPath(
        path = spinePath,
        brush = Brush.horizontalGradient(
            colors = listOf(mat.metalDark, mat.metalBright, mat.metalDark),
            startX = cx - 18f * u * faceScaleX,
            endX = cx + 18f * u * faceScaleX,
        ),
        style = Stroke(width = 9.8f * u, cap = StrokeCap.Butt),
    )

    // Specular ridge along top of collar
    val collarSpec = Path().apply {
        moveTo(cx - 46f * u * faceScaleX, h * 0.45f)
        cubicTo(
            cx - 32f * u * faceScaleX, crownY + 1.5f * u,
            cx + 32f * u * faceScaleX, crownY + 1.5f * u,
            cx + 46f * u * faceScaleX, h * 0.45f,
        )
    }
    drawPath(
        path = collarSpec,
        color = mat.shellHighlight.copy(alpha = 0.52f),
        style = Stroke(width = 1.6f * u, cap = StrokeCap.Round),
    )

    // 3. Left & Right Inline Control Pods extending down-inward from collar tips
    val podLenX = 11.5f * u * faceScaleX
    val podLenY = 17.5f * u
    val leftPodEnd = Offset(leftTip.x + podLenX, leftTip.y + podLenY)
    val rightPodEnd = Offset(rightTip.x - podLenX, rightTip.y + podLenY)

    fun drawControlPod(start: Offset, end: Offset, isRightPod: Boolean) {
        drawLine(
            color = mat.seamDark.copy(alpha = 0.65f),
            start = start,
            end = end,
            strokeWidth = 8.4f * u,
            cap = StrokeCap.Round,
        )
        drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(mat.shellLight, mat.shellMid, mat.shellDark),
                startY = start.y,
                endY = end.y,
            ),
            start = start,
            end = end,
            strokeWidth = 7.2f * u,
            cap = StrokeCap.Round,
        )
        // Subtle metallic transition collar ring where pod meets silicone band
        val ringCenter = Offset(
            lerpFloat(start.x, end.x, 0.22f),
            lerpFloat(start.y, end.y, 0.22f),
        )
        drawCircle(
            color = mat.metalMid,
            radius = 3.9f * u,
            center = ringCenter,
        )
        if (isRightPod) {
            // Tactile CMF / Nothing control button ridge + Signal Red accent dot + Status LED
            val btnCenter = Offset(lerpFloat(start.x, end.x, 0.56f), lerpFloat(start.y, end.y, 0.56f))
            drawCircle(
                color = mat.cavityDeep,
                radius = 2.6f * u,
                center = btnCenter,
            )
            drawCircle(
                color = tokens.nothingRed.copy(alpha = 0.92f),
                radius = 1.5f * u,
                center = btnCenter,
            )
            val ledPos = Offset(lerpFloat(start.x, end.x, 0.80f), lerpFloat(start.y, end.y, 0.80f))
            if (isConnected) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(statusLedColor.copy(alpha = 0.55f * ledAlpha), Color.Transparent),
                        center = ledPos,
                        radius = 6f * u,
                    ),
                    radius = 6f * u,
                    center = ledPos,
                )
            }
            drawCircle(
                color = statusLedColor.copy(alpha = ledAlpha),
                radius = 1.45f * u,
                center = ledPos,
            )
        } else {
            // Left pod subtle inline battery module groove
            val groovePos = Offset(lerpFloat(start.x, end.x, 0.62f), lerpFloat(start.y, end.y, 0.62f))
            drawCircle(color = mat.rimSubtle, radius = 1.4f * u, center = groovePos)
        }
    }

    drawControlPod(leftTip, leftPodEnd, isRightPod = false)
    drawControlPod(rightTip, rightPodEnd, isRightPod = true)

    // 4. Magnetic Earbuds positions: snapped tightly together at center (unsnapT=0) -> separated wings (unsnapT=1)
    val claspCy = h * 0.72f
    val budXOffset = lerpFloat(7.8f * u, 28.5f * u, unsnapT) * faceScaleX
    val leftBudCenter = Offset(cx - budXOffset, claspCy - 3.5f * u * unsnapT + floatL * u)
    val rightBudCenter = Offset(cx + budXOffset, claspCy - 3.5f * u * unsnapT + floatR * u)
    val budTiltDeg = lerpFloat(16f, 5f, unsnapT)

    // 5. Dynamic cubic Bézier flex wires from pods to earbud strain-relief boots
    val leftWireEnd = Offset(leftBudCenter.x - 4.5f * u, leftBudCenter.y + 5.5f * u)
    val rightWireEnd = Offset(rightBudCenter.x + 4.5f * u, rightBudCenter.y + 5.5f * u)

    val wireL = Path().apply {
        moveTo(leftPodEnd.x, leftPodEnd.y)
        cubicTo(
            leftPodEnd.x - 10f * u * faceScaleX, leftPodEnd.y + 18f * u,
            leftWireEnd.x - (16f - 6f * unsnapT) * u * faceScaleX, leftWireEnd.y + 10f * u,
            leftWireEnd.x, leftWireEnd.y,
        )
    }
    val wireR = Path().apply {
        moveTo(rightPodEnd.x, rightPodEnd.y)
        cubicTo(
            rightPodEnd.x + 10f * u * faceScaleX, rightPodEnd.y + 18f * u,
            rightWireEnd.x + (16f - 6f * unsnapT) * u * faceScaleX, rightWireEnd.y + 10f * u,
            rightWireEnd.x, rightWireEnd.y,
        )
    }
    for (wire in listOf(wireL, wireR)) {
        drawPath(path = wire, color = mat.cavityDeep.copy(alpha = 0.65f), style = Stroke(width = 2.8f * u, cap = StrokeCap.Round))
        drawPath(path = wire, color = mat.shellDark, style = Stroke(width = 1.9f * u, cap = StrokeCap.Round))
        drawPath(path = wire, color = mat.rimSubtle.copy(alpha = 0.45f), style = Stroke(width = 0.6f * u, cap = StrokeCap.Round))
    }

    // Center magnetic snap glint when clasped together
    if (unsnapT < 0.18f) {
        val snapAlpha = (1f - unsnapT / 0.18f).coerceIn(0f, 1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mat.metalBright.copy(alpha = 0.38f * snapAlpha), Color.Transparent),
                center = Offset(cx, claspCy),
                radius = 12f * u,
            ),
            radius = 12f * u,
            center = Offset(cx, claspCy),
        )
    }

    // 6. Left & Right 3D Magnetic Earbuds
    drawMagneticNeckbandBud3d(
        center = leftBudCenter,
        u = u,
        isLeft = true,
        tiltDegrees = budTiltDeg,
        isDark = isDark,
        ledAlpha = ledAlpha,
        mat = mat,
        tokens = tokens,
    )
    drawMagneticNeckbandBud3d(
        center = rightBudCenter,
        u = u,
        isLeft = false,
        tiltDegrees = -budTiltDeg,
        isDark = isDark,
        ledAlpha = ledAlpha,
        mat = mat,
        tokens = tokens,
    )
}

private fun DrawScope.drawMagneticNeckbandBud3d(
    center: Offset,
    u: Float,
    isLeft: Boolean,
    tiltDegrees: Float,
    isDark: Boolean,
    ledAlpha: Float,
    mat: CaseMaterialPalette,
    tokens: NothingSurfaceTokens,
) {
    // When isLeft = true, magnetic rear clasp faces RIGHT (+1f toward center); nozzle points OUTWARD (-1f).
    val inwardDir = if (isLeft) 1f else -1f
    val outwardDir = -inwardDir

    val ceramicLight = if (isDark) Color(0xFF343438) else Color(0xFFF6F6F6)
    val ceramicMid = if (isDark) Color(0xFF1E1E22) else Color(0xFFE3E3E6)
    val ceramicShadow = if (isDark) Color(0xFF0A0A0C) else Color(0xFFBFBFC4)
    val tipLight = if (isDark) Color(0xFF2B2B30) else Color(0xFFEAEAEF)
    val tipDark = if (isDark) Color(0xFF0A0A0C) else Color(0xFFB0B0B6)
    val rimSpec = if (isDark) Color(0xBBFFFFFF) else Color(0xE8FFFFFF)
    val accentDot = (if (isLeft) tokens.onSurface else tokens.nothingRed).copy(alpha = ledAlpha)

    rotate(degrees = tiltDegrees, pivot = center) {
        // 1. Outward angled silicone eartip & acoustic nozzle
        val tipCenter = Offset(center.x + outwardDir * 10.5f * u, center.y - 3.5f * u)
        drawLine(
            color = ceramicShadow,
            start = Offset(center.x + outwardDir * 4.2f * u, center.y - 1.5f * u),
            end = tipCenter,
            strokeWidth = 5.2f * u,
            cap = StrokeCap.Round,
        )
        rotate(degrees = outwardDir * 24f, pivot = tipCenter) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(tipLight, tipDark),
                    center = Offset(tipCenter.x - outwardDir * 1.4f * u, tipCenter.y - 2.0f * u),
                    radius = 7.5f * u,
                ),
                topLeft = Offset(tipCenter.x - 4.4f * u, tipCenter.y - 6.2f * u),
                size = Size(8.8f * u, 12.4f * u),
            )
            drawOval(
                color = rimSpec.copy(alpha = 0.34f),
                topLeft = Offset(tipCenter.x - 4.1f * u, tipCenter.y - 5.9f * u),
                size = Size(8.2f * u, 11.8f * u),
                style = Stroke(width = 0.7f * u),
            )
            drawOval(
                color = Color.Black.copy(alpha = 0.65f),
                topLeft = Offset(tipCenter.x + outwardDir * 0.9f * u - 1.8f * u, tipCenter.y - 3.0f * u),
                size = Size(3.6f * u, 6.0f * u),
            )
        }

        // 2. Sculpted acoustic barrel housing
        val housingCenter = Offset(center.x + inwardDir * 0.4f * u, center.y - 0.5f * u)
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(ceramicLight, ceramicMid, ceramicShadow),
                center = Offset(housingCenter.x - 2.2f * u, housingCenter.y - 2.8f * u),
                radius = 11.5f * u,
            ),
            topLeft = Offset(housingCenter.x - 8.4f * u, housingCenter.y - 8.0f * u),
            size = Size(16.8f * u, 16.0f * u),
        )
        drawOval(
            color = rimSpec.copy(alpha = 0.42f),
            topLeft = Offset(housingCenter.x - 8.4f * u, housingCenter.y - 8.0f * u),
            size = Size(16.8f * u, 16.0f * u),
            style = Stroke(width = 0.8f * u),
        )

        // 3. Brushed-metal inward magnetic clasp plate (clicks face-to-face at center!)
        val claspFaceCenter = Offset(housingCenter.x + inwardDir * 4.4f * u, housingCenter.y)
        drawOval(
            brush = Brush.verticalGradient(
                colors = listOf(mat.metalBright, mat.metalMid, mat.metalDark),
                startY = claspFaceCenter.y - 6.8f * u,
                endY = claspFaceCenter.y + 6.8f * u,
            ),
            topLeft = Offset(claspFaceCenter.x - 3.4f * u, claspFaceCenter.y - 6.8f * u),
            size = Size(6.8f * u, 13.6f * u),
        )
        drawOval(
            color = rimSpec.copy(alpha = 0.55f),
            topLeft = Offset(claspFaceCenter.x - 3.4f * u, claspFaceCenter.y - 6.8f * u),
            size = Size(6.8f * u, 13.6f * u),
            style = Stroke(width = 0.75f * u),
        )

        // L (white) / R (Nothing Red) micro dot on bud shell
        drawCircle(
            color = accentDot,
            radius = 1.45f * u,
            center = Offset(housingCenter.x - inwardDir * 1.2f * u, housingCenter.y - 3.6f * u),
        )

        // Strain-relief stem boot at bottom-outer edge for cable anchor
        drawCircle(
            color = mat.shellDark,
            radius = 2.1f * u,
            center = Offset(center.x + outwardDir * 4.2f * u, center.y + 5.2f * u),
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 240)
@Composable
private fun NothingNeckbandSnappedDarkPreview() {
    OpenBudsTheme(darkTheme = true) {
        val tokens = rememberNothingSurfaceTokens()
        Surface(color = tokens.surfaceLow, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NothingNeckbandStage(
                    tokens = tokens,
                    height = 164.dp,
                    isConnected = false,
                    keepClosed = true,
                    previewProgress = 0f,
                )
                Text(
                    text = "NECKBAND · MAGNETIC CLASP SNAPPED",
                    style = LocalType.current.monoLabel,
                    color = tokens.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 240)
@Composable
private fun NothingNeckbandActiveLightPreview() {
    OpenBudsTheme(darkTheme = false) {
        val tokens = rememberNothingSurfaceTokens()
        Surface(color = tokens.surfaceLow, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NothingNeckbandStage(
                    tokens = tokens,
                    height = 164.dp,
                    isConnected = true,
                    keepClosed = false,
                    previewProgress = 1f,
                )
                Text(
                    text = "NECKBAND · UNSNAPPED ACTIVE",
                    style = LocalType.current.monoLabel,
                    color = tokens.onSurfaceVariant,
                )
            }
        }
    }
}
