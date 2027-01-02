package com.openschedule.yuketang

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

/**
 * 把雨课堂课件页图片按顺序合成一份 PDF，保存到小U私有目录的 yuketang_courseware/。
 * 资料库（教材教辅）会把这个目录里的 PDF 直接列在「雨课堂课件」分类下。
 */
internal object YuketangDownloader {
    private const val PAGE_W = 842
    private const val PAGE_H = 595
    const val LIBRARY_DIR = "yuketang_courseware"

    suspend fun downloadPresentationPdf(
        context: Context,
        client: YktClient,
        lessonId: String,
        presentation: YktPresentation,
        sourceLabel: String = "",
    ): String = withContext(Dispatchers.IO) {
        val slides = client.slides(presentation.id, lessonId)
        if (slides.isEmpty()) throw YktException("这份课件没有页面")
        val pdf = PdfDocument()
        var pages = 0
        try {
            for (slide in slides) {
                val bitmap = fetchBitmap(client, absUrl(client.region.base, slide.cover))
                    ?: throw YktException("第 ${slide.index} 页图片下载失败，请检查网络后重试")
                try {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pages + 1).create())
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    val target = RectF(16f, 16f, PAGE_W - 16f, PAGE_H - 16f)
                    val scale = minOf(target.width() / bitmap.width, target.height() / bitmap.height)
                    val dw = bitmap.width * scale
                    val dh = bitmap.height * scale
                    val left = target.left + (target.width() - dw) / 2f
                    val top = target.top + (target.height() - dh) / 2f
                    canvas.drawBitmap(
                        bitmap,
                        null,
                        RectF(left, top, left + dw, top + dh),
                        Paint(Paint.FILTER_BITMAP_FLAG),
                    )
                    pdf.finishPage(page)
                    pages += 1
                } finally {
                    bitmap.recycle()
                }
            }
            val baseName = listOf(sourceLabel.trim(), presentation.title.trim().ifBlank { "雨课堂课件" })
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" · ")
            val fileName = "${sanitize(baseName)}.pdf"
            val outFile = savePdf(context, pdf, fileName)
            outFile.absolutePath
        } finally {
            pdf.close()
        }
    }

    private fun fetchBitmap(client: YktClient, url: String): Bitmap? {
        repeat(2) { attempt ->
            val bytes = runCatching {
                val req = Request.Builder().url(url)
                    .header("User-Agent", YktClient.UA)
                    .header("Referer", client.region.base + "/")
                    .build()
                YktClient.http.newCall(req).execute().use { res ->
                    if (res.isSuccessful) res.body.bytes() else null
                }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) return bmp
            }
            if (attempt == 0) Thread.sleep(400)
        }
        return null
    }

    private fun savePdf(context: Context, pdf: PdfDocument, fileName: String): File {
        val dir = File(context.filesDir, LIBRARY_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw YktException("无法创建资料目录")
        val outFile = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        try {
            FileOutputStream(tmp).use { pdf.writeTo(it) }
            if (outFile.exists() && !outFile.delete()) throw YktException("无法覆盖旧课件")
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw if (e is YktException) e else YktException("保存 PDF 失败：${e.message ?: "存储异常"}")
        }
        return outFile
    }

    private fun absUrl(base: String, cover: String): String = when {
        cover.startsWith("http://") || cover.startsWith("https://") -> cover
        cover.startsWith("//") -> "https:$cover"
        cover.startsWith("/") -> base + cover
        else -> "$base/$cover"
    }

    private fun sanitize(raw: String): String {
        val cleaned = raw.trim().map { ch ->
            if (ch in "\\/:*?\"<>|" || ch.code < 32) '_' else ch
        }.joinToString("").trim().trim('.')
        return cleaned.ifBlank { "雨课堂课件" }.take(60)
    }
}
