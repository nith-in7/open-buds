// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app

import android.app.Application
import org.openbuds.app.audio.AudioSleepTimer
import org.openbuds.app.audio.FindMyEarbudsPlayer
import org.openbuds.app.audio.SoftwareEqEngine
import org.openbuds.app.bluetooth.EarbudsConnectionManager
import org.openbuds.app.data.DeviceCatalogSyncRepository
import org.openbuds.app.data.UserPreferencesStore
import org.openbuds.app.service.CallAncAutomator
import org.openbuds.app.widget.OpenBudsWidgetUpdater

class OpenBudsApp : Application() {
    lateinit var userPrefs: UserPreferencesStore
        private set
    lateinit var catalogRepo: DeviceCatalogSyncRepository
        private set
    lateinit var connectionManager: EarbudsConnectionManager
        private set
    lateinit var softwareEq: SoftwareEqEngine
        private set
    lateinit var findPlayer: FindMyEarbudsPlayer
        private set
    lateinit var sleepTimer: AudioSleepTimer
        private set
    lateinit var callAutomator: CallAncAutomator
        private set
    lateinit var widgetUpdater: OpenBudsWidgetUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        userPrefs = UserPreferencesStore(this)
        catalogRepo = DeviceCatalogSyncRepository(this)
        softwareEq = SoftwareEqEngine()
        findPlayer = FindMyEarbudsPlayer(this)
        sleepTimer = AudioSleepTimer(this)
        connectionManager = EarbudsConnectionManager(this, catalogRepo)
        callAutomator = CallAncAutomator(
            context = this,
            connectionManager = connectionManager,
            initialSettings = userPrefs.loadCallAncSettings(),
            onSettingsPersisted = { userPrefs.saveCallAncSettings(it) },
        )
        callAutomator.start()
        widgetUpdater = OpenBudsWidgetUpdater(this)
        widgetUpdater.start()
    }
}
