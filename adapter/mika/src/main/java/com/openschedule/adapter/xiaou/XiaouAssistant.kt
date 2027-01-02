package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentAssistant
import com.openschedule.agent.AgentConfirmChoice
import com.openschedule.agent.AgentProgress
import com.openschedule.agent.AgentPrompt
import com.openschedule.agent.AgentReply
import com.wangzan101.mika.XiaouAgentBridge

class XiaouAssistant : AgentAssistant {
    override fun configureModel(context: Context, baseUrl: String, model: String, apiKey: String, vision: Boolean, protocol: String): Boolean =
        XiaouAgentBridge.configureModel(context, baseUrl, model, apiKey, vision, protocol)

    override fun conversation(context: Context): String? = XiaouAgentBridge.conversation(context)

    override fun resetConversation(context: Context) = XiaouAgentBridge.resetConversation(context)

    override fun send(context: Context, conversationId: String, text: String): Boolean =
        XiaouAgentBridge.send(context, conversationId, text)

    override fun running(context: Context, conversationId: String): Boolean =
        XiaouAgentBridge.running(context, conversationId)

    override fun replies(context: Context, conversationId: String): List<AgentReply> =
        XiaouAgentBridge.turns(context, conversationId).map { AgentReply(it.status, it.outcome) }

    override fun cancel(context: Context, conversationId: String) =
        XiaouAgentBridge.cancel(context, conversationId)

    override fun progress(context: Context, conversationId: String): AgentProgress {
        val p = XiaouAgentBridge.progress(context, conversationId)
        val prompt = when (p.promptKind) {
            "confirm" -> AgentPrompt.Confirm(p.detail, p.taskWide)
            "input" -> AgentPrompt.Input(p.detail, p.options)
            "takeover" -> AgentPrompt.Takeover(p.detail)
            else -> null
        }
        return AgentProgress(p.running, p.text, prompt, p.steps)
    }

    override fun confirm(context: Context, conversationId: String, choice: AgentConfirmChoice) =
        XiaouAgentBridge.confirm(context, conversationId, choice.name)

    override fun answer(context: Context, conversationId: String, text: String) =
        XiaouAgentBridge.answer(context, conversationId, text)

    override fun resume(context: Context, conversationId: String) =
        XiaouAgentBridge.resume(context, conversationId)

    override fun finishTakeover(context: Context, conversationId: String, skip: Boolean) =
        XiaouAgentBridge.finishTakeover(context, conversationId, skip)

    override fun installAppContext(provider: (suspend (String) -> String?)?) =
        XiaouAgentBridge.installAppContext(provider)

    override fun installPromptRules(provider: (() -> String?)?) =
        XiaouAgentBridge.installPromptRules(provider)
}