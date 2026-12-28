package com.openschedule.agent

import kotlinx.coroutines.flow.StateFlow

data class MemoryNote(val id: String, val content: String)

interface AgentMemory {
    val items: StateFlow<List<MemoryNote>>
    val maxContent: Int

    /** 命中隐私规则时返回原因，否则返回 null。 */
    fun sensitiveHit(text: String): String?
    fun addPreference(content: String): Result<Unit>
    fun updateNote(id: String, content: String): Result<Unit>
    fun forget(id: String): Result<Unit>
}