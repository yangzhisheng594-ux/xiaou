// 小U 适配垫片：岱宗盒子 / COUI-Kit（MPL-2.0）GlassFloatingSurfaces 依赖的宿主变换类型。
package io.github.dzhz.ui.glass

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf

@Stable
class GlassHostTransform internal constructor(
    val scale: () -> Float,
    val alpha: () -> Float,
)

val LocalGlassHostTransform = compositionLocalOf<GlassHostTransform?> { null }
