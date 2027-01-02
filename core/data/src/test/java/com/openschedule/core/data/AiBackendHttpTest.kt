package com.openschedule.core.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket

/**
 * 用本机回环 HTTP 桩验证 OpenAI 兼容后端的真实请求体与响应解析（chat / 视觉 OCR / 音频转写）。
 * 不上外网、不用真实 key；真机真实请求由用户在设置里填自己的服务地址与 key 后产生。
 */
class AiBackendHttpTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private class LocalHttpStub(private val status: Int, private val responseBody: String) : Closeable {
        private val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port: Int = socket.localPort
        @Volatile var path: String = ""
        @Volatile var bodyBytes: ByteArray = ByteArray(0)
        @Volatile var headers: Map<String, String> = emptyMap()

        init {
            val t = Thread {
                runCatching {
                    socket.soTimeout = 15_000
                    socket.accept().use { s ->
                        val input = s.getInputStream()
                        val head = ArrayList<Byte>()
                        while (true) {
                            val b = input.read()
                            if (b < 0) break
                            head.add(b.toByte())
                            val n = head.size
                            if (n >= 4 && head[n - 4] == 13.toByte() && head[n - 3] == 10.toByte() &&
                                head[n - 2] == 13.toByte() && head[n - 1] == 10.toByte()
                            ) break
                        }
                        val lines = String(head.toByteArray(), Charsets.ISO_8859_1).split("\r\n")
                        path = lines.firstOrNull().orEmpty().split(" ").getOrNull(1).orEmpty()
                        headers = lines.drop(1).filter { it.contains(':') }.associate {
                            it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
                        }
                        val len = headers["content-length"]?.toIntOrNull() ?: 0
                        val buf = ByteArray(len)
                        var read = 0
                        while (read < len) {
                            val n = input.read(buf, read, len - read)
                            if (n < 0) break
                            read += n
                        }
                        bodyBytes = buf.copyOf(read)
                        val bytes = responseBody.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().write(resp.toByteArray(Charsets.ISO_8859_1))
                        s.getOutputStream().write(bytes)
                        s.getOutputStream().flush()
                    }
                }
            }
            t.isDaemon = true
            t.start()
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }

    private fun cfg(port: Int, model: String = "test-model") =
        AiGatewayConfig(baseUrl = "http://127.0.0.1:$port/v1", apiKey = "sk-test-key", model = model)

    @Test fun chatPostsOpenAiBodyAndParsesStringContent() = runTest {
        LocalHttpStub(200, """{"choices":[{"message":{"role":"assistant","content":"你好，这是摘要"}}]}""").use { stub ->
            val res = OpenAiCompatibleBackend().chat(cfg(stub.port), "系统提示", "用户问题")
            assertEquals(200, res.httpStatus)
            assertEquals("你好，这是摘要", res.text)
            assertEquals("/v1/chat/completions", stub.path)
            assertEquals("Bearer sk-test-key", stub.headers["authorization"])
            assertTrue(stub.headers["content-type"]!!.startsWith("application/json"))
            val body = json.parseToJsonElement(stub.bodyBytes.toString(Charsets.UTF_8)).jsonObject
            assertEquals("test-model", body["model"]!!.jsonPrimitive.content)
            val messages = body["messages"]!!.jsonArray
            assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("系统提示", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
            assertEquals("user", messages[1].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("用户问题", messages[1].jsonObject["content"]!!.jsonPrimitive.content)
        }
    }

    @Test fun visionSendsImageAsDataUrl() = runTest {
        LocalHttpStub(200, """{"choices":[{"message":{"content":"第1页 课程介绍"}}]}""").use { stub ->
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
            val res = OpenAiCompatibleBackend().vision(cfg(stub.port, "vision-model"), "识别图片文字", "识别这张图片", png)
            assertEquals(200, res.httpStatus)
            assertEquals("第1页 课程介绍", res.text)
            assertEquals("/v1/chat/completions", stub.path)
            val body = stub.bodyBytes.toString(Charsets.UTF_8)
            assertTrue(body.contains("\"vision-model\""))
            assertTrue(body.contains("\"image_url\""))
            assertTrue(body.contains("data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png)))
        }
    }

    @Test fun transcribeUploadsMultipartAndParsesText() = runTest {
        LocalHttpStub(200, """{"text":"这节课讲了光合作用"}""").use { stub ->
            val audio = File.createTempFile("xiaou-asr", ".m4a").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
                deleteOnExit()
            }
            val res = OpenAiCompatibleBackend().transcribe(cfg(stub.port, "whisper-1"), audio)
            assertEquals(200, res.httpStatus)
            assertEquals("这节课讲了光合作用", res.text)
            assertEquals("/v1/audio/transcriptions", stub.path)
            assertTrue(stub.headers["content-type"]!!.startsWith("multipart/form-data; boundary="))
            val body = stub.bodyBytes.toString(Charsets.ISO_8859_1)
            assertTrue(body.contains("name=\"model\"") && body.contains("whisper-1"))
            assertTrue(body.contains("name=\"file\"; filename=\"${audio.name}\""))
        }
    }

    @Test fun non2xxReturnsHttpErrorWithoutText() = runTest {
        LocalHttpStub(401, """{"error":"bad key"}""").use { stub ->
            val res = OpenAiCompatibleBackend().chat(cfg(stub.port), "s", "u")
            assertEquals(401, res.httpStatus)
            assertNull(res.text)
            assertEquals("HTTP 401", res.error)
        }
    }

    @Test fun malformedBodyReportsParseError() = runTest {
        LocalHttpStub(200, """{"choices":[]}""").use { stub ->
            val res = OpenAiCompatibleBackend().chat(cfg(stub.port), "s", "u")
            assertNull(res.text)
            assertEquals("模型返回格式无法解析", res.error)
        }
    }

    @Test fun extractChatContentSupportsArrayContent() {
        val raw = """{"choices":[{"message":{"content":[{"type":"text","text":"第一段"},{"type":"text","text":"第二段"}]}}]}"""
        assertEquals("第一段第二段", extractChatContent(raw))
    }

    @Test fun imageMimeTypeDetectsCommonFormats() {
        assertEquals("image/png", imageMimeType(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals("image/jpeg", imageMimeType(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
        assertEquals("image/png", imageMimeType(byteArrayOf(1, 2)))
    }
}
