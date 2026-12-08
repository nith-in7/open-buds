// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Universal Find My Earbuds tone generator routed to the active Bluetooth audio device,
 * supporting Left-only, Right-only, or Both channels.
 */
class FindMyEarbudsPlayer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playJob: Job? = null

    private val _isRinging = MutableStateFlow(false)
    val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()

    fun start(left: Boolean, right: Boolean) {
        stop()
        if (!left && !right) return
        _isRinging.value = true
        playJob = scope.launch {
            val sampleRate = 44_100
            val chunkSamples = sampleRate / 10 // 100ms
            val pcm = ShortArray(chunkSamples * 2)
            val freq = 1800.0

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) {
                _isRinging.value = false
                return@launch
            }
            val bufferBytes = maxOf(pcm.size * 2, minBuf)

            val btOutput = findActiveBluetoothOutput()
            if (btOutput == null) {
                _isRinging.value = false
                return@launch
            }

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build(),
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                    .apply { setPreferredDevice(btOutput) }
            }.getOrNull()

            if (track == null) {
                _isRinging.value = false
                return@launch
            }

            try {
                runCatching { track.play() }.onFailure { return@launch }
                var phase = 0
                while (isActive) {
                    for (i in 0 until chunkSamples) {
                        val beepOn = ((phase / (sampleRate / 4)) % 2) == 0
                        val sample = if (beepOn) {
                            (sin(2.0 * PI * freq * phase / sampleRate) * 24_000.0).toInt().toShort()
                        } else {
                            0
                        }
                        pcm[i * 2] = if (left) sample else 0
                        pcm[i * 2 + 1] = if (right) sample else 0
                        phase++
                    }
                    val written = runCatching { track.write(pcm, 0, pcm.size) }.getOrDefault(-1)
                    if (written < 0) break
                }
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                _isRinging.value = false
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        _isRinging.value = false
    }

    private fun findActiveBluetoothOutput(): AudioDeviceInfo? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }
}
