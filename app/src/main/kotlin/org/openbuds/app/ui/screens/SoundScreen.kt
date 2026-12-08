// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.ui.DeviceTab
import org.openbuds.app.ui.components.DeviceBottomNavBar
import org.openbuds.app.ui.components.DotMatrixBackdrop
import org.openbuds.app.ui.components.NothingPillSwitchRow
import org.openbuds.app.ui.components.NothingSurfaceTokens
import org.openbuds.app.ui.components.SleepTimerCard
import org.openbuds.app.ui.components.rememberNothingHaptics
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.MonoFont
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.EqPreset
import org.openbuds.protocol.ProtocolAction
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(
    state: EarbudState,
    softwareEqEnabled: Boolean,
    softwareEqGains: List<Float>,
    onToggleSoftwareEq: (Boolean) -> Unit,
    onUpdateSoftwareBand: (Int, Float) -> Unit,
    onAction: (ProtocolAction) -> Unit,
    sleepTimerRemainingSec: Int? = null,
    sleepTimerSelectedMin: Int? = null,
    onStartSleepTimer: (Int) -> Unit = {},
    onCancelSleepTimer: () -> Unit = {},
) {
    val tokens = rememberNothingSurfaceTokens()
    val haptics = rememberNothingHaptics()
    val type = LocalType.current

    val useHardware = state.capabilities.hasHardwareEq && !softwareEqEnabled
    val canTuneHardware = useHardware && state.capabilities.hasCustomHardwareEq
    val showBandSliders = !useHardware || canTuneHardware
    val rangeDb = if (useHardware) 6f else 12f
    val stepDb = if (useHardware) 1.0f else 1.5f

    val sourceBands = if (useHardware && state.customEqBands.isNotEmpty()) {
        state.customEqBands
    } else {
        listOf(60, 230, 910, 3600, 14000).mapIndexed { idx, freq ->
            EqBand(freq, softwareEqGains.getOrElse(idx) { 0f })
        }
    }

    var draftGains by remember(useHardware, sourceBands) {
        mutableStateOf(sourceBands.map { it.gainDb })
    }
    val displayBands = sourceBands.mapIndexed { idx, band ->
        band.copy(gainDb = draftGains.getOrElse(idx) { band.gainDb })
    }

    val activePresetName = state.eqPresets
        .firstOrNull { it.id == state.activeEqPresetId }
        ?.name
        ?.uppercase()
    val subtitleMode = when {
        softwareEqEnabled -> "PRO EQ (PHONE)"
        activePresetName != null -> "PRESET: $activePresetName"
        displayBands.any { abs(it.gainDb) > 0.05f } -> "PRESET: CUSTOM"
        else -> "FLAT"
    }

    fun applyBandChange(idx: Int, nextGain: Float) {
        val clamped = nextGain.coerceIn(-rangeDb, rangeDb)
        val prev = draftGains.getOrElse(idx) { clamped }
        if (abs(clamped - prev) > 0.01f) {
            haptics.tick()
        }
        val updated = draftGains.toMutableList().apply {
            if (idx in indices) this[idx] = clamped
        }
        draftGains = updated
        if (useHardware) {
            onAction(ProtocolAction.SetCustomEq(updated))
        } else {
            onUpdateSoftwareBand(idx, clamped)
        }
    }

    fun resetEq() {
        haptics.confirm()
        val zeros = List(sourceBands.size) { 0f }
        draftGains = zeros
        if (useHardware) {
            state.eqPresets.firstOrNull()?.let { defaultPreset ->
                onAction(ProtocolAction.SetEqPreset(defaultPreset.id))
            }
            if (canTuneHardware) {
                onAction(ProtocolAction.SetCustomEq(zeros))
            }
        } else {
            zeros.indices.forEach { idx -> onUpdateSoftwareBand(idx, 0f) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Top Sound Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "SOUND",
                    fontFamily = DotoFont,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = 1.6.sp,
                    color = tokens.onSurface,
                )
                Text(
                    text = "${state.deviceName.ifEmpty { "EARBUDS" }.uppercase()} · $subtitleMode",
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(10.dp))

            Surface(
                onClick = ::resetEq,
                shape = CircleShape,
                color = tokens.surfaceContainer,
                border = BorderStroke(1.dp, tokens.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset Equalizer",
                        tint = tokens.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "RESET EQ",
                        style = type.monoLabel,
                        color = tokens.onSurface,
                    )
                }
            }
        }

        // 1. Soundstage (Spatial Audio relocated from DEVICE tab)
        if (state.capabilities.hasSpatialAudio) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.surfaceLow,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "SOUNDSTAGE",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )
                    NothingPillSwitchRow(
                        title = "Spatial Audio",
                        subtitle = if (state.capabilities.hasSpatialHeadTracking) {
                            "3D Dolby soundstage processing on-bud"
                        } else {
                            "3D head-tracked soundstage processing on-bud"
                        },
                        checked = state.spatialAudio,
                        tokens = tokens,
                        onCheckedChange = { onAction(ProtocolAction.SetSpatialAudio(it)) },
                    )
                    if (state.capabilities.hasSpatialHeadTracking) {
                        NothingPillSwitchRow(
                            title = "Head Tracking",
                            subtitle = if (state.spatialAudio) {
                                "Anchor spatial soundstage to head movement"
                            } else {
                                "Enable Spatial Audio to use head tracking"
                            },
                            checked = state.spatialHeadTracking,
                            enabled = state.spatialAudio,
                            tokens = tokens,
                            onCheckedChange = { onAction(ProtocolAction.SetSpatialHeadTracking(it)) },
                        )
                    }
                }
            }
        }

        // 2. Equalizer · N-Band Curve & Phone-Side Pro EQ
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
                            text = "EQUALIZER · ${displayBands.size}-BAND CURVE",
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            letterSpacing = 1.4.sp,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "±${rangeDb.toInt()} DB",
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onSurface,
                        )
                    }

                    NothingEqCurveCard(
                        bands = displayBands,
                        rangeDb = rangeDb,
                        stepDb = stepDb,
                        interactive = showBandSliders,
                        tokens = tokens,
                        onBandChanged = ::applyBandChange,
                    )

                    // Phone-Side Pro EQ row embedded cleanly inside Equalizer card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            NothingPillSwitchRow(
                                title = "Phone-Side Pro EQ",
                                subtitle = "Android 5-band DynamicsProcessing",
                                checked = softwareEqEnabled,
                                tokens = tokens,
                                onCheckedChange = onToggleSoftwareEq,
                            )
                        }
                    }
                }
            }
        }

        // 3. Hardware Presets
        if (useHardware && state.eqPresets.isNotEmpty()) {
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
                            text = "HARDWARE PRESETS",
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            letterSpacing = 1.4.sp,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "ON-BUD DSP",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.eqPresets.forEach { preset ->
                            val selected = state.activeEqPresetId == preset.id
                            val bg by animateColorAsState(
                                targetValue = if (selected) tokens.onSurface else tokens.surfaceContainer,
                                animationSpec = tween(durationMillis = 100),
                                label = "presetBg",
                            )
                            Surface(
                                onClick = {
                                    haptics.tick()
                                    onAction(ProtocolAction.SetEqPreset(preset.id))
                                },
                                shape = CircleShape,
                                color = bg,
                                border = BorderStroke(1.dp, if (selected) tokens.onSurface else tokens.outlineVariant),
                            ) {
                                Text(
                                    text = preset.name.uppercase(),
                                    style = type.monoLabel,
                                    color = if (selected) tokens.onInvertedSurface else tokens.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Optional BassWave (supported OnePlus/realme hardware)
        if (useHardware && state.capabilities.hasBassWave) {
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
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "BASSWAVE",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )
                    NothingPillSwitchRow(
                        title = "BassWave Dynamic Bass",
                        subtitle = "Hardware low-frequency enhancement on-bud",
                        checked = state.bassWaveEnabled,
                        tokens = tokens,
                        onCheckedChange = { onAction(ProtocolAction.SetBassWave(enabled = it)) },
                    )
                    if (state.bassWaveEnabled) {
                        var bassDraft by remember(state.bassWaveLevel) {
                            mutableFloatStateOf(state.bassWaveLevel.toFloat())
                        }
                        Text(
                            text = "BASSWAVE LEVEL · ${if (bassDraft.roundToInt() > 0) "+" else ""}${bassDraft.roundToInt()}",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Slider(
                            value = bassDraft,
                            onValueChange = { next ->
                                if (next.roundToInt() != bassDraft.roundToInt()) haptics.tick()
                                bassDraft = next
                            },
                            onValueChangeFinished = {
                                onAction(ProtocolAction.SetBassWave(level = bassDraft.roundToInt()))
                            },
                            valueRange = -5f..5f,
                            steps = 9,
                            colors = SliderDefaults.colors(
                                thumbColor = tokens.nothingRed,
                                activeTrackColor = tokens.nothingRed,
                            ),
                        )
                    }
                }
            }
        }

        // 4. Playback Sleep Timer (auto-pauses Bluetooth media + Custom Duration)
        SleepTimerCard(
            remainingSeconds = sleepTimerRemainingSec,
            selectedMinutes = sleepTimerSelectedMin,
            tokens = tokens,
            onStartTimer = onStartSleepTimer,
            onCancelTimer = onCancelSleepTimer,
        )
    }
}

@Composable
private fun NothingEqCurveCard(
    bands: List<EqBand>,
    rangeDb: Float,
    stepDb: Float,
    interactive: Boolean,
    tokens: NothingSurfaceTokens,
    onBandChanged: (Int, Float) -> Unit,
) {
    val type = LocalType.current
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f) }
    val centerDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    var activeBandIdx by remember { mutableIntStateOf(-1) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tokens.surfaceContainer.copy(alpha = if (tokens.isDark) 0.72f else 0.90f),
        border = BorderStroke(1.dp, if (activeBandIdx >= 0) tokens.nothingRed.copy(alpha = 0.7f) else tokens.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (interactive && bands.isNotEmpty()) {
                                Modifier
                                    .pointerInput(bands.size, rangeDb, stepDb) {
                                        fun updateAt(pos: Offset) {
                                            val padX = 14.dp.toPx()
                                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                                            val midY = size.height / 2f
                                            val topY = size.height * 0.16f
                                            val spanY = (midY - topY).coerceAtLeast(1f)

                                            val nearestIdx = if (bands.size == 1) {
                                                0
                                            } else {
                                                (((pos.x - padX) / usableW) * (bands.size - 1))
                                                    .roundToInt()
                                                    .coerceIn(0, bands.lastIndex)
                                            }
                                            activeBandIdx = nearestIdx
                                            val normY = ((midY - pos.y) / spanY).coerceIn(-1f, 1f)
                                            val rawDb = normY * rangeDb
                                            val snappedDb = ((rawDb / stepDb).roundToInt() * stepDb)
                                                .coerceIn(-rangeDb, rangeDb)
                                            onBandChanged(nearestIdx, snappedDb)
                                        }

                                        detectTapGestures(
                                            onTap = { offset ->
                                                updateAt(offset)
                                                activeBandIdx = -1
                                            },
                                        )
                                    }
                                    .pointerInput(bands.size, rangeDb, stepDb) {
                                        fun updateDrag(pos: Offset) {
                                            val padX = 14.dp.toPx()
                                            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                                            val midY = size.height / 2f
                                            val topY = size.height * 0.16f
                                            val spanY = (midY - topY).coerceAtLeast(1f)

                                            val nearestIdx = if (bands.size == 1) {
                                                0
                                            } else {
                                                (((pos.x - padX) / usableW) * (bands.size - 1))
                                                    .roundToInt()
                                                    .coerceIn(0, bands.lastIndex)
                                            }
                                            activeBandIdx = nearestIdx
                                            val normY = ((midY - pos.y) / spanY).coerceIn(-1f, 1f)
                                            val rawDb = normY * rangeDb
                                            val snappedDb = ((rawDb / stepDb).roundToInt() * stepDb)
                                                .coerceIn(-rangeDb, rangeDb)
                                            onBandChanged(nearestIdx, snappedDb)
                                        }

                                        detectDragGestures(
                                            onDragStart = { start -> updateDrag(start) },
                                            onDragEnd = { activeBandIdx = -1 },
                                            onDragCancel = { activeBandIdx = -1 },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                updateDrag(change.position)
                                            },
                                        )
                                    }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    val padX = 14.dp.toPx()
                    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val midY = size.height / 2f
                    val topY = size.height * 0.16f
                    val botY = size.height * 0.84f

                    drawLine(tokens.outlineVariant, Offset(padX * 0.5f, topY), Offset(size.width - padX * 0.5f, topY), 1.dp.toPx(), pathEffect = dash)
                    drawLine(tokens.statusInactive, Offset(padX * 0.5f, midY), Offset(size.width - padX * 0.5f, midY), 1.dp.toPx(), pathEffect = centerDash)
                    drawLine(tokens.outlineVariant, Offset(padX * 0.5f, botY), Offset(size.width - padX * 0.5f, botY), 1.dp.toPx(), pathEffect = dash)

                    if (bands.isEmpty()) return@Canvas
                    val points = bands.mapIndexed { idx, band ->
                        val fracX = if (bands.size == 1) 0.5f else idx.toFloat() / (bands.size - 1)
                        val x = padX + usableW * fracX
                        val normY = (band.gainDb / rangeDb).coerceIn(-1f, 1f)
                        val y = midY - normY * (midY - topY)
                        Offset(x, y)
                    }

                    val path = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 0 until points.lastIndex) {
                            val p0 = points[i]
                            val p1 = points[i + 1]
                            val cx = (p0.x + p1.x) / 2f
                            cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                        }
                    }
                    drawPath(path, color = tokens.onSurface, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

                    val dotRadius = 5.0.dp.toPx()
                    points.forEachIndexed { idx, pt ->
                        if (idx == activeBandIdx) {
                            drawCircle(
                                color = tokens.nothingRed.copy(alpha = 0.24f),
                                radius = dotRadius * 2.2f,
                                center = pt,
                            )
                        }
                        drawCircle(color = tokens.surfaceLow, radius = dotRadius, center = pt)
                        drawCircle(
                            color = tokens.nothingRed,
                            radius = dotRadius,
                            center = pt,
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                    }
                }

                // Live dB readout pill while dragging a curve node
                if (activeBandIdx in bands.indices) {
                    val active = bands[activeBandIdx]
                    val sign = if (active.gainDb >= 0f) "+" else ""
                    Surface(
                        shape = CircleShape,
                        color = tokens.nothingRed,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp),
                    ) {
                        Text(
                            text = "${formatShortFreq(active.freqHz)} · $sign${"%.1f".format(active.gainDb)} DB",
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                bands.forEachIndexed { idx, band ->
                    val highlighted = idx == activeBandIdx
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = formatShortFreq(band.freqHz),
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = if (highlighted) tokens.nothingRed else tokens.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun formatShortFreq(freqHz: Int): String = when {
    freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000}K"
    freqHz >= 1000 -> "${"%.1f".format(freqHz / 1000f)}K"
    else -> "$freqHz"
}

private fun previewSoundState(): EarbudState = EarbudState(
    connected = true,
    deviceName = "SANDY",
    brand = "Jabra",
    protocolName = "Jabra GNP",
    spatialAudio = true,
    eqPresets = listOf(
        EqPreset(0, "Jabra Default"),
        EqPreset(1, "Voice"),
        EqPreset(2, "Bass Boost"),
        EqPreset(3, "Treble Boost"),
        EqPreset(4, "Smooth"),
        EqPreset(5, "Energize"),
    ),
    activeEqPresetId = 0,
    customEqBands = listOf(60, 250, 1000, 4000, 7600).mapIndexed { idx, f ->
        val sample = listOf(3.0f, 1.5f, 0f, 2.5f, 4.0f)[idx]
        EqBand(f, sample)
    },
    capabilities = DeviceCapabilities(
        hasSpatialAudio = true,
        hasHardwareEq = true,
        hasCustomHardwareEq = true,
    ),
)

@Preview(showBackground = true, widthDp = 390, heightDp = 1120)
@Composable
private fun SoundScreenPreview() {
    val state = remember { previewSoundState() }
    OpenBudsTheme(darkTheme = true) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                SoundScreen(
                    state = state,
                    softwareEqEnabled = false,
                    softwareEqGains = listOf(0f, 1.5f, 0f, 2f, 1f),
                    onToggleSoftwareEq = {},
                    onUpdateSoftwareBand = { _, _ -> },
                    onAction = {},
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.SOUND,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 1120)
@Composable
private fun SoundScreenLightPreview() {
    val state = remember { previewSoundState() }
    OpenBudsTheme(darkTheme = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                SoundScreen(
                    state = state,
                    softwareEqEnabled = false,
                    softwareEqGains = listOf(0f, 1.5f, 0f, 2f, 1f),
                    onToggleSoftwareEq = {},
                    onUpdateSoftwareBand = { _, _ -> },
                    onAction = {},
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.SOUND,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}
