package com.openschedule.plugin.hzau.affairs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** 社团 Logo 异步加载：内存 + 磁盘缓存、并发去重、失败保留首字占位。 */
internal object ClubLogoLoader {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "xiaou-club-logo").apply { isDaemon = true }
    }
    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val waiters = ConcurrentHashMap<String, MutableList<Waiter>>()
    private val queued = ConcurrentHashMap.newKeySet<String>()

    private data class Waiter(val view: ImageView, val onLoaded: (() -> Unit)?)

    fun load(context: Context, rawUrl: String, view: ImageView, onLoaded: (() -> Unit)? = null) {
        val url = rawUrl.trim()
        if (url.isBlank()) return
        view.tag = url
        memory.get(url)?.let {
            bind(view, url, it, onLoaded)
            return
        }
        val app = context.applicationContext
        val list = waiters.computeIfAbsent(url) { mutableListOf() }
        synchronized(list) {
            if (list.none { it.view === view }) list += Waiter(view, onLoaded)
        }
        if (!queued.add(url)) return
        val desired = (72f * app.resources.displayMetrics.density).toInt().coerceAtLeast(96)
        pool.execute {
            try {
                val bitmap = memory.get(url) ?: readDisk(app, url, desired) ?: download(app, url, desired)
                if (bitmap != null) memory.put(url, bitmap)
                main.post {
                    queued.remove(url)
                    val targets = waiters.remove(url).orEmpty()
                    if (bitmap != null) targets.forEach { bind(it.view, url, bitmap, it.onLoaded) }
                }
            } catch (_: Throwable) {
                queued.remove(url)
                waiters.remove(url)
            }
        }
    }

    private fun bind(view: ImageView, url: String, bitmap: Bitmap, onLoaded: (() -> Unit)?) {
        if (view.tag != url) return
        // 外层 FrameLayout 已有圆形 GradientDrawable 并开启 clipToOutline，ImageView 直接铺图即可被裁圆。
        view.setImageBitmap(bitmap)
        onLoaded?.invoke()
    }

    private fun cacheFile(context: Context, url: String): File {
        val dir = File(context.cacheDir, "club_logos").apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(dir, name)
    }

    private fun readDisk(context: Context, url: String, desired: Int): Bitmap? {
        val file = cacheFile(context, url)
        if (!file.isFile || file.length() !in 1..MAX_BYTES.toLong()) {
            if (file.isFile) file.delete()
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return decode(bytes, desired) ?: run {
            file.delete()
            null
        }
    }

    private fun download(context: Context, url: String, desired: Int): Bitmap? {
        if (!url.startsWith("https://")) return null
        val connection = (URL(Uri.encode(url, ":/-?&=#%")).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "xiaou/1.0")
            setRequestProperty("Accept", "image/*,*/*;q=0.8")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            if (connection.contentLengthLong > MAX_BYTES) return null
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BYTES) return null
                }
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return null
            runCatching {
                val file = cacheFile(context, url)
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    file.writeBytes(bytes)
                    tmp.delete()
                }
            }
            return decode(bytes, desired)
        } finally {
            connection.disconnect()
        }
    }

    private fun decode(bytes: ByteArray, desired: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        var sample = 1
        while (maxOf(width, height) / sample > desired * 2) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }
}
