package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.SkillFlow
import com.openschedule.agent.SkillStep
import com.openschedule.agent.SkillTeaching
import com.openschedule.core.data.securePreferences
import com.wangzan101.mika.core.learn.teach.TEACH_MAIN_DISPLAY
import com.wangzan101.mika.core.learn.teach.TeachEventKind
import com.wangzan101.mika.core.learn.teach.TeachObservation
import com.wangzan101.mika.core.learn.teach.TeachPhase
import com.wangzan101.mika.core.learn.teach.TeachSession
import com.wangzan101.mika.core.learn.teach.TeachTrace
import com.wangzan101.mika.core.learn.teach.teachGoalAccepted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** 小U 学堂路线示范：规则、序列化格式和存储键沿用原实现，避免已有路线丢失。 */
class XiaouSkillTeaching(context: Context) : SkillTeaching {
    private val prefs = securePreferences(context, "xiaou_agent_v1")
    private var sessions: List<TeachSession> =
        runCatching { Json.decodeFromString<List<TeachSession>>(prefs.getString("skills", "[]")!!) }
            .getOrDefault(emptyList())

    private val _saved = MutableStateFlow(sessions.map(::flow))
    override val saved: StateFlow<List<SkillFlow>> = _saved.asStateFlow()

    private val _recording = MutableStateFlow<SkillFlow?>(null)
    override val recording: StateFlow<SkillFlow?> = _recording.asStateFlow()
    private var current: TeachSession? = null

    override val maxSteps: Int = 24

    override fun acceptsGoal(goal: String): Boolean = teachGoalAccepted(goal)

    override fun startRecording(goal: String) {
        update(TeachSession(UUID.randomUUID().toString(), goal.trim(), TeachPhase.Recording))
    }

    override fun observeRoute(key: String, label: String) {
        val session = current ?: return
        val event = TeachObservation(
            System.currentTimeMillis(), TeachEventKind.Click, "campus", null, null, null,
            label, key, false, TEACH_MAIN_DISPLAY,
        )
        update(TeachTrace.reduce(session, event, "assistant"))
    }

    override fun removeStep(stepId: Int) {
        val session = current ?: return
        update(TeachTrace.remove(session, stepId))
    }

    override fun saveRecording() {
        val session = current ?: return
        if (session.steps.isEmpty()) return
        sessions = sessions + session.copy(phase = TeachPhase.Saved)
        prefs.edit().putString("skills", Json.encodeToString(sessions)).apply()
        _saved.value = sessions.map(::flow)
        update(null)
    }

    override fun discardRecording() = update(null)

    override fun deleteFlow(id: String) {
        sessions = sessions.filterNot { it.id == id }
        prefs.edit().putString("skills", Json.encodeToString(sessions)).apply()
        _saved.value = sessions.map(::flow)
    }

    override val paceMs: Int
        get() = prefs.getInt("pace", 0)

    override fun setPace(ms: Int) {
        prefs.edit().putInt("pace", ms).apply()
    }

    private fun update(session: TeachSession?) {
        current = session
        _recording.value = session?.let(::flow)
    }

    private fun flow(session: TeachSession) = SkillFlow(
        id = session.id,
        goal = session.goal,
        steps = session.steps.map { SkillStep(it.id, it.nodeName.orEmpty(), it.viewId) },
        truncated = session.truncated,
    )
}