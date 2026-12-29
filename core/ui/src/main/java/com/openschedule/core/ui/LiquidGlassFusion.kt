package com.openschedule.core.ui

import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 0.43.0：液态玻璃「融合」渲染。
 *
 * 对照抖音《三步做出液态玻璃按钮的融合动效》：
 * 1. 提前融合：多个胶囊/圆用 smooth-min SDF 合成一块轮廓，融合半径 > 2× 间距时
 *    两个形状之间会先拉出液桥；
 * 2. 适度回弹：底栏胶囊切换用阻尼比 0.62 的弹簧，弹一下就停（见 ZTabBar）；
 * 3. 统一折射：先算融合后的整体 SDF，再统一做一次折射/色散，不在两块玻璃上各做一次，
 *    避免中间出现折痕和斜线错位。
 *
 * 与 LiquidGlassBackdrop.kt 的 drawLiquidGlass 隔离：那边仍服务社区页等旧调用，
 * 这里只负责底栏的融合玻璃，公共接口不动。
 */
@Stable
data class LiquidLobe(
    val cx: Float,
    val cy: Float,
    val halfW: Float,
    val halfH: Float
) {
    val active: Boolean get() = halfW > 0.5f && halfH > 0.5f
}

@Stable
data class LiquidFusionStyle(
    val blurPx: Float,
    val lensHeightPx: Float,
    val lensAmountPx: Float,
    val dispersion: Float,
    val saturation: Float,
    val depthEffect: Float,
    val paddingPx: Float,
    val fusionPx: Float,
    val tintAlpha: Float,
    val rimAlpha: Float,
    val glow: Float
)

internal data class LiquidFusionEffect(
    val effect: RenderEffect,
    val masked: Boolean
)

@Stable
class LiquidFusionRenderer {
    internal val node: RenderNode? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { RenderNode("liquidFusionLens") }.getOrNull()
    } else null

    private val shader: RuntimeShader? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@lazy null
        try {
            RuntimeShader(FUSION_SHADER)
        } catch (_: Throwable) {
            null
        }
    }

    internal fun effect(
        layerW: Float,
        layerH: Float,
        lobes: List<LiquidLobe>,
        style: LiquidFusionStyle
    ): LiquidFusionEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (layerW <= 1f || layerH <= 1f) return null
        val blur = if (style.blurPx > 0.4f) {
            runCatching {
                RenderEffect.createBlurEffect(
                    style.blurPx,
                    style.blurPx,
                    Shader.TileMode.CLAMP
                )
            }.getOrNull()
        } else null
        val sh = shader
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sh == null) {
            // Android 12/12L 或着色器不可用：保留真实背景模糊，绘制时裁成主胶囊形状
            return blur?.let { LiquidFusionEffect(it, masked = false) }
        }
        return try {
            val a = lobes.getOrNull(0)
            val b = lobes.getOrNull(1)
            val c = lobes.getOrNull(2)
            sh.setFloatUniform("lobeA", a?.cx ?: 0f, a?.cy ?: 0f, a?.halfW ?: -1f, a?.halfH ?: -1f)
            sh.setFloatUniform("lobeB", b?.cx ?: 0f, b?.cy ?: 0f, b?.halfW ?: -1f, b?.halfH ?: -1f)
            sh.setFloatUniform("lobeC", c?.cx ?: 0f, c?.cy ?: 0f, c?.halfW ?: -1f, c?.halfH ?: -1f)
            sh.setFloatUniform("fusion", style.fusionPx)
            sh.setFloatUniform("refractionHeight", style.lensHeightPx)
            sh.setFloatUniform("refractionAmount", style.lensAmountPx)
            sh.setFloatUniform("dispersion", style.dispersion)
            sh.setFloatUniform("saturation", style.saturation)
            sh.setFloatUniform("depthEffect", style.depthEffect)
            sh.setFloatUniform("tintAlpha", style.tintAlpha)
            sh.setFloatUniform("rimAlpha", style.rimAlpha)
            sh.setFloatUniform("glow", style.glow)
            val lens = RenderEffect.createRuntimeShaderEffect(sh, "content")
            val chain = if (blur != null) RenderEffect.createChainEffect(lens, blur) else lens
            LiquidFusionEffect(chain, masked = true)
        } catch (_: Throwable) {
            blur?.let { LiquidFusionEffect(it, masked = false) }
        }
    }
}

/**
 * 融合半径按视频规则：融合参数 > 2× 间距才会拉出液桥；
 * 间距为 0 时保留最小融合半径，让重叠处形成圆滑的液面过渡。
 */
fun liquidFusionK(gapPx: Float, minPx: Float, maxPx: Float): Float =
    if (gapPx <= 0f) minPx else (gapPx * 2.1f).coerceIn(minPx, maxPx)

/** 老胶囊缩成尾滴的尺寸曲线：前半程 1→0.55 留一颗大液滴，后半程 0.55→0 收细拉桥。 */
fun liquidTailScale(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (p < 0.72f) {
        val x = p / 0.72f
        1f - 0.45f * (x * x * (3f - 2f * x))
    } else {
        val x = ((p - 0.72f) / 0.22f).coerceIn(0f, 1f)
        0.55f * (1f - (x * x * (3f - 2f * x)))
    }
}

internal fun liquidSmoothMin(a: Float, b: Float, k: Float): Float {
    if (k <= 0.001f) return minOf(a, b)
    val h = (0.5f + 0.5f * (b - a) / k).coerceIn(0f, 1f)
    return b + (a - b) * h - k * h * (1f - h)
}

/**
 * 画一块「合并后再折射」的液态玻璃。多个 lobe 先由 AGSL 的 smooth-min 合成一个轮廓，
 * 再做一次背景采样、折射、色散和高光；不会在融合处出现两块镜片各自折射造成的折痕。
 * Android 12/12L 保留真实背景模糊并裁主胶囊；更低版本或软件渲染环境退回半透明胶囊。
 */
fun DrawScope.drawFusedLiquidGlass(
    backdrop: LiquidBackdrop?,
    renderer: LiquidFusionRenderer,
    owner: LayoutCoordinates?,
    lobes: List<LiquidLobe>,
    style: LiquidFusionStyle,
    fallbackAlpha: Float = 0.78f,
    layerAlpha: Float = 1f
) {
    val active = lobes.filter { it.active }
    if (active.isEmpty()) return
    val minX = active.minOf { it.cx - it.halfW }
    val maxX = active.maxOf { it.cx + it.halfW }
    val minY = active.minOf { it.cy - it.halfH }
    val maxY = active.maxOf { it.cy + it.halfH }
    val pad = style.paddingPx
    val layerLeft = minX - pad
    val layerTop = minY - pad
    val layerW = (maxX - minX + pad * 2f).roundToInt()
    val layerH = (maxY - minY + pad * 2f).roundToInt()

    val srcHolder = backdrop?.node
    val lensHolder = renderer.node
    val localLobes = active.map {
        it.copy(cx = it.cx - layerLeft, cy = it.cy - layerTop)
    }
    val fx = if (srcHolder != null && lensHolder != null) {
        renderer.effect(layerW.toFloat(), layerH.toFloat(), localLobes, style)
    } else null

    var sampled = false
    if (srcHolder != null && lensHolder != null && backdrop != null && !backdrop.recording && fx != null) {
        val srcOffset = backdropSourceOffset(backdrop, owner)
        if (srcOffset != null && layerW > 1 && layerH > 1) {
            try {
                val dx = srcOffset.x + layerLeft
                // 源 RenderNode 只录了底部一条带，局部 y 坐标要减去带顶偏移
                val dy = srcOffset.y + layerTop - backdrop.bandTop
                val lens = lensHolder
                lens.setPosition(0, 0, layerW, layerH)
                lens.translationX = layerLeft
                lens.translationY = layerTop
                lens.alpha = layerAlpha.coerceIn(0f, 1f)
                val recording = lens.beginRecording()
                try {
                    val scope = this
                    draw(scope, layoutDirection, Canvas(recording), Size(layerW.toFloat(), layerH.toFloat())) {
                        translate(left = -dx, top = -dy) {
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawRenderNode(srcHolder.renderNode)
                            }
                        }
                    }
                } finally {
                    lens.endRecording()
                }
                lens.setRenderEffect(fx.effect)
                if (fx.masked) {
                    drawIntoCanvas { canvas -> canvas.nativeCanvas.drawRenderNode(lens) }
                } else {
                    // 只有模糊效果时输出还是整块矩形，裁成主胶囊（Android 12/12L 兼容路径）
                    val main = active.first()
                    val clip = Path().apply {
                        addRoundRect(
                            RoundRect(
                                Rect(
                                    main.cx - main.halfW,
                                    main.cy - main.halfH,
                                    main.cx + main.halfW,
                                    main.cy + main.halfH
                                ),
                                CornerRadius(main.halfH, main.halfH)
                            )
                        )
                    }
                    clipPath(clip) {
                        drawIntoCanvas { canvas -> canvas.nativeCanvas.drawRenderNode(lens) }
                    }
                }
                sampled = true
            } catch (_: Throwable) {
                runCatching { lensHolder.setRenderEffect(null) }
            }
        }
    }

    if (!sampled) {
        drawFusedFallback(active, style, fallbackAlpha, layerAlpha)
    }
}

private fun DrawScope.drawFusedFallback(
    lobes: List<LiquidLobe>,
    style: LiquidFusionStyle,
    fallbackAlpha: Float,
    layerAlpha: Float
) {
    val alpha = layerAlpha.coerceIn(0f, 1f)
    val lobe = lobes.first()
    val r = CornerRadius(lobe.halfH, lobe.halfH)
    val topLeft = Offset(lobe.cx - lobe.halfW, lobe.cy - lobe.halfH)
    val size = Size(lobe.halfW * 2f, lobe.halfH * 2f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.46f * alpha),
                Color.White.copy(alpha = 0.26f * alpha)
            ),
            startY = topLeft.y,
            endY = topLeft.y + size.height
        ),
        topLeft = topLeft,
        size = size,
        cornerRadius = r
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.78f * style.rimAlpha * alpha),
        topLeft = topLeft,
        size = size,
        cornerRadius = r,
        style = Stroke(width = 1.2.dp.toPx())
    )
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.06f * alpha),
        topLeft = topLeft,
        size = size,
        cornerRadius = r,
        style = Stroke(width = 0.8.dp.toPx())
    )
}

private const val FUSION_SHADER = """
uniform shader content;
uniform float4 lobeA;
uniform float4 lobeB;
uniform float4 lobeC;
uniform float fusion;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersion;
uniform float saturation;
uniform float depthEffect;
uniform float tintAlpha;
uniform float rimAlpha;
uniform float glow;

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
    float ab = smin(sdPill(p, lobeA), sdPill(p, lobeB), fusion);
    return smin(ab, sdPill(p, lobeC), fusion);
}

half4 main(float2 coord) {
    float sd = mapSd(coord);
    float cov = smoothstep(0.9, -0.9, sd);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    float depth = max(-sd, 0.0);
    float cMap = 0.0;
    float2 n = float2(0.0, -1.0);
    if (depth < refractionHeight) {
        float2 e = float2(1.0, 0.0);
        float2 g = float2(
            mapSd(coord + e.xy) - mapSd(coord - e.xy),
            mapSd(coord + e.yx) - mapSd(coord - e.yx)
        );
        float gl = length(g);
        if (gl > 0.0001) {
            n = g / gl;
        }
        float2 fromCenter = coord - lobeA.xy;
        float cl = length(fromCenter);
        if (cl > 0.001) {
            float2 bent = n + fromCenter / cl * depthEffect * 0.35;
            float bl = length(bent);
            if (bl > 0.001) {
                n = bent / bl;
            }
        }
        float t = 1.0 - depth / max(refractionHeight, 0.001);
        cMap = 1.0 - sqrt(max(1.0 - t * t, 0.0));
    }

    float2 refracted = coord - n * refractionAmount * cMap;
    half4 color;
    if (dispersion > 0.001 && cMap > 0.01) {
        float2 chroma = n * refractionAmount * cMap * dispersion * 0.85;
        half4 center = content.eval(refracted);
        color = half4(
            content.eval(refracted + chroma).r,
            center.g,
            content.eval(refracted - chroma).b,
            center.a
        );
    } else {
        color = content.eval(refracted);
    }

    float lum = dot(color.rgb, float3(0.2126, 0.7152, 0.0722));
    color.rgb = mix(float3(lum), color.rgb, saturation);
    color.rgb = clamp(color.rgb * 1.03 + 0.01, 0.0, 1.0);
    color.rgb = mix(color.rgb, float3(1.0), clamp(tintAlpha, 0.0, 0.85));

    float rimW = max(2.0, refractionHeight * 0.30);
    float edge = smoothstep(-rimW, 0.0, sd);
    float lit = clamp(dot(n, float2(-0.55, -0.84)), -1.0, 1.0);
    float topSpec = pow(max(lit, 0.0), 1.7);
    float bottomSpec = pow(max(-lit, 0.0), 2.6) * 0.42;
    color.rgb = mix(
        color.rgb,
        float3(1.0),
        clamp(edge * rimAlpha * (topSpec * 0.95 + bottomSpec * 0.55), 0.0, 0.95)
    );

    float edgeInk = edge * (0.42 + 0.32 * max(dot(n, float2(0.5, 0.82)), 0.0));
    color.rgb *= 1.0 - 0.10 * edgeInk * rimAlpha;

    if (lobeA.w > 1.0) {
        float r = max(lobeA.w, 1.0);
        float2 hi = coord - float2(lobeA.x - lobeA.z * 0.46, lobeA.y - r * 0.40);
        float orb = exp(-dot(hi, hi) / (r * r * 0.14)) * glow * 0.24;
        float2 hi2 = coord - float2(lobeA.x + lobeA.z * 0.42, lobeA.y + r * 0.42);
        float under = exp(-dot(hi2, hi2) / (r * r * 0.22)) * glow * 0.08;
        color.rgb += float3(1.0) * (orb + under);
    }

    color.rgb = clamp(color.rgb, 0.0, 1.0);
    return half4(color.rgb * cov, cov);
}
"""