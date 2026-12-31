package com.openschedule.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** 小游戏专属图标：微信小程序式的彩色圆角方形 + 高识别玩法符号。 */
internal enum class GameArt {
    HOP, DROP2026, HZAU2048, MALL, SLIDE, SOKOBAN, MINES,
    MEMORY, REACTION, GOMOKU, GO, XIANGQI, TIC, CREATOR,
}

internal fun gameArtColors(art: GameArt): Pair<Color, Color> = when (art) {
    GameArt.HOP -> Color(0xFF63C7FF) to Color(0xFF1D74DB)
    GameArt.DROP2026 -> Color(0xFFFF7A8A) to Color(0xFFD61F4A)
    GameArt.HZAU2048 -> Color(0xFFFFC857) to Color(0xFFE8891A)
    GameArt.MALL -> Color(0xFFFFFFFF) to Color(0xFFEAF2FF)
    GameArt.SLIDE -> Color(0xFFB39BFF) to Color(0xFF6A48E8)
    GameArt.SOKOBAN -> Color(0xFFFFB454) to Color(0xFFD96B16)
    GameArt.MINES -> Color(0xFF7EC8FF) to Color(0xFF2563C9)
    GameArt.MEMORY -> Color(0xFFFF9BD2) to Color(0xFFD63384)
    GameArt.REACTION -> Color(0xFFB8F55A) to Color(0xFF18A957)
    GameArt.GOMOKU -> Color(0xFFF3D9A4) to Color(0xFFB88A4A)
    GameArt.GO -> Color(0xFFA8D5C8) to Color(0xFF2F7768)
    GameArt.XIANGQI -> Color(0xFFFF8A70) to Color(0xFFC81E1E)
    GameArt.TIC -> Color(0xFF80E5F5) to Color(0xFF1893D0)
    GameArt.CREATOR -> Color(0xFFB5A5C8) to Color(0xFF6D5A86)
}

@Composable
internal fun GameAppIcon(
    art: GameArt,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    shadow: Boolean = true,
) {
    val (top, bottom) = gameArtColors(art)
    val shape = RoundedCornerShape(size * 0.28f)
    val base = modifier.size(size)
    val decorated = if (shadow) {
        base.shadow(
            4.dp, shape, clip = false,
            ambientColor = Color.Black.copy(alpha = 0.16f),
            spotColor = Color.Black.copy(alpha = 0.24f),
        )
    } else base
    val density = LocalDensity.current
    val textSize = with(density) { (size * 0.27f).toSp() }
    Box(
        decorated
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        when (art) {
            GameArt.DROP2026 -> Drop2026Icon(textSize)
            GameArt.HZAU2048 -> Grid2048Icon(size)
            GameArt.SLIDE -> SlideIcon(size)
            GameArt.XIANGQI -> XiangqiIcon(size, textSize)
            GameArt.CREATOR -> CreatorIcon(size)
            else -> Canvas(Modifier.fillMaxSize()) {
                scale(scale = this.size.width / 64f, pivot = Offset.Zero) { drawGlyph(art) }
            }
        }
    }
}

/** 按下时卡片轻微淡出，松开淡入，和按压回弹一起形成触感。 */
@Composable
internal fun rememberCardPressFade(interaction: MutableInteractionSource): Float {
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "cardPressFade",
    )
    return alpha
}

/** 卡片依次淡入上浮；返回小游戏页时也会重新触发。 */
@Composable
internal fun GameFadeIn(
    index: Int,
    modifier: Modifier = Modifier,
    revealKey: Any = Unit,
    content: @Composable () -> Unit,
) {
    key(revealKey) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (index > 0) delay(index * 42L)
            shown = true
        }
        val alpha by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "gameFadeAlpha",
        )
        val scale by animateFloatAsState(
            targetValue = if (shown) 1f else 0.97f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "gameFadeScale",
        )
        val rise = with(LocalDensity.current) { 12.dp.toPx() }
        val offset by animateFloatAsState(
            targetValue = if (shown) 0f else rise,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "gameFadeRise",
        )
        Box(modifier.graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            translationY = offset
        }) { content() }
    }
}

/** 非官方/作者作品的通用图标：用作品名首字 + 独立渐变色，保证不靠点开也能区分。 */
@Composable
internal fun GameLetterIcon(
    title: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
) {
    val shape = RoundedCornerShape(size * 0.28f)
    val top = gameCardTop(color, false)
    val bottom = gameCardBottom(color, false)
    val density = LocalDensity.current
    val textSize = with(density) { (size * 0.40f).toSp() }
    val letter = title.trim().take(1).ifBlank { "游" }
    Box(
        modifier.size(size)
            .shadow(
                2.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = 0.10f),
                spotColor = Color.Black.copy(alpha = 0.14f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, color, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            scale(scale = this.size.width / 64f, pivot = Offset.Zero) {
                drawCircle(Color.White.copy(alpha = 0.16f), 17f, Offset(55f, 10f))
                drawCircle(Color.White.copy(alpha = 0.10f), 10f, Offset(8f, 58f))
            }
        }
        Text(letter, color = Color.White, fontSize = textSize, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun Drop2026Icon(textSize: androidx.compose.ui.unit.TextUnit) {
    Canvas(Modifier.fillMaxSize()) {
        scale(scale = this.size.width / 64f, pivot = Offset.Zero) {
            drawCircle(Color.White.copy(alpha = 0.20f), 7f, Offset(10f, 12f))
            drawCircle(Color(0xFFFFE066).copy(alpha = 0.9f), 3.2f, Offset(54f, 11f))
            drawCircle(Color.White.copy(alpha = 0.55f), 2.4f, Offset(51f, 53f))
            drawRoundRect(Color(0xFFFFE066).copy(alpha = 0.9f), Offset(8f, 48f), Size(5f, 9f), CornerRadius(1.5f))
            drawRoundRect(Color.White.copy(alpha = 0.55f), Offset(52f, 33f), Size(4.5f, 8f), CornerRadius(1.5f))
        }
    }
    Text(
        "2026",
        color = Color.White,
        fontSize = textSize,
        fontWeight = FontWeight.Black,
        letterSpacing = (-0.6).sp,
        maxLines = 1,
        modifier = Modifier.graphicsLayer(rotationZ = -6f),
    )
}

@Composable
private fun Grid2048Icon(size: Dp) {
    val gap = size * 0.04f
    val tile = size * 0.255f
    val radius = tile * 0.24f
    val digits = listOf(
        Triple("2", Color(0xFFFFF3D6), Color(0xFFB45309)),
        Triple("0", Color(0xFFFFE0B2), Color(0xFF9C4221)),
        Triple("4", Color(0xFFFFFFFF), Color(0xFFD97706)),
        Triple("8", Color(0xFF7C2D12), Color(0xFFFFEDD5)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        digits.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { (digit, bg, fg) ->
                    val fs = with(LocalDensity.current) { (tile * 0.62f).toSp() }
                    Box(
                        Modifier.size(tile).clip(RoundedCornerShape(radius)).background(bg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(digit, color = fg, fontSize = fs, fontWeight = FontWeight.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideIcon(size: Dp) {
    val tile = size * 0.20f
    val gap = size * 0.028f
    val radius = tile * 0.24f
    val fs = with(LocalDensity.current) { (tile * 0.58f).toSp() }
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        listOf(1..3, 4..6, 7..9).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { n ->
                    if (n == 9) {
                        Box(Modifier.size(tile))
                    } else {
                        Box(
                            Modifier.size(tile).clip(RoundedCornerShape(radius))
                                .background(Color.White.copy(alpha = 0.94f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("$n", color = Color(0xFF4C1D95), fontSize = fs, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XiangqiIcon(size: Dp, textSize: androidx.compose.ui.unit.TextUnit) {
    Canvas(Modifier.fillMaxSize()) {
        scale(scale = this.size.width / 64f, pivot = Offset.Zero) {
            drawCircle(Color.Black.copy(alpha = 0.16f), 22.5f, Offset(32f, 33.5f))
            drawCircle(Color(0xFFFFF1D6), 22f, Offset(32f, 32f))
            drawCircle(Color(0xFFC81E1E), 18.5f, Offset(32f, 32f), style = Stroke(2.2f))
        }
    }
    Text(
        "帅",
        color = Color(0xFFB91C1C),
        fontSize = with(LocalDensity.current) { (size * 0.35f).toSp() },
        fontWeight = FontWeight.Black,
    )
}

@Composable
private fun CreatorIcon(size: Dp) {
    Canvas(Modifier.fillMaxSize()) {
        scale(scale = this.size.width / 64f, pivot = Offset.Zero) {
            drawCircle(Color.White.copy(alpha = 0.16f), 18f, Offset(54f, 12f))
            drawLine(Color.White, Offset(32f, 18f), Offset(32f, 46f), 6.5f, StrokeCap.Round)
            drawLine(Color.White, Offset(18f, 32f), Offset(46f, 32f), 6.5f, StrokeCap.Round)
            drawSparkle(Offset(50f, 17f), 4.5f, Color(0xFFFFE066))
        }
    }
}

private fun DrawScope.drawGlyph(art: GameArt) {
    when (art) {
        GameArt.HOP -> {
            drawRoundRect(Color(0xFF0B3B78).copy(alpha = 0.36f), Offset(8f, 46f), Size(48f, 9f), CornerRadius(4.5f))
            drawRoundRect(Color.White.copy(alpha = 0.32f), Offset(13f, 46f), Size(38f, 2.4f), CornerRadius(1.2f))
            drawLine(Color.White, Offset(31f, 13f), Offset(31f, 46f), 3.2f, StrokeCap.Round)
            drawCircle(Color.White, 2.6f, Offset(31f, 12f))
            val flag = Path().apply {
                moveTo(32.5f, 15f)
                cubicTo(39f, 10.5f, 44f, 19f, 53f, 14f)
                lineTo(53f, 27f)
                cubicTo(44f, 32f, 39f, 23.5f, 32.5f, 28f)
                close()
            }
            drawPath(flag, Color.White)
            drawCircle(Color(0xFFFFD166), 2.2f, Offset(42f, 21f))
            drawSparkle(Offset(12f, 18f), 3.2f, Color.White.copy(alpha = 0.85f))
            drawSparkle(Offset(51f, 37f), 2.2f, Color.White.copy(alpha = 0.6f))
        }

        GameArt.MALL -> {
            // 白底单色蓝购物袋：袋身中间挖出亚马逊式弯钩微笑箭头。
            val bagBlue = Color(0xFF2F6FEF)
            drawArc(
                bagBlue, 180f, 180f, false,
                Offset(24f, 13f), Size(16f, 19f), style = Stroke(3.5f, cap = StrokeCap.Round),
            )
            drawRoundRect(bagBlue, Offset(17f, 23f), Size(30f, 30f), CornerRadius(7f))
            val smile = Path().apply {
                moveTo(22.5f, 34.5f)
                cubicTo(25f, 42f, 35.5f, 44f, 41.5f, 38.2f)
            }
            drawPath(
                smile, Color.White,
                style = Stroke(3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val hook = Path().apply {
                moveTo(39.8f, 36.2f)
                lineTo(44.5f, 35f)
                lineTo(43.4f, 40.6f)
            }
            drawPath(
                hook, Color.White,
                style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        GameArt.SOKOBAN -> {
            drawLine(Color.White.copy(alpha = 0.94f), Offset(12f, 15f), Offset(40f, 15f), 4.2f, StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(40f, 8.5f); lineTo(53f, 15f); lineTo(40f, 21.5f); close()
            }
            drawPath(arrow, Color.White.copy(alpha = 0.94f))
            drawRoundRect(Color(0xFFFFE4B8), Offset(19f, 27f), Size(27f, 26f), CornerRadius(4f))
            drawRoundRect(
                Color(0xFF8A4B12), Offset(19f, 27f), Size(27f, 26f), CornerRadius(4f),
                style = Stroke(2.4f),
            )
            drawLine(Color(0xFF8A4B12).copy(alpha = 0.7f), Offset(22f, 30f), Offset(43f, 50f), 2f, StrokeCap.Round)
            drawLine(Color(0xFF8A4B12).copy(alpha = 0.7f), Offset(43f, 30f), Offset(22f, 50f), 2f, StrokeCap.Round)
        }

        GameArt.MINES -> {
            for (i in 0 until 8) {
                val a = Math.toRadians((i * 45).toDouble())
                val dx = kotlin.math.cos(a).toFloat()
                val dy = kotlin.math.sin(a).toFloat()
                drawLine(
                    Color(0xFF102A52), Offset(32f + dx * 10f, 35f + dy * 10f),
                    Offset(32f + dx * 19f, 35f + dy * 19f), 4.4f, StrokeCap.Round,
                )
            }
            drawCircle(Color(0xFF102A52), 10.5f, Offset(32f, 35f))
            drawCircle(Color.White.copy(alpha = 0.8f), 2.2f, Offset(28f, 31f))
            drawSparkle(Offset(51f, 14f), 3f, Color.White.copy(alpha = 0.9f))
        }

        GameArt.MEMORY -> {
            rotate(-10f, pivot = Offset(23f, 31f)) {
                drawRoundRect(Color(0xFF6D28D9), Offset(12f, 16f), Size(22f, 30f), CornerRadius(4.5f))
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(16f, 20f), Size(14f, 22f), CornerRadius(3f))
            }
            rotate(9f, pivot = Offset(37f, 33f)) {
                drawRoundRect(Color.White, Offset(26f, 18f), Size(23f, 30f), CornerRadius(4.5f))
                drawCircle(Color(0xFFEC4899), 3.3f, Offset(34.2f, 30.2f))
                drawCircle(Color(0xFFEC4899), 3.3f, Offset(40.2f, 30.2f))
                val heart = Path().apply {
                    moveTo(31.1f, 32.2f); lineTo(37.2f, 42.2f); lineTo(43.3f, 32.2f); close()
                }
                drawPath(heart, Color(0xFFEC4899))
            }
        }

        GameArt.REACTION -> {
            drawCircle(Color.White.copy(alpha = 0.18f), 4.5f, Offset(12f, 13f))
            drawCircle(Color.White.copy(alpha = 0.16f), 5.5f, Offset(52f, 50f))
            val bolt = Path().apply {
                moveTo(36f, 7f); lineTo(21f, 34f); lineTo(30.5f, 34f)
                lineTo(26f, 57f); lineTo(46f, 27f); lineTo(35.5f, 27f); lineTo(42f, 7f); close()
            }
            drawPath(bolt, Color(0xFFFFE34D))
        }

        GameArt.GOMOKU -> {
            for (i in 0 until 5) {
                val p = 13f + i * 9.5f
                drawLine(Color(0xFF6B4423).copy(alpha = 0.5f), Offset(p, 13f), Offset(p, 51f), 1.5f)
                drawLine(Color(0xFF6B4423).copy(alpha = 0.5f), Offset(13f, p), Offset(51f, p), 1.5f)
            }
            drawCircle(Color(0xFF16181D), 4.3f, Offset(22.5f, 22.5f))
            drawCircle(Color(0xFF16181D), 4.3f, Offset(32f, 32f))
            drawCircle(Color(0xFF16181D), 4.3f, Offset(41.5f, 41.5f))
            drawCircle(Color.White, 4.3f, Offset(41.5f, 22.5f))
            drawCircle(Color.White, 4.3f, Offset(22.5f, 41.5f))
            drawCircle(Color(0xFF6B4423).copy(alpha = 0.32f), 4.3f, Offset(41.5f, 22.5f), style = Stroke(1.2f))
            drawCircle(Color(0xFF6B4423).copy(alpha = 0.32f), 4.3f, Offset(22.5f, 41.5f), style = Stroke(1.2f))
        }

        GameArt.GO -> {
            for (i in 0 until 3) {
                val p = 22f + i * 10f
                drawLine(Color.White.copy(alpha = 0.20f), Offset(p, 14f), Offset(p, 50f), 1.5f)
                drawLine(Color.White.copy(alpha = 0.20f), Offset(14f, p), Offset(50f, p), 1.5f)
            }
            drawCircle(Color.Black.copy(alpha = 0.18f), 12.5f, Offset(26f, 33f))
            drawCircle(Color(0xFF15171C), 12.5f, Offset(25f, 32f))
            drawCircle(Color.White.copy(alpha = 0.30f), 2.8f, Offset(21f, 28f))
            drawCircle(Color.Black.copy(alpha = 0.16f), 12.5f, Offset(40f, 34f))
            drawCircle(Color.White, 12.5f, Offset(39f, 33f))
            drawCircle(Color(0xFFB9C4D0), 12.5f, Offset(39f, 33f), style = Stroke(1.2f))
        }

        GameArt.TIC -> {
            val line = Color.White.copy(alpha = 0.92f)
            drawLine(line, Offset(24f, 12f), Offset(24f, 52f), 4f, StrokeCap.Round)
            drawLine(line, Offset(40f, 12f), Offset(40f, 52f), 4f, StrokeCap.Round)
            drawLine(line, Offset(12f, 24f), Offset(52f, 24f), 4f, StrokeCap.Round)
            drawLine(line, Offset(12f, 40f), Offset(52f, 40f), 4f, StrokeCap.Round)
            val xColor = Color(0xFFFFE66D)
            drawLine(xColor, Offset(13.5f, 13.5f), Offset(21.5f, 21.5f), 4f, StrokeCap.Round)
            drawLine(xColor, Offset(21.5f, 13.5f), Offset(13.5f, 21.5f), 4f, StrokeCap.Round)
            drawLine(xColor, Offset(42.5f, 42.5f), Offset(50.5f, 50.5f), 4f, StrokeCap.Round)
            drawLine(xColor, Offset(50.5f, 42.5f), Offset(42.5f, 50.5f), 4f, StrokeCap.Round)
            drawCircle(Color(0xFFFF7AB6), 6.2f, Offset(32f, 32f), style = Stroke(4f))
        }

        else -> Unit
    }
}

private fun DrawScope.drawSparkle(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius * 0.32f, center.y - radius * 0.32f)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + radius * 0.32f, center.y + radius * 0.32f)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius * 0.32f, center.y + radius * 0.32f)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - radius * 0.32f, center.y - radius * 0.32f)
        close()
    }
    drawPath(path, color)
}
