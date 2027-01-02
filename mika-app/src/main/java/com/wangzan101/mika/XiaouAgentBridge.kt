package com.wangzan101.mika

import android.content.Context
import com.wangzan101.mika.chat.ui.deskActionSteps
import com.wangzan101.mika.core.action.ConfirmChoice
import com.wangzan101.mika.core.agent.DeskTurn
import com.wangzan101.mika.core.agent.TaskState
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.frontdesk.DeskTurnSink
import com.wangzan101.mika.frontdesk.textDeskBrain
import com.wangzan101.mika.settings.ProviderConfig
import com.wangzan101.mika.settings.connect
import com.wangzan101.mika.task.ConfirmationCopy
import com.wangzan101.mika.task.ConfirmationNotifier
import com.wangzan101.mika.task.TaskRun
import com.wangzan101.mika.task.TaskService
import com.wangzan101.mika.ui.ToolLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 把小U 自写的聊天面板接到 Mika 的 Agent 运行时上：
 * 文本聊天走 Mika 聊天页同一条「前台」链路（textDeskBrain + DeskTurns），能直接答就直接完整回答，
 * 要办事再由前台派给 TaskService 的后台任务；对话记录落到 Mika 的 ConversationStore，小U 界面只负责展示。
 * 放在 mika-app 模块内，才能访问模块 internal 的对话与接口。
 */
object XiaouAgentBridge {
    private const val PREFS = "xiaou_agent_bridge"
    private const val KEY_CONVERSATION = "conversation"
    private val toolLabels by lazy { ToolLabels() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lives = ConcurrentHashMap<String, LiveTurn>()

    @Volatile private var rulesProvider: (() -> String?)? = null

    /** 小U 安装自己的 App 内部信息读取器（每轮前台调用模型前实时取一次）。 */
    fun installAppContext(provider: (suspend (String) -> String?)?) {
        XiaouAppContextFeed.provider = provider
    }

    /** 小U 安装校园助手的固定系统规则（身份、来源与日期要求）。 */
    fun installPromptRules(provider: (() -> String?)?) {
        rulesProvider = provider
    }

    /** 给小U 前台用的人格层追加的宿主规则；没装或读取失败时为 null。 */
    internal fun promptRules(): String? =
        runCatching { rulesProvider?.invoke() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 小U 面板固定用这一条对话，重启后接着用。 */
    fun conversation(context: Context): String? {
        val a = app(context) ?: return null
        val prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_CONVERSATION, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = a.conversations.newConversation()
        prefs.edit().putString(KEY_CONVERSATION, id).apply()
        return id
    }

    /** 把 xiaou 模型设置里填的地址/模型/密钥同步成 Mika 的主模型，Agent 才有模型可用。 */
    fun configureModel(
        context: Context,
        baseUrl: String,
        model: String,
        apiKey: String,
        vision: Boolean = false,
        protocol: String = "openai",
    ): Boolean {
        val a = app(context) ?: return false
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || model.isBlank() || apiKey.isBlank()) return false
        val kind = providerKind(protocol, base)
        val store = a.providers
        val provider = store.connect(
            name = "小U",
            kind = kind,
            baseUrl = base,
            apiKey = apiKey,
            models = emptyList(),
            verified = emptySet(),
            typed = setOf(model),
            untested = true,
        )
        val caps = Capabilities(toolCalls = true, vision = vision, contextTokens = 64_000, reasoning = false)
        return store.use(ModelRole.Main, provider.id, model, caps)
    }

    /** 以小U 设置里选的协议为准；旧调用方没传协议时才按地址猜。 */
    internal fun providerKind(protocol: String, baseUrl: String): ProviderConfig.Kind = when (protocol.trim().lowercase()) {
        "claude", "anthropic" -> ProviderConfig.Kind.Anthropic
        "gemini" -> ProviderConfig.Kind.Gemini
        "openai" -> ProviderConfig.Kind.OpenAiCompat
        else -> when {
            baseUrl.contains("anthropic.com", ignoreCase = true) -> ProviderConfig.Kind.Anthropic
            baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) -> ProviderConfig.Kind.Gemini
            else -> ProviderConfig.Kind.OpenAiCompat
        }
    }

    /** 清空小U 当前这条前台对话：丢掉旧对话编号并删除旧记录，下一轮从全新上下文开始。 */
    fun resetConversation(context: Context) {
        val a = app(context) ?: return
        val prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getString(KEY_CONVERSATION, null)
        prefs.edit().remove(KEY_CONVERSATION).apply()
        if (!old.isNullOrBlank()) {
            lives.remove(old)
            runCatching { a.conversations.delete(old) }
        }
    }

    fun turns(context: Context, conversationId: String): List<Turn> {
        val a = app(context) ?: return emptyList()
        val raw = a.conversations.turns(conversationId)
        observe(a, conversationId, raw)
        return visible(raw)
    }

    fun running(context: Context, conversationId: String): Boolean {
        val a = app(context) ?: return false
        if (a.taskState.run(conversationId) != null) return true
        val raw = a.conversations.turns(conversationId)
        val live = observe(a, conversationId, raw) ?: return false
        if (live.cancelled) return false
        if (live.job?.isActive == true) return true
        return live.dispatched.isNotEmpty() && !live.reportSeen
    }

    /** 交给 Mika 的前台回话；需要办事时前台自己派给任务服务，结果稍后以 Turn 出现在 turns() 里。 */
    fun send(context: Context, conversationId: String, text: String): Boolean {
        val a = app(context) ?: return false
        val brain = runCatching {
            textDeskBrain(a, conversationId, a.conversations.runMainChoice(conversationId))
        }.getOrNull() ?: return false
        val line = runCatching { a.deskTurns.line(conversationId) }.getOrNull() ?: return false
        val baseline = runCatching { a.conversations.turns(conversationId).size }.getOrDefault(0)
        val live = LiveTurn(baseline)
        lives[conversationId] = live
        val startedAt = System.currentTimeMillis()
        val runId = DeskTurn.RUN_PREFIX + UUID.randomUUID().toString()
        runCatching { line.remember(text) }
        val job = scope.launch {
            try {
                line.queue.withLock {
                    line.reply(brain, text, runId, startedAt, object : DeskTurnSink {
                        override suspend fun said(now: String) { live.streaming = now }
                    })
                }
            } catch (e: CancellationException) {
                live.cancelled = true
                throw e
            } catch (_: Exception) {
                // DeskLine.reply 自己会把模型错误写进 Turn(note)；这里是兜底异常，轮询超时后会提示重试。
            }
        }
        live.job = job
        return true
    }

    fun cancel(context: Context, conversationId: String) {
        val a = app(context) ?: return
        val raw = a.conversations.turns(conversationId)
        val live = observe(a, conversationId, raw)
        if (live != null) {
            live.cancelled = true
            live.job?.cancel()
            live.dispatched.forEach { taskId ->
                runCatching { a.desks.existing(conversationId)?.cancel(taskId) }
                runCatching { a.taskState.run(taskId)?.let { TaskService.cancel(a, it.key) } }
            }
        }
        runCatching { a.taskState.run(conversationId)?.let { TaskService.cancel(a, it.key) } }
    }

    /** 当前任务在做什么，以及是否停在等用户确认/回答/接管。 */
    fun progress(context: Context, conversationId: String): XiaouProgress {
        val a = app(context) ?: return XiaouProgress()
        val raw = a.conversations.turns(conversationId)
        val live = observe(a, conversationId, raw)
        val childRun = live?.dispatched?.firstNotNullOfOrNull { a.taskState.run(it) }
        val run = a.taskState.run(conversationId) ?: childRun
        if (run != null) return progressOf(a, run)
        if (live == null || !running(context, conversationId)) return XiaouProgress()
        val said = live.streaming.trim().lineSequence().lastOrNull { it.isNotBlank() }?.take(80)
        val text = when {
            live.dispatched.isNotEmpty() -> "正在处理…"
            !said.isNullOrBlank() -> "正在回复：$said"
            else -> "正在思考…"
        }
        return XiaouProgress(running = true, text = text)
    }

    private fun progressOf(a: MikaApp, run: TaskRun): XiaouProgress {
        val state = run.state.value
        val running = state is TaskState.Running || state is TaskState.Held || state is TaskState.WaitingInput ||
            state is TaskState.WaitingConfirmation || state is TaskState.WaitingTakeover
        val text = when (state) {
            is TaskState.Running -> state.narration?.takeIf { it.isNotBlank() }
                ?: state.reason?.takeIf { it.isNotBlank() }
                ?: state.note.takeIf { it.isNotBlank() } ?: "正在处理…"
            is TaskState.Held -> state.reason.why.ifBlank { "等待条件满足…" }
            is TaskState.WaitingInput -> "等你回答"
            is TaskState.WaitingConfirmation -> "等你确认"
            is TaskState.WaitingTakeover -> "等你处理"
            else -> ""
        }
        var kind: String? = null
        var detail = ""
        var options: List<String> = emptyList()
        var taskWide = false
        when (state) {
            is TaskState.WaitingConfirmation -> {
                val r = state.request
                val appName = ConfirmationNotifier.appLabel(a, r.app)
                kind = "confirm"
                detail = ConfirmationCopy.detail(r, appName)
                taskWide = state.taskWide
            }
            is TaskState.WaitingInput -> {
                kind = "input"
                detail = state.prompt
                options = state.options.orEmpty()
            }
            is TaskState.WaitingTakeover -> {
                kind = "takeover"
                detail = run.takeoverMessage(state) ?: state.message
            }
            else -> Unit
        }
        val steps = runCatching {
            deskActionSteps(run.activities.value, toolLabels::label) { pkg -> ConfirmationNotifier.appLabel(a, pkg) }
                .map { it.text }
        }.getOrDefault(emptyList())
        return XiaouProgress(running, text, kind, detail, options, taskWide, steps)
    }

    fun confirm(context: Context, conversationId: String, choice: String) {
        val a = app(context) ?: return
        val run = activeRun(a, conversationId) ?: return
        val waiting = run.state.value as? TaskState.WaitingConfirmation ?: return
        val mapped = when (choice) {
            "TASK" -> ConfirmChoice.Task
            "DECLINE" -> ConfirmChoice.Deny
            else -> ConfirmChoice.Once
        }
        run.confirm(mapped, ConfirmationNotifier.requestKey(waiting))
    }

    fun answer(context: Context, conversationId: String, text: String) {
        val a = app(context) ?: return
        val run = activeRun(a, conversationId) ?: return
        run.answer(text.trim()) { }
    }

    fun resume(context: Context, conversationId: String) {
        val a = app(context) ?: return
        activeRun(a, conversationId)?.resume()
    }

    fun finishTakeover(context: Context, conversationId: String, skip: Boolean) {
        val a = app(context) ?: return
        val run = activeRun(a, conversationId) ?: return
        if (skip) run.skip(null) else run.finishedMyself(null)
    }

    private fun activeRun(a: MikaApp, conversationId: String): TaskRun? {
        a.taskState.run(conversationId)?.let { return it }
        val live = observe(a, conversationId, a.conversations.turns(conversationId)) ?: return null
        return live.dispatched.firstNotNullOfOrNull { a.taskState.run(it) }
    }

    /** 前台派了任务的「我查一下」先不露给小U 面板，等任务汇报那一行出来再作为这一轮的最终回复。 */
    private fun visible(raw: List<Turn>): List<Turn> = raw.mapNotNull { turn ->
        if (turn.status == DeskTurn.STATUS && turn.deskTasks.isNotEmpty()) return@mapNotNull null
        if (turn.status == DeskTurn.STATUS && turn.outcome.isBlank() && !turn.note.isNullOrBlank()) {
            turn.copy(status = "failed", outcome = turn.note.orEmpty())
        } else turn
    }

    private fun observe(a: MikaApp, conversationId: String, raw: List<Turn>): LiveTurn? {
        val live = lives[conversationId] ?: return null
        val fresh = raw.drop(live.rawBaseline)
        var dispatched = live.dispatched
        var reportSeen = live.reportSeen
        for (turn in fresh) {
            if (turn.status == DeskTurn.STATUS && turn.deskTasks.isNotEmpty()) dispatched = turn.deskTasks
            if (turn.status == DeskTurn.REPORT_STATUS) reportSeen = true
        }
        live.dispatched = dispatched
        live.reportSeen = reportSeen
        return live
    }

    private fun app(context: Context): MikaApp? = context.applicationContext as? MikaApp

    private class LiveTurn(val rawBaseline: Int) {
        @Volatile var job: Job? = null
        @Volatile var streaming: String = ""
        @Volatile var dispatched: List<String> = emptyList()
        @Volatile var reportSeen: Boolean = false
        @Volatile var cancelled: Boolean = false
    }

    /** 给适配层用的纯数据快照，不让 mika-app 反向依赖业务端口。 */
    data class XiaouProgress(
        val running: Boolean = false,
        val text: String = "",
        val promptKind: String? = null,
        val detail: String = "",
        val options: List<String> = emptyList(),
        val taskWide: Boolean = false,
        val steps: List<String> = emptyList(),
    )
}
