// Adapted by XiaoU from Mika (Apache-2.0). Retains only the APIs used by this app.
package com.wangzan101.mika.core.learn.teach

import com.wangzan101.mika.core.learn.memory.SensitiveFilter
import kotlinx.serialization.Serializable

/**
 * 一次人工示范。只在 [TeachPhase.Recording] 收下事件。
 * [Ready] 是用户已看过说明、还没点「开始示范」。
 */
@Serializable
enum class TeachPhase {
    Idle, Ready, Recording, Paused, Reviewing, Drafting, Interrupted, Saved;

    /** 正在看用户操作，或暂停后还会继续看。这时不要另开任务。 */
    fun blocksTasks(): Boolean = this == Recording || this == Paused

    fun collects(): Boolean = this == Recording
}

enum class TeachEventKind { Click, LongClick, Text, Scroll, Window }

@Serializable
enum class TeachKind { Click, LongClick, Type, Scroll, Window }

/**
 * 无障碍回调当场抄下来的一份。 [text] 只在内存里用来判断敏不敏感，步骤里不保存。
 * [displayId] 0 是用户主屏。
 */
data class TeachObservation(
    val atMs: Long,
    val kind: TeachEventKind,
    val packageName: String?,
    val className: String?,
    val title: String?,
    val text: String?,
    val description: String?,
    val viewId: String?,
    val password: Boolean,
    val displayId: Int,
)

@Serializable
data class TeachStep(
    val id: Int,
    val atMs: Long,
    val packageName: String?,
    val window: String?,
    val kind: TeachKind,
    val nodeName: String?,
    val viewId: String?,
    val insufficient: Boolean,
    val sensitiveOmitted: Boolean,
    val needsClarification: Boolean,
    val correction: String? = null,
    val explanation: String? = null,
)

@Serializable
data class TeachSession(
    val id: String,
    val goal: String,
    val phase: TeachPhase,
    val steps: List<TeachStep> = emptyList(),
    val truncated: Boolean = false,
    val draftId: String? = null,
    val updatedAt: Long = 0L,
    /** 收下后展示给用户的技能名。旧会话没有这个字段。 */
    val acceptedName: String? = null,
    /** 整理时正文是模型写的（false 是按本机规则整理）；旧会话没有这个字段。 */
    val byModel: Boolean? = null,
) {
    fun step(id: Int): TeachStep? = steps.find { it.id == id }
}

/** 用户主屏。别的屏（虚拟屏上的任务）不记。 */
const val TEACH_MAIN_DISPLAY = 0

private const val MAX_STEPS = 24
private const val CLICK_DEDUP_MS = 400L
private const val SCROLL_MERGE_MS = 1_000L
private const val TYPE_MERGE_MS = 2_000L
private const val WINDOW_MERGE_MS = 800L
private val GENERIC_CLASS = setOf(
    "FrameLayout", "LinearLayout", "RelativeLayout", "View", "ViewGroup", "DecorView", "PopupDecorView",
)

/** 目标能不能当作示范的题目。敏感内容直接拒绝，不落盘。 */
fun teachGoalAccepted(goal: String): Boolean {
    val t = goal.trim()
    return t.isNotEmpty() && t.length <= 200 && SensitiveFilter.hit(t) == null
}

object TeachTrace {
    /**
     * 不在采集中、不是主屏、是 Mika 自己的界面、或没有包名：原样返回，不新增步骤。
     */
    fun reduce(session: TeachSession, event: TeachObservation, ownPackage: String): TeachSession {
        if (!session.phase.collects()) return session
        if (event.displayId != TEACH_MAIN_DISPLAY) return session
        val pkg = event.packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return session
        if (pkg == ownPackage) return session
        val safe = if (event.password) {
            event.copy(className = null, title = null, text = null, description = null, viewId = null)
        } else event
        val built = build(session, safe, pkg) ?: return session
        val last = session.steps.lastOrNull()
        if (last != null && merge(last, built, event.atMs)) {
            val merged = last.copy(
                atMs = event.atMs,
                nodeName = last.nodeName ?: built.nodeName,
                viewId = last.viewId ?: built.viewId,
                window = last.window ?: built.window,
                sensitiveOmitted = last.sensitiveOmitted || built.sensitiveOmitted,
                insufficient = if (last.nodeName == null && last.viewId == null) built.insufficient else last.insufficient,
                needsClarification = if (last.nodeName == null && last.viewId == null) built.needsClarification else last.needsClarification,
            )
            return session.copy(steps = session.steps.dropLast(1) + merged, updatedAt = event.atMs)
        }
        if (session.steps.size >= MAX_STEPS) return session.copy(truncated = true, updatedAt = event.atMs)
        return session.copy(steps = session.steps + built, updatedAt = event.atMs)
    }

    fun remove(session: TeachSession, id: Int): TeachSession =
        session.copy(steps = session.steps.filterNot { it.id == id })

    /** 旧版可能把已标记为敏感的事件内容存成节点标签或窗口。 */
    fun redactStored(session: TeachSession): TeachSession = session.copy(steps = session.steps.map { step ->
        if (!step.sensitiveOmitted) step else {
            val insufficient = step.kind != TeachKind.Scroll
            step.copy(window = null, nodeName = null, viewId = null,
                insufficient = insufficient, needsClarification = insufficient)
        }
    })

    /** 订正或说明里有敏感内容则不改、不落盘。空白表示去掉。 */
    fun annotate(session: TeachSession, id: Int, correction: String?, explanation: String?): TeachEdit {
        val step = session.step(id) ?: return TeachEdit.Missing
        val nextCorrection = cleanNote(correction)
        val nextExplanation = cleanNote(explanation)
        if (nextCorrection is Note.Secret || nextExplanation is Note.Secret) return TeachEdit.Secret
        val updated = step.copy(
            correction = (nextCorrection as? Note.Ok)?.text,
            explanation = (nextExplanation as? Note.Ok)?.text,
        )
        return TeachEdit.Ok(session.copy(steps = session.steps.map { if (it.id == id) updated else it }))
    }

    private fun build(session: TeachSession, event: TeachObservation, pkg: String): TeachStep? {
        val kind = when (event.kind) {
            TeachEventKind.Click -> TeachKind.Click
            TeachEventKind.LongClick -> TeachKind.LongClick
            TeachEventKind.Text -> TeachKind.Type
            TeachEventKind.Scroll -> TeachKind.Scroll
            TeachEventKind.Window -> TeachKind.Window
        }
        val typedSecret = event.text?.takeIf {
            kind == TeachKind.Type && SensitiveFilter.hit(it) != null
        }
        val window = keep(event.title, typedSecret) ?: keep(specificClass(event.className), typedSecret)
        val name = when (kind) {
            TeachKind.Type -> keep(event.description, typedSecret ?: event.text)
            TeachKind.Window -> null
            else -> keep(event.description, typedSecret) ?: keep(event.text, typedSecret)
        }
        val scrub = if (kind == TeachKind.Type) typedSecret ?: event.text else typedSecret
        val viewId = keep(event.viewId?.substringAfterLast('/'), scrub)
        val sensitive = event.password || typedSecret != null ||
            (event.text != null && kind != TeachKind.Type && SensitiveFilter.hit(event.text) != null && name == null)
        val insufficient = when (kind) {
            TeachKind.Click, TeachKind.LongClick, TeachKind.Type -> name == null && viewId == null
            TeachKind.Window -> window == null
            TeachKind.Scroll -> false
        }
        val clarify = insufficient
        return TeachStep(
            id = (session.steps.maxOfOrNull { it.id } ?: 0) + 1,
            atMs = event.atMs,
            packageName = pkg,
            window = window,
            kind = kind,
            nodeName = name,
            viewId = viewId,
            insufficient = insufficient,
            sensitiveOmitted = sensitive,
            needsClarification = clarify,
        )
    }

    private fun merge(last: TeachStep, next: TeachStep, atMs: Long): Boolean {
        if (last.kind != next.kind || last.packageName != next.packageName) return false
        val gap = atMs - last.atMs
        return when (last.kind) {
            TeachKind.Scroll -> gap in 0..SCROLL_MERGE_MS && last.window == next.window
            TeachKind.Type -> gap in 0..TYPE_MERGE_MS && sameField(last, next)
            TeachKind.Click, TeachKind.LongClick -> gap in 0..CLICK_DEDUP_MS && sameField(last, next)
            TeachKind.Window -> gap in 0..WINDOW_MERGE_MS && last.window == next.window
        }
    }

    private fun sameField(a: TeachStep, b: TeachStep): Boolean =
        a.viewId == b.viewId && a.nodeName == b.nodeName
}

sealed interface TeachEdit {
    data class Ok(val session: TeachSession) : TeachEdit
    data object Secret : TeachEdit
    data object Missing : TeachEdit
}

private sealed interface Note {
    data class Ok(val text: String?) : Note
    data object Secret : Note
}

private fun cleanNote(raw: String?): Note {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return Note.Ok(null)
    if (SensitiveFilter.hit(t) != null) return Note.Secret
    return Note.Ok(t.take(200))
}

private fun keep(value: String?, secret: String?): String? {
    val v = value?.trim()?.replace('\n', ' ')?.take(80)?.takeIf { it.isNotEmpty() } ?: return null
    if (secret != null && secret.length >= 4 && secret in v) return null
    if (SensitiveFilter.hit(v) != null) return null
    return v
}

private fun specificClass(className: String?): String? {
    val simple = className?.substringAfterLast('.')?.takeIf { it.isNotEmpty() } ?: return null
    if (simple in GENERIC_CLASS) return null
    return simple
}
