package com.openschedule.agent

import android.content.Context

/** Agent 一轮回复的最小视图：状态用于识别失败，正文用于展示。 */
data class AgentReply(val status: String, val outcome: String)

interface AgentAssistant {
    /** [protocol] 是模型协议（openai / claude / gemini），用于自定义中转地址时也能选对适配器。 */
    fun configureModel(context: Context, baseUrl: String, model: String, apiKey: String, vision: Boolean = false, protocol: String = "openai"): Boolean
    fun conversation(context: Context): String?
    /** 清空引擎里的当前对话，下一轮从新对话开始（界面清空对话、切换模型配置时调用）。 */
    fun resetConversation(context: Context) = Unit
    fun send(context: Context, conversationId: String, text: String): Boolean
    fun running(context: Context, conversationId: String): Boolean
    fun replies(context: Context, conversationId: String): List<AgentReply>
    fun cancel(context: Context, conversationId: String)

    /** 任务进行中的实时一句话与等待中的交互（确认 / 提问 / 接管）。 */
    fun progress(context: Context, conversationId: String): AgentProgress = AgentProgress()
    fun confirm(context: Context, conversationId: String, choice: AgentConfirmChoice) = Unit
    fun answer(context: Context, conversationId: String, text: String) = Unit
    fun resume(context: Context, conversationId: String) = Unit
    fun finishTakeover(context: Context, conversationId: String, skip: Boolean) = Unit

    /** 安装宿主 App 的实时内部信息读取器（每次前台问模型前按用户原话取一次）。 */
    fun installAppContext(provider: (suspend (String) -> String?)?) = Unit

    /** 安装宿主 App 的固定系统规则（校园助手身份、来源与日期要求等），文本与语音前台每轮生效。 */
    fun installPromptRules(provider: (() -> String?)?) = Unit
}