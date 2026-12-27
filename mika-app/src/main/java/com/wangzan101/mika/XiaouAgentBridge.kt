package com.wangzan101.mika

import android.content.Context
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.settings.ProviderConfig
import com.wangzan101.mika.settings.connect
import com.wangzan101.mika.task.TaskService

/**
 * 把小U 自写的聊天面板接到 Mika 的 Agent 运行时上：
 * 任务仍由 Mika 的 TaskService 跑（101 个工具、手机自动化、语音与通话、终端沙箱都在里面），
 * 对话记录落到 Mika 的 ConversationStore，小U 自己的界面只负责展示。
 * 放在 mika-app 模块内，才能访问模块 internal 的任务状态与接口。
 */
object XiaouAgentBridge {
    private const val PREFS = "xiaou_agent_bridge"
    private const val KEY_CONVERSATION = "conversation"

    private fun app(context: Context): MikaApp? = context.applicationContext as? MikaApp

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
    fun configureModel(context: Context, baseUrl: String, model: String, apiKey: String, vision: Boolean = false): Boolean {
        val a = app(context) ?: return false
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || model.isBlank() || apiKey.isBlank()) return false
        val kind = when {
            base.contains("anthropic.com") -> ProviderConfig.Kind.Anthropic
            base.contains("generativelanguage.googleapis.com") -> ProviderConfig.Kind.Gemini
            else -> ProviderConfig.Kind.OpenAiCompat
        }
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

    fun turns(context: Context, conversationId: String): List<Turn> =
        app(context)?.conversations?.turns(conversationId).orEmpty()

    fun running(context: Context, conversationId: String): Boolean {
        val a = app(context) ?: return false
        return a.taskState.run(conversationId) != null
    }

    /** 交给 Mika 的任务服务开始干；结果稍后以 Turn 出现在 turns() 里。 */
    fun send(context: Context, conversationId: String, text: String): Boolean {
        val a = app(context) ?: return false
        return runCatching {
            TaskService.start(a, text, conversationId)
            true
        }.getOrDefault(false)
    }

    fun cancel(context: Context, conversationId: String) {
        val a = app(context) ?: return
        runCatching { TaskService.cancel(a, a.taskState.run(conversationId)?.key) }
    }
}