package com.openschedule.yuketang

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

/** 把雨课堂课件页图片按顺序合成一份 PDF，保存到系统「下载/小U/雨课堂课件」。 */
internal object YuketangDownloader {
    private const val PAGE_W = 842
    private const val PAGE_H = 595

    suspend fun downloadPresentationPdf(
        context: Context,
        client: YktClient,
        lessonId: String,
        presentation: YktPresentation,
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
            val safeTitle = sanitize(presentation.title.ifBlank { "雨课堂课件" })
            val fileName = "$safeTitle.pdf"
            val location = savePdf(context, pdf, fileName)
            location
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

    private fun savePdf(context: Context, pdf: PdfDocument, fileName: String): String {
        val relative = Environment.DIRECTORY_DOWNLOADS + "/小U/雨课堂课件"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw YktException("无法创建下载文件")
            try {
                resolver.openOutputStream(uri)?.use { out -> pdf.writeTo(out) }
                    ?: throw YktException("无法写入下载文件")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw if (e is YktException) e else YktException("保存 PDF 失败：${e.message ?: "存储异常"}")
            }
            return "$relative/$fileName"
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "小U/雨课堂课件").apply { mkdirs() }
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { pdf.writeTo(it) }
        return outFile.absolutePath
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
        return cleaned.ifBlank { "雨课堂课件" }.take(80)
    }
}
