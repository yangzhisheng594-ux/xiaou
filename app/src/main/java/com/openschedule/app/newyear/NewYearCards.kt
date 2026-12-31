package com.openschedule.app.newyear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * 跨年分享卡：白纸深墨的编辑部海报版式，参考岱宗盒子 `MealReportPoster` 的纸墨体系：
 * 左对齐刊头 → 粗墨线 → 大标题 → 主题色大数字 → 细线数据栏 → 落款二维码。
 * 不用深色渐变、霓虹光晕和星星。
 */
internal object NewYearCards {
    const val W = 1080
    const val H = 1920

    private const val MARGIN = 84f
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val URL_LABEL = NewYearShare.SITE_LABEL

    // 纸墨取色同岱宗盒子：纸面掺 5% 主题色，内嵌块掺 11%，强调色只用于数字、刊头和落款。
    private val ACCENT = 0xFF2F6BFF.toInt()
    private val PAPER = mix(0xFFF7F6F3.toInt(), ACCENT, 0.05f)
    private val PAPER_INSET = mix(0xFFF7F6F3.toInt(), ACCENT, 0.11f)
    private val INK = 0xFF1F1B16.toInt()
    private val INK_MUTED = 0xFF6E665B.toInt()
    private val RULE = 0x331F1B16.toInt()

    private fun mix(from: Int, to: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val r = (Color.red(from) * (1 - k) + Color.red(to) * k).toInt()
        val g = (Color.green(from) * (1 - k) + Color.green(to) * k).toInt()
        val b = (Color.blue(from) * (1 - k) + Color.blue(to) * k).toInt()
        return Color.rgb(r, g, b)
    }

    private fun tp(
        size: Float,
        color: Int,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
        spacing: Float = 0f,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        this.textAlign = align
        letterSpacing = spacing
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun paperCanvas(): Pair<Bitmap, Canvas> {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(PAPER)
        return bmp to c
    }

    private fun ellipsizeToWidth(text: String, paint: TextPaint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) end--
        if (end > 1 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun fitTextSize(text: String, base: Float, maxWidth: Float, bold: Boolean = true): Float {
        if (text.isEmpty()) return base
        val w = tp(base, INK, bold).measureText(text)
        return if (w <= maxWidth) base else (base * maxWidth / w).coerceAtLeast(26f)
    }

    private fun String.ellipsizeCodePoints(max: Int): String {
        val count = codePointCount(0, length)
        if (count <= max) return this
        return substring(0, offsetByCodePoints(0, max - 1)) + "…"
    }

    private fun Canvas.paperHeader(left: String, right: String) {
        drawText(left, MARGIN, 126f, tp(29f, ACCENT, bold = true, spacing = 0.06f))
        drawText(right, W - MARGIN, 126f, tp(25f, INK_MUTED, align = Paint.Align.RIGHT))
        drawRect(MARGIN, 156f, W - MARGIN, 161f, fill(INK))
    }

    private fun Canvas.sectionLabel(text: String) {
        drawText(text, MARGIN, 236f, tp(28f, INK_MUTED))
    }

    private fun Canvas.headline(text: String, baseline: Float = 354f, maxSize: Float = 108f) {
        val size = fitTextSize(text, maxSize, W - MARGIN * 2f)
        drawText(text, MARGIN, baseline, tp(size, INK, bold = true))
    }

    private fun Canvas.byline(nickname: String, baseline: Float, prefix: String = "分享人") {
        val prefixPaint = tp(28f, INK_MUTED)
        drawText(prefix, MARGIN, baseline, prefixPaint)
        val name = NewYearShare.cleanNickname(nickname).ifBlank { "华农同学" }
        val namePaint = tp(38f, ACCENT, bold = true)
        val textX = MARGIN + prefixPaint.measureText(prefix) + 16f
        val shown = ellipsizeToWidth("@$name", namePaint, W - MARGIN - textX)
        drawText(shown, textX, baseline, namePaint)
    }

    private fun Canvas.bigFigure(value: String, unit: String, baseline: Float, baseSize: Float) {
        val unitPaint = tp(48f, INK, bold = true)
        val unitWidth = if (unit.isBlank()) 0f else unitPaint.measureText(unit) + 18f
        val size = fitTextSize(value, baseSize, W - MARGIN * 2f - unitWidth)
        val valuePaint = tp(size, ACCENT, bold = true)
        drawText(value, MARGIN, baseline, valuePaint)
        if (unit.isNotBlank()) {
            drawText(unit, MARGIN + valuePaint.measureText(value) + 18f, baseline - 14f, unitPaint)
        }
    }

    private fun Canvas.captionLine(
        text: String,
        baseline: Float = 818f,
        size: Float = 29f,
        color: Int = INK_MUTED,
        bold: Boolean = false,
    ) {
        drawText(text, MARGIN, baseline, tp(size, color, bold = bold))
    }

    private fun Canvas.metricCards(
        cols: List<Triple<String, String, String>>,
        top: Float,
        bottom: Float,
    ) {
        if (cols.isEmpty()) return
        val gap = 18f
        val cardW = (W - MARGIN * 2f - gap * (cols.size - 1)) / cols.size
        for (i in cols.indices) {
            val (label, value, unit) = cols[i]
            val left = MARGIN + i * (cardW + gap)
            drawRoundRect(RectF(left, top, left + cardW, bottom), 26f, 26f, fill(PAPER_INSET))
            drawText(label, left + 24f, top + 48f, tp(26f, INK_MUTED))
            val valuePaint = tp(62f, INK, bold = true)
            val unitPaint = tp(26f, INK_MUTED)
            val base = bottom - 26f
            drawText(value, left + 24f, base, valuePaint)
            drawText(unit, left + 24f + valuePaint.measureText(value) + 8f, base - 2f, unitPaint)
        }
    }

    private fun Canvas.posterItem(label: String, value: String, note: String, top: Float) {
        drawRect(MARGIN, top, W - MARGIN, top + 2f, fill(RULE))
        drawText(label, MARGIN, top + 58f, tp(28f, INK_MUTED))
        val valuePaint = tp(40f, INK, bold = true)
        val notePaint = tp(27f, INK_MUTED)
        val x = MARGIN + 176f
        val maxW = W - MARGIN - x
        drawText(ellipsizeToWidth(value, valuePaint, maxW), x, top + 58f, valuePaint)
        if (note.isNotBlank()) {
            drawText(ellipsizeToWidth(note, notePaint, maxW), x, top + 104f, notePaint)
        }
    }

    private fun Canvas.quoteBlock(text: String, baseline: Float, size: Float = 54f, color: Int = ACCENT) {
        val paint = tp(fitTextSize(text, size, W - MARGIN * 2f), color, bold = true)
        drawText(text, MARGIN, baseline, paint)
    }

    private fun Canvas.wrappedQuote(text: String, top: Float, width: Int = (W - MARGIN * 2f).toInt()) {
        val p = tp(46f, INK, bold = true)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.25f)
            .build()
        save()
        translate(MARGIN, top)
        layout.draw(this)
        restore()
    }

    private fun Canvas.paperFooter(sub: String) {
        drawRect(MARGIN, 1480f, W - MARGIN, 1482f, fill(RULE))
        val qrSize = 260f
        val qrTop = 1536f
        val qr = NewYearShare.qrBitmap(NewYearShare.DOWNLOAD_URL, 320)
        drawRect(MARGIN, qrTop, MARGIN + qrSize, qrTop + qrSize, fill(WHITE))
        drawRect(MARGIN, qrTop, MARGIN + qrSize, qrTop + qrSize, stroke(RULE, 2f))
        if (qr != null) {
            val pad = 14f
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
            drawBitmap(
                qr, null,
                RectF(MARGIN + pad, qrTop + pad, MARGIN + qrSize - pad, qrTop + qrSize - pad),
                bmpPaint,
            )
            qr.recycle()
        }
        val tx = MARGIN + qrSize + 44f
        drawText("扫码下载小U", tx, qrTop + 70f, tp(50f, INK, bold = true))
        drawText(sub, tx, qrTop + 130f, tp(31f, INK_MUTED))
        drawText(URL_LABEL, tx, qrTop + 182f, tp(25f, ACCENT))
        drawText("手机扫码 · 浏览器打开下载", tx, qrTop + 228f, tp(24f, INK_MUTED))
        drawText("小U · 狮山欢乐节特别版", MARGIN, 1876f, tp(25f, INK_MUTED))
        drawText("2027", W - MARGIN, 1876f, tp(30f, ACCENT, bold = true, align = Paint.Align.RIGHT))
    }

    /** 卡 1：2026 课表画像（9:16）。 */
    fun portraitCard(p: TimetablePortrait, verdict: String): Bitmap {
        val (bmp, c) = paperCanvas()
        c.paperHeader("XIAOU · 2026 COURSE REPORT", "2026")
        c.sectionLabel("2026 课表画像")
        c.headline("我的课表画像")
        c.bigFigure("${p.totalPeriods}", "节课", 754f, 250f)
        c.captionLine("${p.courseCount} 门课 · 跑过 ${p.buildingCount} 栋教学楼 · 约 ${p.totalHours} 小时")
        c.metricCards(
            listOf(
                Triple("课程", "${p.courseCount}", "门"),
                Triple("最狠一周", "${p.heaviestWeek}", "节"),
                Triple("早八", "${p.earlyWeeks}", "周"),
            ),
            top = 910f, bottom = 1060f,
        )
        c.posterItem(
            "作息", "最早 ${p.earliestStart} · 最晚 ${p.latestEnd}",
            "最长连堂 ${p.longestStreak} 节 · 全年 ${p.totalPeriods} 节", 1112f,
        )
        c.wrappedQuote("「$verdict」", 1270f)
        c.paperFooter("扫码生成你的 2026 课表画像")
        return bmp
    }

    /** 卡 2：期末作战图（课表课程名 × materials.json）。 */
    fun examBattleCard(summary: BattleSummary): Bitmap {
        val (bmp, c) = paperCanvas()
        c.paperHeader("XIAOU · FINAL BATTLE MAP", "2026—2027")
        c.sectionLabel("期末作战图")
        c.headline("期末作战图")
        c.bigFigure("${summary.totalLinks}", "条资料", 754f, 250f)
        c.captionLine("${summary.totalCourses} 门课 · ${summary.coveredCourses} 门有资料 · 共 ${summary.totalLinks} 条")
        val rows = summary.rows
        if (rows.isEmpty()) {
            c.drawText("课表里还没有课。2027 再来。", MARGIN, 1010f, tp(44f, INK_MUTED))
            c.captionLine("数据来自小U资料库 · 对不上的课标「暂无」", 1440f, 27f)
        } else {
            val maxRows = 8
            var y = 890f
            val rowH = 66f
            for (r in rows.take(maxRows)) {
                c.drawRect(MARGIN, y, W - MARGIN, y + 2f, fill(RULE))
                val dotY = y + 36f
                if (r.hasMaterials) c.drawCircle(MARGIN + 10f, dotY, 11f, fill(ACCENT))
                else c.drawCircle(MARGIN + 10f, dotY, 10f, stroke(RULE, 4f))
                val right = if (r.hasMaterials) {
                    "资料 ${r.links} 条" + (if (r.examLinks > 0) " · 期末 ${r.examLinks}" else "")
                } else "暂无"
                val rightPaint = tp(28f, if (r.hasMaterials) ACCENT else INK_MUTED, align = Paint.Align.RIGHT)
                val namePaint = tp(38f, if (r.hasMaterials) INK else INK_MUTED, bold = r.hasMaterials)
                val leftX = MARGIN + 42f
                val nameMax = (W - MARGIN - rightPaint.measureText(right) - 18f) - leftX
                val name = ellipsizeToWidth(r.courseName, namePaint, nameMax.coerceAtLeast(120f))
                c.drawText(name, leftX, y + 52f, namePaint)
                c.drawText(right, W - MARGIN, y + 52f, rightPaint)
                y += rowH
            }
            if (rows.size > maxRows) {
                c.captionLine("… 还有 ${rows.size - maxRows} 门没列完", 1434f, 27f)
            } else {
                c.captionLine("数据来自小U资料库 · 对不上的课标「暂无」", 1434f, 27f)
            }
        }
        c.paperFooter("扫码生成你的期末作战图")
        return bmp
    }

    // ─────────────────────────── 跨年彩蛋结束页 · 朋友圈海报（统一 1080×1920） ───────────────────────────

    /** 卡 3：彩蛋①「课表翻转」翻到 2027 后的朋友圈海报。 */
    fun timetableFlipCard(nickname: String, courseCount: Int, examCount: Int): Bitmap {
        val (bmp, c) = paperCanvas()
        c.paperHeader("XIAOU · 2027 NEW YEAR", "2026.12.31 — 2027.01.01")
        c.sectionLabel("2026—2027 学年 · 课表续篇")
        c.headline("课表翻到 2027")
        c.byline(nickname, 432f)
        c.bigFigure("2027", "继续陪你", 754f, 250f)
        c.captionLine("2026—2027 学年继续 · 课程和考试同表")
        c.metricCards(
            listOf(
                Triple("课程", "$courseCount", "门"),
                Triple("考试", "$examCount", "场"),
                Triple("学年", "2027", "继续"),
            ),
            top = 910f, bottom = 1060f,
        )
        c.quoteBlock("挂科清零，所念皆上岸", 1196f, 56f)
        c.captionLine("长按识别二维码，翻你的 2027 课表", 1272f, 29f)
        c.paperFooter("翻你的 2027 课表")
        return bmp
    }

    /** 卡 4：跨年烟花彩蛋结束后的朋友圈海报。 */
    fun fireworksCard(nickname: String): Bitmap {
        val (bmp, c) = paperCanvas()
        c.paperHeader("XIAOU · 2027 NEW YEAR", "2027.01.01")
        c.sectionLabel("小U · 2027 狮山欢乐节")
        c.headline("2027 新年快乐")
        c.byline(nickname, 432f)
        c.bigFigure("2027", "闪闪发光", 754f, 250f)
        c.captionLine("刚在小U收到一场 2027 的烟花")
        c.posterItem("烟花", "已点亮", "2027 的第一场烟花", 906f)
        c.posterItem("祝福", "满绩上岸", "挂科清零，所念皆如愿", 1036f)
        c.quoteBlock("所念皆如愿，所行皆坦途", 1256f, 54f)
        c.captionLine("狮子山下的新年，一起上岸", 1326f, 30f)
        c.paperFooter("一起看 2027 的烟花")
        return bmp
    }

    /** 卡 5：小游戏战绩 / 雷霆战机甲通关后的朋友圈海报。 */
    fun gameResultCard(
        gameName: String,
        score: Int,
        tagline: String = "小U 小游戏 · 扫码来战",
        nickname: String = "",
        cleared: Boolean = false,
    ): Bitmap {
        val (bmp, c) = paperCanvas()
        val shownName = gameName.ellipsizeCodePoints(12)
        c.paperHeader("XIAOU · 2027 NEW YEAR GAME", "2027")
        c.sectionLabel("小U 小游戏 · 跨年战绩")
        c.headline(shownName, 354f, if (shownName.codePointCount(0, shownName.length) > 6) 86f else 112f)
        c.byline(nickname, 432f)
        c.drawText("本局得分", MARGIN, 548f, tp(30f, INK_MUTED))
        val scoreText = "$score"
        c.bigFigure(scoreText, "分", 792f, if (scoreText.length >= 5) 212f else 250f)
        if (cleared) {
            c.captionLine("已通关 · 打到 2027", 858f, 34f, ACCENT, bold = true)
        } else {
            c.captionLine(tagline, 858f, 30f)
        }
        c.posterItem(
            "状态",
            if (cleared) "已通关 · 打到 2027" else "继续挑战",
            if (cleared) "挂科清零，G点1.0 永不出现！" else "把坏词全打掉，2027 一起上岸",
            920f,
        )
        c.posterItem("游戏", shownName, tagline, 1050f)
        if (cleared) {
            c.quoteBlock("满绩、A+、得奖拿到手软", 1250f, 46f)
            c.captionLine("所考皆上岸。", 1322f, 32f)
        } else {
            c.quoteBlock("把坏词全打掉", 1250f, 54f)
            c.captionLine("2027 一起上岸", 1322f, 32f)
        }
        c.paperFooter("小U 小游戏 · 扫码来战")
        return bmp
    }
}
