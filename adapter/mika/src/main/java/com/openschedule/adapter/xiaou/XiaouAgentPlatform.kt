package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentAssistant
import com.openschedule.agent.AgentMemory
import com.openschedule.agent.AgentPersona
import com.openschedule.agent.AgentPlatform
import com.openschedule.agent.AgentVoice
import com.openschedule.agent.AutomationAccess
import com.openschedule.agent.DefaultAssistantRole
import com.openschedule.agent.DeviceAccess
import com.openschedule.agent.SkillTeaching

/** 基于 Mika 引擎的端口实现；各部件按需创建，进程内由 [XiaouPlatform.create] 各建一份。 */
class XiaouAgentPlatform(context: Context) : AgentPlatform {
    private val appContext = context.applicationContext
    override val assistant: AgentAssistant by lazy { XiaouAssistant() }
    override val persona: AgentPersona by lazy { XiaouPersona(appContext) }
    override val memory: AgentMemory by lazy { XiaouMemory(appContext) }
    override val automation: AutomationAccess by lazy { XiaouAutomation(appContext) }
    override val assistantRole: DefaultAssistantRole = XiaouAssistantRole
    override val device: DeviceAccess = XiaouDeviceAccess
    override val skills: SkillTeaching by lazy { XiaouSkillTeaching(appContext) }
    override val voice: AgentVoice by lazy { XiaouVoice(appContext) }
}

/** 适配器唯一入口：给宿主 Application 构造一套端口实现。 */
object XiaouPlatform {
    fun create(context: Context): AgentPlatform = XiaouAgentPlatform(context)
}