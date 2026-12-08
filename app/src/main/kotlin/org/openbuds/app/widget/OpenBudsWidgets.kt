// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import org.openbuds.app.OpenBudsApp

abstract class BaseOpenBudsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext as? OpenBudsApp ?: return
        val snap = app.widgetUpdater.buildSnapshot()
        val rv = buildRemoteViews(context, snap)
        appWidgetManager.updateAppWidget(appWidgetIds, rv)
    }

    protected abstract fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews
}

/** 2×1 Compact Status Pill Widget. */
class QuickPillWidgetProvider : BaseOpenBudsWidgetProvider() {
    override fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews =
        OpenBudsWidgetUpdater.renderQuickPill(context, snap)
}

/** 2×2 3D Hardware Showcase Tile Widget. */
class Hero3dWidgetProvider : BaseOpenBudsWidgetProvider() {
    override fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews =
        OpenBudsWidgetUpdater.renderHero3d(context, snap)
}

/** 4×1 Acoustic Control Deck Strip Widget. */
class DeckStripWidgetProvider : BaseOpenBudsWidgetProvider() {
    override fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews =
        OpenBudsWidgetUpdater.renderDeckStrip(context, snap)
}

/** 4×2 Full Nothing OS Studio Telemetry Cockpit Widget. */
class StudioCockpitWidgetProvider : BaseOpenBudsWidgetProvider() {
    override fun buildRemoteViews(context: Context, snap: WidgetSnapshot): RemoteViews =
        OpenBudsWidgetUpdater.renderStudioCockpit(context, snap)
}
