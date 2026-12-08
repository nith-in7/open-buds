// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.bluetooth.DeviceActionResult
import org.openbuds.app.bluetooth.PairedEarbudItem
import org.openbuds.app.service.CallAncSettings
import org.openbuds.app.ui.motion.HeroCardBoundsTransform
import org.openbuds.app.ui.motion.NothingCaseOpenStage
import org.openbuds.app.ui.motion.NothingNeckbandStage
import org.openbuds.app.ui.motion.resolveDockState
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.MonoFont
import org.openbuds.app.ui.theme.SansFont
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture
import org.openbuds.protocol.UiFormFactor
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

enum class BudSide(val label: String) {
    LEFT("LEFT"),
    RIGHT("RIGHT"),
}

/**
 * 1. Hardware Showcase & 3-Column Battery Telemetry matching openbuds_device_controls.html.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun HardwareShowcaseCard(
    state: EarbudState,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    isDisconnecting: Boolean = false,
    onDisconnectAnimationFinished: (() -> Unit)? = null,
    skipIntroSpin: Boolean = false,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val type = LocalType.current
    val inspection = LocalInspectionMode.current
    val infinite = rememberInfiniteTransition(label = "hwShowcase")

    // Subtle Studio Camera Push-In & telemetry ring highlight when handoff skips redundant re-spin
    val cameraPushIn = remember { Animatable(if (skipIntroSpin && !inspection) 0.94f else 1f) }
    val ringBoost = remember { Animatable(if (skipIntroSpin && !inspection) 0f else 0.14f) }
    LaunchedEffect(skipIntroSpin) {
        if (!inspection && skipIntroSpin) {
            cameraPushIn.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 440, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            )
        }
    }
    LaunchedEffect(skipIntroSpin) {
        if (!inspection && skipIntroSpin) {
            ringBoost.animateTo(
                targetValue = 0.18f,
                animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing),
            )
        }
    }

    val stageSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "hero-3d-stage"),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = HeroCardBoundsTransform,
            )
        }
    } else {
        Modifier
    }

    val cwAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
        label = "radarCw",
    )
    val ccwAngle by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "radarCcw",
    )
    val floatLeft by infinite.animateFloat(
        initialValue = -2.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "budFloatL",
    )
    val floatRight by infinite.animateFloat(
        initialValue = 2.5f,
        targetValue = -2.5f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "budFloatR",
    )
    val ledAlpha by infinite.animateFloat(
        initialValue = 0.48f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ledBreathe",
    )

    val isSingleUnit = state.formFactor == UiFormFactor.NECKBAND ||
        state.formFactor == UiFormFactor.OVER_EAR
    val hasSplitBattery = !isSingleUnit && (
        state.battery.left.percent != null ||
            state.battery.right.percent != null ||
            state.battery.case.percent != null
        )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            DotMatrixBackdrop(tokens.dotMatrixTint)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "HARDWARE TELEMETRY",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )
                    Text(
                        text = if (isSingleUnit) "STEREO AUDIO" else "TWS · STEREO",
                        style = type.monoLabel,
                        color = tokens.onSurfaceVariant,
                    )
                }

                // Hardware Stage: 3D Neckband Magnetic Stage, Concentric Headset Stage, or 3D TWS Case-Open
                if (state.formFactor == UiFormFactor.NECKBAND) {
                    var replayTick by remember { mutableIntStateOf(0) }
                    val showcaseHaptics = rememberNothingHaptics()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    showcaseHaptics.tick()
                                    replayTick++
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NothingNeckbandStage(
                            tokens = tokens,
                            modifier = stageSharedModifier.graphicsLayer {
                                val s = cameraPushIn.value
                                scaleX = s
                                scaleY = s
                            },
                            height = 168.dp,
                            replayKey = state.deviceName to replayTick,
                            isConnected = state.connected && !isDisconnecting,
                            keepClosed = !state.connected && !isDisconnecting,
                            showTelemetryRings = true,
                            startSettled = skipIntroSpin && replayTick == 0,
                            telemetryRingAlphaBoost = ringBoost.value,
                            reverse = isDisconnecting,
                            onReverseFinished = onDisconnectAnimationFinished,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "NECKBAND COLLAR",
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                            )
                            Text(
                                text = when {
                                    isDisconnecting -> "MAGNETIC SNAP..."
                                    state.connected -> "UNSNAPPED · ACTIVE"
                                    else -> "CLASPED · STANDBY"
                                },
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                            )
                        }
                    }
                } else if (isSingleUnit) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val outerDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 10f), 0f) }
                        val innerDash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
                        val wingDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f) }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val rOuter = 54.dp.toPx()
                            val rInner = 39.dp.toPx()
                            val wingColor = tokens.outlineVariant.copy(alpha = 0.45f)

                            drawLine(
                                color = wingColor,
                                start = Offset(24.dp.toPx(), cy),
                                end = Offset(cx - rOuter - 8.dp.toPx(), cy),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = wingDash,
                            )
                            drawLine(
                                color = wingColor,
                                start = Offset(cx + rOuter + 8.dp.toPx(), cy),
                                end = Offset(size.width - 24.dp.toPx(), cy),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = wingDash,
                            )

                            rotate(degrees = if (inspection) 0f else cwAngle, pivot = Offset(cx, cy)) {
                                drawCircle(
                                    color = tokens.outlineVariant.copy(alpha = 0.55f),
                                    radius = rOuter,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = 1.dp.toPx(), pathEffect = outerDash),
                                )
                            }
                            rotate(degrees = if (inspection) 0f else ccwAngle, pivot = Offset(cx, cy)) {
                                drawCircle(
                                    color = tokens.outlineVariant.copy(alpha = 0.55f),
                                    radius = rInner,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = 1.dp.toPx(), pathEffect = innerDash),
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HardwareArtworkIcon(
                                kind = HeroArtworkKind.HEADPHONES,
                                tint = tokens.onSurface,
                                accent = tokens.nothingRed,
                                size = 64.dp,
                            )
                            Text(
                                text = if (state.formFactor == UiFormFactor.NECKBAND) "NECKBAND" else "HEADSET",
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    var replayTick by remember { mutableIntStateOf(0) }
                    val showcaseHaptics = rememberNothingHaptics()
                    val (leftInCase, rightInCase) = resolveDockState(state)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    showcaseHaptics.tick()
                                    replayTick++
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NothingCaseOpenStage(
                            tokens = tokens,
                            modifier = stageSharedModifier.graphicsLayer {
                                val s = cameraPushIn.value
                                scaleX = s
                                scaleY = s
                            },
                            height = 168.dp,
                            replayKey = state.deviceName to replayTick,
                            isConnected = state.connected && !isDisconnecting,
                            isChargingCase = state.battery.case.charging,
                            leftInCase = leftInCase,
                            rightInCase = rightInCase,
                            leftWorn = state.leftWorn,
                            rightWorn = state.rightWorn,
                            showTelemetryRings = true,
                            startSettled = skipIntroSpin && replayTick == 0,
                            telemetryRingAlphaBoost = ringBoost.value,
                            reverse = isDisconnecting,
                            onReverseFinished = onDisconnectAnimationFinished,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (leftInCase) "L · IN CASE" else "LEFT BUD",
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                            )
                            Text("CHARGING CASE", style = type.monoLabel, color = tokens.onSurfaceVariant)
                            Text(
                                text = if (rightInCase) "R · IN CASE" else "RIGHT BUD",
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 3-Column Battery Telemetry Grid (or Single Full-Width Battery Card)
                if (!hasSplitBattery) {
                    SegmentedBatteryCard(
                        label = "HEADSET BATTERY",
                        unit = state.battery.single,
                        isPrimaryActive = state.connected,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SegmentedBatteryCard(
                            label = "LEFT",
                            unit = state.battery.left,
                            isPrimaryActive = state.battery.left.percent != null,
                            tokens = tokens,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        SegmentedBatteryCard(
                            label = "CASE",
                            unit = state.battery.case,
                            isPrimaryActive = state.battery.case.charging,
                            tokens = tokens,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        SegmentedBatteryCard(
                            label = "RIGHT",
                            unit = state.battery.right,
                            isPrimaryActive = state.battery.right.percent != null,
                            tokens = tokens,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TwsEarbudIllustration(
    isLeft: Boolean,
    ledAlpha: Float,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 72.dp, height = 86.dp)) {
        val u = size.width / 72f
        val haloX = if (isLeft) 34f * u else 38f * u
        // Outer acoustic halo
        drawCircle(
            color = tokens.outlineVariant,
            radius = 24f * u,
            center = Offset(haloX, 34f * u),
            style = Stroke(width = 1f * u),
        )
        // Earbud stem
        val stemX = if (isLeft) 29f * u else 32f * u
        val lineX = if (isLeft) 34.5f * u else 37.5f * u
        drawRoundRect(
            color = tokens.surfaceContainer,
            topLeft = Offset(stemX, 42f * u),
            size = Size(11f * u, 32f * u),
            cornerRadius = CornerRadius(5.5f * u, 5.5f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(stemX, 42f * u),
            size = Size(11f * u, 32f * u),
            cornerRadius = CornerRadius(5.5f * u, 5.5f * u),
            style = Stroke(width = 1.5f * u),
        )
        drawLine(
            color = tokens.outline,
            start = Offset(lineX, 50f * u),
            end = Offset(lineX, 64f * u),
            strokeWidth = 1.5f * u,
            cap = StrokeCap.Round,
        )
        // Silicone tip
        val tipX = if (isLeft) 49f * u else 23f * u
        drawOval(
            color = tokens.surfaceLow,
            topLeft = Offset(tipX - 6f * u, 22f * u),
            size = Size(12f * u, 18f * u),
        )
        drawOval(
            color = tokens.onSurfaceVariant,
            topLeft = Offset(tipX - 6f * u, 22f * u),
            size = Size(12f * u, 18f * u),
            style = Stroke(width = 1.2f * u),
        )
        // Earbud head capsule
        val headLeft = if (isLeft) 18f * u else 20f * u
        drawRoundRect(
            color = tokens.surfaceHigh,
            topLeft = Offset(headLeft, 14f * u),
            size = Size(34f * u, 32f * u),
            cornerRadius = CornerRadius(16f * u, 16f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(headLeft, 14f * u),
            size = Size(34f * u, 32f * u),
            cornerRadius = CornerRadius(16f * u, 16f * u),
            style = Stroke(width = 1.5f * u),
        )
        // Touch sensor LED + mic dot
        val sensorX = if (isLeft) 32f * u else 40f * u
        drawCircle(
            color = tokens.nothingRed.copy(alpha = ledAlpha),
            radius = 3f * u,
            center = Offset(sensorX, 30f * u),
        )
        drawCircle(
            color = tokens.onSurface,
            radius = 1.3f * u,
            center = Offset(lineX, 69f * u),
        )
    }
}

@Composable
private fun TwsCaseIllustration(
    ledColor: Color,
    ledAlpha: Float,
    tokens: NothingSurfaceTokens,
) {
    Canvas(modifier = Modifier.size(width = 90.dp, height = 86.dp)) {
        val u = size.width / 92f
        // Case outer shell
        drawRoundRect(
            color = tokens.surfaceContainer,
            topLeft = Offset(12f * u, 16f * u),
            size = Size(68f * u, 58f * u),
            cornerRadius = CornerRadius(18f * u, 18f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(12f * u, 16f * u),
            size = Size(68f * u, 58f * u),
            cornerRadius = CornerRadius(18f * u, 18f * u),
            style = Stroke(width = 1.5f * u),
        )
        // Transparent lid window accent
        drawRoundRect(
            color = tokens.surfaceLow,
            topLeft = Offset(20f * u, 24f * u),
            size = Size(52f * u, 22f * u),
            cornerRadius = CornerRadius(10f * u, 10f * u),
        )
        drawRoundRect(
            color = tokens.outlineVariant,
            topLeft = Offset(20f * u, 24f * u),
            size = Size(52f * u, 22f * u),
            cornerRadius = CornerRadius(10f * u, 10f * u),
            style = Stroke(width = 1f * u),
        )
        // Hinge magnet bar
        drawRoundRect(
            color = tokens.outlineVariant,
            topLeft = Offset(34f * u, 31f * u),
            size = Size(24f * u, 4f * u),
            cornerRadius = CornerRadius(2f * u, 2f * u),
        )
        // Lid seam
        drawLine(
            color = tokens.statusInactive,
            start = Offset(12f * u, 49f * u),
            end = Offset(80f * u, 49f * u),
            strokeWidth = 1.2f * u,
        )
        // Status LED
        drawCircle(
            color = ledColor.copy(alpha = ledAlpha),
            radius = 2.8f * u,
            center = Offset(46f * u, 59f * u),
        )
        // USB-C port tick
        drawRoundRect(
            color = tokens.outline,
            topLeft = Offset(39f * u, 72f * u),
            size = Size(14f * u, 2.5f * u),
            cornerRadius = CornerRadius(1.25f * u, 1.25f * u),
        )
    }
}

@Composable
private fun SegmentedBatteryCard(
    label: String,
    unit: BatteryUnit,
    isPrimaryActive: Boolean,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
) {
    val type = LocalType.current
    val pct = unit.percent
    val dotStatusColor = when {
        unit.charging -> tokens.nothingRed
        isPrimaryActive && pct != null && pct <= 20 -> tokens.nothingRed
        isPrimaryActive -> tokens.statusActive
        else -> tokens.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotStatusColor, CircleShape),
                )
            }

            Text(
                text = if (pct != null) "$pct%" else "N/A",
                fontFamily = DotoFont,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                color = if (pct != null) tokens.onSurface else tokens.onSurfaceVariant,
                style = type.dotTitle.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )

            // 10-dot segmented LED progress bar with Nothing Red tip dot
            val activeDots = ((pct ?: 0) / 10f).roundToInt().coerceIn(0, 10)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            ) {
                val dots = 10
                val radius = 2.6.dp.toPx()
                val step = (size.width - radius * 2f) / (dots - 1)
                for (i in 0 until dots) {
                    val c = when {
                        pct == null -> tokens.surfaceHigh
                        pct <= 20 && i < activeDots -> tokens.nothingRed
                        i == activeDots - 1 && activeDots > 0 -> tokens.nothingRed
                        i < activeDots -> tokens.onSurface
                        else -> tokens.surfaceHigh
                    }
                    drawCircle(
                        color = c,
                        radius = radius,
                        center = Offset(radius + i * step, size.height / 2f),
                    )
                }
            }
        }
    }
}

/**
 * 2. Noise Control card with animated cancellation wave visualizer and segmented capsule control.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcousticNoiseControlCard(
    state: EarbudState,
    tokens: NothingSurfaceTokens,
    onAction: (ProtocolAction) -> Unit,
) {
    val type = LocalType.current
    val haptics = rememberNothingHaptics()
    val inspection = LocalInspectionMode.current

    val modeLabel = when (state.noiseMode) {
        NoiseMode.OFF -> "OFF"
        NoiseMode.ANC -> "ANC"
        NoiseMode.TRANSPARENCY -> "TRANS"
    }
    val statusDotColor = when (state.noiseMode) {
        NoiseMode.OFF -> tokens.statusInactive
        NoiseMode.ANC -> tokens.nothingRed
        NoiseMode.TRANSPARENCY -> tokens.statusActive
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "NOISE CONTROL",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                    color = tokens.onSurfaceVariant,
                )
                Surface(
                    shape = CircleShape,
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusDotColor, CircleShape),
                        )
                        Text(
                            text = modeLabel,
                            style = type.monoLabel,
                            color = tokens.onSurface,
                        )
                    }
                }
            }

            // Animated Acoustic Cancellation Visualizer
            AcousticWaveVisualizer(
                noiseMode = state.noiseMode,
                inspection = inspection,
                tokens = tokens,
            )

            // Segmented Pill Control (OFF / ANC / TRANS)
            val modes = buildList {
                add(NoiseMode.OFF to "OFF")
                if (state.capabilities.hasAnc) add(NoiseMode.ANC to "ANC")
                if (state.capabilities.hasTransparency) add(NoiseMode.TRANSPARENCY to "TRANS")
            }

            Surface(
                shape = CircleShape,
                color = tokens.surfaceContainer,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    modes.forEach { (mode, label) ->
                        val active = state.noiseMode == mode
                        val bg by animateColorAsState(
                            targetValue = if (active) tokens.nothingRed else Color.Transparent,
                            animationSpec = tween(durationMillis = 100),
                            label = "ancPillBg",
                        )
                        val fg = if (active) tokens.onPrimaryContainer else tokens.onSurfaceVariant
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(bg)
                                .clickable {
                                    haptics.click()
                                    onAction(ProtocolAction.SetNoiseMode(mode))
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = label, style = type.monoLabel, color = fg)
                        }
                    }
                }
            }

            if (state.noiseMode == NoiseMode.ANC && state.capabilities.supportedAncSubModes.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.capabilities.supportedAncSubModes.forEach { sub ->
                        ChipButton(
                            label = sub.label,
                            selected = state.ancSubMode == sub,
                            onClick = {
                                haptics.tick()
                                onAction(ProtocolAction.SetNoiseMode(NoiseMode.ANC, subMode = sub))
                            },
                        )
                    }
                }
            }

            if (state.noiseMode == NoiseMode.ANC && state.capabilities.maxAncLevel > 0) {
                var ancDraft by remember(state.ancLevel) { mutableFloatStateOf(state.ancLevel.toFloat()) }
                val ancDisplayLevel = ancDraft.roundToInt().coerceIn(0, state.capabilities.maxAncLevel)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "ANC LEVEL",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "$ancDisplayLevel/${state.capabilities.maxAncLevel}",
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onSurface,
                        )
                    }
                    Slider(
                        value = ancDraft,
                        onValueChange = { next ->
                            if (next.roundToInt() != ancDraft.roundToInt()) haptics.tick()
                            ancDraft = next
                        },
                        onValueChangeFinished = {
                            val snapped = ancDraft.roundToInt().coerceIn(0, state.capabilities.maxAncLevel)
                            ancDraft = snapped.toFloat()
                            onAction(ProtocolAction.SetNoiseMode(NoiseMode.ANC, level = snapped))
                        },
                        valueRange = 0f..state.capabilities.maxAncLevel.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.nothingRed,
                            activeTrackColor = tokens.nothingRed,
                            inactiveTrackColor = tokens.surfaceHigh,
                        ),
                    )
                }
            }

            if (state.noiseMode == NoiseMode.TRANSPARENCY && state.capabilities.maxTransparencyLevel > 0) {
                var transDraft by remember(state.transparencyLevel) {
                    mutableFloatStateOf(state.transparencyLevel.toFloat())
                }
                val transDisplayLevel = transDraft.roundToInt().coerceIn(0, state.capabilities.maxTransparencyLevel)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "TRANSPARENCY LEVEL",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "$transDisplayLevel/${state.capabilities.maxTransparencyLevel}",
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onSurface,
                        )
                    }
                    Slider(
                        value = transDraft,
                        onValueChange = { next ->
                            if (next.roundToInt() != transDraft.roundToInt()) haptics.tick()
                            transDraft = next
                        },
                        onValueChangeFinished = {
                            val snapped = transDraft.roundToInt().coerceIn(0, state.capabilities.maxTransparencyLevel)
                            transDraft = snapped.toFloat()
                            onAction(ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY, level = snapped))
                        },
                        valueRange = 0f..state.capabilities.maxTransparencyLevel.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.nothingRed,
                            activeTrackColor = tokens.nothingRed,
                            inactiveTrackColor = tokens.surfaceHigh,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun AcousticWaveVisualizer(
    noiseMode: NoiseMode,
    inspection: Boolean,
    tokens: NothingSurfaceTokens,
) {
    val infinite = rememberInfiniteTransition(label = "ancVisualizer")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase",
    )
    val barPulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "barPulse",
    )

    val ampTarget = when (noiseMode) {
        NoiseMode.OFF -> 0.0f
        NoiseMode.ANC -> 0.30f
        NoiseMode.TRANSPARENCY -> 0.85f
    }
    val amp by animateFloatAsState(
        targetValue = ampTarget,
        animationSpec = tween(durationMillis = 200),
        label = "waveAmp",
    )
    val strokeColor by animateColorAsState(
        targetValue = when (noiseMode) {
            NoiseMode.OFF -> tokens.statusInactive
            NoiseMode.ANC -> tokens.nothingRed
            NoiseMode.TRANSPARENCY -> tokens.onSurface
        },
        animationSpec = tween(durationMillis = 150),
        label = "waveStroke",
    )

    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp),
            ) {
                val midY = size.height / 2f
                drawLine(
                    color = tokens.outlineVariant,
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
                val path = Path()
                val steps = 48
                val maxAmp = (size.height * 0.4f) * amp
                val cycles = if (noiseMode == NoiseMode.TRANSPARENCY) 5f else 3f
                val activePhase = if (inspection || noiseMode == NoiseMode.OFF) 0f else phase
                for (i in 0..steps) {
                    val x = (size.width / steps) * i
                    val t = i.toFloat() / steps
                    val env = sin(t * PI).toFloat()
                    val y = midY + sin(t * cycles * 2f * PI.toFloat() + activePhase) * maxAmp * env
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // 4 pulsing equalizer bars on the right
            val barsAlpha = if (noiseMode == NoiseMode.OFF) 0.25f else 1f
            val baseHeights = remember { listOf(8f, 16f, 12f, 8f) }
            Row(
                modifier = Modifier
                    .height(20.dp)
                    .alpha(barsAlpha),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                baseHeights.forEachIndexed { idx, baseDp ->
                    val scale = if (inspection || noiseMode == NoiseMode.OFF) {
                        1f
                    } else {
                        0.65f + 0.5f * ((sin(barPulse + idx * 0.9f) + 1f) / 2f)
                    }
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height((baseDp * scale).dp)
                            .clip(CircleShape)
                            .background(tokens.nothingRed, CircleShape),
                    )
                }
            }
        }
    }
}

/**
 * 3. Quick Switches card with Nothing OS pill switches & hairline dividers.
 */
@Immutable
internal data class QuickSwitchSpec(
    val title: String,
    val subtitle: String,
    val checked: Boolean,
    val onToggle: (Boolean) -> Unit,
)

@Composable
internal fun QuickSwitchesCard(
    switches: List<QuickSwitchSpec>,
    tokens: NothingSurfaceTokens,
    title: String = "SENSOR CONTROLS",
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                fontFamily = MonoFont,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                letterSpacing = 1.4.sp,
                color = tokens.onSurfaceVariant,
            )

            switches.forEachIndexed { idx, item ->
                NothingPillSwitchRow(
                    title = item.title,
                    subtitle = item.subtitle,
                    checked = item.checked,
                    tokens = tokens,
                    onCheckedChange = item.onToggle,
                )
                if (idx < switches.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = tokens.outlineVariant)
                }
            }
        }
    }
}

@Composable
internal fun NothingPillSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tokens: NothingSurfaceTokens,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = rememberNothingHaptics()
    val trackColor by animateColorAsState(
        targetValue = if (checked) tokens.nothingRed else tokens.surfaceHigh,
        animationSpec = tween(durationMillis = 100),
        label = "switchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = tween(durationMillis = 100),
        label = "switchThumb",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.48f)
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.click()
                    onCheckedChange(next)
                },
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontFamily = SansFont,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                color = tokens.onSurface,
            )
            Text(
                text = subtitle,
                fontFamily = SansFont,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = tokens.onSurfaceVariant,
            )
        }

        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(CircleShape)
                .background(trackColor, CircleShape)
                .padding(4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = thumbOffset.toPx() }
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White, CircleShape),
            )
        }
    }
}

/**
 * 4. Dual-Bud Side-by-Side Touch Matrix from openbuds_cockpit_dial_controls.html.
 * Only renders gestures actually supported by the active earbud driver.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CockpitTouchMapCard(
    state: EarbudState,
    tokens: NothingSurfaceTokens,
    onAction: (ProtocolAction) -> Unit,
) {
    val type = LocalType.current
    val haptics = rememberNothingHaptics()
    val allGestures = state.capabilities.supportedTouchGestures
    val leftGestures = remember(allGestures) { allGestures.filter { it.isLeftSide() } }
    val rightGestures = remember(allGestures) { allGestures.filter { !it.isLeftSide() } }

    var activeSide by remember(leftGestures, rightGestures) {
        mutableStateOf(if (leftGestures.isNotEmpty()) BudSide.LEFT else BudSide.RIGHT)
    }
    val activeSideGestures = if (activeSide == BudSide.LEFT) leftGestures else rightGestures
    var selectedGesture by remember(activeSideGestures) {
        mutableStateOf(activeSideGestures.firstOrNull())
    }
    if (selectedGesture !in activeSideGestures) {
        selectedGesture = activeSideGestures.firstOrNull()
    }

    var leftRippleTick by remember { mutableIntStateOf(0) }
    var rightRippleTick by remember { mutableIntStateOf(0) }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            DotMatrixBackdrop(tokens.dotMatrixTint)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header: TOUCH MAP | [red dot] LEFT BUD
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "TOUCH MAP",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tokens.nothingRed, CircleShape),
                        )
                        Text(
                            text = "${activeSide.label} BUD",
                            style = type.monoLabel,
                            color = tokens.onSurface,
                        )
                    }
                }

                // Step 1: Visual Dual-Bud Touch Zone Selector (BudTouchHotspotGlyph + L/LEFT, R/RIGHT)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (leftGestures.isNotEmpty()) {
                        DualBudSelectorButton(
                            letter = "L",
                            label = "LEFT",
                            selected = activeSide == BudSide.LEFT,
                            rippleTick = leftRippleTick,
                            tokens = tokens,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptics.tick()
                                activeSide = BudSide.LEFT
                                leftRippleTick++
                            },
                        )
                    }
                    if (rightGestures.isNotEmpty()) {
                        DualBudSelectorButton(
                            letter = "R",
                            label = "RIGHT",
                            selected = activeSide == BudSide.RIGHT,
                            rippleTick = rightRippleTick,
                            tokens = tokens,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptics.tick()
                                activeSide = BudSide.RIGHT
                                rightRippleTick++
                            },
                        )
                    }
                }

                // Step 2: Visual Tap-Pattern Cards (1× / 2× / 3× + TapPatternDotsGlyph + Mapped Icon & Label)
                if (activeSideGestures.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        activeSideGestures.forEach { gesture ->
                            val isGestureSelected = gesture == selectedGesture
                            val currentAction = state.touchMappings[gesture] ?: TouchAction.NONE
                            val borderColor by animateColorAsState(
                                targetValue = if (isGestureSelected) tokens.nothingRed else tokens.outlineVariant,
                                animationSpec = tween(durationMillis = 100),
                                label = "gestureBorder",
                            )
                            val dotCount = when (gesture) {
                                TouchGesture.SINGLE_LEFT, TouchGesture.SINGLE_RIGHT -> 1
                                TouchGesture.DOUBLE_LEFT, TouchGesture.DOUBLE_RIGHT -> 2
                                TouchGesture.TRIPLE_LEFT, TouchGesture.TRIPLE_RIGHT -> 3
                                TouchGesture.LONG_PRESS_LEFT, TouchGesture.LONG_PRESS_RIGHT -> 1
                            }
                            val isHold = gesture == TouchGesture.LONG_PRESS_LEFT ||
                                gesture == TouchGesture.LONG_PRESS_RIGHT
                            val fgColor = if (isGestureSelected) tokens.onSurface else tokens.onSurfaceVariant

                            Surface(
                                onClick = {
                                    haptics.tick()
                                    selectedGesture = gesture
                                },
                                shape = RoundedCornerShape(16.dp),
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, borderColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = gesture.shortBadge(),
                                            fontFamily = DotoFont,
                                            fontSize = 16.sp,
                                            lineHeight = 20.sp,
                                            color = tokens.onSurface,
                                            style = type.dotTitle.copy(fontFeatureSettings = "tnum"),
                                        )
                                        TapPatternDotsGlyph(
                                            dotCount = dotCount,
                                            active = isGestureSelected,
                                            tokens = tokens,
                                            isHold = isHold,
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = currentAction.glyphIcon(),
                                            contentDescription = null,
                                            tint = fgColor,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = currentAction.shortGlyphLabel(),
                                            style = type.monoLabel,
                                            color = fgColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 3: 3-Column Icon + Label Action Selector Grid
                val activeTarget = selectedGesture
                if (activeTarget != null && state.capabilities.supportedTouchActions.isNotEmpty()) {
                    val mappedAction = state.touchMappings[activeTarget] ?: TouchAction.NONE
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "SET ACTION · ${activeSide.label} ${activeTarget.fullTapTitle()}",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val actionRows = state.capabilities.supportedTouchActions.chunked(3)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            actionRows.forEach { rowActions ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    rowActions.forEach { action ->
                                        val active = action == mappedAction
                                        val isOff = action == TouchAction.NONE
                                        val tileBg by animateColorAsState(
                                            targetValue = if (active) tokens.nothingRed else tokens.surfaceContainer,
                                            animationSpec = tween(durationMillis = 100),
                                            label = "chipBg",
                                        )
                                        val tileBorder = if (active) tokens.nothingRed else tokens.outlineVariant
                                        val tileFg = when {
                                            active -> tokens.onPrimaryContainer
                                            isOff -> tokens.onSurfaceVariant
                                            else -> tokens.onSurface
                                        }

                                        Surface(
                                            onClick = {
                                                haptics.click()
                                                if (activeSide == BudSide.LEFT) leftRippleTick++ else rightRippleTick++
                                                onAction(ProtocolAction.SetTouchMapping(activeTarget, action))
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            color = tileBg,
                                            border = BorderStroke(1.dp, tileBorder),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = action.glyphIcon(),
                                                    contentDescription = action.label,
                                                    tint = tileFg,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Text(
                                                    text = action.shortGlyphLabel(),
                                                    style = type.monoLabel,
                                                    color = tileFg,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    repeat(3 - rowActions.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DualBudSelectorButton(
    letter: String,
    label: String,
    selected: Boolean,
    rippleTick: Int,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val type = LocalType.current
    val borderColor by animateColorAsState(
        targetValue = if (selected) tokens.nothingRed else tokens.outlineVariant,
        animationSpec = tween(durationMillis = 100),
        label = "dualBudBorder",
    )

    val rippleProgress = remember { Animatable(1f) }
    LaunchedEffect(rippleTick) {
        if (rippleTick > 0) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 650, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            )
        }
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                BudTouchHotspotGlyph(
                    active = selected,
                    tokens = tokens,
                    width = 32.dp,
                    height = 36.dp,
                )
                if (rippleProgress.value < 0.99f) {
                    Canvas(modifier = Modifier.size(width = 32.dp, height = 36.dp)) {
                        val p = rippleProgress.value
                        val center = Offset(size.width / 2f, size.height * (12f / 36f))
                        drawCircle(
                            color = tokens.nothingRed.copy(alpha = (1f - p) * 0.85f),
                            radius = (6f + 10f * p) * (size.width / 32f),
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = letter,
                    fontFamily = DotoFont,
                    fontSize = 18.sp,
                    lineHeight = 20.sp,
                    color = tokens.onSurface,
                )
                Text(
                    text = label,
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun TouchGesture.isLeftSide(): Boolean = when (this) {
    TouchGesture.SINGLE_LEFT,
    TouchGesture.DOUBLE_LEFT,
    TouchGesture.TRIPLE_LEFT,
    TouchGesture.LONG_PRESS_LEFT,
    -> true
    TouchGesture.SINGLE_RIGHT,
    TouchGesture.DOUBLE_RIGHT,
    TouchGesture.TRIPLE_RIGHT,
    TouchGesture.LONG_PRESS_RIGHT,
    -> false
}

private fun TouchGesture.shortBadge(): String = when (this) {
    TouchGesture.SINGLE_LEFT, TouchGesture.SINGLE_RIGHT -> "1×"
    TouchGesture.DOUBLE_LEFT, TouchGesture.DOUBLE_RIGHT -> "2×"
    TouchGesture.TRIPLE_LEFT, TouchGesture.TRIPLE_RIGHT -> "3×"
    TouchGesture.LONG_PRESS_LEFT, TouchGesture.LONG_PRESS_RIGHT -> "HOLD"
}

private fun TouchGesture.shortKindName(): String = when (this) {
    TouchGesture.SINGLE_LEFT, TouchGesture.SINGLE_RIGHT -> "SINGLE"
    TouchGesture.DOUBLE_LEFT, TouchGesture.DOUBLE_RIGHT -> "DOUBLE"
    TouchGesture.TRIPLE_LEFT, TouchGesture.TRIPLE_RIGHT -> "TRIPLE"
    TouchGesture.LONG_PRESS_LEFT, TouchGesture.LONG_PRESS_RIGHT -> "PRESS"
}

private fun TouchGesture.fullTapTitle(): String = when (this) {
    TouchGesture.SINGLE_LEFT, TouchGesture.SINGLE_RIGHT -> "1× SINGLE TAP"
    TouchGesture.DOUBLE_LEFT, TouchGesture.DOUBLE_RIGHT -> "2× DOUBLE TAP"
    TouchGesture.TRIPLE_LEFT, TouchGesture.TRIPLE_RIGHT -> "3× TRIPLE TAP"
    TouchGesture.LONG_PRESS_LEFT, TouchGesture.LONG_PRESS_RIGHT -> "LONG PRESS"
}

private fun TouchAction.shortCode(): String = when (this) {
    TouchAction.NONE -> "OFF"
    TouchAction.PLAY_PAUSE -> "PLAY"
    TouchAction.PLAY -> "PLAY"
    TouchAction.PAUSE -> "PAUSE"
    TouchAction.NEXT_TRACK -> "NEXT"
    TouchAction.PREV_TRACK -> "PREV"
    TouchAction.VOLUME_UP -> "VOL+"
    TouchAction.VOLUME_DOWN -> "VOL-"
    TouchAction.VOICE_ASSISTANT -> "VOICE"
    TouchAction.NOISE_CONTROL -> "ANC"
    TouchAction.SPEAK_THRU -> "THRU"
    TouchAction.LOW_LATENCY -> "GAME"
    TouchAction.SPATIAL_AUDIO -> "3D"
    TouchAction.CALLBACK -> "CALL"
}

private fun TouchAction.pillLabel(): String = when (this) {
    TouchAction.NONE -> "DISABLED"
    TouchAction.PLAY_PAUSE -> "PLAY / PAUSE"
    TouchAction.PLAY -> "PLAY"
    TouchAction.PAUSE -> "PAUSE"
    TouchAction.NEXT_TRACK -> "NEXT TRACK"
    TouchAction.PREV_TRACK -> "PREV TRACK"
    TouchAction.VOLUME_UP -> "VOL UP"
    TouchAction.VOLUME_DOWN -> "VOL DOWN"
    TouchAction.VOICE_ASSISTANT -> "VOICE ASST"
    TouchAction.NOISE_CONTROL -> "ANC"
    TouchAction.SPEAK_THRU -> "SPEAK THRU"
    TouchAction.LOW_LATENCY -> "GAME MODE"
    TouchAction.SPATIAL_AUDIO -> "SPATIAL"
    TouchAction.CALLBACK -> "CALLBACK"
}

/**
 * Find My Earbuds 2-column sonar ping cards matching openbuds_device_controls HTML.
 */
@Composable
internal fun FindMyBudsCard(
    formFactor: UiFormFactor,
    hasNativeFind: Boolean,
    isRinging: Boolean,
    tokens: NothingSurfaceTokens,
    onFindStart: (Boolean, Boolean) -> Unit,
    onFindStop: () -> Unit,
) {
    val type = LocalType.current
    val isSingleUnit = formFactor == UiFormFactor.NECKBAND || formFactor == UiFormFactor.OVER_EAR
    var ringingTarget by remember { mutableStateOf<BudSide?>(null) }

    LaunchedEffect(isRinging) {
        if (!isRinging) ringingTarget = null
    }

    val infinite = rememberInfiniteTransition(label = "sonarPing")
    val ring1 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ping1",
    )
    val ring2 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, delayMillis = 450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ping2",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            DotMatrixBackdrop(tokens.dotMatrixTint)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isSingleUnit) "FIND MY HEADSET" else "FIND MY EARBUDS",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )
                    Surface(
                        shape = CircleShape,
                        color = tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                    ) {
                        Text(
                            text = if (hasNativeFind) "CHIME" else "3.2 KHZ TONE",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                Text(
                    text = if (hasNativeFind) {
                        "Emit your headset's built-in locator chime to find misplaced hardware."
                    } else {
                        "Emit a high-frequency locator ping to locate misplaced earbuds nearby."
                    },
                    style = type.bodySmall,
                    color = tokens.onSurfaceVariant,
                )

                if (isSingleUnit) {
                    SonarPingCard(
                        ctaLabel = if (isRinging) "RINGING..." else "RING HEADSET",
                        isRinging = isRinging,
                        isLeftIcon = true,
                        ring1Progress = ring1,
                        ring2Progress = ring2,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (isRinging) {
                                ringingTarget = null
                                onFindStop()
                            } else {
                                ringingTarget = BudSide.LEFT
                                onFindStart(true, true)
                            }
                        },
                    )
                } else {
                    val leftActive = isRinging && (ringingTarget == BudSide.LEFT || ringingTarget == null)
                    val rightActive = isRinging && ringingTarget == BudSide.RIGHT
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SonarPingCard(
                            ctaLabel = if (leftActive) "RINGING..." else "RING LEFT",
                            isRinging = leftActive,
                            isLeftIcon = true,
                            ring1Progress = ring1,
                            ring2Progress = ring2,
                            tokens = tokens,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = {
                                if (leftActive) {
                                    ringingTarget = null
                                    onFindStop()
                                } else {
                                    ringingTarget = BudSide.LEFT
                                    onFindStart(true, false)
                                }
                            },
                        )
                        SonarPingCard(
                            ctaLabel = if (rightActive) "RINGING..." else "RING RIGHT",
                            isRinging = rightActive,
                            isLeftIcon = false,
                            ring1Progress = ring1,
                            ring2Progress = ring2,
                            tokens = tokens,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = {
                                if (rightActive) {
                                    ringingTarget = null
                                    onFindStop()
                                } else {
                                    ringingTarget = BudSide.RIGHT
                                    onFindStart(false, true)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SonarPingCard(
    ctaLabel: String,
    isRinging: Boolean,
    isLeftIcon: Boolean,
    ring1Progress: Float,
    ring2Progress: Float,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val type = LocalType.current
    val inspection = LocalInspectionMode.current
    val cardBorder by animateColorAsState(
        targetValue = if (isRinging) tokens.nothingRed else tokens.outlineVariant,
        animationSpec = tween(durationMillis = 100),
        label = "pingCardBorder",
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(modifier = Modifier.size(56.dp)) {
                val u = size.width / 56f
                val headCenter = Offset(28f * u, 22f * u)
                if (isRinging) {
                    val p1 = if (inspection) 0.45f else ring1Progress
                    val p2 = if (inspection) 0.78f else ring2Progress
                    drawCircle(
                        color = tokens.nothingRed.copy(alpha = (1f - p1) * 0.85f),
                        radius = (11f + 16f * p1) * u,
                        center = headCenter,
                        style = Stroke(width = 1.5f * u),
                    )
                    drawCircle(
                        color = tokens.onSurface.copy(alpha = (1f - p2) * 0.7f),
                        radius = (11f + 16f * p2) * u,
                        center = headCenter,
                        style = Stroke(width = 1f * u),
                    )
                }
                drawRoundRect(
                    color = tokens.surfaceLow,
                    topLeft = Offset(25f * u, 29f * u),
                    size = Size(6f * u, 16f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(25f * u, 29f * u),
                    size = Size(6f * u, 16f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = Stroke(width = 1.3f * u),
                )
                drawCircle(
                    color = if (tokens.isDark) tokens.surfaceHigh else tokens.surfaceLow,
                    radius = 9f * u,
                    center = headCenter,
                )
                drawCircle(
                    color = tokens.onSurface,
                    radius = 9f * u,
                    center = headCenter,
                    style = Stroke(width = 1.3f * u),
                )
                drawCircle(
                    color = tokens.nothingRed,
                    radius = 2.5f * u,
                    center = Offset((if (isLeftIcon) 26f else 30f) * u, 22f * u),
                )
            }

            Surface(
                shape = CircleShape,
                color = if (isRinging) tokens.nothingRed else tokens.surfaceHigh,
                border = BorderStroke(1.dp, if (isRinging) tokens.nothingRed else tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ctaLabel,
                        style = type.monoLabel,
                        color = if (isRinging) tokens.onPrimaryContainer else tokens.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Call Automation card for the CONTROLS tab with 5 discrete debounce delay pills.
 */
@Composable
internal fun CallNoiseControlCard(
    callSettings: CallAncSettings,
    callActive: Boolean = false,
    hasAnc: Boolean,
    hasTransparency: Boolean,
    tokens: NothingSurfaceTokens,
    onUpdateCallSettings: ((CallAncSettings) -> CallAncSettings) -> Unit,
) {
    val type = LocalType.current
    val haptics = rememberNothingHaptics()
    val delayPresets = remember { listOf(250L, 500L, 750L, 1000L, 1500L) }
    val statusText = when {
        callActive -> "ON-CALL ACTIVE"
        callSettings.enabled -> "ARMED"
        else -> "PAUSED"
    }
    val statusDotColor = when {
        callActive -> tokens.statusActive
        callSettings.enabled -> tokens.nothingRed
        else -> tokens.statusInactive
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CALL AUTOMATION",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                    color = tokens.onSurfaceVariant,
                )
                Surface(
                    shape = CircleShape,
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusDotColor, CircleShape),
                        )
                        Text(
                            text = statusText,
                            style = type.monoLabel,
                            color = tokens.onSurface,
                        )
                    }
                }
            }

            NothingPillSwitchRow(
                title = "Auto-Switch During Calls",
                subtitle = "Detects cellular & VoIP calls automatically",
                checked = callSettings.enabled,
                tokens = tokens,
                onCheckedChange = { enabled -> onUpdateCallSettings { it.copy(enabled = enabled) } },
            )

            HorizontalDivider(thickness = 1.dp, color = tokens.outlineVariant)

            NothingPillSwitchRow(
                title = "Restore After Call Ends",
                subtitle = "Reverts to previous noise control mode",
                checked = callSettings.restorePreviousOnEnd,
                tokens = tokens,
                onCheckedChange = { restore -> onUpdateCallSettings { it.copy(restorePreviousOnEnd = restore) } },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (callSettings.enabled) 1f else 0.48f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "MODE DURING CALL",
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                )
                Surface(
                    shape = CircleShape,
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val callModes = buildList {
                            if (hasAnc) add(NoiseMode.ANC to "ANC ON CALL")
                            if (hasTransparency) add(NoiseMode.TRANSPARENCY to "TRANSPARENCY")
                        }
                        callModes.forEach { (mode, label) ->
                            val active = callSettings.targetModeDuringCall == mode
                            val pillBg by animateColorAsState(
                                targetValue = if (active) tokens.nothingRed else Color.Transparent,
                                animationSpec = tween(durationMillis = 120),
                                label = "callModePillBg",
                            )
                            val pillFg by animateColorAsState(
                                targetValue = if (active) tokens.onPrimaryContainer else tokens.onSurfaceVariant,
                                animationSpec = tween(durationMillis = 120),
                                label = "callModePillFg",
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(pillBg, CircleShape)
                                    .clickable(enabled = callSettings.enabled) {
                                        haptics.click()
                                        onUpdateCallSettings { it.copy(targetModeDuringCall = mode) }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = type.monoLabel,
                                    color = pillFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.surfaceContainer,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "CALL SWITCH DELAY",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "${callSettings.debounceMs} MS",
                            fontFamily = DotoFont,
                            fontSize = 16.sp,
                            color = tokens.onSurface,
                            style = type.dotTitle.copy(fontFeatureSettings = "tnum"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        delayPresets.forEach { ms ->
                            val selected = callSettings.debounceMs == ms
                            Surface(
                                onClick = {
                                    haptics.tick()
                                    onUpdateCallSettings { it.copy(debounceMs = ms) }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) tokens.nothingRed else tokens.surfaceHigh,
                                border = BorderStroke(1.dp, if (selected) tokens.nothingRed else tokens.outlineVariant),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "$ms",
                                        style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                                        color = if (selected) tokens.onPrimaryContainer else tokens.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Unified Device Management & Telemetry bottom sheet accessible from both Home (`ConnectScreen`)
 * and Device (`HomeScreen`), providing device rename, MAC/codec info, theme switch, BT disconnect,
 * system Bluetooth settings jump, and unpair/forget confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeviceManageSheet(
    displayName: String,
    deviceAddress: String?,
    pairedItem: PairedEarbudItem?,
    liveState: EarbudState?,
    tokens: NothingSurfaceTokens,
    darkTheme: Boolean? = null,
    onToggleTheme: ((Boolean) -> Unit)? = null,
    onRenameDevice: ((String, String) -> DeviceActionResult)? = null,
    onDisconnectAudio: ((String, (DeviceActionResult) -> Unit) -> Unit)? = null,
    onUnpairDevice: ((String) -> DeviceActionResult)? = null,
    onOpenDriverPicker: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val type = LocalType.current
    val context = LocalContext.current
    val haptics = rememberNothingHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val canManageBt = deviceAddress != null &&
        deviceAddress != "DEMO" &&
        !deviceAddress.equals("virtual", ignoreCase = true)

    var nameDraft by remember(deviceAddress, displayName) { mutableStateOf(displayName) }
    var editingName by remember(deviceAddress) { mutableStateOf(false) }
    var confirmUnpair by remember(deviceAddress) { mutableStateOf(false) }
    var actionFeedback by remember(deviceAddress) { mutableStateOf<String?>(null) }
    var showBtSettingsShortcut by remember(deviceAddress) { mutableStateOf(false) }

    val openBtSettings = {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surfaceLow,
        contentColor = tokens.onSurface,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (canManageBt) "DEVICE MANAGEMENT" else "DEVICE TELEMETRY",
                        style = type.monoLabel,
                        color = tokens.onSurface,
                    )
                    if (pairedItem?.isCustomAlias == true && pairedItem.hardwareName != pairedItem.name) {
                        Text(
                            text = "HARDWARE: ${pairedItem.hardwareName.uppercase()}",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = tokens.surfaceHigh,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = tokens.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Rename section (Bluetooth bonded devices only)
            if (canManageBt && onRenameDevice != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("DEVICE NAME", style = type.monoLabel, color = tokens.onSurfaceVariant)
                                Text(
                                    text = displayName,
                                    style = type.bodySmall,
                                    color = tokens.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!editingName) {
                                Surface(
                                    onClick = {
                                        haptics.tick()
                                        nameDraft = displayName
                                        editingName = true
                                    },
                                    shape = CircleShape,
                                    color = tokens.surfaceHigh,
                                    border = BorderStroke(1.dp, tokens.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Rename",
                                            tint = tokens.onSurface,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text("RENAME", style = type.monoLabel, color = tokens.onSurface)
                                    }
                                }
                            }
                        }

                        if (editingName) {
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { if (it.length <= 48) nameDraft = it },
                                singleLine = true,
                                label = { Text("Display Name") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = tokens.onSurface,
                                    unfocusedTextColor = tokens.onSurface,
                                    focusedBorderColor = tokens.nothingRed,
                                    unfocusedBorderColor = tokens.outlineVariant,
                                    focusedLabelColor = tokens.nothingRed,
                                    unfocusedLabelColor = tokens.onSurfaceVariant,
                                    cursorColor = tokens.nothingRed,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    onClick = {
                                        haptics.tick()
                                        val res = onRenameDevice(deviceAddress, nameDraft)
                                        actionFeedback = res.message
                                        showBtSettingsShortcut = res.openBluetoothSettings
                                        editingName = false
                                    },
                                    shape = CircleShape,
                                    color = tokens.nothingRed,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 9.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = tokens.onPrimaryContainer,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text("SAVE", style = type.monoLabel, color = tokens.onPrimaryContainer)
                                    }
                                }
                                if (pairedItem?.isCustomAlias == true) {
                                    Surface(
                                        onClick = {
                                            haptics.tick()
                                            val res = onRenameDevice(deviceAddress, "")
                                            nameDraft = pairedItem.hardwareName
                                            actionFeedback = res.message
                                            showBtSettingsShortcut = false
                                            editingName = false
                                        },
                                        shape = CircleShape,
                                        color = tokens.surfaceHigh,
                                        border = BorderStroke(1.dp, tokens.outlineVariant),
                                    ) {
                                        Text(
                                            text = "RESET",
                                            style = type.monoLabel,
                                            color = tokens.onSurface,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                        )
                                    }
                                }
                                Surface(
                                    onClick = { editingName = false },
                                    shape = CircleShape,
                                    color = tokens.surfaceHigh,
                                    border = BorderStroke(1.dp, tokens.outlineVariant),
                                ) {
                                    Text(
                                        text = "CANCEL",
                                        style = type.monoLabel,
                                        color = tokens.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Hardware Telemetry + Live Codec & Copyable MAC
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.surfaceContainer,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DeviceDetailRow(
                        label = "MODEL",
                        value = liveState?.modelName?.ifEmpty { displayName }
                            ?: pairedItem?.hardwareName
                            ?: displayName,
                        tokens = tokens,
                    )
                    DeviceDetailRow(
                        label = "BRAND",
                        value = liveState?.brand ?: pairedItem?.brandLabel ?: "Bluetooth Audio",
                        tokens = tokens,
                    )
                    if (canManageBt) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    cm?.setPrimaryClip(ClipData.newPlainText("Bluetooth MAC", deviceAddress))
                                    haptics.tick()
                                    actionFeedback = "Copied MAC address $deviceAddress"
                                    showBtSettingsShortcut = false
                                },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "MAC ADDRESS", style = type.monoLabel, color = tokens.onSurfaceVariant)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = deviceAddress,
                                    style = type.bodySmall,
                                    color = tokens.onSurface,
                                    maxLines = 1,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy MAC",
                                    tint = tokens.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    pairedItem?.codecSummary?.let { codec ->
                        DeviceDetailRow("AUDIO CODEC", codec, tokens)
                    }
                    if (pairedItem != null && pairedItem.activeProfiles.isNotEmpty()) {
                        DeviceDetailRow("PROFILES", pairedItem.activeProfiles.joinToString(" · "), tokens)
                    }
                    if (liveState != null) {
                        DeviceDetailRow("FIRMWARE", liveState.firmware.ifEmpty { "Unknown / Read-only" }, tokens)
                    }
                    DeviceDetailRow(
                        label = "DRIVER",
                        value = liveState?.protocolName ?: pairedItem?.brandLabel ?: "Standard",
                        tokens = tokens,
                    )
                }
            }

            // Optional Appearance toggle
            if (darkTheme != null && onToggleTheme != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        NothingPillSwitchRow(
                            title = "OLED Dark Theme",
                            subtitle = "Switch between Nothing OLED Dark and Crisp Light",
                            checked = darkTheme,
                            tokens = tokens,
                            onCheckedChange = onToggleTheme,
                        )
                    }
                }
            }

            // Feedback banner (rename result, copy confirmation, or BT settings prompt)
            if (actionFeedback != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.surfaceHigh,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = actionFeedback ?: "",
                            style = type.bodySmall,
                            color = tokens.onSurface,
                        )
                        if (showBtSettingsShortcut) {
                            Surface(
                                onClick = { openBtSettings() },
                                shape = CircleShape,
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        tint = tokens.onSurface,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text("OPEN BLUETOOTH SETTINGS", style = type.monoLabel, color = tokens.onSurface)
                                }
                            }
                        }
                    }
                }
            }

            // Bluetooth actions (Change Driver, System Settings, Disconnect Audio, Unpair/Forget)
            if (canManageBt) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onOpenDriverPicker != null) {
                            Surface(
                                onClick = {
                                    haptics.tick()
                                    onDismiss()
                                    onOpenDriverPicker()
                                },
                                shape = CircleShape,
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = tokens.onSurface,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("DRIVER", style = type.monoLabel, color = tokens.onSurface)
                                }
                            }
                        }
                        Surface(
                            onClick = {
                                haptics.tick()
                                openBtSettings()
                            },
                            shape = CircleShape,
                            color = tokens.surfaceContainer,
                            border = BorderStroke(1.dp, tokens.outlineVariant),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = tokens.onSurface,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("BT SETTINGS", style = type.monoLabel, color = tokens.onSurface)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (pairedItem?.isConnected == true && onDisconnectAudio != null) {
                            Surface(
                                onClick = {
                                    haptics.tick()
                                    onDisconnectAudio(deviceAddress) { res ->
                                        actionFeedback = res.message
                                        showBtSettingsShortcut = res.openBluetoothSettings
                                        if (res.succeeded) onDismiss()
                                    }
                                },
                                shape = CircleShape,
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BluetoothDisabled,
                                        contentDescription = null,
                                        tint = tokens.onSurface,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("DISCONNECT BT", style = type.monoLabel, color = tokens.onSurface)
                                }
                            }
                        }

                        if (onUnpairDevice != null && !confirmUnpair) {
                            Surface(
                                onClick = {
                                    haptics.tick()
                                    confirmUnpair = true
                                },
                                shape = CircleShape,
                                color = tokens.nothingRed.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, tokens.nothingRed.copy(alpha = 0.65f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = tokens.nothingRed,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("UNPAIR / FORGET", style = type.monoLabel, color = tokens.nothingRed)
                                }
                            }
                        }
                    }

                    if (confirmUnpair && onUnpairDevice != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = tokens.nothingRed.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, tokens.nothingRed),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Forget \"$displayName\"? You'll need to put the headset back in pairing mode to pair again.",
                                    style = type.bodySmall,
                                    color = tokens.onSurface,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        onClick = {
                                            haptics.tick()
                                            val res = onUnpairDevice(deviceAddress)
                                            confirmUnpair = false
                                            if (res.succeeded) {
                                                onDismiss()
                                            } else {
                                                actionFeedback = res.message
                                                showBtSettingsShortcut = res.openBluetoothSettings
                                            }
                                        },
                                        shape = CircleShape,
                                        color = tokens.nothingRed,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("CONFIRM FORGET", style = type.monoLabel, color = tokens.onPrimaryContainer)
                                        }
                                    }
                                    Surface(
                                        onClick = { confirmUnpair = false },
                                        shape = CircleShape,
                                        color = tokens.surfaceContainer,
                                        border = BorderStroke(1.dp, tokens.outlineVariant),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("CANCEL", style = type.monoLabel, color = tokens.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean device info + management + appearance sheet triggered from the HomeScreen header.
 */
@Composable
internal fun DeviceInfoThemeSheet(
    state: EarbudState,
    deviceAddress: String? = null,
    pairedItem: PairedEarbudItem? = null,
    darkTheme: Boolean,
    tokens: NothingSurfaceTokens,
    onToggleTheme: (Boolean) -> Unit,
    onRenameDevice: ((String, String) -> DeviceActionResult)? = null,
    onDisconnectAudio: ((String, (DeviceActionResult) -> Unit) -> Unit)? = null,
    onUnpairDevice: ((String) -> DeviceActionResult)? = null,
    onDismiss: () -> Unit,
) {
    DeviceManageSheet(
        displayName = state.deviceName.ifEmpty { state.modelName }.ifEmpty { "EARBUDS" },
        deviceAddress = deviceAddress,
        pairedItem = pairedItem,
        liveState = state,
        tokens = tokens,
        darkTheme = darkTheme,
        onToggleTheme = onToggleTheme,
        onRenameDevice = onRenameDevice,
        onDisconnectAudio = onDisconnectAudio,
        onUnpairDevice = onUnpairDevice,
        onDismiss = onDismiss,
    )
}

/**
 * Shared Playback Sleep Timer card (`OFF / 15M / 30M / 45M / 60M / CUSTOM`) used across
 * [org.openbuds.app.ui.screens.SoundScreen] and [org.openbuds.app.ui.screens.PreferencesScreen].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerCard(
    remainingSeconds: Int?,
    selectedMinutes: Int?,
    tokens: NothingSurfaceTokens,
    onStartTimer: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = LocalType.current
    val haptics = rememberNothingHaptics()
    val presetMinutes = listOf(15, 30, 45, 60)
    val isCustomActive = remainingSeconds != null &&
        selectedMinutes != null &&
        selectedMinutes !in presetMinutes

    var showCustomInput by remember { mutableStateOf(false) }
    var customDraft by remember(selectedMinutes) {
        val initial = if (selectedMinutes != null && selectedMinutes !in presetMinutes) {
            selectedMinutes.toString()
        } else {
            "20"
        }
        mutableStateOf(initial)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "SLEEP TIMER · AUTO-PAUSE",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                    color = tokens.onSurfaceVariant,
                )
                if (remainingSeconds != null) {
                    Text(
                        text = "%d:%02d".format(remainingSeconds / 60, remainingSeconds % 60),
                        style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                        color = tokens.nothingRed,
                    )
                }
            }
            Text(
                text = "Automatically pauses music or video playback when the countdown finishes.",
                style = type.bodySmall,
                color = tokens.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val presets = listOf(0 to "OFF", 15 to "15M", 30 to "30M", 45 to "45M", 60 to "60M")
                presets.forEach { (mins, label) ->
                    val active = (mins == 0 && remainingSeconds == null) ||
                        (mins > 0 && selectedMinutes == mins && remainingSeconds != null)
                    val bgColor by animateColorAsState(
                        targetValue = if (active) tokens.nothingRed else tokens.surfaceContainer,
                        animationSpec = tween(150),
                        label = "sleepChipBg",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (active) tokens.nothingRed else tokens.outlineVariant,
                        animationSpec = tween(150),
                        label = "sleepChipBorder",
                    )
                    Surface(
                        onClick = {
                            haptics.tick()
                            showCustomInput = false
                            if (mins == 0) onCancelTimer() else onStartTimer(mins)
                        },
                        shape = CircleShape,
                        color = bgColor,
                        border = BorderStroke(1.dp, borderColor),
                    ) {
                        Text(
                            text = label,
                            style = type.monoLabel,
                            color = if (active) tokens.onPrimaryContainer else tokens.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                val customSelected = showCustomInput || isCustomActive
                val customBg by animateColorAsState(
                    targetValue = if (isCustomActive) tokens.nothingRed else if (showCustomInput) tokens.surfaceHigh else tokens.surfaceContainer,
                    animationSpec = tween(150),
                    label = "sleepCustomBg",
                )
                val customBorder by animateColorAsState(
                    targetValue = if (customSelected) tokens.nothingRed else tokens.outlineVariant,
                    animationSpec = tween(150),
                    label = "sleepCustomBorder",
                )
                Surface(
                    onClick = {
                        haptics.tick()
                        showCustomInput = !showCustomInput
                    },
                    shape = CircleShape,
                    color = customBg,
                    border = BorderStroke(1.dp, customBorder),
                ) {
                    Text(
                        text = if (isCustomActive) "CUSTOM · ${selectedMinutes}M" else "CUSTOM",
                        style = type.monoLabel,
                        color = if (isCustomActive) tokens.onPrimaryContainer else tokens.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            if (showCustomInput) {
                val parsedMins = customDraft.toIntOrNull()?.coerceIn(1, 480)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            haptics.tick()
                            val current = customDraft.toIntOrNull() ?: 20
                            customDraft = (current - 5).coerceIn(1, 480).toString()
                        },
                        shape = CircleShape,
                        color = tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                    ) {
                        Text(
                            text = "-5M",
                            style = type.monoLabel,
                            color = tokens.onSurface,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        )
                    }

                    OutlinedTextField(
                        value = customDraft,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(3)
                            customDraft = digits
                        },
                        singleLine = true,
                        label = { Text("Minutes (1-480)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = tokens.onSurface,
                            unfocusedTextColor = tokens.onSurface,
                            focusedBorderColor = tokens.nothingRed,
                            unfocusedBorderColor = tokens.outlineVariant,
                            focusedLabelColor = tokens.nothingRed,
                            unfocusedLabelColor = tokens.onSurfaceVariant,
                            cursorColor = tokens.nothingRed,
                        ),
                        modifier = Modifier.weight(1f),
                    )

                    Surface(
                        onClick = {
                            haptics.tick()
                            val current = customDraft.toIntOrNull() ?: 20
                            customDraft = (current + 5).coerceIn(1, 480).toString()
                        },
                        shape = CircleShape,
                        color = tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                    ) {
                        Text(
                            text = "+5M",
                            style = type.monoLabel,
                            color = tokens.onSurface,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        )
                    }

                    Surface(
                        onClick = {
                            val mins = parsedMins ?: return@Surface
                            haptics.tick()
                            onStartTimer(mins)
                            showCustomInput = false
                        },
                        shape = CircleShape,
                        color = if (parsedMins != null) tokens.nothingRed else tokens.surfaceContainer,
                        border = BorderStroke(1.dp, if (parsedMins != null) tokens.nothingRed else tokens.outlineVariant),
                    ) {
                        Text(
                            text = "SET",
                            style = type.monoLabel,
                            color = if (parsedMins != null) tokens.onPrimaryContainer else tokens.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceDetailRow(
    label: String,
    value: String,
    tokens: NothingSurfaceTokens,
) {
    val type = LocalType.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = type.monoLabel, color = tokens.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = type.bodySmall,
            color = tokens.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
