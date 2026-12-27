// Adapted by XiaoU from Mika (Apache-2.0). Retains only the APIs used by this app.
package com.wangzan101.mika.core.model

import kotlin.math.ceil

/**
 * 不调分词器的粗估:非汉字字符 / 4 + 汉字 × 0.75;图片知道尺寸时按 宽×高/[PIXELS_PER_TOKEN],不知道按 1000 计。
 * 只用来判断要不要压缩，以及上下文预算里按 token 截断。
 * 中日韩标点、全角字符、假名、谚文和汉字一样按 0.75 计。
 */
object TokenEstimate {
    private const val IMAGE_TOKENS = 1000
    /** 常见服务商的口径(约 28×28 像素一个 token,各家略有出入)。 */
    const val PIXELS_PER_TOKEN = 750.0

    /** 一张 [width]×[height] 的图大约多少 token;尺寸不知道时按 1000。 */
    fun image(width: Int, height: Int): Int = if (width > 0 && height > 0) ceil(width.toLong() * height / PIXELS_PER_TOKEN).toInt() else IMAGE_TOKENS

    fun of(text: String): Int = ceil(chars(text)).toInt()

    /**
     * 与 [of] 同一口径、但未取整的成本:按行累加后再 [ceil],和整段 [of] 的结果一致。
     * 用于一段文字常常只变一行时(例如历史开头截掉后折成的摘要),不必每次把整段重新估一遍。
     */
    internal fun cost(text: String): Double = chars(text)

    /** 截到不超过 [maxTokens] 个 token 的最长前缀,末尾接 [hint];只在上下文预算处用。 */
    fun clip(text: String, maxTokens: Int, hint: String = "…"): String {
        if (maxTokens <= 0 || text.isEmpty()) return ""
        if (of(text) <= maxTokens) return text
        val room = maxTokens - of(hint)
        if (room <= 0) return hint
        var lo = 0
        var hi = text.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (of(text.substring(0, mid)) <= room) lo = mid else hi = mid - 1
        }
        // 不把一个代理对劈成两半
        if (lo in 1 until text.length && text[lo - 1].isHighSurrogate() && text[lo].isLowSurrogate()) lo--
        return text.substring(0, lo) + hint
    }

    private val WIDE_SCRIPTS = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL,
    )
    private val WIDE_BLOCKS = setOf(
        Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION, Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS,
    )

    private fun wide(cp: Int) = Character.UnicodeScript.of(cp) in WIDE_SCRIPTS || Character.UnicodeBlock.of(cp) in WIDE_BLOCKS

    private fun chars(s: String): Double {
        var han = 0
        var other = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (wide(cp)) han++ else other++
            i += Character.charCount(cp)
        }
        return han * 0.75 + other / 4.0
    }
}
