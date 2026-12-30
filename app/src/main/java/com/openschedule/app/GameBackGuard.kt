package com.openschedule.app

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** 游戏内防误退：2 秒内连续两次返回才真正退出，第一次只提示。 */
internal const val DOUBLE_BACK_WINDOW_MS = 2_000L

internal fun shouldExitOnDoubleBack(
    armedAt: Long,
    now: Long,
    windowMs: Long = DOUBLE_BACK_WINDOW_MS,
): Boolean = armedAt > 0L && now - armedAt in 0..windowMs

internal class DoubleBackExitState(private val windowMs: Long = DOUBLE_BACK_WINDOW_MS) {
    var armedAt by mutableLongStateOf(0L)
        private set
    var showHint by mutableStateOf(false)
        private set

    fun back(now: Long = SystemClock.uptimeMillis(), onExit: () -> Unit) {
        if (shouldExitOnDoubleBack(armedAt, now, windowMs)) {
            armedAt = 0L
            showHint = false
            onExit()
        } else {
            armedAt = now
            showHint = true
        }
    }

    fun reset() {
        armedAt = 0L
        showHint = false
    }
}

@Composable
internal fun rememberDoubleBackExitState(key: Any? = Unit): DoubleBackExitState {
    val state = remember(key) { DoubleBackExitState() }
    LaunchedEffect(state, state.showHint) {
        if (state.showHint) {
            delay(DOUBLE_BACK_WINDOW_MS)
            state.reset()
        }
    }
    return state
}

@Composable
internal fun DoubleBackExitHint(
    visible: Boolean,
    modifier: Modifier = Modifier,
    text: String = "再按一次返回退出游戏",
) {
    if (!visible) return
    Box(
        modifier
            .background(Color(0xE6222222), RoundedCornerShape(24.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
