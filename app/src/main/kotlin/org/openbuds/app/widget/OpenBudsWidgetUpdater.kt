// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openbuds.app.MainActivity
import org.openbuds.app.OpenBudsApp
import org.openbuds.app.R
import org.openbuds.app.service.BluetoothAutoLaunchReceiver
import org.openbuds.app.ui.motion.resolveDockState
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.UiFormFactor

/**
 * Snapshot rendered across all 4 Nothing OS home screen widgets.
 */
data class WidgetSnapshot(
    val address: String?,
    val deviceName: String,
    val brand: String,
    val codecSummary: String?,
    val formFactor: UiFormFactor,
    val isConnected: Boolean,
    val hasLiveSession: Boolean,
    val battery: BatteryStatus,
    val leftInCase: Boolean,
    val rightInCase: Boolean,
    val leftWorn: Boolean?,
    val rightWorn: Boolean?,
    val noiseMode: NoiseMode,
    val capabilities: DeviceCapabilities,
    val lowLatency: Boolean,
    val spatialAudio: Boolean,
    val dualConnection: Boolean,
    val sleepRemainingSec: Int?,
    val isRinging: Boolean,
    val isDark: Boolean,
)

/**
 * Coordinates reactive home screen widget updates across all 4 OpenBuds widget sizes using
 * offscreen 3D renders from [HardwareBitmapRenderer] and Nothing OS design tokens.
 */
class OpenBudsWidgetUpdater(private val app: OpenBudsApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var pendingRefreshJob: Job? = null

    fun start() {
        if (observeJob != null) return
        observeJob = scope.launch {
            combine(
                app.connectionManager.state,
                app.connectionManager.cachedDeviceStates,
                app.connectionManager.pairedDevices,
                app.userPrefs.darkTheme,
                app.sleepTimer.remainingSeconds.map { sec -> sec?.let { (it + 59) / 60 } }.distinctUntilChanged(),
            ) { _, _, _, _, _ -> Unit }
                .collect { scheduleRefresh() }
        }
        scope.launch {
            app.findPlayer.isRinging.collect { scheduleRefresh() }
        }
    }

    fun requestRefresh() {
        scheduleRefresh(immediate = true)
    }

    private fun scheduleRefresh(immediate: Boolean = false) {
        pendingRefreshJob?.cancel()
        pendingRefreshJob = scope.launch {
            if (!immediate) delay(160L)
            refreshAllWidgets()
        }
    }

    fun buildSnapshot(): WidgetSnapshot {
        val live = app.connectionManager.state.value
        val activeAddr = app.connectionManager.activeDeviceAddress.value
        val cached = app.connectionManager.cachedDeviceStates.value
        val paired = app.connectionManager.pairedDevices.value
        val isDark = app.userPrefs.darkTheme.value
        val sleepSec = app.sleepTimer.remainingSeconds.value
        val ringing = app.findPlayer.isRinging.value

        val audioPaired = paired.filter { it.isAudioDevice }
        val targetPaired = activeAddr?.let { addr ->
            paired.firstOrNull { it.address.equals(addr, ignoreCase = true) }
        } ?: audioPaired.firstOrNull { it.isConnected }
            ?: audioPaired.firstOrNull()

        val resolvedState = when {
            live.connected -> live
            targetPaired != null -> cached[targetPaired.address.uppercase()]
            else -> null
        }

        val formFactor = resolvedState?.formFactor
            ?: targetPaired?.let { inferFormFactor(it.hardwareName, it.name) }
            ?: UiFormFactor.TWS_STEM_CASE
        val isConnected = resolvedState?.connected == true || targetPaired?.isConnected == true
        val (leftInCase, rightInCase) = if (isConnected && resolvedState != null) {
            resolveDockState(resolvedState)
        } else {
            false to false
        }

        val name = (resolvedState?.deviceName?.takeIf { it.isNotBlank() }
            ?: targetPaired?.name
            ?: "OPENBUDS").uppercase()

        val caps = resolvedState?.capabilities?.takeIf {
            it.hasAnc || it.hasTransparency || it.hasLowLatency || it.hasSpatialAudio || it.hasDualConnection
        } ?: targetPaired?.let {
            (app.catalogRepo.findModel(it.hardwareName) ?: app.catalogRepo.findModel(it.name))?.toCapabilities()
        } ?: resolvedState?.capabilities ?: DeviceCapabilities()

        return WidgetSnapshot(
            address = targetPaired?.address ?: activeAddr,
            deviceName = name,
            brand = (resolvedState?.brand ?: targetPaired?.brandLabel ?: "OPENBUDS").uppercase(),
            codecSummary = if (isConnected) targetPaired?.codecSummary else null,
            formFactor = formFactor,
            isConnected = isConnected,
            hasLiveSession = live.connected,
            battery = resolvedState?.battery ?: BatteryStatus(),
            leftInCase = leftInCase,
            rightInCase = rightInCase,
            leftWorn = if (isConnected) resolvedState?.leftWorn else null,
            rightWorn = if (isConnected) resolvedState?.rightWorn else null,
            noiseMode = resolvedState?.noiseMode ?: NoiseMode.OFF,
            capabilities = caps,
            lowLatency = resolvedState?.lowLatency ?: false,
            spatialAudio = resolvedState?.spatialAudio ?: false,
            dualConnection = resolvedState?.dualConnection ?: false,
            sleepRemainingSec = sleepSec,
            isRinging = ringing,
            isDark = isDark,
        )
    }

    private fun inferFormFactor(hardwareName: String, displayName: String): UiFormFactor {
        val cat = app.catalogRepo.findModel(hardwareName) ?: app.catalogRepo.findModel(displayName)
        if (cat != null) return cat.ui.formFactor
        val lower = "$hardwareName $displayName".lowercase()
        return when {
            listOf("neckband", "bullets", "rockerz 2", "rockerz 3", "rockerz 1", "oneplus z", "wireless z", "collar", "encobands")
                .any { it in lower } -> UiFormFactor.NECKBAND
            listOf("wh-", "quietcomfort", "qc", "headphone", "studio", "tune 7", "space q", "accentum", "momentum")
                .any { it in lower } -> UiFormFactor.OVER_EAR
            else -> UiFormFactor.TWS_STEM_CASE
        }
    }

    fun hasActiveWidgets(): Boolean {
        val mgr = AppWidgetManager.getInstance(app) ?: return false
        return mgr.getAppWidgetIds(ComponentName(app, QuickPillWidgetProvider::class.java)).isNotEmpty() ||
            mgr.getAppWidgetIds(ComponentName(app, Hero3dWidgetProvider::class.java)).isNotEmpty() ||
            mgr.getAppWidgetIds(ComponentName(app, DeckStripWidgetProvider::class.java)).isNotEmpty() ||
            mgr.getAppWidgetIds(ComponentName(app, StudioCockpitWidgetProvider::class.java)).isNotEmpty()
    }

    fun refreshAllWidgets() {
        val mgr = AppWidgetManager.getInstance(app) ?: return
        val snap = buildSnapshot()
        if (hasActiveWidgets() && snap.isConnected && !snap.hasLiveSession &&
            snap.address != null && app.userPrefs.keepBackgroundService.value
        ) {
            app.connectionManager.observeHomePreviewDevice(snap.address)
        }

        val quickIds = mgr.getAppWidgetIds(ComponentName(app, QuickPillWidgetProvider::class.java))
        if (quickIds.isNotEmpty()) {
            val rv = renderQuickPill(app, snap)
            mgr.updateAppWidget(quickIds, rv)
        }

        val heroIds = mgr.getAppWidgetIds(ComponentName(app, Hero3dWidgetProvider::class.java))
        if (heroIds.isNotEmpty()) {
            val rv = renderHero3d(app, snap)
            mgr.updateAppWidget(heroIds, rv)
        }

        val deckIds = mgr.getAppWidgetIds(ComponentName(app, DeckStripWidgetProvider::class.java))
        if (deckIds.isNotEmpty()) {
            val rv = renderDeckStrip(app, snap)
            mgr.updateAppWidget(deckIds, rv)
        }

        val cockpitIds = mgr.getAppWidgetIds(ComponentName(app, StudioCockpitWidgetProvider::class.java))
        if (cockpitIds.isNotEmpty()) {
            val rv = renderStudioCockpit(app, snap)
            mgr.updateAppWidget(cockpitIds, rv)
        }
    }

    companion object {
        private const val COLOR_TEXT_DARK = 0xFFF4F4F6.toInt()
        private const val COLOR_MUTED_DARK = 0xFF9A9AA6.toInt()
        private const val COLOR_TEXT_LIGHT = 0xFF121216.toInt()
        private const val COLOR_MUTED_LIGHT = 0xFF646470.toInt()
        private const val COLOR_ON_RED = 0xFFFFFFFF.toInt()

        fun renderQuickPill(context: Context, snap: WidgetSnapshot): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_quick_pill)
            applyThemeChrome(rv, snap, hasStageBox = false)
            rv.setTextViewText(R.id.widget_device_name, snap.deviceName)
            rv.setTextViewText(R.id.widget_battery_line, formatCompactTelemetry(snap))
            rv.setImageViewBitmap(
                R.id.widget_mini_art,
                HardwareBitmapRenderer.renderHardwareScene(
                    formFactor = snap.formFactor,
                    isConnected = snap.isConnected,
                    isChargingCase = snap.battery.case.charging,
                    leftInCase = snap.leftInCase,
                    rightInCase = snap.rightInCase,
                    leftWorn = snap.leftWorn,
                    rightWorn = snap.rightWorn,
                    isDark = snap.isDark,
                    widthPx = 144,
                    heightPx = 120,
                    compact = true,
                ),
            )
            rv.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context, snap.address))
            val hasNoise = snap.isConnected && (snap.capabilities.hasAnc || snap.capabilities.hasTransparency)
            if (hasNoise) {
                val active = snap.noiseMode != NoiseMode.OFF
                rv.setTextViewText(R.id.widget_anc_pill, shortModeLabel(snap.noiseMode))
                stylePill(rv, R.id.widget_anc_pill, active, snap.isDark)
                rv.setOnClickPendingIntent(R.id.widget_anc_pill, actionPendingIntent(context, WidgetActionReceiver.ACTION_CYCLE_NOISE, snap.address, 10))
            } else {
                rv.setTextViewText(R.id.widget_anc_pill, if (snap.isConnected) "OPEN" else "APP")
                stylePill(rv, R.id.widget_anc_pill, active = false, isDark = snap.isDark)
                rv.setOnClickPendingIntent(R.id.widget_anc_pill, openAppPendingIntent(context, snap.address))
            }
            return rv
        }

        fun renderHero3d(context: Context, snap: WidgetSnapshot): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_hero_3d)
            applyThemeChrome(rv, snap, hasStageBox = true)
            rv.setTextViewText(R.id.widget_device_name, snap.deviceName)
            rv.setTextViewText(
                R.id.widget_codec_tag,
                snap.codecSummary?.substringBefore("·")?.trim()?.uppercase()
                    ?: if (snap.isConnected) "READY" else "SAVED",
            )
            rv.setImageViewBitmap(
                R.id.widget_hero_art,
                HardwareBitmapRenderer.renderHardwareScene(
                    formFactor = snap.formFactor,
                    isConnected = snap.isConnected,
                    isChargingCase = snap.battery.case.charging,
                    leftInCase = snap.leftInCase,
                    rightInCase = snap.rightInCase,
                    leftWorn = snap.leftWorn,
                    rightWorn = snap.rightWorn,
                    isDark = snap.isDark,
                    widthPx = 380,
                    heightPx = 224,
                    compact = false,
                ),
            )
            rv.setTextViewText(R.id.widget_battery_line, formatCompactTelemetry(snap))
            rv.setOnClickPendingIntent(R.id.widget_open_area, openAppPendingIntent(context, snap.address))
            rv.setOnClickPendingIntent(R.id.widget_stage_box, openAppPendingIntent(context, snap.address))

            val hasNoise = snap.isConnected && (snap.capabilities.hasAnc || snap.capabilities.hasTransparency)
            if (hasNoise) {
                val active = snap.noiseMode != NoiseMode.OFF
                rv.setTextViewText(R.id.widget_anc_pill, shortModeLabel(snap.noiseMode))
                stylePill(rv, R.id.widget_anc_pill, active, snap.isDark)
                rv.setOnClickPendingIntent(R.id.widget_anc_pill, actionPendingIntent(context, WidgetActionReceiver.ACTION_CYCLE_NOISE, snap.address, 20))
            } else {
                rv.setTextViewText(R.id.widget_anc_pill, if (snap.isConnected) "CONTROLS" else "OPEN")
                stylePill(rv, R.id.widget_anc_pill, active = false, isDark = snap.isDark)
                rv.setOnClickPendingIntent(R.id.widget_anc_pill, openAppPendingIntent(context, snap.address))
            }
            return rv
        }

        fun renderDeckStrip(context: Context, snap: WidgetSnapshot): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_deck_strip)
            applyThemeChrome(rv, snap, hasStageBox = false)
            rv.setTextViewText(R.id.widget_device_name, snap.deviceName)
            val battText = formatCompactTelemetry(snap)
            val codecSuffix = snap.codecSummary?.let { " · ${it.substringBefore("·").trim().uppercase()}" }.orEmpty()
            rv.setTextViewText(R.id.widget_battery_line, "$battText$codecSuffix")
            rv.setImageViewBitmap(
                R.id.widget_mini_art,
                HardwareBitmapRenderer.renderHardwareScene(
                    formFactor = snap.formFactor,
                    isConnected = snap.isConnected,
                    isChargingCase = snap.battery.case.charging,
                    leftInCase = snap.leftInCase,
                    rightInCase = snap.rightInCase,
                    leftWorn = snap.leftWorn,
                    rightWorn = snap.rightWorn,
                    isDark = snap.isDark,
                    widthPx = 150,
                    heightPx = 126,
                    compact = true,
                ),
            )
            rv.setOnClickPendingIntent(R.id.widget_open_area, openAppPendingIntent(context, snap.address))

            val hasNoise = snap.isConnected && (snap.capabilities.hasAnc || snap.capabilities.hasTransparency)
            rv.setViewVisibility(R.id.widget_anc_row, if (hasNoise) View.VISIBLE else View.GONE)
            if (hasNoise) {
                bindNoiseSegmentButtons(context, rv, snap, reqOffset = 30)
            }

            // Extra capability / sleep button
            bindQuickActionChip(
                context = context,
                rv = rv,
                viewId = R.id.widget_btn_extra,
                snap = snap,
                preferFirstSlot = true,
                reqCode = 39,
            )
            return rv
        }

        fun renderStudioCockpit(context: Context, snap: WidgetSnapshot): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_studio_cockpit)
            applyThemeChrome(rv, snap, hasStageBox = true)
            rv.setInt(R.id.widget_battery_panel, "setBackgroundResource", if (snap.isDark) R.drawable.widget_surface_dark else R.drawable.widget_surface_light)

            rv.setTextViewText(R.id.widget_device_name, snap.deviceName)
            val sleepTag = snap.sleepRemainingSec?.let { " · SLEEP ${it / 60}:${"%02d".format(it % 60)}" }.orEmpty()
            val codecTag = snap.codecSummary?.substringBefore("·")?.trim()?.uppercase()?.let { " · $it" }.orEmpty()
            val subText = "${snap.brand}$codecTag${if (snap.isConnected) " · ACTIVE" else " · STANDBY"}$sleepTag"
            rv.setTextViewText(R.id.widget_sub_info, subText)
            rv.setTextColor(R.id.widget_sub_info, if (snap.isDark) COLOR_MUTED_DARK else COLOR_MUTED_LIGHT)

            rv.setImageViewBitmap(
                R.id.widget_hero_art,
                HardwareBitmapRenderer.renderHardwareScene(
                    formFactor = snap.formFactor,
                    isConnected = snap.isConnected,
                    isChargingCase = snap.battery.case.charging,
                    leftInCase = snap.leftInCase,
                    rightInCase = snap.rightInCase,
                    leftWorn = snap.leftWorn,
                    rightWorn = snap.rightWorn,
                    isDark = snap.isDark,
                    widthPx = 360,
                    heightPx = 228,
                    compact = false,
                ),
            )
            rv.setOnClickPendingIntent(R.id.widget_open_area, openAppPendingIntent(context, snap.address))

            val isSingle = snap.formFactor == UiFormFactor.NECKBAND || snap.formFactor == UiFormFactor.OVER_EAR
            val hasSplit = !isSingle && (
                snap.battery.left.percent != null ||
                    snap.battery.right.percent != null ||
                    snap.battery.case.percent != null
                )

            val fg = if (snap.isDark) COLOR_TEXT_DARK else COLOR_TEXT_LIGHT
            val muted = if (snap.isDark) COLOR_MUTED_DARK else COLOR_MUTED_LIGHT

            if (hasSplit) {
                rv.setViewVisibility(R.id.widget_split_battery_row, View.VISIBLE)
                rv.setViewVisibility(R.id.widget_single_battery_box, View.GONE)

                bindBatteryColumn(rv, R.id.widget_pct_l, R.id.widget_gauge_l, R.id.widget_lbl_l, "L", snap.battery.left.percent, snap.battery.left.charging, snap.isDark, fg, muted)
                bindBatteryColumn(rv, R.id.widget_pct_c, R.id.widget_gauge_c, R.id.widget_lbl_c, "CASE", snap.battery.case.percent, snap.battery.case.charging, snap.isDark, fg, muted)
                bindBatteryColumn(rv, R.id.widget_pct_r, R.id.widget_gauge_r, R.id.widget_lbl_r, "R", snap.battery.right.percent, snap.battery.right.charging, snap.isDark, fg, muted)
            } else {
                rv.setViewVisibility(R.id.widget_split_battery_row, View.GONE)
                rv.setViewVisibility(R.id.widget_single_battery_box, View.VISIBLE)
                val singlePct = snap.battery.single.percent
                rv.setTextViewText(R.id.widget_single_lbl, if (isSingle) "HEADSET" else "BATTERY")
                rv.setTextColor(R.id.widget_single_lbl, muted)
                rv.setTextViewText(
                    R.id.widget_single_pct,
                    if (singlePct != null) "$singlePct%${if (snap.battery.single.charging) " ⚡" else ""}" else if (snap.isConnected) "ON" else "--%",
                )
                rv.setTextColor(R.id.widget_single_pct, fg)
                rv.setImageViewBitmap(
                    R.id.widget_gauge_single,
                    HardwareBitmapRenderer.renderSegmentedGauge(
                        percent = singlePct,
                        isDark = snap.isDark,
                        isActive = snap.isConnected,
                        horizontal = true,
                        widthPx = 240,
                        heightPx = 22,
                    ),
                )
            }

            val hasNoise = snap.isConnected && (snap.capabilities.hasAnc || snap.capabilities.hasTransparency)
            rv.setViewVisibility(R.id.widget_anc_row, if (hasNoise) View.VISIBLE else View.GONE)
            if (hasNoise) {
                bindNoiseSegmentButtons(context, rv, snap, reqOffset = 40)
            }

            bindQuickActionChip(context, rv, R.id.widget_btn_action1, snap, preferFirstSlot = true, reqCode = 50)
            bindQuickActionChip(context, rv, R.id.widget_btn_action2, snap, preferFirstSlot = false, reqCode = 51)
            return rv
        }

        private fun bindBatteryColumn(
            rv: RemoteViews,
            pctId: Int,
            gaugeId: Int,
            lblId: Int,
            label: String,
            percent: Int?,
            charging: Boolean,
            isDark: Boolean,
            fg: Int,
            muted: Int,
        ) {
            rv.setTextViewText(pctId, if (percent != null) "$percent%${if (charging) "+" else ""}" else "--")
            rv.setTextColor(pctId, if (percent != null) fg else muted)
            rv.setTextViewText(lblId, label)
            rv.setTextColor(lblId, muted)
            rv.setImageViewBitmap(
                gaugeId,
                HardwareBitmapRenderer.renderSegmentedGauge(
                    percent = percent,
                    isDark = isDark,
                    isActive = percent != null,
                    horizontal = false,
                    widthPx = 26,
                    heightPx = 110,
                ),
            )
        }

        private fun bindNoiseSegmentButtons(
            context: Context,
            rv: RemoteViews,
            snap: WidgetSnapshot,
            reqOffset: Int,
        ) {
            rv.setViewVisibility(R.id.widget_btn_anc, if (snap.capabilities.hasAnc) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.widget_btn_trn, if (snap.capabilities.hasTransparency) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.widget_btn_off, View.VISIBLE)

            stylePill(rv, R.id.widget_btn_anc, snap.noiseMode == NoiseMode.ANC, snap.isDark)
            stylePill(rv, R.id.widget_btn_trn, snap.noiseMode == NoiseMode.TRANSPARENCY, snap.isDark)
            stylePill(rv, R.id.widget_btn_off, snap.noiseMode == NoiseMode.OFF, snap.isDark)

            rv.setOnClickPendingIntent(
                R.id.widget_btn_anc,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_SET_NOISE, snap.address, reqOffset + 1, NoiseMode.ANC.name),
            )
            rv.setOnClickPendingIntent(
                R.id.widget_btn_trn,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_SET_NOISE, snap.address, reqOffset + 2, NoiseMode.TRANSPARENCY.name),
            )
            rv.setOnClickPendingIntent(
                R.id.widget_btn_off,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_SET_NOISE, snap.address, reqOffset + 3, NoiseMode.OFF.name),
            )
        }

        private fun bindQuickActionChip(
            context: Context,
            rv: RemoteViews,
            viewId: Int,
            snap: WidgetSnapshot,
            preferFirstSlot: Boolean,
            reqCode: Int,
        ) {
            // Pick real capability-backed controls cleanly without inventing fake toggles.
            if (preferFirstSlot) {
                when {
                    snap.isConnected && snap.capabilities.hasLowLatency -> {
                        rv.setTextViewText(viewId, if (snap.lowLatency) "GAME ON" else "GAME MODE")
                        stylePill(rv, viewId, snap.lowLatency, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_GAME, snap.address, reqCode))
                    }
                    snap.isConnected && snap.capabilities.hasSpatialAudio -> {
                        rv.setTextViewText(viewId, if (snap.spatialAudio) "SPATIAL ON" else "SPATIAL")
                        stylePill(rv, viewId, snap.spatialAudio, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_SPATIAL, snap.address, reqCode))
                    }
                    else -> {
                        val timerOn = snap.sleepRemainingSec != null
                        val label = if (timerOn) "SLEEP ${snap.sleepRemainingSec / 60}M" else "SLEEP 15M"
                        rv.setTextViewText(viewId, label)
                        stylePill(rv, viewId, timerOn, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_SLEEP_15M, snap.address, reqCode))
                    }
                }
            } else {
                when {
                    snap.isConnected && snap.capabilities.hasDualConnection -> {
                        rv.setTextViewText(viewId, if (snap.dualConnection) "DUAL ON" else "DUAL LINK")
                        stylePill(rv, viewId, snap.dualConnection, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_DUAL, snap.address, reqCode))
                    }
                    snap.isConnected && snap.capabilities.hasSpatialAudio && snap.capabilities.hasLowLatency -> {
                        rv.setTextViewText(viewId, if (snap.spatialAudio) "SPATIAL ON" else "SPATIAL")
                        stylePill(rv, viewId, snap.spatialAudio, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_SPATIAL, snap.address, reqCode))
                    }
                    snap.isConnected -> {
                        rv.setTextViewText(viewId, if (snap.isRinging) "STOP RING" else "FIND BUDS")
                        stylePill(rv, viewId, snap.isRinging, snap.isDark)
                        rv.setOnClickPendingIntent(viewId, actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_FIND, snap.address, reqCode))
                    }
                    else -> {
                        rv.setTextViewText(viewId, "CONTROLS")
                        stylePill(rv, viewId, active = false, isDark = snap.isDark)
                        rv.setOnClickPendingIntent(viewId, openAppPendingIntent(context, snap.address))
                    }
                }
            }
        }

        private fun applyThemeChrome(rv: RemoteViews, snap: WidgetSnapshot, hasStageBox: Boolean) {
            rv.setInt(R.id.widget_root, "setBackgroundResource", if (snap.isDark) R.drawable.widget_bg_dark else R.drawable.widget_bg_light)
            if (hasStageBox) {
                rv.setInt(R.id.widget_stage_box, "setBackgroundResource", if (snap.isDark) R.drawable.widget_surface_dark else R.drawable.widget_surface_light)
            }
            val fg = if (snap.isDark) COLOR_TEXT_DARK else COLOR_TEXT_LIGHT
            val muted = if (snap.isDark) COLOR_MUTED_DARK else COLOR_MUTED_LIGHT
            rv.setTextColor(R.id.widget_device_name, fg)
            runCatching { rv.setTextColor(R.id.widget_battery_line, muted) }
            runCatching { rv.setTextColor(R.id.widget_codec_tag, muted) }

            val dotRes = when {
                snap.battery.case.charging -> R.drawable.widget_dot_red
                snap.isConnected -> R.drawable.widget_dot_active
                else -> R.drawable.widget_dot_idle
            }
            rv.setImageViewResource(R.id.widget_status_dot, dotRes)
        }

        private fun stylePill(rv: RemoteViews, viewId: Int, active: Boolean, isDark: Boolean) {
            val bg = when {
                active -> R.drawable.widget_pill_red
                isDark -> R.drawable.widget_pill_dark
                else -> R.drawable.widget_pill_light
            }
            val fg = when {
                active -> COLOR_ON_RED
                isDark -> COLOR_TEXT_DARK
                else -> COLOR_TEXT_LIGHT
            }
            rv.setInt(viewId, "setBackgroundResource", bg)
            rv.setTextColor(viewId, fg)
        }

        private fun shortModeLabel(mode: NoiseMode): String = when (mode) {
            NoiseMode.ANC -> "ANC"
            NoiseMode.TRANSPARENCY -> "TRN"
            NoiseMode.OFF -> "OFF"
        }

        private fun formatCompactTelemetry(snap: WidgetSnapshot): String {
            if (!snap.isConnected) return "STANDBY"
            val parts = buildList {
                snap.battery.left.percent?.let { add("L $it%") }
                snap.battery.case.percent?.let { add("C $it%") }
                snap.battery.right.percent?.let { add("R $it%") }
                if (isEmpty()) {
                    snap.battery.single.percent?.let { add("BAT $it%") }
                }
            }
            return parts.joinToString(" · ").ifEmpty { "CONNECTED" }
        }

        private fun openAppPendingIntent(context: Context, address: String?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (address != null) {
                    putExtra(BluetoothAutoLaunchReceiver.EXTRA_AUTO_CONNECT_ADDRESS, address)
                }
            }
            return PendingIntent.getActivity(
                context,
                (address?.hashCode() ?: 1),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun actionPendingIntent(
            context: Context,
            action: String,
            address: String?,
            requestCode: Int,
            extraMode: String? = null,
        ): PendingIntent {
            val intent = Intent(context, WidgetActionReceiver::class.java).apply {
                this.action = action
                if (address != null) putExtra(WidgetActionReceiver.EXTRA_ADDRESS, address)
                if (extraMode != null) putExtra(WidgetActionReceiver.EXTRA_NOISE_MODE, extraMode)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
