package com.openschedule.adapter.mika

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

/** 基于 Mika 引擎的端口实现；各部件按需创建，进程内由 [MikaPlatform.create] 各建一份。 */
class MikaAgentPlatform(context: Context) : AgentPlatform {
    private val appContext = context.applicationContext
    override val assistant: AgentAssistant by lazy { MikaAssistant() }
    override val persona: AgentPersona by lazy { MikaPersona(appContext) }
    override val memory: AgentMemory by lazy { MikaMemory(appContext) }
    override val automation: AutomationAccess by lazy { MikaAutomation(appContext) }
    override val assistantRole: DefaultAssistantRole = MikaAssistantRole
    override val device: DeviceAccess = MikaDeviceAccess
    override val skills: SkillTeaching by lazy { MikaSkillTeaching(appContext) }
    override val voice: AgentVoice by lazy { MikaVoice(appContext) }
}

/** 适配器唯一入口：给宿主 Application 构造一套端口实现。 */
object MikaPlatform {
    fun create(context: Context): AgentPlatform = MikaAgentPlatform(context)
}