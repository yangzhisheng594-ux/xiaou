package com.openschedule.agent

import kotlinx.coroutines.flow.StateFlow

data class SkillStep(val id: Int, val label: String, val key: String?)

/** 一条可回放的入口路线：只记入口顺序与标签，不记录页面输入内容。 */
data class SkillFlow(
    val id: String,
    val goal: String,
    val steps: List<SkillStep> = emptyList(),
    val truncated: Boolean = false,
)

interface SkillTeaching {
    val saved: StateFlow<List<SkillFlow>>
    val recording: StateFlow<SkillFlow?>

    /** 一次示范最多保存的步数。 */
    val maxSteps: Int

    fun acceptsGoal(goal: String): Boolean
    fun startRecording(goal: String)
    fun observeRoute(key: String, label: String)
    fun removeStep(stepId: Int)
    fun saveRecording()
    fun discardRecording()
    fun deleteFlow(id: String)

    /** 回放节奏（毫秒，0 表示手动下一步）。 */
    val paceMs: Int
    fun setPace(ms: Int)
}