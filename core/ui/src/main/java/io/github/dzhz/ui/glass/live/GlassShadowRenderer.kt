// 来自 ItosEO/COUI-Kit，MPL-2.0，已改名并修改，见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.live

import androidx.compose.ui.graphics.Canvas
import kotlin.math.min

/** 普通投影的 caster, 与组件材质的裁剪轮廓分开。 */
enum class GlassShadowOutline { Oval, SmoothCapsule, RoundRect }

/**
 * COUI 玻璃件的投影：环境光一圈、点光源一片。安卓把 Skia 的投影网格照搬了一遍（系统不公开那个接口），
 * Skia 各端用同一组公式算出位置和模糊后直接画。
 */
internal interface GlassShadowRenderer {
    /**
     * 在主体左上角为原点的画布上画第 [slot] 个主体的投影。长度均为像素；[width]、[height] 是没缩放的主体尺寸，
     * [sx]、[sy] 是主体的缩放（画布只管平移）；[windowX]、[windowY] 是主体在窗口里的位置；
     * [alpha] 已经算进颜色，外层不要再乘。[clipping] 为真时挖掉主体本身，半透明的玻璃底下不透出投影。
     */
    fun draw(canvas: Canvas, slot: Int, width: Float, height: Float, sx: Float, sy: Float,
        windowX: Float, windowY: Float, alpha: Float, color: Int, elevation: Float,
        lightY: Float, lightZ: Float, lightRadius: Float, outline: GlassShadowOutline,
        radius: Float = min(width, height) * 0.5f, clipping: Boolean = true)
}

internal fun GlassShadowRenderer(surfaceCount: Int): GlassShadowRenderer = MeshShadowRenderer(surfaceCount)
