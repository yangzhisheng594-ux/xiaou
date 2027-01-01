package com.openschedule.app.newyear

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.openschedule.app.games.GameCloud
import java.io.File
import java.io.FileOutputStream

/** 跨年分享：二维码生成、存相册、朋友圈配图 + 文案 + 拉起微信。全部纯本地，不联网。 */
internal object NewYearShare {
    /** 二维码指向：小U 最新 Release 下载页（扫码即下载）。也是分享文案里的官网下载地址。 */
    const val DOWNLOAD_URL = "https://github.com/yangzhisheng594-ux/xiaou/releases/latest"

    /** 海报与文案里的短网址展示。 */
    const val SITE_LABEL = "github.com/yangzhisheng594-ux/xiaou"

    private const val PREFS = "xiaou_newyear"
    private const val KEY_SHARE_NICK = "share_nickname"
    private const val DEFAULT_NICK = "华农同学"

    data class ShareResult(
        val launched: Boolean,
        val viaWeChat: Boolean,
        val copied: Boolean,
        val imageReady: Boolean,
    )

    fun safeFileName(raw: String): String {
        val cleaned = raw.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_' || c == '·') c else '-' }.joinToString("")
            .trim('-', '.', ' ')
        return cleaned.ifEmpty { "小U-分享卡" }.take(60)
    }

    /** 清理用户署名：去掉控制字符和换行，最多 16 个字（码点）。 */
    fun cleanNickname(raw: String): String {
        val filtered = raw.filter { !it.isISOControl() }.replace(Regex("\\s+"), " ").trim()
        if (filtered.isEmpty()) return ""
        val count = filtered.codePointCount(0, filtered.length)
        return if (count <= 16) filtered else filtered.substring(0, filtered.offsetByCodePoints(0, 16)).trimEnd()
    }

    /** 朋友圈署名默认值：上次填的署名 > 小游戏昵称 > 调用方传入的教务姓名 > 华农同学。 */
    fun displayName(context: Context, fallback: String = ""): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = cleanNickname(prefs.getString(KEY_SHARE_NICK, "").orEmpty())
        if (saved.isNotBlank()) return saved
        val gameNick = cleanNickname(GameCloud.nick(context))
        if (gameNick.isNotBlank()) return gameNick
        val fromAccount = cleanNickname(fallback)
        if (fromAccount.isNotBlank()) return fromAccount
        return DEFAULT_NICK
    }

    /** 记住用户这次填的署名，后续彩蛋默认带上。 */
    fun rememberNickname(context: Context, raw: String): String {
        val name = cleanNickname(raw).ifBlank { DEFAULT_NICK }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SHARE_NICK, name).apply()
        return name
    }

    fun copyCaption(context: Context, caption: String): Boolean = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("小U朋友圈文案", caption))
        true
    }.getOrDefault(false)

    fun captionForTimetableFlip(nickname: String, courseCount: Int = 0, examCount: Int = 0): String {
        val name = cleanNickname(nickname).ifBlank { DEFAULT_NICK }
        val progress = when {
            examCount > 0 -> "2027 课表续上了，$courseCount 门课 + $examCount 场考试都在表里"
            courseCount > 0 -> "2027 课表续上了，$courseCount 门课继续陪我"
            else -> "2027 课表续上了，课程和考试都能在表里看"
        }
        return "$name 把课表翻到了 2027！$progress。新的一年，愿你门门满绩，挂科清零，所念皆上岸～\n下载小U：$DOWNLOAD_URL"
    }

    fun captionForFireworks(nickname: String): String {
        val name = cleanNickname(nickname).ifBlank { DEFAULT_NICK }
        return "$name 在小U收到了 2027 的新年烟花✨ 挂科清零，满绩上岸，所念皆如愿！\n下载小U：$DOWNLOAD_URL"
    }

    fun captionForGame(nickname: String, gameName: String, score: Int, cleared: Boolean): String {
        val name = cleanNickname(nickname).ifBlank { DEFAULT_NICK }
        return if (cleared) {
            "$name 在「$gameName」通关 2027！本局 $score 分，挂科清零，所念皆上岸～\n下载小U：$DOWNLOAD_URL"
        } else {
            "$name 在「$gameName」拿下 $score 分！快来挑战，一起打到 2027～\n下载小U：$DOWNLOAD_URL"
        }
    }

    fun qrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.H,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val off = y * w
            for (x in 0 until w) pixels[off + x] = if (matrix.get(x, y)) 0xFF0B1026.toInt() else 0xFFFFFFFF.toInt()
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** 存进系统相册：Pictures/小U/。 */
    fun saveToGallery(context: Context, bitmap: Bitmap, displayName: String): Boolean = runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/小U")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { os -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, os) } == true
        }.getOrDefault(false)
        if (ok) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            val visible = runCatching { resolver.update(uri, values, null, null) > 0 }.getOrDefault(false)
            if (!visible) {
                runCatching { resolver.delete(uri, null, null) }
                false
            } else true
        } else {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }.getOrDefault(false)

    private fun writeShareUri(context: Context, bitmap: Bitmap, fileName: String): Uri {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        val base = safeFileName(fileName.removeSuffix(".png").removeSuffix(".PNG"))
        val file = File(dir, "$base.png")
        val written = FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!written || file.length() <= 0L) {
            runCatching { file.delete() }
            error("share image write failed")
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** 写到 cache/share/ 再走 FileProvider 调系统分享面板。 */
    fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String): Boolean = runCatching {
        val uri: Uri = writeShareUri(context, bitmap, fileName)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "share", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "分享到").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    /**
     * 分享到朋友圈：文案复制到剪贴板，配图写入 cache 并带 URI 授权唤起微信；
     * 微信未安装或拉起失败时退回系统分享面板。无需微信开放平台 AppID，纯本地。
     */
    fun shareToMoments(
        context: Context,
        bitmap: Bitmap,
        fileName: String,
        caption: String,
    ): ShareResult {
        val copied = copyCaption(context, caption)
        val uri = runCatching { writeShareUri(context, bitmap, fileName) }.getOrNull()
            ?: return ShareResult(launched = false, viaWeChat = false, copied = copied, imageReady = false)
        val base = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, caption)
            putExtra(Intent.EXTRA_SUBJECT, "小U · 2027 狮山欢乐节")
            clipData = ClipData.newUri(context.contentResolver, "小U分享卡", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val wechat = Intent(base).apply {
            setPackage("com.tencent.mm")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedWeChat = runCatching { context.startActivity(wechat); true }.getOrDefault(false)
        if (launchedWeChat) return ShareResult(launched = true, viaWeChat = true, copied = copied, imageReady = true)

        val chooser = Intent.createChooser(
            Intent(base).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
            "分享到朋友圈",
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val launchedFallback = runCatching { context.startActivity(chooser); true }.getOrDefault(false)
        return ShareResult(launched = launchedFallback, viaWeChat = false, copied = copied, imageReady = true)
    }
}
