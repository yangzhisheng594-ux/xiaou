package com.openschedule.app

import android.content.Context
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.OpsAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 资源热更新清单：不发 APK 也能更新资料库清单和常用网页入口。
 * 插件市场、公告本来就走远端清单，这里补上资料库与网页入口两类资源。
 */
@Serializable
internal data class HotConfig(
    val version: Int = 0,
    val updatedAt: String = "",
    val materials: List<MaterialLink>? = null,
    val links: Map<String, String> = emptyMap(),
)

private val hotLinkKeys = setOf("evaluate", "portal", "card", "phone")
private val hotJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun parseHotConfig(raw: String): HotConfig {
    val config = hotJson.decodeFromString<HotConfig>(raw.removePrefix("\uFEFF"))
    require(config.version >= 0)
    val links = config.links.filterKeys { it in hotLinkKeys }.mapValues { (key, value) ->
        require(
            value.length <= 2048 &&
                value.startsWith("https://") &&
                value.none { it.isWhitespace() || it.isISOControl() },
        ) { "网页入口不是合法 HTTPS 地址：$key" }
        value
    }
    return config.copy(
        materials = config.materials?.let(::validateMaterials),
        links = links,
    )
}

internal class HotUpdateStore(context: Context) {
    private val appContext = context.applicationContext
    private val cacheFile = File(appContext.filesDir, "hot/hot.json")
    private val _config = MutableStateFlow(readCache())
    val config: StateFlow<HotConfig?> = _config.asStateFlow()

    fun cachedMaterials(): List<MaterialLink>? = _config.value?.materials?.takeIf { it.isNotEmpty() }

    fun link(key: String, fallback: String): String =
        _config.value?.links?.get(key)?.takeIf { it.startsWith("https://") } ?: fallback

    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        var lastError: String? = null
        for (url in HOT_CONFIG_URLS) {
            try {
                val raw = fetch(url)
                val config = parseHotConfig(raw)
                val current = _config.value
                if (current != null && config.version < current.version) {
                    AppLog.w("HotUpdate", "忽略旧版本资源热更 v${config.version} < v${current.version} ($url)")
                    continue
                }
                writeCache(config)
                _config.value = config
                AppLog.i(
                    "HotUpdate",
                    "资源热更 v${config.version} 已应用（资料 ${config.materials?.size ?: 0} 条，网页 ${config.links.size} 项）",
                )
                return@withContext true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error.message ?: error.javaClass.simpleName
                AppLog.w("HotUpdate", "资源热更拉取失败 $url: ${error.message}")
            }
        }
        // 全部线路都失败才算真故障：以前只写本地日志，坏了没人知道
        if (lastError != null) {
            OpsAlert.report(
                appContext,
                "hot_update",
                "资源热更新全部线路失败：$lastError",
                "共 ${HOT_CONFIG_URLS.size} 条线路均失败，当前缓存版本 ${_config.value?.version ?: "无"}",
            )
        }
        false
    }

    private fun readCache(): HotConfig? = runCatching {
        if (!cacheFile.isFile || cacheFile.length() > MAX_HOT_BYTES) return@runCatching null
        parseHotConfig(cacheFile.readText())
    }.getOrNull()

    private fun writeCache(config: HotConfig) {
        cacheFile.parentFile?.mkdirs()
        val temp = File(cacheFile.parentFile, "hot.json.tmp")
        temp.writeText(hotJson.encodeToString(HotConfig.serializer(), config))
        if (!temp.renameTo(cacheFile)) {
            temp.copyTo(cacheFile, overwrite = true)
            temp.delete()
        }
    }

    private fun fetch(url: String): String {
        val separator = if ('?' in url) '&' else '?'
        val connection = URL("$url${separator}t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 8_000
        connection.requestMethod = "GET"
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "XiaoU-HotUpdate")
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("资源热更 HTTP ${connection.responseCode}")
            }
            val raw = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    if (out.length + n > MAX_HOT_CHARS) throw IOException("资源热更清单过大")
                    out.append(buf, 0, n)
                }
                out.toString()
            }
            return raw
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MAX_HOT_CHARS = 1024 * 1024
        const val MAX_HOT_BYTES = 2 * 1024 * 1024
        val HOT_CONFIG_URLS = listOf(
            "https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/hot.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/hot.json",
            "https://ghproxy.net/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/hot.json",
        )
    }
}
