// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.openbuds.app.MainActivity
import org.openbuds.app.OpenBudsApp
import org.openbuds.app.R
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction

/** Foreground service keeping the earbud link and On-Call Auto ANC alive with live battery status. */
class EarbudsService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val app = application as OpenBudsApp
        val initial = app.connectionManager.state.value
        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(
                    initial.deviceName.ifEmpty { "OpenBuds" },
                    if (initial.connected) "Connected" else "Disconnecting",
                ),
            )
        } catch (se: SecurityException) {
            android.util.Log.w("OpenBudsService", "startForeground blocked by missing permission: ${se.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!initial.connected) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        observeJob?.cancel()
        observeJob = scope.launch {
            app.connectionManager.state.collect { st ->
                if (!st.connected) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val bat = listOfNotNull(
                    st.battery.left.percent?.let { "L $it%" },
                    st.battery.case.percent?.let { "C $it%" },
                    st.battery.right.percent?.let { "R $it%" },
                    st.battery.single.percent?.let { "$it%" },
                ).joinToString(" · ").ifEmpty { "Battery pending" }
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification(st.deviceName.ifEmpty { "OpenBuds" }, "${st.noiseMode.name} · $bat"))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Connected Earbuds", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_anc)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "openbuds_connected"
        private const val NOTIFICATION_ID = 1001
    }
}

/** System-bound service woken by CompanionDeviceManager when associated earbuds connect. */
@RequiresApi(Build.VERSION_CODES.S)
class EarbudsCompanionService : CompanionDeviceService() {
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        super.onDevicePresenceEvent(event)
        val app = application as? OpenBudsApp ?: return
        if (!app.userPrefs.keepBackgroundService.value) return
        if (Build.VERSION.SDK_INT >= 36) {
            if (event.event == DevicePresenceEvent.EVENT_BT_CONNECTED) {
                runCatching { startForegroundService(Intent(this, EarbudsService::class.java)) }
            }
        }
    }

    @Deprecated("Fallback for API 31-35")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        val app = application as? OpenBudsApp ?: return
        if (!app.userPrefs.keepBackgroundService.value) return
        runCatching { startForegroundService(Intent(this, EarbudsService::class.java)) }
    }
}

/** Quick Settings Tile cycling Off -> ANC -> Transparency directly from the shade. */
class AncTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as OpenBudsApp
        val st = app.connectionManager.state.value
        val hasNoiseControl = st.capabilities.hasAnc || st.capabilities.hasTransparency
        if (!st.connected || !hasNoiseControl) {
            syncTile()
            return
        }
        val next = when (st.noiseMode) {
            NoiseMode.OFF -> if (st.capabilities.hasAnc) NoiseMode.ANC else NoiseMode.TRANSPARENCY
            NoiseMode.ANC -> if (st.capabilities.hasTransparency) NoiseMode.TRANSPARENCY else NoiseMode.OFF
            NoiseMode.TRANSPARENCY -> NoiseMode.OFF
        }
        app.connectionManager.sendAction(ProtocolAction.SetNoiseMode(next))
        syncTile(overrideMode = next)
    }

    private fun syncTile(overrideMode: NoiseMode? = null) {
        val app = application as OpenBudsApp
        val st = app.connectionManager.state.value
        val tile = qsTile ?: return
        val hasNoiseControl = st.capabilities.hasAnc || st.capabilities.hasTransparency
        val displayMode = overrideMode ?: st.noiseMode
        tile.label = when {
            !st.connected -> "No Earbuds"
            !hasNoiseControl -> "No ANC"
            else -> displayMode.name
        }
        tile.state = when {
            !st.connected || !hasNoiseControl -> Tile.STATE_UNAVAILABLE
            st.noiseMode == NoiseMode.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.updateTile()
    }
}
