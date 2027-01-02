package com.openschedule.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 旧名兼容入口：保留岱宗盒子 MorphingLoader 原有节奏参数，直接调用真实的形变实现。
 * 已有调用方（插件页、小游戏大厅等）自动用上新动画，无需逐处改 import。
 */
@Composable
fun MorphingLoader(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = LocalBrandAccent.current,
    morphDurationMs: Int = 280,
    pauseDurationMs: Int = 520,
) {
    MorphPolygonLoader(
        modifier = modifier,
        size = size,
        color = color,
        morphDurationMs = morphDurationMs,
        pauseDurationMs = pauseDurationMs,
    )
}

@Composable
fun MorphingLoading(
    message: String? = null,
    modifier: Modifier = Modifier,
    loaderColor: Color = LocalBrandAccent.current,
) {
    XiaouLoading(message = message, modifier = modifier, loaderColor = loaderColor)
}
