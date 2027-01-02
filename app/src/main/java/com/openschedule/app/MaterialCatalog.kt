package com.openschedule.app

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.data.securePreferences
import com.openschedule.core.ui.MorphingLoading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

@Serializable
internal data class MaterialLink(
    val subject: String, val name: String, val url: String, val code: String = "", val date: String = "", val bytes: Long = 0,
) {
    val clipboard: String get() = url + if (code.isEmpty()) "" else "  提取码 $code"
    fun matches(query: String) = subject.contains(query, true) || name.contains(query, true)
}

private const val LIMIT = 1024 * 1024

/** 雨课堂下载到小U里的 PDF 课件，直接作为资料库「雨课堂课件」分类展示。 */
internal data class LocalMaterial(
    val subject: String,
    val name: String,
    val file: File,
    val date: String,
    val bytes: Long,
)

internal object CoursewareMaterials {
    const val SUBJECT = "雨课堂课件"
    // 与 plugin/yuketang YuketangDownloader.LIBRARY_DIR 保持一致。
    private const val DIR = "yuketang_courseware"

    fun list(context: Context): List<LocalMaterial> {
        val files = File(context.filesDir, DIR).listFiles()?.filter {
            it.isFile && it.extension.equals("pdf", ignoreCase = true)
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        return files.map { f ->
            LocalMaterial(
                subject = SUBJECT,
                name = f.name.removeSuffix(".pdf"),
                file = f,
                date = fmt.format(Date(f.lastModified())),
                bytes = f.length(),
            )
        }
    }
}

internal fun parseMaterials(data: String): List<MaterialLink> =
    validateMaterials(Json.decodeFromString<List<MaterialLink>>(data.removePrefix("\uFEFF")))

internal fun validateMaterials(rows: List<MaterialLink>): List<MaterialLink> {
    require(rows.size <= 2000)
    return rows.onEach { row ->
        require(row.subject.isNotBlank() && row.subject.length <= 60 && row.name.isNotBlank() && row.name.length <= 180)
        require((row.name + row.subject).none { it.isISOControl() })
        require(row.url.length <= 2048 && row.bytes in 0..1_000_000_000_000_000L)
        val link = URI(row.url)
        require(link.scheme == "https" && link.rawAuthority == "pan.baidu.com" && link.path.length > 1)
        require(row.code.isEmpty() || row.code.matches(Regex("[0-9A-Za-z]{4}")))
        if (row.date.isNotBlank()) LocalDate.parse(row.date)
    }.distinctBy { it.subject to it.url }
}

private fun InputStream.readCatalog(): List<MaterialLink> = use {
    val buffer = ByteArray(LIMIT + 1)
    var count = 0
    while (count < buffer.size) {
        val n = read(buffer, count, buffer.size - count)
        if (n < 0) break
        require(n > 0)
        count += n
    }
    require(count <= LIMIT)
    parseMaterials(buffer.decodeToString(0, count, throwOnInvalidSequence = true))
}

internal class MaterialCatalog(private val context: Context) {
    private val prefs by lazy { securePreferences(context, "xiaou_materials_v1") }
    private fun builtin() = context.assets.open("materials.json").readCatalog()
    fun load() = prefs.getString("links", null)?.let(::parseMaterials)
        ?: HotUpdateStore(context).cachedMaterials()
        ?: builtin()
    fun preview(uri: Uri) = requireNotNull(context.contentResolver.openInputStream(uri)).readCatalog().also { require(it.isNotEmpty()) }
    fun replace(rows: List<MaterialLink>): List<MaterialLink> {
        val updated = rows.ifEmpty { builtin() }
        check(prefs.edit().putString("links", if (rows.isEmpty()) null else Json.encodeToString(rows)).commit())
        return updated
    }
}

@Composable
internal fun MaterialImport(
    visible: Boolean,
    hasFiles: Boolean,
    onLoading: (Boolean) -> Unit = {},
    changed: (List<MaterialLink>) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { MaterialCatalog(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<List<MaterialLink>?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(busy) { onLoading(busy) }
    LaunchedEffect(store) {
        withContext(Dispatchers.IO) { runCatching { store.load() } }
            .onSuccess(changed).onFailure { error = "无法读取资料目录，可重新导入。" }
        busy = false
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = ""
            withContext(Dispatchers.IO) { runCatching { store.preview(uri) } }
                .onSuccess { preview = it }.onFailure { error = "未导入。请检查文件格式、日期、网盘链接和提取码。原清单保留。" }
            busy = false
        }
    }
    if (!visible) return
    if (busy) { MorphingLoading("正在读取…"); return }
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    Row(
        modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        TextButton(
            { pick.launch(arrayOf("application/json", "text/plain")) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        ) { Text("导入清单", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (hasFiles) TextButton(
            { preview = emptyList() },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        ) { Text("清除导入", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    preview?.let { rows ->
        val clear = rows.isEmpty()
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(if (clear) "清除导入的清单？" else "替换本机资料清单？") },
            text = { Text(if (clear) "清除后恢复内置目录" else
                "${rows.distinctBy { it.subject }.size} 个科目，${rows.size} 条资料。") },
            confirmButton = { TextButton({
                preview = null
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { store.replace(rows) } }
                        .onSuccess { changed(it); error = "" }.onFailure { error = "保存清单失败，请检查存储空间。" }
                    busy = false
                }
            }) { Text(if (clear) "确认清除" else "确认导入") } }, dismissButton = { TextButton({ preview = null }) { Text("取消") } })
    }
}
