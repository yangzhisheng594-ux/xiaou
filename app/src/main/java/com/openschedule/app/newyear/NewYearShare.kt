package com.openschedule.app.newyear

import android.content.ClipData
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
import java.io.File
import java.io.FileOutputStream

/** 跨年分享：二维码生成、存相册、走 FileProvider 系统分享。全部纯本地，不联网。 */
internal object NewYearShare {
    /** 二维码指向：小U 最新 Release 下载页（扫码即下载）。 */
    const val DOWNLOAD_URL = "https://github.com/yangzhisheng594-ux/xiaou/releases/latest"

    fun safeFileName(raw: String): String {
        val cleaned = raw.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_' || c == '·') c else '-' }.joinToString("")
            .trim('-', '.', ' ')
        return cleaned.ifEmpty { "小U-分享卡" }.take(60)
    }

    fun qrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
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

    /** 写到 cache/share/ 再走 FileProvider 调系统分享面板。 */
    fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String): Boolean = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.lastModified() < System.currentTimeMillis() - 24 * 3600_000L) it.delete() }
        val file = File(dir, fileName)
        val written = FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!written || file.length() <= 0L) {
            runCatching { file.delete() }
            return@runCatching false
        }
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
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
}
