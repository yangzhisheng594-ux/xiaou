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

    /** 卡 3：小游戏战绩卡。 */
    fun gameResultCard(gameName: String, score: Int, tagline: String = "小U 小游戏 · 扫码来战"): Bitmap {
        val h = 1440
        val (bmp, c) = newCardCanvas(h)
        val shownName = gameName.ellipsizeCodePoints(12)
        c.center("小U · 狮山欢乐节特别版", W / 2f, 140f, tp(38f, MUTED))
        c.center(shownName, W / 2f, 340f, tp(if (shownName.length > 8) 80f else 120f, GOLD, bold = true))
        c.center("本局得分", W / 2f, 520f, tp(44f, MUTED))
        c.center("$score", W / 2f, 770f, tp(240f, WHITE, bold = true))
        c.center(tagline, W / 2f, 860f, tp(38f, SOFT))
        c.drawRect(80f, 920f, W - 80f, 923f, fill(0x33FFFFFF))
        val qr = NewYearShare.qrBitmap(NewYearShare.DOWNLOAD_URL, 360)
        if (qr != null) c.drawQr(qr, 120f, 1000f, 300f)
        qr?.recycle()
        c.drawText("扫码来战", 470f, 1110f, tp(50f, WHITE, bold = true))
        c.drawText("小U 小游戏 · $shownName", 470f, 1180f, tp(36f, GOLD))
        c.drawText("github.com/yangzhisheng594-ux/xiaou", 470f, 1240f, tp(26f, MUTED))
        return bmp
    }
}
