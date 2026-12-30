package com.openschedule.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.data.Announcement
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import com.openschedule.core.ui.CardZoomOrigins
import com.openschedule.core.ui.LiquidGlassIconButton
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.ZoomFace
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/**
 * 「学堂」首页，版式与配色对齐岱宗盒子卡片组首页（HomeTileBoard / HomeCardTint）：
 * 大问候语 + 右上角搜索/铃铛 + 深紫液态头卡 + 4 列便当格彩色卡片（同色淡渐变 + 右下角水印图标 + 彩色小标签）。
 * 色号逐项取自岱宗盒子 HomeCardTint.kt 的 VIVID_PALETTE。
 */

private const val INK = 0xFF17181B
private const val MUTED = 0xFF5E6470

/** 岱宗盒子卡片分组网格：正方格，4 列。 */
private data class Span(val cols: Int = 1, val rows: Int = 1)

private data class TileEntry(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val labelColor: Color? = null,
    val label: String = "",
    val subtitle: String = "",
    val span: Span = Span(),
    val badge: Boolean = false,
    val action: () -> Unit,
)

private sealed interface BentoItem {
    val span: Span
}

private data class TileItem(val entry: TileEntry) : BentoItem {
    override val span: Span get() = entry.span
}

private class NoticeItem(
    val featured: Announcement?,
    val latest: List<Announcement>,
    val total: Int,
    val onClick: () -> Unit,
) : BentoItem {
    override val span: Span = Span(2, 2)
}

private val TileGap = 8.dp

private fun greetingFor(hour: Int): String = when {
    hour < 5 -> "夜深了"
    hour < 9 -> "早安"
    hour < 12 -> "上午好"
    hour < 14 -> "中午好"
    hour < 18 -> "下午好"
    else -> "晚上好"
}

private fun tileTint(color: Color, dark: Boolean): Color =
    if (dark) lerp(color, Color.White, 0.22f) else color

private fun tileLabelColor(color: Color, label: Color?, dark: Boolean): Color {
    val base = label ?: color
    return if (dark) lerp(base, Color.White, 0.35f) else base
}

/** 水印图标边长：短边的一半，1×1 / 2×1 约 37dp，2×2 封顶 64dp（同 HomeCardTint.kt）。 */
private fun watermarkSizeDp(widthDp: Float, heightDp: Float): Float {
    val minSide = minOf(widthDp, heightDp)
    if (minSide <= 0f) return 36f
    return (minSide * 0.5f).coerceIn(30f, 64f)
}

@Composable
private fun GlassRoundButton(icon: ImageVector, label: String, badge: Boolean = false, onClick: () -> Unit) {
    var bounds by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
        LiquidGlassIconButton(
            icon = icon,
            contentDescription = label,
            onClick = {
                // 顶栏圆钮走岱宗 ButtonZoom 容器变形，不是卡片矩形缩放。
                bounds?.let { CardZoomOrigins.arm(it, it.minDimension / 2f, 0f, round = true) }
                onClick()
            },
            size = 48.dp,
            iconSize = 21.dp,
            badge = badge,
        )
    }
}

/** 卡片材质：白纸底 + 岱宗盒子同款 7%→16% 同色渐变 + 右下角 34% 同色水印图标 + 7% 墨色发丝边。 */
@Composable
private fun BentoCard(
    color: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    zoomKey: Any? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color(0xFFF3F5F8) else Color(INK)
    val tint = tileTint(color, dark)
    val base = if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.82f)
    val hairline = ink.copy(alpha = if (dark) 0.10f else 0.07f)
    val shape = RoundedCornerShape(20.dp)
    val painter = rememberVectorPainter(icon)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val localDensity = LocalDensity.current
    val cornerPx = with(localDensity) { 20.dp.toPx() }
    // 在 graphicsLayer 里读动画值，按压回弹只重绘图层，不逐帧重组整张卡
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 380f),
        label = "bentoPress",
    )
    var m = modifier
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .graphicsLayer {
            scaleX = pressScale.value
            scaleY = pressScale.value
            alpha = if (zoomKey != null && CardZoomOrigins.hiddenKey == zoomKey) 0f else 1f
        }
        .clip(shape)
        .background(base)
        .drawBehind {
            val top = tint.copy(alpha = if (dark) 0.08f else 0.07f)
            val bottom = tint.copy(alpha = if (dark) 0.18f else 0.16f)
            drawRect(
                brush = Brush.linearGradient(
                    0f to top,
                    1f to bottom,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
            )
            val wm = watermarkSizeDp(size.width / density, size.height / density).dp.toPx()
            translate(left = size.width - wm * 0.86f, top = size.height - wm * 0.86f) {
                with(painter) {
                    draw(
                        size = Size(wm, wm),
                        alpha = if (dark) 0.40f else 0.34f,
                        colorFilter = ColorFilter.tint(tint),
                    )
                }
            }
        }
        .border(1.dp, hairline, shape)
    if (onClick != null) {
        m = m.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClickLabel = onClickLabel,
            onClick = {
                bounds?.let { bounds ->
                    val contentWidth = with(localDensity) { bounds.width.toDp() }
                    val contentHeight = with(localDensity) { bounds.height.toDp() }
                    CardZoomOrigins.arm(
                        bounds = bounds,
                        cornerPx = cornerPx,
                        insetFraction = 0.02f,
                        face = ZoomFace { m ->
                            BentoFaceBox(color, icon, contentWidth, contentHeight, m, content)
                        },
                        key = zoomKey,
                    )
                }
                onClick()
            },
        )
    }
    Box(modifier = m, content = content)
}

/** 转场里的自绘卡面：材质铺满窗口，内容保持原卡尺寸排在左上，和岱宗 HomeTileFaceBox(contentSize) 同一做法。 */
@Composable
private fun BentoFaceBox(
    color: Color,
    icon: ImageVector,
    contentWidth: Dp,
    contentHeight: Dp,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color(0xFFF3F5F8) else Color(INK)
    val tint = tileTint(color, dark)
    val base = if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.82f)
    val hairline = ink.copy(alpha = if (dark) 0.10f else 0.07f)
    val shape = RoundedCornerShape(20.dp)
    val painter = rememberVectorPainter(icon)
    Box(
        modifier
            .fillMaxSize()
            .background(base)
            .drawBehind {
                val top = tint.copy(alpha = if (dark) 0.08f else 0.07f)
                val bottom = tint.copy(alpha = if (dark) 0.18f else 0.16f)
                drawRect(
                    brush = Brush.linearGradient(
                        0f to top,
                        1f to bottom,
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                val wm = watermarkSizeDp(size.width / density, size.height / density).dp.toPx()
                translate(left = size.width - wm * 0.86f, top = size.height - wm * 0.86f) {
                    with(painter) {
                        draw(
                            size = Size(wm, wm),
                            alpha = if (dark) 0.40f else 0.34f,
                            colorFilter = ColorFilter.tint(tint),
                        )
                    }
                }
            }
            .border(1.dp, hairline, shape),
    ) {
        Box(
            Modifier
                .width(contentWidth.coerceAtLeast(1.dp))
                .height(contentHeight.coerceAtLeast(1.dp)),
            content = content,
        )
    }
}

@Composable
private fun BentoTile(entry: TileEntry) {
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color(0xFFF3F5F8) else Color(INK)
    val muted = if (dark) Color(0xFFA4ABB7) else Color(MUTED)
    val labelColor = tileLabelColor(entry.color, entry.labelColor, dark)
    BentoCard(
        color = entry.color,
        icon = entry.icon,
        onClick = entry.action,
        onClickLabel = entry.title,
        modifier = Modifier.fillMaxSize(),
        zoomKey = "bento:${entry.title}",
    ) {
        when {
            entry.span.cols >= 2 && entry.span.rows >= 2 -> LargeTileFace(entry, ink, muted, labelColor)
            entry.span.cols >= 2 -> WideTileFace(entry, ink, muted, labelColor)
            else -> IconTileFace(entry, ink)
        }
    }
}

@Composable
private fun BoxScope.IconTileFace(entry: TileEntry, ink: Color) {
    Box(Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 9.dp)) {
        Text(
            entry.title,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = if (entry.badge) 8.dp else 0.dp),
        )
        if (entry.badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE25A45)),
            )
        }
    }
}

@Composable
private fun BoxScope.WideTileFace(entry: TileEntry, ink: Color, muted: Color, labelColor: Color) {
    Column(
        Modifier
            .align(Alignment.CenterStart)
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (entry.label.isNotBlank()) {
            Text(
                entry.label,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
        }
        Text(
            entry.title,
            fontSize = 13.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (entry.subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                entry.subtitle,
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (entry.badge) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 12.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(Color(0xFFE25A45)),
        )
    }
}

@Composable
private fun BoxScope.LargeTileFace(entry: TileEntry, ink: Color, muted: Color, labelColor: Color) {
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 13.dp)) {
        Box(
            Modifier
                .width(14.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(labelColor),
        )
        Spacer(Modifier.height(7.dp))
        Text(
            entry.title,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 22.dp),
        )
        if (entry.subtitle.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                entry.subtitle,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 14.dp),
            )
        }
    }
    if (entry.badge) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 14.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(Color(0xFFE25A45)),
        )
    }
}

/** 通知公告大卡：2×2，红粉渐变 + 红色强调条 + 头条 / 最新两条，和岱宗盒子「通知公告」卡同一结构。 */
@Composable
private fun NoticeTile(item: NoticeItem) {
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color(0xFFF3F5F8) else Color(INK)
    val muted = if (dark) Color(0xFFA4ABB7) else Color(MUTED)
    val red = tileLabelColor(Color(0xFFEF4444), Color(0xFFDC2626), dark)
    BentoCard(
        color = Color(0xFFEF4444),
        icon = Icons.Rounded.Notifications,
        onClick = item.onClick,
        onClickLabel = "查看通知公告",
        modifier = Modifier.fillMaxSize(),
        zoomKey = "notice_tile",
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(15.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(red),
                )
                Spacer(Modifier.width(7.dp))
                Text("通知公告", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = ink)
                Spacer(Modifier.weight(1f))
                if (item.total > 0) {
                    Text("${item.total} 条", fontSize = 10.5.sp, color = muted)
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                item.featured?.title ?: "暂无公告",
                fontSize = 13.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.1).sp,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.latest.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                item.latest.take(3).forEach { ann ->
                    Text(
                        "· ${ann.title}",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (item.featured != null && item.featured.date.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.featured.date, fontSize = 11.sp, color = muted)
            } else if (item.featured == null) {
                Spacer(Modifier.height(4.dp))
                Text("点开消息中心查看", fontSize = 11.sp, color = muted)
            }
        }
    }
}

/** 4 列正方格便当布局：按顺序把每张卡放到第一个能放下的位置（支持 1×1 / 2×1 / 2×2）。 */
@Composable
private fun BentoGrid(items: List<BentoItem>, modifier: Modifier = Modifier) {
    val spans = items.map { it.span }
    Layout(
        content = {
            items.forEach { item ->
                when (item) {
                    is TileItem -> BentoTile(item.entry)
                    is NoticeItem -> NoticeTile(item)
                }
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = TileGap.roundToPx()
        val colW = ((width - gap * 3) / 4).coerceAtLeast(1)
        val rows = mutableListOf<BooleanArray>()
        fun ensure(row: Int) {
            while (rows.size <= row) rows.add(BooleanArray(4))
        }
        fun fits(row: Int, col: Int, w: Int, h: Int): Boolean {
            if (col + w > 4) return false
            for (rr in row until row + h) {
                for (cc in col until col + w) {
                    if (rows[rr][cc]) return false
                }
            }
            return true
        }
        fun occupy(row: Int, col: Int, w: Int, h: Int) {
            for (rr in row until row + h) {
                ensure(rr)
                for (cc in col until col + w) rows[rr][cc] = true
            }
        }
        val placements = arrayOfNulls<IntArray>(measurables.size)
        var maxRow = 0
        measurables.forEachIndexed { index, _ ->
            val span = spans.getOrElse(index) { Span() }
            val w = span.cols.coerceIn(1, 4)
            val h = span.rows.coerceIn(1, 4)
            var placed = false
            var row = 0
            while (!placed) {
                ensure(row + h - 1)
                var col = 0
                while (col + w <= 4) {
                    if (fits(row, col, w, h)) {
                        occupy(row, col, w, h)
                        placements[index] = intArrayOf(col, row, w, h)
                        maxRow = maxOf(maxRow, row + h)
                        placed = true
                        break
                    }
                    col++
                }
                if (!placed) row++
            }
        }
        val tileW: (Int) -> Int = { w -> w * colW + (w - 1) * gap }
        val tileH: (Int) -> Int = { h -> h * colW + (h - 1) * gap }
        val totalH = if (maxRow == 0) 0 else maxRow * colW + (maxRow - 1) * gap
        val placeables = measurables.mapIndexed { index, measurable ->
            val p = placements[index]!!
            measurable.measure(Constraints.fixed(tileW(p[2]), tileH(p[3])))
        }
        layout(width, totalH) {
            placeables.forEachIndexed { index, placeable ->
                val p = placements[index]!!
                placeable.place(p[0] * (colW + gap), p[1] * (colW + gap))
            }
        }
    }
}

@Composable
private fun BentoSection(title: String, items: List<BentoItem>) {
    Spacer(Modifier.height(18.dp))
    Text(
        title,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(10.dp))
    BentoGrid(items)
}

@Composable
private fun ScheduleHero(
    noticeTitle: String,
    scheduleLine: String,
    tip: String,
    onOpenNotice: () -> Unit,
    onOpenTimetable: () -> Unit,
    onNextTip: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val noticeSource = remember { MutableInteractionSource() }
    val scheduleSource = remember { MutableInteractionSource() }
    val tipSource = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(154.dp)
            .shadow(
                elevation = 5.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.08f),
                spotColor = Color.Black.copy(alpha = 0.12f),
            )
            .clip(shape)
            .drawBehind {
                // 入夜紫（岱宗盒子 LiquidPalettes.Orchid 压暗后的深紫墨韵）
                drawRect(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF211237), Color(0xFF3B1D5C), Color(0xFF1A0D2E)),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height),
                    ),
                )
                fun inkBlob(color: Color, cx: Float, cy: Float, r: Float, alpha: Float) {
                    val center = Offset(size.width * cx, size.height * cy)
                    val radius = size.width * r
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                color.copy(alpha = alpha),
                                color.copy(alpha = alpha * 0.45f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = radius,
                        ),
                        center = center,
                        radius = radius,
                    )
                }
                inkBlob(Color(0xFFB99BDF), 0.78f, 0.18f, 0.62f, 0.42f)
                inkBlob(Color(0xFF6F4A9C), 0.28f, 0.34f, 0.56f, 0.34f)
                inkBlob(Color(0xFFD7C1EC), 0.56f, 0.52f, 0.36f, 0.20f)
                inkBlob(Color(0xFF7D5BA6), 0.12f, 0.94f, 0.56f, 0.30f)
                inkBlob(Color(0xFF0D0619), 0.96f, 0.96f, 0.66f, 0.60f)
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xFF0C0618).copy(alpha = 0.46f)),
                        startY = size.height * 0.42f,
                        endY = size.height,
                    ),
                )
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = noticeSource,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "查看重要通知",
                        onClick = onOpenNotice,
                    )
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFF5A5F)))
                Spacer(Modifier.width(7.dp))
                Text("重要", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.92f))
                Spacer(Modifier.width(8.dp))
                Text(
                    noticeTitle,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(7.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = scheduleSource,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "打开课表",
                        onClick = onOpenTimetable,
                    ),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("我的日程", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.78f))
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CalendarMonth, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        scheduleLine,
                        fontSize = 19.5.sp,
                        lineHeight = 25.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "小贴士 · $tip",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = Color.White.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = tipSource,
                        indication = null,
                        onClickLabel = "下一条小贴士",
                        onClick = onNextTip,
                    )
                    .padding(vertical = 3.dp),
            )
        }
    }
}

@Composable
internal fun SchoolHome(
    announcements: List<Announcement>,
    readIds: Set<String>,
    timetable: Timetable,
    unreadScores: Boolean,
    tasks: List<String>,
    onSearch: () -> Unit,
    onMessages: () -> Unit,
    onOpenTodo: () -> Unit,
    onOpenTimetable: () -> Unit,
    launch: (String) -> Unit,
    show: (Announcement) -> Unit,
    onAsk: (String) -> Unit,
) {
    val now by produceState(initialValue = LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L)
        }
    }
    val today = now.toLocalDate()
    val anchor = remember(timetable.semesterStart) { WeekMath.parseDate(timetable.semesterStart) }
    val week = remember(timetable.semesterStart, timetable.totalWeeks, today) {
        WeekMath.currentWeek(today, anchor, timetable.totalWeeks.coerceAtLeast(1))
    }
    val todayLessons = remember(timetable.courses, timetable.semesterStart, week, today) {
        timetable.courses.sumOf { c ->
            c.effectiveSlots
                .filter { it.day == today.dayOfWeek.value && it.occursIn(week, c.weeks) }
                .sumOf { it.periodSpan }
        }
    }
    val scheduleLine = when {
        timetable.courses.isEmpty() -> "手动添加课程后查看今日安排"
        anchor == null -> "设置开学日期后查看第几周和今日安排"
        todayLessons == 0 -> "今天没课 · 第${week}周"
        else -> "今天 ${todayLessons} 节课 · 第${week}周"
    }
    val tips = remember { listOf("按住小U说话", "课表点课程看课件和录音", "课表左右滑切换周次", "点日历可查任意一天的课") }
    var tipIndex by rememberSaveable { mutableIntStateOf(0) }
    val unread = announcements.any { it.id !in readIds } || tasks.isNotEmpty()
    val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
    val latest = announcements.filter { it.id != featured?.id }.take(3)

    Column(Modifier.fillMaxWidth()) {
        // 问候语 + 右上角搜索 / 通知
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(top = 44.dp)) {
                Text(
                    greetingFor(now.hour),
                    fontSize = 30.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "${today.monthValue}月${today.dayOfMonth}日 ${WeekMath.dayLabel(today.dayOfWeek.value)}",
                    fontSize = 13.5.sp,
                    letterSpacing = 0.1.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassRoundButton(Icons.Rounded.Search, "搜索学堂", onClick = onSearch)
                GlassRoundButton(Icons.Rounded.Notifications, "通知中心", badge = unread, onClick = onMessages)
            }
        }
        Spacer(Modifier.height(16.dp))

        ScheduleHero(
            noticeTitle = featured?.title ?: "暂无新公告",
            scheduleLine = scheduleLine,
            tip = tips[tipIndex % tips.size],
            onOpenNotice = { if (featured != null) show(featured) else onMessages() },
            onOpenTimetable = onOpenTimetable,
            onNextTip = { tipIndex += 1 },
        )
        Spacer(Modifier.height(14.dp))

        // 常用功能：校园卡 / 空闲教室各 1×1 + 通知公告 2×1，铺满一行
        BentoSection(
            title = "常用功能",
            items = listOf(
                TileItem(
                    TileEntry(
                        title = "校园卡",
                        icon = Icons.Rounded.CreditCard,
                        color = Color(0xFF16A34A),
                        labelColor = Color(0xFF15803D),
                        action = { launch("card") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "空闲教室",
                        icon = Icons.Rounded.MeetingRoom,
                        color = Color(0xFF0891B2),
                        labelColor = Color(0xFF0E7490),
                        action = { launch("hzau.freeroom") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "通知公告",
                        icon = Icons.Rounded.Notifications,
                        color = Color(0xFFEF4444),
                        labelColor = Color(0xFFDC2626),
                        subtitle = "查看最新通知",
                        span = Span(2, 1),
                        badge = unread,
                        action = onMessages,
                    ),
                ),
            ),
        )

        // 教务与课程：4 列便当格。课表已在底栏并有「我的日程」入口，不再放「课表与考试」卡避免误跳 tab。
        BentoSection(
            title = "教务与课程",
            items = listOf(
                TileItem(
                    TileEntry(
                        title = "作业与资料",
                        icon = Icons.Rounded.Cloud,
                        color = Color(0xFF5B5FEF),
                        labelColor = Color(0xFF4346C4),
                        label = "长江雨课堂",
                        span = Span(2, 1),
                        action = { launch("rain") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "蹭课查询",
                        icon = Icons.AutoMirrored.Rounded.ManageSearch,
                        color = Color(0xFF06B6D4),
                        labelColor = Color(0xFF0E7490),
                        action = { launch("courseQuery") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "考场时间",
                        icon = Icons.AutoMirrored.Rounded.Assignment,
                        color = Color(0xFF10B981),
                        labelColor = Color(0xFF047857),
                        label = "考试安排",
                        span = Span(2, 1),
                        action = { launch("hzau.exams") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "成绩",
                        icon = Icons.Rounded.BarChart,
                        color = Color(0xFFF59E0B),
                        labelColor = Color(0xFFB45309),
                        badge = unreadScores,
                        action = { launch("scores") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "评教",
                        icon = Icons.Rounded.RateReview,
                        color = Color(0xFF9333EA),
                        labelColor = Color(0xFF7E22CE),
                        action = { launch("evaluate") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "学期进度",
                        icon = Icons.Rounded.DateRange,
                        color = Color(0xFF0EA5E9),
                        labelColor = Color(0xFF0369A1),
                        subtitle = if (anchor == null) "设置开学日期 · 校历" else "第${week}周 · 校历",
                        span = Span(2, 2),
                        action = { launch("hzau.calendar") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "选课",
                        icon = Icons.Rounded.Class,
                        color = Color(0xFF4F46E5),
                        labelColor = Color(0xFF4338CA),
                        action = { launch("enroll") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "办事",
                        icon = Icons.Rounded.Explore,
                        color = Color(0xFF64748B),
                        labelColor = Color(0xFF475569),
                        action = { launch("guide") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "门户",
                        icon = Icons.Rounded.Language,
                        color = Color(0xFF2563EB),
                        labelColor = Color(0xFF1D4ED8),
                        action = { launch("portal") },
                    ),
                ),
            ),
        )

        // 资料与自习：空闲教室 2×1 + 教材 / 学辅资料 1×1，下方图书馆 2×2
        BentoSection(
            title = "资料与自习",
            items = listOf(
                TileItem(
                    TileEntry(
                        title = "查找自习空教室",
                        icon = Icons.Rounded.MeetingRoom,
                        color = Color(0xFF0891B2),
                        labelColor = Color(0xFF0E7490),
                        label = "空闲教室",
                        span = Span(2, 1),
                        action = { launch("hzau.freeroom") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "教材",
                        icon = Icons.AutoMirrored.Rounded.MenuBook,
                        color = Color(0xFFF97316),
                        labelColor = Color(0xFFC2410C),
                        action = { launch("materials") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "学辅资料",
                        icon = Icons.Rounded.Folder,
                        color = Color(0xFFE11D48),
                        labelColor = Color(0xFFBE123C),
                        action = { launch("materials") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "图书馆",
                        icon = Icons.Rounded.LocalLibrary,
                        color = Color(0xFF059669),
                        labelColor = Color(0xFF047857),
                        label = "馆藏与空间",
                        subtitle = "馆藏检索 · 座位预约 · 研讨间",
                        span = Span(4, 2),
                        action = { launch("hzau.library") },
                    ),
                ),
            ),
        )

        // 校园生活：通知公告 2×2 + 校园卡 2×2；校园黄页 / 校车 2×1；场馆 / 体育 / 请假报修
        BentoSection(
            title = "校园生活",
            items = listOf(
                NoticeItem(
                    featured = featured,
                    latest = latest,
                    total = announcements.size,
                    onClick = { if (featured != null) show(featured) else onMessages() },
                ),
                TileItem(
                    TileEntry(
                        title = "校园卡",
                        icon = Icons.Rounded.CreditCard,
                        color = Color(0xFF16A34A),
                        labelColor = Color(0xFF15803D),
                        subtitle = "余额 · 充值 · 挂失",
                        span = Span(2, 2),
                        action = { launch("card") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "常用电话",
                        icon = Icons.Rounded.Call,
                        color = Color(0xFFD97706),
                        labelColor = Color(0xFFB45309),
                        label = "校园黄页",
                        subtitle = "保卫处 · 校医院 · 后勤",
                        span = Span(2, 1),
                        action = { launch("phone") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "班次 · 站点 · 余量",
                        icon = Icons.Rounded.DirectionsBus,
                        color = Color(0xFF2563EB),
                        labelColor = Color(0xFF1D4ED8),
                        label = "校车查询",
                        span = Span(2, 1),
                        action = { launch("hzau.mobility") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "场馆预约",
                        icon = Icons.Rounded.Stadium,
                        color = Color(0xFF4F46E5),
                        labelColor = Color(0xFF4338CA),
                        action = { launch("hzau.venues") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "校园体育",
                        icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                        color = Color(0xFF65A30D),
                        labelColor = Color(0xFF4D7C0F),
                        action = { launch("hzau.health") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "后勤 · 社团",
                        icon = Icons.Rounded.Handyman,
                        color = Color(0xFF0D9488),
                        labelColor = Color(0xFF0F766E),
                        label = "请假报修",
                        span = Span(2, 1),
                        action = { launch("hzau.affairs") },
                    ),
                ),
            ),
        )

        // 工具与助手：水电 / 插件 / 待办 2×1；安排今天 2×1
        BentoSection(
            title = "工具与助手",
            items = listOf(
                TileItem(
                    TileEntry(
                        title = "水电缴费",
                        icon = Icons.Rounded.Bolt,
                        color = Color(0xFF0D9488),
                        labelColor = Color(0xFF0F766E),
                        action = { launch("hzau.utilities") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "插件管理",
                        icon = Icons.Rounded.Extension,
                        color = Color(0xFF5D4EA8),
                        labelColor = Color(0xFF4C3F8E),
                        action = { launch("plugins") },
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = if (tasks.isEmpty()) "还没有待办" else "${tasks.size} 条待办",
                        icon = Icons.Rounded.TaskAlt,
                        color = Color(0xFFCA8A04),
                        labelColor = Color(0xFFA16207),
                        label = "待办与提醒",
                        span = Span(2, 1),
                        badge = tasks.isNotEmpty(),
                        action = onOpenTodo,
                    ),
                ),
                TileItem(
                    TileEntry(
                        title = "今天想怎么过",
                        icon = Icons.Rounded.SmartToy,
                        color = Color(0xFF7C3AED),
                        labelColor = Color(0xFF6D28D9),
                        label = "安排今天",
                        subtitle = "跟小U说说安排",
                        span = Span(4, 1),
                        action = { onAsk("") },
                    ),
                ),
            ),
        )

        // 课余：小游戏 2×1（橙珊瑚色，同岱宗盒子）
        BentoSection(
            title = "课余",
            items = listOf(
                TileItem(
                    TileEntry(
                        title = "跳一跳 · 2048 · 棋类",
                        icon = Icons.Rounded.SportsEsports,
                        color = Color(0xFFFF5722),
                        labelColor = Color(0xFFD84315),
                        label = "小游戏",
                        subtitle = "扫雷 · 记忆翻牌 · 反应挑战",
                        span = Span(4, 1),
                        action = { launch("games") },
                    ),
                ),
            ),
        )
        Spacer(Modifier.height(8.dp))
    }
}
