package com.openschedule.app

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

@Serializable
internal data class ChatLine(val role: String, val text: String, val at: Long = System.currentTimeMillis())
internal const val HISTORY_TTL = 30L * 24 * 60 * 60 * 1000
internal fun retained(lines: List<ChatLine>, now: Long) = lines.filter { it.at > now - HISTORY_TTL && it.at <= now }

internal enum class Provider(val label: String, val base: String, val defaultModel: String) {
    OPENAI("OpenAI 兼容", "https://api.openai.com/v1", "gpt-4o-mini"),
    CLAUDE("Claude", "https://api.anthropic.com/v1", ""),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta", ""),
}

internal class ModelConfig(val provider: Provider, val base: String, val model: String, val key: String) {
    fun url(): String? {
        val parsed = base.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.fragment != null || parsed.query != null || model.isBlank() || key.isBlank()) return null
        val path = when (provider) {
            Provider.OPENAI -> "chat/completions"
            Provider.CLAUDE -> "messages"
            Provider.GEMINI -> {
                if (!Regex("[a-zA-Z0-9._-]+").matches(model)) return null
                "models/$model:generateContent"
            }
        }
        val root = parsed.toString().trimEnd('/')
        return if (root.endsWith("/$path")) root else "$root/$path"
    }
}

internal class ChatProblem(val reason: String) : Exception()
internal fun problemFor(code: Int) = when (code) {
    400, 422 -> "模型不接受这次请求，请核对协议、模型名或移除图片。"
    401, 403 -> "服务商拒绝访问，请检查密钥和模型权限。"
    402 -> "服务商提示额度不足，请检查余额。"
    404 -> "未找到模型或接口，请核对服务地址和模型名。"
    413 -> "内容太大，请缩短问题或换一张小图。"
    429 -> "请求过于频繁或额度不足，请稍后重试并检查额度。"
    in 300..399 -> "服务地址发生跳转。请核对最终 HTTPS 地址后重新配置。"
    else -> "服务商返回 HTTP $code，请稍后重试。"
}

internal object AssistantApi {
    private val client by lazy { OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build() }
    private fun obj(vararg pairs: Pair<String, Any>): JSONObject = JSONObject().apply { for ((k,v) in pairs) put(k,v) }

    fun request(config: ModelConfig, system: String, messages: List<ChatLine>, jpeg: String?): Request {
        val address = config.url() ?: throw ChatProblem("请在「我的 → 模型设置」填写 HTTPS 地址、模型名和密钥。")
        val builder = Request.Builder().url(address)
        val protocol = config.provider
        val turns = JSONArray()
        if (protocol == Provider.OPENAI) turns.put(obj("role" to "system", "content" to system))
        messages.forEachIndexed { i, line ->
            val pic = jpeg?.takeIf { i == messages.lastIndex && line.role == "user" }
            when (protocol) {
                Provider.OPENAI -> {
                    val content: Any = if (pic == null) line.text else JSONArray().put(obj("type" to "text", "text" to line.text))
                        .put(obj("type" to "image_url", "image_url" to obj("url" to "data:image/jpeg;base64,$pic")))
                    turns.put(obj("role" to line.role, "content" to content))
                }
                Provider.CLAUDE -> {
                    val parts = JSONArray()
                    if (pic != null) parts.put(obj("type" to "image", "source" to obj("type" to "base64", "media_type" to "image/jpeg", "data" to pic)))
                    parts.put(obj("type" to "text", "text" to line.text))
                    turns.put(obj("role" to line.role, "content" to parts))
                }
                Provider.GEMINI -> {
                    val parts = JSONArray().put(obj("text" to line.text))
                    if (pic != null) parts.put(obj("inlineData" to obj("mimeType" to "image/jpeg", "data" to pic)))
                    turns.put(obj("role" to if (line.role == "assistant") "model" else "user", "parts" to parts))
                }
            }
        }
        val body = when (protocol) {
            Provider.OPENAI -> {
                builder.header("Authorization", "Bearer ${config.key}")
                obj("model" to config.model, "messages" to turns)
            }
            Provider.CLAUDE -> {
                builder.header("x-api-key", config.key).header("anthropic-version", "2023-06-01")
                obj("model" to config.model, "system" to system, "messages" to turns, "max_tokens" to 2048)
            }
            Provider.GEMINI -> {
                builder.header("x-goog-api-key", config.key)
                obj("systemInstruction" to obj("parts" to JSONArray().put(obj("text" to system))), "contents" to turns)
            }
        }
        return builder.post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
    }

    fun decode(protocol: Provider, raw: String): String {
        val root = JSONObject(raw)
        fun text(parts: JSONArray) = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
        val answer = when (protocol) {
            Provider.OPENAI -> {
                val message = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                val content = message.opt("content")
                when {
                    content is String -> content
                    content is JSONArray -> (0 until content.length()).joinToString("") { i ->
                        val part = content.optJSONObject(i) ?: return@joinToString ""
                        part.optString("text").takeIf { it.isNotEmpty() } ?: part.optString("content")
                    }
                    else -> message.optString("reasoning_content")
                }
            }
            Provider.CLAUDE -> text(root.getJSONArray("content"))
            Provider.GEMINI -> text(root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts"))
        }.trim()
        if (answer.isBlank() || answer == "null") throw ChatProblem("模型没有返回文字，请换个问法重试。")
        return answer.take(16000)
    }

    fun reply(config: ModelConfig, system: String, lines: List<ChatLine>, jpeg: String?): String {
        try {
            client.newCall(request(config, system, lines, jpeg)).execute().use { response ->
                if (!response.isSuccessful) throw ChatProblem(problemFor(response.code))
                val body = response.body
                if (body.source().request(2_000_001L)) throw ChatProblem("回复过长，请要求模型给出简短答案。")
                return decode(config.provider, body.string())
            }
        } catch (e: ChatProblem) { throw e }
        catch (_: SocketTimeoutException) { throw ChatProblem("服务响应超时，请稍后重试。") }
        catch (_: UnknownHostException) { throw ChatProblem("无法连接服务，请检查网络和接口域名。") }
        catch (_: IOException) { throw ChatProblem("网络连接失败，请检查网络、证书与服务地址。") }
        catch (_: Exception) { throw ChatProblem("响应格式不匹配，请检查服务协议和模型名。") }
    }
}
