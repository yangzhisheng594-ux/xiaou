package com.openschedule.app.newyear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 跨年分享卡：用 Android Canvas 直接画 1080 宽的竖版长图，不依赖 Compose 截图环境。 */
internal object NewYearCards {
    const val W = 1080
    const val H = 1920

    private const val GOLD = 0xFFF5C451.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val MUTED = 0xFFB9C2DA.toInt()
    private const val SOFT = 0xFFD7DCF0.toInt()
    private const val GREEN = 0xFF34D399.toInt()

    private fun tp(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            this.textAlign = align
            typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width
    }

    private fun newCardCanvas(height: Int): Pair<Bitmap, Canvas> {
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(0xFF0B1026.toInt(), 0xFF1B1F4B.toInt(), 0xFF3B1D63.toInt()),
                floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, W.toFloat(), height.toFloat(), bg)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W * 0.86f, height * 0.12f, 420f,
                intArrayOf(0x55F5C451, 0x00F5C451), null, Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(W * 0.86f, height * 0.12f, 420f, glow)
        val rnd = Random(2027L)
        val star = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(70) {
            star.color = if (it % 5 == 0) 0x66F5C451 else 0x33FFFFFF
            c.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * height * 0.9f, 1.5f + rnd.nextFloat() * 3.5f, star)
        }
        return bmp to c
    }

    private fun Canvas.center(text: String, cx: Float, baseline: Float, p: TextPaint) {
        val old = p.textAlign
        p.textAlign = Paint.Align.CENTER
        drawText(text, cx, baseline, p)
        p.textAlign = old
    }

    private fun Canvas.wrap(
        text: String, top: Float, width: Int, p: TextPaint,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, lineMult: Float = 1f,
    ): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(align).setIncludePad(false).setLineSpacing(0f, lineMult).build()
        save()
        translate((W - width) / 2f, top)
        layout.draw(this)
        restore()
        return top + layout.height
    }

    private fun String.ellipsizeCodePoints(max: Int): String {
        val count = codePointCount(0, length)
        if (count <= max) return this
        return substring(0, offsetByCodePoints(0, max - 1)) + "…"
    }

    private fun ellipsizeToWidth(text: String, paint: TextPaint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) end--
        if (end > 1 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun Canvas.drawQr(qr: Bitmap, left: Float, top: Float, size: Float) {
        drawRoundRect(RectF(left, top, left + size, top + size), 30f, 30f, fill(WHITE))
        val pad = size * 0.055f
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        drawBitmap(qr, null, RectF(left + pad, top + pad, left + size - pad, top + size - pad), bmpPaint)
    }

    /** 卡片底部：二维码 + 扫码文案。 */
    private fun Canvas.footer(qr: Bitmap?, headline: String, sub: String) {
        drawRect(80f, 1400f, W - 80f, 1403f, fill(0x33FFFFFF))
        if (qr != null) drawQr(qr, 80f, 1450f, 330f)
        qr?.recycle()
        val tx = 470f
        drawText(headline, tx, 1560f, tp(48f, WHITE, bold = true))
        drawText(sub, tx, 1630f, tp(36f, GOLD))
        drawText("github.com/yangzhisheng594-ux/xiaou", tx, 1690f, tp(27f, MUTED))
        center("狮山欢乐节特别版 · 小U 跨年", W / 2f, 1870f, tp(28f, 0x80FFFFFF.toInt()))
    }

    /** 卡 1：2026 课表画像（9:16）。 */
    fun portraitCard(p: TimetablePortrait, verdict: String): Bitmap {
        val (bmp, c) = newCardCanvas(H)
        c.center("小U · 2026 课表画像", W / 2f, 150f, tp(40f, MUTED))
        c.center("2026", W / 2f, 400f, tp(230f, GOLD, bold = true))
        c.center("我的课表画像", W / 2f, 495f, tp(62f, WHITE, bold = true))
        c.drawRect(80f, 545f, W - 80f, 548f, fill(0x33FFFFFF))

        val cols = listOf(
            Triple("${p.courseCount}", "门课", 230f),
            Triple("${p.totalPeriods}", "节课 · 全年", 540f),
            Triple("${p.heaviestWeek}", "节 · 最狠一周", 850f),
        )
        for ((value, label, cx) in cols) {
            c.center(value, cx, 720f, tp(112f, WHITE, bold = true))
            c.center(label, cx, 778f, tp(30f, MUTED))
        }
        c.drawRect(80f, 840f, W - 80f, 843f, fill(0x26FFFFFF))
        c.center("最早 ${p.earliestStart} · 最晚 ${p.latestEnd} · 最长连堂 ${p.longestStreak} 节", W / 2f, 930f, tp(38f, SOFT))
        c.center("跑过 ${p.buildingCount} 栋教学楼 · ${p.earlyWeeks} 周有早八 · 约 ${p.totalHours} 小时", W / 2f, 1000f, tp(38f, SOFT))

        c.wrap("「$verdict」", 1080f, 920, tp(50f, WHITE, bold = true), Layout.Alignment.ALIGN_CENTER, 1.25f)

        c.footer(NewYearShare.qrBitmap(NewYearShare.DOWNLOAD_URL, 360), "小U · 华农校园助手", "扫码生成你的 2026 课表画像")
        return bmp
    }

    /** 卡 2：期末作战图（课表课程名 × materials.json）。 */
    fun examBattleCard(summary: BattleSummary): Bitmap {
        val (bmp, c) = newCardCanvas(H)
        c.center("小U · 期末作战图", W / 2f, 150f, tp(40f, MUTED))
        c.center("期末作战图", W / 2f, 295f, tp(108f, WHITE, bold = true))
        c.center(
            "${summary.totalCourses} 门课 · ${summary.coveredCourses} 门有资料 · 共 ${summary.totalLinks} 条",
            W / 2f, 375f, tp(40f, GOLD),
        )
        c.drawRect(80f, 425f, W - 80f, 428f, fill(0x33FFFFFF))

        val rows = summary.rows
        if (rows.isEmpty()) {
            c.center("课表里还没有课。2027 再来。", W / 2f, 640f, tp(46f, MUTED))
        } else {
            val maxRows = 10
            var y = 505f
            val rowH = 82f
            for (r in rows.take(maxRows)) {
                val dotY = y - 15f
                if (r.hasMaterials) c.drawCircle(112f, dotY, 15f, fill(GREEN)) else c.drawCircle(112f, dotY, 13f, stroke(0x66FFFFFF, 4f))
                val right = if (r.hasMaterials) {
                    "资料 ${r.links} 条" + (if (r.examLinks > 0) " · 期末 ${r.examLinks}" else "")
                } else "暂无"
                val rightPaint = tp(34f, if (r.hasMaterials) GOLD else 0xFF7C86A3.toInt(), align = Paint.Align.RIGHT)
                val namePaint = tp(44f, if (r.hasMaterials) WHITE else 0xFF9AA5C4.toInt(), bold = r.hasMaterials)
                val nameMaxWidth = (W - 88f - rightPaint.measureText(right) - 24f) - 152f
                val name = ellipsizeToWidth(r.courseName, namePaint, nameMaxWidth.coerceAtLeast(120f))
                c.drawText(name, 152f, y, namePaint)
                c.drawText(right, W - 88f, y, rightPaint)
                y += rowH
            }
            if (rows.size > maxRows) {
                c.drawText("… 还有 ${rows.size - maxRows} 门没列完", 152f, 1300f, tp(32f, MUTED))
            }
            c.center(
                "数据来自小U资料库 · 对不上的课标「暂无」",
                W / 2f,
                if (rows.size > maxRows) 1358f else 1340f,
                tp(28f, 0xFF8E97B5.toInt()),
            )
        }

        c.footer(NewYearShare.qrBitmap(NewYearShare.DOWNLOAD_URL, 360), "小U · 华农校园助手", "扫码生成你的期末作战图")
        return bmp
    }

    // ─────────────────────────── 跨年彩蛋结束页 · 朋友圈海报（统一 1080×1920） ───────────────────────────

    private const val SOFT_GOLD = 0xFFFFE2A6.toInt()
    private const val CARD_URL_LABEL = NewYearShare.SITE_LABEL

    private fun festiveCanvas(height: Int = H): Pair<Bitmap, Canvas> {
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, W.toFloat(), height.toFloat(),
                intArrayOf(0xFF071233.toInt(), 0xFF1C1760.toInt(), 0xFF55206E.toInt(), 0xFF8E2D5C.toInt()),
                floatArrayOf(0f, 0.38f, 0.74f, 1f), Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, W.toFloat(), height.toFloat(), bg)
        c.drawCircle(W * 0.88f, 250f, 520f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(W * 0.88f, 250f, 520f, intArrayOf(0x66FFC76B, 0x00FFC76B), null, Shader.TileMode.CLAMP)
        })
        c.drawCircle(W * 0.12f, height * 0.64f, 560f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(W * 0.12f, height * 0.64f, 560f, intArrayOf(0x405CE1FF, 0x005CE1FF), null, Shader.TileMode.CLAMP)
        })
        c.drawCircle(W * 0.82f, height * 0.86f, 480f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(W * 0.82f, height * 0.86f, 480f, intArrayOf(0x3DFF6AD5, 0x00FF6AD5), null, Shader.TileMode.CLAMP)
        })
        val rnd = Random(2027L)
        val star = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(72) {
            star.color = when {
                it % 7 == 0 -> 0x77FFE2A6.toInt()
                it % 3 == 0 -> 0x3DFFFFFF
                else -> 0x2EFFFFFF
            }
            c.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * height * 0.92f, 1.5f + rnd.nextFloat() * 3.1f, star)
        }
        return bmp to c
    }

    private fun Canvas.drawMomentBurst(cx: Float, cy: Float, radius: Float, color: Int, rays: Int, seed: Int) {
        val rnd = Random(seed * 7919L + 2027L)
        val line = stroke(color, 3.2f)
        val dot = fill(color)
        for (i in 0 until rays) {
            val a = (i * (2.0 * PI / rays)).toFloat() + (rnd.nextFloat() - 0.5f) * 0.16f
            val inner = radius * (0.30f + rnd.nextFloat() * 0.18f)
            val outer = radius * (0.70f + rnd.nextFloat() * 0.30f)
            line.alpha = 46 + rnd.nextInt(78)
            dot.alpha = 90 + rnd.nextInt(110)
            drawLine(cx + cos(a) * inner, cy + sin(a) * inner, cx + cos(a) * outer, cy + sin(a) * outer, line)
            drawCircle(cx + cos(a) * outer, cy + sin(a) * outer, 4.2f + rnd.nextFloat() * 2.6f, dot)
        }
    }

    private fun Canvas.glowText(text: String, cx: Float, baseline: Float, size: Float, color: Int) {
        val p = tp(size, color, bold = true, align = Paint.Align.CENTER)
        p.setShadowLayer(34f, 0f, 10f, 0x66FF9A3D)
        drawText(text, cx, baseline, p)
    }

    private fun Canvas.drawNicknameBadge(nickname: String, centerY: Float, prefix: String = "来自") {
        val name = NewYearShare.cleanNickname(nickname).ifBlank { "华农同学" }
        val label = "$prefix @$name"
        val p = tp(36f, WHITE, bold = true, align = Paint.Align.CENTER)
        val textW = p.measureText(label)
        val pad = 38f
        val left = ((W - textW) / 2f - pad).coerceAtLeast(64f)
        val right = ((W + textW) / 2f + pad).coerceAtMost(W - 64f)
        val rect = RectF(left, centerY - 36f, right, centerY + 36f)
        drawRoundRect(rect, 999f, 999f, fill(0x2EFFFFFF))
        drawRoundRect(rect, 999f, 999f, stroke(0x88FFE1A6.toInt(), 2.5f))
        val fm = p.fontMetrics
        drawText(label, W / 2f, centerY - (fm.ascent + fm.descent) / 2f, p)
    }

    private fun Canvas.drawCenterPill(
        label: String, centerY: Float, textSize: Float,
        bgColor: Int, borderColor: Int, textColor: Int,
    ) {
        val p = tp(textSize, textColor, bold = true, align = Paint.Align.CENTER)
        val textW = p.measureText(label)
        val pad = 34f
        val left = ((W - textW) / 2f - pad).coerceAtLeast(80f)
        val right = ((W + textW) / 2f + pad).coerceAtMost(W - 80f)
        val h = textSize * 0.92f
        val rect = RectF(left, centerY - h, right, centerY + h)
        drawRoundRect(rect, 999f, 999f, fill(bgColor))
        drawRoundRect(rect, 999f, 999f, stroke(borderColor, 2.5f))
        val fm = p.fontMetrics
        drawText(label, W / 2f, centerY - (fm.ascent + fm.descent) / 2f, p)
    }

    private fun Canvas.drawMomentStats(cols: List<Triple<String, String, Float>>, top: Float, bottom: Float) {
        val rect = RectF(84f, top, W - 84f, bottom)
        drawRoundRect(rect, 44f, 44f, fill(0x1FFFFFFF))
        drawRoundRect(rect, 44f, 44f, stroke(0x3DFFFFFF, 2f))
        for (i in 1 until cols.size) {
            val x = 84f + (W - 168f) * i / cols.size
            drawLine(x, top + 42f, x, bottom - 42f, stroke(0x2EFFFFFF, 2f))
        }
        val valueY = top + (bottom - top) * 0.54f
        val labelY = top + (bottom - top) * 0.81f
        for ((value, label, cx) in cols) {
            center(value, cx, valueY, tp(74f, WHITE, bold = true))
            center(label, cx, labelY, tp(30f, MUTED))
        }
    }

    /** 底部固定区：二维码 + 官网地址 + 下载提示。 */
    private fun Canvas.momentFooter(title: String, sub: String) {
        drawRect(84f, 1368f, W - 84f, 1371f, fill(0x33FFFFFF))
        val qr = NewYearShare.qrBitmap(NewYearShare.DOWNLOAD_URL, 360)
        if (qr != null) drawQr(qr, 84f, 1430f, 330f)
        qr?.recycle()
        val tx = 466f
        drawText(title, tx, 1545f, tp(50f, WHITE, bold = true))
        drawText(sub, tx, 1610f, tp(30f, GOLD))
        drawText(CARD_URL_LABEL, tx, 1674f, tp(24f, MUTED))
        drawText("扫码直接下载小U最新版", tx, 1720f, tp(28f, SOFT))
        center("狮山欢乐节特别版 · 小U 跨年", W / 2f, 1850f, tp(28f, 0x99FFFFFF.toInt()))
    }

    /** 卡 3：彩蛋①「课表翻转」翻到 2027 后的朋友圈海报。 */
    fun timetableFlipCard(nickname: String, courseCount: Int, examCount: Int): Bitmap {
        val (bmp, c) = festiveCanvas()
        c.drawMomentBurst(158f, 430f, 230f, 0x88FFC76B.toInt(), 20, 11)
        c.drawMomentBurst(928f, 530f, 260f, 0x885CE1FF.toInt(), 22, 23)
        c.center("小U · 2027 狮山欢乐节", W / 2f, 128f, tp(38f, MUTED))
        c.drawNicknameBadge(nickname, 204f)
        c.glowText("2027", W / 2f, 520f, 236f, GOLD)
        c.center("我的课表翻篇了", W / 2f, 632f, tp(76f, WHITE, bold = true))
        c.center("2026-2027 学年继续 · 课程和考试同表", W / 2f, 708f, tp(35f, SOFT_GOLD))
        c.drawMomentStats(
            listOf(
                Triple("$courseCount", "门课程", 236f),
                Triple("$examCount", "场考试", 540f),
                Triple("2027", "继续陪你", 844f),
            ),
            top = 780f, bottom = 1016f,
        )
        c.center("课表翻到 2027", W / 2f, 1118f, tp(54f, WHITE, bold = true))
        c.center("挂科清零，所念皆上岸", W / 2f, 1194f, tp(46f, GOLD, bold = true))
        c.center("长按识别二维码，翻你的 2027 课表", W / 2f, 1272f, tp(31f, MUTED))
        c.momentFooter("扫码下载小U", "翻你的 2027 课表")
        return bmp
    }

    /** 卡 4：跨年烟花彩蛋结束后的朋友圈海报。 */
    fun fireworksCard(nickname: String): Bitmap {
        val (bmp, c) = festiveCanvas()
        c.drawMomentBurst(160f, 390f, 260f, 0x99FFC76B.toInt(), 22, 7)
        c.drawMomentBurst(902f, 470f, 290f, 0x99FF6AD5.toInt(), 24, 31)
        c.drawMomentBurst(540f, 260f, 170f, 0x885CE1FF.toInt(), 18, 43)
        c.center("小U · 2027 狮山欢乐节", W / 2f, 128f, tp(38f, MUTED))
        c.drawNicknameBadge(nickname, 204f)
        c.glowText("2027", W / 2f, 520f, 236f, GOLD)
        c.center("新年快乐", W / 2f, 642f, tp(88f, WHITE, bold = true))
        c.center("刚在小U收到一场 2027 的烟花", W / 2f, 722f, tp(38f, SOFT))
        val panel = RectF(96f, 800f, W - 96f, 1210f)
        c.drawRoundRect(panel, 46f, 46f, fill(0x1FFFFFFF))
        c.drawRoundRect(panel, 46f, 46f, stroke(0x3DFFFFFF, 2f))
        c.center("挂科清零 · 满绩上岸", W / 2f, 900f, tp(56f, WHITE, bold = true))
        c.center("所念皆如愿，所行皆坦途", W / 2f, 990f, tp(48f, GOLD, bold = true))
        c.center("2027，继续闪闪发光", W / 2f, 1080f, tp(40f, SOFT))
        c.center("狮子山下的新年，一起上岸", W / 2f, 1150f, tp(31f, MUTED))
        c.momentFooter("扫码下载小U", "一起看 2027 的烟花")
        return bmp
    }

    /** 卡 5：小游戏战绩 / 2027 上岸战机通关后的朋友圈海报。 */
    fun gameResultCard(
        gameName: String,
        score: Int,
        tagline: String = "小U 小游戏 · 扫码来战",
        nickname: String = "",
        cleared: Boolean = false,
    ): Bitmap {
        val (bmp, c) = festiveCanvas()
        c.drawMomentBurst(150f, 390f, 230f, 0x88FFC76B.toInt(), 20, 13)
        c.drawMomentBurst(930f, 470f, 250f, 0x885CE1FF.toInt(), 22, 29)
        val shownName = gameName.ellipsizeCodePoints(12)
        c.center("小U · 狮山欢乐节特别版", W / 2f, 128f, tp(38f, MUTED))
        c.drawNicknameBadge(nickname.ifBlank { "小U玩家" }, 204f)
        c.center(shownName, W / 2f, if (shownName.length > 8) 398f else 410f, tp(if (shownName.length > 8) 86f else 112f, GOLD, bold = true))
        if (cleared) {
            c.drawCenterPill("已通关 · 打到 2027", 486f, 40f, 0x3334D399, 0x9934D399.toInt(), 0xFFC8FFE6.toInt())
        }
        c.center("本局得分", W / 2f, 566f, tp(40f, MUTED))
        c.center("$score", W / 2f, 790f, tp(224f, WHITE, bold = true))
        c.center(tagline, W / 2f, 876f, tp(36f, SOFT))
        if (cleared) {
            c.center("挂科清零，G点1.0 永不出现！", W / 2f, 1020f, tp(46f, WHITE, bold = true))
            c.center("满绩、A+、得奖拿到手软，所考皆上岸！", W / 2f, 1092f, tp(36f, GOLD))
        } else {
            c.center("把坏词全打掉，2027 一起上岸", W / 2f, 1040f, tp(40f, GOLD, bold = true))
        }
        c.momentFooter("扫码来战", "小U 小游戏 · $shownName")
        return bmp
    }
}
