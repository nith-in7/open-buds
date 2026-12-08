// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.NoiseMode

@Composable
fun NothingCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = pal.surface,
        border = BorderStroke(1.dp, pal.hairline),
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun DotBatteryTile(
    label: String,
    unit: BatteryUnit,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val pct = unit.percent ?: 0
    val animatedFill by animateFloatAsState(
        targetValue = (pct / 100f).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "battery_fill",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(pal.surface)
            .border(1.dp, pal.hairline, RoundedCornerShape(16.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = type.monoLabel,
                color = pal.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unit.charging) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(pal.accent),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (unit.percent != null) {
            Text(
                text = "${unit.percent}%",
                style = type.dotHero.copy(fontSize = 22.sp, letterSpacing = 0.5.sp),
                color = pal.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        } else {
            Text(
                text = "N/A",
                style = type.dotTitle,
                color = pal.textSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(10.dp))
        // Dot-matrix 10-dot progress bar
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
        ) {
            val dots = 10
            val radius = 3.dp.toPx()
            val step = (size.width - radius * 2) / (dots - 1)
            val activeCount = (animatedFill * dots).toInt()
            for (i in 0 until dots) {
                val color = when {
                    unit.percent == null -> pal.dotInactive
                    i < activeCount && pct <= 20 -> pal.accent
                    i < activeCount -> pal.textPrimary
                    else -> pal.dotInactive
                }
                drawCircle(
                    color = color,
                    radius = radius,
                    center = Offset(radius + i * step, size.height / 2f),
                )
            }
        }
    }
}

@Composable
fun NoiseControlPill(
    selected: NoiseMode,
    showTransparency: Boolean,
    showAnc: Boolean = true,
    onSelect: (NoiseMode) -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val haptics = LocalHapticFeedback.current
    val modes = buildList {
        add(NoiseMode.OFF to "OFF")
        if (showAnc) add(NoiseMode.ANC to "ANC")
        if (showTransparency) add(NoiseMode.TRANSPARENCY to "TRANS")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(pal.surfaceElevated)
            .border(1.dp, pal.hairline, RoundedCornerShape(999.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((mode, label) in modes) {
            val active = mode == selected
            val bg by animateColorAsState(
                targetValue = when {
                    active && mode == NoiseMode.ANC -> pal.accent
                    active -> pal.textPrimary
                    else -> Color.Transparent
                },
                label = "pill_bg",
            )
            val fg = when {
                active && mode == NoiseMode.ANC -> pal.onAccent
                active -> pal.background
                else -> pal.textSecondary
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(mode)
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = label, style = type.monoLabel, color = fg)
            }
        }
    }
}

@Composable
fun ChipButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val bgColor = when {
        !enabled && selected -> pal.textPrimary.copy(alpha = 0.55f)
        selected -> pal.textPrimary
        else -> Color.Transparent
    }
    val borderColor = when {
        !enabled -> pal.hairline.copy(alpha = 0.5f)
        selected -> pal.textPrimary
        else -> pal.hairline
    }
    val textColor = when {
        !enabled && selected -> pal.background.copy(alpha = 0.7f)
        !enabled -> pal.textSecondary.copy(alpha = 0.5f)
        selected -> pal.background
        else -> pal.textSecondary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = type.monoLabel,
            color = textColor,
        )
    }
}

@Composable
fun NothingToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = type.body, color = pal.textPrimary)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, style = type.bodySmall, color = pal.textSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = pal.onAccent,
                checkedTrackColor = pal.accent,
                uncheckedThumbColor = pal.textSecondary,
                uncheckedTrackColor = pal.surfaceElevated,
                uncheckedBorderColor = pal.hairline,
            ),
        )
    }
}

@Composable
fun EqCurveCanvas(
    bands: List<EqBand>,
    modifier: Modifier = Modifier,
    rangeDb: Float = 12f,
) {
    val pal = LocalPalette.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(pal.background)
            .border(1.dp, pal.hairline, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        // Dotted matrix background grid
        val cols = 12
        val rows = 6
        for (c in 0..cols) {
            for (r in 0..rows) {
                val x = (size.width / cols) * c
                val y = (size.height / rows) * r
                drawCircle(
                    color = if (r == rows / 2) pal.hairline else pal.dotInactive,
                    radius = 1.2.dp.toPx(),
                    center = Offset(x, y),
                )
            }
        }

        if (bands.isEmpty()) return@Canvas
        val points = bands.mapIndexed { index, band ->
            val x = if (bands.size == 1) size.width / 2f else (size.width / (bands.size - 1)) * index
            val normalized = ((rangeDb - band.gainDb) / (2f * rangeDb)).coerceIn(0f, 1f)
            Offset(x, normalized * size.height)
        }

        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = (prev.x + curr.x) / 2f
                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
        }
        drawPath(
            path = path,
            color = pal.textPrimary,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )

        for (pt in points) {
            drawCircle(color = pal.accent, radius = 5.dp.toPx(), center = pt)
            drawCircle(color = pal.background, radius = 2.dp.toPx(), center = pt)
        }
    }
}
