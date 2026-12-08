// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Countdown sleep timer that cleanly pauses active media playback when the countdown finishes.
 */
class AudioSleepTimer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timerJob: Job? = null

    private val _remainingSeconds = MutableStateFlow<Int?>(null)
    val remainingSeconds: StateFlow<Int?> = _remainingSeconds.asStateFlow()

    private val _selectedMinutes = MutableStateFlow<Int?>(null)
    val selectedMinutes: StateFlow<Int?> = _selectedMinutes.asStateFlow()

    fun start(minutes: Int) {
        if (minutes <= 0) {
            cancel()
            return
        }
        timerJob?.cancel()
        _selectedMinutes.value = minutes
        val deadlineMs = SystemClock.elapsedRealtime() + minutes * 60_000L
        _remainingSeconds.value = minutes * 60
        timerJob = scope.launch {
            while (isActive) {
                val leftMs = deadlineMs - SystemClock.elapsedRealtime()
                if (leftMs <= 0L) {
                    _remainingSeconds.value = null
                    _selectedMinutes.value = null
                    pauseMediaPlayback()
                    break
                }
                _remainingSeconds.value = ((leftMs + 999L) / 1_000L).toInt()
                delay(1_000L)
            }
        }
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        _remainingSeconds.value = null
        _selectedMinutes.value = null
    }

    private fun pauseMediaPlayback() {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now + 20L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        }
        // Briefly grab exclusive media focus for players that ignore KEYCODE_MEDIA_PAUSE.
        runCatching {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .build()
            if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                scope.launch {
                    delay(400L)
                    runCatching { am.abandonAudioFocusRequest(req) }
                }
            }
        }
    }
}
