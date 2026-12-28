package com.openschedule.agent

import kotlinx.coroutines.flow.StateFlow

/** 一套回复风格的界面视图。 */
data class PersonaProfile(
    val id: String,
    val name: String,
    val description: String = "",
    val prompt: String = "",
    val revision: Int = 1,
)

interface AgentPersona {
    val personas: StateFlow<List<PersonaProfile>>
    val activeId: StateFlow<String?>
    fun active(): PersonaProfile?
    fun get(id: String?): PersonaProfile?
    fun setActive(id: String?): Boolean
    fun add(name: String, description: String, prompt: String): Result<PersonaProfile>
    fun update(profile: PersonaProfile): Result<PersonaProfile>

    /** 把正文编译成可直接拼进提示词的一段风格说明。 */
    fun compilePrompt(profile: PersonaProfile): String
}