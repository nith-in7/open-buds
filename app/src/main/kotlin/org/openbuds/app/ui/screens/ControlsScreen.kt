// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbuds.app.service.CallAncSettings
import org.openbuds.app.ui.DeviceTab
import org.openbuds.app.ui.components.CallNoiseControlCard
import org.openbuds.app.ui.components.CockpitTouchMapCard
import org.openbuds.app.ui.components.DeviceBottomNavBar
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture

@Composable
fun ControlsScreen(
    state: EarbudState,
    callSettings: CallAncSettings,
    callActive: Boolean = false,
    onAction: (ProtocolAction) -> Unit,
    onUpdateCallSettings: ((CallAncSettings) -> CallAncSettings) -> Unit,
    onDisconnect: () -> Unit,
) {
    val tokens = rememberNothingSurfaceTokens()
    val type = LocalType.current
    val hasTouch = state.capabilities.hasTouchCustomization &&
        state.capabilities.supportedTouchGestures.isNotEmpty()
    val hasNoiseControl = state.capabilities.hasAnc || state.capabilities.hasTransparency

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Top Controls Header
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
                    text = "CONTROLS",
                    fontFamily = DotoFont,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = 1.6.sp,
                    color = tokens.onSurface,
                )
                Text(
                    text = "${state.deviceName.ifEmpty { "EARBUDS" }.uppercase()} · GESTURES & CALL RULES",
                    style = type.monoLabel,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(10.dp))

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

        // 1. Touch Map (Cockpit Dual-Bud Touch Matrix)
        if (hasTouch) {
            CockpitTouchMapCard(
                state = state,
                tokens = tokens,
                onAction = onAction,
            )
        } else {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.surfaceLow,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("TOUCH MAP", style = type.monoLabel, color = tokens.onSurfaceVariant)
                    Text(
                        text = "This Bluetooth headset does not expose configurable touch gestures over vendor protocol.",
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                    )
                }
            }
        }

        // 2. Call Automation (On-Call Noise Control)
        if (hasNoiseControl) {
            CallNoiseControlCard(
                callSettings = callSettings,
                callActive = callActive,
                hasAnc = state.capabilities.hasAnc,
                hasTransparency = state.capabilities.hasTransparency,
                tokens = tokens,
                onUpdateCallSettings = onUpdateCallSettings,
            )
        } else {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.surfaceLow,
                border = BorderStroke(1.dp, tokens.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("CALL AUTOMATION", style = type.monoLabel, color = tokens.onSurfaceVariant)
                    Text(
                        text = "On-call ANC / Transparency switching is unavailable because this headset has no active noise control.",
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun previewControlsState(): EarbudState = EarbudState(
    connected = true,
    deviceName = "SANDY",
    brand = "Jabra",
    protocolName = "Jabra GNP",
    touchMappings = mapOf(
        TouchGesture.SINGLE_LEFT to TouchAction.NOISE_CONTROL,
        TouchGesture.DOUBLE_LEFT to TouchAction.VOICE_ASSISTANT,
        TouchGesture.TRIPLE_LEFT to TouchAction.NONE,
        TouchGesture.SINGLE_RIGHT to TouchAction.PLAY_PAUSE,
        TouchGesture.DOUBLE_RIGHT to TouchAction.NEXT_TRACK,
        TouchGesture.TRIPLE_RIGHT to TouchAction.PREV_TRACK,
    ),
    capabilities = DeviceCapabilities(
        hasAnc = true,
        hasTransparency = true,
        hasTouchCustomization = true,
        supportedTouchGestures = listOf(
            TouchGesture.SINGLE_LEFT,
            TouchGesture.DOUBLE_LEFT,
            TouchGesture.TRIPLE_LEFT,
            TouchGesture.SINGLE_RIGHT,
            TouchGesture.DOUBLE_RIGHT,
            TouchGesture.TRIPLE_RIGHT,
        ),
        supportedTouchActions = listOf(
            TouchAction.NOISE_CONTROL,
            TouchAction.PLAY_PAUSE,
            TouchAction.NEXT_TRACK,
            TouchAction.PREV_TRACK,
            TouchAction.VOICE_ASSISTANT,
            TouchAction.NONE,
        ),
    ),
)

@Preview(showBackground = true, widthDp = 390, heightDp = 960)
@Composable
private fun ControlsScreenPreview() {
    val state = remember { previewControlsState() }
    OpenBudsTheme(darkTheme = true) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                ControlsScreen(
                    state = state,
                    callSettings = CallAncSettings(
                        enabled = true,
                        targetModeDuringCall = NoiseMode.TRANSPARENCY,
                        restorePreviousOnEnd = true,
                        debounceMs = 750L,
                    ),
                    callActive = true,
                    onAction = {},
                    onUpdateCallSettings = {},
                    onDisconnect = {},
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.CONTROLS,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 960)
@Composable
private fun ControlsScreenLightPreview() {
    val state = remember { previewControlsState() }
    OpenBudsTheme(darkTheme = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                ControlsScreen(
                    state = state,
                    callSettings = CallAncSettings(
                        enabled = true,
                        targetModeDuringCall = NoiseMode.ANC,
                        restorePreviousOnEnd = true,
                        debounceMs = 500L,
                    ),
                    callActive = false,
                    onAction = {},
                    onUpdateCallSettings = {},
                    onDisconnect = {},
                )
            }
            DeviceBottomNavBar(
                selectedTab = DeviceTab.CONTROLS,
                onSelectTab = {},
                tokens = rememberNothingSurfaceTokens(),
            )
        }
    }
}
