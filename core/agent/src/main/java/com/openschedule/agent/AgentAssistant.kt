package com.openschedule.agent

import android.content.Context

/** Agent 一轮回复的最小视图：状态用于识别失败，正文用于展示。 */
data class AgentReply(val status: String, val outcome: String)

interface AgentAssistant {
    fun configureModel(context: Context, baseUrl: String, model: String, apiKey: String, vision: Boolean = false): Boolean
    fun conversation(context: Context): String?
    fun send(context: Context, conversationId: String, text: String): Boolean
    fun running(context: Context, conversationId: String): Boolean
    fun replies(context: Context, conversationId: String): List<AgentReply>
    fun cancel(context: Context, conversationId: String)
}