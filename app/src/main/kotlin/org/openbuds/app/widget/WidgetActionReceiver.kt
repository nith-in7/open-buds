// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.openbuds.app.MainActivity
import org.openbuds.app.OpenBudsApp
import org.openbuds.app.service.BluetoothAutoLaunchReceiver
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction

/**
 * Handles one-tap button actions from OpenBuds home screen widgets (ANC cycling/selection,
 * Game Mode, Spatial Audio, Dual Connection, Find Earbuds, and 15-minute Sleep Timer).
 */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? OpenBudsApp ?: return
        val action = intent.action ?: return
        val cm = app.connectionManager
        val snap = app.widgetUpdater.buildSnapshot()
        val state = cm.state.value
        val addr = intent.getStringExtra(EXTRA_ADDRESS) ?: snap.address

        when (action) {
            ACTION_TOGGLE_SLEEP_15M -> {
                if (app.sleepTimer.remainingSeconds.value != null) {
                    app.sleepTimer.cancel()
                } else {
                    app.sleepTimer.start(15)
                }
                app.widgetUpdater.requestRefresh()
                return
            }

            ACTION_TOGGLE_FIND -> {
                if (app.findPlayer.isRinging.value) {
                    app.findPlayer.stop()
                    if (state.connected && state.capabilities.hasFindMyBuds) {
                        cm.sendAction(ProtocolAction.RingEarbuds(left = false, right = false))
                    }
                } else if (state.connected && state.capabilities.hasFindMyBuds) {
                    cm.sendAction(ProtocolAction.RingEarbuds(left = true, right = true))
                } else {
                    app.findPlayer.start(left = true, right = true)
                }
                app.widgetUpdater.requestRefresh()
                return
            }
        }

        val effectiveCaps = if (state.connected) state.capabilities else snap.capabilities
        val effectiveMode = if (state.connected) state.noiseMode else snap.noiseMode
        val protocolAction: ProtocolAction? = when (action) {
            ACTION_CYCLE_NOISE -> {
                val next = when (effectiveMode) {
                    NoiseMode.OFF -> if (effectiveCaps.hasAnc) NoiseMode.ANC else NoiseMode.TRANSPARENCY
                    NoiseMode.ANC -> if (effectiveCaps.hasTransparency) NoiseMode.TRANSPARENCY else NoiseMode.OFF
                    NoiseMode.TRANSPARENCY -> NoiseMode.OFF
                }
                ProtocolAction.SetNoiseMode(next)
            }

            ACTION_SET_NOISE -> {
                val raw = intent.getStringExtra(EXTRA_NOISE_MODE)
                raw?.let { runCatching { NoiseMode.valueOf(it) }.getOrNull() }
                    ?.let { ProtocolAction.SetNoiseMode(it) }
            }

            ACTION_TOGGLE_GAME -> if (effectiveCaps.hasLowLatency) {
                val cur = if (state.connected) state.lowLatency else snap.lowLatency
                ProtocolAction.SetLowLatency(!cur)
            } else null

            ACTION_TOGGLE_SPATIAL -> if (effectiveCaps.hasSpatialAudio) {
                val cur = if (state.connected) state.spatialAudio else snap.spatialAudio
                ProtocolAction.SetSpatialAudio(!cur)
            } else null

            ACTION_TOGGLE_DUAL -> if (effectiveCaps.hasDualConnection) {
                val cur = if (state.connected) state.dualConnection else snap.dualConnection
                ProtocolAction.SetDualConnection(!cur)
            } else null

            else -> null
        }

        if (protocolAction == null) return

        val pending = goAsync()
        cm.dispatchWidgetAction(addr, protocolAction) { executed ->
            app.widgetUpdater.requestRefresh()
            if (!executed && !snap.isConnected && addr != null) {
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(BluetoothAutoLaunchReceiver.EXTRA_FOCUS_HOME_ADDRESS, addr)
                }
                runCatching { context.startActivity(openIntent) }
            }
            pending.finish()
        }
    }

    companion object {
        const val ACTION_CYCLE_NOISE = "org.openbuds.app.widget.ACTION_CYCLE_NOISE"
        const val ACTION_SET_NOISE = "org.openbuds.app.widget.ACTION_SET_NOISE"
        const val ACTION_TOGGLE_GAME = "org.openbuds.app.widget.ACTION_TOGGLE_GAME"
        const val ACTION_TOGGLE_SPATIAL = "org.openbuds.app.widget.ACTION_TOGGLE_SPATIAL"
        const val ACTION_TOGGLE_DUAL = "org.openbuds.app.widget.ACTION_TOGGLE_DUAL"
        const val ACTION_TOGGLE_FIND = "org.openbuds.app.widget.ACTION_TOGGLE_FIND"
        const val ACTION_TOGGLE_SLEEP_15M = "org.openbuds.app.widget.ACTION_TOGGLE_SLEEP_15M"
        const val EXTRA_ADDRESS = "extra_widget_address"
        const val EXTRA_NOISE_MODE = "extra_widget_noise_mode"
    }
}
