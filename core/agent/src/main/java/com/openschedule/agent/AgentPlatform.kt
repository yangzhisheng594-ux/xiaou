package com.openschedule.agent

import android.content.Context

/**
 * 小U 助手能力的端口集合。应用层只依赖这一套接口，不接触具体引擎实现；
 * 具体引擎（Mika、或以后替换的其它实现）由 adapter 模块在进程启动时安装。
 */
interface AgentPlatform {
    val assistant: AgentAssistant
    val persona: AgentPersona
    val memory: AgentMemory
    val automation: AutomationAccess
    val assistantRole: DefaultAssistantRole
    val device: DeviceAccess
    val skills: SkillTeaching
    val voice: AgentVoice
}

/** 运行时唯一实例的注册处：宿主 Application 启动时安装，其它模块按需取用。 */
object AgentHost {
    @Volatile
    private var installed: AgentPlatform? = null

    fun install(platform: AgentPlatform) {
        installed = platform
    }

    fun of(context: Context): AgentPlatform =
        installed ?: error("AgentPlatform 尚未安装，请检查 Application.onCreate")
}