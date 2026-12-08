// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.audio

import android.media.audiofx.DynamicsProcessing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phone-side 5-band parametric EQ via Android DynamicsProcessing (API 28+),
 * providing universal equalizer support for any headset without hardware EQ.
 */
class SoftwareEqEngine {
    private var processor: DynamicsProcessing? = null
    private val bandsHz = floatArrayOf(120f, 460f, 1800f, 7000f, 20000f)

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _gainsDb = MutableStateFlow(listOf(0f, 0f, 0f, 0f, 0f))
    val gainsDb: StateFlow<List<Float>> = _gainsDb.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun setEnabled(enable: Boolean, audioSessionId: Int = 0) {
        if (!enable) {
            _enabled.value = false
            release()
            return
        }
        if (ensureProcessor(audioSessionId)) {
            _enabled.value = true
            applyBands(_gainsDb.value)
        } else {
            _enabled.value = false
        }
    }

    fun updateBand(index: Int, gainDb: Float) {
        if (index !in 0 until bandsHz.size) return
        val updated = _gainsDb.value.toMutableList().apply {
            this[index] = gainDb.coerceIn(-12f, 12f)
        }
        _gainsDb.value = updated
        if (_enabled.value && ensureProcessor(0)) {
            applyBands(updated)
        }
    }

    private fun ensureProcessor(sessionId: Int): Boolean {
        if (processor != null) return true
        return runCatching {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, bandsHz.size,
                false, 0,
                false, 0,
                true,
            ).build()
            processor = DynamicsProcessing(0, sessionId, cfg).apply {
                enabled = true
            }
            _statusMessage.value = null
            true
        }.getOrElse { err ->
            _statusMessage.value = "Session EQ unavailable on this ROM: ${err.message}"
            false
        }
    }

    private fun applyBands(gains: List<Float>) {
        val dp = processor ?: return
        runCatching {
            val eq = DynamicsProcessing.Eq(true, true, bandsHz.size)
            for (i in bandsHz.indices) {
                val band = DynamicsProcessing.EqBand(true, bandsHz[i], gains.getOrElse(i) { 0f })
                eq.setBand(i, band)
            }
            dp.setPreEqAllChannelsTo(eq)
        }
    }

    fun release() {
        runCatching { processor?.release() }
        processor = null
    }
}
