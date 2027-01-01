package com.openschedule.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 小U 统一光晕：浮在页面上的元素带同色柔影，不用灰黑投影。
 * 对齐岱宗盒子浮动气泡：dropShadow(radius 14dp, color = accent, alpha = 0.30 浅色 / 0.45 深色)。
 */
internal fun Modifier.xiaouGlow(
    shape: Shape,
    color: Color,
    elevation: Dp = 18.dp,
    alpha: Float = 0.45f,
): Modifier = shadow(
    elevation = elevation,
    shape = shape,
    clip = false,
    ambientColor = color.copy(alpha = alpha),
    spotColor = color.copy(alpha = alpha),
)
