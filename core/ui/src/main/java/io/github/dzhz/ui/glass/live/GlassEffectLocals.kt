// 来自 ItosEO/COUI-Kit，MPL-2.0，已改名并修改，见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.live

import androidx.compose.runtime.compositionLocalOf

/** 统一控制 COUI 描边与内光晕, 不控制模糊、材质、跟手光或外投影。 */
val LocalGlassContourGlowEnabled = compositionLocalOf { true }

/** 按各组件在当前主题下的原始亮度缩放描边、内光晕和焦散。模糊、投影和按压反馈保持原样。 */
enum class GlassLightIntensity(internal val edgeScale: Float, internal val glowScale: Float) {
    Weak(0.25f, 0.1f),
    Balanced(0.6f, 0.45f),
    Strong(1f, 1f),
}

/** 在 GlassWindow 外提供，底栏、工具栏和菜单共用。默认保留原有强度。 */
val LocalGlassLightIntensity = compositionLocalOf { GlassLightIntensity.Strong }

/** 关闭轮廓光或简化光效时不绘制，用户选的档位仍保留。 */
@androidx.compose.runtime.Composable
internal fun currentGlassLight(): GlassLightIntensity? =
    if (LocalGlassContourGlowEnabled.current && !io.github.dzhz.ui.motion.LocalReducedEffects.current) LocalGlassLightIntensity.current else null
