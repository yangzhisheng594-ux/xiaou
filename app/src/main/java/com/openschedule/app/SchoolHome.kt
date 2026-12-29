package com.openschedule.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.R
import com.openschedule.core.data.Announcement
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import com.openschedule.core.ui.LocalBrandAccent
import com.openschedule.core.ui.XiaouAccent
import com.openschedule.core.ui.XiaouBlue
import com.openschedule.core.ui.XiaouInk
import com.openschedule.core.ui.XiaouLine
import com.openschedule.core.ui.XiaouMuted
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 「学堂」首页，视觉与信息排布对齐岱宗盒子经典首页：
 * 大问候语 + 右上角搜索/铃铛 + 深色「我的日程」卡 + 分组纸面卡。
 * 每个分类是一张白色/深色纸面卡：左侧强调条标题 + 2 列紧凑入口（独立图标块 + 文字列，绝不重叠）。
 * 所有入口都接小U现有真实能力。
 */

private val Ink = Color(0xFF1D1D1F)
private val Muted = Color(0xFF6E6E73)

private fun greetingFor(hour: Int): String = when {
    hour < 5 -> "夜深了"
    hour < 9 -> "早安"
    hour < 12 -> "上午好"
    hour < 14 -> "中午好"
    hour < 18 -> "下午好"
    else -> "晚上好"
}

@Composable
private fun GlassRoundButton(icon: ImageVector, label: String, badge: Boolean = false, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "glassRoundScale",
    )
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = 7.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.28f else 0.04f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.32f else 0.08f),
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (dark) {
                        listOf(Color(0xFF1B1F26), Color(0xFF171A20))
                    } else {
                        listOf(Color.White, Color(0xFFFAFBFD))
                    },
                ),
            )
            .border(
                0.9.dp,
                if (dark) Color.White.copy(alpha = 0.12f) else XiaouLine,
                shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = label,
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            label,
            Modifier.size(21.dp),
            tint = if (dark) Color(0xFFF2F2F7) else Ink,
        )
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 11.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF3B30))
                    .border(1.2.dp, if (dark) Color(0xFF1C1C1E) else Color.White, CircleShape),
            )
        }
    }
}

private data class Entry(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val subtitle: String = "",
    val badge: Boolean = false,
    val action: () -> Unit,
)

private data class QuickEntry(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val badge: Boolean = false,
    val action: () -> Unit,
)

@Composable
private fun PaperCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val shape = RoundedCornerShape(24.dp)
    val fill = if (dark) MaterialTheme.colorScheme.surfaceContainer else Color.White
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .then(
                if (dark) Modifier else Modifier.shadow(
                    elevation = 4.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.03f),
                    spotColor = Color.Black.copy(alpha = 0.06f),
                ),
            )
            .clip(shape)
            .background(fill)
            .border(
                0.7.dp,
                if (dark) Color.White.copy(alpha = 0.08f) else XiaouLine.copy(alpha = 0.85f),
                shape,
            )
            .padding(13.dp),
        content = content,
    )
}

@Composable
private fun CategoryHeader(title: String, accent: Color) {
    val accentColor = LocalBrandAccent.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(15.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(accentColor),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun IndexTile(entry: Entry, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val tileFill = MaterialTheme.colorScheme.surfaceContainerLow
    val titleInk = MaterialTheme.colorScheme.onSurface
    val subInk = MaterialTheme.colorScheme.onSurfaceVariant
    val iconInk = LocalBrandAccent.current
    val iconBg = MaterialTheme.colorScheme.secondaryContainer
    Row(
        modifier = modifier
            .height(58.dp)
            .clip(shape)
            .background(tileFill)
            .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = entry.title, onClick = entry.action)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 图标统一放进淡品牌蓝圆角方块，白底卡片里只保留克制的蓝色点缀
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.icon, null, Modifier.size(17.dp), tint = iconInk)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.title,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.1).sp,
                    color = titleInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.badge) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFE25A45)))
                }
            }
            if (entry.subtitle.isNotBlank()) {
                Text(
                    text = entry.subtitle,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = subInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IndexSection(title: String, accent: Color, entries: List<Entry>) {
    PaperCard {
        CategoryHeader(title, accent)
        if (entries.size == 1) {
            IndexTile(entries[0], accent, Modifier.fillMaxWidth())
        } else {
            entries.chunked(2).forEachIndexed { rowIndex, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { entry ->
                        IndexTile(entry, accent, Modifier.weight(1f))
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                if (rowIndex != entries.chunked(2).lastIndex) Spacer(Modifier.height(7.dp))
            }
        }
    }
}

@Composable
private fun QuickTile(entry: QuickEntry, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    val tileFill = MaterialTheme.colorScheme.surfaceContainerLow
    val titleInk = MaterialTheme.colorScheme.onSurface
    val iconInk = LocalBrandAccent.current
    val iconBg = MaterialTheme.colorScheme.secondaryContainer
    Column(
        modifier = modifier
            .height(80.dp)
            .clip(shape)
            .background(tileFill)
            .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = entry.title, onClick = entry.action)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.icon, null, Modifier.size(19.dp), tint = iconInk)
            if (entry.badge) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF3B30))
                        .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.title,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = titleInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("campus", 0) }
    // 分钟级时钟：跨午夜/切回前台后日期、问候语和周次不会停留在首次组合的时刻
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
        timetable.courses.isEmpty() -> "导入课表后查看今日安排"
        todayLessons == 0 -> "今天没课 · 第${week}周"
        else -> "今天 ${todayLessons} 节课 · 第${week}周"
    }
    val tips = remember { listOf("按住小U说话", "课表点课程看课件和录音", "课表左右滑切换周次", "点日历可查任意一天的课") }
    var tipIndex by rememberSaveable { mutableIntStateOf(0) }
    var tipHidden by remember { mutableStateOf(prefs.getBoolean("heroTipHidden", false)) }
    val unread = announcements.any { it.id !in readIds } || tasks.isNotEmpty()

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

        // 我的日程 hero：白底卡片 + 极淡品牌蓝柔光 + 新 Logo，和整体白底墨黑语言一致
        val heroShape = RoundedCornerShape(26.dp)
        val heroDark = MaterialTheme.colorScheme.background.luminance() < 0.45f
        Box(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .shadow(
                    elevation = 5.dp,
                    shape = heroShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (heroDark) 0.20f else 0.04f),
                    spotColor = Color.Black.copy(alpha = if (heroDark) 0.24f else 0.07f),
                )
                .clip(heroShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, heroShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onOpenTimetable),
        ) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(190.dp)
                        .offset(x = 46.dp, y = (-62).dp)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    XiaouBlue.copy(alpha = if (heroDark) 0.12f else 0.20f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
            // 与 App 图标同款新 Logo 圆章
            Image(
                painter = painterResource(R.drawable.xiaou_brand),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = 14.dp)
                    .size(54.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, XiaouBlue.copy(alpha = 0.55f), CircleShape),
            )
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 15.dp)) {
                Row(Modifier.padding(end = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(LocalBrandAccent.current))
                    Spacer(Modifier.width(7.dp))
                    Text("我的日程", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f), modifier = Modifier.size(20.dp).padding(end = 3.dp))
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    scheduleLine,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 60.dp),
                )
                Spacer(Modifier.weight(1f))
                val tipBg = MaterialTheme.colorScheme.surfaceContainer
                val tipInk = MaterialTheme.colorScheme.onSurface
                val tipMuted = MaterialTheme.colorScheme.onSurfaceVariant
                if (!tipHidden) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(tipBg)
                            .padding(start = 10.dp, end = 0.dp, top = 1.dp, bottom = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("💡", fontSize = 14.sp)
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text("小贴士 · 冷门功能", fontSize = 10.sp, color = tipMuted)
                            Text(tips[tipIndex % tips.size], fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = tipInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { tipIndex += 1 }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "下一条小贴士", tint = tipInk.copy(alpha = 0.75f), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { tipHidden = true; prefs.edit().putBoolean("heroTipHidden", true).apply() }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, "收起小贴士", tint = tipInk.copy(alpha = 0.70f), modifier = Modifier.size(18.dp))
                        }
                    }
                } else {
                    Text("点开查看完整课表", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = tipMuted)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // 常用功能
        PaperCard {
            CategoryHeader("常用功能", XiaouAccent)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                QuickTile(
                    QuickEntry("校园卡", Icons.Rounded.CreditCard, XiaouAccent) { launch("card") },
                    Modifier.weight(1f),
                )
                QuickTile(
                    QuickEntry("空闲教室", Icons.Rounded.MeetingRoom, XiaouAccent) { launch("hzau.freeroom") },
                    Modifier.weight(1f),
                )
                QuickTile(
                    QuickEntry("通知公告", Icons.Rounded.Notifications, XiaouAccent, badge = unread, action = onMessages),
                    Modifier.weight(1f),
                )
            }
        }

        // 教务与课程
        IndexSection(
            title = "教务与课程",
            accent = XiaouAccent,
            entries = listOf(
                Entry("课表与考试", Icons.Rounded.CalendarMonth, Color(0xFF2B76FF), "日程", action = onOpenTimetable),
                Entry("作业与资料", Icons.Rounded.Cloud, Color(0xFF5B5FEF), "雨课堂") { launch("rain") },
                Entry("课程查询", Icons.AutoMirrored.Rounded.ManageSearch, Color(0xFF06B6D4), "教务系统") { launch("enroll") },
                Entry("考场时间", Icons.AutoMirrored.Rounded.Assignment, Color(0xFF10B981), "考试安排") { launch("hzau.exams") },
                Entry("成绩", Icons.Rounded.BarChart, Color(0xFFF59E0B), "GPA · 排名", badge = unreadScores) { launch("scores") },
                Entry("评教", Icons.Rounded.RateReview, Color(0xFF9333EA), "教学评价") { launch("evaluate") },
                Entry("办事", Icons.Rounded.Explore, Color(0xFF64748B), "办事入口") { launch("guide") },
                Entry("学期进度", Icons.Rounded.CalendarMonth, Color(0xFF0EA5E9), "第${week}周 · 校历") { launch("hzau.calendar") },
                Entry("选课", Icons.Rounded.Class, Color(0xFF4F46E5), "教务系统") { launch("enroll") },
                Entry("门户", Icons.Rounded.Language, Color(0xFF2563EB), "校园门户") { launch("portal") },
            ),
        )

        // 资料与自习
        IndexSection(
            title = "资料与自习",
            accent = Color(0xFF4F7260),
            entries = listOf(
                Entry("空闲教室", Icons.Rounded.MeetingRoom, Color(0xFF0891B2), "此刻没课的教室") { launch("hzau.freeroom") },
                Entry("教材与参考书", Icons.AutoMirrored.Rounded.MenuBook, Color(0xFFF97316), "教材") { launch("materials") },
                Entry("借阅与座位", Icons.Rounded.LocalLibrary, Color(0xFF059669), "图书馆") { launch("hzau.library") },
                Entry("课件历年卷", Icons.Rounded.Folder, Color(0xFF8B5CF6), "学辅资料") { launch("materials") },
            ),
        )

        // 校园生活：先一张紧凑通知纸卡，再分类入口
        val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
        NoticeCard(
            announcements = announcements,
            onClick = { if (featured != null) show(featured) else onMessages() },
        )
        IndexSection(
            title = "校园生活",
            accent = Color(0xFFA65E32),
            entries = listOf(
                Entry("校园卡", Icons.Rounded.CreditCard, Color(0xFF16A34A), "余额 · 充值 · 挂失") { launch("card") },
                Entry("场馆预约", Icons.Rounded.Stadium, Color(0xFF4F46E5), "体育场馆") { launch("hzau.venues") },
                Entry("校园体育", Icons.AutoMirrored.Rounded.DirectionsRun, Color(0xFF65A30D), "体测 · 校园跑") { launch("hzau.health") },
                Entry("请假报修", Icons.Rounded.Handyman, Color(0xFF0891B2), "后勤 · 社团") { launch("hzau.affairs") },
                Entry("校园黄页", Icons.Rounded.Call, Color(0xFFD97706), "保卫处 · 校医院 · 后勤") { launch("phone") },
                Entry("校车查询", Icons.Rounded.DirectionsBus, Color(0xFF2563EB), "班次 · 站点 · 余量") { launch("hzau.mobility") },
            ),
        )

        // 工具与助手
        IndexSection(
            title = "工具与助手",
            accent = Color(0xFF655A7C),
            entries = listOf(
                Entry("水电缴费", Icons.Rounded.Bolt, Color(0xFF0891B2), "校园网 · 电费") { launch("hzau.utilities") },
                Entry("插件管理", Icons.Rounded.Extension, Color(0xFF5D4EA8), "扩展能力") { launch("plugins") },
                Entry("安排今天", Icons.Rounded.SmartToy, Color(0xFF7C3AED), "点开说说今天想怎么过") { onAsk("") },
                Entry("待办与提醒", Icons.Rounded.TaskAlt, Color(0xFFF59E0B), if (tasks.isEmpty()) "还没有待办" else "${tasks.size} 条待办", action = onOpenTodo),
            ),
        )

        // 课余
        IndexSection(
            title = "课余",
            accent = Color(0xFF655A7C),
            entries = listOf(
                Entry("小游戏", Icons.Rounded.SportsEsports, Color(0xFF7C3AED), "跳一跳 · 2048 · 棋类 · 扫雷 · 记忆翻牌") { launch("games") },
            ),
        )
    }
}

private val NoticeTint = Color(0xFFA65E32)

/** 通知公告纸卡：强调条标签 + 头条标题 + 最新三条公告，无压字水印。 */
@Composable
private fun NoticeCard(announcements: List<Announcement>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val ink = if (dark) Color(0xFFF5F5F7) else Ink
    val muted = if (dark) Color(0xFFA1A1A6) else Muted
    val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
    val latest = announcements.filter { it.id != featured?.id }.take(3)
    PaperCard(modifier = modifier) {
        val noticeAccent = LocalBrandAccent.current
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(15.dp))
                .background(noticeAccent.copy(alpha = if (dark) 0.10f else 0.06f))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "查看通知公告", onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(noticeAccent))
                Spacer(Modifier.width(7.dp))
                Text("通知公告", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink)
                Spacer(Modifier.weight(1f))
                if (announcements.isNotEmpty()) {
                    Text("${announcements.size} 条", fontSize = 11.sp, color = muted)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                featured?.title ?: "暂无公告",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.1).sp,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 20.sp,
            )
            if (latest.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                latest.forEach { item ->
                    Text(
                        "· ${item.title}",
                        fontSize = 12.sp,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp,
                    )
                }
            } else if (featured != null && featured.date.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(featured.date, fontSize = 12.sp, color = muted)
            }
        }
    }
}