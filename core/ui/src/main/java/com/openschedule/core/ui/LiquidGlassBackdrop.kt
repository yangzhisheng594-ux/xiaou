package com.openschedule.core.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 0.39.7 真实背景玻璃层：把页面内容录进系统 RenderNode，底栏/选中胶囊在绘制时
 * 直接重录这段内容并经过 AGSL 圆角 SDF 折射 + 色散 + 高斯模糊。
 *
 * 思路对照 GitHub 开源实现 Kyant0/AndroidLiquidGlass 与 chrisbanes/haze：
 * 1. 源节点把整页画进自己的 RenderNode（同时原样画到窗口）；
 * 2. 玻璃元素把对应区域重录进局部 RenderNode：平移后 drawRenderNode(源)；
 * 3. 局部 RenderNode 挂 RenderEffect：先 blur 再 RuntimeShader 折射，边缘按圆弧
 *    （circleMap）偏移采样，靠近边缘最强、中间保持通透；开启色散时 R/B 通道反向错位；
 * 4. Android 12 只走模糊，Android 13+ 才启用 AGSL 折射；低版本/测试环境自动降级为半透明玻璃。
 */
@Stable
class LiquidBackdrop internal constructor(internal val node: LiquidBackdropNode?) {
    internal var coordinates: LayoutCoordinates? by mutableStateOf(null)
    /** 正在录制源内容时置位：子树里的玻璃此时禁止再采样同一背景，避免 RenderNode 自引用导致 RenderThread 栈溢出。 */
    internal var recording: Boolean = false
    /** 源内容只录底栏附近一条带（底栏是唯一采样方），带顶相对整页的偏移。 */
    internal var bandTop: Float = 0f
    /** 源 RenderNode 实际录制高度。 */
    internal var bandHeight: Float = 0f
}

/** API 29+ 的原始 RenderNode 包装；低版本不加载这个类，避免 NoClassDefFound。 */
internal class LiquidBackdropNode {
    val renderNode = android.graphics.RenderNode("liquidSource")
}

internal class LiquidLensNode {
    val renderNode = android.graphics.RenderNode("liquidLens")
}

@Composable
fun rememberLiquidBackdrop(): LiquidBackdrop {
    val node = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { LiquidBackdropNode() }.getOrNull()
        } else null
    }
    return remember(node) { LiquidBackdrop(node) }
}

val LocalLiquidBackdrop = staticCompositionLocalOf<LiquidBackdrop?> { null }

/** 把当前子树（含画布背景与页面内容）录进背景 RenderNode，供上层玻璃采样；底部栏自身不放进这层，避免自采样。 */
fun Modifier.liquidBackdropSource(backdrop: LiquidBackdrop): Modifier =
    this then LiquidBackdropSourceElement(backdrop)

private class LiquidBackdropSourceElement(
    val backdrop: LiquidBackdrop
) : ModifierNodeElement<LiquidBackdropSourceNode>() {
    override fun create() = LiquidBackdropSourceNode(backdrop)
    override fun update(node: LiquidBackdropSourceNode) {
        node.backdrop = backdrop
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "liquidBackdropSource"
    }
    override fun equals(other: Any?): Boolean =
        other is LiquidBackdropSourceElement && other.backdrop == backdrop
    override fun hashCode(): Int = backdrop.hashCode()
}

private class LiquidBackdropSourceNode(
    var backdrop: LiquidBackdrop
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {
    override fun ContentDrawScope.draw() {
        val holder = backdrop.node
        if (holder == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            drawContent()
            return
        }
        val w = size.width.roundToInt().coerceAtLeast(1)
        val h = size.height.roundToInt().coerceAtLeast(1)
        // 只有底部液态玻璃底栏采样背景。整页录进 RenderNode 再画一遍等于每帧全屏双倍绘制，
        // 页面越长、卡片/插件越多越卡；这里只录底栏会采样到的底部一条（280dp 足够罩住
        // 底栏本体 + 24dp 采样边距 + 折射/模糊外扩），其余内容直接画到窗口。
        val bandH = minOf(h, 280.dp.toPx().roundToInt().coerceAtLeast(1))
        val bandTop = h - bandH
        // 页面本身始终只画一遍到窗口（不再用 RenderNode 整页回放，避免每帧全屏双倍绘制）；
        // RenderNode 只额外录底栏附近的一条带，供唯一会采样背景的液态玻璃底栏折射/模糊使用。
        var recorded = false
        backdrop.recording = true
        try {
            val rn = holder.renderNode
            rn.setPosition(0, 0, w, bandH)
            val recording = rn.beginRecording()
            try {
                val scope = this
                // 用 Compose 的 draw 扩展把共享 DrawContext 的 canvas 临时切到 RenderNode 的 RecordingCanvas，
                // 这样 scope.drawContent() 才会真正录进 RenderNode（直接调 scope.drawContent() 会画到窗口上）。
                draw(scope, layoutDirection, Canvas(recording), Size(w.toFloat(), bandH.toFloat())) {
                    translate(top = -bandTop.toFloat()) {
                        scope.drawContent()
                    }
                }
            } finally {
                rn.endRecording()
            }
            backdrop.bandTop = bandTop.toFloat()
            backdrop.bandHeight = bandH.toFloat()
            recorded = true
        } catch (_: Throwable) {
            // 软件渲染（Robolectric / 低端环境）不支持 RenderNode，玻璃走半透明兜底，页面照常绘制
        } finally {
            backdrop.recording = false
        }
        if (!recorded) {
            backdrop.bandTop = 0f
            backdrop.bandHeight = h.toFloat()
        }
        // 正常把整页（全部内容）画到窗口；底栏在之后的子树绘制里采样上面录好的底部带
        drawContent()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) backdrop.coordinates = coordinates
    }

    override fun onDetach() {
        backdrop.coordinates = null
    }
}

internal object GlassPalette {
    val IosGlassMist = Color(0xFFCFE8FF)
    val IosGlassGlow = Color(0xFF8FD4FF)
    val IosGlassInk = Color(0xFF1D1D1F)
}

/** 玻璃元素的光学参数（像素单位）。 */
@Stable
data class LiquidLensStyle(
    val blurPx: Float,
    val lensHeightPx: Float,
    val lensAmountPx: Float,
    val dispersion: Float,
    val saturation: Float,
    val depthEffect: Float,
    val paddingPx: Float
)

/**
 * 一个玻璃面（底栏底座或选中胶囊）的光学渲染器。内部持有 AGSL RuntimeShader 与 RenderNode，
 * 每帧只更新 uniform；设备不支持时自动退回模糊或纯半透明。
 */
@Stable
class LiquidLensRenderer {
    internal val lensNode: LiquidLensNode? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { LiquidLensNode() }.getOrNull()
    } else null

    private val shader: android.graphics.RuntimeShader? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@lazy null
        try {
            android.graphics.RuntimeShader(LENS_SHADER)
        } catch (_: Throwable) {
            null
        }
    }

    internal fun effect(pad: Float, w: Float, h: Float, radius: Float, style: LiquidLensStyle): android.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        var effect: android.graphics.RenderEffect? = null
        if (style.blurPx > 0.4f) {
            try {
                effect = android.graphics.RenderEffect.createBlurEffect(
                    style.blurPx,
                    style.blurPx,
                    android.graphics.Shader.TileMode.CLAMP
                )
            } catch (_: Throwable) {
                effect = null
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            style.lensHeightPx > 0.4f && style.lensAmountPx > 0.4f
        ) {
            val sh = shader
            if (sh != null) {
                try {
                    sh.setFloatUniform("rect", pad, pad, pad + w, pad + h)
                    sh.setFloatUniform("cornerRadius", radius)
                    sh.setFloatUniform("refractionHeight", style.lensHeightPx)
                    // 负号让边缘采样向玻璃内侧弯曲，形成凸透镜的聚拢/放大感
                    sh.setFloatUniform("refractionAmount", -style.lensAmountPx)
                    sh.setFloatUniform("dispersion", style.dispersion)
                    sh.setFloatUniform("saturation", style.saturation)
                    sh.setFloatUniform("depthEffect", style.depthEffect)
                    val lens = android.graphics.RenderEffect.createRuntimeShaderEffect(sh, "content")
                    effect = if (effect != null) {
                        android.graphics.RenderEffect.createChainEffect(lens, effect)
                    } else {
                        lens
                    }
                } catch (_: Throwable) {
                    // 保留已经创建好的模糊效果
                }
            }
        }
        return effect
    }
}

/** 取底栏元素在背景层坐标系中的偏移。 */
internal fun DrawScope.backdropSourceOffset(
    backdrop: LiquidBackdrop,
    owner: LayoutCoordinates?
): Offset? {
    val src = backdrop.coordinates ?: return null
    if (owner == null || !src.isAttached || !owner.isAttached) return null
    return try {
        src.localPositionOf(owner)
    } catch (_: Throwable) {
        try {
            owner.positionInWindow() - src.positionInWindow()
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * 在 Canvas 里画一块真实背景玻璃：若背景节点可用，则采样并折射/模糊；否则半透明兜底。
 * 采样失败不会抛异常，只会少一层真实感，不影响交互和截图测试。
 */
fun DrawScope.drawLiquidGlass(
    backdrop: LiquidBackdrop?,
    renderer: LiquidLensRenderer,
    owner: LayoutCoordinates?,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    radiusPx: Float,
    style: LiquidLensStyle,
    tintAlpha: Float,
    rimAlpha: Float = 1f,
    fallbackAlpha: Float = 0.62f,
    pressed: Float = 0f,
    layerAlpha: Float = 1f,
    glow: Float = 0f,
    surfaceTint: Color = Color.White,
    fallbackColor: Color = Color.White
) {
    if (w <= 0f || h <= 0f) return
    val shapePath = Path().apply {
        addRoundRect(RoundRect(Rect(x, y, x + w, y + h), CornerRadius(radiusPx, radiusPx)))
    }
    var sampled = false
    val srcHolder = backdrop?.node
    val lensHolder = renderer.lensNode
    val fx = if (srcHolder != null && lensHolder != null) {
        renderer.effect(style.paddingPx, w, h, radiusPx, style)
    } else null
    if (srcHolder != null && lensHolder != null && backdrop != null && !backdrop.recording && fx != null) {
        val srcOffset = backdropSourceOffset(backdrop, owner)
        if (srcOffset != null) {
            val pad = style.paddingPx
            val layerW = (w + pad * 2f).roundToInt()
            val layerH = (h + pad * 2f).roundToInt()
            if (layerW > 1 && layerH > 1) {
                try {
                    val layerLeft = x - pad
                    val layerTop = y - pad
                    val dx = srcOffset.x + layerLeft
                    val dy = srcOffset.y + layerTop - backdrop.bandTop
                    val lens = lensHolder.renderNode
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
                    lens.setRenderEffect(fx)
                    clipPath(shapePath) {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawRenderNode(lens)
                        }
                    }
                    sampled = true
                } catch (_: Throwable) {
                    runCatching { lensHolder.renderNode.setRenderEffect(null) }
                }
            }
        }
    }
    if (!sampled) {
        drawRoundRect(
            color = fallbackColor.copy(alpha = fallbackAlpha * layerAlpha.coerceIn(0f, 1f)),
            topLeft = Offset(x, y),
            size = Size(w, h),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
    }
    clipPath(shapePath) {
        // 玻璃表面薄染，保持清透，不压灰
        drawRect(surfaceTint.copy(alpha = tintAlpha), topLeft = Offset(x, y), size = Size(w, h))
        // 左上内壁柔光
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.16f + 0.10f * pressed) * rimAlpha),
                    Color.Transparent
                ),
                start = Offset(x, y),
                end = Offset(x + w * 0.44f, y + h * 0.58f)
            ),
            topLeft = Offset(x, y),
            size = Size(w, h)
        )
        // 底部浅天蓝反光，让玻璃在纯白画布上仍有通透的厚度
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, GlassPalette.IosGlassMist.copy(alpha = 0.11f * rimAlpha)),
                startY = y + h * 0.56f,
                endY = y + h
            ),
            topLeft = Offset(x, y),
            size = Size(w, h)
        )
        if (pressed > 0.005f) {
            drawRect(
                Color.White.copy(alpha = 0.075f * pressed),
                topLeft = Offset(x, y),
                size = Size(w, h)
            )
        }
        if (glow > 0.001f) {
            // 选中胶囊专属的液态高光：左上柔光核 + 底部浅蓝焦散 + 内壁亮弧，像一颗被光打透的玻璃泡
            val g = glow * layerAlpha
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color.White.copy(alpha = 0.62f * g),
                        0.55f to Color.White.copy(alpha = 0.22f * g),
                        1f to Color.Transparent
                    ),
                    center = Offset(x + w * 0.30f, y + h * 0.10f),
                    radius = maxOf(w * 0.36f, h * 0.9f)
                ),
                topLeft = Offset(x, y),
                size = Size(w, h)
            )
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        GlassPalette.IosGlassGlow.copy(alpha = 0.30f * g),
                        GlassPalette.IosGlassMist.copy(alpha = 0.14f * g),
                        Color.Transparent
                    ),
                    center = Offset(x + w * 0.76f, y + h * 0.90f),
                    radius = w * 0.42f
                ),
                topLeft = Offset(x, y + h * 0.48f),
                size = Size(w, h * 0.56f)
            )
            // 内壁亮弧：只在上半圈，随圆角收起，不做整圈蓝描边
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.85f * g),
                        Color.White.copy(alpha = 0.24f * g),
                        Color.Transparent
                    ),
                    startY = y,
                    endY = y + h * 0.62f
                ),
                topLeft = Offset(x + 0.6.dp.toPx(), y + 0.6.dp.toPx()),
                size = Size(w - 1.2.dp.toPx(), h - 1.2.dp.toPx()),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = 1.7.dp.toPx())
            )
            // 左下小镜面点
            drawCircle(
                color = Color.White.copy(alpha = 0.78f * g),
                radius = 1.3.dp.toPx(),
                center = Offset(x + w * 0.085f, y + h * 0.56f)
            )
        }
    }
    // 高光边：左上最亮，右下回光；外沿只留极淡中性折射丝线，不用蓝描边
    val rim = Brush.linearGradient(
        colorStops = arrayOf(
            0f to Color.White.copy(alpha = 0.94f * rimAlpha),
            0.16f to Color.White.copy(alpha = 0.46f * rimAlpha),
            0.44f to Color.White.copy(alpha = 0.12f * rimAlpha),
            0.74f to Color.White.copy(alpha = 0.24f * rimAlpha),
            1f to Color.White.copy(alpha = 0.80f * rimAlpha)
        ),
        start = Offset(x, y),
        end = Offset(x + w, y + h)
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(width = 1.3.dp.toPx())
    )
    drawRoundRect(
        color = GlassPalette.IosGlassInk.copy(alpha = 0.075f * rimAlpha),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(width = 0.7.dp.toPx())
    )
}

/** 用系统模糊画布给选中胶囊托一层柔和接触影；只投在胶囊轮廓外侧，避免半透明兜底时把胶囊内部压灰。 */
fun DrawScope.drawLiquidSoftShadow(
    paint: Paint,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    radiusPx: Float,
    offsetY: Float,
    alpha: Float
) {
    if (alpha <= 0.004f) return
    val cutout = Path().apply {
        addRoundRect(RoundRect(Rect(x, y, x + w, y + h), CornerRadius(radiusPx, radiusPx)))
    }
    clipPath(cutout, ClipOp.Difference) {
        drawIntoCanvas { canvas ->
            paint.color = android.graphics.Color.argb(
                (alpha.coerceIn(0f, 1f) * 255f).roundToInt(),
                28,
                44,
                68
            )
            canvas.nativeCanvas.drawRoundRect(
                x, y + offsetY, x + w, y + h + offsetY,
                radiusPx, radiusPx, paint
            )
        }
    }
}

@Composable
fun rememberSoftShadowPaint(blurDp: Float = 6f): Paint = remember(blurDp) {
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(blurDp, BlurMaskFilter.Blur.NORMAL)
    }
}

private const val LENS_SHADER = """
uniform shader content;
uniform float4 rect;
uniform float cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersion;
uniform float saturation;
uniform float depthEffect;

float sdRoundRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = (rect.zw - rect.xy) * 0.5;
    float2 center = rect.xy + halfSize;
    float2 centered = coord - center;
    float radius = min(cornerRadius, min(halfSize.x, halfSize.y));
    float sd = sdRoundRect(centered, halfSize, radius);
    if (sd > 0.0) {
        return content.eval(coord);
    }
    half4 color;
    if (-sd >= refractionHeight) {
        color = content.eval(coord);
    } else {
        float t = 1.0 - (-sd) / max(refractionHeight, 0.001);
        float d = circleMap(t) * refractionAmount;
        float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
        float2 grad = normalize(
            gradSdRoundRect(centered, halfSize, gradRadius) +
            depthEffect * normalize(centered + float2(0.0001, 0.0001))
        );
        float2 refracted = coord + d * grad;
        color = content.eval(refracted);
        if (dispersion > 0.001) {
            // 0.44.5：整圈内外沿都有色散——不再乘 centered.x*centered.y，四条直边中段也有明显 R/B 错位
            float spread = dispersion * (0.28 + 0.72 * t) * 0.24;
            float2 shift = d * grad * spread;
            color.r = content.eval(refracted + shift).r;
            color.b = content.eval(refracted - shift).b;
            // 只保留真实的 R/B 采样错位形成的色散，不再叠加任何“贴上去”的彩色棱镜带
        }
    }
    float lum = dot(color.rgb, float3(0.213, 0.715, 0.072));
    color.rgb = mix(float3(lum), color.rgb, saturation);
    return color;
}
"""