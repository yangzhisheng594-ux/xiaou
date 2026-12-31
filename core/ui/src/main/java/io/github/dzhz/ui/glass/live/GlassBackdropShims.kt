// 小U 适配垫片：岱宗盒子浮层玻璃源码依赖的 LocalGlassDarkTheme 与背景源。
// 按钮背景使用固定玻璃底色（backing 参数）绘制，无需采样页面；投影、焦散、材质仍走岱宗原源码。
package io.github.dzhz.ui.glass.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates

val LocalGlassDarkTheme = staticCompositionLocalOf<Boolean?> { null }

class GlassBackdrop internal constructor() {
    @Composable
    internal fun RetainWhileComposed() {}

    fun draw(scope: DrawScope, target: LayoutCoordinates) {}
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop = remember { GlassBackdrop() }

fun Modifier.glassBackdrop(backdrop: GlassBackdrop): Modifier = this

internal fun DrawScope.fillClip(color: Color) {
    drawRect(color, Offset(-32_768f, -32_768f), Size(32_768f * 2f, 32_768f * 2f))
}
