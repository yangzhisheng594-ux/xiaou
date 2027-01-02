package com.openschedule.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openschedule.agent.AgentConfirmChoice
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AgentMemory
import com.openschedule.agent.AgentPersona
import com.openschedule.agent.AgentPlatform
import com.openschedule.agent.AgentPrompt
import com.openschedule.core.data.securePreferences
import com.openschedule.core.model.WeekMath
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

internal class AssistantState(app: Application) : AndroidViewModel(app) {
    companion object {
        @Volatile private var instance: AssistantState? = null

        /** 进程内唯一一份：小U 界面和悬浮窗服务共用同一份对话/任务状态。 */
        fun shared(app: Application): AssistantState = instance ?: synchronized(this) {
            instance ?: AssistantState(app).also { instance = it }
        }
    }

    private val agent: AgentPlatform = AgentHost.of(app)
    private val encrypted = securePreferences(app, "xiaou_agent_v1")
    private val prefs = app.getSharedPreferences("xiaou_floating", Context.MODE_PRIVATE)
    val outside = OutsideBall(app as OpenScheduleApp, prefs, viewModelScope)
    override fun onCleared() { outside.hide(); super.onCleared() }
    val skills = CampusSkills(agent.skills, viewModelScope)
    val personas: AgentPersona get() = agent.persona
    val memory: AgentMemory get() = agent.memory
    private val historyJson = Json { ignoreUnknownKeys = true }
    var lines by mutableStateOf(runCatching {
        historyJson.decodeFromString<List<ChatLine>>(encrypted.getString("history", "[]") ?: "[]")
    }.getOrDefault(emptyList()))
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf("")
    var liveText by mutableStateOf("")
        private set
    /** 刚发出、还没落进历史记录的用户消息，先显示在对话流里。 */
    var pendingUser by mutableStateOf("")
        private set
    /** 前台正在流式说出的回答原文，直接画在当前助手气泡里。 */
    var liveReply by mutableStateOf("")
        private set
    var liveSteps by mutableStateOf<List<String>>(emptyList())
        private set
    var turnStartedAt by mutableLongStateOf(0L)
        private set
    var canStop by mutableStateOf(false)
        private set
    var stopping by mutableStateOf(false)
        private set
    var lastSummary by mutableStateOf("")
        private set
    var prompt by mutableStateOf<AgentPrompt?>(null)
        private set
    private var cancelRequested = false
    private var activeConversation: String? = null
    var panel by mutableStateOf("")
    var draft by mutableStateOf("")
    var photo by mutableStateOf<Uri?>(null)
    var x by mutableFloatStateOf(prefs.getFloat("x", 0.96f))
    var y by mutableFloatStateOf(prefs.getFloat("y", 0.72f))
    // 小人偶默认 92dp；旧版悬浮球默认 54dp，直接沿用会把 3D 立绘压太小，读出来时兜底到最小档 72dp。
    var size by mutableIntStateOf(prefs.getInt("size", 92).coerceAtLeast(72))
    var visible by mutableStateOf(prefs.getBoolean("visible", true))
    var sharePrefs by mutableStateOf(prefs.getBoolean("sharePrefs", false))
    var config by mutableStateOf(ModelConfig(
        Provider.entries.firstOrNull { it.name == encrypted.getString("provider", "") } ?: Provider.OPENAI,
        encrypted.getString("base", Provider.OPENAI.base) ?: Provider.OPENAI.base,
        encrypted.getString("model", Provider.OPENAI.defaultModel) ?: Provider.OPENAI.defaultModel,
        encrypted.getString("key", "") ?: "",
    ))
        private set

    init {
        val defaults = listOf(
            listOf("学长学姐", "学长", "亲切，先给步骤", "像熟悉校园的学长，先说怎么办，再补一句容易踩的坑。"),
            listOf("极简助手", "简洁", "只说要点", "结论在前，用三条以内的短句回答。无需寒暄。"),
            listOf("学习搭子", "直白", "直接指出风险", "先给明确判断，直说限制和容易犯的错误，再给下一步。保持尊重。"),
        )
        defaults.forEach { (old, name, description, prompt) ->
            val all = personas.personas.value
            val prior = all.find { it.name == old && it.revision == 1 }
            if (all.none { it.name == name }) {
                if (prior == null) personas.add(name, description, prompt)
                else personas.update(prior.copy(name = name, description = description, prompt = prompt))
            }
        }
        prune()
        viewModelScope.launch { while (isActive) { delay(60 * 60 * 1000L); prune() } }
    }

    var pendingAction by mutableStateOf<CampusAction?>(null)
    fun requestAccess(command: String) {
        if (CampusAccess.connected == null) { panel = "access"; return }
        if (command == "读屏" || command == "问这一屏") executeAction(null)
        else {
            pendingAction = campusAction(command, memory::sensitiveHit)
            if (pendingAction == null) failure = "仅支持点学堂入口或向学堂搜索框输入不含敏感信息的短文字。"
        }
    }

    fun executeAction(action: CampusAction?) {
        panel = ""
        draft = ""
        busy = true
        turnStartedAt = System.currentTimeMillis()
        liveText = "正在读取当前屏幕…"
        pendingUser = ""
        liveReply = ""
        liveSteps = emptyList()
        prompt = null
        canStop = false
        stopping = false
        lastSummary = ""
        viewModelScope.launch {
            try {
                delay(400)
                val result = runCatching { CampusAccess.connected?.perform(action) }.getOrNull() ?: "服务不可用，请检查无障碍设置。"
                if (action == null) { save(lines + ChatLine("local", result)); panel = "chat" }
                else android.widget.Toast.makeText(getApplication(), result, android.widget.Toast.LENGTH_LONG).show()
            } finally { finishRun() }
        }
    }

    fun ask(text: String = draft) {
        if (!busy) {
            if (text != draft) clearPhoto()
            draft = text
            failure = ""
        }
        panel = "chat"
    }

    private val screenshotDir: File
        get() = File(getApplication<Application>().cacheDir, "xiaou-assist").canonicalFile

    /** 只清理小U自己缓存的临时截图；相册选来的 content:// 图片不属于应用，不删。 */
    private fun discardPhoto(uri: Uri?) {
        if (uri == null || uri.scheme != "file") return
        runCatching {
            val file = File(requireNotNull(uri.path)).canonicalFile
            if (file.parentFile == screenshotDir) file.delete()
        }
    }

    fun replacePhoto(uri: Uri?) {
        val old = photo
        if (old == uri) return
        photo = uri
        discardPhoto(old)
    }

    fun clearPhoto() = replacePhoto(null)

    fun attachScreenScreenshot(path: String) {
        runCatching {
            val directory = screenshotDir
            val file = File(path).canonicalFile
            require(file.parentFile == directory && file.isFile && file.length() in 1..3_000_000)
            replacePhoto(Uri.fromFile(file))
            draft = "请概括当前屏幕，说明需要注意的内容。"
            failure = ""
            panel = "chat"
        }.onFailure {
            // 过期或不合规的临时截图顺手删掉，避免一直留在缓存目录。
            runCatching {
                val file = File(path).canonicalFile
                if (file.parentFile == screenshotDir) file.delete()
            }
            clearPhoto()
            failure = "屏幕截图已过期或无效。请重新唤起系统助理，或手动选择截图。"
            panel = "chat"
        }
    }

    fun saveBall() {
        prefs.edit().putFloat("x", x).putFloat("y", y).putBoolean("visible", visible)
            .putInt("size", size).putBoolean("sharePrefs", sharePrefs).apply()
    }

    fun configure(next: ModelConfig) {
        if (busy) return
        if (next.provider != config.provider || next.base != config.base || next.key != config.key) {
            newContext()
            sharePrefs = false
            saveBall()
        }
        encrypted.edit().putString("provider", next.provider.name).putString("base", next.base)
            .putString("model", next.model).putString("key", next.key).apply()
        config = next
    }

    private fun newContext() {
        encrypted.edit().putLong("contextSince", System.currentTimeMillis()).apply()
        runCatching { agent.assistant.resetConversation(getApplication()) }
    }
    fun prune() {
        val recent = retained(lines, System.currentTimeMillis())
        if (recent.size != lines.size) save(recent)
    }
    private fun save(next: List<ChatLine>) {
        encrypted.edit().putString("history", Json.encodeToString(next)).apply()
        pendingUser = ""
        liveReply = ""
        lines = next
    }
    fun clear() { if (!busy) { save(emptyList()); newContext(); clearPhoto(); failure = ""; lastSummary = "" } }

    fun rememberPreference(text: String, editing: String? = null): String? {
        val clean = text.trim()
        if (clean.isBlank() || clean.length > memory.maxContent) return "请填写 1 到 200 个字。"
        if (memory.sensitiveHit(clean) != null) return "内容可能包含隐私，请移除证件号、密码或密钥。"
        val success = runCatching {
            if (editing == null) memory.addPreference(clean).isSuccess
            else memory.updateNote(editing, clean).isSuccess
        }.getOrDefault(false)
        return if (success) null else "保存失败，请检查空间或删除旧偏好再试。"
    }

    private fun local(question: String, graph: AppGraph): String? {
        val today = LocalDate.now()
        if (question.startsWith("记住")) {
            val note = question.drop(2).trimStart('，', '：', ':', ' ')
            rememberPreference(note)?.let { throw ChatProblem(it) }
            return "记住了。可在「我的 → 记忆管理」查看、修改或删除。"
        }
        val query = lessonQuery(question, today)
        if (query != null) {
            val table = graph.timetableStore.active
            val date = query.date
            val start = WeekMath.parseDate(table.semesterStart)
            if (table.courses.isEmpty() || start == null) return "请先在课表页手动添加课程并设置开学日期；需要自动导入可去「我的 → 设置 → 导入课表」。"
            val week = WeekMath.weekOf(date, start)
            if (week !in 1..table.totalWeeks) return "所查日期不在本学期内。请核对课表的开学日期。"
            val day = if (query.wholeWeek) null else date.dayOfWeek.value
            val detail = table.lessons(week, day).joinToString("\n") { "${it.course.name} · ${it.describe(table)}" }
            return "第 $week 周 · ${if (day == null) "全周" else "$date " + WeekMath.dayLabel(day)}\n${detail.ifEmpty { "没有排课" }}\n来源：本机${table.name} · $today"
        }
        if (question.contains("空教室")) return "打开「学堂 → 空教室」，选择楼栋、楼层、日期和节次。实时空位以查询结果为准，遇到 403 请切换校园网。\n来源：华农空教室插件 · $today"
        if (question.contains("公告")) return graph.announcementStore.announcements.value.take(3).joinToString("\n") { "${it.date} · ${it.title}（来源：通知中心）" }.ifEmpty { "暂无已缓存公告，请在通知中心刷新。" }
        return guides.firstOrNull { question.contains(it.title) || it.title == "宿舍报修" && question.contains("报修") }?.reply(personas.active()?.name, today)
    }

    private fun beginRun() {
        failure = ""
        busy = true
        liveText = ""
        pendingUser = ""
        liveReply = ""
        liveSteps = emptyList()
        prompt = null
        canStop = false
        stopping = false
        cancelRequested = false
        turnStartedAt = System.currentTimeMillis()
        lastSummary = ""
    }

    private fun finishRun() {
        busy = false
        liveText = ""
        pendingUser = ""
        liveReply = ""
        liveSteps = emptyList()
        prompt = null
        canStop = false
        stopping = false
        cancelRequested = false
        turnStartedAt = 0L
        activeConversation = null
    }

    /** 停止当前这一轮：交给引擎取消，轮询层会把这一轮收成“已停止”。 */
    fun cancel() {
        if (!busy || !canStop || stopping) return
        val conv = activeConversation ?: return
        stopping = true
        canStop = false
        prompt = null
        liveText = "正在停止…"
        runCatching { agent.assistant.cancel(getApplication(), conv) }
            .onFailure { failure = "停止没有送达，请再试一次。" }
    }

    fun send(graph: AppGraph) {
        if (busy || (draft.isBlank() && photo == null)) return
        prune()
        val q = draft.trim().ifBlank { "请解释这张图片。" }
        if (memory.sensitiveHit(q) != null) { failure = "检测到疑似敏感信息，请删去密码、证件号或密钥后再发送。"; return }
        val attachment = photo
        if (attachment == null && (q == "查看记忆" || q.contains("你记得什么"))) {
            draft = ""
            panel = "memory"
            return
        }
        val user = ChatLine("user", q)
        beginRun()
        pendingUser = q
        draft = ""
        if (attachment != null) photo = null
        viewModelScope.launch {
            var sent = false
            try {
                val direct = if (attachment == null) local(q, graph) else null
                if (direct != null) {
                    // A local answer (including timetable or memory) must never leak into a later request.
                    save(lines + user.copy(role = "localUser") + ChatLine("local", direct))
                } else {
                    val cfg = config
                    if (cfg.url() == null) throw ChatProblem("一般问答需要模型。请先在「模型设置」填写服务地址、模型名和密钥。")
                    if (attachment == null) {
                        // 文本任务走 Agent 端口（101 工具、手机自动化、语音与通话、终端沙箱），对话记录由引擎保存。
                        val app = getApplication<Application>()
                        val engine = agent.assistant
                        val conv = withContext(Dispatchers.IO) {
                            if (!engine.configureModel(app, cfg.base, cfg.model, cfg.key, vision = cfg.provider == Provider.GEMINI, protocol = cfg.provider.name))
                                throw ChatProblem("小U 的模型配置没同步上，请到「模型设置」重新保存一次。")
                            engine.conversation(app) ?: throw ChatProblem("小U 引擎还没准备好，请重启应用后再试。")
                        }
                        val before = withContext(Dispatchers.IO) { engine.replies(app, conv).size }
                        activeConversation = conv
                        if (!withContext(Dispatchers.IO) { engine.send(app, conv, q) })
                            throw ChatProblem("小U 任务服务没有启动成功，请重试。")
                        if (busy) canStop = true
                        val turn = withContext(Dispatchers.IO) {
                            val deadline = System.currentTimeMillis() + 15 * 60 * 1000L
                            var idle = 0
                            while (System.currentTimeMillis() < deadline) {
                                val live = engine.progress(app, conv)
                                withContext(Dispatchers.Main.immediate) {
                                    if (busy) {
                                        liveText = live.text
                                        liveReply = live.streaming
                                        prompt = live.prompt
                                        liveSteps = live.steps
                                    }
                                }
                                val turns = engine.replies(app, conv)
                                if (turns.size > before) return@withContext turns.last()
                                if (cancelRequested && !engine.running(app, conv)) {
                                    return@withContext com.openschedule.agent.AgentReply("cancelled", "已停止。")
                                }
                                if (engine.running(app, conv)) idle = 0 else idle++
                                // 80ms 轮询让流式回答逐字蹦；连续 12 秒没有响应才判超时。
                                if (idle >= 150) throw ChatProblem("小U 任务服务没有响应，请稍后重试。")
                                delay(80)
                            }
                            throw ChatProblem("这一轮处理超过 15 分钟，请稍后重试。")
                        }
                        val stopped = cancelRequested || turn.status == "cancelled"
                        val answer = when {
                            stopped -> "已停止。"
                            turn.outcome.isNotBlank() -> turn.outcome
                            turn.status == "failed" -> "这次没办成，稍后再试。"
                            else -> "已完成。"
                        }
                        if (!stopped && turn.status != "failed") {
                            lastSummary = agentDoneSummary(liveSteps.size, ((System.currentTimeMillis() - turnStartedAt) / 1000).coerceAtLeast(1))
                        }
                        save(lines + user + ChatLine("assistant", answer))
                    } else {
                        val since = encrypted.getLong("contextSince", 0L)
                        val previous = lines.filter { it.at >= since && it.role in listOf("user", "assistant") }.takeLast(10).dropWhile { it.role != "user" }
                        val appContext = withContext(Dispatchers.IO) {
                            runCatching { XiaouAppContext.build(getApplication(), graph, q) }.getOrDefault("")
                        }
                        val prompt = buildString {
                            append(xiaouAssistantRules())
                            personas.active()?.let { append("\n回复风格：" + personas.compilePrompt(it)) }
                            if (appContext.isNotBlank()) append("\n\n小U App 内部信息（从本机实时读取，回答课表、通知、资料库、雨课堂课件、当前页面等问题时以此为准）：\n").append(appContext)
                        }
                        liveText = "正在分析图片并生成回答…"
                        val answer = withContext(Dispatchers.IO) {
                            AssistantApi.reply(cfg, prompt, previous + user, attachment.let { imageData(getApplication(), it) })
                        }
                        save(lines + user + ChatLine("assistant", answer))
                    }
                }
                sent = true
            } catch (e: CancellationException) { throw e }
            catch (e: ChatProblem) {
                failure = e.reason
                if (!sent && draft.isBlank()) draft = q
                if (!sent && attachment != null && photo == null) photo = attachment
            } catch (_: Exception) {
                failure = "无法处理本次请求，请检查图片和本机存储后重试。"
                if (!sent && draft.isBlank()) draft = q
                if (!sent && attachment != null && photo == null) photo = attachment
            } finally {
                // 已发出（无论成功或本地回答）后临时截图不再需要；失败时保留，方便用户直接重试。
                if (sent) discardPhoto(attachment)
                finishRun()
            }
        }
    }

    /** 语音通话里的一轮：复用 Mika Agent 工具链，结束后把这一轮记进同一条对话。 */
    suspend fun voiceTurn(text: String, graph: AppGraph): String {
        val q = text.trim()
        if (q.isEmpty()) return ""
        if (busy) return "上一件事还在处理，等一下再说。"
        if (memory.sensitiveHit(q) != null) return "这句话可能包含隐私信息，我不能发送。"
        beginRun()
        val user = ChatLine("user", q)
        try {
            val direct = local(q, graph)
            if (direct != null) {
                save(lines + user.copy(role = "localUser") + ChatLine("local", direct))
                return direct
            }
            val cfg = config
            if (cfg.url() == null) return "请先在模型设置里填写服务地址、模型名和密钥。"
            val app = getApplication<Application>()
            val engine = agent.assistant
            val conv = withContext(Dispatchers.IO) {
                if (!engine.configureModel(app, cfg.base, cfg.model, cfg.key, vision = cfg.provider == Provider.GEMINI, protocol = cfg.provider.name))
                    throw ChatProblem("模型配置没同步上，请到模型设置重新保存一次。")
                engine.conversation(app) ?: throw ChatProblem("小U 引擎还没准备好，请重启应用后再试。")
            }
            val before = withContext(Dispatchers.IO) { engine.replies(app, conv).size }
            activeConversation = conv
            if (!withContext(Dispatchers.IO) { engine.send(app, conv, q, spoken = true) })
                throw ChatProblem("小U 任务服务没有启动成功，请重试。")
            if (busy) canStop = true
            val turn = withContext(Dispatchers.IO) {
                val deadline = System.currentTimeMillis() + 15 * 60 * 1000L
                var idle = 0
                while (System.currentTimeMillis() < deadline) {
                    val live = engine.progress(app, conv)
                    withContext(Dispatchers.Main.immediate) {
                        if (busy) { liveText = live.text; prompt = live.prompt; liveSteps = live.steps }
                    }
                    val turns = engine.replies(app, conv)
                    if (turns.size > before) return@withContext turns.last()
                    if (cancelRequested && !engine.running(app, conv)) {
                        return@withContext com.openschedule.agent.AgentReply("cancelled", "已停止。")
                    }
                    if (engine.running(app, conv)) idle = 0 else idle++
                    if (idle >= 24) throw ChatProblem("小U 任务服务没有响应，请稍后重试。")
                    delay(500)
                }
                throw ChatProblem("这一轮处理超过 15 分钟，请稍后重试。")
            }
            val stopped = cancelRequested || turn.status == "cancelled"
            val answer = when {
                stopped -> "已停止。"
                turn.outcome.isNotBlank() -> turn.outcome
                turn.status == "failed" -> "这次没办成，换个说法再试试。"
                else -> "已完成。"
            }
            if (!stopped && turn.status != "failed") {
                lastSummary = agentDoneSummary(liveSteps.size, ((System.currentTimeMillis() - turnStartedAt) / 1000).coerceAtLeast(1))
            }
            save(lines + user + ChatLine("assistant", answer))
            return answer
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChatProblem) {
            return e.reason
        } catch (_: Exception) {
            return "刚才处理失败了，请检查网络后再试。"
        } finally {
            finishRun()
        }
    }

    fun confirmPrompt(choice: AgentConfirmChoice) {
        val conv = activeConversation ?: return
        prompt = null
        liveText = if (choice == AgentConfirmChoice.DECLINE) "已拒绝，继续处理…" else "已同意，继续处理…"
        runCatching { agent.assistant.confirm(getApplication(), conv, choice) }
            .onFailure { failure = "确认没有送达，请重试。" }
    }

    fun answerPrompt(text: String) {
        val conv = activeConversation ?: return
        val answer = text.trim()
        if (answer.isEmpty()) return
        prompt = null
        draft = ""
        liveText = "已收到回答，继续处理…"
        runCatching { agent.assistant.answer(getApplication(), conv, answer) }
            .onFailure { failure = "回答没有送达，请重试。" }
    }

    fun resumePrompt() {
        val conv = activeConversation ?: return
        prompt = null
        liveText = "继续处理…"
        runCatching { agent.assistant.resume(getApplication(), conv) }
    }

    fun finishTakeoverPrompt(skip: Boolean) {
        val conv = activeConversation ?: return
        prompt = null
        liveText = if (skip) "已跳过，继续处理…" else "已交回，继续处理…"
        runCatching { agent.assistant.finishTakeover(getApplication(), conv, skip) }
    }
}

internal fun formatAgentElapsed(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s < 60) "$s 秒" else "%d:%02d".format(s / 60, s % 60)
}

internal fun agentDoneSummary(steps: Int, seconds: Long): String = buildString {
    append("已完成")
    if (steps > 0) append(" · $steps 步")
    append(" · 用时 ")
    append(formatAgentElapsed(seconds))
}

private fun imageData(context: Context, uri: Uri): String {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        val factor = maxOf(info.size.width, info.size.height) / 1280.0
        if (factor > 1) decoder.setTargetSize((info.size.width / factor).toInt().coerceAtLeast(1), (info.size.height / factor).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    return try {
        val stream = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream))
        Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    } finally { bitmap.recycle() }
}
