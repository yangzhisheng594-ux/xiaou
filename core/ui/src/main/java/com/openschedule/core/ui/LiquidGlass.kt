package com.openschedule.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** Apple 体系里唯一强调色：交互蓝。 */
private val AppleBlueLight = Color(0xFF0071E3)
private val AppleBlueDark = Color(0xFF2997FF)

/**
 * iOS 26 风格「液态玻璃」容器：背景真实模糊 + 白罩层 + 顶部高光 + 细描边 + 柔和投影。
 * 不传 [haze] 时退回半透明渐变玻璃底，不至于变成不透明色块。
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    alpha: Float = 0.92f,
    shadowElevation: Dp = 6.dp,
    haze: HazeState? = null,
    content: @Composable () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(cornerRadius)
    val tintAlpha = (alpha * 0.72f).coerceIn(0.42f, 0.78f)
    val style = remember(isDark, tintAlpha) {
        HazeStyle(
            backgroundColor = if (isDark) Color(0xFF0B0D12) else Color(0xFFF5F5F7),
            tints = listOf(HazeTint(if (isDark) Color(0xFF1C1C1E).copy(alpha = tintAlpha) else Color(0xFFF2F2F7).copy(alpha = tintAlpha))),
            blurRadius = 24.dp,
            noiseFactor = 0f,
            fallbackTint = HazeTint(if (isDark) Color(0xFF1C1C1E).copy(alpha = 0.94f) else Color.White.copy(alpha = 0.95f)),
        )
    }
    val glassFill = Brush.verticalGradient(
        if (isDark) {
            listOf(Color(0xFF2C2C2E).copy(alpha = tintAlpha), Color(0xFF1C1C1E).copy(alpha = tintAlpha * 0.9f))
        } else {
            listOf(Color(0xFFF7F7FA).copy(alpha = (tintAlpha + 0.12f).coerceAtMost(0.86f)), Color(0xFFEDEDF2).copy(alpha = tintAlpha * 0.82f))
        },
    )

    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.32f else 0.08f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.18f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .then(
                if (haze != null) Modifier.hazeEffect(haze, style) else Modifier.background(glassFill),
            )
            .drawBehind {
                // 顶部偏左的镜面辉光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = if (isDark) 0.18f else 0.5f), Color.Transparent),
                        center = Offset(size.width * 0.28f, -size.height * 0.15f),
                        radius = maxOf(size.width * 0.62f, size.height * 1.2f),
                    ),
                )
            }
            .then(
                if (isDark) {
                    Modifier.border(
                        1.dp,
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.36f),
                            0.35f to Color.White.copy(alpha = 0.08f),
                            0.7f to Color.White.copy(alpha = 0.03f),
                            1f to Color.White.copy(alpha = 0.24f),
                        ),
                        shape,
                    )
                } else {
                    Modifier.border(
                        1.dp,
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.95f),
                            0.4f to Color.White.copy(alpha = 0.30f),
                            0.75f to Color.Black.copy(alpha = 0.05f),
                            1f to Color.Black.copy(alpha = 0.12f),
                        ),
                        shape,
                    )
                },
            ),
    ) {
        content()
    }
}

/**
 * 液态玻璃分段控件：选中项为带高光的玻璃胶囊 + Apple Blue 文字，冷灰/白底不再偏色。
 */
@Composable
fun LiquidGlassTabBar(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    haze: HazeState? = null,
) {
    val isDark = LocalIsDarkTheme.current
    val accent = if (isDark) AppleBlueDark else AppleBlueLight
    val idle = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF1D1D1F).copy(alpha = 0.58f)
    LiquidGlassSurface(
        modifier = modifier,
        cornerRadius = 22.dp,
        alpha = if (isDark) 0.78f else 0.90f,
        shadowElevation = 6.dp,
        haze = haze,
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            titles.forEachIndexed { i, title ->
                val selected = i == selectedIndex
                val pillShape = RoundedCornerShape(18.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(pillShape)
                        .then(
                            if (selected) {
                                Modifier
                                    .background(
                                        Brush.verticalGradient(
                                            if (isDark) {
                                                listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f))
                                            } else {
                                                listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.62f))
                                            },
                                        ),
                                    )
                                    .border(0.8.dp, Color.White.copy(alpha = if (isDark) 0.28f else 0.85f), pillShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelect(i) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (selected) accent else idle,
                    )
                }
            }
        }
    }
}