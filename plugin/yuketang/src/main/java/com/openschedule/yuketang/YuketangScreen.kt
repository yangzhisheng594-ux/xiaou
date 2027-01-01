package com.openschedule.yuketang

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小U 原生雨课堂页：扫码登录 → 课程 → 课件(幻灯片/回放时间线/学情得分) / 作业 / 讨论 / 成绩。
 * 协议参考 @powercess/yuketang-mcp 的只读接口；作业提交、发帖回复暂未接入。
 */
@Composable
fun YuketangScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    var region by remember { mutableStateOf(store.region) }
    var logged by remember { mutableStateOf(store.loggedIn || store.hasUnseenLogin()) }
    var course by remember { mutableStateOf<YktCourse?>(null) }
    var lesson by remember { mutableStateOf<YktActivity?>(null) }
    val sid = if (logged) store.sessionId else ""
    val client = remember(region, sid, logged) { YktClient(region, sid) }
    val loginLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) logged = true else onBack()
    }
    LaunchedEffect(logged) {
        if (!logged) {
            loginLauncher.launch(Intent(context, YuketangQrLoginActivity::class.java))
        }
    }
    LaunchedEffect(logged) { if (logged) store.clearUnseenLogin() }

    BackHandler(enabled = true) {
        when {
            lesson != null -> lesson = null
            course != null -> course = null
            else -> onBack()
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 92.dp)) {
            when {
                !logged -> Box(Modifier.fillMaxSize())
                lesson != null -> LessonDetailPane(client, lesson!!, onBackPane = { lesson = null })
                course != null -> CourseDetailPane(client, region, course!!, onBackPane = { course = null }, onOpenLesson = { lesson = it })
                else -> CourseListPane(client, store, region, onLoginExpired = { logged = false }, onLogout = { logged = false }, onOpenCourse = { course = it })
            }
        }
    }
}

@Composable
internal fun YktTop(title: String, subtitle: String = "", onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回") }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (action != null) action()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

private inline fun <T> yktResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal val YKT_IN_APP_HOSTS = setOf(
    "changjiang.yuketang.cn",
    "open.weixin.qq.com",
    "login.weixin.qq.com",
    "mp.weixin.qq.com",
    "turing.captcha.qcloud.com",
)

internal fun isYktInAppHost(host: String?): Boolean {
    val h = host?.lowercase().orEmpty()
    return h == "yuketang.cn" || h.endsWith(".yuketang.cn") || h in YKT_IN_APP_HOSTS
}

internal const val YKT_NARROW_CSS = """
@media (max-width: 600px) {
  .J_login.login-wraper { overflow: auto; }
  .J_login.login-wraper .wrapper-inner { width: 100% !important; height: auto !important; min-height: 100%; padding: 24px 0; box-sizing: border-box; }
  .J_login.login-wraper .login-box,
  .J_login.login-wraper .server-wrapper,
  .J_login.login-wraper .download-box { max-width: calc(100% - 24px); }
  .J_login.login-wraper .L_title { height: auto; flex-wrap: wrap; row-gap: 8px; font-size: 20px; }
  .J_login.login-wraper .L_title .download-entry,
  .J_login.login-wraper .L_title .language { position: static; transform: none; margin: 0 8px; }
  .J_login.login-wraper .tab-box { flex-wrap: wrap; row-gap: 16px; }
  .page-footer.J_login { position: relative; height: auto; line-height: 1.6; }
  .page-footer.J_login .footer-inner { width: 100%; padding: 12px; box-sizing: border-box; }
  .page-footer.J_login .footer-inner > * { float: none; overflow-wrap: anywhere; }
}
"""

/** 官方登录页是 PC 布局；注入窄屏样式并把默认的扫码页切到「账号密码登录」，避免同机微信扫码死路。 */
internal fun yktLoginFitJs(): String {
    val css = JSONObject.quote(YKT_NARROW_CSS)
    return "(function(){" +
        "var id='xiaou-ykt-narrow';" +
        "if(!document.getElementById(id)){var s=document.createElement('style');s.id=id;s.textContent=$css;(document.head||document.documentElement).appendChild(s);}" +
        "if(window.__xiaouAccountDefault)return;window.__xiaouAccountDefault=true;" +
        "if(!document.querySelector('.mabox.toggle-box[data-type=qrcode]'))return;" +
        "var tries=0;var timer=setInterval(function(){" +
        "if(tries>25){clearInterval(timer);return;}tries++;" +
        "var form=document.querySelector('.form-box');" +
        "if(form&&form.offsetParent!==null){clearInterval(timer);return;}" +
        "var btn=document.querySelector('.mabox.toggle-box[data-type=qrcode] .changeImg');" +
        "if(btn&&btn.getBoundingClientRect().width>0){btn.click();}" +
        "},200);" +
        "})()"
}

internal object YktWebLogin {
    private fun cookieText(region: YktRegion): String {
        val cm = CookieManager.getInstance()
        return listOf(cm.getCookie(region.base).orEmpty(), cm.getCookie(region.base + "/web").orEmpty())
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(";")
    }

    /** 只取官方域名的 sessionid；取第一个 '=' 之后全部内容，保留值里自带的 '='。 */
    fun sessionId(region: YktRegion): String = cookieText(region).split(';').asSequence()
        .map { it.trim() }
        .mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            if (!part.substring(0, idx).trim().equals("sessionid", ignoreCase = true)) return@mapNotNull null
            part.substring(idx + 1).trim().trim('"').takeIf { it.isNotEmpty() }
        }
        .firstOrNull()
        .orEmpty()

    fun clearCookies(region: YktRegion) {
        runCatching {
            val cm = CookieManager.getInstance()
            val names = cookieText(region).split(';').map { it.trim() }.mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx).trim().takeIf { it.isNotEmpty() }
            }.distinct()
            val expired = "Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
            for (url in listOf(region.base, region.base + "/web")) {
                for (name in names) {
                    cm.setCookie(url, "$name=; $expired")
                    cm.setCookie(url, "$name=; $expired; Domain=.yuketang.cn")
                }
            }
            cm.flush()
        }
    }
}

internal fun launchExternal(context: Context, uri: Uri): Boolean = runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

private object YktCourseCache {
    private var session: String = ""
    private var cached: List<YktCourse>? = null

    fun get(sessionId: String): List<YktCourse>? =
        cached?.takeIf { sessionId.isNotBlank() && it.isNotEmpty() && session == sessionId }

    fun put(sessionId: String, list: List<YktCourse>) {
        if (sessionId.isNotBlank()) {
            session = sessionId
            cached = list
        }
    }

    fun clear() {
        session = ""
        cached = null
    }
}

@Composable
private fun CourseListPane(
    client: YktClient,
    store: YktSessionStore,
    region: YktRegion,
    onLoginExpired: () -> Unit,
    onLogout: () -> Unit,
    onOpenCourse: (YktCourse) -> Unit,
) {
    val sessionId = store.sessionId
    var courses by remember(sessionId) { mutableStateOf(YktCourseCache.get(sessionId)) }
    var error by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var live by remember { mutableStateOf<List<YktLiveLesson>>(emptyList()) }
    LaunchedEffect(reload, client, region) {
        if (courses == null) error = ""
        yktResult { client.courses() }
            .onSuccess {
                courses = it
                error = ""
                YktCourseCache.put(sessionId, it)
            }
            .onFailure {
                if (courses == null) error = it.message ?: "加载失败"
                needLogin = (it as? YktException)?.needLogin == true
            }
    }
    LaunchedEffect(reload, client) {
        live = yktResult { client.live() }.getOrNull()?.lessons.orEmpty()
    }
    YktTop(
        "长江雨课堂 · ${store.userName.ifBlank { "已登录" }}",
        action = {
            TextButton({ YktCourseCache.clear(); YktWebLogin.clearCookies(region); store.clear(); onLogout() }) { Text("退出登录") }
        },
    )
    when {
        needLogin -> Column(Modifier.padding(20.dp)) {
            Text("登录已失效，请重新登录。")
            Button({ YktWebLogin.clearCookies(region); store.clear(); onLoginExpired() }, Modifier.padding(top = 12.dp)) { Text("重新登录") }
        }
        courses == null && error.isBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error.isNotBlank() -> Column(Modifier.padding(20.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton({ reload++ }, Modifier.padding(top = 12.dp)) { Text("重试") }
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(live) { l ->
                val target = courses.orEmpty().firstOrNull { it.classroomId == l.classroomId }
                Row(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .clickable(enabled = target != null) { target?.let(onOpenCourse) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("正在上课", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Text(
                            l.courseName.ifBlank { l.classroomName }.ifBlank { "当前课堂" },
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (l.classroomName.isNotBlank() && l.classroomName != l.courseName) {
                            Text(l.classroomName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (target != null) Text("进入课程", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            items(courses.orEmpty()) { c ->
                Column(Modifier.fillMaxWidth().clickable { onOpenCourse(c) }.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(c.name.ifBlank { c.className }, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                    Text(
                        listOf(c.teacher.takeIf { it.isNotBlank() }?.let { "教师 $it" }, c.className.takeIf { it != c.name && it.isNotBlank() }).filterNotNull().joinToString(" · "),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            if (courses.orEmpty().isEmpty()) {
                item { Text("没有查到课程", Modifier.padding(20.dp)) }
            }
        }
    }
}

private val courseTabs = listOf("课件", "作业", "讨论", "成绩")

@Composable
private fun CourseDetailPane(
    client: YktClient,
    region: YktRegion,
    course: YktCourse,
    onBackPane: () -> Unit,
    onOpenLesson: (YktActivity) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    YktTop(course.name.ifBlank { course.className }, course.teacher, onBack = onBackPane)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        courseTabs.forEachIndexed { i, label -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }) }
    }
    when (tab) {
        0 -> ActivitiesTab(client, region, course, onOpenLesson)
        1 -> HomeworkTab(client, course)
        2 -> DiscussionTab(client, course)
        else -> ScoresTab(client, course)
    }
}

@Composable
private fun LoadBlock(error: String?, loading: Boolean, onRetry: () -> Unit, content: @Composable () -> Unit) {
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error != null -> Column(Modifier.padding(20.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton({ onRetry() }, Modifier.padding(top = 12.dp)) { Text("重试") }
        }
        else -> content()
    }
}

@Composable
private fun ActivitiesTab(client: YktClient, region: YktRegion, course: YktCourse, onOpenLesson: (YktActivity) -> Unit) {
    var list by remember { mutableStateOf<List<YktActivity>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        list = null; error = null
        yktResult { client.activities(course.classroomId) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, list == null, { reload++ }) {
        val data = list.orEmpty()
        if (data.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("暂无课堂记录", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(data) { a ->
                    Column(Modifier.fillMaxWidth().clickable { onOpenLesson(a) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(a.title.ifBlank { "课堂记录" }, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(formatTs(a.createTime * 1000), if (a.finished) "已看" else "未完成").joinToString(" · "),
                            fontSize = 12.sp, color = if (a.finished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun HomeworkTab(client: YktClient, course: YktCourse) {
    var progress by remember { mutableStateOf<YktProgress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        progress = null; error = null
        yktResult { client.courseProgress(course.classroomId, course.courseId) }
            .onSuccess { progress = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, progress == null, { reload++ }) {
        val leaves = progress?.leaves.orEmpty().filter { it.leafType == 6 }
        LazyColumn(Modifier.fillMaxSize()) {
            if (leaves.isEmpty()) {
                item {
                    Text(
                        "没有查到作业条目。该课程的作业可能只在雨课堂网页端发布，或所属学期未同步。",
                        Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(leaves) { lf ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(lf.name, fontWeight = FontWeight.Medium)
                    val bits = mutableListOf<String>()
                    if (lf.deadlineSec > 0) bits += "截止 ${formatTs(lf.deadlineSec * 1000)}"
                    if (lf.userScore != null && lf.totalScore != null) bits += "得分 ${fmtScore(lf.userScore)}/${fmtScore(lf.totalScore)}"
                    if (lf.status.isNotBlank()) bits += lf.status
                    if (bits.isNotEmpty()) Text(bits.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            item {
            }
        }
    }
}

@Composable
private fun DiscussionTab(client: YktClient, course: YktCourse) {
    var data by remember { mutableStateOf<Pair<List<YktAnnouncement>, List<YktTopic>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        data = null; error = null
        yktResult { client.announcements(course.classroomId) to client.topics(course.classroomId) }
            .onSuccess { data = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, data == null, { reload++ }) {
        val (ann, topics) = data ?: (emptyList<YktAnnouncement>() to emptyList<YktTopic>())
        LazyColumn(Modifier.fillMaxSize()) {
            if (ann.isNotEmpty()) {
                item { Text("公告", Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold) }
                items(ann) { a ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(a.title, fontWeight = FontWeight.Medium)
                        if (a.content.isNotBlank()) Text(a.content, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (a.time.isNotBlank()) Text(a.time, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
            item { Text("讨论", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold) }
            if (topics.isEmpty()) {
                item { Text("讨论区还没有帖子。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(topics) { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(t.title.ifBlank { t.content.take(30) }, fontWeight = FontWeight.Medium)
                    if (t.content.isNotBlank()) Text(t.content, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(listOf(t.author, "${t.replies} 回复", t.time).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            item {
            }
        }
    }
}

@Composable
private fun ScoresTab(client: YktClient, course: YktCourse) {
    var progress by remember { mutableStateOf<YktProgress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        progress = null; error = null
        yktResult { client.courseProgress(course.classroomId, course.courseId) }
            .onSuccess { progress = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, progress == null, { reload++ }) {
        val scored = progress?.leaves.orEmpty().filter { it.userScore != null || it.status.isNotBlank() || it.total != null }
        LazyColumn(Modifier.fillMaxSize()) {
            if (scored.isEmpty()) {
                item { Text("该课程暂无可显示的学情分数。", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(scored) { lf ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(lf.name, fontWeight = FontWeight.Medium)
                    val bits = mutableListOf<String>()
                    if (lf.userScore != null && lf.totalScore != null) bits += "得分 ${fmtScore(lf.userScore)}/${fmtScore(lf.totalScore)}"
                    else if (lf.userScore != null) bits += "得分 ${fmtScore(lf.userScore)}"
                    if (lf.done != null && lf.total != null) bits += "进度 ${lf.done}/${lf.total}"
                    if (lf.status.isNotBlank()) bits += lf.status
                    if (bits.isNotEmpty()) Text(bits.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}

@Composable
private fun LessonDetailPane(client: YktClient, lesson: YktActivity, onBackPane: () -> Unit) {
    val scopeRegionBase = client.region.base
    var presentations by remember { mutableStateOf<List<YktPresentation>?>(null) }
    var replay by remember { mutableStateOf<YktReplay?>(null) }
    var score by remember { mutableStateOf<YktScoreDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var openPresentation by remember { mutableStateOf<YktPresentation?>(null) }

    LaunchedEffect(reload, client, lesson.id) {
        presentations = null; replay = null; score = null; error = null
        yktResult {
            val p = yktResult { client.lessonSummary(lesson.id) }.getOrElse { emptyList() }
            val r = yktResult { client.replay(lesson.id) }.getOrNull()
            val s = yktResult { client.scoreDetail(lesson.id) }.getOrNull()
            Triple(p, r, s)
        }.onSuccess { (p, r, s) -> presentations = p; replay = r; score = s }
            .onFailure { error = it.message ?: "加载失败" }
    }

    val current = openPresentation
    if (current != null) {
        PresentationPane(client, lesson.id, current) { openPresentation = null }
        return
    }

    YktTop(lesson.title.ifBlank { "课堂详情" }, formatTs(lesson.createTime * 1000), onBack = onBackPane)
    LoadBlock(error, presentations == null, { reload++ }) {
        LazyColumn(Modifier.fillMaxSize()) {
            val scoreValue = score
            if (scoreValue != null && (scoreValue.studentScore != 0.0 || scoreValue.parts.isNotEmpty())) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text("学情得分 ${fmtScore(scoreValue.studentScore)}", fontWeight = FontWeight.SemiBold)
                        if (scoreValue.parts.isNotEmpty()) {
                            Text(scoreValue.parts.joinToString(" · ") { "${it.name} ${fmtScore(it.percent)}%" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
            item { Text("课件", Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold) }
            val pres = presentations.orEmpty()
            if (pres.isEmpty()) {
                item { Text("这节课没有可回看的课件。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(pres) { p ->
                Row(Modifier.fillMaxWidth().clickable { openPresentation = p }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title.ifBlank { "课件" }, fontWeight = FontWeight.Medium)
                        Text("${p.slidesCount} 页", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("查看幻灯片", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            val rp = replay
            item { Text("课堂回放", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold) }
            if (rp == null) {
                item { Text("这节课没有回放时间线。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                item {
                    Text(
                        "时长 ${formatDuration(rp.durationMs)} · 讲过 ${rp.shownSlides.size} 页 · ${rp.events.size} 个事件",
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(rp.events.take(200)) { e ->
                    val text = if (e.kind == "slide") "翻到第 ${e.slideIndex} 页" else e.title.ifBlank { e.code.ifBlank { "课堂事件" } }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                        Text(formatDuration(e.atMs), Modifier.width(56.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text, fontSize = 13.sp)
                    }
                }
                item {
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun PresentationPane(client: YktClient, lessonId: String, presentation: YktPresentation, onBackPane: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var slides by remember { mutableStateOf<List<YktSlide>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    LaunchedEffect(reload, client, presentation.id) {
        slides = null; error = null
        yktResult { client.slides(presentation.id, lessonId) }
            .onSuccess { slides = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    YktTop(
        presentation.title.ifBlank { "课件" },
        "${slides?.size ?: presentation.slidesCount} 页",
        onBack = onBackPane,
        action = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    downloading = true
                    scope.launch {
                        val result = yktResult {
                            YuketangDownloader.downloadPresentationPdf(context, client, lessonId, presentation)
                        }
                        downloading = false
                        result.onSuccess { path ->
                            Toast.makeText(context, "已保存到 $path", Toast.LENGTH_LONG).show()
                        }.onFailure { e ->
                            Toast.makeText(context, e.message ?: "下载失败", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            ) { Text(if (downloading) "下载中…" else "下载 PDF") }
        },
    )
    LoadBlock(error, slides == null, { reload++ }) {
        val data = slides.orEmpty()
        if (data.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("这份课件没有可显示的页面。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(2), Modifier.fillMaxSize().padding(8.dp)) {
                items(data) { s ->
                    Column(Modifier.padding(4.dp)) {
                        RemoteImage(absUrl(client.region.base, s.cover), Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Text(
                            "第 ${s.index} 页" + if (s.hasProblem) " · 含题" else "",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteImage(url: String, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(null, url) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", YktClient.UA).build()
                YktClient.http.newCall(req).execute().use { r ->
                    if (r.isSuccessful) {
                        val bytes = r.body.bytes()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } else null
                }
            }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Fit)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

private fun absUrl(base: String, cover: String): String = when {
    cover.startsWith("http://") || cover.startsWith("https://") -> cover
    cover.startsWith("//") -> "https:$cover"
    cover.startsWith("/") -> base + cover
    else -> "$base/$cover"
}

private fun formatTs(ms: Long): String {
    if (ms <= 0) return ""
    return runCatching { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ms)) }.getOrDefault("")
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

private fun fmtScore(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)