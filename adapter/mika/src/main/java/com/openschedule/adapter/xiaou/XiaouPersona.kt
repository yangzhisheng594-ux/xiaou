package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentPersona
import com.openschedule.agent.PersonaProfile
import com.wangzan101.mika.core.prompt.PersonaPrompt
import com.wangzan101.mika.core.prompt.PersonaStyle
import com.wangzan101.mika.settings.Persona
import com.wangzan101.mika.settings.PersonaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File

class XiaouPersona(context: Context) : AgentPersona {
    private val store = PersonaStore(File(context.filesDir, "persona").apply { mkdirs() })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val personas: StateFlow<List<PersonaProfile>> =
        store.personas.map { list -> list.map(::profile) }
            .stateIn(scope, SharingStarted.Eagerly, store.personas.value.map(::profile))

    override val activeId: StateFlow<String?> = store.activeId

    override fun active(): PersonaProfile? = store.active()?.let(::profile)

    override fun get(id: String?): PersonaProfile? = store.get(id)?.let(::profile)

    override fun setActive(id: String?): Boolean = store.setActive(id)

    override fun add(name: String, description: String, prompt: String): Result<PersonaProfile> =
        store.add(name, description, prompt).map(::profile)

    override fun update(profile: PersonaProfile): Result<PersonaProfile> {
        val base = store.get(profile.id) ?: return Result.failure(IllegalArgumentException("persona not found"))
        return store.update(base.copy(name = profile.name, description = profile.description, prompt = profile.prompt))
            .map(::profile)
    }

    override fun compilePrompt(profile: PersonaProfile): String {
        val style = store.get(profile.id)?.style ?: PersonaStyle.DEFAULT
        return PersonaPrompt.content(profile.prompt, style)
    }

    private fun profile(p: Persona) = PersonaProfile(p.id, p.name, p.description, p.prompt, p.revision)
}