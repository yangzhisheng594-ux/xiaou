package com.openschedule.yuketang

import android.content.Context
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.openschedule.core.data.AiCapability
import com.openschedule.core.data.AiCredentialStore
import com.openschedule.core.data.AiGateway
import com.openschedule.core.data.AiGatewayAsrProvider
import com.openschedule.core.data.AiResult
import com.openschedule.core.data.AiTaskRequest
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.Inflater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 雨课堂课件 / 回放统一资源模型与处理管线。
 * 原则：官方文本优先；PDF 解析文本层；图片课件走可注入的 OCR 引擎（未装引擎则明确标记 NONE，不编造内容）；
 * 所有内容按 SHA-256 去重；AI 回答必须带可追溯的文档页码 / 时间来源；回放没有官方音频地址就不伪造音频。
 */
data class LectureCourse(val id: String, val classroomId: String, val name: String, val teacher: String, val term: Int)
data class LectureLesson(val id: String, val courseId: String, val classroomId: String, val title: String, val startedAtMs: Long? = null)

enum class SlideTextSource { OFFICIAL_TEXT, PDF_TEXT_LAYER, OCR, MANUAL, NONE }

data class DocumentPage(
    val pageIndex: Int,
    val text: String,
    val source: SlideTextSource,
    val imageHash: String? = null,
)

data class LectureDocument(
    val id: String,
    val courseId: String,
    val lessonId: String,
    val title: String,
    val kind: String,
    val sha256: String,
    val pageCount: Int,
    val pages: List<DocumentPage>,
    val createdAtMs: Long,
)

/** 回放音频资源：url 允许为空——现有 replay 接口只返回时间线，未确认有合法音频下载地址，绝不猜测。 */
data class LectureAudio(
    val id: String,
    val lessonId: String,
    val url: String?,
    val localPath: String? = null,
    val sha256: String? = null,
    val durationMs: Long? = null,
)

/** 转写片段：source = ASR / MANUAL；人工纠正后 corrected=true。 */
data class TranscriptSegment(
    val id: String,
    val lessonId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val speaker: String? = null,
    val corrected: Boolean = false,
    val source: String = "ASR",
)

/** 时间轴锚点：source = REPLAY_OFFICIAL（回放接口 timeLine 的 slide 事件）/ MANUAL（人工校正）。 */
data class TimelineAnchor(val atMs: Long, val slideIndex: Int, val source: String)

data class LectureTimeline(
    val lessonId: String,
    val durationMs: Long,
    val anchors: List<TimelineAnchor>,
    val segments: List<TranscriptSegment> = emptyList(),
) {
    private val ordered: List<TimelineAnchor> get() = anchors.sortedBy { it.atMs }

    /** 某一时刻正在展示的课件页；早于第一个锚点或无锚点返回 null。 */
    fun slideAt(atMs: Long): Int? = ordered.lastOrNull { it.atMs <= atMs }?.slideIndex

    /** 某页课件首次出现的时间（无官方切页时间则返回 null，不虚构）。 */
    fun firstTimeOfSlide(slideIndex: Int): Long? = ordered.firstOrNull { it.slideIndex == slideIndex }?.atMs

    /** 点击课件页定位音频：该页首次出现的时间。 */
    fun seekTimeForSlide(slideIndex: Int): Long? = firstTimeOfSlide(slideIndex)

    /** 点击转写片段定位课件页：片段开始时刻对应的页。 */
    fun slideForSegment(segment: TranscriptSegment): Int? = slideAt(segment.startMs)

    /** 该页课件展示期间覆盖到的转写片段。 */
    fun segmentsForSlide(slideIndex: Int): List<TranscriptSegment> =
        segments.filter { slideAt(it.startMs) == slideIndex }

    fun withManualAnchor(atMs: Long, slideIndex: Int): LectureTimeline =
        copy(anchors = anchors.filterNot { it.source == "MANUAL" && it.slideIndex == slideIndex } + TimelineAnchor(atMs, slideIndex, "MANUAL"))

    fun withCorrectedSegment(segment: TranscriptSegment): LectureTimeline =
        copy(segments = segments.filterNot { it.id == segment.id } + segment.copy(corrected = true))
}

data class LectureAssignment(val id: String, val courseId: String, val title: String, val status: String?, val deadlineMs: Long?, val score: Double?)
data class LectureDiscussion(val id: String, val courseId: String, val title: String, val author: String, val replies: Int, val time: String)
data class LectureAnnouncement(val id: String, val courseId: String, val title: String, val content: String, val time: String)
data class LectureNote(
    val id: String,
    val lessonId: String,
    val slideIndex: Int? = null,
    val atMs: Long? = null,
    val text: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

data class LectureSearchHit(
    val documentId: String,
    val title: String,
    val pageIndex: Int,
    val source: SlideTextSource,
    val excerpt: String,
    val score: Int,
    val atMs: Long? = null,
)

data class LectureSource(val documentId: String, val title: String, val pageIndex: Int, val excerpt: String, val atMs: Long? = null)
data class LectureAnswer(val text: String, val sources: List<LectureSource>)

/** OCR 引擎接口：当前项目未内置离线 OCR 引擎，默认实现返回 null，由调用方决定是否标记为待 OCR。 */
fun interface SlideOcrEngine {
    suspend fun recognize(imageBytes: ByteArray): String?
}

object UnavailableSlideOcrEngine : SlideOcrEngine {
    override suspend fun recognize(imageBytes: ByteArray): String? = null
}

/** 语音转写引擎接口：项目未内置 ASR，默认不可用；接入后可产出带时间戳片段。 */
fun interface SpeechRecognizerEngine {
    suspend fun transcribe(audio: File): List<TranscriptSegment>?
}

object UnavailableSpeechRecognizer : SpeechRecognizerEngine {
    override suspend fun transcribe(audio: File): List<TranscriptSegment>? = null
}

/**
 * 本机离线 OCR：ML Kit 中日文 + 英文文字识别（模型随包内置，不联网、不用配 key）。
 * 给雨课堂课件页图做「识别文字」：解码失败或识别不出返回 null。
 */
object LocalSlideOcrEngine : SlideOcrEngine {
    private val chinese: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val latin: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(imageBytes: ByteArray): String? {
        val bitmap = runCatching { BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) }.getOrNull() ?: return null
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val c = runCatching { read(chinese, image) }.getOrNull().orEmpty().trim()
            val l = runCatching { read(latin, image) }.getOrNull().orEmpty().trim()
            val merged = when {
                c.isBlank() -> l
                l.isBlank() -> c
                else -> {
                    val extra = l.lineSequence().map { it.trim() }.filter { it.length >= 2 && it !in c }.toList()
                    if (extra.isEmpty()) c else c + "\n" + extra.joinToString("\n")
                }
            }
            merged.trim().takeIf { it.isNotBlank() }
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    private suspend fun read(recognizer: TextRecognizer, image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image).addOnCompleteListener { task ->
                if (!cont.isActive) return@addOnCompleteListener
                if (task.isSuccessful) cont.resume(task.result?.text.orEmpty())
                else cont.resumeWithException(task.exception ?: IllegalStateException("OCR failed"))
            }
        }
}

/** 外部 AI 回答器（可接小U内置模型）；返回 null 时回退到抽取式回答，始终附来源。 */
fun interface LectureAnswerer {
    suspend fun answer(question: String, context: List<LectureSearchHit>): String?
}

object LectureHash {
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))
}

// ---------- 映射：把雨课堂现有只读模型并入统一资源模型 ----------

fun YktCourse.toLectureCourse(): LectureCourse = LectureCourse(courseId, classroomId, name, teacher, term)

fun YktAnnouncement.toLectureAnnouncement(courseId: String, index: Int): LectureAnnouncement =
    LectureAnnouncement("$courseId:ann:$index", courseId, title, content, time)

fun YktTopic.toLectureDiscussion(courseId: String, index: Int): LectureDiscussion =
    LectureDiscussion("$courseId:topic:$index", courseId, title, author, replies, time)

/** 回放 timeLine 转时间轴：只采信官方 slide 事件作为切页锚点，不生成“精确时间”。 */
fun YktReplay.toLectureTimeline(lessonId: String, segments: List<TranscriptSegment> = emptyList()): LectureTimeline {
    val anchors = events.filter { it.kind == "slide" && it.slideIndex > 0 }
        .map { TimelineAnchor(it.atMs, it.slideIndex, "REPLAY_OFFICIAL") }
        .sortedBy { it.atMs }
    return LectureTimeline(lessonId, durationMs, anchors, segments)
}

/** replay 响应里是否出现音频/视频地址类字段：当前接口未确认，仅做保守探测，绝不拼 URL。 */
fun replayAudioCandidates(rawReplayJson: JSONObject): List<String> {
    val out = mutableListOf<String>()
    val keys = listOf("audio", "audioUrl", "audio_url", "audioPath", "audio_path")
    keys.forEach { k -> rawReplayJson.optString(k).takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { out += it } }
    return out
}

// ---------- 本地内容库：文档 / 页码 / 去重 / 全文检索 / 笔记 ----------

class LectureContentStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "lecture-pipeline").apply { mkdirs() }
    private val docsFile = File(dir, "documents.json")
    private val notesFile = File(dir, "notes.json")

    @Synchronized
    fun documents(): List<LectureDocument> = runCatching {
        val arr = JSONArray(docsFile.takeIf { it.exists() }?.readText().orEmpty().ifBlank { "[]" })
        (0 until arr.length()).map { parseDocument(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun saveDocument(doc: LectureDocument): LectureDocument {
        val all = documents().toMutableList()
        val existingIdx = all.indexOfFirst { it.id == doc.id }
        if (existingIdx >= 0) {
            all[existingIdx] = doc
            persistDocuments(all)
            return doc
        }
        val existing = all.firstOrNull { it.sha256 == doc.sha256 }
        if (existing != null) return existing
        all += doc
        persistDocuments(all)
        return doc
    }

    @Synchronized
    fun findByHash(sha256: String): LectureDocument? = documents().firstOrNull { it.sha256 == sha256 }

    /** 跨课件复用已识别过的单页（图片 hash 相同即同页），避免重复 OCR。 */
    @Synchronized
    fun findPageByImageHash(imageHash: String): DocumentPage? =
        documents().asSequence().flatMap { it.pages.asSequence() }.firstOrNull { it.imageHash == imageHash }

    @Synchronized
    fun search(query: String, limit: Int = 5): List<LectureSearchHit> =
        searchDocuments(documents(), query, limit)

    @Synchronized
    fun notes(lessonId: String): List<LectureNote> =
        allNotes().filter { lessonId.isBlank() || it.lessonId == lessonId }

    private fun allNotes(): List<LectureNote> = runCatching {
        val arr = JSONArray(notesFile.takeIf { it.exists() }?.readText().orEmpty().ifBlank { "[]" })
        (0 until arr.length()).map { parseNote(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun saveNote(note: LectureNote): LectureNote {
        val all = allNotes().toMutableList()
        val idx = all.indexOfFirst { it.id == note.id }
        if (idx >= 0) all[idx] = note else all += note
        notesFile.writeText(JSONArray().apply { all.forEach { put(noteToJson(it)) } }.toString())
        return note
    }

    @Synchronized
    fun deleteNote(id: String) {
        val all = allNotes().filterNot { it.id == id }
        notesFile.writeText(JSONArray().apply { all.forEach { put(noteToJson(it)) } }.toString())
    }

    private fun persistDocuments(all: List<LectureDocument>) {
        docsFile.writeText(JSONArray().apply { all.forEach { put(documentToJson(it)) } }.toString())
    }

    private fun documentToJson(d: LectureDocument) = JSONObject().apply {
        put("id", d.id); put("courseId", d.courseId); put("lessonId", d.lessonId); put("title", d.title)
        put("kind", d.kind); put("sha256", d.sha256); put("pageCount", d.pageCount); put("createdAtMs", d.createdAtMs)
        put("pages", JSONArray().apply {
            d.pages.forEach { p ->
                put(JSONObject().apply {
                    put("pageIndex", p.pageIndex); put("text", p.text); put("source", p.source.name)
                    p.imageHash?.let { put("imageHash", it) }
                })
            }
        })
    }

    private fun parseDocument(o: JSONObject): LectureDocument {
        val pagesArr = o.optJSONArray("pages") ?: JSONArray()
        val pages = (0 until pagesArr.length()).map { i ->
            val p = pagesArr.optJSONObject(i) ?: JSONObject()
            DocumentPage(
                pageIndex = p.optInt("pageIndex", i + 1),
                text = p.optString("text"),
                source = runCatching { SlideTextSource.valueOf(p.optString("source", "NONE")) }.getOrDefault(SlideTextSource.NONE),
                imageHash = p.optString("imageHash").ifBlank { null },
            )
        }
        return LectureDocument(
            id = o.optString("id"), courseId = o.optString("courseId"), lessonId = o.optString("lessonId"),
            title = o.optString("title"), kind = o.optString("kind"), sha256 = o.optString("sha256"),
            pageCount = o.optInt("pageCount", pages.size), pages = pages, createdAtMs = o.optLong("createdAtMs"),
        )
    }

    private fun noteToJson(n: LectureNote) = JSONObject().apply {
        put("id", n.id); put("lessonId", n.lessonId); put("text", n.text)
        put("createdAtMs", n.createdAtMs); put("updatedAtMs", n.updatedAtMs)
        n.slideIndex?.let { put("slideIndex", it) }; n.atMs?.let { put("atMs", it) }
    }

    private fun parseNote(o: JSONObject) = LectureNote(
        id = o.optString("id"), lessonId = o.optString("lessonId"), text = o.optString("text"),
        createdAtMs = o.optLong("createdAtMs"), updatedAtMs = o.optLong("updatedAtMs"),
        slideIndex = if (o.has("slideIndex")) o.optInt("slideIndex") else null,
        atMs = if (o.has("atMs")) o.optLong("atMs") else null,
    )
}

/** 全文检索纯函数：中文按 2 字切片、英文数字按词切，按命中次数打分；只返回有文本的页。 */
internal fun searchDocuments(docs: List<LectureDocument>, query: String, limit: Int = 5): List<LectureSearchHit> {
    val terms = queryTerms(query)
    if (terms.isEmpty()) return emptyList()
    val hits = mutableListOf<LectureSearchHit>()
    for (doc in docs) {
        for (page in doc.pages) {
            if (page.source == SlideTextSource.NONE || page.text.isBlank()) continue
            val hay = page.text.lowercase()
            val score = terms.sumOf { t -> Regex(Regex.escape(t)).findAll(hay).count() }
            if (score <= 0) continue
            val first = terms.map { hay.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            val start = (first - 30).coerceAtLeast(0)
            val end = (first + 90).coerceAtMost(page.text.length)
            hits += LectureSearchHit(doc.id, doc.title, page.pageIndex, page.source, page.text.substring(start, end).trim(), score)
        }
    }
    return hits.sortedWith(compareByDescending<LectureSearchHit> { it.score }.thenBy { it.documentId }.thenBy { it.pageIndex }).take(limit)
}

internal fun queryTerms(query: String): List<String> {
    val q = query.lowercase().trim()
    if (q.isBlank()) return emptyList()
    val out = linkedSetOf<String>()
    Regex("[a-z0-9_]+").findAll(q).forEach { if (it.value.length >= 2) out += it.value }
    Regex("[\\u4e00-\\u9fff]+").findAll(q).forEach { m ->
        val s = m.value
        if (s.length == 1) out += s else for (i in 0 until s.length - 1) out += s.substring(i, i + 2)
    }
    return out.toList()
}

// ---------- 课件处理：官方文本优先 → PDF 文本层 → OCR（可注入），hash 去重 ----------

object LecturePipeline {
    /** 从一份 PDF 抽取带页码的文本层；抽不出文本的页标记 NONE（需 OCR），不编造。 */
    fun ingestPdf(
        store: LectureContentStore,
        courseId: String,
        lessonId: String,
        title: String,
        pdfBytes: ByteArray,
    ): LectureDocument {
        val hash = LectureHash.sha256(pdfBytes)
        store.findByHash(hash)?.let { return it }
        val pagesText = PdfTextExtractor.extractPages(pdfBytes)
        val pages = pagesText.mapIndexed { i, text ->
            DocumentPage(i + 1, text.trim(), if (text.isBlank()) SlideTextSource.NONE else SlideTextSource.PDF_TEXT_LAYER)
        }.ifEmpty { listOf(DocumentPage(1, "", SlideTextSource.NONE)) }
        return store.saveDocument(
            LectureDocument("pdf:$hash", courseId, lessonId, title, "PDF", hash, pages.size, pages, System.currentTimeMillis()),
        )
    }

    /**
     * 处理一份雨课堂课件（页面为图片）：逐页下载 → 图片 hash 去重 → 先复用已识别页 → 否则调用 OCR 引擎。
     * 未提供 OCR 引擎或识别失败的页明确为 NONE，不会被当作有文本参与检索。
     */
    suspend fun ingestPresentation(
        client: YktClient,
        store: LectureContentStore,
        courseId: String,
        lessonId: String,
        presentation: YktPresentation,
        ocr: SlideOcrEngine = UnavailableSlideOcrEngine,
    ): LectureDocument = withContext(Dispatchers.IO) {
        val slides = client.slides(presentation.id, lessonId)
        if (slides.isEmpty()) throw YktException("这份课件没有页面")
        val pages = mutableListOf<DocumentPage>()
        val allHashes = StringBuilder()
        for (slide in slides) {
            val bytes = fetchSlideBytes(client, slide.cover)
            val hash = if (bytes != null) LectureHash.sha256(bytes) else "missing:${slide.index}"
            allHashes.append(hash)
            val cached = if (bytes != null) store.findPageByImageHash(hash) else null
            val page = if (cached != null) {
                cached.copy(pageIndex = slide.index)
            } else {
                val text = if (bytes != null) runCatching { ocr.recognize(bytes) }.getOrNull().orEmpty().trim() else ""
                DocumentPage(
                    pageIndex = slide.index,
                    text = text,
                    source = if (text.isNotBlank()) SlideTextSource.OCR else SlideTextSource.NONE,
                    imageHash = hash,
                )
            }
            pages += page
        }
        val docHash = LectureHash.sha256(allHashes.toString())
        store.findByHash(docHash) ?: store.saveDocument(
            LectureDocument(
                id = "slides:$docHash", courseId = courseId, lessonId = lessonId,
                title = presentation.title.ifBlank { "雨课堂课件" }, kind = "SLIDES", sha256 = docHash,
                pageCount = pages.size, pages = pages, createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    /** 雨课堂课件在文本库里的文档 id（同一份课件多页共用一篇文档）。 */
    internal fun slideDocId(presentationId: String): String = "slides:$presentationId"

    /** 人工补充/修改某页文字并写入课件文本库（同一份课件按页合并覆盖）；OCR 结果传入 source = OCR。 */
    fun saveSlidePageText(
        store: LectureContentStore,
        courseId: String,
        lessonId: String,
        presentationId: String,
        title: String,
        pageIndex: Int,
        text: String,
        source: SlideTextSource = SlideTextSource.MANUAL,
    ): LectureDocument {
        val docId = slideDocId(presentationId)
        val existing = store.documents().firstOrNull { it.id == docId }
        return store.saveDocument(mergeManualPageText(existing, docId, courseId, lessonId, title, pageIndex, text, source))
    }

    /** 下载某页课件原图（OCR 用）；失败返回 null。 */
    suspend fun slideImage(client: YktClient, cover: String): ByteArray? = fetchSlideBytes(client, cover)

    private fun fetchSlideBytes(client: YktClient, cover: String): ByteArray? {
        val url = when {
            cover.startsWith("http://") || cover.startsWith("https://") -> cover
            cover.startsWith("//") -> "https:$cover"
            cover.startsWith("/") -> client.region.base + cover
            else -> "${client.region.base}/$cover"
        }
        repeat(2) { attempt ->
            val bytes = runCatching {
                val req = Request.Builder().url(url)
                    .header("User-Agent", YktClient.UA)
                    .header("Referer", client.region.base + "/")
                    .build()
                YktClient.http.newCall(req).execute().use { res -> if (res.isSuccessful) res.body.bytes() else null }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) return bytes
            if (attempt == 0) Thread.sleep(400)
        }
        return null
    }
}

/** 人工补充或 OCR 写入单页文字后的课件文档（纯函数）：同课件按页合并，其余页原样保留；清空文字则回退为 NONE。 */
internal fun mergeManualPageText(
    existing: LectureDocument?,
    docId: String,
    courseId: String,
    lessonId: String,
    title: String,
    pageIndex: Int,
    text: String,
    source: SlideTextSource = SlideTextSource.MANUAL,
): LectureDocument {
    val oldPages = existing?.pages.orEmpty()
    val maxIndex = maxOf(pageIndex, oldPages.maxOfOrNull { it.pageIndex } ?: 0)
    val pages = (1..maxIndex).map { idx ->
        val old = oldPages.firstOrNull { it.pageIndex == idx }
        if (idx == pageIndex) {
            val clean = text.trim()
            DocumentPage(
                pageIndex = idx,
                text = clean,
                source = if (clean.isBlank()) SlideTextSource.NONE else source,
                imageHash = old?.imageHash,
            )
        } else {
            old ?: DocumentPage(idx, "", SlideTextSource.NONE)
        }
    }
    return LectureDocument(
        id = docId, courseId = courseId, lessonId = lessonId,
        title = title.ifBlank { "雨课堂课件" }, kind = "SLIDES",
        sha256 = LectureHash.sha256("manual:$docId"), pageCount = pages.size, pages = pages,
        createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
    )
}

// ---------- AI 问答：检索 + 生成，回答必须附来源页/时间 ----------

suspend fun answerLectureQuestion(
    store: LectureContentStore,
    question: String,
    answerer: LectureAnswerer? = null,
): LectureAnswer = withContext(Dispatchers.Default) {
    val hits = store.search(question, 5)
    if (hits.isEmpty()) return@withContext LectureAnswer("已在处理的课件和转写中没有找到与「$question」相关的内容（可先识别课件，或换个关键词）。", emptyList())
    val sources = hits.map { LectureSource(it.documentId, it.title, it.pageIndex, it.excerpt, it.atMs) }
    val generated = answerer?.let { a -> runCatching { a.answer(question, hits) }.getOrNull() }?.takeIf { it.isNotBlank() }
    val text = generated ?: buildString {
        append("根据已检索到的课件内容：\n")
        hits.take(3).forEach { h ->
            append("·《${h.title}》第 ${h.pageIndex} 页：${h.excerpt}")
            append("\n")
        }
        append("（未接入生成模型时为原文摘录，点击来源可回看对应页。）")
    }
    LectureAnswer(text.trim(), sources)
}

/** 用小U AI 网关（设置里自配的 OpenAI 兼容模型服务）做带来源问答；未配置或失败时返回 null，由调用方回退摘录式回答。 */
internal class GatewayLectureAnswerer(context: Context) : LectureAnswerer {
    private val gateway = AiGateway(AiCredentialStore(context.applicationContext))

    override suspend fun answer(question: String, context: List<LectureSearchHit>): String? {
        val payload = context.joinToString("\n") { "《${it.title}》第 ${it.pageIndex} 页：${it.excerpt}" }
        val result = gateway.execute(
            AiTaskRequest(capability = AiCapability.RAG_QA, prompt = question, text = payload),
        )
        return (result as? AiResult.Success)?.text
    }
}

/**
 * 用小U AI 网关（设置里自配的 OpenAI 兼容服务 /audio/transcriptions）转写整段音频。
 * 未配置或失败返回 null；接口不返回分段时间戳，整段记成一个 [0, durationMs] 片段，不虚构时间。
 */
internal class GatewaySpeechRecognizer(context: Context) : SpeechRecognizerEngine {
    private val store = AiCredentialStore(context.applicationContext)
    private val gateway = AiGateway(store, asrProvider = AiGatewayAsrProvider(store))

    override suspend fun transcribe(audio: File): List<TranscriptSegment>? {
        val result = gateway.execute(AiTaskRequest(capability = AiCapability.ASR, audioFile = audio))
        val text = (result as? AiResult.Success)?.text?.trim().orEmpty()
        if (text.isEmpty()) return null
        return listOf(TranscriptSegment(id = "asr:${audio.name}", lessonId = "", startMs = 0L, endMs = 0L, text = text, source = "ASR"))
    }
}

// ---------- PDF 文本层抽取（纯 Kotlin 尽力而为；不保证所有字体/加密 PDF，抽不出返回空串交 OCR） ----------

object PdfTextExtractor {
    /** 返回每一页的文本层（按页对象顺序）；无法解析时返回空列表。 */
    fun extractPages(pdf: ByteArray): List<String> = runCatching {
        val raw = String(pdf, Charsets.ISO_8859_1)
        val objects = HashMap<Int, String>()
        val streams = HashMap<Int, ByteArray>()
        Regex("(\\d+)\\s+\\d+\\s+obj\\b").findAll(raw).forEach { m ->
            val num = m.groupValues[1].toInt()
            val start = m.range.last + 1
            val end = raw.indexOf("endobj", start).takeIf { it > 0 } ?: return@forEach
            val body = raw.substring(start, end)
            objects[num] = body
            val sIdx = body.indexOf("stream")
            val eIdx = body.indexOf("endstream")
            if (sIdx >= 0 && eIdx > sIdx) {
                var dataStart = start + sIdx + "stream".length
                if (raw.getOrNull(dataStart) == '\r') dataStart++
                if (raw.getOrNull(dataStart) == '\n') dataStart++
                var dataEnd = start + eIdx
                while (dataEnd > dataStart && (raw[dataEnd - 1] == '\n' || raw[dataEnd - 1] == '\r')) dataEnd--
                val header = body.substring(0, sIdx)
                val bytes = pdf.copyOfRange(dataStart.coerceAtMost(pdf.size), dataEnd.coerceAtMost(pdf.size))
                streams[num] = if (header.contains("/FlateDecode")) inflate(bytes) ?: ByteArray(0) else bytes
            }
        }
        val cmap = buildUnicodeMap(streams.values)
        val pageContents = objects.entries.sortedBy { it.key }.filter { it.value.contains("/Type /Page") && !it.value.contains("/Type /Pages") }
        if (pageContents.isEmpty()) return@runCatching emptyList()
        pageContents.map { (_, body) ->
            val refs = mutableListOf<Int>()
            val arrMatch = Regex("/Contents\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(body)
            if (arrMatch != null) {
                Regex("(\\d+)\\s+\\d+\\s+R").findAll(arrMatch.groupValues[1]).forEach { refs += it.groupValues[1].toInt() }
            } else {
                Regex("/Contents\\s+(\\d+)\\s+\\d+\\s+R").find(body)?.let { refs += it.groupValues[1].toInt() }
            }
            refs.mapNotNull { streams[it] }.joinToString("") { extractFromContent(it, cmap) }.trim()
        }
    }.getOrDefault(emptyList())

    private fun inflate(bytes: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0) break
            out.write(buf, 0, n)
        }
        inf.end()
        out.toByteArray()
    }.getOrNull()

    private fun buildUnicodeMap(streams: Collection<ByteArray>): Map<String, String> {
        val map = HashMap<String, String>()
        for (bytes in streams) {
            val s = String(bytes, Charsets.ISO_8859_1)
            if (!s.contains("beginbfchar") && !s.contains("beginbfrange")) continue
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(s).forEach { m ->
                val src = m.groupValues[1].lowercase()
                val dst = m.groupValues[2].chunked(4).mapNotNull { hex -> hex.toIntOrNull(16)?.toChar() }.joinToString("")
                if (dst.isNotBlank() && src.length <= 4) map[src] = dst
            }
        }
        return map
    }

    private fun extractFromContent(bytes: ByteArray, cmap: Map<String, String>): String {
        val s = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        fun emit(raw: String, hex: Boolean) {
            val decoded = if (hex) decodeHex(raw, cmap) else decodeLiteral(raw, cmap)
            if (decoded.isNotBlank()) out.append(decoded)
        }
        Regex("\\(((?:[^()\\\\]|\\\\.)*)\\)\\s*Tj").findAll(s).forEach { emit(it.groupValues[1], false) }
        Regex("\\[((?:.|\\n)*?)]\\s*TJ").findAll(s).forEach { arr ->
            Regex("\\(((?:[^()\\\\]|\\\\.)*)\\)|<([0-9A-Fa-f]+)>").findAll(arr.groupValues[1]).forEach { t ->
                val hex = t.groupValues[2]
                if (hex.isNotEmpty()) emit(hex, true) else emit(t.groupValues[1], false)
            }
        }
        Regex("<([0-9A-Fa-f]+)>\\s*Tj").findAll(s).forEach { emit(it.groupValues[1], true) }
        return out.toString()
    }

    private fun decodeHex(hex: String, cmap: Map<String, String>): String {
        val clean = hex.filter { it in "0123456789abcdefABCDEF" }.lowercase()
        val out = StringBuilder()
        var i = 0
        while (i + 1 < clean.length) {
            val four = clean.substring(i, (i + 4).coerceAtMost(clean.length))
            val mapped = cmap[four] ?: (if (clean.length >= i + 4) cmap[clean.substring(i, i + 4)] else null)
            if (mapped != null && four.length == 4) { out.append(mapped); i += 4; continue }
            val code = clean.substring(i, i + 2).toIntOrNull(16) ?: 0
            if (code in 32..126) out.append(code.toChar())
            i += 2
        }
        return out.toString()
    }

    private fun decodeLiteral(raw: String, cmap: Map<String, String>): String {
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val n = raw[i + 1]
                when {
                    n in '0'..'7' -> {
                        var oct = ""
                        var j = i + 1
                        while (j < raw.length && oct.length < 3 && raw[j] in '0'..'7') { oct += raw[j]; j++ }
                        bytes.write(oct.toInt(8)); i = j; continue
                    }
                    n == 'n' -> bytes.write('\n'.code)
                    n == 'r' -> bytes.write('\r'.code)
                    n == 't' -> bytes.write('\t'.code)
                    else -> bytes.write(n.code)
                }
                i += 2
            } else {
                bytes.write(c.code); i++
            }
        }
        val arr = bytes.toByteArray()
        val hex = arr.joinToString("") { "%02x".format(it) }
        val mapped = cmap[hex] ?: cmap[hex.take(4)]
        if (mapped != null) return mapped
        return String(arr, Charsets.ISO_8859_1)
    }
}
