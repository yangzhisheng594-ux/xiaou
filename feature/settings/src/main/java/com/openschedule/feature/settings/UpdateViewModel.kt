package com.openschedule.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.OpsAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.max

data class UpdateInfo(
    val version: String,
    val title: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val mirrors: List<String> = emptyList(),
    val forced: Boolean = false,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val progress: Float, val info: UpdateInfo? = null) : UpdateState
    data class Ready(
        val info: UpdateInfo,
        val file: File,
        val verified: Boolean,
    ) : UpdateState
    /** 下载失败但保留版本信息，弹层不用关，用户可以直接重试下载。 */
    data class DownloadFailed(val info: UpdateInfo, val message: String) : UpdateState
    data class Failed(val message: String) : UpdateState
}

class UpdateViewModel(
    private val context: Context,
) : ViewModel() {

    val currentVersion: String = appVersionName(context)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _ignoredVersion = MutableStateFlow(prefs.getString(KEY_IGNORED_VERSION, null))
    val ignoredVersion: StateFlow<String?> = _ignoredVersion.asStateFlow()

    private val _ignoredUntil = MutableStateFlow(prefs.getLong(KEY_IGNORED_UNTIL, 0L))
    val ignoredUntil: StateFlow<Long> = _ignoredUntil.asStateFlow()

    private var job: Job? = null

    fun autoCheck() {
        if (_state.value is UpdateState.Idle) check()
    }

    fun ignoreCurrentUpdate() {
        val info = when (val current = _state.value) {
            is UpdateState.Available -> current.info
            is UpdateState.DownloadFailed -> current.info
            else -> return
        }
        val until = System.currentTimeMillis() + IGNORE_MILLIS
        prefs.edit()
            .putString(KEY_IGNORED_VERSION, info.version)
            .putLong(KEY_IGNORED_UNTIL, until)
            .apply()
        _ignoredVersion.value = info.version
        _ignoredUntil.value = until
    }

    fun check() {
        if (_state.value is UpdateState.Downloading) return
        job?.cancel()
        _state.value = UpdateState.Checking
        job = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { fetchManifest() }
                val current = parseAppVersion(currentVersion)
                val latest = parseAppVersion(info.version)
                if (current == null || latest == null) {
                    _state.value = UpdateState.Failed("版本号格式无法识别")
                } else if (latest > current) {
                    _state.value = if (info.apkUrl.isBlank() || !info.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
                        UpdateState.Failed("新版本尚未发布可校验的安装包，请稍后再试")
                    } else UpdateState.Available(info)
                } else {
                    _state.value = UpdateState.UpToDate(currentVersion, info.version)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                AppLog.w("Update", "检查更新失败: ${error.message}")
                OpsAlert.report(context, "update_check", "检查更新失败：${error.message ?: error.javaClass.simpleName}")
                _state.value = UpdateState.Failed(
                    error.message ?: "检查更新失败，请检查网络",
                )
            }
        }
    }

    fun download() {
        val info = when (val current = _state.value) {
            is UpdateState.Available -> current.info
            is UpdateState.DownloadFailed -> current.info
            else -> return
        }
        if (_state.value is UpdateState.Downloading) return
        job?.cancel()
        _state.value = UpdateState.Downloading(0f, info)
        job = viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { downloadApk(info) }
                _state.value = UpdateState.Ready(
                    info = info,
                    file = file.first,
                    verified = file.second,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                AppLog.w("Update", "下载更新失败: ${error.message}")
                OpsAlert.report(
                    context,
                    "update_download",
                    "下载更新失败：${error.message ?: error.javaClass.simpleName}",
                    "version=${info.version} 全部线路下载失败",
                )
                _state.value = UpdateState.DownloadFailed(
                    info = info,
                    message = friendlyDownloadMessage(error),
                )
            }
        }
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Opens the system installer; a confirmation dialog is always required by Android. */
    fun install(): Boolean {
        val ready = _state.value as? UpdateState.Ready ?: return false
        if (!ready.verified || !ready.file.isFile) return false
        val length = ready.file.length()
        if (length < 100_000L) return false
        if (ready.info.sizeBytes > 0L && length != ready.info.sizeBytes) return false
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", ready.file)
        }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_RETURN_RESULT, false)
        }
        return runCatching {
            context.startActivity(intent)
        }.isSuccess
    }

    fun openReleasePage() {
        val url = when (val current = state.value) {
            is UpdateState.Available -> current.info.pageUrl
            is UpdateState.DownloadFailed -> current.info.pageUrl
            else -> RELEASES_PAGE
        }.takeIf { it.startsWith("https://") } ?: RELEASES_PAGE
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun fetchManifest(): UpdateInfo {
        var lastError: Throwable? = null
        for (baseUrl in MANIFEST_URLS) {
            try {
                return fetchManifestFrom(baseUrl)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
                AppLog.w("Update", "更新清单获取失败 $baseUrl: ${error.message}")
            }
        }
        throw lastError ?: IOException("更新清单获取失败")
    }

    private fun fetchManifestFrom(baseUrl: String): UpdateInfo {
        val separator = if ('?' in baseUrl) '&' else '?'
        val url = "$baseUrl${separator}t=${System.currentTimeMillis()}"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 8_000
        connection.requestMethod = "GET"
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "XiaoU-Update")
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("Pragma", "no-cache")
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("更新服务 HTTP ${connection.responseCode}")
            }
            val raw = connection.inputStream.bufferedReader(Charsets.UTF_8).use { readTextLimited(it, MAX_MANIFEST_CHARS) }
            return parseUpdateInfo(raw)
        } finally {
            connection.disconnect()
        }
    }

    private fun readTextLimited(reader: java.io.Reader, limit: Int): String {
        val out = StringBuilder()
        val buf = CharArray(4096)
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            if (out.length + n > limit) throw IOException("更新清单过大")
            out.append(buf, 0, n)
        }
        return out.toString()
    }

    private suspend fun downloadApk(info: UpdateInfo): Pair<File, Boolean> {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = info.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "XiaoU-$safeVersion.apk")
        val expected = info.sha256.trim().lowercase()
        if (!expected.matches(Regex("[0-9a-f]{64}"))) {
            throw IOException("这个版本缺少安装包校验值")
        }
        // 上次已经下完并核对过的同一个包，直接拿来安装。
        if (target.isFile && sha256Hex(target) == expected) return target to true
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".part") }?.forEach { it.delete() }

        val urls = buildUpdateDownloadUrls(info.apkUrl, info.mirrors)
        if (urls.isEmpty()) throw IOException("没有可用的下载线路")
        var lastError: Throwable? = null
        for (url in urls) {
            try {
                return downloadApkFrom(info, url, target, expected) to true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
                AppLog.w("Update", "下载失败 $url: ${error.message}")
                _state.value = UpdateState.Downloading(0f, info)
            }
        }
        throw IOException("下载失败，已尝试全部 ${urls.size} 个线路", lastError)
    }

    private suspend fun downloadApkFrom(
        info: UpdateInfo,
        url: String,
        target: File,
        expectedSha256: String,
    ): File {
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.part")
        val http = URL(url).openConnection() as HttpURLConnection
        val job = currentCoroutineContext()[Job]
        val cancelHook = job?.invokeOnCompletion {
            if (job.isCancelled) runCatching { http.disconnect() }
        }
        try {
            http.connectTimeout = 15_000
            http.readTimeout = 45_000
            http.requestMethod = "GET"
            http.instanceFollowRedirects = true
            http.setRequestProperty("User-Agent", "XiaoU-Update")
            http.setRequestProperty("Accept", "application/octet-stream")
            if (http.responseCode !in 200..299) {
                throw IOException("下载 HTTP ${http.responseCode}")
            }
            val contentLength = http.contentLengthLong
            if (contentLength > MAX_UPDATE_APK_BYTES) throw IOException("安装包超过大小上限")
            val total = contentLength.takeIf { it > 0 } ?: info.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            var shown = -1
            http.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        if (copied > MAX_UPDATE_APK_BYTES) throw IOException("安装包超过大小上限")
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        val percent = if (total > 0) {
                            max(0, ((copied * 100) / total).toInt()).coerceAtMost(100)
                        } else {
                            0
                        }
                        if (percent != shown && (percent == 100 || percent % 2 == 0)) {
                            shown = percent
                            _state.value = UpdateState.Downloading(percent / 100f, info)
                        }
                    }
                }
            }
            if (info.sizeBytes > 0L && copied != info.sizeBytes) {
                throw IOException("安装包大小与更新清单不一致")
            }
            if (copied < 100_000L) throw IOException("下载内容不是有效安装包")
            val header = ByteArray(2)
            temp.inputStream().use { input -> input.read(header) }
            if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                throw IOException("下载内容不是有效安装包")
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (!hash.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("安装包校验没通过")
            }
            if (target.isFile) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return target
        } finally {
            cancelHook?.dispose()
            http.disconnect()
            if (temp.isFile) temp.delete()
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun friendlyDownloadMessage(error: Throwable): String =
        if (error.message?.contains("校验") == true || error.message?.contains("大小与更新清单") == true) {
            "安装包校验没通过，已自动丢弃，请重试"
        } else {
            "下载失败，已自动尝试全部线路，请检查网络后重试"
        }

    private fun appVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.0" }

    private companion object {
        const val PREFS_NAME = "openschedule_update"
        const val KEY_IGNORED_VERSION = "ignored_version"
        const val KEY_IGNORED_UNTIL = "ignored_until"
        const val IGNORE_MILLIS = 48L * 60 * 60 * 1000
        const val MAX_MANIFEST_CHARS = 256 * 1024
        const val RELEASES_PAGE = "https://github.com/yangzhisheng594-ux/xiaou/releases"
        // 更新清单固定读 main 分支的 update.json（feat/xiaou-android 已清理，原地址 404 导致检查更新静默失效）。
        val MANIFEST_URLS = listOf(
            "https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/update.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/update.json",
            "https://ghproxy.net/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/update.json",
        )
    }
}

private const val GITHUB_RELEASE_PREFIX = "https://github.com/"
private const val MAX_UPDATE_APK_BYTES = 300L * 1024 * 1024

/** 解析更新清单；网络层只负责把原文取回来，格式校验和默认值集中在这里。 */
internal fun parseUpdateInfo(raw: String): UpdateInfo {
    val json = JSONObject(raw)
    fun stringField(name: String): String =
        if (json.isNull(name)) "" else json.optString(name).trim()
    val version = stringField("version")
    val apkUrl = stringField("apkUrl")
    if (version.isBlank()) throw IOException("更新清单不完整")
    if (apkUrl.isNotBlank() && !apkUrl.startsWith("https://")) throw IOException("更新地址不是 HTTPS")
    val pageUrl = stringField("pageUrl")
        .takeIf { it.startsWith("https://") }
        ?: "https://github.com/yangzhisheng594-ux/xiaou/releases"
    val sizeBytes = json.optLong("sizeBytes").takeIf { it >= 0L } ?: 0L
    if (sizeBytes > MAX_UPDATE_APK_BYTES) throw IOException("更新清单里的安装包大小异常")
    val mirrors = buildList {
        json.optJSONArray("mirrors")?.let { array ->
            for (index in 0 until array.length()) {
                array.optString(index).trim().takeIf { it.startsWith("https://") }?.let(::add)
            }
        }
        // 兼容旧清单只写一个 fallbackApkUrl 的格式。
        json.optString("fallbackApkUrl").trim().takeIf { it.startsWith("https://") }?.let(::add)
    }.distinct()
    return UpdateInfo(
        version = version,
        title = stringField("title").ifBlank { "小U $version" },
        notes = if (json.isNull("notes")) "" else json.optString("notes"),
        pageUrl = pageUrl,
        apkUrl = apkUrl,
        sha256 = stringField("sha256"),
        sizeBytes = sizeBytes,
        mirrors = mirrors,
        forced = json.optBoolean("forced", json.optBoolean("force", false)),
    )
}
private val GITHUB_RELEASE_ACCELERATORS = listOf(
    "https://gh-proxy.com/",
    "https://ghproxy.net/",
)

/**
 * 组装下载线路：清单给的主地址和 mirrors 优先，GitHub Release 直链再自动补上加速线路。
 * 和岱宗盒子一样，下载失败就换下一条线路；每条线路下完都会核对 SHA-256。
 */
internal fun buildUpdateDownloadUrls(apkUrl: String, mirrors: List<String>): List<String> {
    val listed = (listOf(apkUrl) + mirrors)
        .map { it.trim() }
        .filter { it.startsWith("https://") }
    val accelerated = listed
        .filter { it.startsWith(GITHUB_RELEASE_PREFIX) && "/releases/download/" in it }
        .flatMap { githubUrl -> GITHUB_RELEASE_ACCELERATORS.map { prefix -> prefix + githubUrl } }
    return (listed + accelerated).distinct()
}

internal data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preLabel: String = "",
    val preNumber: Int = 0,
) : Comparable<AppVersion> {

    val stable: Boolean get() = preLabel.isBlank()

    override fun compareTo(other: AppVersion): Int {
        compareValues(major, other.major).takeIf { it != 0 }?.let { return it }
        compareValues(minor, other.minor).takeIf { it != 0 }?.let { return it }
        compareValues(patch, other.patch).takeIf { it != 0 }?.let { return it }
        if (stable != other.stable) return if (stable) 1 else -1
        if (stable) return 0
        val rank = preRank(preLabel).compareTo(preRank(other.preLabel))
        if (rank != 0) return rank
        return preNumber.compareTo(other.preNumber)
    }

    private fun preRank(label: String): Int = when (label.lowercase()) {
        "alpha", "a" -> 0
        "beta", "b" -> 1
        "rc" -> 2
        else -> 3
    }
}

internal fun parseAppVersion(raw: String): AppVersion? {
    val match = Regex(
        "^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([A-Za-z]+)(\\d*))?.*$",
    ).matchEntire(raw.trim()) ?: return null
    val preNumberRaw = match.groupValues[5]
    return AppVersion(
        major = match.groupValues[1].toIntOrNull() ?: return null,
        minor = match.groupValues[2].toIntOrNull() ?: return null,
        patch = match.groupValues[3].toIntOrNull() ?: return null,
        preLabel = match.groupValues[4],
        preNumber = if (preNumberRaw.isEmpty()) 0 else preNumberRaw.toIntOrNull() ?: return null,
    )
}
