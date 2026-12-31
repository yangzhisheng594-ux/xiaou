/*
 * 成绩页：按岱宗盒子（XJTUToolbox）JwappScoreScreen.kt / ScoreCourseViews.kt 的组件结构与主题 token 移植（GPL-3.0）。
 * 对照来源（v6.6.7）：
 * - GpaCard：Miuix Card 16dp 圆角白底（AppCardColor=surfaceVariant=#FFFFFF），HeroMesh 白底 + 主题色
 *   #3482FF 右上 0.24 → 中 0.08 → 下 0.05 权重；内边距 14dp×12dp；四列统计 title3 20sp Bold、标签 footnote1 13sp。
 * - TermPanel：学期标题 body1 16sp SemiBold + footnote1 13sp 灰摘要 + 学期 GPA；Miuix Card 白底 16dp 圆角；
 *   课程行左右 16dp、上下 13dp，课名 body1 16sp Medium，分数 title3 20sp SemiBold，分档色
 *   不及格 #E94634 / ≥80 #3482FF / 其余黑；0.5dp #E0E0E0 分隔线；副行 footnote2 11sp。
 * 本土化：数据改用华农「智慧狮山」成绩，保留查询成绩与成绩更新红点开关。
 * 来源与许可见 third_party/dzhz/ 与 NOTICE。
 */
package com.openschedule.plugin.scores

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.CampusAccountStore
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GradeCardBg = Color(0xFFFFFFFF)
private val GradeInk = Color(0xFF000000)
private val GradeSummary = Color(0x99000000)
private val GradePrimary = Color(0xFF3482FF)
private val GradeError = Color(0xFFE94634)
private val GradeDivider = Color(0xFFE0E0E0)
private val GradeSwitchOff = Color(0xFFE6E6E6)

/**
 * 教务成绩页（岱宗盒子同款 GpaCard + TermPanel + ScoreRow 结构，数据为华农智慧狮山成绩）：
 * 白底主题色流动主卡四列统计 → 成绩更新红点开关 → 搜索式查询入口 → 按学期白卡列表。
 */
@Composable
internal fun CampusGrades(store: CampusAccountStore, login: () -> Unit) {
    val account by store.account.collectAsStateWithLifecycle()
    val snapshot by store.scores.collectAsStateWithLifecycle()
    if (!account.isConfigured) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GradeCardBg)
                .padding(horizontal = 20.dp, vertical = 22.dp),
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("登录后自动同步教务成绩", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GradeInk)
                Text(
                    "一次登录，成绩、课表和空教室共用账号",
                    fontSize = 13.sp,
                    color = GradeSummary,
                )
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(GradePrimary.copy(alpha = 0.12f))
                        .clickable(onClick = login)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("去登录华农账号", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GradePrimary)
                }
            }
        }
        return
    }
    val scope = rememberCoroutineScope()
    var loading by remember(account.username) { mutableStateOf(false) }
    LaunchedEffect(snapshot.unread) { if (snapshot.unread) store.markScoresRead() }

    val numericRows = remember(snapshot.rows) { snapshot.rows.filter { it.score != null } }
    val gpaCourses = remember(numericRows) {
        numericRows.mapIndexed { index, row ->
            GpaCourse(
                id = "campus-$index-${row.name}-${row.term}",
                name = row.name,
                credit = row.credit.coerceAtLeast(0.0),
                score = row.score ?: 0.0,
                term = row.term,
            )
        }
    }
    val gpaResult = remember(gpaCourses) {
        if (gpaCourses.none { it.credit > 0 }) null else GpaCalculator.calculate(gpaCourses)
    }
    val totalCredits = remember(snapshot.rows) { snapshot.rows.sumOf { it.credit.coerceAtLeast(0.0) } }
    val stamp = if (snapshot.checkedAt == 0L) "尚未同步" else Instant.ofEpochMilli(snapshot.checkedAt)
        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    val terms = remember(snapshot.rows) { snapshot.rows.groupBy { it.term }.toSortedMap(reverseOrder()) }
    val termGpa = remember(snapshot.rows) {
        snapshot.rows.groupBy { it.term }.mapValues { (_, rows) ->
            val courses = rows.mapIndexedNotNull { index, row ->
                row.score?.let {
                    GpaCourse(
                        id = "term-$index-${row.name}",
                        name = row.name,
                        credit = row.credit.coerceAtLeast(0.0),
                        score = it,
                        term = row.term,
                    )
                }
            }
            if (courses.none { it.credit > 0 }) null else GpaCalculator.calculate(courses).gpa
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 华农本地入口：同步状态 + 查询成绩（不占用岱宗 GpaCard 内部）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "智慧狮山 · ${snapshot.rows.size} 条 · $stamp",
                fontSize = 13.sp,
                color = GradeSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(GradePrimary.copy(alpha = 0.12f))
                    .clickable(enabled = !loading) {
                        loading = true
                        scope.launch {
                            try { store.fetchScoresFromLion() } finally { loading = false }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    if (loading) "查询中…" else "查询成绩",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = GradePrimary,
                )
            }
        }

        // GpaCard：白底 16dp 圆角 + HeroMesh 主题色右上流动底 + 四列统计
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GradeCardBg)
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(GradePrimary.copy(alpha = 0.26f), GradePrimary.copy(alpha = 0.08f), Color.Transparent),
                            center = Offset(w * 0.92f, 0f),
                            radius = w * 0.90f,
                        ),
                        radius = w * 0.90f,
                        center = Offset(w * 0.92f, 0f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(GradePrimary.copy(alpha = 0.08f), Color.Transparent),
                            center = Offset(w * 0.18f, h * 0.22f),
                            radius = w * 0.70f,
                        ),
                        radius = w * 0.70f,
                        center = Offset(w * 0.18f, h * 0.22f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(GradePrimary.copy(alpha = 0.05f), Color.Transparent),
                            center = Offset(w * 0.78f, h),
                            radius = w * 0.55f,
                        ),
                        radius = w * 0.55f,
                        center = Offset(w * 0.78f, h),
                    )
                },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GradeStatColumn(
                    value = gpaResult?.let { String.format(Locale.US, "%.2f", it.gpa) } ?: "—",
                    label = "GPA",
                    modifier = Modifier.weight(1f),
                )
                GradeStatColumn(
                    value = gpaResult?.let { String.format(Locale.US, "%.1f", it.weightedScore) } ?: "—",
                    label = "均分",
                    modifier = Modifier.weight(1f),
                )
                GradeStatColumn(
                    value = snapshot.rows.size.toString(),
                    label = "课程",
                    modifier = Modifier.weight(1f),
                )
                GradeStatColumn(
                    value = formatCredit(totalCredits),
                    label = "学分",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        GradeComments.forGpa(gpaResult?.gpa)?.let { comment ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GradeCardBg)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column {
                    Text(
                        comment.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (comment.level >= 6) GradePrimary else GradeInk,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(comment.sub, fontSize = 13.sp, color = GradeSummary)
                }
            }
        }

        if (snapshot.failed && !loading) {
            val reason = snapshot.lastError.ifBlank { "请连接校园网或 aTrust，检查登录状态后重试。" }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFFFF0EE))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Column {
                    Text(
                        "查询失败，未更新本机记录。$reason",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = Color(0xFFB3261E),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "检查登录状态",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = GradePrimary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = login)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // 成绩更新红点开关：白卡 16dp 圆角、body1 16sp + footnote1 13sp
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(GradeCardBg),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("成绩更新红点", fontSize = 16.sp, color = GradeInk)
                    Text(
                        "教务系统出现新成绩时在学堂提示",
                        fontSize = 13.sp,
                        color = GradeSummary,
                    )
                }
                Switch(
                    checked = snapshot.enabled,
                    onCheckedChange = store::enableScoreChecks,
                    enabled = snapshot.checkedAt != 0L || snapshot.enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = GradePrimary,
                        checkedBorderColor = Color.Transparent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = GradeSwitchOff,
                        uncheckedBorderColor = Color.Transparent,
                        disabledCheckedTrackColor = GradePrimary.copy(alpha = 0.38f),
                        disabledCheckedThumbColor = Color.White,
                        disabledUncheckedTrackColor = GradeSwitchOff,
                        disabledUncheckedThumbColor = Color.White,
                    ),
                )
            }
        }

        if (snapshot.checkedAt > 0 && snapshot.rows.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(GradeCardBg).padding(16.dp),
            ) {
                Text("教务系统尚无成绩记录。", fontSize = 16.sp, color = GradeSummary)
            }
        }

        terms.forEach { (term, rows) ->
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        shortTermName(term.ifBlank { "未标学期" }),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GradeInk,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${rows.size} 门 · ${formatCredit(rows.sumOf { it.credit.coerceAtLeast(0.0) })} 学分",
                        fontSize = 13.sp,
                        color = GradeSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (terms.size > 1) {
                        termGpa[term]?.let {
                            Text("GPA ", fontSize = 13.sp, color = GradeSummary)
                            Text(
                                String.format(Locale.US, "%.2f", it),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = GradeInk,
                            )
                        }
                    }
                }
                GradeComments.forGpa(termGpa[term])?.let { c ->
                    Text(
                        c.title,
                        fontSize = 12.5.sp,
                        color = if (c.level >= 6) GradePrimary else GradeSummary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                    )
                }
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(GradeCardBg),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        rows.forEachIndexed { index, row ->
                            if (index > 0) {
                                Box(
                                    Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .height(0.5.dp)
                                        .background(GradeDivider),
                                )
                            }
                            GradeRow(row)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeStatColumn(value: String, label: String, modifier: Modifier = Modifier) {
    val valueSize = when {
        value.length >= 7 -> 14.sp
        value.length >= 6 -> 16.sp
        value.length >= 5 -> 14.sp
        else -> 20.sp
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = valueSize,
            lineHeight = (valueSize.value * 1.25f).sp,
            fontWeight = FontWeight.Bold,
            color = GradeInk,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            fontSize = 13.sp,
            letterSpacing = 0.5.sp,
            color = GradeInk.copy(alpha = 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 对应岱宗 ScoreRow：课名 16sp Medium + 13sp 灰副行，右侧分数 20sp SemiBold 按档着色 + 11sp 绩点。 */
@Composable
private fun GradeRow(row: com.openschedule.core.data.LionScoreItem) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                row.name,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                color = GradeInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                if (row.credit > 0) add("${formatCredit(row.credit)} 学分")
                if (row.rawScore.isNotBlank() && row.score == null) add("未公布分数")
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    meta,
                    fontSize = 13.sp,
                    color = GradeSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 48.dp)) {
            Text(
                row.rawScore.ifBlank { "待公布" },
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.SemiBold,
                color = scoreColor(row),
                maxLines = 1,
            )
            row.score?.let { score ->
                val passed = score >= 60.0
                Text(
                    "绩点 ${String.format(Locale.US, "%.1f", GpaCalculator.gradePoint(score))}",
                    fontSize = 11.sp,
                    color = if (passed) GradeSummary else scoreColor(row),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 与岱宗 ScoreCourseViews.scoreColor 同分档：不及格红、≥80 主题色 #3482FF、其余正文黑。 */
@Composable
private fun scoreColor(row: com.openschedule.core.data.LionScoreItem): Color {
    val numeric = row.score ?: row.rawScore.toDoubleOrNull()
    if (numeric != null) {
        return when {
            numeric < 60 -> GradeError
            numeric >= 80 -> GradePrimary
            else -> GradeInk
        }
    }
    val text = row.rawScore
    return when {
        text.contains("不及格") || text.contains("重修") || text.contains("不合格") -> GradeError
        text.contains("优秀") || text.contains("良好") || text.contains("及格") ||
            text.contains("优") || text.contains("良") || text.contains("中") -> GradePrimary
        text.isBlank() || text.contains("待") -> GradeSummary
        else -> GradeInk
    }
}

private fun formatCredit(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)

/** 与岱宗 shortTermName 一致：「2025-2026学年 第一学期」→「2025 秋」，并补华农「1/2/3」学期写法。 */
private fun shortTermName(name: String): String {
    val match = Regex("""^(\d{4})-(\d{4})学年\s*(.*)$""").find(name.trim()) ?: return name
    val (first, second, rest) = match.destructured
    return when {
        "第一" in rest || "秋" in rest || rest.trim() == "1" -> "$first 秋"
        "夏" in rest || "小学期" in rest || rest.trim() == "3" -> "$second 夏"
        "第二" in rest || "春" in rest || rest.trim() == "2" -> "$second 春"
        else -> name
    }
}