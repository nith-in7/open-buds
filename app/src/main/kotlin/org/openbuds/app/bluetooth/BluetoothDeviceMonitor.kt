// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.openbuds.app.data.DeviceCatalogSyncRepository
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.DeviceFingerprint
import org.openbuds.protocol.DeviceIdentifier
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolRegistry
import java.util.concurrent.ConcurrentHashMap

data class SystemBatterySnapshot(
    val single: Int? = null,
    val left: BatteryUnit = BatteryUnit(),
    val right: BatteryUnit = BatteryUnit(),
    val case: BatteryUnit = BatteryUnit(),
)

data class DeviceActionResult(
    val succeeded: Boolean,
    val message: String,
    val openBluetoothSettings: Boolean = false,
)

data class PairedEarbudItem(
    val address: String,
    val name: String,
    val family: DriverFamily,
    val brandLabel: String,
    val isConnected: Boolean = false,
    val isAudioDevice: Boolean = true,
    val hardwareName: String = name,
    val isCustomAlias: Boolean = false,
    val codecSummary: String? = null,
    val activeProfiles: List<String> = emptyList(),
    val lastConnectedAtMs: Long = 0L,
)

/**
 * Tracks bonded devices, A2DP/HFP/GATT profile connection status, driver overrides, and ACL broadcasts.
 * Keeps discovery cleanly separated from active session transport/protocol handling.
 */
class BluetoothDeviceMonitor(
    private val context: Context,
    private val catalogRepo: DeviceCatalogSyncRepository,
    private val onDeviceDisconnected: (String) -> Unit = {},
    private val onBluetoothTurnedOff: () -> Unit = {},
    private val onBatteryLevelBroadcast: (String?, SystemBatterySnapshot) -> Unit = { _, _ -> },
) {
    private val btManager = context.getSystemService(BluetoothManager::class.java)
    val adapter: BluetoothAdapter? get() = btManager?.adapter

    private val prefs = context.getSharedPreferences("openbuds_overrides", Context.MODE_PRIVATE)
    private val a2dpConnected: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val hfpConnected: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val aclConnected: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val a2dpCodecs = ConcurrentHashMap<String, String>()
    private var receiver: BroadcastReceiver? = null

    private val _pairedDevices = MutableStateFlow<List<PairedEarbudItem>>(emptyList())
    val pairedDevices: StateFlow<List<PairedEarbudItem>> = _pairedDevices.asStateFlow()

    init {
        registerReceivers()
        queryConnectedAudioProfiles()
    }

    fun setDriverOverride(address: String, family: DriverFamily?) {
        prefs.edit {
            if (family == null) remove(address) else putString(address, family.name)
        }
        refreshPairedDevices()
    }

    fun getDriverOverride(address: String): DriverFamily? {
        val raw = prefs.getString(address, null) ?: return null
        return runCatching { DriverFamily.valueOf(raw) }.getOrNull()
    }

    fun getCustomAlias(address: String): String? =
        prefs.getString(aliasPrefKey(address), null)?.takeIf { it.isNotBlank() }

    @SuppressLint("MissingPermission")
    fun resolveDisplayName(address: String, fallbackName: String? = null): String {
        val custom = getCustomAlias(address)
        if (custom != null) return custom
        val dev = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        val sysAlias = if (Build.VERSION.SDK_INT >= 30 && dev != null && hasConnectPermission()) {
            runCatching { dev.alias }.getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        return sysAlias ?: fallbackName?.takeIf { it.isNotBlank() } ?: runCatching { dev?.name }.getOrNull() ?: address
    }

    @SuppressLint("MissingPermission")
    fun renameDevice(address: String, newName: String): DeviceActionResult {
        val trimmed = newName.trim()
        val dev = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        val key = aliasPrefKey(address)
        if (trimmed.isEmpty()) {
            prefs.edit { remove(key) }
            if (Build.VERSION.SDK_INT >= 31 && dev != null && hasConnectPermission()) {
                runCatching { dev.setAlias(null) }
            }
            refreshPairedDevices()
            return DeviceActionResult(succeeded = true, message = "Restored default Bluetooth name.")
        }

        var systemRenamed = false
        if (Build.VERSION.SDK_INT >= 31 && dev != null && hasConnectPermission()) {
            val code = runCatching { dev.setAlias(trimmed) }.getOrNull()
            systemRenamed = code == 0
        }
        if (systemRenamed) {
            prefs.edit { remove(key) }
        } else {
            prefs.edit { putString(key, trimmed) }
        }
        refreshPairedDevices()
        return if (systemRenamed) {
            DeviceActionResult(succeeded = true, message = "Renamed device to \"$trimmed\".")
        } else {
            DeviceActionResult(
                succeeded = true,
                message = "Saved \"$trimmed\" in OpenBuds (system rename requires Android Settings on this OS).",
                openBluetoothSettings = true,
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectBluetoothAudio(address: String, onComplete: (DeviceActionResult) -> Unit) {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled || !hasConnectPermission()) {
            onComplete(
                DeviceActionResult(
                    succeeded = false,
                    message = "Bluetooth unavailable or permission missing.",
                    openBluetoothSettings = true,
                ),
            )
            return
        }
        val dev = runCatching { btAdapter.getRemoteDevice(address) }.getOrNull()
        if (dev == null) {
            onComplete(DeviceActionResult(succeeded = false, message = "Device not found."))
            return
        }
        val profiles = intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
        var pending = profiles.size
        var anyDisconnected = false
        val finishIfDone = {
            if (pending == 0) {
                refreshPairedDevices()
                if (anyDisconnected) {
                    onComplete(DeviceActionResult(succeeded = true, message = "Bluetooth audio disconnected."))
                } else {
                    onComplete(
                        DeviceActionResult(
                            succeeded = false,
                            message = "Android restricted direct audio disconnect — use Bluetooth Settings.",
                            openBluetoothSettings = true,
                        ),
                    )
                }
            }
        }
        for (profileId in profiles) {
            val started = runCatching {
                btAdapter.getProfileProxy(
                    context,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                            val ok = runCatching {
                                if (proxy.connectedDevices.any { it.address.equals(address, ignoreCase = true) }) {
                                    proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
                                        .invoke(proxy, dev) as? Boolean ?: false
                                } else {
                                    false
                                }
                            }.getOrDefault(false)
                            if (ok) anyDisconnected = true
                            btAdapter.closeProfileProxy(profile, proxy)
                            pending -= 1
                            finishIfDone()
                        }

                        override fun onServiceDisconnected(profile: Int) {}
                    },
                    profileId,
                )
            }.getOrDefault(false)
            if (!started) {
                pending -= 1
                finishIfDone()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun unpairDevice(address: String): DeviceActionResult {
        prefs.edit {
            remove(address)
            remove(aliasPrefKey(address))
            remove(mruPrefKey(address))
            remove(capsPrefKey(address))
            remove(modePrefKey(address))
        }
        a2dpConnected.removeAll { it.equals(address, ignoreCase = true) }
        hfpConnected.removeAll { it.equals(address, ignoreCase = true) }
        aclConnected.removeAll { it.equals(address, ignoreCase = true) }
        a2dpCodecs.remove(address.uppercase())

        val dev = if (hasConnectPermission()) {
            runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        } else {
            null
        }
        val removed = dev != null && runCatching {
            dev.javaClass.getMethod("removeBond").invoke(dev) as? Boolean ?: false
        }.getOrDefault(false)
        refreshPairedDevices()
        return if (removed) {
            DeviceActionResult(succeeded = true, message = "Unpaired and forgot device.")
        } else {
            DeviceActionResult(
                succeeded = false,
                message = "Android blocked direct unpair — tap Forget inside Bluetooth Settings.",
                openBluetoothSettings = true,
            )
        }
    }

    private fun aliasPrefKey(address: String): String = "alias:${address.uppercase()}"

    private fun mruPrefKey(address: String): String = "mru:${address.uppercase()}"

    private fun capsPrefKey(address: String): String = "caps:${address.uppercase()}"

    private fun modePrefKey(address: String): String = "mode:${address.uppercase()}"

    fun markDeviceConnectedNow(address: String) {
        prefs.edit { putLong(mruPrefKey(address), System.currentTimeMillis()) }
    }

    fun getLastConnectedAtMs(address: String): Long = prefs.getLong(mruPrefKey(address), 0L)

    fun saveKnownCapabilities(address: String, caps: DeviceCapabilities) {
        var mask = 0
        if (caps.hasAnc) mask = mask or (1 shl 0)
        if (caps.hasTransparency) mask = mask or (1 shl 1)
        if (caps.hasLowLatency) mask = mask or (1 shl 2)
        if (caps.hasSpatialAudio) mask = mask or (1 shl 3)
        if (caps.hasDualConnection) mask = mask or (1 shl 4)
        if (caps.hasWearDetection) mask = mask or (1 shl 5)
        if (caps.hasFindMyBuds) mask = mask or (1 shl 6)
        if (caps.hasSpatialHeadTracking) mask = mask or (1 shl 7)
        if (mask == 0) return
        val key = capsPrefKey(address)
        if (prefs.getInt(key, 0) != mask) {
            prefs.edit { putInt(key, mask) }
        }
    }

    fun loadKnownCapabilities(address: String): DeviceCapabilities? {
        val key = capsPrefKey(address)
        if (!prefs.contains(key)) return null
        val mask = prefs.getInt(key, 0)
        return DeviceCapabilities(
            hasAnc = (mask and (1 shl 0)) != 0,
            hasTransparency = (mask and (1 shl 1)) != 0,
            hasLowLatency = (mask and (1 shl 2)) != 0,
            hasSpatialAudio = (mask and (1 shl 3)) != 0,
            hasDualConnection = (mask and (1 shl 4)) != 0,
            hasWearDetection = (mask and (1 shl 5)) != 0,
            hasFindMyBuds = (mask and (1 shl 6)) != 0,
            hasSpatialHeadTracking = (mask and (1 shl 7)) != 0,
        )
    }

    fun saveLastNoiseMode(address: String, mode: NoiseMode) {
        val key = modePrefKey(address)
        if (prefs.getString(key, null) != mode.name) {
            prefs.edit { putString(key, mode.name) }
        }
    }

    fun loadLastNoiseMode(address: String): NoiseMode? =
        prefs.getString(modePrefKey(address), null)?.let { raw ->
            runCatching { NoiseMode.valueOf(raw) }.getOrNull()
        }

    fun clearLastNoiseMode(address: String) {
        val key = modePrefKey(address)
        if (prefs.contains(key)) prefs.edit { remove(key) }
    }

    private fun hasConnectPermission(): Boolean = if (Build.VERSION.SDK_INT >= 31) {
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    @SuppressLint("MissingPermission")
    fun queryConnectedAudioProfiles() {
        val btAdapter = adapter ?: return
        if (!btAdapter.isEnabled) {
            a2dpConnected.clear()
            hfpConnected.clear()
            aclConnected.clear()
            refreshPairedDevices()
            return
        }
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val targetSet = when (profile) {
                    BluetoothProfile.A2DP -> a2dpConnected
                    BluetoothProfile.HEADSET -> hfpConnected
                    else -> null
                }
                if (targetSet != null) {
                    val connectedDevs = runCatching { proxy.connectedDevices }.getOrElse { emptyList() }
                    val fresh = connectedDevs.map { it.address }
                    targetSet.clear()
                    targetSet.addAll(fresh)
                    for (dev in connectedDevs) {
                        if (getLastConnectedAtMs(dev.address) == 0L) {
                            markDeviceConnectedNow(dev.address)
                        }
                    }
                    if (profile == BluetoothProfile.A2DP) {
                        a2dpCodecs.clear()
                        for (dev in connectedDevs) {
                            readA2dpCodecSummary(proxy, dev)?.let { summary ->
                                a2dpCodecs[dev.address.uppercase()] = summary
                            }
                        }
                    }
                }
                btAdapter.closeProfileProxy(profile, proxy)
                refreshPairedDevices()
            }

            override fun onServiceDisconnected(profile: Int) {}
        }
        runCatching { btAdapter.getProfileProxy(context, listener, BluetoothProfile.A2DP) }
        runCatching { btAdapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET) }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        val bonded = runCatching { adapter?.bondedDevices.orEmpty() }.getOrElse { emptySet() }
        _pairedDevices.value = bonded.map { dev ->
            val hardwareName = dev.name ?: dev.address
            val customAlias = getCustomAlias(dev.address)
            val sysAlias = if (Build.VERSION.SDK_INT >= 30 && hasConnectPermission()) {
                runCatching { dev.alias }.getOrNull()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val displayName = customAlias ?: sysAlias ?: hardwareName
            val uuids = runCatching { dev.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrElse { emptyList() }
            val fastPairModel = readFastPairModelName(dev)
            val catalogMatch = catalogRepo.findModel(hardwareName) ?: fastPairModel?.let { catalogRepo.findModel(it) }
            val factory = ProtocolRegistry.resolve(
                DeviceFingerprint(name = hardwareName, address = dev.address, sdpUuids = uuids),
                catalogMatch,
            )
            val auto = DeviceIdentifier.identify(hardwareName, uuids, dev.address)
            val override = getDriverOverride(dev.address)
            val effectiveFamily = override ?: factory?.family ?: auto.family
            val label = when {
                override != null -> "${override.name.replace('_', ' ')} (Manual)"
                factory != null -> factory.displayBrand
                else -> auto.displayBrand
            }
            val isAudio = dev.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                override != null ||
                effectiveFamily != DriverFamily.UNIVERSAL_ONLY
            val connected = isDeviceConnected(dev)
            val prevConnected = _pairedDevices.value.firstOrNull {
                it.address.equals(dev.address, ignoreCase = true)
            }?.isConnected == true
            if (connected && (!prevConnected || getLastConnectedAtMs(dev.address) == 0L)) {
                markDeviceConnectedNow(dev.address)
            }
            val lastSeenAt = getLastConnectedAtMs(dev.address)
            val profiles = buildList {
                if (a2dpConnected.any { it.equals(dev.address, ignoreCase = true) }) add("A2DP")
                if (hfpConnected.any { it.equals(dev.address, ignoreCase = true) }) add("HFP")
            }
            PairedEarbudItem(
                address = dev.address,
                name = displayName,
                hardwareName = hardwareName,
                isCustomAlias = customAlias != null || (sysAlias != null && sysAlias != hardwareName),
                family = effectiveFamily,
                brandLabel = label,
                isConnected = connected,
                isAudioDevice = isAudio,
                codecSummary = if (connected) a2dpCodecs[dev.address.uppercase()] else null,
                activeProfiles = if (connected) profiles else emptyList(),
                lastConnectedAtMs = lastSeenAt,
            )
        }.sortedWith(
            compareByDescending<PairedEarbudItem> { it.isConnected }
                .thenByDescending { it.isAudioDevice }
                .thenByDescending { it.lastConnectedAtMs }
                .thenBy { it.family == DriverFamily.UNIVERSAL_ONLY }
                .thenBy { it.name.lowercase() },
        )
    }

    @SuppressLint("MissingPermission")
    fun isDeviceConnectedByAddress(address: String): Boolean {
        val dev = adapter?.getRemoteDevice(address) ?: return false
        return isDeviceConnected(dev)
    }

    /** True when Classic A2DP or HFP audio profile is actively connected for [address]. */
    fun isAudioProfileConnected(address: String): Boolean {
        if (adapter?.isEnabled != true) return false
        return a2dpConnected.any { it.equals(address, ignoreCase = true) } ||
            hfpConnected.any { it.equals(address, ignoreCase = true) }
    }

    @SuppressLint("MissingPermission")
    fun readFastPairModelName(device: BluetoothDevice): String? =
        runCatching {
            val metaMethod = device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
            // Key 1 = METADATA_MODEL_NAME (populated by Fast Pair even if user renamed the device).
            (metaMethod.invoke(device, 1) as? ByteArray)?.decodeToString()?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    @SuppressLint("MissingPermission")
    fun readSystemBatteryLevel(device: BluetoothDevice): Int? =
        runCatching {
            (device.javaClass.getMethod("getBatteryLevel").invoke(device) as? Int)?.takeIf { it in 0..100 }
        }.getOrNull()

    /**
     * Reads HFP single battery plus Android Fast Pair L/R/Case metadata (keys 10..15) when populated.
     */
    @SuppressLint("MissingPermission")
    fun readSystemBatterySnapshot(device: BluetoothDevice): SystemBatterySnapshot {
        val single = readSystemBatteryLevel(device)
        val metaMethod = runCatching {
            device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
        }.getOrNull()
        fun readIntMeta(key: Int): Int? {
            val bytes = runCatching { metaMethod?.invoke(device, key) as? ByteArray }.getOrNull() ?: return null
            return bytes.decodeToString().trim().toIntOrNull()?.takeIf { it in 0..100 }
        }
        fun readBoolMeta(key: Int): Boolean {
            val bytes = runCatching { metaMethod?.invoke(device, key) as? ByteArray }.getOrNull() ?: return false
            return bytes.decodeToString().trim().equals("true", ignoreCase = true)
        }
        val leftPct = readIntMeta(10)
        val rightPct = readIntMeta(11)
        val casePct = readIntMeta(12)
        return SystemBatterySnapshot(
            single = single,
            left = BatteryUnit(leftPct, leftPct != null && readBoolMeta(13)),
            right = BatteryUnit(rightPct, rightPct != null && readBoolMeta(14)),
            case = BatteryUnit(casePct, casePct != null && readBoolMeta(15)),
        )
    }

    fun unregister() {
        receiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        receiver = null
    }

    @SuppressLint("MissingPermission")
    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        if (adapter?.isEnabled != true) return false
        if (device.address in a2dpConnected || device.address in hfpConnected || device.address in aclConnected) {
            return true
        }
        val gattConnected = runCatching {
            btManager?.getConnectedDevices(BluetoothProfile.GATT)
                ?.any { it.address.equals(device.address, ignoreCase = true) }
                ?: false
        }.getOrDefault(false)
        if (gattConnected) return true
        return runCatching {
            device.javaClass.getMethod("isConnected").invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    private fun registerReceivers() {
        val br = object : BroadcastReceiver() {
            @Suppress("DEPRECATION")
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        if (st == BluetoothAdapter.STATE_OFF || st == BluetoothAdapter.STATE_TURNING_OFF) {
                            a2dpConnected.clear()
                            hfpConnected.clear()
                            aclConnected.clear()
                            onBluetoothTurnedOff()
                            refreshPairedDevices()
                        } else if (st == BluetoothAdapter.STATE_ON) {
                            queryConnectedAudioProfiles()
                        }
                    }
                    "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                        val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        val level = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
                        val snapshot = dev?.let { readSystemBatterySnapshot(it) }
                            ?.let { if (level in 0..100 && it.single == null) it.copy(single = level) else it }
                            ?: if (level in 0..100) SystemBatterySnapshot(single = level) else null
                        if (snapshot != null) onBatteryLevelBroadcast(dev?.address, snapshot)
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                    BluetoothDevice.ACTION_NAME_CHANGED,
                    "android.bluetooth.device.action.ALIAS_CHANGED",
                    BluetoothDevice.ACTION_UUID,
                    -> {
                        refreshPairedDevices()
                    }
                    "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED" -> {
                        queryConnectedAudioProfiles()
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.let { dev ->
                            aclConnected += dev.address
                            markDeviceConnectedNow(dev.address)
                            refreshPairedDevices()
                        }
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.let { dev ->
                            aclConnected -= dev.address
                            a2dpConnected -= dev.address
                            hfpConnected -= dev.address
                            refreshPairedDevices()
                            onDeviceDisconnected(dev.address)
                        }
                    }
                    BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                        val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (dev != null) {
                            if (st == BluetoothProfile.STATE_CONNECTED) {
                                a2dpConnected += dev.address
                                markDeviceConnectedNow(dev.address)
                            }
                            if (st == BluetoothProfile.STATE_DISCONNECTED) {
                                a2dpConnected -= dev.address
                                if (!isDeviceConnected(dev)) onDeviceDisconnected(dev.address)
                            }
                            refreshPairedDevices()
                        }
                    }
                    BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                        val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (dev != null) {
                            if (st == BluetoothProfile.STATE_CONNECTED) {
                                hfpConnected += dev.address
                                markDeviceConnectedNow(dev.address)
                            }
                            if (st == BluetoothProfile.STATE_DISCONNECTED) {
                                hfpConnected -= dev.address
                                if (!isDeviceConnected(dev)) onDeviceDisconnected(dev.address)
                            }
                            refreshPairedDevices()
                        }
                    }
                }
            }
        }
        receiver = br
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction("android.bluetooth.device.action.ALIAS_CHANGED")
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED")
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(br, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(br, filter)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readA2dpCodecSummary(proxy: BluetoothProfile, device: BluetoothDevice): String? = runCatching {
        val status = proxy.javaClass.getMethod("getCodecStatus", BluetoothDevice::class.java).invoke(proxy, device)
            ?: return null
        val config = status.javaClass.getMethod("getCodecConfig").invoke(status) ?: return null
        val codecType = config.javaClass.getMethod("getCodecType").invoke(config) as? Int ?: return null
        val sampleRateBits = config.javaClass.getMethod("getSampleRate").invoke(config) as? Int ?: 0
        val bitsPerSampleBits = config.javaClass.getMethod("getBitsPerSample").invoke(config) as? Int ?: 0

        val codecName = when (codecType) {
            0 -> "SBC"
            1 -> "AAC"
            2 -> "aptX"
            3 -> "aptX HD"
            4 -> "LDAC"
            5 -> "LC3"
            6 -> "Opus"
            else -> {
                val dyn = runCatching {
                    config.javaClass.getMethod("getCodecName").invoke(config) as? String
                }.getOrNull()
                dyn?.takeIf { it.isNotBlank() } ?: "Codec #$codecType"
            }
        }
        val sampleRate = when {
            (sampleRateBits and 8) != 0 -> "96 kHz"
            (sampleRateBits and 4) != 0 -> "88.2 kHz"
            (sampleRateBits and 2) != 0 -> "48 kHz"
            (sampleRateBits and 1) != 0 -> "44.1 kHz"
            else -> null
        }
        val bits = when {
            (bitsPerSampleBits and 4) != 0 -> "32-bit"
            (bitsPerSampleBits and 2) != 0 -> "24-bit"
            (bitsPerSampleBits and 1) != 0 -> "16-bit"
            else -> null
        }
        listOfNotNull(codecName, sampleRate, bits).joinToString(" · ")
    }.getOrNull()
}
