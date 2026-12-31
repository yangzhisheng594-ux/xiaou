// 小U 适配垫片：岱宗盒子 / COUI-Kit（MPL-2.0）浮层玻璃源码依赖的动效开关与曲线，保留同名类型让源码原样编译。
package io.github.dzhz.ui.motion

import androidx.compose.runtime.compositionLocalOf

val LocalReducedEffects = compositionLocalOf { false }

fun smooth(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

fun ramp(t: Float, from: Float, to: Float): Float = smooth((t - from) / (to - from))
