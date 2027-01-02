package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentPersona
import com.openschedule.agent.PersonaProfile
import com.wangzan101.mika.MikaApp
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

/**
 * 小U 的「回复风格」直接读写 Mika 前台/任务共用的那一份人格存储（`files/settings/personas.json`）。
 * 之前适配层自己建了一份 `files/persona/personas.json`，导致文本链路（Mika 前台）读不到用户选的人设。
 */
class XiaouPersona(context: Context) : AgentPersona {
    private val app = context.applicationContext as MikaApp
    private val store: PersonaStore get() = app.personas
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

    companion object {
        /** 旧版把人格存在 files/persona/personas.json；首次升级到共用存储时拷一份过去，保留用户已选风格。 */
        fun migrateLegacy(context: Context) {
            val dir = context.applicationContext.filesDir
            val old = File(dir, "persona/personas.json")
            val target = File(dir, "settings/personas.json")
            if (!old.isFile || target.exists()) return
            runCatching {
                target.parentFile?.mkdirs()
                old.copyTo(target, overwrite = false)
            }
        }
    }
}
