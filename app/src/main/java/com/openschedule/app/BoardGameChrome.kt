package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.core.ui.LocalIsDarkTheme

internal val BoardUiBlue = Color(0xFF2F6FD6)
private val BoardUiInk = Color(0xFF1E3A60)
private val BoardUiMuted = Color(0xFF6B7F99)
private val BoardUiTrackLight = Color(0xFFF0F5FD)
private val BoardUiTrackDark = Color(0xFF0F1B2E)

/** 棋类顶部操作条：模式切换 + 规则入口（规则藏进弹窗），难度放下面一行。 */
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
    val dark = LocalIsDarkTheme.current
    val surfaceColor = if (dark) Color(0xFF17243B) else Color.White
    val outline = if (dark) Color(0xFF284168) else Color(0xFFDCE8FA)
    val track = if (dark) BoardUiTrackDark else BoardUiTrackLight
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, outline),
        shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).background(track, RoundedCornerShape(15.dp)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BoardModeTab("人机对战", aiMode && !online, accent, Modifier.weight(1f), onSelectAi)
                    BoardModeTab("双人同屏", !aiMode && !online, accent, Modifier.weight(1f), onSelectLocal)
                    if (onSelectOnline != null) {
                        BoardModeTab("联机对战", online, accent, Modifier.weight(1f), onSelectOnline)
                    }
                }
                Surface(
                    onClick = onRulesClick,
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
                ) {
                    Row(
                        Modifier.height(42.dp).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Text("规则", color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            if (difficultySlot != null) {
                Box(Modifier.padding(horizontal = 3.dp)) { difficultySlot() }
            }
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
    val dark = LocalIsDarkTheme.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent else Color.Transparent,
        shadowElevation = 0.dp,
    ) {
        Box(Modifier.padding(vertical = 9.dp, horizontal = 2.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color.White else if (dark) Color(0xFFB9D1F5) else Color(0xFF4A607C),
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
    val dark = LocalIsDarkTheme.current
    val muted = if (dark) Color(0xFFB9D1F5) else BoardUiMuted
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "难度",
            color = muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 3.dp, end = 1.dp),
        )
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Surface(
                onClick = { if (!selected) onSelect(index) },
                shape = RoundedCornerShape(50),
                color = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent,
                border = BorderStroke(
                    1.dp,
                    if (selected) accent.copy(alpha = 0.48f) else if (dark) Color(0xFF2B4269) else Color(0xFFDCE8FA),
                ),
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = if (selected) accent else muted,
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

/** 棋类统一状态条：双方选手 + 当前状态 + 一个简洁数据。 */
@Composable
internal fun BoardStatusPanel(
    players: List<BoardPlayer>,
    status: String,
    accent: Color = BoardUiBlue,
    stat: String? = null,
    statusColor: Color? = null,
) {
    val dark = LocalIsDarkTheme.current
    val surfaceColor = if (dark) Color(0xFF17243B) else Color.White
    val outline = if (dark) Color(0xFF284168) else Color(0xFFDCE8FA)
    val textColor = if (dark) Color(0xFFE6EFFF) else BoardUiInk
    val muted = if (dark) Color(0xFF93AACB) else BoardUiMuted
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, outline),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                players.forEach { player ->
                    BoardPlayerChip(player, accent, Modifier.weight(1f), dark)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(statusColor ?: accent, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    status,
                    modifier = Modifier.weight(1f),
                    color = statusColor ?: textColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!stat.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (dark) BoardUiTrackDark else BoardUiTrackLight,
                    ) {
                        Text(
                            stat,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardPlayerChip(player: BoardPlayer, accent: Color, modifier: Modifier = Modifier, dark: Boolean) {
    val track = if (dark) BoardUiTrackDark else BoardUiTrackLight
    val outline = if (dark) Color(0xFF2B4269) else Color(0xFFDCE8FA)
    val textColor = if (dark) Color(0xFFE6EFFF) else BoardUiInk
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (player.active) accent.copy(alpha = if (dark) 0.20f else 0.11f) else track,
        border = BorderStroke(
            if (player.active) 1.5.dp else 1.dp,
            if (player.active) accent.copy(alpha = 0.55f) else outline,
        ),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Surface(
                modifier = Modifier.size(26.dp),
                shape = CircleShape,
                color = player.badgeColor,
                border = player.badgeBorder?.let { BorderStroke(1.2.dp, it) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        player.badge,
                        color = player.badgeTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                    )
                }
            }
            Text(
                player.title,
                color = if (player.active) accent else textColor,
                fontSize = 13.sp,
                fontWeight = if (player.active) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 棋盘统一外框：白色圆角底板 + 轻边框 + 8dp 留白。 */
@Composable
internal fun BoardFrame(
    accent: Color = BoardUiBlue,
    content: @Composable () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (dark) Color(0xFF17243B) else Color.White,
        border = BorderStroke(1.dp, if (dark) Color(0xFF284168) else accent.copy(alpha = 0.18f)),
        shadowElevation = 4.dp,
    ) {
        Box(Modifier.padding(8.dp)) { content() }
    }
}

@Composable
internal fun BoardActionBar(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
    val dark = LocalIsDarkTheme.current
    val bg = when {
        !enabled -> if (dark) Color(0xFF1A2940) else Color(0xFFF2F5FA)
        primary -> accent
        danger -> if (dark) Color(0xFF3A2228) else Color(0xFFFFF1EE)
        else -> if (dark) Color(0xFF1B2A42) else Color(0xFFF2F6FD)
    }
    val fg = when {
        !enabled -> if (dark) Color(0xFF586B86) else Color(0xFFA3B0C2)
        primary -> Color.White
        danger -> Color(0xFFC0392B)
        else -> if (dark) Color(0xFFBBD8FF) else Color(0xFF33557F)
    }
    val border = BorderStroke(
        1.dp,
        when {
            primary -> accent
            danger -> fg.copy(alpha = 0.25f)
            else -> if (dark) Color(0xFF2B4269) else Color(0xFFDCE8FA)
        },
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        color = bg,
        contentColor = fg,
        border = border,
        shadowElevation = if (primary && enabled) 2.dp else 0.dp,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 11.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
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
    val dark = LocalIsDarkTheme.current
    val surfaceColor = if (dark) Color(0xFF17243B) else Color.White
    val textColor = if (dark) Color(0xFFE6EFFF) else BoardUiInk
    val bodyColor = if (dark) Color(0xFFBBD0EE) else Color(0xFF4A607C)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            shape = RoundedCornerShape(26.dp),
            color = surfaceColor,
            border = BorderStroke(1.dp, if (dark) Color(0xFF2B4269) else accent.copy(alpha = 0.18f)),
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = accent.copy(alpha = 0.12f), modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Text("$gameTitle 规则", modifier = Modifier.weight(1f), color = textColor, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭规则", tint = if (dark) Color(0xFF93AACB) else BoardUiMuted, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(2.dp))
                Column(
                    Modifier.padding(end = 6.dp).heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rules.forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.padding(top = 7.dp).size(5.dp).background(accent, CircleShape))
                            Text(line, color = bodyColor, fontSize = 13.sp, lineHeight = 20.sp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                    shape = RoundedCornerShape(15.dp),
                    color = accent,
                ) {
                    Box(Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                        Text("知道了", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
    val dark = LocalIsDarkTheme.current
    val surfaceColor = if (dark) Color(0xFF17243B) else Color.White
    val textColor = if (dark) Color(0xFFE6EFFF) else BoardUiInk
    val muted = if (dark) Color(0xFF93AACB) else BoardUiMuted
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            shape = RoundedCornerShape(28.dp),
            color = surfaceColor,
            border = BorderStroke(1.dp, if (dark) Color(0xFF2B4269) else accent.copy(alpha = 0.20f)),
            shadowElevation = 14.dp,
        ) {
            Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(shape = CircleShape, color = accent.copy(alpha = 0.12f), modifier = Modifier.size(54.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(title, color = textColor, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(subtitle, color = muted, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = onReplay,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = accent,
                        border = BorderStroke(1.dp, accent),
                        shadowElevation = 2.dp,
                    ) {
                        Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("再来一盘", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                    Surface(
                        onClick = onExit,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = accent.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
                    ) {
                        Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("退出游戏", color = accent, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
