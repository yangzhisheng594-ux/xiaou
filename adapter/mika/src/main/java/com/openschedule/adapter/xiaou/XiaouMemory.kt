package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentMemory
import com.openschedule.agent.MemoryNote
import com.openschedule.core.data.securePreferences
import com.wangzan101.mika.core.learn.memory.MemoryItem
import com.wangzan101.mika.core.learn.memory.MemoryKind
import com.wangzan101.mika.core.learn.memory.MemoryPersistence
import com.wangzan101.mika.core.learn.memory.MemorySource
import com.wangzan101.mika.core.learn.memory.MemoryStore
import com.wangzan101.mika.core.learn.memory.SensitiveFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class XiaouMemory(context: Context) : AgentMemory {
    private val prefs = securePreferences(context, "xiaou_agent_v1")
    private val store = MemoryStore(object : MemoryPersistence {
        override fun load(): List<MemoryItem> = Json.decodeFromString(prefs.getString("memory", "[]")!!)
        override fun save(items: List<MemoryItem>) {
            check(prefs.edit().putString("memory", Json.encodeToString(items)).commit())
        }
    }, System::currentTimeMillis, { UUID.randomUUID().toString() })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val items: StateFlow<List<MemoryNote>> =
        store.items.map { list -> list.map(::note) }
            .stateIn(scope, SharingStarted.Eagerly, store.items.value.map(::note))

    override val maxContent: Int = MemoryStore.MAX_CONTENT

    override fun sensitiveHit(text: String): String? = SensitiveFilter.hit(text)

    override fun addPreference(content: String): Result<Unit> =
        store.add(MemoryKind.preference, content, emptyList(), source()).map { }

    override fun updateNote(id: String, content: String): Result<Unit> =
        store.update(id, content, null, source()).map { }

    override fun forget(id: String): Result<Unit> = store.forget(id).map { }

    private fun source() = MemorySource("user", atMs = System.currentTimeMillis())
    private fun note(item: MemoryItem) = MemoryNote(item.id, item.content)
}