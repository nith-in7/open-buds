// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openbuds.app.ui.DeviceTab
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import kotlin.math.abs

/**
 * Stepped obsidian / matte paper tokens aligned with the OpenBuds Nothing OS design system.
 */
@Immutable
data class NothingSurfaceTokens(
    val isDark: Boolean,
    val nothingRed: Color,
    val statusActive: Color,
    val statusInactive: Color,
    val surface: Color,
    val surfaceLow: Color,
    val surfaceContainer: Color,
    val surfaceHigh: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val onInvertedSurface: Color,
    val dotMatrixTint: Color,
)

@Composable
fun rememberNothingSurfaceTokens(): NothingSurfaceTokens {
    val isDark = LocalPalette.current.dark
    return remember(isDark) {
        if (isDark) {
            NothingSurfaceTokens(
                isDark = true,
                nothingRed = Color(0xFFD71920),
                statusActive = Color(0xFF22C55E),
                statusInactive = Color(0xFF5F5E61),
                surface = Color(0xFF0E0E11),
                surfaceLow = Color(0xFF161619),
                surfaceContainer = Color(0xFF1C1C20),
                surfaceHigh = Color(0xFF26262B),
                onSurface = Color(0xFFE4E1E6),
                onSurfaceVariant = Color(0xFFACAAAE),
                outline = Color(0xFF78767A),
                outlineVariant = Color(0xFF303033),
                primaryContainer = Color(0xFFD71920),
                onPrimaryContainer = Color(0xFFFFECE9),
                onInvertedSurface = Color(0xFF0E0E11),
                dotMatrixTint = Color(0xFFE4E1E6).copy(alpha = 0.08f),
            )
        } else {
            NothingSurfaceTokens(
                isDark = false,
                nothingRed = Color(0xFFD71920),
                statusActive = Color(0xFF22C55E),
                statusInactive = Color(0xFF5F5E61),
                surface = Color(0xFFF4F4F6),
                surfaceLow = Color(0xFFFFFFFF),
                surfaceContainer = Color(0xFFF0EFF3),
                surfaceHigh = Color(0xFFE4E3E9),
                onSurface = Color(0xFF111113),
                onSurfaceVariant = Color(0xFF56555A),
                outline = Color(0xFF8E8D94),
                outlineVariant = Color(0xFFD5D4DA),
                primaryContainer = Color(0xFFD71920),
                onPrimaryContainer = Color(0xFFFFECE9),
                onInvertedSurface = Color(0xFFFFFFFF),
                dotMatrixTint = Color(0xFF111113).copy(alpha = 0.14f),
            )
        }
    }
}

/** Shared 12dp Nothing dot-matrix canvas overlay for primary showcase cards. */
@Composable
fun BoxScope.DotMatrixBackdrop(
    dotColor: Color,
) {
    Canvas(modifier = Modifier.matchParentSize()) {
        val pitch = 12.dp.toPx()
        val radius = 1.dp.toPx()
        var y = pitch / 2f
        while (y < size.height) {
            var x = pitch / 2f
            while (x < size.width) {
                drawCircle(
                    color = dotColor,
                    radius = radius,
                    center = Offset(x, y),
                )
                x += pitch
            }
            y += pitch
        }
    }
}

/**
 * 3-Tab floating capsule bottom navigation bar (DEVICE / SOUND / CONTROLS) with a real-time
 * sliding selected-pill indicator synchronized to horizontal screen swipe [pagePosition].
 */
@Composable
fun DeviceBottomNavBar(
    selectedTab: DeviceTab,
    onSelectTab: (DeviceTab) -> Unit,
    modifier: Modifier = Modifier,
    pagePosition: Float = selectedTab.ordinal.toFloat(),
    tokens: NothingSurfaceTokens = rememberNothingSurfaceTokens(),
) {
    val type = LocalType.current
    val haptics = rememberNothingHaptics()
    val tabs = DeviceTab.entries
    val clampedPos = pagePosition.coerceIn(0f, (tabs.size - 1).toFloat())

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = tokens.surfaceLow.copy(alpha = if (tokens.isDark) 0.88f else 0.94f),
            border = BorderStroke(1.dp, tokens.outlineVariant),
            shadowElevation = if (tokens.isDark) 12.dp else 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp)
                    .height(40.dp),
            ) {
                val tabWidth = maxWidth / tabs.size
                val tabWidthPx = with(LocalDensity.current) { tabWidth.toPx() }

                // Fluid sliding capsule indicator tracking the live pager swipe position 1:1
                Box(
                    modifier = Modifier
                        .graphicsLayer { translationX = clampedPos * tabWidthPx }
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(tokens.surfaceContainer, CircleShape)
                        .border(1.dp, tokens.outlineVariant, CircleShape),
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val weight = (1f - abs(clampedPos - idx.toFloat())).coerceIn(0f, 1f)
                        val fg = lerp(tokens.onSurfaceVariant, tokens.onSurface, weight)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (selectedTab != tab) haptics.tick()
                                    onSelectTab(tab)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = tabIcon(tab),
                                    contentDescription = tab.title,
                                    tint = fg,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = tab.title,
                                    style = type.monoLabel,
                                    color = fg,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: DeviceTab): ImageVector = when (tab) {
    DeviceTab.DEVICE -> Icons.Rounded.Headphones
    DeviceTab.SOUND -> Icons.Rounded.GraphicEq
    DeviceTab.CONTROLS -> Icons.Rounded.TouchApp
}
