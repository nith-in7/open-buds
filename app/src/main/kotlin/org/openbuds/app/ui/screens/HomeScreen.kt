// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.bluetooth.DeviceActionResult
import org.openbuds.app.bluetooth.PairedEarbudItem
import org.openbuds.app.ui.DeviceTab
import org.openbuds.app.ui.components.AcousticNoiseControlCard
import org.openbuds.app.ui.components.ChipButton
import org.openbuds.app.ui.components.DeviceBottomNavBar
import org.openbuds.app.ui.components.DeviceInfoThemeSheet
import org.openbuds.app.ui.components.FindMyBudsCard
import org.openbuds.app.ui.components.HardwareShowcaseCard
import org.openbuds.app.ui.components.QuickSwitchSpec
import org.openbuds.app.ui.components.QuickSwitchesCard
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.motion.HeroCardBoundsTransform
import org.openbuds.app.ui.motion.NothingStaggeredEntrance
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun HomeScreen(
    state: EarbudState,
    onAction: (ProtocolAction) -> Unit,
    onNavigateTab: (Int) -> Unit,
    onDisconnect: () -> Unit,
    isRinging: Boolean = false,
    darkTheme: Boolean = true,
    onToggleTheme: (Boolean) -> Unit = {},
    onFindStart: (Boolean, Boolean) -> Unit = { _, _ -> },
    onFindStop: () -> Unit = {},
    activeDeviceAddress: String? = null,
    activePairedItem: PairedEarbudItem? = null,
    sleepTimerRemainingSec: Int? = null,
    onRenameDevice: ((String, String) -> DeviceActionResult)? = null,
    onDisconnectAudio: ((String, (DeviceActionResult) -> Unit) -> Unit)? = null,
    onUnpairDevice: ((String) -> DeviceActionResult)? = null,
    isDisconnecting: Boolean = false,
    onDisconnectAnimationFinished: (() -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    skipIntroSpin: Boolean = false,
) {
    val tokens = rememberNothingSurfaceTokens()
    val type = LocalType.current
    var showInfoSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Top Device Header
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
                val titleSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                    with(sharedTransitionScope) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "hero-device-title"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = HeroCardBoundsTransform,
                            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
                        )
                    }
                } else {
                    Modifier
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = state.deviceName.ifEmpty { "EARBUDS" }.uppercase(),
                        fontFamily = DotoFont,
                        fontSize = 30.sp,
                        lineHeight = 34.sp,
                        letterSpacing = 1.6.sp,
                        color = tokens.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleSharedModifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.connected) tokens.statusActive else tokens.nothingRed,
                                CircleShape,
                            ),
                    )
                }
                val connStatus = if (state.connected) "CONNECTED" else "DISCONNECTED"
                val driverText = if (state.protocolName.startsWith(state.brand, ignoreCase = true)) {
                    state.protocolName.uppercase()
                } else {
                    "${state.brand.uppercase()} · ${state.protocolName.uppercase()}"
                }
                val codecPart = activePairedItem?.codecSummary?.uppercase()?.let { " · $it" }.orEmpty()
                val sleepPart = sleepTimerRemainingSec?.let { sec ->
                    " · SLEEP ${"%d:%02d".format(sec / 60, sec % 60)}"
                }.orEmpty()
                Text(
                    text = "$driverText$codecPart · $connStatus$sleepPart",
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { showInfoSheet = true },
                    shape = CircleShape,
                    color = tokens.surfaceContainer,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Device settings",
                            tint = tokens.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Surface(
                    onClick = onDisconnect,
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
                            contentDescription = "Back to devices",
                            tint = tokens.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "DEVICES",
                            style = type.monoLabel,
                            color = tokens.onSurface,
                        )
                    }
                }
            }
        }

        if (state.lastError != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.surfaceLow,
                border = BorderStroke(1.dp, tokens.nothingRed),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("LINK NOTICE", style = type.monoLabel, color = tokens.nothingRed)
                    Text(state.lastError ?: "", style = type.bodySmall, color = tokens.onSurfaceVariant)
                }
            }
        }

        // 1. Hardware Telemetry
        val heroCardModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
            with(sharedTransitionScope) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "hero-bay-card"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = HeroCardBoundsTransform,
                )
            }
        } else {
            Modifier
        }
        HardwareShowcaseCard(
            state = state,
            tokens = tokens,
            modifier = heroCardModifier,
            isDisconnecting = isDisconnecting,
            onDisconnectAnimationFinished = onDisconnectAnimationFinished,
            skipIntroSpin = skipIntroSpin,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
        )

        val hasNoiseControl = state.capabilities.hasAnc || state.capabilities.hasTransparency
        val hasVendorControls = hasNoiseControl ||
            state.capabilities.hasSpatialAudio ||
            state.capabilities.hasTouchCustomization ||
            state.capabilities.hasWearDetection ||
            state.capabilities.hasLowLatency ||
            state.capabilities.hasDualConnection

        // 2. Noise Control
        NothingStaggeredEntrance(index = 0) {
            if (hasNoiseControl) {
                AcousticNoiseControlCard(
                    state = state,
                    tokens = tokens,
                    onAction = onAction,
                )
            } else if (!hasVendorControls) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = tokens.surfaceLow,
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("UNIVERSAL MODE ACTIVE", style = type.monoLabel, color = tokens.onSurfaceVariant)
                        Text(
                            text = "Phone-side Pro EQ and Find My Earbuds are ready for this Bluetooth headset.",
                            style = type.bodySmall,
                            color = tokens.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChipButton("OPEN SOUND EQ", selected = true) { onNavigateTab(1) }
                        }
                    }
                }
            }
        }

        // 3. Sensor Controls (In-Ear Detection, Low Latency, Dual Connection)
        val sensorSwitches = buildSensorSwitchSpecs(state, onAction)
        if (sensorSwitches.isNotEmpty()) {
            NothingStaggeredEntrance(index = 1) {
                QuickSwitchesCard(
                    switches = sensorSwitches,
                    tokens = tokens,
                    title = "SENSOR CONTROLS",
                )
            }
        }

        // 4. Find My Earbuds (2-Column Interactive Sonar Ping)
        NothingStaggeredEntrance(index = if (sensorSwitches.isNotEmpty()) 2 else 1) {
            FindMyBudsCard(
                formFactor = state.formFactor,
                hasNativeFind = state.capabilities.hasFindMyBuds,
                isRinging = isRinging,
                tokens = tokens,
                onFindStart = onFindStart,
                onFindStop = onFindStop,
            )
        }
    }

    if (showInfoSheet) {
        DeviceInfoThemeSheet(
            state = state,
            deviceAddress = activeDeviceAddress,
            pairedItem = activePairedItem,
            darkTheme = darkTheme,
            tokens = tokens,
            onToggleTheme = onToggleTheme,
            onRenameDevice = onRenameDevice,
            onDisconnectAudio = onDisconnectAudio,
            onUnpairDevice = onUnpairDevice,
            onDismiss = { showInfoSheet = false },
        )
    }
}

private fun buildSensorSwitchSpecs(
    state: EarbudState,
    onAction: (ProtocolAction) -> Unit,
): List<QuickSwitchSpec> = buildList {
    if (state.capabilities.hasWearDetection) {
        val wearSub = if (state.leftWorn != null || state.rightWorn != null) {
            val l = when (state.leftWorn) {
                true -> "In Ear"
                false -> "Out"
                null -> "--"
            }
            val r = when (state.rightWorn) {
                true -> "In Ear"
                false -> "Out"
                null -> "--"
            }
            "Auto-pause playback · L: $l · R: $r"
        } else {
            "Auto-pause playback when removing an earbud"
        }
        add(
            QuickSwitchSpec(
                title = "In-Ear Detection",
                subtitle = wearSub,
                checked = state.wearDetection,
                onToggle = { onAction(ProtocolAction.SetWearDetection(it)) },
            ),
        )
    }
    if (state.capabilities.hasLowLatency) {
        add(
            QuickSwitchSpec(
                title = "Low Latency / Game Mode",
                subtitle = "Reduces audio-video lag during gaming",
                checked = state.lowLatency,
                onToggle = { onAction(ProtocolAction.SetLowLatency(it)) },
            ),
        )
    }
    if (state.capabilities.hasDualConnection) {
        add(
            QuickSwitchSpec(
                title = "Dual Connection",
                subtitle = "Stay connected to two devices at once",
                checked = state.dualConnection,
                onToggle = { onAction(ProtocolAction.SetDualConnection(it)) },
            ),
        )
    }
}

internal fun previewDeviceTabState(): EarbudState = EarbudState(
    connected = true,
    deviceName = "SANDY",
    brand = "Jabra",
    modelName = "Jabra Elite 10",
    protocolName = "Jabra GNP",
    battery = BatteryStatus(
        left = BatteryUnit(percent = 80),
        case = BatteryUnit(percent = 60),
        right = BatteryUnit(percent = 80),
    ),
    noiseMode = NoiseMode.ANC,
    wearDetection = true,
    capabilities = DeviceCapabilities(
        hasAnc = true,
        hasTransparency = true,
        hasWearDetection = true,
    ),
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 1120)
@Composable
private fun HomeScreenPreview() {
    val state = remember { previewDeviceTabState() }
    OpenBudsTheme(darkTheme = true) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                HomeScreen(
                    state = state,
                    onAction = {},
                    onNavigateTab = {},
                    onDisconnect = {},
                    isRinging = false,
                    darkTheme = true,
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.DEVICE,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 1120)
@Composable
private fun HomeScreenLightPreview() {
    val state = remember { previewDeviceTabState().copy(noiseMode = NoiseMode.TRANSPARENCY) }
    OpenBudsTheme(darkTheme = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                HomeScreen(
                    state = state,
                    onAction = {},
                    onNavigateTab = {},
                    onDisconnect = {},
                    isRinging = true,
                    darkTheme = false,
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.DEVICE,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}
