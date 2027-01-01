package com.openschedule.plugin.hzau.exams

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.LionSession
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「考试与蹭课助手」原生液态玻璃插件。
 * - 自动读取设置里的统一校园账号；
 * - 未开始考试完整展示并支持一键「加入课表」（日程表），已结束考试默认自动收起；
 * - 全校蹭课按真实字段展示。
 */
class ExamsPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentBlue = Color.parseColor("#2563EB")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentGreen = Color.parseColor("#16A34A")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("exams", "考试安排", "school") { ctx -> buildExamsScreen(ctx) },
        NativeScreen("rub", "全校蹭课", "explore") { ctx -> buildRubScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("exam_next", "下一场考试", "school", columns = 1, rows = 1) { ctx ->
            buildExamWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun cachedExams(): JSONArray? =
        host?.getString(KEY_CACHE_EXAMS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }

    private fun emitAddExamToTimetable(e: HzauParsers.ExamEntry) {
        if (e.dateStr.isBlank() || e.startTime.isBlank()) return
        val cleanCourse = e.courseName.trim()
            .removePrefix("【考试】")
            .removePrefix("[考试]")
            .trim()
        val payload = JSONObject()
            .put("name", "【考试】$cleanCourse")
            .put("location", listOf(e.room, if (e.seat.isNotBlank()) "座${e.seat}" else "").filter { it.isNotBlank() }.joinToString(" "))
            .put("teacher", e.examType.ifBlank { "考试" })
            .put("note", "考试时间 ${e.rawTime}")
            .put("date", e.dateStr)
            .put("startTime", e.startTime)
            .put("endTime", e.endTime.ifBlank { e.startTime })
        host?.emit("timetable.add_course", payload.toString())
    }

    // ---------------------------------------------------------------- 页面 1：考试安排（未开始完整展示 + 已结束默认收起 + 加入课表）

    private fun buildExamsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var finishedExpanded = false
        var statusMsg = ""
        var autoTriggered = false

        lateinit var render: () -> Unit

        fun syncExams() {
            val (u, p) = credentials()
            val cachedPortalToken = host?.getString("campus.portal_token", "").orEmpty()
            val cachedJwxtToken = host?.getString("campus.jwxt_token", "").orEmpty()
            val hasCachedSession = cachedPortalToken.isNotBlank() || cachedJwxtToken.isNotBlank()
            if (u.isBlank() || (p.isBlank() && !hasCachedSession)) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "正在同步考试安排..."
            render()
            LiquidGlass.runAsync(
                work = {
                    var token = cachedPortalToken
                    var jwxt = cachedJwxtToken
                    if (token.isBlank()) {
                        if (p.isBlank()) throw IllegalStateException("登录已过期，请先在设置里填写学号和密码")
                        token = HzauLionClient.login(u, p).portalToken
                        host?.putString("campus.portal_token", token)
                    }
                    var session = LionSession(u, token, jwxt)
                    val (arr, newJwxt) = try {
                        HzauLionClient.getExams(session)
                    } catch (_: Exception) {
                        if (p.isBlank()) throw IllegalStateException("登录已过期，请先在设置里填写学号和密码")
                        session = HzauLionClient.login(u, p)
                        host?.putString("campus.portal_token", session.portalToken)
                        HzauLionClient.getExams(session)
                    }
                    host?.putString("campus.jwxt_token", newJwxt)
                    LiquidGlass.safePut(host, "campus.exams_json", arr.toString())
                    LiquidGlass.safePut(host, KEY_CACHE_EXAMS, arr.toString())
                },
                onSuccess = {
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "同步失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentAmber, host))
            }

            val exams = cachedExams()
            val split = if (exams != null) HzauParsers.parseExamSchedule(exams) else HzauParsers.ExamSplit(emptyList(), emptyList())
            val amberFg = LiquidGlass.readableAccent(context, accentAmber)

            val hero = LiquidGlass.card(context, tintColor = accentAmber)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, "待考 ${split.upcoming.size} 场", 16f, amberFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (split.finished.isNotEmpty()) {
                head.addView(LiquidGlass.badge(context, "已结束 ${split.finished.size}", accentGreen))
            }
            hero.addView(head)
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 10))
            val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(
                LiquidGlass.pillButton(context, "刷新考试", accentAmber) { syncExams() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (split.upcoming.isNotEmpty()) {
                btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                btnRow.addView(
                    LiquidGlass.pillButton(context, "全部加入课表", accentBlue, primary = false) {
                        split.upcoming.forEach { emitAddExamToTimetable(it) }
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            hero.addView(btnRow)
            holder.addView(hero)

            // 1. 未开始考试（完整展示 + 单独加入课表）
            if (split.upcoming.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "即将考试"))
                split.upcoming.forEach { e ->
                    val card = LiquidGlass.card(context, bottomMarginDp = 10)
                    val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    top.addView(
                        LiquidGlass.text(context, e.courseName, 16f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    val dLabel = when {
                        e.daysUntil == null -> e.examType
                        e.daysUntil <= 0 -> "今天"
                        else -> "${e.daysUntil} 天后"
                    }
                    top.addView(LiquidGlass.badge(context, dLabel, accentAmber))
                    card.addView(top)
                    card.addView(
                        LiquidGlass.text(context, "时间：${e.rawTime}", 13.5f, LiquidGlass.textPrimary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 2)) },
                    )
                    val place = listOf(e.room, if (e.seat.isNotBlank()) "座位 ${e.seat}" else "", e.examType)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    card.addView(LiquidGlass.text(context, place, 13f, LiquidGlass.textSecondary(context)))
                    if (e.dateStr.isNotBlank()) {
                        card.addView(LiquidGlass.spacer(context, 8))
                        card.addView(
                            LiquidGlass.pillButton(context, "添加到课表", accentBlue, primary = false) {
                                emitAddExamToTimetable(e)
                            },
                        )
                    }
                    holder.addView(card)
                }
            } else if (exams != null) {
                val empty = LiquidGlass.card(context)
                empty.addView(LiquidGlass.text(context, "暂无未开始的考试", 14f, LiquidGlass.textSecondary(context)))
                holder.addView(empty)
            }

            // 2. 已结束考试（默认自动收起，点击可展开）
            if (split.finished.isNotEmpty()) {
                val toggleCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                val tRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                tRow.addView(
                    LiquidGlass.text(
                        context,
                        "已结束考试（${split.finished.size} 场）",
                        14.5f,
                        LiquidGlass.textSecondary(context),
                        bold = true,
                    ),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                tRow.addView(
                    LiquidGlass.text(
                        context,
                        if (finishedExpanded) "收起 ▲" else "展开 ▼",
                        13f,
                        LiquidGlass.readableAccent(context, accentBlue),
                        bold = true,
                    ),
                )
                toggleCard.addView(tRow)
                LiquidGlass.attachSpringPress(toggleCard)
                toggleCard.setOnClickListener {
                    finishedExpanded = !finishedExpanded
                    render()
                }
                holder.addView(toggleCard)

                if (finishedExpanded) {
                    split.finished.forEach { e ->
                        val card = LiquidGlass.card(context, padV = 11, bottomMarginDp = 8)
                        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        row.addView(
                            LiquidGlass.text(context, e.courseName, 14.5f, LiquidGlass.textSecondary(context), bold = true),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        row.addView(LiquidGlass.badge(context, "已结束", accentGreen))
                        card.addView(row)
                        card.addView(LiquidGlass.text(context, "${e.rawTime} · ${e.room}", 12.5f, LiquidGlass.textMuted(context)))
                        holder.addView(card)
                    }
                }
            }
        }

        render()
        // 每次进入考试页都后台刷新一次（先显示缓存，不白屏），保证看到的是教务最新考试安排。
        if (!autoTriggered) {
            autoTriggered = true
            syncExams()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：全校蹭课（热度榜推荐 + 真实课表）

    private data class RubHotCourse(
        val keyword: String,
        val course: String,
        val heatLabel: String,
        val heatSort: Long,
        val blurb: String,
        val source: String,
        val matchPrefix: Boolean = false,
    )

    private val rubHotCourses = listOf(
        RubHotCourse(
            keyword = "植物学",
            course = "植物学",
            heatLabel = "10万+ 人选课",
            heatSort = 100_000,
            blurb = "国家级一流课程，华农传统优势学科；认识植物形态、分类与演化，通识和专业都值得蹭。",
            source = "国家高等教育智慧教育平台 · 爱课程（2026-12-17）",
            matchPrefix = true,
        ),
        RubHotCourse(
            keyword = "花卉学",
            course = "花卉学",
            heatLabel = "9万+ 人选课",
            heatSort = 90_000,
            blurb = "国家级一流本科线上课程；想学认花、养花、插花和园林应用，从这门开始。",
            source = "国家高等教育智慧教育平台 · 爱课程（2026-12-03）",
            matchPrefix = true,
        ),
        RubHotCourse(
            keyword = "园艺概论",
            course = "园艺概论",
            heatLabel = "7万+ 人选课",
            heatSort = 70_000,
            blurb = "果树、蔬菜、花卉一次串起来，华农王牌园艺学科的入门通识课。",
            source = "国家高等教育智慧教育平台 · 爱课程（2026-12-18）",
            matchPrefix = true,
        ),
        RubHotCourse(
            keyword = "美食",
            course = "美食鉴赏与食品创新设计",
            heatLabel = "29,813 人累计选课",
            heatSort = 29_813,
            blurb = "食品学院名师团队主讲，从好吃、懂吃到食品创新设计，跨专业人气很高。",
            source = "智慧树 · 本学期 1,155 人选课（2026-12-28）",
        ),
        RubHotCourse(
            keyword = "葡萄酒",
            course = "葡萄酒文化与鉴赏",
            heatLabel = "5000+ 人选课",
            heatSort = 5_000,
            blurb = "华农同学口口相传的热门好课：葡萄品种、酿造工艺到品鉴礼仪一次讲透。",
            source = "国家高等教育智慧教育平台 · 爱课程（2026-12-22）",
        ),
        RubHotCourse(
            keyword = "体能",
            course = "大学生体能训练",
            heatLabel = "3,945 人累计选课",
            heatSort = 3_945,
            blurb = "体育部老师带练，0.5 学分，核心、柔韧、力量与训练计划全覆盖。",
            source = "智慧树 · 本学期 629 人选课（2026-12-29）",
        ),
    )

    private val rubQuickKeywords = listOf("葡萄酒", "美食鉴赏", "植物学", "插花艺术", "心理学与生活", "花卉学")

    private fun matchesHotCourse(cname: String, hot: RubHotCourse): Boolean {
        val name = cname.trim()
        return if (hot.matchPrefix) name.startsWith(hot.course) else name.contains(hot.course)
    }

    private fun weekdaySortKey(raw: String): Int {
        val days = listOf("一", "二", "三", "四", "五", "六", "日", "天")
        return days.indexOfFirst { raw.contains(it) }.let { if (it < 0) 99 else it }
    }

    private fun addRubCourseCard(
        context: Context,
        parent: LinearLayout,
        item: JSONObject,
        hotRank: Int? = null,
        compact: Boolean = false,
    ) {
        val accentBlue = Color.parseColor("#2563EB")
        val card = LiquidGlass.card(context, padV = if (compact) 9 else 12, bottomMarginDp = 7)
        val title = item.optString("cname").ifBlank { item.optString("name") }.trim()
        val teacher = item.optString("tname").ifBlank { item.optString("teacher") }.trim()
        val site = item.optString("siteName").trim()
        val time = listOf(item.optString("weekday"), item.optString("classTime"), item.optString("week"))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (!compact) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(
                LiquidGlass.text(context, title, 15f, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (hotRank != null) {
                row.addView(LiquidGlass.badge(context, "热度榜 #${hotRank + 1}", accentAmber))
            }
            if (site.isNotBlank()) {
                row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 4), 1) })
                row.addView(LiquidGlass.badge(context, site, accentBlue))
            }
            card.addView(row)
            card.addView(
                LiquidGlass.text(
                    context,
                    listOf(teacher, time).filter { it.isNotBlank() }.joinToString(" · "),
                    13f,
                    LiquidGlass.textSecondary(context),
                ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
            )
            val cls = item.optString("className").trim()
            if (cls.isNotBlank()) {
                card.addView(LiquidGlass.text(context, cls, 12f, LiquidGlass.textMuted(context)))
            }
        } else {
            card.addView(
                LiquidGlass.text(
                    context,
                    listOf(title, teacher).filter { it.isNotBlank() }.joinToString(" · "),
                    13f,
                    bold = true,
                ),
            )
            card.addView(
                LiquidGlass.text(
                    context,
                    listOf(time, site).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "时间地点以教务课表为准" },
                    12f,
                    LiquidGlass.textSecondary(context),
                ).apply { setPadding(0, LiquidGlass.dp(context, 2), 0, 0) },
            )
        }
        parent.addView(card)
    }

    private fun buildRubScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val hotSection = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)
        val amberFg = LiquidGlass.readableAccent(context, accentAmber)

        val searchCard = LiquidGlass.card(context, tintColor = accentBlue)
        searchCard.addView(LiquidGlass.text(context, "全校蹭课 · 热门好课", 15f, blueFg, bold = true))
        searchCard.addView(
            LiquidGlass.text(
                context,
                "好课热度榜按公开慕课选课人数排序；搜任意课程可查本学期真实课表（教室/老师/节次）。",
                12f,
                LiquidGlass.textSecondary(context),
            ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
        )
        searchCard.addView(LiquidGlass.spacer(context, 8))
        val kwInput = LiquidGlass.input(context, "输入课程名或关键词，如 葡萄酒")
        val status = LiquidGlass.text(context, "", 12f, LiquidGlass.textSecondary(context))

        lateinit var doSearch: (String) -> Unit
        doSearch = { rawKw ->
            val kw = rawKw.trim()
            if (kw.isBlank()) {
                Toast.makeText(context, "请输入搜索关键词", Toast.LENGTH_SHORT).show()
            } else {
                hotSection.visibility = View.GONE
                status.text = "正在搜索「$kw」..."
                LiquidGlass.runAsync(
                    work = { HzauLionClient.searchRubCourses(kw) },
                    onSuccess = { arr ->
                        val items = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        val sorted = items.sortedWith(
                            compareBy<JSONObject> { item ->
                                val name = item.optString("cname").ifBlank { item.optString("name") }
                                val idx = rubHotCourses.indexOfFirst { hot -> matchesHotCourse(name, hot) }
                                if (idx >= 0) idx else 999
                            }.thenBy { weekdaySortKey(it.optString("weekday")) }
                                .thenBy { it.optString("classTime") },
                        )
                        val hitHot = sorted.count { item ->
                            val name = item.optString("cname").ifBlank { item.optString("name") }
                            rubHotCourses.any { hot -> matchesHotCourse(name, hot) }
                        }
                        status.text = if (hitHot > 0) {
                            "共 ${sorted.size} 门 · 热度榜命中 $hitHot 门优先置顶，其余按上课时间排列"
                        } else {
                            "共 ${sorted.size} 门 · 教务课表不含选课人数，已按上课时间排列"
                        }
                        resultBox.removeAllViews()
                        val back = LiquidGlass.pillButton(context, "← 返回好课热度榜", accentBlue, primary = false) {
                            kwInput.setText("")
                            resultBox.removeAllViews()
                            hotSection.visibility = View.VISIBLE
                            status.text = ""
                        }
                        resultBox.addView(
                            back.apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ).apply { bottomMargin = LiquidGlass.dp(context, 8) }
                            },
                        )
                        if (sorted.isEmpty()) {
                            val empty = LiquidGlass.card(context)
                            empty.addView(
                                LiquidGlass.text(
                                    context,
                                    "没搜到「$kw」。试试更短的关键词，比如「葡萄」「美食」「插花」。",
                                    13f,
                                    LiquidGlass.textSecondary(context),
                                ),
                            )
                            resultBox.addView(empty)
                        } else {
                            sorted.take(40).forEach { item ->
                                val name = item.optString("cname").ifBlank { item.optString("name") }
                                val rank = rubHotCourses.indexOfFirst { hot -> matchesHotCourse(name, hot) }
                                addRubCourseCard(context, resultBox, item, if (rank >= 0) rank else null)
                            }
                        }
                    },
                    onError = { err ->
                        hotSection.visibility = View.VISIBLE
                        status.text = "搜索失败：${err.message}"
                    },
                )
            }
        }

        searchCard.addView(kwInput)
        searchCard.addView(LiquidGlass.spacer(context, 8))
        searchCard.addView(
            LiquidGlass.pillButton(context, "搜索课程", accentBlue) {
                doSearch(kwInput.text.toString())
            },
        )
        searchCard.addView(LiquidGlass.spacer(context, 6))
        searchCard.addView(
            LiquidGlass.chipRow(context, rubQuickKeywords, -1, accentBlue) { idx ->
                val kw = rubQuickKeywords[idx]
                kwInput.setText(kw)
                doSearch(kw)
            },
        )
        searchCard.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })
        root.addView(searchCard)

        // 默认展示「好课热度榜」：排名与热度值来自公开选课数据，可展开本学期真实课表
        val hotIntro = LiquidGlass.card(context, tintColor = accentAmber)
        val introHead = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        introHead.addView(
            LiquidGlass.text(context, "华农好课热度榜", 15f, amberFg, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        introHead.addView(LiquidGlass.badge(context, "按公开选课人数", accentAmber))
        hotIntro.addView(introHead)
        hotIntro.addView(
            LiquidGlass.text(
                context,
                "排序依据：国家高等教育智慧教育平台 / 智慧树公开选课人数（真实公开数据，2026-12 更新）。教务课表本身没有选课人数，所以这是可核验的热度口径。",
                12f,
                LiquidGlass.textSecondary(context),
            ).apply { setPadding(0, LiquidGlass.dp(context, 5), 0, 0) },
        )
        hotSection.addView(hotIntro)

        rubHotCourses.forEachIndexed { idx, hot ->
            val card = LiquidGlass.card(context, padV = 13, bottomMarginDp = 9)
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            head.addView(
                LiquidGlass.text(context, "#${idx + 1}", 20f, if (idx < 3) amberFg else blueFg, bold = true),
                LinearLayout.LayoutParams(LiquidGlass.dp(context, 42), ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            titleCol.addView(LiquidGlass.text(context, hot.course, 15f, bold = true))
            titleCol.addView(
                LiquidGlass.text(context, hot.heatLabel, 12f, amberFg, bold = true)
                    .apply { setPadding(0, LiquidGlass.dp(context, 2), 0, 0) },
            )
            head.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(head)
            card.addView(
                LiquidGlass.text(context, hot.blurb, 12.5f, LiquidGlass.textSecondary(context))
                    .apply { setPadding(0, LiquidGlass.dp(context, 7), 0, 0) },
            )
            card.addView(
                LiquidGlass.text(context, "数据来源：${hot.source}", 11f, LiquidGlass.textMuted(context))
                    .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
            )
            card.addView(LiquidGlass.spacer(context, 7))
            val scheduleStatus = LiquidGlass.text(context, "", 12f, LiquidGlass.textSecondary(context))
            val scheduleBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            var loaded = false
            card.addView(
                LiquidGlass.pillButton(context, "看本学期真实课表", accentBlue, primary = false) {
                    if (loaded) return@pillButton
                    loaded = true
                    scheduleStatus.text = "正在查本学期课表..."
                    LiquidGlass.runAsync(
                        work = { HzauLionClient.searchRubCourses(hot.keyword) },
                        onSuccess = { arr ->
                            val matched = (0 until arr.length())
                                .mapNotNull { arr.optJSONObject(it) }
                                .filter { matchesHotCourse(it.optString("cname").ifBlank { it.optString("name") }, hot) }
                                .sortedBy { weekdaySortKey(it.optString("weekday")) }
                            scheduleBox.removeAllViews()
                            if (matched.isEmpty()) {
                                scheduleStatus.text = "本学期课表暂未查到「${hot.course}」，可能未开课或已结课"
                            } else {
                                scheduleStatus.text = "本学期 ${matched.size} 个班可蹭（来自教务全校课表）"
                                matched.take(8).forEach { item ->
                                    addRubCourseCard(context, scheduleBox, item, compact = true)
                                }
                            }
                        },
                        onError = { err ->
                            loaded = false
                            scheduleStatus.text = "查询失败：${err.message}（点按钮重试）"
                        },
                    )
                },
            )
            card.addView(scheduleStatus.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })
            card.addView(scheduleBox)
            hotSection.addView(card)
        }

        root.addView(hotSection)
        root.addView(resultBox)
        return root
    }

    // ---------------------------------------------------------------- 主页直观组件：下一场未开始考试

    private fun buildExamWidget(context: Context): View {
        val exams = cachedExams()
        val next = exams?.let { HzauParsers.parseExamSchedule(it).upcoming.firstOrNull() }
        val fg = LiquidGlass.readableAccent(context, accentAmber)
        val sub = if (next != null) {
            when {
                next.daysUntil == null -> next.room
                next.daysUntil <= 0 -> "今天 · ${next.room}"
                else -> "${next.daysUntil} 天后 · ${next.room}"
            }
        } else ""
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "下一场考试",
            value = next?.courseName ?: "暂无待考",
            subtitle = sub,
            accentColor = accentAmber,
            valueColor = fg,
        )
    }

    companion object {
        private const val KEY_CACHE_EXAMS = "cache_exams"
    }
}
