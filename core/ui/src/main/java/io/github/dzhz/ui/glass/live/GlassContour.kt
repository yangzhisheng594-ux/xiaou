// 来自 ItosEO/COUI-Kit，MPL-2.0，已改名并修改，见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.live

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import io.github.dzhz.ui.glass.base.asComposeShader

/** 独立轮廓预设；Menu 保留既有菜单分布，Dialog/Button 对应原厂 ShadowEdge Drawable。 */
enum class GlassContourStyle { Menu, Dialog, Button }

/**
 * 在实际半透明表面上绘制轮廓与内晕, 不采样系统 Window 背景。
 * 输出已包含 surfaceColor, 调用方不能再叠加一次底色; effectAlpha 只衰减光效。
 * floating 使用 FAB 的加亮算法并保持表面 alpha, 默认仍使用独立白光覆盖率。
 *
 * 着色器全进程共用一份（见 GlassShaderCache），所以只提供 [draw]、不交出着色器：谁存着它重画，
 * 画出来的就是别的控件最后填的大小和颜色。
 */
class GlassContour(private val floating: Boolean = false, private val style: GlassContourStyle = GlassContourStyle.Menu) {
    init { require(!floating || style == GlassContourStyle.Menu) { "浮动轮廓不可同时使用 Drawable 预设" } }
    // 每次取用前重设全部 uniform，全进程共用一份程序（见 GlassShaderCache）
    private val shader = GlassShaderCache.get(if (floating) glassFloatingContourShader() else GlassContourShader)

    // 尺寸没变时不重算这两组参数；程序是共用的，uniform 仍然每次都设
    private var nativeParameters: NativeParameters? = null
    private var nativeEdge = FloatArray(0)
    private var nativeGlow = FloatArray(0)

    /** 从当前原点起，把 [surfaceColor] 的表面连同轮廓光画满 [size]。参数现填现画。 */
    fun draw(
        scope: DrawScope,
        radiusPx: Float,
        surfaceColor: Color,
        lineAlpha: Float,
        innerGlowAlpha: Float,
        lineWidthPx: Float,
        size: Size = scope.size,
        cornerWeight: Float = 2f,
        effectAlpha: Float = 1f,
    ) {
        if (size.minDimension <= 0f) return
        val brush = ShaderBrush(
            shader(size, scope.density, radiusPx, cornerWeight, surfaceColor, innerGlowAlpha, lineAlpha, effectAlpha, lineWidthPx),
        )
        scope.drawRect(brush, size = size)
    }

    private fun shader(
        size: Size,
        density: Float,
        radiusPx: Float,
        cornerWeight: Float,
        surfaceColor: Color,
        innerGlowAlpha: Float,
        lineAlpha: Float,
        effectAlpha: Float,
        lineWidthPx: Float,
    ): Shader {
        require(radiusPx.isFinite() && radiusPx >= 0f) { "圆角半径必须为有限非负值" }
        require(cornerWeight.isFinite() && cornerWeight >= if (style == GlassContourStyle.Menu) 2f else 1f) { "圆角权重不符合所选轮廓预设" }
        require(innerGlowAlpha.isFinite() && innerGlowAlpha in 0f..1f) { "内晕透明度必须为 0 到 1 的有限值" }
        require(lineAlpha.isFinite() && lineAlpha in 0f..1f) { "描边透明度必须为 0 到 1 的有限值" }
        require(effectAlpha.isFinite() && effectAlpha in 0f..1f) { "光效透明度必须为 0 到 1 的有限值" }
        shader.setFloatUniform("uSurfaceColor", surfaceColor.red, surfaceColor.green, surfaceColor.blue, surfaceColor.alpha)
        shader.setFloatUniform("uEffectAlpha", effectAlpha)
        if (floating) {
            val halfWidth = size.width.coerceAtLeast(1f) * 0.5f
            val halfHeight = size.height.coerceAtLeast(1f) * 0.5f
            val radius = radiusPx.coerceAtMost(size.minDimension.coerceAtLeast(0f) * 0.5f)
            val ball = floatArrayOf(0f, 0f, halfWidth, halfHeight, radius, cornerWeight, 1f, 1f)
            val glow = floatingInnerGlow(ball, innerGlowAlpha, 2)
            shader.setFloatUniform(
                "u_commonArray",
                floatArrayOf(halfWidth, halfHeight, 0f, 0f, halfWidth, halfHeight, radius, cornerWeight),
            )
            shader.setFloatUniform(
                "u_baseShapeCtxArray",
                floatingShapeContext(halfWidth, halfHeight, cornerWeight, radius),
            )
            shader.setFloatUniform("u_edgeArray", floatingEdge(ball, 2.5f * density, lineAlpha, 2))
            shader.setFloatUniform("u_shadowArray", glow)
            shader.setFloatUniform("u_shadowShapeCtxArray", floatingShadowShapeContext(ball, glow))
        } else {
            require(density.isFinite() && density > 0f && lineWidthPx.isFinite() && lineWidthPx > 0f)
            shader.setFloatUniform("uUseLightEdgeColor", 0f)
            shader.setFloatUniform("uNativeWhiteEdge", if (style == GlassContourStyle.Menu) 0f else 1f)
            shader.setFloatUniform("uNativeShadowEdge", if (style == GlassContourStyle.Menu) 0f else 1f)
            if (style == GlassContourStyle.Menu) {
                shader.setGlassContourUniforms(size, density, radiusPx, cornerWeight, innerGlowAlpha, lineAlpha)
            } else {
                val width = size.width.coerceAtLeast(1f)
                val height = size.height.coerceAtLeast(1f)
                val parameters = NativeParameters(size, density, innerGlowAlpha, lineAlpha, lineWidthPx)
                if (nativeParameters != parameters) {
                    nativeParameters = parameters
                    nativeEdge = shadowEdgeArray(width, height, density, lineWidthPx, lineAlpha, style == GlassContourStyle.Button)
                    nativeGlow = shadowGlowArray(width, height, density, innerGlowAlpha)
                }
                shader.setFloatUniform("u_commonArray", floatArrayOf(width / 2f, height / 2f, 0f, 0f,
                    width / 2f, height / 2f, radiusPx.coerceAtMost(size.minDimension / 2f), cornerWeight))
                shader.setFloatUniform("u_edgeArray", nativeEdge)
                shader.setFloatUniform("u_shadowArray", nativeGlow)
            }
        }
        return shader.asComposeShader()
    }

    private data class NativeParameters(val size: Size, val density: Float, val inner: Float, val line: Float, val width: Float)
}

private const val GlassContourShader = GlassMaterialShaderFunctions + GlassContourShaderFunctions + """
    uniform float4 uSurfaceColor;
    uniform float uEffectAlpha;
    uniform float uNativeShadowEdge;

    half4 main(float2 fragCoord) {
        float2 coords = float2(fragCoord.x, u_commonArray[1]*2.0-fragCoord.y);
        CommonDataRect rectData;
        rectData.halfResolution = float2(u_commonArray[0], u_commonArray[1]);
        rectData.pos = coords - float2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;
        rectData.halfSize = float2(u_commonArray[4], u_commonArray[5]);
        rectData.coner = u_commonArray[6];
        rectData.weight = u_commonArray[7];
        float d = smoothSDF_D(rectData.pos, rectData.halfSize, rectData.coner, rectData.weight);
        half4 surface = half4(uSurfaceColor.rgb * uSurfaceColor.a, uSurfaceColor.a);
        if (uNativeShadowEdge > 0.5) {
            float coverage = shadowEdgeCoverage(rectData, d);
            if (coverage < EFFECT_PARAM_THRESHOLD) return half4(0.0);
            half4 color = half4(blendMenuInnerGlow(rectData, surface, d, fragCoord, 0.0));
            if (dot(rectData.pos, rectData.pos) >= EPS) {
                color = blendEdge(rectData, color, half4(1.0), d, 0.0);
            }
            return mix(surface, color, uEffectAlpha) * coverage;
        }
        half4 color = half4(blendMenuInnerGlow(rectData, surface, d, fragCoord, 0.0));
        // 小尺寸窗口中心可能进入描边带, 此处没有周长方向, 避免原公式 normalize(0)。
        if (dot(rectData.pos, rectData.pos) >= EPS) {
            color = blendEdge(rectData, color, surface, d, max(rectData.coner, 1.0));
        }
        // 将提亮量装入白光 SrcOver 覆盖率, 避免亮后景暗边或白色半透明表面的描边被限幅吃掉。
        float3 light = max(color.rgb - surface.rgb, float3(0.0)) / max(float3(1.0) - surface.rgb, float3(EPS));
        float coverage = clamp(max(max(light.r, light.g), light.b), 0.0, 1.0) * uEffectAlpha;
        // shortcut: 独立白光不保留背景感知色彩, 有真实后景输入时应使用 GlassEdge。
        return surface * (1.0 - coverage) + half4(coverage);
    }
"""
