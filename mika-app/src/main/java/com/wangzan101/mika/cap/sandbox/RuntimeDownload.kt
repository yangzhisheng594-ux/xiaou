package com.wangzan101.mika.cap.sandbox

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 运行环境（Alpine rootfs）按需下载：APK 不再内置 58MB 的 rootfs.tar.xz，
 * 首次真正用到沙箱/Agent 能力时从 GitHub Release 拉取、校验后缓存到 filesDir/runtime/。
 */
object RuntimeDownload {
    const val URL = "https://github.com/yangzhisheng594-ux/xiaou/releases/download/runtime-v1/rootfs.tar.xz"
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000

    fun cacheFile(context: Context): File = File(context.applicationContext.filesDir, "runtime/rootfs.tar.xz")

    fun isCached(context: Context): Boolean {
        val f = cacheFile(context)
        return f.isFile && f.length() == BundledRuntime.BYTES
    }

    /** 打开本地缓存；没有就下载（阻塞，调用方在 IO 线程）。下载完先验 SHA-256，不合格直接删掉报错。 */
    fun open(context: Context): InputStream {
        val target = cacheFile(context)
        if (isCached(context)) return FileInputStream(target)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "rootfs.tar.xz.part")
        if (part.exists()) part.delete()
        val conn = openConnection(URL, 0)
        try {
            if (conn.responseCode !in 200..299) {
                throw IOException("runtime download HTTP ${conn.responseCode}")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        total += n
                        if (total > BundledRuntime.BYTES) throw IOException("runtime package too large")
                    }
                }
            }
            if (part.length() != BundledRuntime.BYTES) {
                throw IOException("runtime size mismatch: ${part.length()} != ${BundledRuntime.BYTES}")
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(BundledRuntime.SHA256, ignoreCase = true)) {
                throw IOException("runtime sha256 mismatch")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IOException("runtime cache rename failed")
            return FileInputStream(target)
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String, depth: Int): HttpURLConnection {
        if (depth > 6) throw IOException("too many redirects")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.setRequestProperty("User-Agent", "XiaoU/Android")
        val code = conn.responseCode
        if (code in 301..308) {
            val next = conn.getHeaderField("Location") ?: throw IOException("redirect without location")
            conn.disconnect()
            val resolved = URL(URL(url), next).toString()
            return openConnection(resolved, depth + 1)
        }
        return conn
    }
}