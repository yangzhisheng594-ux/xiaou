package com.openschedule.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 小U 液态玻璃设计层（全 App 共用）：
 * 中性清透的「清水玻璃」不是厚白毛玻璃：玻璃体只留薄薄一层冷白折光，
 * 靠顶部镜面高光、底部冷色折射带和单圈细光学边缘建立清晰轮廓；
 * 品牌色不铺进玻璃体，留给选中态、主按钮与少量图标点缀。
 */
object LiquidGlassTokens {
    val CardRadius: Dp = 26.dp
    val TileRadius: Dp = 20.dp
    val CardElevation: Dp = 2.dp
    val PressScale: Float = 0.985f
    val PressScaleSmall: Float = 0.95f
    val SpringDamping: Float = 0.64f
    val SpringStiffness: Float = 520f
}

/**
 * 岱宗盒子同款「边缘光晕」：圆形玻璃按钮/悬浮球外沿一圈贴近边界的纯白柔光 + 冷蓝空气光 + 细白亮环。
 * 不是灰黑投影；浅色下像被背光托起，深色下换成品牌色柔光。
 */
@Composable
fun Modifier.luminousGlassHalo(
    dark: Boolean = LocalIsDarkTheme.current,
    accent: Color = LocalBrandAccent.current,
    spread: Dp = 12.dp,
    strength: Float = 1f,
): Modifier {
    val s = strength.coerceIn(0f, 1.5f)
    if (s <= 0f) return this
    return this.drawBehind {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val reach = spread.toPx() * s
        val outer = r + reach
        if (dark) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to accent.copy(alpha = 0.55f * s),
                    0.62f to accent.copy(alpha = 0.42f * s),
                    0.82f to accent.copy(alpha = 0.16f * s),
                    1f to Color.Transparent,
                    center = c,
                    radius = outer,
                ),
                radius = outer,
                center = c,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.22f * s),
                radius = r - 0.6.dp.toPx(),
                center = c,
                style = Stroke(width = 1.2.dp.toPx()),
            )
        } else {
            // 外圈淡冷蓝空气光，避免纯白在浅灰底上过平
            val bloom = outer + 4.dp.toPx() * s
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.Transparent,
                    0.58f to accent.copy(alpha = 0.08f * s),
                    0.78f to accent.copy(alpha = 0.15f * s),
                    1f to Color.Transparent,
                    center = c,
                    radius = bloom,
                ),
                radius = bloom,
                center = c,
            )
            // 主光晕：贴边最亮，向外柔和散开
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.98f * s),
                    0.58f to Color.White.copy(alpha = 0.95f * s),
                    0.72f to Color.White.copy(alpha = 0.72f * s),
                    0.86f to Color.White.copy(alpha = 0.34f * s),
                    1f to Color.Transparent,
                    center = c,
                    radius = outer,
                ),
                radius = outer,
                center = c,
            )
            // 贴着圆边的细白亮环
            drawCircle(
                color = Color.White.copy(alpha = 0.95f * s),
                radius = r - 0.7.dp.toPx(),
                center = c,
                style = Stroke(width = 1.8.dp.toPx()),
            )
        }
    }
}

/**
 * 给任意 Shape 铺一层液态玻璃材质。调用方负责内容与点击逻辑；
 * 玻璃本身只画清透玻璃体、顶部镜面高光、底部冷色折射带与一圈细光学边缘，不覆盖内容。
 * 压在壁纸上时自动降低白罩浓度，让壁纸真实透进来。
 */
@Composable
fun Modifier.liquidGlassFill(
    shape: Shape,
    alpha: Float = 0.94f,
    glow: Boolean = false,
    border: Boolean = true,
    pressed: Boolean = false
): Modifier {
    val isDark = LocalIsDarkTheme.current
    val accent = LocalBrandAccent.current
    val wallpaper = LocalWallpaperActive.current
    val flat = LocalFlatSurface.current
    val reduced = LocalReducedEffects.current
    if (flat || reduced) {
        val solid = if (flat) {
            if (isDark) Color(0xFF1B1F26) else Color.White
        } else {
            if (isDark) Color(0xFF232831).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.82f)
        }
        var simple = this
            .clip(shape)
            .drawBehind { drawRect(solid) }
        if (border) {
            simple = simple.border(
                width = 0.85.dp,
                color = if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFDDE4EC),
                shape = shape,
            )
        }
        return simple
    }
    // 苹果式清水玻璃：白底上几乎全透，只留极薄白罩；壁纸上加一点白纱保证字能读
    val veil = if (wallpaper) 0.26f else 0f
    val a = alpha.coerceIn(0f, 1f)
    val boost = if (pressed) 1f else 0f
    var m = this
        .clip(shape)
        .drawBehind {
            val w = size.width
            val h = size.height
            if (isDark) {
                drawRect(
                    Brush.linearGradient(
                        0f to Color(0xFF444B58).copy(alpha = (0.28f + 0.06f * boost) * a),
                        0.50f to Color(0xFF1F242C).copy(alpha = 0.16f * a),
                        1f to Color(0xFF11151B).copy(alpha = 0.12f * a),
                        start = Offset(0f, 0f),
                        end = Offset(0f, h)
                    )
                )
                // 顶部镜面高光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (0.14f + 0.06f * boost) * a),
                            Color.White.copy(alpha = 0.03f * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.20f, 0f),
                        radius = w * 0.72f
                    )
                )
                // 底部冷色折射带
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xFF9FB3D0).copy(alpha = 0.07f * a)),
                        startY = h * 0.72f,
                        endY = h
                    )
                )
            } else if (glow) {
                // 光晕圆钮：奶白半透玻璃，边缘像被背光打亮
                drawRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.96f * a),
                        0.48f to Color(0xFFFCFDFF).copy(alpha = 0.86f * a),
                        1f to Color(0xFFEAF2FF).copy(alpha = 0.82f * a),
                        start = Offset(0f, 0f),
                        end = Offset(0f, h)
                    )
                )
                // 顶部内沿倒角
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (0.75f + 0.15f * boost) * a),
                            Color.White.copy(alpha = 0.24f * a),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = h * 0.34f
                    )
                )
                // 左上镜面高光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (0.58f + 0.12f * boost) * a),
                            Color.White.copy(alpha = 0.12f * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.24f, 0f),
                        radius = w * 0.78f
                    )
                )
                // 底部冷色折射带
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xFFB8D4FF).copy(alpha = 0.22f * a)),
                        startY = h * 0.70f,
                        endY = h
                    )
                )
            } else {
                // 清水玻璃体：中心近乎全透，能透出白底/壁纸，不再铺厚白罩
                drawRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = ((0.24f + 0.08f * boost) * a + veil).coerceAtMost(1f)),
                        0.48f to Color(0xFFFAFCFE).copy(alpha = (0.07f * a + veil).coerceAtMost(1f)),
                        1f to Color(0xFFE7EDF5).copy(alpha = (0.11f * a + veil).coerceAtMost(1f)),
                        start = Offset(0f, 0f),
                        end = Offset(0f, h)
                    )
                )
                // 顶部内沿倒角：一条很薄的镜面亮边，建立玻璃厚度
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.42f * a),
                            Color.White.copy(alpha = 0.10f * a),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = h * 0.22f
                    )
                )
                // 左上镜面高光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (0.28f + 0.10f * boost) * a),
                            Color.White.copy(alpha = 0.05f * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.20f, 0f),
                        radius = w * 0.72f
                    )
                )
                // 底部冷色折射带：只留一道极轻蓝灰，不用黑阴影压底
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xFF8798AE).copy(alpha = 0.075f * a)),
                        startY = h * 0.72f,
                        endY = h
                    )
                )
                // 右下角焦散回光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f * a), Color.Transparent),
                        center = Offset(w * 0.74f, h),
                        radius = w * 0.55f
                    )
                )
            }
            if (glow) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = (if (isDark) 0.10f else 0.014f) * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.92f, h * 1.02f),
                        radius = w * 0.82f
                    )
                )
            }
        }
    if (border) {
        m = m.border(
            width = if (glow && !isDark) 1.15.dp else 0.85.dp,
            brush = if (glow && !isDark) Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.98f),
                0.30f to Color.White.copy(alpha = (0.86f + 0.08f * boost).coerceAtMost(1f)),
                0.68f to Color(0xFFE3EEFF).copy(alpha = 0.78f),
                1f to Color.White.copy(alpha = 0.92f)
            ) else Brush.linearGradient(
                0f to Color.White.copy(alpha = if (isDark) (0.30f + 0.06f * boost) else (0.50f + 0.10f * boost).coerceAtMost(1f)),
                0.16f to if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFDDE4EC).copy(alpha = 0.42f + 0.08f * boost),
                0.50f to Color(0xFFC4CDD9).copy(alpha = if (isDark) 0.10f else 0.34f),
                0.80f to Color(0xFFB0BBC9).copy(alpha = if (isDark) 0.14f else 0.38f),
                1f to Color(0xFF8C99AC).copy(alpha = if (isDark) 0.26f else 0.44f)
            ),
            shape = shape
        )
    }
    return m
}

/** 全 App 统一的液态玻璃卡片：替代不透明的 PaperCard / SettingsCard。 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LiquidGlassTokens.CardRadius,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(cornerRadius)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) LiquidGlassTokens.PressScale else 1f,
        animationSpec = spring(
            dampingRatio = LiquidGlassTokens.SpringDamping,
            stiffness = LiquidGlassTokens.SpringStiffness
        ),
        label = "liquidGlassCardScale"
    )
    var m = modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .shadow(
            elevation = if (isDark) 2.dp else LiquidGlassTokens.CardElevation,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (isDark) 0.20f else 0.022f),
            spotColor = Color.Black.copy(alpha = if (isDark) 0.28f else 0.044f)
        )
        .liquidGlassFill(shape, pressed = pressed)
    if (onClick != null) {
        m = m.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClickLabel = onClickLabel
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    }
    Column(modifier = m.padding(contentPadding), content = content)
}

/**
 * 液态玻璃圆形图标按钮（顶部工具、悬浮球入口、游戏返回等共用）。
 * 无外圈白边，按压回弹 + 轻触感，和底部透镜同源。
 */
@Composable
fun LiquidGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 21.dp,
    iconTint: Color? = null,
    badge: Boolean = false,
    glow: Boolean = false
) {
    val isDark = LocalIsDarkTheme.current
    if (glow) {
        DzhzGlassIconButton(
            icon = icon,
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = modifier,
            iconSize = iconSize.coerceAtLeast(20.dp),
            iconTint = iconTint,
            badge = badge,
        )
        return
    }
    val accent = LocalBrandAccent.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) LiquidGlassTokens.PressScaleSmall else 1f,
        animationSpec = spring(
            dampingRatio = 0.56f,
            stiffness = LiquidGlassTokens.SpringStiffness
        ),
        label = "liquidGlassIconScale"
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (glow) {
                    Modifier.luminousGlassHalo(
                        dark = isDark,
                        accent = accent,
                        spread = 12.dp,
                        strength = 1f,
                    )
                } else {
                    Modifier.shadow(
                        elevation = if (isDark) 1.dp else 1.5.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.16f else 0.02f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.24f else 0.04f)
                    )
                }
            )
            .liquidGlassFill(CircleShape, alpha = 0.94f, glow = glow, pressed = pressed)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
            tint = iconTint ?: if (isDark) Color.White.copy(alpha = 0.90f) else XiaouInk.copy(alpha = 0.86f)
        )
        if (badge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .drawBehind {
                        drawCircle(Color(0xFFFF4D4F))
                        drawCircle(
                            color = Color.White.copy(alpha = 0.9f),
                            radius = this.size.minDimension * 0.44f,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.1.dp.toPx())
                        )
                    }
            )
        }
    }
}

/** 共享按压回弹系数：瓦片/小控件直接复用，保证全 App 手感一致。 */
@Composable
fun rememberLiquidPressScale(
    interaction: MutableInteractionSource,
    pressedScale: Float = LiquidGlassTokens.PressScaleSmall
): Float {
    val pressed by interaction.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.58f,
            stiffness = LiquidGlassTokens.SpringStiffness
        ),
        label = "liquidPressScale"
    ).value
}
