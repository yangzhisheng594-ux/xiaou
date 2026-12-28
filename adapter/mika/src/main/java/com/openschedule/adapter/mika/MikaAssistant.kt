package com.openschedule.adapter.mika

import android.content.Context
import com.openschedule.agent.AgentAssistant
import com.openschedule.agent.AgentReply
import com.wangzan101.mika.XiaouAgentBridge

class MikaAssistant : AgentAssistant {
    override fun configureModel(context: Context, baseUrl: String, model: String, apiKey: String, vision: Boolean): Boolean =
        XiaouAgentBridge.configureModel(context, baseUrl, model, apiKey, vision)

    override fun conversation(context: Context): String? = XiaouAgentBridge.conversation(context)

    override fun send(context: Context, conversationId: String, text: String): Boolean =
        XiaouAgentBridge.send(context, conversationId, text)

    override fun running(context: Context, conversationId: String): Boolean =
        XiaouAgentBridge.running(context, conversationId)

    override fun replies(context: Context, conversationId: String): List<AgentReply> =
        XiaouAgentBridge.turns(context, conversationId).map { AgentReply(it.status, it.outcome) }

    override fun cancel(context: Context, conversationId: String) =
        XiaouAgentBridge.cancel(context, conversationId)
}