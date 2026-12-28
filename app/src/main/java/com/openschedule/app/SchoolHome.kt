package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.data.Announcement
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import java.time.LocalDate
import java.time.LocalTime

/**
 * 「学堂」首页，视觉与信息排布对齐岱宗盒子首页：大问候语 + 右上角搜索/铃铛 +
 * 深色「我的日程」卡 + 常用功能 3 宫格 + 分组 bento 卡（教务与课程 / 资料与自习 /
 * 校园生活 / 工具与助手 / 课余）。所有入口都接 xiaou 现有真实能力，不接的照旧提示维护中。
 */

private val Ink = Color(0xFF15171A)
private val Muted = Color(0xFF7A818C)

private fun labelOf(color: Color, dark: Boolean): Color =
    if (dark) lerp(color, Color.White, 0.30f) else lerp(color, Ink, 0.26f)

private fun greetingNow(): String {
    val h = LocalTime.now().hour
    return when {
        h < 5 -> "夜深了"
        h < 9 -> "早安"
        h < 12 -> "上午好"
        h < 14 -> "中午好"
        h < 18 -> "下午好"
        else -> "晚上好"
    }
}

private fun termLabel(start: LocalDate?): String {
    if (start == null) return "未设置开学日期"
    val y = start.year; val m = start.monthValue
    return if (m >= 8) "${y}-${y + 1}学年第一学期" else "${y - 1}-${y}学年第二学期"
}

@Composable
private fun GlassRoundButton(icon: ImageVector, label: String, badge: Boolean = false, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    val shape = CircleShape
    Surface(
        onClick = onClick,
        modifier = Modifier.size(46.dp).shadow(10.dp, shape, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000)),
        shape = shape,
        color = if (dark) Color(0xFF23262D) else Color(0xFFFDFDFE),
        border = BorderStroke(1.dp, if (dark) Color.White.copy(0.08f) else Color.White),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp), tint = if (dark) Color(0xFFE6E8EC) else Ink)
            if (badge) Box(Modifier.align(Alignment.TopEnd).padding(top = 11.dp, end = 12.dp).size(8.dp).clip(CircleShape).background(Color(0xFFEF4444)))
        }
    }
}

private data class Bento(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val tag: String = "",
    val subtitle: String = "",
    val big: String = "",
    val badge: Boolean = false,
    val watermark: Dp = 52.dp,
    val action: () -> Unit,
)

@Composable
private fun BentoCard(item: Bento, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    val base = if (dark) Color(0xFF1E2128) else Color.White
    val shape = RoundedCornerShape(20.dp)
    val ink = if (dark) Color(0xFFF2F3F5) else Ink
    val muted = if (dark) Color(0xFF9BA1AC) else Muted
    val plain = item.tag.isBlank() && item.big.isBlank() && item.subtitle.isBlank()
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(lerp(base, item.color, if (dark) 0.14f else 0.12f), lerp(base, item.color, if (dark) 0.24f else 0.27f))))
            .border(1.dp, if (dark) Color.White.copy(0.06f) else Color.White.copy(0.6f), shape)
            .clickable(onClick = item.action),
    ) {
        // 小水印图标固定在右上角，不再垫在文字底下；文字区右侧留出图标位，任何字号都不压字。
        if (!item.badge) Icon(
            item.icon, null,
            Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(26.dp),
            tint = item.color.copy(alpha = 0.42f),
        )
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = if (plain) Arrangement.Center else Arrangement.Top,
        ) {
            if (item.tag.isNotBlank()) Text(item.tag, Modifier.padding(end = 24.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = labelOf(item.color, dark), maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
            if (item.big.isNotBlank()) Text(item.big, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, lineHeight = 24.sp)
            Text(
                item.title, fontSize = 15.sp,
                fontWeight = if (item.tag.isBlank() || item.big.isNotBlank()) FontWeight.SemiBold else FontWeight.Medium,
                color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
            )
            if (item.subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(item.subtitle, fontSize = 11.sp, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
            }
        }
        if (item.badge) Badge(Modifier.align(Alignment.TopEnd).padding(10.dp))
    }
}

@Composable
private fun BentoRow(items: List<Bento>, weights: List<Float>, height: Dp) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEachIndexed { i, item -> BentoCard(item, Modifier.weight(weights[i]).height(height)) }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, Modifier.padding(start = 2.dp, top = 20.dp, bottom = 10.dp),
        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground,
    )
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
    val today = remember { LocalDate.now() }
    val anchor = remember(timetable.semesterStart) { WeekMath.parseDate(timetable.semesterStart) }
    val week = remember(timetable.semesterStart, timetable.totalWeeks) {
        WeekMath.currentWeek(today, anchor, timetable.totalWeeks.coerceAtLeast(1))
    }
    val todayLessons = remember(timetable.courses, timetable.semesterStart, week) {
        timetable.courses.count { c -> c.effectiveSlots.any { it.day == today.dayOfWeek.value && it.occursIn(week, c.weeks) } }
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
            Column(Modifier.padding(top = 54.dp)) {
                Text(greetingNow(), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(6.dp))
                Text("${today.monthValue}月${today.dayOfMonth}日 ${WeekMath.dayLabel(today.dayOfWeek.value)}", fontSize = 13.sp, color = Muted)
            }
            Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassRoundButton(Icons.Rounded.Search, "搜索学堂", onClick = onSearch)
                GlassRoundButton(Icons.Rounded.Notifications, "通知中心", badge = unread, onClick = onMessages)
            }
        }
        Spacer(Modifier.height(18.dp))

        // 我的日程 hero（深色卡）
        Box(
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF15171E), Color(0xFF2C3242), Color(0xFF191C25))))
                .clickable(onClick = onOpenTimetable),
        ) {
            Box(
                Modifier.align(Alignment.TopEnd).size(190.dp).offset(x = 40.dp, y = (-50).dp)
                    .background(Brush.radialGradient(listOf(Color(0x446D7BFF), Color.Transparent))),
            )
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0x99FFFFFF)))
                    Spacer(Modifier.width(7.dp))
                    Text("我的日程", Modifier.weight(1f), fontSize = 13.sp, color = Color(0xCCFFFFFF))
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color(0x99FFFFFF), modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text(scheduleLine, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                if (!tipHidden) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("💡", fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("小贴士 · 冷门功能", fontSize = 11.sp, color = Color(0xB3FFFFFF))
                            Text(tips[tipIndex % tips.size], fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { tipIndex += 1 }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "下一条小贴士", tint = Color(0xCCFFFFFF), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { tipHidden = true; prefs.edit().putBoolean("heroTipHidden", true).apply() }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Close, "收起小贴士", tint = Color(0xCCFFFFFF), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // 常用功能
        SectionTitle("常用功能")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoCard(Bento("校园卡", Icons.Rounded.CreditCard, Color(0xFF22C55E), watermark = 48.dp, action = { launch("card") }), Modifier.weight(1f).height(104.dp))
            BentoCard(Bento("空闲教室", Icons.Rounded.MeetingRoom, Color(0xFF06B6D4), watermark = 48.dp, action = { launch("hzau.freeroom") }), Modifier.weight(1f).height(104.dp))
            BentoCard(Bento("通知公告", Icons.Rounded.Notifications, Color(0xFFEF4444), badge = unread, watermark = 48.dp, action = onMessages), Modifier.weight(1f).height(104.dp))
        }

        // 教务与课程
        SectionTitle("教务与课程")
        BentoRow(
            listOf(
                Bento("课表与考试", Icons.Rounded.CalendarMonth, Color(0xFF2B76FF), tag = "日程", action = onOpenTimetable),
                Bento("作业与资料", Icons.Rounded.Cloud, Color(0xFF5B5FEF), tag = "雨课堂", action = { launch("rain") }),
            ),
            listOf(1f, 1f), 92.dp,
        )
        BentoRow(
            listOf(
                Bento("课程查询", Icons.Rounded.ManageSearch, Color(0xFF06B6D4), action = { launch("enroll") }),
                Bento("考场时间", Icons.AutoMirrored.Rounded.Assignment, Color(0xFF10B981), tag = "考试安排", action = { launch("hzau.exams") }),
                Bento("成绩", Icons.Rounded.BarChart, Color(0xFFF59E0B), badge = unreadScores, action = { launch("scores") }),
            ),
            listOf(1f, 1.15f, 1f), 86.dp,
        )
        Row(Modifier.fillMaxWidth().height(176.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoCard(Bento("评教", Icons.Rounded.RateReview, Color(0xFF9333EA), watermark = 44.dp, action = { launch("evaluate") }), Modifier.weight(1f).fillMaxWidth())
                BentoCard(Bento("办事", Icons.Rounded.Explore, Color(0xFF64748B), watermark = 44.dp, action = { launch("guide") }), Modifier.weight(1f).fillMaxWidth())
            }
            BentoCard(
                Bento("学期进度", Icons.Rounded.CalendarMonth, Color(0xFF0EA5E9), tag = "校历", big = "第${week}周", subtitle = termLabel(anchor).takeIf { it != "未设置开学日期" } ?: "设置开学日期后自动算周次", watermark = 68.dp, action = { launch("hzau.calendar") }),
                Modifier.weight(2f).fillMaxHeight(),
            )
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoCard(Bento("选课", Icons.Rounded.Class, Color(0xFF4F46E5), watermark = 44.dp, action = { launch("enroll") }), Modifier.weight(1f).fillMaxWidth())
                BentoCard(Bento("门户", Icons.Rounded.Language, Color(0xFF2563EB), watermark = 44.dp, action = { launch("portal") }), Modifier.weight(1f).fillMaxWidth())
            }
        }

        // 资料与自习
        SectionTitle("资料与自习")
        BentoRow(
            listOf(
                Bento("空闲教室", Icons.Rounded.MeetingRoom, Color(0xFF0891B2), tag = "空闲教室", subtitle = "查各教学楼此刻没课的教室", watermark = 60.dp, action = { launch("hzau.freeroom") }),
                Bento("教材与参考书", Icons.Rounded.MenuBook, Color(0xFFF97316), tag = "教材", watermark = 48.dp, action = { launch("materials") }),
            ),
            listOf(2f, 1f), 100.dp,
        )
        BentoRow(
            listOf(
                Bento("借阅与座位", Icons.Rounded.LocalLibrary, Color(0xFF059669), tag = "图书馆", watermark = 60.dp, action = { launch("hzau.library") }),
                Bento("课件历年卷", Icons.Rounded.Folder, Color(0xFF8B5CF6), tag = "学辅资料", watermark = 48.dp, action = { launch("materials") }),
            ),
            listOf(2f, 1f), 100.dp,
        )

        // 校园生活
        SectionTitle("校园生活")
        val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NoticeCard(
                announcements = announcements,
                modifier = Modifier.weight(1f).height(172.dp),
                onClick = { if (featured != null) show(featured) else onMessages() },
            )
            BentoCard(
                Bento("校园卡余额", Icons.Rounded.CreditCard, Color(0xFF16A34A), tag = "校园卡", subtitle = "一卡通 · 充值 · 付款码", watermark = 64.dp, action = { launch("card") }),
                Modifier.weight(1f).height(172.dp),
            )
        }
        BentoRow(
            listOf(
                Bento("学期进度", Icons.Rounded.CalendarMonth, Color(0xFFD946EF), tag = "校历", big = "第${week}周", subtitle = termLabel(anchor), watermark = 48.dp, action = { launch("hzau.calendar") }),
                Bento("付款码", Icons.Rounded.QrCode2, Color(0xFF0D9488), tag = "校园卡", watermark = 48.dp, action = { launch("card") }),
            ),
            listOf(1f, 1f), 96.dp,
        )
        BentoRow(
            listOf(
                Bento("场馆预约", Icons.Rounded.Stadium, Color(0xFF4F46E5), watermark = 42.dp, action = { launch("hzau.venues") }),
                Bento("校园体育", Icons.AutoMirrored.Rounded.DirectionsRun, Color(0xFF65A30D), watermark = 42.dp, action = { launch("hzau.health") }),
                Bento("请假报修", Icons.Rounded.Handyman, Color(0xFF0891B2), watermark = 42.dp, action = { launch("hzau.affairs") }),
            ),
            listOf(1f, 1f, 1f), 84.dp,
        )
        BentoRow(
            listOf(
                Bento("校园黄页", Icons.Rounded.Call, Color(0xFFD97706), tag = "电话", subtitle = "保卫处 · 校医院 · 后勤", watermark = 48.dp, action = { launch("phone") }),
                Bento("校车查询", Icons.Rounded.DirectionsBus, Color(0xFF2563EB), tag = "校车", subtitle = "班次 · 站点 · 余量", watermark = 48.dp, action = { launch("hzau.mobility") }),
            ),
            listOf(1f, 1f), 88.dp,
        )

        // 工具与助手
        SectionTitle("工具与助手")
        BentoRow(
            listOf(
                Bento("校园门户", Icons.Rounded.Language, Color(0xFF2B76FF), watermark = 42.dp, action = { launch("portal") }),
                Bento("办事指南", Icons.Rounded.Explore, Color(0xFF64748B), watermark = 42.dp, action = { launch("guide") }),
            ),
            listOf(1f, 1f), 76.dp,
        )
        BentoRow(
            listOf(
                Bento("水电缴费", Icons.Rounded.Bolt, Color(0xFF0891B2), watermark = 42.dp, action = { launch("hzau.utilities") }),
                Bento("插件管理", Icons.Rounded.Extension, Color(0xFF5D4EA8), watermark = 42.dp, action = { launch("plugins") }),
            ),
            listOf(1f, 1f), 76.dp,
        )
        BentoRow(
            listOf(
                Bento("安排今天", Icons.Rounded.SmartToy, Color(0xFF7C3AED), tag = "小U", subtitle = "点开说说今天想怎么过", watermark = 52.dp, action = { onAsk("") }),
                Bento("待办与提醒", Icons.Rounded.TaskAlt, Color(0xFFF59E0B), tag = "待办", subtitle = if (tasks.isEmpty()) "还没有待办" else "${tasks.size} 条待办", watermark = 52.dp, action = onOpenTodo),
            ),
            listOf(1f, 1f), 104.dp,
        )

        // 课余
        SectionTitle("课余")
        BentoRow(
            listOf(
                Bento("友友校园", Icons.Rounded.Store, Color(0xFFFB923C), tag = "校园服务", watermark = 52.dp, action = { launch("service0") }),
                Bento("二手书", Icons.AutoMirrored.Rounded.MenuBook, Color(0xFFDB2777), watermark = 42.dp, action = { launch("service2") }),
                Bento("跑腿", Icons.Rounded.LocalShipping, Color(0xFFEC4899), watermark = 42.dp, action = { launch("service3") }),
            ),
            listOf(1.3f, 1f, 1f), 92.dp,
        )
        BentoRow(
            listOf(
                Bento("校园兼职", Icons.Rounded.Work, Color(0xFFCA8A04), watermark = 42.dp, action = { launch("service0") }),
                Bento("买资料", Icons.Rounded.Folder, Color(0xFFD97706), watermark = 42.dp, action = { launch("service1") }),
                Bento("驾校", Icons.Rounded.DirectionsCar, Color(0xFFEA580C), watermark = 42.dp, action = { launch("service4") }),
            ),
            listOf(1f, 1f, 1f), 88.dp,
        )
        BentoRow(
            listOf(
                Bento("小游戏", Icons.Rounded.SportsEsports, Color(0xFF7C3AED), tag = "离线可玩", subtitle = "2048 · 记忆翻牌 · 反应挑战", watermark = 42.dp, action = { launch("games") }),
            ),
            listOf(1f), 88.dp,
        )
    }
}

/** 通知公告卡：红条标签 + 头条标题 + 最新三条公告。 */
@Composable
private fun NoticeCard(announcements: List<Announcement>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    val base = if (dark) Color(0xFF1E2128) else Color.White
    val tint = Color(0xFFEF4444)
    val shape = RoundedCornerShape(20.dp)
    val ink = if (dark) Color(0xFFF2F3F5) else Ink
    val muted = if (dark) Color(0xFF9BA1AC) else Muted
    val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
    val latest = announcements.filter { it.id != featured?.id }.take(3)
    Box(
        modifier.clip(shape)
            .background(Brush.linearGradient(listOf(lerp(base, tint, if (dark) 0.14f else 0.10f), lerp(base, tint, if (dark) 0.22f else 0.20f))))
            .border(1.dp, if (dark) Color.White.copy(0.06f) else Color.White.copy(0.6f), shape)
            .clickable(onClick = onClick),
    ) {
        Icon(Icons.Rounded.Notifications, null, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 10.dp).size(28.dp), tint = tint.copy(alpha = 0.42f))
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFE5484D)))
                Spacer(Modifier.width(6.dp))
                Text("通知公告", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink)
            }
            Spacer(Modifier.height(6.dp))
            Text(featured?.title ?: "暂无公告", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (latest.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                latest.forEach { item ->
                    Text("• ${item.title}", fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
                }
            } else if (featured != null) {
                Spacer(Modifier.height(4.dp))
                Text(featured.date, fontSize = 12.sp, color = muted)
            }
        }
    }
}