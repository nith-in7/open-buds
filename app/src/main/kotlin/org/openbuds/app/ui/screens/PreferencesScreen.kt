// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.BuildConfig
import org.openbuds.app.data.UpdateCheckState
import org.openbuds.app.service.CallAncSettings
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
import org.openbuds.protocol.NoiseMode

private const val SOURCE_REPO_URL = "https://github.com/nith-in7/open-buds"

/**
 * Dedicated Nothing OS Preferences screen housing Appearance (OLED Dark / Crisp Light),
 * Bluetooth connection behavior, On-Call ANC automation defaults, and Sleep Timer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreferencesScreen(
    darkTheme: Boolean,
    autoSelectConnected: Boolean,
    keepBackgroundService: Boolean,
    autoOpenOnConnect: Boolean,
    callSettings: CallAncSettings,
    sleepTimerRemainingSec: Int?,
    sleepTimerSelectedMin: Int?,
    supportedModelCount: Int,
    supportsUpdateCheck: Boolean = false,
    updateState: UpdateCheckState = UpdateCheckState.Idle,
    onCheckForUpdates: () -> Unit = {},
    onToggleTheme: (Boolean) -> Unit,
    onToggleAutoSelect: (Boolean) -> Unit,
    onToggleKeepBackgroundService: (Boolean) -> Unit,
    onToggleAutoOpenOnConnect: (Boolean) -> Unit,
    onUpdateCallSettings: ((CallAncSettings) -> CallAncSettings) -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onBack: () -> Unit,
) {
    val tokens = rememberNothingSurfaceTokens()
    val haptics = rememberNothingHaptics()
    val type = LocalType.current
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var canDrawOverlays by remember {
        mutableStateOf(if (inspection) false else Settings.canDrawOverlays(context))
    }
    DisposableEffect(lifecycleOwner, inspection) {
        val obs = LifecycleEventObserver { _, event ->
            if (!inspection && event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header matching HomeScreen / ControlsScreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "PREFERENCES",
                    fontFamily = DotoFont,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = 1.6.sp,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "APPEARANCE · BEHAVIOR · UTILITIES",
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(10.dp))

            Surface(
                onClick = {
                    haptics.click()
                    onBack()
                },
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
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Back",
                        tint = tokens.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Text("BACK", style = type.monoLabel, color = tokens.onSurface)
                }
            }
        }

        // 1. Appearance (Nothing OLED Dark vs Crisp Light Studio Selector)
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
                    Text(
                        text = "APPEARANCE",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 1.4.sp,
                        color = tokens.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ThemeOptionTile(
                            title = "OLED DARK",
                            subtitle = "Pure black studio",
                            selected = darkTheme,
                            previewBg = Color(0xFF060608),
                            previewCard = Color(0xFF131317),
                            previewInk = Color(0xFFF4F4F6),
                            tokens = tokens,
                            modifier = Modifier.weight(1f),
                            isDarkIcon = true,
                            onClick = {
                                haptics.tick()
                                onToggleTheme(true)
                            },
                        )
                        ThemeOptionTile(
                            title = "CRISP LIGHT",
                            subtitle = "Alabaster matte",
                            selected = !darkTheme,
                            previewBg = Color(0xFFF3F3F6),
                            previewCard = Color(0xFFFFFFFF),
                            previewInk = Color(0xFF121216),
                            tokens = tokens,
                            modifier = Modifier.weight(1f),
                            isDarkIcon = false,
                            onClick = {
                                haptics.tick()
                                onToggleTheme(false)
                            },
                        )
                    }
                }
            }
        }

        // 2. Connection & Home Bay Behavior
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
                    text = "CONNECTION & UX",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                    color = tokens.onSurfaceVariant,
                )
                NothingPillSwitchRow(
                    title = "Auto-Select Connected Device",
                    subtitle = "Focus newly connected Bluetooth earbuds in the Home bay",
                    checked = autoSelectConnected,
                    tokens = tokens,
                    onCheckedChange = onToggleAutoSelect,
                )
                NothingPillSwitchRow(
                    title = "Run in Background",
                    subtitle = "Keep persistent notification & earbud link active for On-Call ANC when minimized",
                    checked = keepBackgroundService,
                    tokens = tokens,
                    onCheckedChange = onToggleKeepBackgroundService,
                )
                NothingPillSwitchRow(
                    title = "Auto-Open on Headset Connect",
                    subtitle = if (canDrawOverlays) {
                        "Launch OpenBuds automatically when supported Bluetooth earbuds connect"
                    } else {
                        "Shows tap-to-open alert; grant Display Over Other Apps for instant pop-up"
                    },
                    checked = autoOpenOnConnect,
                    tokens = tokens,
                    onCheckedChange = onToggleAutoOpenOnConnect,
                )
                if (autoOpenOnConnect) {
                    if (!canDrawOverlays) {
                        Surface(
                            onClick = {
                                haptics.tick()
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = tokens.nothingRed.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, tokens.nothingRed),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = tokens.nothingRed,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "ALLOW OVERLAY FOR INSTANT LAUNCH",
                                    style = type.monoLabel,
                                    color = tokens.nothingRed,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "INSTANT POP-UP READY · SUPPORTED DEVICES ONLY",
                            style = type.monoLabel,
                            color = tokens.statusActive,
                        )
                    }
                }
                Surface(
                    onClick = {
                        haptics.tick()
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = CircleShape,
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = tokens.onSurface,
                            modifier = Modifier.size(15.dp),
                        )
                        Text("SYSTEM BLUETOOTH SETTINGS", style = type.monoLabel, color = tokens.onSurface)
                    }
                }
            }
        }

        // 3. Call Noise Control Automation Defaults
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
                    text = "ON-CALL AUTOMATION",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                    color = tokens.onSurfaceVariant,
                )
                NothingPillSwitchRow(
                    title = "Auto-Switch Mode During Calls",
                    subtitle = "Switch ANC or Transparency automatically on cellular/VoIP calls",
                    checked = callSettings.enabled,
                    tokens = tokens,
                    onCheckedChange = { enabled -> onUpdateCallSettings { it.copy(enabled = enabled) } },
                )
                NothingPillSwitchRow(
                    title = "Restore Mode After Call",
                    subtitle = "Revert to previous listening mode when the call ends",
                    checked = callSettings.restorePreviousOnEnd,
                    tokens = tokens,
                    onCheckedChange = { restore -> onUpdateCallSettings { it.copy(restorePreviousOnEnd = restore) } },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(NoiseMode.ANC to "CALL: ANC", NoiseMode.TRANSPARENCY to "CALL: TRANSPARENCY")
                    modes.forEach { (mode, label) ->
                        val active = callSettings.targetModeDuringCall == mode
                        Surface(
                            onClick = {
                                haptics.tick()
                                onUpdateCallSettings { it.copy(targetModeDuringCall = mode) }
                            },
                            shape = CircleShape,
                            color = if (active) tokens.nothingRed else tokens.surfaceContainer,
                            border = BorderStroke(1.dp, if (active) tokens.nothingRed else tokens.outlineVariant),
                        ) {
                            Text(
                                text = label,
                                style = type.monoLabel,
                                color = if (active) tokens.onPrimaryContainer else tokens.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }

        // 4. Playback Sleep Timer (presets + Custom duration)
        SleepTimerCard(
            remainingSeconds = sleepTimerRemainingSec,
            selectedMinutes = sleepTimerSelectedMin,
            tokens = tokens,
            onStartTimer = onStartSleepTimer,
            onCancelTimer = onCancelSleepTimer,
        )

        // 5. Open Source & License Info Card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "OPENBUDS v${BuildConfig.VERSION_NAME} · GPL-3.0-OR-LATER",
                        style = type.monoLabel,
                        color = tokens.onSurfaceVariant,
                    )
                    Text("$supportedModelCount MODELS", style = type.monoLabel, color = tokens.onSurface)
                }
                Text(
                    text = if (supportsUpdateCheck) {
                        "GitHub release build. Connects to GitHub Releases only when you tap Check for Updates."
                    } else {
                        "100% offline Bluetooth control with zero internet permission. Source code and device catalog contributions are welcome on GitHub."
                    },
                    style = type.bodySmall,
                    color = tokens.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = {
                            haptics.tick()
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_REPO_URL))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        shape = CircleShape,
                        color = tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = tokens.onSurface,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "GITHUB.COM/NITH-IN7/OPEN-BUDS",
                                style = type.monoLabel,
                                color = tokens.onSurface,
                            )
                        }
                    }
                    if (supportsUpdateCheck) {
                        val checking = updateState is UpdateCheckState.Checking
                        Surface(
                            onClick = {
                                if (!checking) {
                                    haptics.tick()
                                    onCheckForUpdates()
                                }
                            },
                            shape = CircleShape,
                            color = if (checking) tokens.nothingRed else tokens.surfaceContainer,
                            border = BorderStroke(1.dp, if (checking) tokens.nothingRed else tokens.outlineVariant),
                        ) {
                            Text(
                                text = if (checking) "CHECKING…" else "CHECK FOR UPDATES",
                                style = type.monoLabel,
                                color = if (checking) tokens.onPrimaryContainer else tokens.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
                if (supportsUpdateCheck) {
                    when (updateState) {
                        UpdateCheckState.Idle, UpdateCheckState.Checking -> Unit
                        is UpdateCheckState.UpToDate -> Text(
                            text = "UP TO DATE (v${updateState.currentVersion})",
                            style = type.monoLabel,
                            color = tokens.statusActive,
                        )
                        is UpdateCheckState.Failed -> Text(
                            text = updateState.message,
                            style = type.bodySmall,
                            color = tokens.nothingRed,
                        )
                        is UpdateCheckState.Available -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "UPDATE AVAILABLE: ${updateState.release.tagName}",
                                    style = type.monoLabel,
                                    color = tokens.nothingRed,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    onClick = {
                                        haptics.tick()
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(updateState.release.htmlUrl))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                    shape = CircleShape,
                                    color = tokens.nothingRed,
                                ) {
                                    Text(
                                        text = "VIEW RELEASE",
                                        style = type.monoLabel,
                                        color = tokens.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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

@Composable
private fun ThemeOptionTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    previewBg: Color,
    previewCard: Color,
    previewInk: Color,
    tokens: NothingSurfaceTokens,
    isDarkIcon: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val type = LocalType.current
    val borderColor = animateColorAsState(
        targetValue = if (selected) tokens.nothingRed else tokens.outlineVariant,
        animationSpec = tween(180),
        label = "themeTileBorder",
    ).value

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(previewBg, RoundedCornerShape(12.dp))
                    .padding(6.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 6.dp.toPx()
                    var x = 4.dp.toPx()
                    while (x < size.width) {
                        var y = 4.dp.toPx()
                        while (y < size.height) {
                            drawCircle(
                                color = previewInk.copy(alpha = 0.14f),
                                radius = 0.8.dp.toPx(),
                                center = Offset(x, y),
                            )
                            y += step
                        }
                        x += step
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.72f)
                        .height(16.dp)
                        .background(previewCard, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(6.dp)
                            .background(if (selected) tokens.nothingRed else previewInk.copy(alpha = 0.4f), CircleShape),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = title,
                        style = type.monoLabel,
                        color = if (selected) tokens.onSurface else tokens.onSurfaceVariant,
                    )
                    Text(
                        text = subtitle,
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (isDarkIcon) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    contentDescription = null,
                    tint = if (selected) tokens.nothingRed else tokens.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PreferencesScreenPreview() {
    OpenBudsTheme(darkTheme = true) {
        PreferencesScreen(
            darkTheme = true,
            autoSelectConnected = true,
            keepBackgroundService = true,
            autoOpenOnConnect = true,
            callSettings = CallAncSettings(),
            sleepTimerRemainingSec = 740,
            sleepTimerSelectedMin = 15,
            supportedModelCount = 326,
            onToggleTheme = {},
            onToggleAutoSelect = {},
            onToggleKeepBackgroundService = {},
            onToggleAutoOpenOnConnect = {},
            onUpdateCallSettings = {},
            onStartSleepTimer = {},
            onCancelSleepTimer = {},
            onBack = {},
        )
    }
}
