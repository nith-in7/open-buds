// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Tactile haptic feedback helper using Android hardware haptic primitives (minSdk = 28 safe).
 * Provides distinct mechanical feel across Nothing OS controls:
 * - [tick]: crisp detent for sliders, EQ curve steps, tabs, and chips
 * - [click]: firm switch click for toggles, segmented pills, and action buttons
 * - [confirm]: satisfying confirmation pulse for connect/disconnect, reset, and ring actions
 */
@Immutable
class NothingHaptics(private val view: View) {
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun click() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    fun confirm() {
        val code = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(code)
    }
}

@Composable
fun rememberNothingHaptics(): NothingHaptics {
    val view = LocalView.current
    return remember(view) { NothingHaptics(view) }
}
