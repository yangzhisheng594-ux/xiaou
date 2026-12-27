package com.openschedule.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * 课程的本地文件（课件 / 教材 / 真题 / 录音）全部存在 filesDir/course_files/<课程>/<分类>/
 * 下，不联网、不依赖资料库后端。导入用系统文件选择器，原文件只复制一份进来。
 */
internal object CourseFiles {
    val CATEGORIES = listOf("课件", "教材", "真题", "录音")

    private fun safeId(courseId: String): String {
        val cleaned = courseId.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }
            .joinToString("").take(48)
        return "${cleaned}_${Integer.toHexString(courseId.hashCode())}"
    }

    fun dir(context: Context, courseId: String, category: String? = null): File {
        val base = File(File(context.filesDir, "course_files"), safeId(courseId))
        return if (category == null) base else File(base, category)
    }

    fun list(context: Context, courseId: String, category: String): List<File> =
        dir(context, courseId, category).listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun count(context: Context, courseId: String, category: String): Int = list(context, courseId, category).size

    fun import(context: Context, courseId: String, category: String, uris: List<Uri>): Int {
        val target = dir(context, courseId, category).apply { mkdirs() }
        var copied = 0
        uris.forEach { uri ->
            val raw = displayName(context, uri) ?: "文件_${System.currentTimeMillis()}"
            val name = sanitize(raw)
            val unique = uniqueName(target, name)
            val out = File(target, unique)
            val ok = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                    ?: error("empty stream")
            }.isSuccess
            if (ok) copied += 1 else out.delete()
        }
        return copied
    }

    fun delete(context: Context, file: File) {
        runCatching { file.delete() }
    }

    fun deleteAll(context: Context, courseId: String) {
        runCatching { dir(context, courseId).deleteRecursively() }
    }

    /** 用系统应用打开：先复制到 cache/course_import 避开 FileProvider 的 files-path 授权差异。 */
    fun open(context: Context, file: File): Boolean {
        val cacheDir = File(context.cacheDir, "course_import").apply { mkdirs() }
        cacheDir.listFiles()?.forEach { if (it.lastModified() < System.currentTimeMillis() - 24 * 3600_000L) it.delete() }
        val temp = File(cacheDir, file.name)
        val copied = runCatching { file.copyTo(temp, overwrite = true) }.isSuccess
        val target = if (copied) temp else file
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        }.getOrNull() ?: return false
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun sanitize(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.map { if (it in "\\/:*?\"<>|" || it.code < 32) '_' else it }.joinToString("").trim().trim('.')
        return cleaned.ifBlank { "未命名文件" }.take(80)
    }

    private fun uniqueName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (File(dir, "$stem ($i)$ext").exists()) i += 1
        return "$stem ($i)$ext"
    }
}