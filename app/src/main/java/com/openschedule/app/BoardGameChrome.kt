package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal val BoardUiBlue = Color(0xFF2F6FD6)
private val BoardUiInk = Color(0xFF1B2C4D)
private val BoardUiMuted = Color(0xFF5F7390)

/** 棋类统一沉浸式页面：主题渐变背景 + 软装饰光斑 + 顶部返回/标题/音效。 */
@Composable
internal fun BoardGameScaffold(
    title: String,
    onBack: () -> Unit,
    accent: Color = BoardUiBlue,
    background: Brush,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(background)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = accent.copy(alpha = 0.085f),
                radius = size.width * 0.62f,
                center = Offset(size.width * 1.02f, size.height * 0.06f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.36f),
                radius = size.width * 0.52f,
                center = Offset(size.width * -0.06f, size.height * 0.72f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.22f),
                radius = size.width * 0.32f,
                center = Offset(size.width * 0.92f, size.height * 0.54f),
            )
        }
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 130.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    onClick = onBack,
                    modifier = Modifier.size(42.dp),
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.84f),
                    border = BorderStroke(1.dp, Color.White),
                    shadowElevation = 3.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.ChevronLeft,
                            contentDescription = "返回",
                            tint = accent,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    color = BoardUiInk,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                GameSoundToggleButton()
            }
            content()
        }
    }
}

/** 棋类顶部浮动操作条：白色胶囊模式切换 + 旁边独立的“规则”按钮，不再套大卡片。 */
@Composable
internal fun BoardControlBar(
    aiMode: Boolean,
    online: Boolean,
    accent: Color = BoardUiBlue,
    onSelectAi: () -> Unit,
    onSelectLocal: () -> Unit,
    onSelectOnline: (() -> Unit)? = null,
    onRulesClick: () -> Unit,
    difficultySlot: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, Color.White),
                shadowElevation = 3.dp,
            ) {
                Row(
                    Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BoardModeTab("人机对战", aiMode && !online, accent, Modifier.weight(1f), onSelectAi)
                    BoardModeTab("双人同屏", !aiMode && !online, accent, Modifier.weight(1f), onSelectLocal)
                    if (onSelectOnline != null) {
                        BoardModeTab("联机对战", online, accent, Modifier.weight(1f), onSelectOnline)
                    }
                }
            }
            Surface(
                onClick = onRulesClick,
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, Color.White),
                shadowElevation = 3.dp,
            ) {
                Row(
                    Modifier.height(46.dp).padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
                    Text("规则", color = accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                }
            }
        }
        if (difficultySlot != null) {
            Box(Modifier.padding(horizontal = 2.dp)) { difficultySlot() }
        }
    }
}

@Composable
private fun RowScope.BoardModeTab(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (selected) accent else Color.Transparent,
        shadowElevation = if (selected) 2.dp else 0.dp,
    ) {
        Box(Modifier.padding(vertical = 9.dp, horizontal = 2.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color.White else Color(0xFF50627C),
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun BoardDifficultyRow(
    labels: List<String>,
    selectedIndex: Int,
    accent: Color = BoardUiBlue,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "难度",
            color = Color(0xFF526684),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, end = 2.dp),
        )
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Surface(
                onClick = { if (!selected) onSelect(index) },
                shape = RoundedCornerShape(50),
                color = if (selected) Color.White.copy(alpha = 0.92f) else Color.Transparent,
                border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.38f)) else null,
                shadowElevation = if (selected) 2.dp else 0.dp,
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = if (selected) accent else Color(0xFF4A5E79),
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

internal data class BoardPlayer(
    val title: String,
    val badge: String,
    val badgeColor: Color,
    val badgeTextColor: Color = Color.White,
    val active: Boolean = false,
    val badgeBorder: Color? = null,
)

/** 棋类 HUD：两张浮动选手卡 + 一条胶囊状态/数据条。 */
@Composable
internal fun BoardStatusPanel(
    players: List<BoardPlayer>,
    status: String,
    accent: Color = BoardUiBlue,
    stat: String? = null,
    statusColor: Color? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            players.forEach { player ->
                BoardPlayerChip(player, accent, Modifier.weight(1f))
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Color.White.copy(alpha = 0.82f),
            border = BorderStroke(1.dp, Color.White),
            shadowElevation = 2.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(statusColor ?: accent, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    status,
                    modifier = Modifier.weight(1f),
                    color = statusColor ?: Color(0xFF203653),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    lineHeight = 17.sp,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!stat.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.width(1.dp).height(14.dp).background(Color(0xFFD3DFEF)))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stat,
                        color = Color(0xFF667A95),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoardPlayerChip(player: BoardPlayer, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (player.active) Color.White.copy(alpha = 0.97f) else Color.White.copy(alpha = 0.60f),
        border = BorderStroke(
            if (player.active) 2.dp else 1.dp,
            if (player.active) accent else Color.White.copy(alpha = 0.85f),
        ),
        shadowElevation = if (player.active) 4.dp else 1.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.size(34.dp),
                shape = CircleShape,
                color = player.badgeColor,
                border = player.badgeBorder?.let { BorderStroke(1.2.dp, it) },
                shadowElevation = if (player.active) 2.dp else 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        player.badge,
                        color = player.badgeTextColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                    )
                }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    player.title,
                    modifier = Modifier.weight(1f),
                    color = if (player.active) accent else Color(0xFF2A3F5F),
                    fontSize = 14.sp,
                    fontWeight = if (player.active) FontWeight.ExtraBold else FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (player.active) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(7.dp).background(accent, CircleShape))
                }
            }
        }
    }
}

/** 棋盘主体：厚木/彩色立体外框 + 柔和渐变盘面 + 阴影，不再用白卡片垫底。 */
@Composable
internal fun BoardFrame(
    accent: Color = BoardUiBlue,
    rimTop: Color = Color(0xFFD29A52),
    rimBottom: Color = Color(0xFFAE7130),
    fieldTop: Color = Color(0xFFF5DDA8),
    fieldBottom: Color = Color(0xFFE2BA74),
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth()
            .shadow(10.dp, shape, clip = false)
            .background(Brush.verticalGradient(listOf(rimTop, rimBottom)), shape)
            .padding(7.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp))
                .background(Brush.verticalGradient(listOf(fieldTop, fieldBottom))),
        ) {
            content()
        }
    }
}

@Composable
internal fun BoardActionBar(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun BoardActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = BoardUiBlue,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
) {
    val bg = when {
        !enabled -> Color.White.copy(alpha = 0.42f)
        primary -> accent
        danger -> Color(0xFFFFF0EC)
        else -> Color.White.copy(alpha = 0.86f)
    }
    val fg = when {
        !enabled -> Color(0xFF9AAABD)
        primary -> Color.White
        danger -> Color(0xFFC93B2E)
        else -> Color(0xFF2D466B)
    }
    val borderColor = when {
        primary -> accent
        danger -> Color(0xFFFFCEC4)
        else -> Color.White
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = bg,
        contentColor = fg,
        border = BorderStroke(if (primary) 1.dp else 1.2.dp, if (enabled) borderColor else Color.White.copy(alpha = 0.5f)),
        shadowElevation = if (!enabled) 0.dp else if (primary) 4.dp else 2.dp,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 规则弹窗：默认全藏起来，点“规则”才出现。 */
@Composable
internal fun BoardRulesDialog(
    gameTitle: String,
    rules: List<String>,
    accent: Color = BoardUiBlue,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color.White,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.16f)),
            shadowElevation = 14.dp,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = accent.copy(alpha = 0.12f), modifier = Modifier.size(38.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Text("$gameTitle 规则", modifier = Modifier.weight(1f), color = BoardUiInk, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭规则", tint = BoardUiMuted, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Column(
                    Modifier.padding(end = 6.dp).heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rules.forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.padding(top = 7.dp).size(5.dp).background(accent, CircleShape))
                            Text(line, color = Color(0xFF445A78), fontSize = 13.sp, lineHeight = 21.sp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = accent,
                    shadowElevation = 3.dp,
                ) {
                    Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Text("知道了", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}

/** 终局弹窗：强制二选一，“再来一盘”或“退出游戏”。 */
@Composable
internal fun BoardResultDialog(
    title: String,
    subtitle: String,
    accent: Color = BoardUiBlue,
    onReplay: () -> Unit,
    onExit: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            shape = RoundedCornerShape(30.dp),
            color = Color.White,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.18f)),
            shadowElevation = 16.dp,
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(68.dp).background(
                        Brush.linearGradient(listOf(accent.copy(alpha = 0.24f), accent.copy(alpha = 0.07f))),
                        CircleShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(48.dp).background(Color.White.copy(alpha = 0.74f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = accent, modifier = Modifier.size(29.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(title, color = BoardUiInk, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(subtitle, color = BoardUiMuted, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = onReplay,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(17.dp),
                        color = accent,
                        border = BorderStroke(1.dp, accent),
                        shadowElevation = 4.dp,
                    ) {
                        Box(Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text("再来一盘", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                    Surface(
                        onClick = onExit,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(17.dp),
                        color = accent.copy(alpha = 0.08f),
                        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.30f)),
                    ) {
                        Box(Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text("退出游戏", color = accent, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
