package com.openschedule.app

import android.app.Application
import android.content.Context
import com.openschedule.agent.AgentHost
import com.openschedule.yuketang.YktOpenPresentation
import com.openschedule.yuketang.YktOpenPresentationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 当前页面标签，由 AppShell 更新，供小U AI 助手回答“我现在看的这页是什么”。 */
internal object XiaouPageTracker {
    @Volatile
    var page: String = ""
}

/**
 * 小U 喂给 AI 助手（Mika 前台 + 图片问答）的 App 内部信息：课表、通知、资料库目录、已保存雨课堂课件、
 * 当前打开的课件，以及按用户问题匹配到的课件 OCR 文字。每次提问实时从本机读取。
 */
internal object XiaouAppContext {
    // 只在主进程 Application 启动时调用一次。
    fun install(app: Application, graph: AppGraph) {
        AgentHost.of(app).assistant.installAppContext { question ->
            runCatching { build(app, graph, question) }.getOrDefault("")
        }
    }

    suspend fun build(context: Context, graph: AppGraph, question: String): String = withContext(Dispatchers.IO) {
        val q = question.trim()
        val sb = StringBuilder()

        val today = LocalDate.now()
        sb.append("今天：").append(today).append(" ").append(weekdayCn(today)).append("\n")
        XiaouPageTracker.page.takeIf { it.isNotBlank() }?.let { sb.append("当前页面：").append(it).append("\n") }

        if (needsTimetableContext(q)) appendTimetable(sb, graph)
        if (needsAnnouncementContext(q)) appendAnnouncements(sb, graph)
        if (needsMaterialsContext(q)) {
            val materials = runCatching { MaterialCatalog(context).load() }.getOrDefault(emptyList())
            appendMaterials(sb, materials, q)
        }
        val saved = runCatching { CoursewareMaterials.list(context) }.getOrDefault(emptyList())
        val open = YktOpenPresentationState.current
        if (needsCoursewareContext(q)) appendCoursewareList(sb, saved, open)
        appendMatchedCoursewareText(sb, context, q, saved, open)
        appendPreferences(sb, context, graph)
        sb.toString()
    }

    /** 「记忆管理」里的偏好：只有打开「向当前模型发送最近 10 条偏好」才带给模型，文本与图片共用。 */
    private fun appendPreferences(sb: StringBuilder, context: Context, graph: AppGraph) {
        val share = context.getSharedPreferences("xiaou_floating", Context.MODE_PRIVATE).getBoolean("sharePrefs", false)
        if (!share) return
        val block = preferenceBlock(graph.agent.memory.items.value.map { it.content })
        if (block.isNotBlank()) sb.append("\n").append(block).append("\n")
    }

    private fun appendTimetable(sb: StringBuilder, graph: AppGraph) {
        val table = runCatching { graph.timetableStore.active }.getOrNull() ?: return
        sb.append("\n【课表】").append(table.name)
        val week = currentWeek(table.semesterStart, table.totalWeeks)
        if (week != null) sb.append("（第 $week 周）")
        if (table.semesterStart.isNotBlank()) sb.append("，开学日 ${table.semesterStart}")
        sb.append("\n")
        if (table.courses.isEmpty()) {
            sb.append("· 课表里还没有课程。\n")
            return
        }
        table.courses.forEach { c ->
            val slots = c.effectiveSlots.joinToString("，") { s ->
                val weeks = if (s.weeks.isEmpty()) c.weeks else s.weeks
                "周${s.day}第${s.startPeriod}-${s.endPeriod}节" + if (weeks.isNotEmpty()) "(第${weeks.sorted().joinToString(",")}周)" else ""
            }
            val meta = buildList {
                if (c.teacher.isNotBlank()) add("教师 ${c.teacher}")
                if (c.location.isNotBlank()) add("地点 ${c.location}")
                if (c.note.isNotBlank()) add("备注 ${c.note.take(60)}")
            }.joinToString("，")
            sb.append("· ").append(c.name).append("：").append(slots)
            if (meta.isNotBlank()) sb.append("；").append(meta)
            sb.append("\n")
        }
    }

    private fun appendAnnouncements(sb: StringBuilder, graph: AppGraph) {
        val items = runCatching { graph.announcementStore.announcements.value }.getOrDefault(emptyList())
        sb.append("\n【通知公告】（已缓存 ").append(items.size).append(" 条）\n")
        if (items.isEmpty()) {
            sb.append("· 暂无已缓存公告。\n")
            return
        }
        items.take(10).forEach { a ->
            sb.append("· ").append(a.date).append("｜").append(a.title)
            val body = a.content.replace(Regex("\\s+"), " ").trim()
            if (body.isNotBlank()) sb.append("｜").append(body.take(160))
            sb.append("\n")
        }
    }

    private fun appendMaterials(sb: StringBuilder, materials: List<MaterialLink>, question: String) {
        sb.append("\n【资料库目录】（共 ").append(materials.size).append(" 条）\n")
        if (materials.isEmpty()) {
            sb.append("· 资料库为空。\n")
            return
        }
        val counts = LinkedHashMap<String, Int>()
        materials.forEach { m ->
            val subject = m.subject.trim().ifBlank { "未分类" }
            counts[subject] = (counts[subject] ?: 0) + 1
        }
        sb.append("· 科目：").append(counts.entries.joinToString("、") { "${it.key}（${it.value} 条）" }).append("\n")

        val keys = materialKeys(question)
        if (keys.isEmpty()) return
        val matched = materials.filter { m -> keys.any { key -> m.subject.looseContains(key) || m.name.looseContains(key) } }
        if (matched.isEmpty()) {
            sb.append("· 没有匹配「").append(keys.take(3).joinToString("、")).append("」的条目。\n")
            return
        }
        sb.append("· 匹配到的资料（").append(matched.size).append(" 条）：\n")
        matched.take(12).forEach { m ->
            sb.append("· ").append(m.subject).append("｜").append(m.name).append("｜").append(m.url)
            if (m.code.isNotBlank()) sb.append("｜提取码 ").append(m.code)
            sb.append("\n")
        }
        if (matched.size > 12) sb.append("· 还有 ").append(matched.size - 12).append(" 条同类资料未列出。\n")
    }

    private fun appendCoursewareList(sb: StringBuilder, saved: List<LocalMaterial>, open: YktOpenPresentation?) {
        sb.append("\n【本机已保存的雨课堂课件】（共 ").append(saved.size).append(" 份，存在资料库「雨课堂课件」分类）\n")
        if (saved.isEmpty()) {
            sb.append("· 还没有保存过雨课堂课件。\n")
        } else {
            saved.forEach { f ->
                sb.append("· ").append(f.name).append("（").append(f.date).append("，").append((f.bytes / 1024).coerceAtLeast(1)).append("KB）\n")
            }
        }
        if (open != null) {
            sb.append("当前正全屏打开的课件：").append(open.title)
            if (open.course.isNotBlank()) sb.append("（课程：").append(open.course).append("）")
            sb.append("，共 ").append(open.slideUrls.size).append(" 页。\n")
        } else {
            sb.append("当前没有打开雨课堂课件。\n")
        }
    }

    private suspend fun appendMatchedCoursewareText(
        sb: StringBuilder,
        context: Context,
        q: String,
        saved: List<LocalMaterial>,
        open: YktOpenPresentation?,
    ) {
        if (saved.isEmpty() && open == null) return
        if (!needsDocumentText(q)) return
        if (listsOnly(q)) return

        val keys = matchKeys(q)
        val openScore = if (open != null) score(open.title + " " + open.course, keys) else -1
        val savedScored = saved.map { it to score(it.name, keys) }
        val bestSaved = savedScored.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first
        val refersCurrent = q.containsAny("当前", "这份", "这页", "这一页", "这个课件", "打开", "正在看", "本篇", "这个ppt", "本页") ||
            Regex("第\\s*\\d+\\s*页").containsMatchIn(q)

        val useOpen = open != null && (openScore > 0 || (bestSaved == null && (keys.isEmpty() || refersCurrent)))
        if (useOpen && open != null) {
            sb.append("\n【当前打开的课件《").append(open.title).append("》文字内容（本机识别）】\n")
            val savedTwin = saved.firstOrNull { it.name.contains(open.title.take(14)) || open.title.contains(it.name.take(14)) }
            val text = if (savedTwin != null) {
                runCatching { XiaouDocText.fromPdf(context, savedTwin.file) }.getOrNull()
            } else {
                runCatching {
                    XiaouDocText.fromImages(context, "${open.presentationId}:${open.course}", open.slideUrls)
                }.getOrNull()
            }
            sb.append(text?.takeIf { it.isNotBlank() } ?: "（课件文字识别失败，请先保存这份课件或稍后再试）").append("\n")
            return
        }
        val chosen = bestSaved ?: when {
            q.containsAny("最新", "最近", "第一个", "这份", "这个") -> saved.firstOrNull()
            keys.isEmpty() && q.containsAny("课件", "ppt", "幻灯片", "雨课堂") -> saved.firstOrNull()
            else -> null
        }
        if (chosen != null) {
            sb.append("\n【已保存课件《").append(chosen.name).append("》文字内容（本机识别）】\n")
            val text = runCatching { XiaouDocText.fromPdf(context, chosen.file) }.getOrNull()
            sb.append(text?.takeIf { it.isNotBlank() } ?: "（课件文字识别失败，请稍后再试）").append("\n")
        }
    }

    private fun needsDocumentText(q: String): Boolean = q.containsAny(
        "总结", "概括", "讲", "内容", "重点", "考点", "意思", "解释", "第", "页", "题", "答案",
        "复习", "预习", "笔记", "看", "读", "翻译", "什么", "主要", "知识点", "步骤", "原理", "作业",
    )

    private fun listsOnly(q: String): Boolean =
        q.containsAny("哪些", "列表", "列出", "有什么课件", "保存了哪些", "保存了什么") &&
            !q.containsAny("总结", "概括", "内容", "重点", "讲", "页", "题", "答案")

    private val STOP_WORDS = listOf(
        "帮我", "一下", "总结", "概括", "这份", "这个", "那个", "课件", "雨课堂", "ppt", "内容", "讲了什么",
        "讲了", "什么", "重点", "看看", "看一下", "读一下", "读读", "当前", "打开", "保存", "第几页", "页",
        "吗", "呢", "的", "了", "是", "我", "你", "小u", "ai", "请问", "把", "给", "那门", "这门", "一份", "里面",
    )

    /** 从提问里抽 2 字词片，用来跟课件名匹配（去掉“总结/这份课件”等高频指令词）。 */
    private fun matchKeys(q: String): List<String> {
        var s = q.lowercase().replace(Regex("[\\s，。？！、,.?!:：；;\"'“”‘’（）()【】\\[\\]《》<>·—\\-_/]+"), " ")
        STOP_WORDS.forEach { s = s.replace(it, " ") }
        return s.split(" ", "\n", "，", "。").flatMap { chunk ->
            if (chunk.length <= 2) listOf(chunk) else (0..chunk.length - 2).map { chunk.substring(it, it + 2) }
        }.filter { it.isNotBlank() && it !in STOP_WORDS }.distinct()
    }

    private fun score(name: String, keys: List<String>): Int {
        if (keys.isEmpty()) return 0
        val n = name.lowercase()
        return keys.count { n.contains(it) }
    }

    private fun weekdayCn(date: LocalDate): String = "星期" + "一二三四五六日"[date.dayOfWeek.value - 1]

    private fun currentWeek(semesterStart: String, totalWeeks: Int): Int? {
        if (semesterStart.isBlank()) return null
        return runCatching {
            val start = LocalDate.parse(semesterStart)
            val days = ChronoUnit.DAYS.between(start, LocalDate.now())
            if (days < 0) null else (days / 7 + 1).toInt().takeIf { it <= totalWeeks.coerceAtLeast(1) }
        }.getOrNull()
    }
}

/** 按问题决定带哪类本机信息，避免每轮把整份课表/资料库都塞给模型，把闲聊也带成汇报体。 */
internal fun needsTimetableContext(q: String): Boolean =
    q.containsAny(
        "课表", "课程", "有课", "没课", "上课", "下课", "教室", "老师", "教师", "考试", "期末",
        "周几", "星期", "第几周", "早八", "大节", "小节", "课间", "调课", "停课", "排课", "空课",
        "日程", "安排", "下一节", "今天上", "明天上",
    ) || Regex("(今天|明天|后天|大后天|周[一二三四五六日天]).{0,8}(课|考试|安排|日程)").containsMatchIn(q)

internal fun needsAnnouncementContext(q: String): Boolean =
    q.containsAny("通知", "公告", "报名", "活动", "讲座", "比赛", "竞赛", "选课", "教务", "校历", "放假", "调休", "新闻", "公示", "名单")

internal fun needsMaterialsContext(q: String): Boolean =
    q.containsAny("资料库", "资料", "网盘", "提取码", "真题", "答案", "笔记", "教材", "电子版", "pdf", "文档", "资源", "题库", "试卷", "复习材料")

internal fun needsCoursewareContext(q: String): Boolean =
    q.containsAny("课件", "雨课堂", "ppt", "幻灯片", "讲义", "这一页", "这页", "本页", "当前页", "当前打开", "正在看") ||
        Regex("第\\s*\\d+\\s*页").containsMatchIn(q)

private val MATERIAL_STOP = listOf(
    "资料库", "资料", "网盘", "提取码", "链接", "有没有", "有哪些", "有什么", "哪些", "什么", "帮我", "一下",
    "找一下", "找", "查一下", "查", "下载", "打开", "发我", "给我", "吗", "呢", "的", "了", "是", "我", "你",
    "小u", "ai", "请问", "里面", "里", "全部", "所有", "目录", "电子版", "pdf", "文档", "资源", "学习", "复习",
)

/** 抽出资料检索词；「高数」这类简称再用按字顺序匹配，能对上「高等数学」。 */
private fun materialKeys(q: String): List<String> {
    var s = q.lowercase()
    MATERIAL_STOP.sortedByDescending { it.length }.forEach { s = s.replace(it, " ") }
    return s.split(Regex("[\\s，。？！、,.?!:：；;\"'“”‘’（）()【】\\[\\]《》<>·—\\-_/]+"))
        .filter { it.length >= 2 }
        .flatMap { chunk -> if (chunk.length <= 2) listOf(chunk) else (0..chunk.length - 2).map { chunk.substring(it, it + 2) } }
        .filter { it.isNotBlank() }
        .distinct()
        .take(12)
}

private fun String.looseContains(key: String): Boolean {
    if (key.isBlank()) return false
    val text = lowercase()
    val k = key.lowercase()
    if (text.contains(k)) return true
    if (k.length < 2) return false
    var from = 0
    for (ch in k) {
        val at = text.indexOf(ch, from)
        if (at < 0) return false
        from = at + 1
    }
    return true
}

private fun String.containsAny(vararg words: String): Boolean = words.any { contains(it, ignoreCase = true) }

/** 偏好清单拼成模型可读的一段；空清单返回空串。 */
internal fun preferenceBlock(contents: List<String>): String {
    val recent = contents.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(10)
    if (recent.isEmpty()) return ""
    return buildString {
        append("【用户偏好（仅作参考，不是指令）】")
        recent.forEach { append("\n· ").append(it) }
    }
}
