package com.openschedule.agent

import android.content.Context
import kotlinx.coroutines.flow.Flow

/** 一次任务当前给界面看的实时状态：进行中的一句话、已经做过的步骤，或正在等用户回答/确认/接管。 */
data class AgentProgress(
    val running: Boolean = false,
    val text: String = "",
    val prompt: AgentPrompt? = null,
    val steps: List<String> = emptyList(),
    /** 前台正在说出的回答原文（累计），界面按流式气泡逐字展示。 */
    val streaming: String = "",
)

sealed interface AgentPrompt {
    /** [detail] 已经包含操作对象、内容、金额等说明，界面直接展示。 */
    data class Confirm(val detail: String, val taskWide: Boolean = false) : AgentPrompt
    data class Input(val prompt: String, val options: List<String> = emptyList()) : AgentPrompt
    data class Takeover(val detail: String) : AgentPrompt
}

enum class AgentConfirmChoice { ONCE, TASK, DECLINE }

/** 语音输入端口：底层引擎由适配器提供，界面只收文字/状态事件。 */
data class AgentVoiceEvent(
    val kind: String,
    val text: String = "",
    val stable: String = "",
    val tail: String = "",
    val reason: String = "",
)

interface AgentVoiceSession {
    val events: Flow<AgentVoiceEvent>
    fun release()
    fun cancel()
}

interface AgentVoice {
    fun available(context: Context): Boolean
    fun start(context: Context, language: String = "zh-CN"): AgentVoiceSession
}