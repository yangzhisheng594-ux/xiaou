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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 小U 液态玻璃设计层（全 App 共用）：
 * 白底页面上用「高透白 + 冷色折光边 + 极轻品牌色折射」表达玻璃，不用厚重白描边，
 * 也不把整页压成蓝底/黄底。所有卡片、按钮、瓦片都从这里取同一套玻璃材质与按压回弹。
 */
object LiquidGlassTokens {
    val CardRadius: Dp = 26.dp
    val TileRadius: Dp = 20.dp
    val CardElevation: Dp = 7.dp
    val PressScale: Float = 0.985f
    val PressScaleSmall: Float = 0.95f
    val SpringDamping: Float = 0.64f
    val SpringStiffness: Float = 520f
}

/**
 * 给任意 Shape 铺一层液态玻璃材质。调用方负责内容与点击逻辑；
 * 玻璃本身只画高光/折射感渐变与一圈细光学边缘，不覆盖内容。
 */
@Composable
fun Modifier.liquidGlassFill(
    shape: Shape,
    alpha: Float = 0.94f,
    glow: Boolean = true,
    border: Boolean = true
): Modifier {
    val isDark = LocalIsDarkTheme.current
    val accent = LocalBrandAccent.current
    val a = alpha.coerceIn(0f, 1f)
    var m = this
        .clip(shape)
        .drawBehind {
            val w = size.width
            val h = size.height
            if (isDark) {
                drawRect(
                    Brush.linearGradient(
                        0f to Color(0xFF2A2E37).copy(alpha = 0.86f * a),
                        0.55f to Color(0xFF1D2028).copy(alpha = 0.76f * a),
                        1f to Color(0xFF15181E).copy(alpha = 0.80f * a),
                        start = Offset(0f, 0f),
                        end = Offset(0f, h)
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.12f * a), Color.Transparent),
                        center = Offset(w * 0.16f, 0f),
                        radius = w * 0.95f
                    )
                )
            } else {
                drawRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.88f * a),
                        0.52f to Color(0xFFFBFCFE).copy(alpha = 0.74f * a),
                        1f to Color(0xFFEEF1F5).copy(alpha = 0.62f * a),
                        start = Offset(0f, 0f),
                        end = Offset(0f, h)
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.62f * a), Color.Transparent),
                        center = Offset(w * 0.16f, 0f),
                        radius = w * 0.95f
                    )
                )
            }
            if (glow) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = (if (isDark) 0.12f else 0.032f) * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.92f, h * 1.02f),
                        radius = w * 0.82f
                    )
                )
            }
            // 底部厚玻璃内阴影，让卡片有真实厚度而不是死白纸片
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = (if (isDark) 0.20f else 0.032f) * a)),
                    startY = h * 0.58f,
                    endY = h
                )
            )
        }
    if (border) {
        m = m.border(
            width = 0.8.dp,
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (isDark) 0.26f else 0.88f),
                0.36f to Color.White.copy(alpha = if (isDark) 0.05f else 0.26f),
                0.72f to Color(0xFFB7C0CC).copy(alpha = if (isDark) 0.08f else 0.10f),
                1f to Color.Black.copy(alpha = if (isDark) 0.24f else 0.055f)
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
            ambientColor = Color.Black.copy(alpha = if (isDark) 0.24f else 0.045f),
            spotColor = Color.Black.copy(alpha = if (isDark) 0.32f else 0.085f)
        )
        .liquidGlassFill(shape)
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
    glow: Boolean = true
) {
    val isDark = LocalIsDarkTheme.current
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
            .shadow(
                elevation = if (isDark) 1.dp else 5.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.20f else 0.04f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.28f else 0.08f)
            )
            .liquidGlassFill(CircleShape, alpha = 0.96f, glow = glow)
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
            tint = iconTint ?: if (isDark) Color.White.copy(alpha = 0.88f) else XiaouInk.copy(alpha = 0.82f)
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
