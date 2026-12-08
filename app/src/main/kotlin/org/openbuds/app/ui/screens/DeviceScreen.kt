// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.openbuds.app.bluetooth.ProbeReport
import org.openbuds.app.data.CatalogSyncStatus
import org.openbuds.app.ui.components.ChipButton
import org.openbuds.app.ui.components.NothingCard
import org.openbuds.app.ui.components.NothingToggleRow
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.ModelSpec
import org.openbuds.protocol.demo.DemoDriver

@Composable
fun DeviceScreen(
    state: EarbudState,
    probeReport: ProbeReport?,
    deviceCatalog: DeviceCatalog = DeviceCatalog(),
    matchedCatalogModel: ModelSpec? = null,
    catalogSyncStatus: CatalogSyncStatus = CatalogSyncStatus(),
    isRinging: Boolean = false,
    isProbing: Boolean = false,
    darkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    onRunProbe: () -> Unit,
    onImportCatalogJson: (String) -> Unit = {},
    onResetCatalog: () -> Unit = {},
    onFindStart: (Boolean, Boolean) -> Unit,
    onFindStop: () -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("DEVICE", style = type.dotTitle, color = pal.textPrimary)

        NothingCard {
            Text("HARDWARE & FIRMWARE", style = type.monoLabel, color = pal.textSecondary)
            Spacer(Modifier.height(10.dp))
            InfoRow("Model", state.modelName.ifEmpty { state.deviceName })
            InfoRow("Brand", state.brand)
            InfoRow("Firmware", state.firmware.ifEmpty { "Unknown / Read-only" })
            InfoRow("Protocol", state.protocolName)
        }

        NothingCard {
            val isSingleUnit = state.formFactor == UiFormFactor.NECKBAND ||
                state.formFactor == UiFormFactor.OVER_EAR
            Text(
                if (isSingleUnit) "FIND MY HEADSET" else "FIND MY EARBUDS",
                style = type.monoLabel,
                color = pal.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (state.capabilities.hasFindMyBuds) {
                    "Triggers the headset's built-in locator chime."
                } else {
                    "Plays a high-frequency locator tone routed over Bluetooth audio."
                },
                style = type.bodySmall,
                color = pal.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isSingleUnit) {
                    ChipButton("RING HEADSET", selected = false) {
                        onFindStart(true, true)
                    }
                } else {
                    ChipButton("RING LEFT", selected = false) {
                        onFindStart(true, false)
                    }
                    ChipButton("RING RIGHT", selected = false) {
                        onFindStart(false, true)
                    }
                }
                if (isRinging) {
                    ChipButton("STOP", selected = true, onClick = onFindStop)
                }
            }
        }

        NothingCard {
            Text("APPEARANCE", style = type.monoLabel, color = pal.textSecondary)
            NothingToggleRow(
                title = "OLED Dark Theme",
                subtitle = "Switch between OLED Dark and Crisp Light",
                checked = darkTheme,
                onCheckedChange = onToggleTheme,
            )
        }

        NothingCard {
            Text("OPENBUDS · GPL-3.0-OR-LATER", style = type.monoLabel, color = pal.textSecondary)
            Spacer(Modifier.height(4.dp))
            Text(
                "100% offline Bluetooth control with zero internet permission. Fonts: Doto & IBM Plex (SIL OFL 1.1).",
                style = type.bodySmall,
                color = pal.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            ChipButton("SOURCE ON GITHUB", selected = false) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/nith-in7/open-buds"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DeviceScreenPreview() {
    val previewState = remember { DemoDriver.forFamily(DriverFamily.BOAT_BES).state.value }
    OpenBudsTheme(darkTheme = true) {
        DeviceScreen(
            state = previewState,
            probeReport = null,
            darkTheme = true,
            onToggleTheme = {},
            onRunProbe = {},
            onFindStart = { _, _ -> },
            onFindStop = {},
        )
    }
}
