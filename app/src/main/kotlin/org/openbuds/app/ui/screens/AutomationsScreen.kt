// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong
import org.openbuds.app.service.CallAncSettings
import org.openbuds.app.ui.components.ChipButton
import org.openbuds.app.ui.components.NothingCard
import org.openbuds.app.ui.components.NothingToggleRow
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.NoiseMode

@Composable
fun AutomationsScreen(
    callSettings: CallAncSettings,
    callActive: Boolean,
    hasNoiseControl: Boolean = true,
    onUpdateCallSettings: ((CallAncSettings) -> CallAncSettings) -> Unit,
    onSimulateCall: (Boolean) -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    var debounceDraft by remember(callSettings.debounceMs) {
        mutableFloatStateOf(callSettings.debounceMs.toFloat())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("AUTOMATIONS", style = type.dotTitle, color = pal.textPrimary)
        NothingCard {
            Text("ON-CALL AUTO NOISE CONTROL", style = type.monoLabel, color = pal.accent)
            if (!hasNoiseControl) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "The active headset does not expose ANC or Transparency controls, so on-call switching will be skipped until a supported headset connects.",
                    style = type.bodySmall,
                    color = pal.textSecondary,
                )
            }
            Spacer(Modifier.height(6.dp))
            NothingToggleRow(
                title = "Auto-switch mode during calls",
                subtitle = "Detects cellular & VoIP calls (WhatsApp/Meet/Zoom) via AudioManager",
                checked = callSettings.enabled,
                onCheckedChange = { enabled -> onUpdateCallSettings { it.copy(enabled = enabled) } },
            )
            NothingToggleRow(
                title = "Restore previous mode after call",
                subtitle = "Automatically reverts when the call ends",
                checked = callSettings.restorePreviousOnEnd,
                onCheckedChange = { restore -> onUpdateCallSettings { it.copy(restorePreviousOnEnd = restore) } },
            )
            Spacer(Modifier.height(8.dp))
            Text("MODE DURING CALL", style = type.monoLabel, color = pal.textSecondary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipButton(
                    label = "ANC ON",
                    selected = callSettings.targetModeDuringCall == NoiseMode.ANC,
                    onClick = { onUpdateCallSettings { it.copy(targetModeDuringCall = NoiseMode.ANC) } },
                )
                ChipButton(
                    label = "TRANSPARENCY",
                    selected = callSettings.targetModeDuringCall == NoiseMode.TRANSPARENCY,
                    onClick = { onUpdateCallSettings { it.copy(targetModeDuringCall = NoiseMode.TRANSPARENCY) } },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("A2DP -> HFP DEBOUNCE: ${debounceDraft.roundToLong()} MS", style = type.monoLabel, color = pal.textSecondary)
            Slider(
                value = debounceDraft,
                onValueChange = { debounceDraft = it },
                onValueChangeFinished = {
                    val committed = debounceDraft.roundToLong()
                    onUpdateCallSettings { it.copy(debounceMs = committed) }
                },
                valueRange = 250f..1500f,
                colors = SliderDefaults.colors(thumbColor = pal.accent, activeTrackColor = pal.accent),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AutomationsScreenPreview() {
    OpenBudsTheme(darkTheme = true) {
        AutomationsScreen(
            callSettings = CallAncSettings(enabled = true),
            callActive = false,
            onUpdateCallSettings = {},
            onSimulateCall = {},
        )
    }
}
