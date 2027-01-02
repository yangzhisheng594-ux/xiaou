package com.openschedule.feature.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import com.openschedule.core.model.normalizedColor
import com.openschedule.core.ui.LocalCourseColors
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CourseEditorSheet(
    timetable: Timetable,
    settings: AppSettings,
    initial: Course?,
    defaultDay: Int,
    defaultPeriod: Int,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: (Course) -> Unit,
) {
    val totalWeeks = timetable.totalWeeks
    val periodCount = timetable.periodCount

    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var teacher by remember { mutableStateOf(initial?.teacher.orEmpty()) }
    var location by remember { mutableStateOf(initial?.location.orEmpty()) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var slots by remember {
        mutableStateOf(
            initial?.effectiveSlots
                ?.map { slot ->
                    val start = slot.startPeriod.coerceIn(1, periodCount)
                    slot.copy(
                        day = slot.day.coerceIn(1, 7),
                        startPeriod = start,
                        endPeriod = slot.endPeriod.coerceIn(start, periodCount),
                    )
                }
                ?.takeIf { it.isNotEmpty() }
                ?: run {
                    // 默认两节连堂最常用：起点对齐到奇数小节（大节开头），结束节 = 下一节
                    val raw = defaultPeriod.coerceIn(1, periodCount)
                    val start = if (raw > 1 && raw % 2 == 0) raw - 1 else raw
                    val end = if (start % 2 == 1) (start + 1).coerceAtMost(periodCount).coerceAtLeast(start) else start
                    listOf(CourseSlot(day = defaultDay, startPeriod = start, endPeriod = end))
                },
        )
    }
    var color by remember { mutableStateOf(normalizedColor(initial?.color ?: 0)) }
    var customColor by remember { mutableStateOf(initial?.customColor) }
    var paletteOpen by remember { mutableStateOf(false) }
    var customColorOpen by remember { mutableStateOf(false) }
    var selectedWeeks by remember {
        mutableStateOf(
            if (initial == null) {
                emptySet()
            } else {
                initial.weeks
                    .filter { it in 1..totalWeeks }
                    .toSet()
                    .takeIf { it.isNotEmpty() }
                    ?: (1..totalWeeks).toSet()
            },
        )
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var expandedSection by remember { mutableStateOf<String?>(null) }
    var moreExpanded by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { visible = true }
    val requestClose: () -> Unit = {
        if (!closing) {
            closing = true
            visible = false
        }
    }
    LaunchedEffect(visible, closing) {
        if (!visible && closing) {
            delay(150)
            onDismiss()
        }
    }

    val dayOrder = (1..7).map { WeekMath.isoDayOf(it, settings.weekStartDay) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val pageBg = if (dark) Color.Black else Color(0xFFF2F3F5)
    val cardBg = if (dark) MaterialTheme.colorScheme.surface else Color.White
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val weeksSummary = formatWeeksSummary(selectedWeeks, totalWeeks)
    val slotsSummary = formatSlotsSummary(slots)
    val canSave = name.isNotBlank() || teacher.isNotBlank() || location.isNotBlank() || note.isNotBlank() || selectedWeeks.isNotEmpty()

    val saveCourse: () -> Unit = {
        val normalizedSlots = slots
            .map { slot ->
                val start = slot.startPeriod.coerceIn(1, periodCount)
                slot.copy(
                    day = slot.day.coerceIn(1, 7),
                    startPeriod = start,
                    endPeriod = slot.endPeriod.coerceIn(start, periodCount),
                    weeks = emptySet(),
                )
            }
            .sortedWith(compareBy({ it.day }, { it.startPeriod }))
        val first = normalizedSlots.first()
        val base = initial ?: Course(
            id = UUID.randomUUID().toString(),
            name = "",
            day = first.day,
            startPeriod = first.startPeriod,
            endPeriod = first.endPeriod,
        )
        onSave(
            base.copy(
                name = name.trim().ifBlank { "未命名课程" },
                teacher = teacher.trim(),
                location = location.trim(),
                note = note.trim(),
                day = first.day,
                startPeriod = first.startPeriod,
                endPeriod = first.endPeriod,
                slots = normalizedSlots,
                weeks = if (selectedWeeks.size == totalWeeks) emptySet() else selectedWeeks,
                color = color,
                customColor = customColor,
            ),
        )
        requestClose()
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInHorizontally(
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    initialOffsetX = { it },
                ) + fadeIn(tween(90)),
                exit = slideOutHorizontally(
                    animationSpec = tween(140, easing = FastOutLinearInEasing),
                    targetOffsetX = { it },
                ) + fadeOut(tween(110)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = pageBg) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                        Box(Modifier.fillMaxWidth().height(52.dp)) {
                            IconButton(
                                onClick = requestClose,
                                modifier = Modifier.align(Alignment.CenterStart).size(48.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回",
                                    tint = ink,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Text(
                                text = if (initial == null) "手动添课" else "编辑课程",
                                modifier = Modifier.align(Alignment.Center),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ink,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp)
                                .padding(top = 6.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(shape = RoundedCornerShape(16.dp), color = cardBg, modifier = Modifier.fillMaxWidth()) {
                                SimpleInputRow(
                                    label = "课程名",
                                    value = name,
                                    placeholder = "未填写",
                                    onValueChange = { name = it },
                                )
                            }

                            Surface(shape = RoundedCornerShape(16.dp), color = cardBg, modifier = Modifier.fillMaxWidth()) {
                                Column {
                                    SimpleInputRow(
                                        label = "教室",
                                        value = location,
                                        placeholder = "未填写",
                                        onValueChange = { location = it },
                                    )
                                    EditorDivider()
                                    SimpleInputRow(
                                        label = "教师",
                                        value = teacher,
                                        placeholder = "未填写",
                                        onValueChange = { teacher = it },
                                        trailingHint = if (teacher.isEmpty()) "（可不填）" else null,
                                    )
                                    EditorDivider()
                                    SummaryRow(
                                        label = "周数",
                                        value = weeksSummary,
                                        expanded = expandedSection == "weeks",
                                        onClick = { expandedSection = if (expandedSection == "weeks") null else "weeks" },
                                    )
                                    AnimatedVisibility(visible = expandedSection == "weeks") {
                                        InlineWeekPicker(
                                            selectedWeeks = selectedWeeks,
                                            totalWeeks = totalWeeks,
                                            onChange = { selectedWeeks = it },
                                        )
                                    }
                                    EditorDivider()
                                    SummaryRow(
                                        label = "节数",
                                        value = slotsSummary,
                                        expanded = expandedSection == "slots",
                                        onClick = { expandedSection = if (expandedSection == "slots") null else "slots" },
                                    )
                                    AnimatedVisibility(visible = expandedSection == "slots") {
                                        InlineSlotEditor(
                                            slots = slots,
                                            dayOrder = dayOrder,
                                            periodCount = periodCount,
                                            onSlotsChange = { slots = it },
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = moreExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(shape = RoundedCornerShape(16.dp), color = cardBg, modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(18.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            FieldLabel("颜色")
                                            val palette = LocalCourseColors.current
                                            val customPreview = customColor?.let { Color(it.toInt()) }
                                            val currentPreview = customPreview
                                                ?: palette.getOrNull(color)?.container
                                                ?: MaterialTheme.colorScheme.surfaceVariant
                                            val usingMoreColors = customColor != null || color !in 0 until 3
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                palette.take(3).forEachIndexed { index, courseColors ->
                                                    val selected = customColor == null && color == index
                                                    Box(
                                                        modifier = Modifier
                                                            .size(32.dp)
                                                            .background(courseColors.container, CircleShape)
                                                            .border(
                                                                width = if (selected) 2.dp else 1.dp,
                                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                                                shape = CircleShape,
                                                            )
                                                            .clickable {
                                                                color = index
                                                                customColor = null
                                                            },
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (selected) {
                                                            Icon(
                                                                Icons.Filled.Check,
                                                                contentDescription = null,
                                                                tint = courseColors.onContainer,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .background(currentPreview, CircleShape)
                                                        .border(
                                                            width = if (usingMoreColors) 2.dp else 1.dp,
                                                            color = if (usingMoreColors) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                                            shape = CircleShape,
                                                        )
                                                        .clickable { paletteOpen = true },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Icons.Filled.ColorLens,
                                                        contentDescription = "全部颜色",
                                                        tint = if (currentPreview.luminance() > 0.5f) Color(0xFF14161A) else Color.White,
                                                        modifier = Modifier.size(17.dp),
                                                    )
                                                }
                                            }
                                            OutlinedTextField(
                                                value = note,
                                                onValueChange = { note = it },
                                                label = { Text("备注") },
                                                minLines = 2,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                    if (initial != null) {
                                        TextButton(onClick = { confirmDelete = true }) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("删除这门课", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }

                        Surface(color = cardBg, shadowElevation = if (dark) 0.dp else 6.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(
                                    onClick = { moreExpanded = !moreExpanded },
                                    shape = RoundedCornerShape(26.dp),
                                    modifier = Modifier.weight(1f).height(50.dp),
                                ) {
                                    Text(if (moreExpanded) "收起更多" else "更多编辑", fontWeight = FontWeight.SemiBold)
                                }
                                Button(
                                    onClick = saveCourse,
                                    enabled = canSave,
                                    shape = RoundedCornerShape(26.dp),
                                    modifier = Modifier.weight(1f).height(50.dp),
                                ) {
                                    Text("保存", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (paletteOpen) {
        ColorPaletteDialog(
            palette = LocalCourseColors.current,
            selectedIndex = if (customColor == null) color else null,
            customPreview = customColor?.let { Color(it.toInt()) },
            onPick = { index ->
                color = index
                customColor = null
                paletteOpen = false
            },
            onCustom = {
                paletteOpen = false
                customColorOpen = true
            },
            onDismiss = { paletteOpen = false },
        )
    }

    if (customColorOpen) {
        CustomColorDialog(
            initial = customColor,
            onPick = { picked -> customColor = picked },
            onDismiss = { customColorOpen = false },
        )
    }

    if (confirmDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这门课？") },
            text = { Text(initial.name) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete(initial)
                        requestClose()
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SimpleInputRow(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    trailingHint: String? = null,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.Normal),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    color = ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(72.dp),
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = muted.copy(alpha = 0.72f), fontSize = 16.sp)
                    }
                    innerTextField()
                }
                if (!trailingHint.isNullOrBlank() && value.isEmpty()) {
                    Text(trailingHint, color = muted.copy(alpha = 0.72f), fontSize = 12.sp)
                }
            }
        },
    )
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            color = if (value == "未填写") muted.copy(alpha = 0.72f) else ink,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun EditorDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineWeekPicker(
    selectedWeeks: Set<Int>,
    totalWeeks: Int,
    onChange: (Set<Int>) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("默认每周；点数字可选指定周", fontSize = 12.sp, color = muted.copy(alpha = 0.78f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onChange((1..totalWeeks).filter { it % 2 == 1 }.toSet()) }) { Text("单周") }
            TextButton(onClick = { onChange((1..totalWeeks).filter { it % 2 == 0 }.toSet()) }) { Text("双周") }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    onChange(if (selectedWeeks.size == totalWeeks) emptySet() else (1..totalWeeks).toSet())
                },
            ) { Text(if (selectedWeeks.size == totalWeeks) "清空" else "全选") }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (1..totalWeeks).forEach { week ->
                val selected = week in selectedWeeks
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .size(width = 36.dp, height = 32.dp)
                        .clickable {
                            onChange(if (selected) selectedWeeks - week else selectedWeeks + week)
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = week.toString(),
                            fontSize = 12.sp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineSlotEditor(
    slots: List<CourseSlot>,
    dayOrder: List<Int>,
    periodCount: Int,
    onSlotsChange: (List<CourseSlot>) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        slots.forEachIndexed { index, slot ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (slots.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "时间段 ${index + 1}",
                            fontSize = 12.sp,
                            color = muted,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onSlotsChange(slots.filterIndexed { i, _ -> i != index }) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "删除时间段", modifier = Modifier.size(16.dp), tint = muted)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    dayOrder.forEach { isoDay ->
                        val selected = slot.day == isoDay
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clickable {
                                    onSlotsChange(
                                        slots.toMutableList().also {
                                            it[index] = it[index].copy(day = isoDay)
                                        },
                                    )
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = WeekMath.shortDayLabel(isoDay),
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PeriodStepper(
                        label = "开始",
                        value = slot.startPeriod,
                        min = 1,
                        max = slot.endPeriod,
                        modifier = Modifier.weight(1f),
                        onChange = { value ->
                            onSlotsChange(
                                slots.toMutableList().also {
                                    it[index] = it[index].copy(startPeriod = value)
                                },
                            )
                        },
                    )
                    PeriodStepper(
                        label = "结束",
                        value = slot.endPeriod,
                        min = slot.startPeriod,
                        max = periodCount,
                        modifier = Modifier.weight(1f),
                        onChange = { value ->
                            onSlotsChange(
                                slots.toMutableList().also {
                                    it[index] = it[index].copy(endPeriod = value)
                                },
                            )
                        },
                    )
                }
            }
            if (index != slots.lastIndex) EditorDivider()
        }
        TextButton(
            onClick = {
                val last = slots.last()
                onSlotsChange(slots + last)
            },
            modifier = Modifier.align(Alignment.Start),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("添加其它时间段")
        }
    }
}

private fun formatWeeksSummary(selectedWeeks: Set<Int>, totalWeeks: Int): String {
    if (selectedWeeks.isEmpty() || selectedWeeks.size >= totalWeeks) return "每周"
    val sorted = selectedWeeks.sorted()
    val parts = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (week in sorted.drop(1)) {
        if (week == prev + 1) {
            prev = week
            continue
        }
        parts += if (start == prev) "$start" else "$start-$prev"
        start = week
        prev = week
    }
    parts += if (start == prev) "$start" else "$start-$prev"
    return "第${parts.joinToString("、")}周（${sorted.size}周）"
}

private fun formatSlotsSummary(slots: List<CourseSlot>): String {
    val first = slots.firstOrNull() ?: return "未填写"
    val day = WeekMath.dayLabel(first.day)
    val periodText = if (first.startPeriod == first.endPeriod) {
        "${first.startPeriod}节"
    } else {
        "${first.startPeriod}到${first.endPeriod}节"
    }
    return if (slots.size > 1) "$day，$periodText 等${slots.size}段" else "$day，$periodText"
}

@Composable
private fun ColorPaletteDialog(
    palette: List<com.openschedule.core.ui.CourseColors>,
    selectedIndex: Int?,
    customPreview: Color?,
    onPick: (Int) -> Unit,
    onCustom: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择颜色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    maxItemsInEachRow = 6,
                ) {
                    palette.forEachIndexed { index, courseColors ->
                        val selected = selectedIndex == index
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(courseColors.container, CircleShape)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape,
                                )
                                .clickable { onPick(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = courseColors.onContainer,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onCustom)
                        .padding(vertical = 4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                customPreview ?: MaterialTheme.colorScheme.surfaceVariant,
                                CircleShape,
                            )
                            .border(
                                width = if (customPreview != null) 2.dp else 1.dp,
                                color = if (customPreview != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.ColorLens,
                            contentDescription = null,
                            tint = customPreview?.let {
                                if (it.luminance() > 0.5f) Color(0xFF14161A) else Color.White
                            } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("自定义颜色", style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun CustomColorDialog(
    initial: Long?,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialColor = initial?.let { Color(it.toInt()) } ?: Color(0xFF6B9BC0)
    var hue by remember(initial) { mutableFloatStateOf(hsvHue(initialColor)) }
    var hex by remember(initial) { mutableStateOf(formatHex(initialColor)) }
    val preview = parseHexColor(hex) ?: initialColor

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义颜色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(preview, RoundedCornerShape(12.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp),
                        ),
                )
                OutlinedTextField(
                    value = hex,
                    onValueChange = { input ->
                        hex = input.uppercase().take(7)
                    },
                    label = { Text("十六进制") },
                    placeholder = { Text("#RRGGBB") },
                    singleLine = true,
                    isError = parseHexColor(hex) == null,
                    supportingText = if (parseHexColor(hex) == null) {
                        { Text("请输入 #RRGGBB") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "色相",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        hex = formatHex(
                            Color(
                                android.graphics.Color.HSVToColor(
                                    floatArrayOf(it, 0.55f, 0.92f),
                                ),
                            ),
                        )
                    },
                    valueRange = 0f..360f,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onPick(preview.toArgb().toLong() and 0xFFFFFFFFL)
                    onDismiss()
                },
                enabled = parseHexColor(hex) != null,
            ) { Text("使用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun hsvHue(color: Color): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv[0]
}

private fun formatHex(color: Color): String =
    String.format(Locale.US, "#%06X", color.toArgb() and 0xFFFFFF)

private fun parseHexColor(raw: String): Color? {
    val text = raw.trim().removePrefix("#")
    if (text.length != 6 || !text.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
        return null
    }
    val value = text.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or value).toInt())
}

@Composable
private fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun PeriodStepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "第 $value 节",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { if (value > min) onChange(value - 1) },
                enabled = value > min,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "减少", modifier = Modifier.size(16.dp))
            }
            IconButton(
                onClick = { if (value < max) onChange(value + 1) },
                enabled = value < max,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "增加", modifier = Modifier.size(16.dp))
            }
        }
    }
}
