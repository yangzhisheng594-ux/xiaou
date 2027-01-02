package com.openschedule.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.openschedule.yuketang.YktClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 本机课件文字识别：雨课堂保存的 PDF 没有文字层（每页是图片），用 PdfRenderer 渲染后跑内置 ML Kit（中/英）
 * 做 OCR；正在全屏查看的课件没有保存成 PDF 时直接下载页图 OCR。结果按文件或页图指纹缓存在 cacheDir。
 */
internal object XiaouDocText {
    private const val MAX_PAGES = 18
    private const val MAX_CHARS = 14_000
    private const val RENDER_W = 1400
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val chinese: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val latin: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** 读取一份本机 PDF 的文字；识别结果来自同目录缓存时直接返回。 */
    suspend fun fromPdf(context: Context, file: File): String {
        val key = "pdf:${file.absolutePath}:${file.lastModified()}:${file.length()}"
        val cached = cacheFile(context, key)
        if (cached.isFile && cached.length() > 0) return cached.readText().take(MAX_CHARS)
        val text = withContext(Dispatchers.IO) { renderAndRecognizePdf(file) }
        runCatching { cached.writeText(text) }
        return text.take(MAX_CHARS)
    }

    /** 读取当前打开课件的页图文字；[key] 标识这份课件，页图列表变了会重新识别。 */
    suspend fun fromImages(context: Context, key: String, urls: List<String>): String {
        val cacheKey = "img:$key:${urls.joinToString("|")}"
        val cached = cacheFile(context, cacheKey)
        if (cached.isFile && cached.length() > 0) return cached.readText().take(MAX_CHARS)
        val text = withContext(Dispatchers.IO) { fetchAndRecognizeImages(urls.take(MAX_PAGES)) }
        runCatching { cached.writeText(text) }
        return text.take(MAX_CHARS)
    }

    private fun cacheFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, "xiaou_ocr").apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, digest + ".txt")
    }

    private suspend fun renderAndRecognizePdf(file: File): String {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val out = StringBuilder()
        try {
            val pages = minOf(renderer.pageCount, MAX_PAGES)
            for (i in 0 until pages) {
                val page = renderer.openPage(i)
                val bitmap = try {
                    val w = RENDER_W
                    val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                } finally {
                    page.close()
                }
                val text = try {
                    recognize(bitmap)
                } finally {
                    bitmap.recycle()
                }.trim()
                if (text.isNotEmpty()) {
                    out.append("【第 ${i + 1} 页】\n").append(text).append("\n\n")
                }
            }
            if (out.isBlank()) return "（前 $pages 页没有识别到文字，可能是纯图片/照片页）"
            if (renderer.pageCount > MAX_PAGES) out.append("（共 ${renderer.pageCount} 页，只识别了前 $MAX_PAGES 页）")
            return out.toString().let { if (it.length > MAX_CHARS) it.take(MAX_CHARS) + "\n…（后面页省略）" else it }
        } finally {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }

    private suspend fun fetchAndRecognizeImages(urls: List<String>): String {
        val out = StringBuilder()
        for ((index, url) in urls.withIndex()) {
            val bytes = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", UA).build()
                YktClient.http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.bytes()
                }
            }.getOrNull() ?: continue
            val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: continue
            val text = try {
                recognize(bitmap)
            } finally {
                bitmap.recycle()
            }.trim()
            if (text.isNotEmpty()) {
                out.append("【第 ${index + 1} 页】\n").append(text).append("\n\n")
            }
        }
        if (out.isBlank()) return "（当前课件页图没有识别到文字）"
        return out.toString().let { if (it.length > MAX_CHARS) it.take(MAX_CHARS) + "\n…（后面页省略）" else it }
    }

    /** 中英文两套内置模型并行识别同一张位图，合并两边的文字；调用方负责 recycle。 */
    private suspend fun recognize(bitmap: Bitmap): String = coroutineScope {
        val image = InputImage.fromBitmap(bitmap, 0)
        val c = async { runCatching { read(chinese, image) }.getOrNull().orEmpty().trim() }
        val l = async { runCatching { read(latin, image) }.getOrNull().orEmpty().trim() }
        val chineseText = c.await()
        val latinText = l.await()
        when {
            chineseText.isBlank() -> latinText
            latinText.isBlank() -> chineseText
            else -> {
                val extra = latinText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it !in chineseText }
                    .filter { line -> line.length >= 2 }
                    .toList()
                if (extra.isEmpty()) chineseText else chineseText + "\n" + extra.joinToString("\n")
            }
        }
    }

    private suspend fun read(recognizer: TextRecognizer, image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image).addOnCompleteListener { task ->
                if (!cont.isActive) return@addOnCompleteListener
                if (task.isSuccessful) cont.resume(task.result?.text.orEmpty())
                else cont.resumeWithException(task.exception ?: IllegalStateException("OCR failed"))
            }
        }
}
