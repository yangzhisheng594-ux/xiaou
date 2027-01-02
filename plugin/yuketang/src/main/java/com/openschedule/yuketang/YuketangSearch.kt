package com.openschedule.yuketang

import android.os.Build
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * 课程搜索：支持多关键词（空格分隔）、中文漏字/缩写顺序匹配、拼音全拼与首字母匹配。
 * 例：马原 → 马克思主义基本原理；my / mayuan → 马原；杜勇 / duyong → 杜小勇；马原 2026 → 跨字段组合。
 * 拼音按音节对齐：允许跳过整段（马克思主义基本原理 → my），但不会把半个音节拼到另一个音节上。
 */
internal fun filterCourses(courses: List<YktCourse>, query: String): List<YktCourse> {
    val tokens = query.trim().split(Regex("\\s+"))
        .map { compact(it) }
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return courses
    return courses.mapNotNull { c ->
        val doc = searchDocOf(c)
        var total = 0
        for (t in tokens) {
            val s = doc.score(t) ?: return@mapNotNull null
            total += s
        }
        total to c
    }.sortedBy { it.first }.map { it.second }
}

internal fun matchesCourse(course: YktCourse, query: String): Boolean =
    filterCourses(listOf(course), query).isNotEmpty()

private data class PinyinForms(val full: String, val syllables: List<String>, val initials: String)

private data class YktSearchDoc(
    val fields: List<Pair<Int, String>>,
    val pinyins: List<Pair<Int, PinyinForms>>,
)

private val searchDocCache = ConcurrentHashMap<String, YktSearchDoc>()
private val pinyinCache = ConcurrentHashMap<String, PinyinForms>()

private fun searchDocOf(c: YktCourse): YktSearchDoc {
    val key = listOf(c.classroomId, c.name, c.teacher, c.className).joinToString("\u0001")
    return searchDocCache.getOrPut(key) {
        val fields = listOf(c.name, c.teacher, c.className)
            .mapIndexed { idx, raw -> idx to compact(raw) }
            .filter { it.second.isNotBlank() }
        val pinyins = fields.mapNotNull { (idx, text) -> pinyinOf(text)?.let { idx to it } }
        YktSearchDoc(fields, pinyins)
    }
}

/** 课名/教师命中的优先级高于班级名（班级名里带学期、周次、MOOC 等噪声）。 */
private fun fieldPenalty(index: Int): Int = if (index == 2) 2 else 0

private fun YktSearchDoc.score(token: String): Int? {
    var best: Int? = null
    fun take(v: Int) {
        if (best == null || v < best!!) best = v
    }
    for ((idx, f) in fields) {
        val pen = fieldPenalty(idx)
        if (f.contains(token)) take(pen)
        else if (isSubsequence(token, f)) take(3 + pen)
    }
    if (token.all { it in 'a'..'z' }) {
        for ((idx, py) in pinyins) {
            val pen = fieldPenalty(idx)
            when {
                py.initials == token -> take(pen)
                syllableMatch(token, py.syllables, anchored = true) -> take(1 + pen)
                py.initials.contains(token) -> take(2 + pen)
                syllableMatch(token, py.syllables, anchored = false) -> take(3 + pen)
                isSubsequence(token, py.initials) -> take(4 + pen)
                token.length >= 3 && isSubsequence(token, py.full) -> take(6 + pen)
            }
        }
    }
    return best
}

private fun compact(s: String): String =
    s.filter { it.isLetterOrDigit() }.lowercase()

private fun isSubsequence(needle: String, haystack: String): Boolean {
    if (needle.isEmpty() || needle.length > haystack.length) return false
    var i = 0
    for (ch in haystack) {
        if (ch == needle[i]) {
            i++
            if (i == needle.length) return true
        }
    }
    return false
}

/**
 * 把 token 对齐到连续的音节序列：每个音节只能从首字母开始吃掉一段前缀，音节可以跳过。
 * anchored=true 时第一段必须从第一个音节开始（my → 马原），否则有前缀噪声（财商思维 mi-ma-yu）。
 */
private fun syllableMatch(token: String, syllables: List<String>, anchored: Boolean): Boolean {
    val n = token.length
    if (n == 0 || syllables.isEmpty()) return false
    val reach = BooleanArray(n + 1)
    var startIdx = 0
    if (anchored) {
        val s = syllables[0]
        var k = 0
        while (k < s.length && k < n && token[k] == s[k]) {
            k++
            reach[k] = true
        }
        if (k == 0) return false
        startIdx = 1
    } else {
        reach[0] = true
    }
    for (si in startIdx until syllables.size) {
        val s = syllables[si]
        val next = reach.copyOf()
        for (i in 0 until n) {
            if (!reach[i]) continue
            var k = 0
            while (i + k < n && k < s.length && token[i + k] == s[k]) {
                k++
                next[i + k] = true
            }
        }
        System.arraycopy(next, 0, reach, 0, n + 1)
    }
    return reach[n]
}

private fun pinyinOf(text: String): PinyinForms? {
    if (text.isBlank()) return null
    pinyinCache[text]?.let { return it }
    if (Build.VERSION.SDK_INT < 29) return null
    val forms = runCatching {
        val transliterator = android.icu.text.Transliterator.getInstance("Han-Latin")
        val raw = transliterator.transliterate(text)
        val plain = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
        val syllables = plain.split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        if (syllables.isEmpty()) null
        else PinyinForms(
            full = syllables.joinToString(""),
            syllables = syllables,
            initials = syllables.joinToString("") { it.first().toString() },
        )
    }.getOrNull() ?: return null
    pinyinCache[text] = forms
    return forms
}
