// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.openbuds.app.bluetooth.NearbyDiscoveredDevice
import org.openbuds.app.bluetooth.PairingState
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.SansFont
import org.openbuds.protocol.DriverFamily
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal typealias ConnectSurfaceTokens = NothingSurfaceTokens

@Composable
internal fun rememberConnectSurfaceTokens(): ConnectSurfaceTokens = rememberNothingSurfaceTokens()

enum class HeroArtworkKind {
    PAIR,
    EARBUDS,
    NECKBAND,
    HEADPHONES,
    SPEAKER,
    WATCH,
    DEMO,
    CATALOG,
}

@Immutable
internal data class DockCarouselEntry(
    val key: String,
    val dockLabel: String,
    val artwork: HeroArtworkKind,
    val isPairAction: Boolean = false,
    val isConnectedDot: Boolean = false,
)

/**
 * Circular snapping bottom dock inspired by circular-slider patterns:
 * applies frame-rate-smooth per-item Y arc curvature, scale, and opacity inside graphicsLayer.
 */
@Composable
internal fun CircularArcCarouselDock(
    entries: List<DockCarouselEntry>,
    selectedIndex: Int,
    listState: LazyListState,
    tokens: ConnectSurfaceTokens,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = LocalType.current
    val density = LocalDensity.current
    val snapBehavior = rememberSnapFlingBehavior(
        lazyListState = listState,
        snapPosition = SnapPosition.Center,
    )
    val itemSlotWidth = 80.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "PAIRED & NEW",
            style = type.monoLabel,
            color = tokens.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val horizontalEdgePadding = ((maxWidth - itemSlotWidth) / 2f).coerceAtLeast(16.dp)
            LazyRow(
                state = listState,
                flingBehavior = snapBehavior,
                contentPadding = PaddingValues(
                    start = horizontalEdgePadding,
                    end = horizontalEdgePadding,
                    top = 6.dp,
                    bottom = 34.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(
                    items = entries,
                    key = { _, item -> item.key },
                ) { index, entry ->
                    val isSelected = index == selectedIndex
                    val ringBorderColor by animateColorAsState(
                        targetValue = if (isSelected) tokens.onSurface else tokens.outlineVariant,
                        animationSpec = tween(durationMillis = 100),
                        label = "dockRingBorder",
                    )
                    val ringBgColor by animateColorAsState(
                        targetValue = if (isSelected) tokens.surfaceHigh else tokens.surfaceContainer,
                        animationSpec = tween(durationMillis = 100),
                        label = "dockRingBg",
                    )
                    val iconTint by animateColorAsState(
                        targetValue = when {
                            entry.isPairAction -> tokens.nothingRed
                            isSelected -> tokens.onSurface
                            else -> tokens.onSurfaceVariant
                        },
                        animationSpec = tween(durationMillis = 100),
                        label = "dockIconTint",
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(itemSlotWidth)
                            .graphicsLayer {
                                val layoutInfo = listState.layoutInfo
                                val info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                                val widthPx = layoutInfo.viewportSize.width.toFloat()
                                if (info != null && widthPx > 0f) {
                                    val viewportCenter =
                                        (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                                    val itemCenter = info.offset + info.size / 2f
                                    val dx = itemCenter - viewportCenter
                                    val minRadiusPx = with(density) { 210.dp.toPx() }
                                    val radius = max(widthPx * 0.72f, minRadiusPx)
                                    val clampedDx = dx.coerceIn(-radius * 0.9f, radius * 0.9f)
                                    val arcY = radius - sqrt(max(0f, radius * radius - clampedDx * clampedDx))
                                    val norm = min(1f, abs(dx) / (widthPx * 0.55f))
                                    val scale = 1.08f - norm * 0.22f
                                    val alphaVal = 1f - norm * 0.38f
                                    translationY = arcY * 0.65f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = alphaVal
                                }
                            }
                            .semantics { selected = isSelected }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelectIndex(index) },
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(ringBgColor, CircleShape)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = ringBorderColor,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (entry.isPairAction) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Pair new device",
                                    tint = iconTint,
                                    modifier = Modifier.size(26.dp),
                                )
                            } else {
                                HardwareArtworkIcon(
                                    kind = entry.artwork,
                                    tint = iconTint,
                                    accent = tokens.nothingRed,
                                    size = 26.dp,
                                )
                            }
                            if (entry.isConnectedDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(tokens.statusActive, CircleShape),
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = entry.dockLabel,
                            style = type.monoLabel,
                            color = if (isSelected) tokens.onSurface else tokens.onSurfaceVariant,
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

/**
 * Crisp 56x56 coordinate hardware artwork drawn cleanly with Compose Canvas,
 * matching the stroke weight and silhouette of the HTML prototype SVGs.
 */
@Composable
internal fun HardwareArtworkIcon(
    kind: HeroArtworkKind,
    tint: Color,
    accent: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 56f
        val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (kind) {
            HeroArtworkKind.EARBUDS -> {
                val left = Path().apply {
                    moveTo(11f * u, 21f * u)
                    arcTo(
                        rect = Rect(11f * u, 14f * u, 22f * u, 28f * u),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false,
                    )
                    lineTo(22f * u, 43f * u)
                    arcTo(
                        rect = Rect(18f * u, 41f * u, 22f * u, 45f * u),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false,
                    )
                    lineTo(18f * u, 32f * u)
                    lineTo(16f * u, 32f * u)
                    arcTo(
                        rect = Rect(11f * u, 22f * u, 21f * u, 32f * u),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                val right = Path().apply {
                    moveTo(34f * u, 21f * u)
                    arcTo(
                        rect = Rect(34f * u, 14f * u, 45f * u, 28f * u),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false,
                    )
                    lineTo(45f * u, 27f * u)
                    arcTo(
                        rect = Rect(35f * u, 22f * u, 45f * u, 32f * u),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    lineTo(38f * u, 32f * u)
                    lineTo(38f * u, 43f * u)
                    arcTo(
                        rect = Rect(34f * u, 41f * u, 38f * u, 45f * u),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false,
                    )
                    close()
                }
                drawPath(left, color = tint, style = stroke)
                drawPath(right, color = tint, style = stroke)
                drawCircle(color = tint, radius = 1.6f * u, center = Offset(15.5f * u, 21f * u))
                drawCircle(color = tint, radius = 1.6f * u, center = Offset(40.5f * u, 21f * u))
            }

            HeroArtworkKind.NECKBAND -> {
                val collar = Path().apply {
                    moveTo(14f * u, 33f * u)
                    cubicTo(10f * u, 19f * u, 16f * u, 10f * u, 28f * u, 10f * u)
                    cubicTo(40f * u, 10f * u, 46f * u, 19f * u, 42f * u, 33f * u)
                }
                drawPath(collar, color = tint, style = Stroke(width = 3.2f * u, cap = StrokeCap.Round))
                // Left inline pod & flex wire
                drawLine(color = tint, start = Offset(14f * u, 33f * u), end = Offset(16f * u, 39f * u), strokeWidth = 2.0f * u, cap = StrokeCap.Round)
                drawLine(color = tint, start = Offset(16f * u, 39f * u), end = Offset(22f * u, 41f * u), strokeWidth = 1.6f * u, cap = StrokeCap.Round)
                // Right inline control pod & flex wire
                drawLine(color = accent, start = Offset(42f * u, 33f * u), end = Offset(40f * u, 39f * u), strokeWidth = 2.6f * u, cap = StrokeCap.Round)
                drawLine(color = tint, start = Offset(40f * u, 39f * u), end = Offset(34f * u, 41f * u), strokeWidth = 1.6f * u, cap = StrokeCap.Round)
                // Magnetic earbuds snapped near center
                drawCircle(color = tint, radius = 3.6f * u, center = Offset(24.5f * u, 41.5f * u), style = stroke)
                drawCircle(color = accent, radius = 3.6f * u, center = Offset(31.5f * u, 41.5f * u), style = stroke)
            }

            HeroArtworkKind.HEADPHONES -> {
                val band = Path().apply {
                    moveTo(12f * u, 31f * u)
                    lineTo(12f * u, 27f * u)
                    cubicTo(12f * u, 17f * u, 20f * u, 11f * u, 28f * u, 11f * u)
                    cubicTo(36f * u, 11f * u, 44f * u, 17f * u, 44f * u, 27f * u)
                    lineTo(44f * u, 31f * u)
                }
                drawPath(band, color = tint, style = stroke)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(10f * u, 29f * u),
                    size = Size(7f * u, 14f * u),
                    cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(39f * u, 29f * u),
                    size = Size(7f * u, 14f * u),
                    cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                    style = stroke,
                )
            }

            HeroArtworkKind.SPEAKER -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(8f * u, 19f * u),
                    size = Size(40f * u, 18f * u),
                    cornerRadius = CornerRadius(6f * u, 6f * u),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = 4f * u,
                    center = Offset(18f * u, 28f * u),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = 4f * u,
                    center = Offset(38f * u, 28f * u),
                    style = stroke,
                )
                drawCircle(color = tint, radius = 1.6f * u, center = Offset(28f * u, 28f * u))
            }

            HeroArtworkKind.PAIR -> {
                val bt = Path().apply {
                    moveTo(28f * u, 10f * u)
                    lineTo(28f * u, 46f * u)
                    lineTo(39f * u, 37f * u)
                    lineTo(17f * u, 19f * u)
                    lineTo(28f * u, 10f * u)
                    moveTo(17f * u, 37f * u)
                    lineTo(39f * u, 19f * u)
                    lineTo(28f * u, 10f * u)
                }
                drawPath(bt, color = tint, style = stroke)
                drawCircle(color = accent, radius = 2.8f * u, center = Offset(43f * u, 15f * u))
            }

            HeroArtworkKind.DEMO -> {
                drawLine(tint, Offset(16f * u, 16f * u), Offset(16f * u, 40f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawLine(tint, Offset(28f * u, 16f * u), Offset(28f * u, 40f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawLine(tint, Offset(40f * u, 16f * u), Offset(40f * u, 40f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawCircle(color = tint, radius = 3.2f * u, center = Offset(16f * u, 24f * u))
                drawCircle(color = accent, radius = 3.4f * u, center = Offset(28f * u, 33f * u))
                drawCircle(color = tint, radius = 3.2f * u, center = Offset(40f * u, 21f * u))
            }

            HeroArtworkKind.WATCH -> {
                drawLine(tint, Offset(22f * u, 11f * u), Offset(34f * u, 11f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawLine(tint, Offset(22f * u, 45f * u), Offset(34f * u, 45f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(16f * u, 16f * u),
                    size = Size(24f * u, 24f * u),
                    cornerRadius = CornerRadius(6f * u, 6f * u),
                    style = stroke,
                )
                drawLine(tint, Offset(28f * u, 28f * u), Offset(28f * u, 22f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
                drawLine(tint, Offset(28f * u, 28f * u), Offset(33f * u, 28f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
            }

            HeroArtworkKind.CATALOG -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(13f * u, 13f * u),
                    size = Size(13f * u, 13f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(30f * u, 13f * u),
                    size = Size(13f * u, 13f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(13f * u, 30f * u),
                    size = Size(13f * u, 13f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = stroke,
                )
                drawCircle(color = accent, radius = 5.5f * u, center = Offset(36.5f * u, 36.5f * u))
            }
        }
    }
}

/**
 * Bottom sheet driver override selector matching the HTML prototype `#driver-modal`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DriverPickerSheet(
    deviceName: String,
    activeFamily: DriverFamily,
    tokens: ConnectSurfaceTokens,
    onSelectDriver: (DriverFamily?) -> Unit,
    onDismiss: () -> Unit,
) {
    val type = LocalType.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "SELECT DRIVER",
                        style = type.monoLabel,
                        color = tokens.onSurface,
                    )
                    Text(
                        text = deviceName,
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                    )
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
                            contentDescription = "Close driver picker",
                            tint = tokens.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "auto-detect") {
                    DriverOptionRow(
                        label = "AUTO DETECT (RESET)",
                        selected = false,
                        accent = tokens.nothingRed,
                        tokens = tokens,
                        onClick = { onSelectDriver(null) },
                    )
                }
                items(DriverFamily.entries, key = { it.name }) { family ->
                    DriverOptionRow(
                        label = family.displayDriverLabel(),
                        selected = family == activeFamily,
                        accent = tokens.nothingRed,
                        tokens = tokens,
                        onClick = { onSelectDriver(family) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DriverOptionRow(
    label: String,
    selected: Boolean,
    accent: Color,
    tokens: ConnectSurfaceTokens,
    onClick: () -> Unit,
) {
    val type = LocalType.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) tokens.surfaceHigh else tokens.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) accent else tokens.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = type.monoLabel,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) tokens.onSurface else tokens.onSurfaceVariant,
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent, CircleShape),
                )
            }
        }
    }
}

internal fun DriverFamily.displayDriverLabel(): String = when (this) {
    DriverFamily.NOTHING_CMF -> "NOTHING / CMF"
    DriverFamily.JABRA_GNP -> "JABRA / SOUND+ (GNP)"
    DriverFamily.JABRA_GAIA -> "JABRA / GAIA"
    DriverFamily.ONEPLUS_OPO -> "ONEPLUS / REALME / HEYMELODY"
    DriverFamily.SOUNDCORE -> "ANKER / SOUNDCORE"
    DriverFamily.SONY_TANDEM -> "SONY / SOUND CONNECT"
    DriverFamily.BOSE_BMAP -> "BOSE"
    DriverFamily.SAMSUNG_BUDS -> "SAMSUNG GALAXY BUDS"
    DriverFamily.SENNHEISER_GAIA -> "SENNHEISER"
    DriverFamily.JBL_HAA -> "JBL HEADPHONES"
    DriverFamily.APPLE_AAP -> "APPLE AIRPODS / BEATS"
    DriverFamily.BLUETRUM_ABMATE -> "NOISE / BLUETRUM AB-MATE"
    DriverFamily.BOAT_BES -> "BOAT / BES"
    DriverFamily.CHIPSET_PROBE -> "CHIPSET PROBE (JIELI / UNIVERSAL)"
    DriverFamily.UNIVERSAL_ONLY -> "UNIVERSAL BLUETOOTH"
}

private val SlidePopEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * In-app nearby discovery & pairing stage matching the Segmented Dial Pop prototype:
 * counter-rotating dashed rings, active pairing spinner, and staggered slide-pop nearby devices.
 */
@Composable
internal fun SegmentedDialPairStage(
    nearbyDevices: List<NearbyDiscoveredDevice>,
    isScanning: Boolean,
    bluetoothEnabled: Boolean,
    hasBtPermission: Boolean,
    pairingState: PairingState,
    tokens: ConnectSurfaceTokens,
    onPairDevice: (NearbyDiscoveredDevice) -> Unit,
    onRescan: () -> Unit,
    onDismissPairingError: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    val type = LocalType.current
    val infiniteTransition = rememberInfiniteTransition(label = "segmentedDial")
    val cwAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dialCw",
    )
    val ccwAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dialCcw",
    )
    val pairingSpinnerAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pairSpinner",
    )

    val activePairing = pairingState as? PairingState.Pairing
    val failedPairing = pairingState as? PairingState.Failed
    val centerArtwork = when {
        activePairing != null -> inferNearbyArtwork(activePairing.name)
        else -> HeroArtworkKind.PAIR
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Counter-Rotating Segmented Dial / Pairing Spinner + Center Hardware Capsule
        Box(
            modifier = Modifier.size(140.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (activePairing == null) {
                val redDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f) }
                val outerDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f) }

                // Outer red dashed ring (9s CW)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = if (isScanning) cwAngle else 0f },
                ) {
                    val strokePx = 2.dp.toPx()
                    drawCircle(
                        color = if (bluetoothEnabled && hasBtPermission) tokens.nothingRed else tokens.outlineVariant,
                        radius = size.minDimension / 2f - strokePx,
                        style = Stroke(width = strokePx, pathEffect = redDashEffect, cap = StrokeCap.Round),
                    )
                }

                // Inner outline dashed ring (6s CCW)
                Canvas(
                    modifier = Modifier
                        .size(116.dp)
                        .graphicsLayer { rotationZ = if (isScanning) ccwAngle else 0f },
                ) {
                    val strokePx = 1.dp.toPx()
                    drawCircle(
                        color = tokens.outline,
                        radius = size.minDimension / 2f - strokePx,
                        style = Stroke(width = strokePx, pathEffect = outerDashEffect, cap = StrokeCap.Round),
                    )
                }
            } else {
                // Solid pairing spinner arc around inner capsule
                Canvas(
                    modifier = Modifier
                        .size(118.dp)
                        .graphicsLayer { rotationZ = pairingSpinnerAngle },
                ) {
                    val strokePx = 2.5.dp.toPx()
                    drawCircle(
                        color = tokens.outlineVariant,
                        radius = size.minDimension / 2f - strokePx,
                        style = Stroke(width = strokePx),
                    )
                    drawArc(
                        color = tokens.nothingRed,
                        startAngle = -90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(tokens.surfaceHigh, CircleShape)
                    .border(1.dp, tokens.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                HardwareArtworkIcon(
                    kind = centerArtwork,
                    tint = tokens.onSurface,
                    accent = tokens.nothingRed,
                    size = 44.dp,
                )
            }
        }

        when {
            activePairing != null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = activePairing.name,
                        fontFamily = SansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        color = tokens.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = activePairing.statusText,
                        style = type.monoLabel,
                        color = tokens.onSurfaceVariant,
                    )
                }
                ChipButton(label = "CANCEL", selected = false, onClick = onDismissPairingError)
            }

            failedPairing != null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = failedPairing.name,
                        fontFamily = SansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = tokens.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = failedPairing.reason,
                        fontFamily = SansFont,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = tokens.nothingRed,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChipButton(label = "SCAN AGAIN", selected = true) {
                            onDismissPairingError()
                            onRescan()
                        }
                        ChipButton(label = "BLUETOOTH SETTINGS", selected = false, onClick = onOpenBluetoothSettings)
                    }
                }
            }

            !bluetoothEnabled -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Turn on Bluetooth to discover nearby earbuds directly inside OpenBuds.",
                        fontFamily = SansFont,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = tokens.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    ChipButton(label = "OPEN BLUETOOTH", selected = false, onClick = onOpenBluetoothSettings)
                }
            }

            else -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "OPEN CONNECTIONS (${nearbyDevices.size})",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = if (isScanning) "BLE SCAN" else "SCAN AGAIN",
                            style = type.monoLabel,
                            color = if (isScanning) tokens.onSurface else tokens.nothingRed,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = !isScanning, onClick = onRescan)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }

                    if (nearbyDevices.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (isScanning) {
                                    "Listening for nearby earbuds in pairing mode..."
                                } else {
                                    "No unbonded earbuds found nearby. Hold your case button for 3s and rescan."
                                },
                                fontFamily = SansFont,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = tokens.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            if (!isScanning) {
                                ChipButton(label = "RESCAN NEARBY", selected = false, onClick = onRescan)
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            nearbyDevices.forEachIndexed { idx, device ->
                                NearbyConnectionPillRow(
                                    device = device,
                                    index = idx,
                                    highlightIcon = idx == 0,
                                    tokens = tokens,
                                    onClick = { onPairDevice(device) },
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "SYSTEM BLUETOOTH",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onOpenBluetoothSettings)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NearbyConnectionPillRow(
    device: NearbyDiscoveredDevice,
    index: Int,
    highlightIcon: Boolean,
    tokens: ConnectSurfaceTokens,
    onClick: () -> Unit,
) {
    val type = LocalType.current
    val inspectionMode = LocalInspectionMode.current
    val progress = remember(device.address) { Animatable(if (inspectionMode) 1f else 0f) }

    LaunchedEffect(device.address) {
        if (!inspectionMode) {
            delay((index.coerceAtMost(5) * 140L) + 60L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 240, easing = SlidePopEasing),
            )
        }
    }

    val density = LocalDensity.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, tokens.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = progress.value
                val scale = 0.92f + 0.08f * p
                translationY = with(density) { 14.dp.toPx() } * (1f - p)
                scaleX = scale
                scaleY = scale
                alpha = p
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = device.name,
                    fontFamily = SansFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = device.brandLabel,
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${device.rssi} dBm",
                    style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                    color = tokens.onSurfaceVariant,
                )
                Icon(
                    imageVector = Icons.Rounded.BluetoothSearching,
                    contentDescription = "Pair ${device.name}",
                    tint = if (highlightIcon) tokens.nothingRed else tokens.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun inferNearbyArtwork(name: String): HeroArtworkKind {
    val lower = name.lowercase()
    return when {
        listOf("bar", "speaker", "soundbar", "boom", "flip", "charge", "juke").any { it in lower } ->
            HeroArtworkKind.SPEAKER
        listOf("neckband", "bullets", "rockerz 2", "rockerz 3", "rockerz 1", "oneplus z", "wireless z", "collar", "encobands", "m32", "m33", "n1")
            .any { it in lower } ->
            HeroArtworkKind.NECKBAND
        listOf("wh-", "quietcomfort", "qc", "headphone", "studio", "tune 7", "space q").any { it in lower } ->
            HeroArtworkKind.HEADPHONES
        else -> HeroArtworkKind.EARBUDS
    }
}
