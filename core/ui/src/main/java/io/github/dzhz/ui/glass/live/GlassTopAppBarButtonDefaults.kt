// 来自 ItosEO/COUI-Kit / 岱宗盒子 compose-dzhz-ui（MPL-2.0）。
// 数值与函数体照搬 glass/live/GlassTopAppBarButtonDefaults.kt 的圆钮分支；去掉依赖岱宗主题的 style()。
package io.github.dzhz.ui.glass.live

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object GlassTopAppBarButtonDefaults {
    val circleShape = GlassShape(999.dp, cornerWeight = 2f)

    /** ToolbarMaterialEffectResolver 的 TOP_BAR 与 CIRCLE_1；照搬岱宗源码。 */
    fun material(dark: Boolean, capsule: Boolean, search: Boolean = false): GlassFloatingMaterial = GlassFloatingMaterial(
        firstColor = Color(if (dark) 0x80666666 else 0xA3666666),
        firstBlendMode = if (dark) BlendMode.Overlay else BlendMode.ColorDodge,
        secondColor = Color(if (dark) 0xBF262626 else 0x99F0F0F0),
        secondBlendMode = BlendMode.Luminosity,
        blurRadius = 0f,
        strokeType = if (capsule) 1 else 2,
        edgeAlpha = if (dark) 0.6f else 0.2f,
        edgeWidthDp = if (capsule) 2.2f else 1.9f,
        innerGlowAlpha = (if (capsule) {
            if (dark) 0.01f else 0.1f
        } else {
            if (dark) 0.1f else 0.15f
        }) * if (search) 1f else 0.85f,
        innerGlowScale = if (capsule && !dark) 1.15f else 1f,
    )

    fun shadow(
        dark: Boolean,
        capsule: Boolean,
        density: Float,
        contour: Boolean,
        search: Boolean = false,
        alphaScale: Float = if (search) 1f else 0.75f,
    ): GlassFloatingShadow {
        fun pixelSize(dp: Float): Float {
            val px = dp * density
            return (if (px >= 0f) px + 0.5f else px - 0.5f).toInt().toFloat()
        }
        // selector 6 是 CAUSTIC_UPPER, selector 5 是 LV3_A, 不是 LV5。
        return GlassFloatingShadow(
            elevation = pixelSize(if (contour) 16f else 100f),
            color = Color.Black.copy(alpha = (if (contour) 30f else if (dark) 68f else 34f) / 255f * alphaScale),
            lightY = pixelSize(if (contour) -160f else if (dark) -240f else -200f),
            lightZ = if (contour) 0f else pixelSize(10000f),
            lightRadius = pixelSize(if (contour) 800f else 2000f),
            causticColor = Color(if (dark) 0x33FFFFFF else 0x2EFFFFFF),
            layout = Rect(0f, 0f, 0f, pixelSize(4.899993896f)),
            sdf = pixelSize(9.229980469f),
            smoothCorner = capsule || search,
        )
    }
}
