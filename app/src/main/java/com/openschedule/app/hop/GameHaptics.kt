package com.openschedule.app.hop

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView

/** 跳一跳的语义化触感反馈，对应岱宗盒子的 tick / success / error。 */
interface GameHaptics {
    fun tick()
    fun lowTick()
    fun success()
    fun error()
}

@Composable
fun rememberGameHaptics(): GameHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val compose = LocalHapticFeedback.current
    return remember(context, view, compose) { AndroidGameHaptics(context, view, compose) }
}

private class AndroidGameHaptics(
    private val context: Context,
    private val view: View,
    private val compose: HapticFeedback,
) : GameHaptics {
    private fun hapticsAvailable(): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return audio?.ringerMode != AudioManager.RINGER_MODE_SILENT
    }

    private fun play(constant: Int, fallback: HapticFeedbackType) {
        if (!hapticsAvailable()) return
        val handled = runCatching { view.performHapticFeedback(constant) }.getOrDefault(false)
        if (!handled) runCatching { compose.performHapticFeedback(fallback) }
    }

    private fun modern(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    override fun tick() = play(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackType.TextHandleMove)
    override fun lowTick() = play(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackType.TextHandleMove)
    override fun success() = play(
        if (modern()) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK,
        HapticFeedbackType.LongPress,
    )
    override fun error() = play(
        if (modern()) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
        HapticFeedbackType.LongPress,
    )
}