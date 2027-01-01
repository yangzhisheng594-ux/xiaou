package com.openschedule.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.glass.live.DzhzGlassButton as SourceDzhzGlassButton

/**
 * 岱宗盒子按钮 UI 源码（compose-dzhz-ui / COUI-Kit，MPL-2.0）的小U入口。
 * 40dp 视觉圆 + 48dp 交互区，AGSL 边缘光/内光晕/焦散与投影全部走岱宗源码，不是自绘径向渐变。
 */
@Composable
fun DzhzGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
    visualSize: Dp = 40.dp,
    contentColor: Color? = null,
    onVisualBounds: ((Rect) -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    SourceDzhzGlassButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        description = description,
        visualSize = visualSize,
        contentColor = contentColor,
        onVisualBounds = onVisualBounds,
        content = content,
    )
}

@Composable
fun DzhzGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    iconTint: Color? = null,
    badge: Boolean = false,
) {
    val isDark = LocalIsDarkTheme.current
    val tint = iconTint ?: if (isDark) Color.White.copy(alpha = 0.90f) else XiaouInk.copy(alpha = 0.90f)
    DzhzGlassButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        description = contentDescription,
        visualSize = visualSize,
        contentColor = tint,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = tint,
            )
            if (badge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .drawBehind {
                            drawCircle(Color(0xFFFF4D4F))
                            drawCircle(
                                color = Color.White.copy(alpha = 0.9f),
                                radius = size.minDimension * 0.44f,
                                style = Stroke(width = 1.1.dp.toPx()),
                            )
                        },
                )
            }
        }
    }
}
