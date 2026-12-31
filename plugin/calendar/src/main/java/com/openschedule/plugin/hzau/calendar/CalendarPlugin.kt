package com.openschedule.plugin.hzau.calendar

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.openschedule.plugin.hzau.calendar.CalendarData.Event
import com.openschedule.plugin.hzau.calendar.CalendarData.EventType
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 校历插件 v1.1.0：Material 3 原味交互 + 轻盈半透明玻璃卡片。
 * - 真·月历网格视图（含左侧教学周列与节假日/考试/教学高亮标记）；
 * - 点击任意日期查看当天日程并一键添加到课表；
 * - 一键选择“考试 / 放假 / 校园节点”与现有课表合并生成新日程表或追加到当前表。
 */
class CalendarPlugin : HostPlugin {

    private var host: PluginHost? = null
    private var activeRenderCallback: (() -> Unit)? = null

    private val accentPrimary = Color.parseColor("#0A84FF")
    private val accentGreen = Color.parseColor("#34C759")
    private val accentHoliday = Color.parseColor("#FF3B30")
    private val accentExam = Color.parseColor("#FF9500")
    private val accentActivity = Color.parseColor("#5856D6")

    override fun onCreate(host: PluginHost) {
        this.host = host
        host.onEvent("campus.exams_updated") {
            activeRenderCallback?.invoke()
        }
        host.log("校历插件 v1.3.1 已加载：${CalendarData.TITLE}")
    }

    override fun onDestroy() {
        activeRenderCallback = null
        host = null
    }

    private fun loadPersonalExamEvents(): List<Event> {
        val raw = host?.getString("campus.exams_json", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val re = Regex("(\\d{4}-\\d{2}-\\d{2})\\s*\\((\\d{2}:\\d{2})-(\\d{2}:\\d{2})\\)")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("kcmc").trim()
                if (name.isBlank()) continue
                val kssj = o.optString("kssj").trim()
                val m = re.find(kssj) ?: continue
                val date = m.groupValues[1]
                val startTime = m.groupValues[2]
                val endTime = m.groupValues[3]
                val room = o.optString("cdmc").trim()
                val seat = o.optString("zwh").trim()
                val detail = listOf(
                    "$startTime-$endTime",
                    room,
                    if (seat.isNotBlank()) "座$seat" else "",
                ).filter { it.isNotBlank() }.joinToString(" · ")
                add(
                    Event(
                        startDate = date,
                        endDate = date,
                        label = name,
                        detail = detail,
                        type = EventType.EXAM,
                        startTime = startTime,
                        endTime = endTime,
                    ),
                )
            }
        }
    }

    private fun mergedEvents(): List<Event> = CalendarData.events + loadPersonalExamEvents()

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen(id = "calendar", title = "校历", iconKey = "date") { context ->
            buildScreen(context)
        },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget(id = "progress", title = "教学周", iconKey = "date") { context ->
            buildWidget(context)
        },
    )

    // ---------------------------------------------------------------- 主界面

    private fun buildScreen(context: Context): View {
        val today = LocalDate.now()
        val initialMonth = if (today.isBefore(LocalDate.of(2026, 8, 1))) {
            YearMonth.of(2026, 9)
        } else if (today.isAfter(LocalDate.of(2027, 2, 28))) {
            YearMonth.of(2026, 9)
        } else {
            YearMonth.from(today)
        }
        var currentMonth = initialMonth
        var selectedDate = if (YearMonth.from(today) == initialMonth) today else initialMonth.atDay(1)

        var includeExam = true
        var includeHoliday = true
        var includeOthers = true
        var eventFilter = 0 // 0=全部, 1=考试, 2=放假, 3=校园
        var monthSlideDir = 0

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (isDark(context)) Color.BLACK else Color.parseColor("#F7F7F7"))
            setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 28))
        }
        val dynamicBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        lateinit var renderAll: () -> Unit

        fun changeMonth(delta: Int) {
            if (monthSlideDir != 0) return
            monthSlideDir = delta
            currentMonth = if (delta > 0) currentMonth.plusMonths(1) else currentMonth.minusMonths(1)
            selectedDate = clampSelectedToMonth(selectedDate, currentMonth)
            renderAll()
        }

        fun jumpToMonth(target: YearMonth) {
            val dir = when {
                target > currentMonth -> 1
                target < currentMonth -> -1
                else -> 0
            }
            monthSlideDir = dir
            currentMonth = target
            selectedDate = clampSelectedToMonth(selectedDate, currentMonth)
            renderAll()
        }

        renderAll = {
            dynamicBody.removeAllViews()
            val personalExams = loadPersonalExamEvents()

            // 1. 顶部学期状态卡
            dynamicBody.addView(buildSummaryCard(context, today, personalExams))

            // 2. 月历网格卡
            val monthCardView = buildMonthGridCard(
                context = context,
                today = today,
                month = currentMonth,
                selected = selectedDate,
                personalExams = personalExams,
                onPrevMonth = { changeMonth(-1) },
                onNextMonth = { changeMonth(1) },
                onSelectMonth = { target -> jumpToMonth(target) },
                onToday = {
                    val dir = YearMonth.from(today).let { target ->
                        when {
                            target > currentMonth -> 1
                            target < currentMonth -> -1
                            else -> 0
                        }
                    }
                    monthSlideDir = dir
                    currentMonth = YearMonth.from(today)
                    selectedDate = today
                    renderAll()
                },
                onSelectDate = { d ->
                    val targetMonth = YearMonth.from(d)
                    monthSlideDir = when {
                        targetMonth > currentMonth -> 1
                        targetMonth < currentMonth -> -1
                        else -> 0
                    }
                    selectedDate = d
                    currentMonth = targetMonth
                    renderAll()
                },
            )
            dynamicBody.addView(monthCardView)
            val slideDir = monthSlideDir
            monthSlideDir = 0
            if (slideDir != 0) {
                val offset = (context.resources.displayMetrics.widthPixels - dp(context, 64)) * 0.16f
                monthCardView.translationX = slideDir * offset
                monthCardView.alpha = 0f
                monthCardView.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .setDuration(230)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }

            // 3. 选中日期详情卡
            dynamicBody.addView(buildDayDetailCard(context, selectedDate, personalExams))

            // 3.5 两季三节与院系特色节日
            dynamicBody.addView(buildFestivalCard(context))

            // 4. 与日程表/课表联动合并卡
            dynamicBody.addView(
                buildScheduleMergeCard(
                    context = context,
                    includeExam = includeExam,
                    includeHoliday = includeHoliday,
                    includeOthers = includeOthers,
                    personalExamCount = personalExams.size,
                    onToggleExam = { includeExam = !includeExam; renderAll() },
                    onToggleHoliday = { includeHoliday = !includeHoliday; renderAll() },
                    onToggleOthers = { includeOthers = !includeOthers; renderAll() },
                ),
            )

            // 5. 考试、放假与关键日程总览
            dynamicBody.addView(
                buildEventsOverviewCard(
                    context = context,
                    personalExams = personalExams,
                    filterIndex = eventFilter,
                    onFilter = { idx -> eventFilter = idx; renderAll() },
                    onJumpToDate = { d ->
                        selectedDate = d
                        currentMonth = YearMonth.from(d)
                        renderAll()
                    },
                ),
            )
        }

        activeRenderCallback = renderAll
        renderAll()
        root.addView(dynamicBody)
        // 宿主 NativePluginView 已包 verticalScroll；再套一层 ScrollView 会截走竖向手势导致页面滑不动。
        return root
    }

    // ---------------------------------------------------------------- 1. 学期概览卡

    private fun buildSummaryCard(
        context: Context,
        today: LocalDate,
        personalExams: List<Event>,
    ): View {
        val card = card(context)
        val week = CalendarData.weekOf(today)
        val milestone = CalendarData.nextMilestone(today, personalExams)

        card.addView(text(context, CalendarData.SUBTITLE, 12f, textSecondary(context)))
        val statusLabel = when {
            week != null -> "第 $week 周"
            !today.isBefore(LocalDate.of(2027, 1, 16)) && !today.isAfter(LocalDate.of(2027, 2, 20)) -> "寒假期间"
            today.isBefore(LocalDate.parse(CalendarData.SEMESTER_START)) -> "学期未开始"
            else -> CalendarData.TITLE
        }
        card.addView(
            text(context, statusLabel, 30f, textPrimary(context), bold = true).apply {
                setPadding(0, dp(context, 4), 0, dp(context, 2))
            },
        )
        val weekText = weekRange(week ?: 0)
        val subText = if (weekText != null) {
            "本周 $weekText · 共 ${CalendarData.TOTAL_WEEKS} 周"
        } else {
            "开学 ${prettyShort(CalendarData.SEMESTER_START)} · 共 ${CalendarData.TOTAL_WEEKS} 周"
        }
        card.addView(text(context, subText, 12.5f, textSecondary(context)))

        if (milestone != null) {
            val (ev, days) = milestone
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(context, 12), 0, 0)
            }
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(typeColor(ev.type))
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 7), dp(context, 7)).apply {
                    marginEnd = dp(context, 8)
                }
            }
            row.addView(dot)
            val countdown = if (days == 0L) "今天 · ${ev.label}" else "${days} 天后 · ${ev.label}"
            row.addView(text(context, countdown, 13f, textPrimary(context)).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            card.addView(row)
        }
        return card
    }

    // ---------------------------------------------------------------- 2. 真月历网格卡

    private fun buildMonthGridCard(
        context: Context,
        today: LocalDate,
        month: YearMonth,
        selected: LocalDate,
        personalExams: List<Event>,
        onPrevMonth: () -> Unit,
        onNextMonth: () -> Unit,
        onSelectMonth: (YearMonth) -> Unit,
        onToday: () -> Unit,
        onSelectDate: (LocalDate) -> Unit,
    ): View {
        val card = SwipeMonthCard(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(context, 22f, null)
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(context, 10)
            }
        }
        var leaving = false
        fun slideOut(offsetSign: Int, action: () -> Unit) {
            if (leaving) return
            leaving = true
            card.animate()
                .translationX(offsetSign * card.width * 0.14f)
                .alpha(0f)
                .setDuration(120)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { action() }
                .start()
        }
        card.onSwipeLeft = { slideOut(-1) { onNextMonth() } }
        card.onSwipeRight = { slideOut(1) { onPrevMonth() } }

        // 月份标题与翻页栏
        val navRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(context, 10))
        }
        navRow.addView(smallIconBtn(context, "‹") { onPrevMonth() })
        val monthTitle = "${month.year} 年 ${month.monthValue} 月"
        navRow.addView(
            text(context, monthTitle, 19f, textPrimary(context), bold = true).apply {
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        navRow.addView(smallIconBtn(context, "今天", minW = 46) { onToday() })
        navRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(context, 6), 1) })
        navRow.addView(smallIconBtn(context, "›") { onNextMonth() })
        card.addView(navRow)

        // 学期快速月份条
        val quickMonths = listOf(
            YearMonth.of(2026, 9) to "9月",
            YearMonth.of(2026, 10) to "10月",
            YearMonth.of(2026, 11) to "11月",
            YearMonth.of(2026, 12) to "12月",
            YearMonth.of(2027, 1) to "1月",
            YearMonth.of(2027, 2) to "2月",
        )
        val monthRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(context, 10))
        }
        quickMonths.forEachIndexed { idx, (ym, label) ->
            val isCur = ym == month
            val chip = chipView(context, label, isCur, accentPrimary) { onSelectMonth(ym) }.apply {
                gravity = Gravity.CENTER
                textSize = 11.5f
                setPadding(0, dp(context, 6), 0, dp(context, 6))
            }
            monthRow.addView(
                chip,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < quickMonths.lastIndex) marginEnd = dp(context, 4)
                },
            )
        }
        card.addView(monthRow)

        // 星期表头（左列：周次，其余 7 列：一..日）
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 4), 0, dp(context, 4))
        }
        header.addView(
            text(context, "周", 11f, textMuted(context)).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(dp(context, 28), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, dayLabel ->
            val color = if (i >= 5) textMuted(context) else textSecondary(context)
            header.addView(
                text(context, dayLabel, 11.5f, color).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        card.addView(header)

        // 构建当月日期周矩阵（以周一起始）
        val firstOfMonth = month.atDay(1)
        val leadingDays = firstOfMonth.dayOfWeek.value - 1
        val gridStart = firstOfMonth.minusDays(leadingDays.toLong())
        val lastOfMonth = month.atEndOfMonth()
        val trailingDays = 7 - lastOfMonth.dayOfWeek.value
        val gridEnd = lastOfMonth.plusDays(trailingDays.toLong())
        val totalDays = ChronoUnit.DAYS.between(gridStart, gridEnd).toInt() + 1
        val rowCount = totalDays / 7

        for (r in 0 until rowCount) {
            val rowStart = gridStart.plusWeeks(r.toLong())
            val weekRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val wNum = CalendarData.weekOf(rowStart.plusDays(3)) ?: CalendarData.weekOf(rowStart)
            val wLabel = wNum?.let { "W$it" } ?: "·"
            weekRow.addView(
                text(context, wLabel, 10f, textMuted(context)).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(dp(context, 28), dp(context, 44)),
            )

            for (c in 0 until 7) {
                val cellDate = rowStart.plusDays(c.toLong())
                val inMonth = YearMonth.from(cellDate) == month
                val isToday = cellDate == today
                val isSelected = cellDate == selected
                val dayEvents = CalendarData.eventsOn(cellDate, personalExams)

                weekRow.addView(
                    buildDayCell(
                        context = context,
                        date = cellDate,
                        inMonth = inMonth,
                        isToday = isToday,
                        isSelected = isSelected,
                        events = dayEvents,
                        onClick = { onSelectDate(cellDate) },
                    ),
                    LinearLayout.LayoutParams(0, dp(context, 44), 1f),
                )
            }
            card.addView(weekRow)
        }

        // 图例行
        val legend = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 2), dp(context, 10), dp(context, 2), 0)
        }
        fun addLegend(color: Int, label: String, endMargin: Int = dp(context, 14)) {
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 6), dp(context, 6)).apply {
                    marginEnd = dp(context, 5)
                }
            }
            legend.addView(dot)
            legend.addView(text(context, label, 11f, textSecondary(context)).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = endMargin }
            })
        }
        addLegend(readableAccent(context, accentHoliday), "放假")
        addLegend(readableAccent(context, accentExam), "考试")
        addLegend(readableAccent(context, accentPrimary), "校园", 0)
        card.addView(legend)

        return card
    }

    private fun buildDayCell(
        context: Context,
        date: LocalDate,
        inMonth: Boolean,
        isToday: Boolean,
        isSelected: Boolean,
        events: List<Event>,
        onClick: () -> Unit,
    ): View {
        val dark = isDark(context)
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            alpha = if (inMonth) 1f else 0.32f
            background = rippleWrap(context, GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val numberBg = when {
            isSelected -> GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) Color.parseColor("#F2F2F7") else Color.parseColor("#14161A"))
            }
            isToday -> GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(context, 1).coerceAtLeast(1), textPrimary(context))
            }
            else -> null
        }
        val dayNumber = text(
            context,
            date.dayOfMonth.toString(),
            14f,
            when {
                isSelected -> if (dark) Color.parseColor("#14161A") else Color.WHITE
                else -> textPrimary(context)
            },
            bold = isToday || isSelected,
        ).apply {
            gravity = Gravity.CENTER
            if (numberBg != null) background = numberBg
        }
        cell.addView(
            dayNumber,
            LinearLayout.LayoutParams(dp(context, 30), dp(context, 30)),
        )

        val dots = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 9),
            )
        }
        val types = events.map { it.type }.distinct().sortedBy { eventPriority(it) }.take(3)
        if (types.isEmpty()) {
            dots.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(context, 4), dp(context, 4))
                alpha = 0f
            })
        } else {
            types.forEach { type ->
                dots.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(readableAccent(context, typeColor(type)))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(context, 4), dp(context, 4)).apply {
                        marginStart = dp(context, 1)
                        marginEnd = dp(context, 1)
                    }
                })
            }
        }
        cell.addView(dots)
        return cell
    }

    // ---------------------------------------------------------------- 3. 单日详情卡

    private fun buildDayDetailCard(
        context: Context,
        date: LocalDate,
        personalExams: List<Event>,
    ): View {
        val card = card(context)
        val events = CalendarData.eventsOn(date, personalExams)
        val week = CalendarData.weekOf(date)
        val weekday = weekdayLabel(date.dayOfWeek.value)
        val weekStr = week?.let { "第 $it 周" } ?: "非教学周"

        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            text(
                context,
                "${date.format(DateTimeFormatter.ofPattern("M 月 d 日"))} · 周$weekday",
                17f,
                textPrimary(context),
                bold = true,
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        head.addView(badge(context, weekStr, accentPrimary))
        card.addView(head)

        if (events.isEmpty()) {
            card.addView(
                text(context, "当天无安排", 13.5f, textSecondary(context)).apply {
                    setPadding(0, dp(context, 10), 0, 0)
                },
            )
            val tomorrow = date.plusDays(1)
            val tomorrowEvents = CalendarData.eventsOn(tomorrow, personalExams)
            if (tomorrowEvents.isNotEmpty()) {
                val line = tomorrowEvents.joinToString("、") { it.label }
                card.addView(
                    text(
                        context,
                        "明天 · ${tomorrow.monthValue} 月 ${tomorrow.dayOfMonth} 日  $line",
                        12.5f,
                        textSecondary(context),
                    ).apply { setPadding(0, dp(context, 8), 0, 0) },
                )
            }
            return card
        }

        events.forEachIndexed { idx, ev ->
            if (idx > 0) card.addView(divider(context))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, if (idx == 0) dp(context, 10) else 0, 0, 0)
            }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(readableAccent(context, typeColor(ev.type)))
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 7), dp(context, 7)).apply {
                    marginEnd = dp(context, 8)
                }
            })
            titleRow.addView(
                text(context, ev.label, 15f, textPrimary(context), bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(titleRow)
            if (ev.detail.isNotBlank()) {
                row.addView(
                    text(context, ev.detail, 12.5f, textSecondary(context)).apply {
                        setPadding(0, dp(context, 5), 0, 0)
                    },
                )
            }
            val btns = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(context, 8), 0, 0)
            }
            btns.addView(actionButton(context, "加入课表", accentPrimary, primary = false) {
                emitSingleEventToTimetable(context, date, ev)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(context, 8)
            })
            btns.addView(actionButton(context, "移除", accentHoliday, primary = false) {
                emitRemoveDateEvent(context, date, ev)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(btns)
            card.addView(row)
        }
        return card
    }

    // ---------------------------------------------------------------- 3.5 两季三节与院系特色节日

    private fun buildFestivalCard(context: Context): View {
        val card = card(context)
        card.addView(text(context, "两季三节", 16f, textPrimary(context), bold = true))
        CalendarData.TWO_SEASONS_THREE_FESTIVALS.forEachIndexed { idx, (name, time, _) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (idx == 0) dp(context, 12) else dp(context, 10), 0, 0)
            }
            row.addView(
                text(context, name, 13.5f, textPrimary(context)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(text(context, time, 12.5f, textSecondary(context)))
            card.addView(row)
        }

        card.addView(divider(context))
        card.addView(text(context, "院系特色", 12f, textMuted(context)))
        CalendarData.COLLEGE_FESTIVALS.forEachIndexed { idx, (college, festival, desc) ->
            val dateText = desc.substringBefore(" · ")
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (idx == 0) dp(context, 8) else dp(context, 8), 0, 0)
            }
            row.addView(
                text(context, "$college · $festival", 13.5f, textPrimary(context)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(text(context, dateText, 12f, textSecondary(context)))
            card.addView(row)
        }
        return card
    }

    // ---------------------------------------------------------------- 4. 与日程表合并卡

    private fun buildScheduleMergeCard(
        context: Context,
        includeExam: Boolean,
        includeHoliday: Boolean,
        includeOthers: Boolean,
        personalExamCount: Int,
        onToggleExam: () -> Unit,
        onToggleHoliday: () -> Unit,
        onToggleOthers: () -> Unit,
    ): View {
        val card = card(context)
        card.addView(text(context, "同步到课表", 16f, textPrimary(context), bold = true))
        card.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, 12)) })

        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val examLabel = if (personalExamCount > 0) "个人考试 $personalExamCount" else "个人考试"
        chips.addView(
            chipView(context, if (includeExam) "✓ $examLabel" else examLabel, includeExam, accentExam, onToggleExam),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(context, 6)
            },
        )
        chips.addView(
            chipView(context, if (includeHoliday) "✓ 放假" else "放假", includeHoliday, accentHoliday, onToggleHoliday),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(context, 6)
            },
        )
        chips.addView(
            chipView(context, if (includeOthers) "✓ 校园节点" else "校园节点", includeOthers, accentPrimary, onToggleOthers),
        )
        card.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            },
        )
        card.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, 12)) })

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            actionButton(context, "生成新日程表", accentPrimary, primary = true) {
                emitMergeCalendar(context, "new_table", includeExam, includeHoliday, includeOthers)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(context, 8), 1) })
        btnRow.addView(
            actionButton(context, "追加到当前表", accentGreen, primary = false) {
                emitMergeCalendar(context, "current_table", includeExam, includeHoliday, includeOthers)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        card.addView(btnRow)

        val metaRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(context, 4), 0, 0)
        }
        fun textAction(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 12.5f
            setTextColor(textSecondary(context))
            setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 4))
            isClickable = true
            setOnClickListener { onClick() }
        }
        metaRow.addView(textAction("同步个人考试") {
            val u = host?.getString("campus.username", "").orEmpty()
            if (u.isBlank()) {
                host?.emit("host.open_settings", "{}")
                    ?: Toast.makeText(context, "请先在设置登录华农账号", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "正在同步个人考试...", Toast.LENGTH_SHORT).show()
                host?.emit("campus.sync_exams", "{}")
            }
        })
        metaRow.addView(textAction("移除校历") {
            host?.emit("timetable.remove_calendar", """{"scope":"all","deleteTable":false}""")
                ?: Toast.makeText(context, "请先在宿主中启用校历插件", Toast.LENGTH_SHORT).show()
        })
        card.addView(metaRow)
        return card
    }

    // ---------------------------------------------------------------- 5. 考试、放假与校园日程清单卡

    private fun buildEventsOverviewCard(
        context: Context,
        personalExams: List<Event>,
        filterIndex: Int,
        onFilter: (Int) -> Unit,
        onJumpToDate: (LocalDate) -> Unit,
    ): View {
        val card = card(context)
        card.addView(text(context, "校历日程", 16f, textPrimary(context), bold = true))
        card.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, 12)) })

        val filters = listOf("全部", "考试", "放假", "校园")
        val fRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        filters.forEachIndexed { idx, label ->
            fRow.addView(
                chipView(context, label, idx == filterIndex, accentPrimary) { onFilter(idx) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < filters.lastIndex) marginEnd = dp(context, 6)
                },
            )
        }
        card.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(fRow)
            },
        )

        val list = (CalendarData.events + personalExams).filter { ev ->
            when (filterIndex) {
                1 -> ev.type == EventType.EXAM
                2 -> ev.type == EventType.HOLIDAY
                3 -> ev.type == EventType.TEACHING || ev.type == EventType.ACTIVITY
                else -> true
            }
        }
        if (list.isEmpty()) {
            card.addView(
                text(
                    context,
                    if (filterIndex == 1) "暂无个人考试" else "暂无安排",
                    13f,
                    textSecondary(context),
                ).apply { setPadding(0, dp(context, 10), 0, 0) },
            )
        }
        list.forEachIndexed { idx, ev ->
            if (idx == 0) {
                card.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, 10)) })
            } else {
                card.addView(divider(context))
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(context, 7), 0, dp(context, 7))
                background = rippleWrap(context, GradientDrawable().apply { setColor(Color.TRANSPARENT) })
                isClickable = true
                setOnClickListener { onJumpToDate(ev.start) }
            }
            val dateRange = if (ev.startDate == ev.endDate) {
                prettyShort(ev.startDate)
            } else {
                "${prettyShort(ev.startDate)}—${prettyShort(ev.endDate)}"
            }
            row.addView(
                text(context, dateRange, 12f, textSecondary(context)).apply {
                    width = dp(context, 82)
                },
            )
            row.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(readableAccent(context, typeColor(ev.type)))
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 6), dp(context, 6)).apply {
                    marginEnd = dp(context, 8)
                }
            })
            row.addView(
                text(context, ev.label, 14f, textPrimary(context)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            card.addView(row)
        }
        return card
    }

    // ---------------------------------------------------------------- 主页组件（教学周）

    private fun buildWidget(context: Context): View {
        val today = LocalDate.now()
        val fg = readableAccent(context, accentGreen)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotSize = dp(context, 8)
        topRow.addView(
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fg)
                }
            },
        )
        topRow.addView(
            text(context, "教学周", 13.5f, textPrimary(context), bold = true, maxLines = 1).apply {
                setPadding(dp(context, 6), 0, 0, 0)
            },
        )
        root.addView(topRow)
        root.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        val current = CalendarData.weekOf(today)
        val milestone = CalendarData.nextMilestone(today, loadPersonalExamEvents())
        val status = when {
            current != null -> "第 $current 周"
            !today.isBefore(LocalDate.of(2027, 1, 16)) && !today.isAfter(LocalDate.of(2027, 2, 20)) -> "寒假中"
            today.isBefore(LocalDate.parse(CalendarData.SEMESTER_START)) -> "未开学"
            else -> "假期中"
        }
        root.addView(text(context, status, 21f, fg, bold = true, maxLines = 1))
        val line = weekRange(current ?: 0) ?: milestone?.let { (ev, d) ->
            if (d == 0L) ev.label else "${d}天后 · ${ev.label}"
        } ?: CalendarData.TITLE
        root.addView(
            text(context, line, 12f, textSecondary(context), maxLines = 1).apply {
                setPadding(0, dp(context, 2), 0, 0)
            },
        )
        return root
    }

    // ---------------------------------------------------------------- 事件派发

    private fun emitSingleEventToTimetable(context: Context, date: LocalDate, event: Event) {
        val sTime = event.startTime.ifBlank { if (event.type == EventType.EXAM) "09:00" else "08:00" }
        val eTime = event.endTime.ifBlank { if (event.type == EventType.EXAM) "11:00" else "09:40" }
        val payload = JSONObject().apply {
            put("name", "[${event.type.tag}] ${event.label}")
            put("date", date.toString())
            put("startTime", sTime)
            put("endTime", eTime)
            put("location", event.detail.ifBlank { "校历安排" })
            put("teacher", if (event.type == EventType.EXAM) "个人考试" else "华农校历")
            put("note", "校历同步·${event.type.tag}")
        }.toString()
        host?.emit("timetable.add_course", payload)
            ?: Toast.makeText(context, "请先在宿主中启用校历插件", Toast.LENGTH_SHORT).show()
    }

    private fun emitRemoveDateEvent(context: Context, date: LocalDate, event: Event) {
        val payload = JSONObject().apply {
            put("scope", "date")
            put("date", date.toString())
            put("title", event.label)
        }.toString()
        host?.emit("timetable.remove_calendar", payload)
            ?: Toast.makeText(context, "请先在宿主中启用校历插件", Toast.LENGTH_SHORT).show()
    }

    private fun emitMergeCalendar(
        context: Context,
        mode: String,
        includeExam: Boolean,
        includeHoliday: Boolean,
        includeOthers: Boolean,
    ) {
        val selected = mergedEvents().filter { ev ->
            when (ev.type) {
                EventType.EXAM -> includeExam
                EventType.HOLIDAY -> includeHoliday
                EventType.TEACHING, EventType.ACTIVITY -> includeOthers
            }
        }
        if (selected.isEmpty()) {
            Toast.makeText(context, "请至少勾选一类校历日程", Toast.LENGTH_SHORT).show()
            return
        }
        val arr = JSONArray()
        selected.forEach { ev ->
            arr.put(
                JSONObject().apply {
                    put("startDate", ev.startDate)
                    put("endDate", ev.endDate)
                    put("title", ev.label)
                    put("detail", ev.detail)
                    put("category", ev.type.name)
                    if (ev.startTime.isNotBlank()) put("startTime", ev.startTime)
                    if (ev.endTime.isNotBlank()) put("endTime", ev.endTime)
                },
            )
        }
        val payload = JSONObject().apply {
            put("mode", mode)
            put("tableName", "课表·含华农校历")
            put("semesterStart", CalendarData.SEMESTER_START)
            put("totalWeeks", CalendarData.TOTAL_WEEKS)
            put("events", arr)
        }.toString()
        host?.emit("timetable.merge_calendar", payload)
            ?: Toast.makeText(context, "宿主暂不支持合并", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- 日期与风格辅助

    private fun clampSelectedToMonth(selected: LocalDate, month: YearMonth): LocalDate {
        val day = selected.dayOfMonth.coerceAtMost(month.lengthOfMonth())
        return month.atDay(day)
    }

    private fun weekRange(week: Int): String? {
        if (week <= 0) return null
        val start = runCatching { LocalDate.parse(CalendarData.SEMESTER_START) }.getOrNull() ?: return null
        val monday = start.plusWeeks((week - 1).toLong())
        val sunday = monday.plusDays(6)
        val fmt = DateTimeFormatter.ofPattern("MM/dd")
        return "${monday.format(fmt)}—${sunday.format(fmt)}"
    }

    private fun prettyShort(iso: String): String = runCatching {
        LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("M/d"))
    }.getOrDefault(iso)

    private fun weekdayLabel(isoDay: Int): String = when (isoDay) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        else -> "日"
    }

    private fun typeColor(type: EventType): Int = when (type) {
        EventType.HOLIDAY -> accentHoliday
        EventType.EXAM -> accentExam
        EventType.TEACHING -> accentGreen
        EventType.ACTIVITY -> accentPrimary
    }

    private fun eventPriority(type: EventType): Int = when (type) {
        EventType.EXAM -> 0
        EventType.HOLIDAY -> 1
        EventType.ACTIVITY -> 2
        EventType.TEACHING -> 3
    }

    private fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun textPrimary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#F2F2F7") else Color.parseColor("#14161A")

    private fun textSecondary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#A1A1A6") else Color.parseColor("#6C6C70")

    private fun textMuted(context: Context): Int =
        if (isDark(context)) Color.parseColor("#6C6C70") else Color.parseColor("#8E8E93")

    private fun readableAccent(context: Context, accent: Int): Int {
        if (!isDark(context)) return accent
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        hsv[1] = (hsv[1] * 0.72f).coerceAtLeast(0.45f)
        hsv[2] = hsv[2].coerceAtLeast(0.95f)
        return Color.HSVToColor(hsv)
    }

    private fun cardBg(context: Context): Int =
        if (isDark(context)) Color.parseColor("#1B1F26") else Color.WHITE

    private fun card(context: Context, @Suppress("UNUSED_PARAMETER") tintColor: Int? = null): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(context, 22f, null)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(context, 10)
            }
        }

    private fun cardDrawable(context: Context, radiusDp: Float, @Suppress("UNUSED_PARAMETER") tintColor: Int?): Drawable {
        return GradientDrawable().apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setColor(cardBg(context))
        }
    }

    private fun rippleWrap(context: Context, content: Drawable, color: Int? = null): Drawable {
        val rc = color ?: if (isDark(context)) Color.parseColor("#33FFFFFF") else Color.parseColor("#14000000")
        return RippleDrawable(ColorStateList.valueOf(rc), content, content)
    }

    private fun actionButton(
        context: Context,
        label: String,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        primary: Boolean,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        val dark = isDark(context)
        val radius = 15f * context.resources.displayMetrics.density
        val bg = if (primary) {
            GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (dark) Color.parseColor("#F2F2F7") else Color.parseColor("#14161A"))
            }
        } else {
            GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (dark) Color.parseColor("#2C2C2E") else Color.parseColor("#F2F2F7"))
            }
        }
        text = label
        textSize = 13.5f
        minHeight = dp(context, 40)
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(
            if (primary) {
                if (dark) Color.parseColor("#14161A") else Color.WHITE
            } else {
                textPrimary(context)
            },
        )
        background = rippleWrap(context, bg, if (primary) Color.parseColor("#33FFFFFF") else null)
        setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun smallIconBtn(context: Context, label: String, minW: Int = 34, onClick: () -> Unit): TextView =
        TextView(context).apply {
            val dark = isDark(context)
            val bg = GradientDrawable().apply {
                cornerRadius = 17f * context.resources.displayMetrics.density
                setColor(if (dark) Color.parseColor("#2C2C2E") else Color.parseColor("#F2F2F7"))
            }
            text = label
            textSize = 14f
            minWidth = dp(context, minW)
            minHeight = dp(context, 34)
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, if (label == "今天") Typeface.NORMAL else Typeface.BOLD)
            setTextColor(textPrimary(context))
            background = rippleWrap(context, bg)
            setPadding(dp(context, 9), dp(context, 4), dp(context, 9), dp(context, 4))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun chipView(
        context: Context,
        label: String,
        selected: Boolean,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        val dark = isDark(context)
        val bg = GradientDrawable().apply {
            cornerRadius = 15f * context.resources.displayMetrics.density
            if (selected) {
                setColor(if (dark) Color.parseColor("#F2F2F7") else Color.parseColor("#14161A"))
            } else {
                setColor(if (dark) Color.parseColor("#2C2C2E") else Color.parseColor("#F2F2F7"))
            }
        }
        text = label
        textSize = 12f
        typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(
            if (selected) {
                if (dark) Color.parseColor("#14161A") else Color.WHITE
            } else {
                textSecondary(context)
            },
        )
        background = rippleWrap(context, bg)
        setPadding(dp(context, 11), dp(context, 6), dp(context, 11), dp(context, 6))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun badge(context: Context, label: String, @Suppress("UNUSED_PARAMETER") accent: Int): TextView {
        val dark = isDark(context)
        return TextView(context).apply {
            text = label
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(textSecondary(context))
            background = GradientDrawable().apply {
                cornerRadius = 10f * context.resources.displayMetrics.density
                setColor(if (dark) Color.parseColor("#2C2C2E") else Color.parseColor("#F2F2F7"))
            }
            setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3))
        }
    }

    private fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, 1).coerceAtLeast(1),
        ).apply {
            topMargin = dp(context, 10)
            bottomMargin = dp(context, 10)
        }
        setBackgroundColor(if (isDark(context)) Color.parseColor("#22FFFFFF") else Color.parseColor("#12000000"))
    }

    private fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int? = null,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color ?: textPrimary(context))
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        includeFontPadding = false
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density
}

/** 横向滑动切月的月历卡片；竖向手势交给宿主 ScrollView，不抢占。 */
private class SwipeMonthCard(context: Context) : LinearLayout(context) {
    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var pendingDir = 0
    private var tracking = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                pendingDir = 0
                tracking = true
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && pendingDir == 0) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    val slop = ViewConfiguration.get(context).scaledTouchSlop * 4f
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 1.35f) {
                        pendingDir = if (dx < 0) 1 else -1
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                val dir = pendingDir
                pendingDir = 0
                tracking = false
                when (dir) {
                    1 -> onSwipeLeft?.invoke()
                    -1 -> onSwipeRight?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pendingDir = 0
                tracking = false
            }
        }
        return true
    }
}
