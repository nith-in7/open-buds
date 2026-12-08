// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.TouchAction

/**
 * Custom inline-vector Hardware & Touch Glyph Kit matching openbuds_icon_hardware_glyph_kit.html.
 */

/**
 * Earbud Touch Hotspot vector glyph (viewBox 32x36):
 * dashed Nothing Red target ring when active, stem + acoustic head + center touch sensor dot.
 */
@Composable
fun BudTouchHotspotGlyph(
    active: Boolean,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    width: Dp = 32.dp,
    height: Dp = 36.dp,
) {
    val ringDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f) }
    Canvas(modifier = modifier.size(width = width, height = height)) {
        val sx = size.width / 32f
        val sy = size.height / 36f
        val u = minOf(sx, sy)

        if (active) {
            drawCircle(
                color = tokens.nothingRed,
                radius = 10f * u,
                center = Offset(16f * sx, 12f * sy),
                style = Stroke(width = 1.0f * u, pathEffect = ringDash),
            )
        }
        // Stem
        drawRoundRect(
            color = tokens.surfaceLow,
            topLeft = Offset(13f * sx, 16f * sy),
            size = Size(6f * sx, 15f * sy),
            cornerRadius = CornerRadius(3f * u, 3f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(13f * sx, 16f * sy),
            size = Size(6f * sx, 15f * sy),
            cornerRadius = CornerRadius(3f * u, 3f * u),
            style = Stroke(width = 1.4f * u),
        )
        // Acoustic Head
        drawCircle(
            color = if (tokens.isDark) tokens.surfaceHigh else tokens.surfaceLow,
            radius = 6.5f * u,
            center = Offset(16f * sx, 12f * sy),
        )
        drawCircle(
            color = tokens.onSurface,
            radius = 6.5f * u,
            center = Offset(16f * sx, 12f * sy),
            style = Stroke(width = 1.4f * u),
        )
        // Touch Hotspot Dot
        drawCircle(
            color = if (active) tokens.nothingRed else tokens.outline,
            radius = 2.5f * u,
            center = Offset(16f * sx, 12f * sy),
        )
    }
}

/**
 * TWS Case Open vector glyph (viewBox 36x36) from the Hardware Glyph Kit.
 */
@Composable
fun TwsCaseOpenGlyph(
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 36f
        // Open lid
        drawRoundRect(
            color = tokens.surfaceHigh,
            topLeft = Offset(7f * u, 6f * u),
            size = Size(22f * u, 9f * u),
            cornerRadius = CornerRadius(4f * u, 4f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(7f * u, 6f * u),
            size = Size(22f * u, 9f * u),
            cornerRadius = CornerRadius(4f * u, 4f * u),
            style = Stroke(width = 1.4f * u),
        )
        // Lower case shell
        drawRoundRect(
            color = tokens.surfaceLow,
            topLeft = Offset(7f * u, 16f * u),
            size = Size(22f * u, 14f * u),
            cornerRadius = CornerRadius(5f * u, 5f * u),
        )
        drawRoundRect(
            color = tokens.onSurface,
            topLeft = Offset(7f * u, 16f * u),
            size = Size(22f * u, 14f * u),
            cornerRadius = CornerRadius(5f * u, 5f * u),
            style = Stroke(width = 1.4f * u),
        )
        // Left & Right bud heads
        drawCircle(color = tokens.onSurface, radius = 2.2f * u, center = Offset(14f * u, 19f * u))
        drawCircle(color = tokens.onSurface, radius = 2.2f * u, center = Offset(22f * u, 19f * u))
        // Status LED
        drawCircle(color = tokens.nothingRed, radius = 1.5f * u, center = Offset(18f * u, 24f * u))
    }
}

/**
 * Over-Ear Headphones vector glyph (viewBox 36x36) from the Hardware Glyph Kit.
 */
@Composable
fun OverEarHeadphonesGlyph(
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 36f
        // Headband arch
        drawArc(
            color = tokens.onSurface,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(8f * u, 7f * u),
            size = Size(20f * u, 20f * u),
            style = Stroke(width = 1.8f * u, cap = StrokeCap.Round),
        )
        // Left & right ear cups
        for (x in listOf(5f, 25f)) {
            drawRoundRect(
                color = tokens.surfaceHigh,
                topLeft = Offset(x * u, 18f * u),
                size = Size(6f * u, 11f * u),
                cornerRadius = CornerRadius(3f * u, 3f * u),
            )
            drawRoundRect(
                color = tokens.onSurface,
                topLeft = Offset(x * u, 18f * u),
                size = Size(6f * u, 11f * u),
                cornerRadius = CornerRadius(3f * u, 3f * u),
                style = Stroke(width = 1.4f * u),
            )
        }
    }
}

/**
 * Tap Pattern Dots indicator (1×, 2×, 3× dots, or HOLD pill bar) matching openbuds_controls_tab.html.
 */
@Composable
fun TapPatternDotsGlyph(
    dotCount: Int,
    active: Boolean,
    tokens: NothingSurfaceTokens,
    modifier: Modifier = Modifier,
    isHold: Boolean = false,
) {
    val tint = if (active) tokens.nothingRed else tokens.onSurfaceVariant
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isHold) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(tint, CircleShape),
            )
        } else {
            repeat(dotCount.coerceIn(1, 3)) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(tint, CircleShape),
                )
            }
        }
    }
}

/**
 * Maps each TouchAction to its Material Symbols Rounded icon from the Stitch Icon & Glyph Kit.
 */
fun TouchAction.glyphIcon(): ImageVector = when (this) {
    TouchAction.NOISE_CONTROL -> Icons.Rounded.GraphicEq
    TouchAction.SPEAK_THRU -> Icons.Rounded.Hearing
    TouchAction.PLAY_PAUSE -> Icons.Rounded.PlayArrow
    TouchAction.PLAY -> Icons.Rounded.PlayArrow
    TouchAction.PAUSE -> Icons.Rounded.Pause
    TouchAction.NEXT_TRACK -> Icons.Rounded.SkipNext
    TouchAction.PREV_TRACK -> Icons.Rounded.SkipPrevious
    TouchAction.VOLUME_UP -> Icons.AutoMirrored.Rounded.VolumeUp
    TouchAction.VOLUME_DOWN -> Icons.AutoMirrored.Rounded.VolumeDown
    TouchAction.VOICE_ASSISTANT -> Icons.Rounded.Mic
    TouchAction.LOW_LATENCY -> Icons.Rounded.Speed
    TouchAction.SPATIAL_AUDIO -> Icons.Rounded.SpatialAudio
    TouchAction.CALLBACK -> Icons.Rounded.Call
    TouchAction.NONE -> Icons.Rounded.Block
}

/**
 * Concise uppercase label for 3-column action tiles and gesture cards.
 */
fun TouchAction.shortGlyphLabel(): String = when (this) {
    TouchAction.NOISE_CONTROL -> "ANC"
    TouchAction.SPEAK_THRU -> "AWARE"
    TouchAction.PLAY_PAUSE -> "PLAY"
    TouchAction.PLAY -> "PLAY"
    TouchAction.PAUSE -> "PAUSE"
    TouchAction.NEXT_TRACK -> "NEXT"
    TouchAction.PREV_TRACK -> "PREV"
    TouchAction.VOLUME_UP -> "VOL +"
    TouchAction.VOLUME_DOWN -> "VOL -"
    TouchAction.VOICE_ASSISTANT -> "VOICE"
    TouchAction.LOW_LATENCY -> "GAME"
    TouchAction.SPATIAL_AUDIO -> "3D"
    TouchAction.CALLBACK -> "CALL"
    TouchAction.NONE -> "OFF"
}

@Preview(showBackground = true, widthDp = 390)
@Composable
private fun NothingGlyphKitPreview() {
    OpenBudsTheme(darkTheme = true) {
        val tokens = rememberNothingSurfaceTokens()
        Surface(color = tokens.surfaceLow, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BudTouchHotspotGlyph(active = true, tokens = tokens)
                    Text("BUD TOUCH", style = LocalType.current.monoLabel, color = tokens.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TwsCaseOpenGlyph(tokens = tokens)
                    Text("TWS CASE", style = LocalType.current.monoLabel, color = tokens.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OverEarHeadphonesGlyph(tokens = tokens)
                    Text("OVER-EAR", style = LocalType.current.monoLabel, color = tokens.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TapPatternDotsGlyph(dotCount = 1, active = true, tokens = tokens)
                        TapPatternDotsGlyph(dotCount = 2, active = false, tokens = tokens)
                        TapPatternDotsGlyph(dotCount = 3, active = false, tokens = tokens)
                    }
                    Text("TAP DOTS", style = LocalType.current.monoLabel, color = tokens.onSurfaceVariant)
                }
            }
        }
    }
}
