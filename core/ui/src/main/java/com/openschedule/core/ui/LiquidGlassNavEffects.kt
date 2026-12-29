package com.openschedule.core.ui

import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.roundToInt

/**
 * 底部导航图标/文字的「玻璃透镜」着色：
 * 把导航栏的图标与文字录进 RenderNode，再用 RuntimeShader 按当前透镜（含拖动尾滴）
 * 的 SDF 做局部放大；只在靠近玻璃内沿处做很轻的折射弯折。
 *
 * 字样本身保持干净清晰：不拆 R/G/B 通道、不叠加彩色，避免红绿蓝分层或彩虹描边。
 * 边缘的玻璃质感和轻微棱镜感由底层 drawFusedLiquidGlass 的背景折射提供。
 */
internal class NavItemsLensRenderer {
    private val node: RenderNode? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { RenderNode("navItemsLens") }.getOrNull()
    } else null

    private val shader: RuntimeShader? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@lazy null
        try {
            RuntimeShader(NAV_ITEMS_LENS_SHADER)
        } catch (_: Throwable) {
            null
        }
    }

    val available: Boolean get() = node != null && shader != null

    fun drawLensed(
        scope: ContentDrawScope,
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        tailCx: Float,
        tailHalf: Float,
        tailActive: Boolean,
        fusionPx: Float,
        zoom: Float,
        fringePx: Float,
        insetPx: Float
    ): Boolean {
        val rn = node ?: return false
        val sh = shader ?: return false
        val w = scope.size.width.roundToInt()
        val h = scope.size.height.roundToInt()
        if (w <= 1 || h <= 1) return false
        val inset = insetPx.coerceAtLeast(0f)
        val nw = (w + inset * 2f).roundToInt().coerceAtLeast(1)
        val nh = (h + inset * 2f).roundToInt().coerceAtLeast(1)
        return try {
            rn.setPosition(0, 0, nw, nh)
            val recording = rn.beginRecording()
            try {
                val outer = scope
                // 多录一圈 padding：按住时图标/文字会放大到导航条上下边界之外，不裁切
                outer.draw(
                    outer,
                    outer.layoutDirection,
                    Canvas(recording),
                    Size(nw.toFloat(), nh.toFloat())
                ) {
                    translate(left = inset, top = inset) {
                        outer.drawContent()
                    }
                }
            } finally {
                rn.endRecording()
            }
            sh.setFloatUniform("lobeA", cx + inset, cy + inset, halfW, halfH)
            val lh = if (tailActive) tailHalf else 0f
            sh.setFloatUniform("lobeB", tailCx + inset, cy + inset, lh, lh)
            sh.setFloatUniform("fusion", if (tailActive) fusionPx else 0f)
            sh.setFloatUniform("zoom", zoom)
            sh.setFloatUniform("fringe", fringePx)
            rn.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"))
            scope.drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.translate(-inset, -inset)
                native.drawRenderNode(rn)
                native.restore()
            }
            true
        } catch (_: Throwable) {
            runCatching { rn.setRenderEffect(null) }
            false
        }
    }
}

private const val NAV_ITEMS_LENS_SHADER = """
uniform shader content;
uniform float4 lobeA;
uniform float4 lobeB;
uniform float fusion;
uniform float zoom;
uniform float fringe;

float sdPill(float2 p, float4 lobe) {
    if (lobe.w <= 0.0) {
        return 100000.0;
    }
    float r = lobe.w;
    float2 d = abs(p - lobe.xy) - float2(max(lobe.z - r, 0.0), 0.0);
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

float smin(float a, float b, float k) {
    if (k <= 0.001) {
        return min(a, b);
    }
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float mapSd(float2 p) {
    return smin(sdPill(p, lobeA), sdPill(p, lobeB), fusion);
}

half4 main(float2 coord) {
    float sd = mapSd(coord);
    float cov = smoothstep(2.0, -4.0, sd);
    half4 original = content.eval(coord);
    if (cov <= 0.001) {
        return original;
    }
    float2 centered = coord - lobeA.xy;
    float len = length(centered);
    float2 dir = len > 0.001 ? centered / len : float2(1.0, 0.0);

    // 边缘深度：0=玻璃内沿，1=透镜中心。只在贴着内沿的一圈做明显弯折/色散，
    // 中间区域只做轻微放大，保证图标和文字仍然清晰、不会整块重影。
    float edgeDepth = max(-sd, 0.0);
    float edgeZone = max(lobeA.w * 0.70, 1.0);
    float rim = 1.0 - smoothstep(0.0, 1.0, edgeDepth / edgeZone);

    float2 e = float2(1.0, 0.0);
    float2 g = float2(
        mapSd(coord + e.xy) - mapSd(coord - e.xy),
        mapSd(coord + e.yx) - mapSd(coord - e.yx)
    );
    float gl = length(g);
    float2 n = gl > 0.0001 ? g / gl : float2(0.0);
    // 真实玻璃内沿折射：把边缘处的内容向中心方向拉，形成凸透镜弯折
    float2 samplePos = lobeA.xy + centered / max(zoom, 1.0) - n * (lobeA.z * 0.055 * rim * rim);

    // 只在靠近内沿的区域做连续光谱采样：5 个波长平滑叠加，而不是 R/G/B 三层硬错位；
    // 实心色块内部结果仍是原色，只有跨过折射带的字形边缘会出现细彩边，空玻璃不涂颜色。
    float rimSharp = smoothstep(0.30, 1.0, rim);
    float split = fringe * rimSharp;
    half4 inside = content.eval(samplePos);
    if (split >= 0.05) {
        half4 acc = half4(0.0);
        float3 wsum = float3(0.0);
        for (int k = 0; k < 5; k++) {
            float t = (float(k) - 2.0) * 0.5;
            half4 s = content.eval(samplePos + dir * (t * split));
            float3 w = 0.5 + 0.5 * cos(6.28318 * (float(k) * 0.2 + float3(0.0, 0.33, 0.67)));
            acc.rgb += s.rgb * w;
            acc.a += s.a;
            wsum += w;
        }
        inside = half4(acc.rgb / (wsum + 0.001), acc.a * 0.2);
    }
    return mix(original, inside, cov);
}
"""