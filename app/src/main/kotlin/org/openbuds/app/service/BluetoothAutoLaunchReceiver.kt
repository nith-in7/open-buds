// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.openbuds.app.MainActivity
import org.openbuds.app.OpenBudsApp
import org.openbuds.app.R
import org.openbuds.protocol.DeviceFingerprint
import org.openbuds.protocol.DeviceIdentifier
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.ProtocolRegistry
import java.util.concurrent.ConcurrentHashMap

/**
 * Listens for A2DP / HFP profile connections on Android and automatically opens OpenBuds
 * (via user-granted Display Over Other Apps permission, or a tap-to-open alert notification)
 * when a supported Bluetooth audio headset connects.
 */
class BluetoothAutoLaunchReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
            action != BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED
        ) {
            return
        }
        val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
        if (profileState != BluetoothProfile.STATE_CONNECTED) return

        val app = context.applicationContext as? OpenBudsApp ?: return
        if (!app.userPrefs.autoOpenOnConnect.value) return
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val device = extractBluetoothDevice(intent) ?: return
        val address = device.address ?: return
        val hardwareName = runCatching { device.name }.getOrNull() ?: address
        val uuids = runCatching { device.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrElse { emptyList() }

        val overrideRaw = context.getSharedPreferences("openbuds_overrides", Context.MODE_PRIVATE)
            .getString(address, null)
        val overrideFamily = overrideRaw?.let { runCatching { DriverFamily.valueOf(it) }.getOrNull() }
        val catalogSpec = app.catalogRepo.findModel(hardwareName)
        val factory = if (overrideFamily != null) {
            ProtocolRegistry.byFamily(overrideFamily)
        } else {
            ProtocolRegistry.resolve(DeviceFingerprint(hardwareName, address, uuids), catalogSpec)
        }
        val effectiveFamily = overrideFamily
            ?: factory?.family
            ?: DeviceIdentifier.identify(hardwareName, uuids, address).family
        if (effectiveFamily == DriverFamily.UNIVERSAL_ONLY) return

        val now = SystemClock.elapsedRealtime()
        val prev = recentLaunches[address.uppercase()]
        if (prev != null && now - prev < DEBOUNCE_WINDOW_MS) return
        recentLaunches[address.uppercase()] = now

        val alias = context.getSharedPreferences("openbuds_overrides", Context.MODE_PRIVATE)
            .getString("alias:${address.uppercase()}", null)
            ?.takeIf { it.isNotBlank() }
        val displayName = alias ?: hardwareName

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_FOCUS_HOME_ADDRESS, address)
        }

        val launchedDirectly = if (Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (!launchedDirectly) {
            postAutoOpenNotification(context, displayName, launchIntent)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun postAutoOpenNotification(context: Context, deviceName: String, launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            LAUNCH_CHANNEL_ID,
            "Headset Auto-Launch",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Quick-launch prompt when supported Bluetooth earbuds connect"
        }
        nm.createNotificationChannel(ch)

        val pi = PendingIntent.getActivity(
            context,
            deviceName.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, LAUNCH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_anc)
            .setContentTitle("$deviceName Connected")
            .setContentText("Tap to open OpenBuds controls")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .build()
        nm.notify(LAUNCH_NOTIFICATION_ID, notification)
    }

    companion object {
        const val EXTRA_AUTO_CONNECT_ADDRESS = "extra_auto_connect_address"
        const val EXTRA_FOCUS_HOME_ADDRESS = "extra_focus_home_address"
        private const val LAUNCH_CHANNEL_ID = "openbuds_autolaunch"
        private const val LAUNCH_NOTIFICATION_ID = 1002
        private const val DEBOUNCE_WINDOW_MS = 15_000L
        private val recentLaunches = ConcurrentHashMap<String, Long>()
    }
}
