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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.XiaouLoader
import com.openschedule.core.ui.XiaouLoading
import com.openschedule.core.data.AiCapability
import com.openschedule.core.data.AiCredentialStore
import com.openschedule.core.data.AiGateway
import com.openschedule.core.data.AiGatewayOcrProvider
import com.openschedule.core.data.AiResult
import com.openschedule.core.data.AiTaskRequest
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
fun YuketangScreen(onBack: () -> Unit, onImmersiveChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    var region by remember { mutableStateOf(store.region) }
    var logged by remember { mutableStateOf(store.loggedIn || store.hasUnseenLogin()) }
    var course by remember { mutableStateOf<YktCourse?>(null) }
    var lesson by remember { mutableStateOf<YktActivity?>(null) }
    var courseTab by remember(course?.classroomId) { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    val updateReading: (Boolean) -> Unit = { reading = it; onImmersiveChange(it) }
    DisposableEffect(Unit) { onDispose { onImmersiveChange(false) } }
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

    Surface(Modifier.fillMaxSize(), color = Color.White) {
        Column(Modifier.fillMaxSize()) {
            when {
                !logged -> Box(Modifier.fillMaxSize())
                lesson != null -> LessonDetailPane(client, lesson!!, onBackPane = { lesson = null }, onImmersiveChange = updateReading)
                course != null -> CourseDetailPane(
                    client, region, course!!,
                    tab = courseTab,
                    onTabChange = { courseTab = it },
                    onOpenLesson = { lesson = it },
                    onBackPane = { course = null; lesson = null },
                    onImmersiveChange = updateReading,
                )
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
    private val cached = mutableMapOf<Int, List<YktCourse>>()

    fun get(sessionId: String, identity: Int): List<YktCourse>? =
        cached[identity]?.takeIf { sessionId.isNotBlank() && it.isNotEmpty() && session == sessionId }

    fun put(sessionId: String, identity: Int, list: List<YktCourse>) {
        if (sessionId.isNotBlank()) {
            if (session != sessionId) {
                cached.clear()
                session = sessionId
            }
            cached[identity] = list
        }
    }

    fun clear() {
        session = ""
        cached.clear()
    }
}

internal val YKT_CARD_PALETTE = listOf(
    Color(0xFFFE845C) to Color(0xFFFF8584),
    Color(0xFF00BCC9) to Color(0xFF09CFC0),
    Color(0xFF4968F4) to Color(0xFF56A4FB),
    Color(0xFF9870F4) to Color(0xFFB07EFC),
)

/** color_code 来自雨课堂课程接口：0 珊瑚橙、1 青绿，其余按官方网页版备用色兜底。 */
internal fun yktCoursePalette(course: YktCourse): Pair<Color, Color> =
    YKT_CARD_PALETTE.getOrNull(course.colorCode) ?: YKT_CARD_PALETTE[1]

/** 课程的完整班级名（不截断）；接口里 classroom 的 name 就是「学期-课程性质-班级」全称。 */
internal fun yktClassLabel(course: YktCourse): String =
    course.className.trim().ifBlank { course.name.trim() }

/** 从班级全称前缀提取开课学期（如「2026秋」），提取不到再退回接口 term，不猜值。 */
internal fun yktTermLabel(course: YktCourse): String {
    val raw = yktClassLabel(course)
    val prefix = Regex("^(\\d{4})\\s*([春夏秋冬])").find(raw)?.let { it.groupValues[1] + it.groupValues[2] }
    if (!prefix.isNullOrBlank()) return prefix
    val head = raw.substringBefore('-').trim()
    if (head.matches(Regex("\\d{4}.*"))) return head
    return course.term.takeIf { it > 0 }?.toString().orEmpty()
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
    var tab by remember { mutableIntStateOf(2) } // 1=我教的课 2=我听的课
    var learn by remember(sessionId) { mutableStateOf(YktCourseCache.get(sessionId, 2)) }
    var teach by remember(sessionId) { mutableStateOf(YktCourseCache.get(sessionId, 1)) }
    var error by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var live by remember { mutableStateOf<List<YktLiveLesson>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val current = if (tab == 2) learn else teach
    LaunchedEffect(tab) { error = "" }
    LaunchedEffect(tab, query) { listState.scrollToItem(0) }
    LaunchedEffect(reload, client, region, tab) {
        if ((if (tab == 2) learn else teach) == null) error = ""
        yktResult { client.courses(tab) }
            .onSuccess {
                if (tab == 2) learn = it else teach = it
                error = ""
                YktCourseCache.put(sessionId, tab, it)
            }
            .onFailure {
                if ((if (tab == 2) learn else teach) == null) error = it.message ?: "加载失败"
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
    Row(
        Modifier.fillMaxWidth().background(Color.White).padding(start = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(1 to "我教的课", 2 to "我听的课").forEach { (id, label) ->
            val selected = tab == id
            Column(
                Modifier.clickable { tab = id }.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    fontSize = 17.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) Color(0xFF222222) else Color(0xFF888888),
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier.width(44.dp).height(3.dp)
                        .background(if (selected) Color(0xFF3A7BF7) else Color.Transparent, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
    HorizontalDivider(color = Color(0xFFF0F1F4))
    Row(
        Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = Color(0xFF222222),
            ),
            cursorBrush = SolidColor(Color(0xFF3A7BF7)),
            modifier = Modifier.fillMaxWidth().height(42.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(Color(0xFFF4F5F7)),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text("搜索课程", fontSize = 14.sp, color = Color(0xFF9AA0A8), maxLines = 1)
                        }
                        inner()
                    }
                    if (query.isNotEmpty()) {
                        Text(
                            "×",
                            Modifier.clickable { query = "" }.padding(start = 8.dp),
                            fontSize = 18.sp,
                            color = Color(0xFF9AA0A8),
                        )
                    }
                }
            },
        )
    }
    when {
        needLogin -> Column(Modifier.padding(20.dp)) {
            Text("登录已失效，请重新登录。")
            Button({ YktWebLogin.clearCookies(region); store.clear(); onLoginExpired() }, Modifier.padding(top = 12.dp)) { Text("重新登录") }
        }
        current == null && error.isBlank() -> XiaouLoading("正在加载课程…", Modifier.fillMaxSize())
        error.isNotBlank() -> Column(Modifier.padding(20.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton({ reload++ }, Modifier.padding(top = 12.dp)) { Text("重试") }
        }
        else -> {
            val data = current.orEmpty()
            val q = query.trim()
            val filtered = filterCourses(data, q)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = LocalFloatingNavSpace.current + 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (tab == 2 && live.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            live.forEach { l ->
                                val target = data.firstOrNull { it.classroomId == l.classroomId }
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .clickable(enabled = target != null) { target?.let(onOpenCourse) }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("正在上课", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                        Text(
                                            l.courseName.ifBlank { l.classroomName }.ifBlank { "当前课堂" },
                                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (target != null) Text("进入课程", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
                itemsIndexed(filtered, key = { _, c -> c.classroomId.ifBlank { c.name } }) { _, c ->
                    YktCourseCard(c) { onOpenCourse(c) }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            if (q.isBlank()) "没有查到课程" else "没有匹配「$q」的课程",
                            Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YktCourseCard(course: YktCourse, onClick: () -> Unit) {
    val (start, end) = yktCoursePalette(course)
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth()
            .shadow(2.dp, shape)
            .clip(shape)
            .background(Brush.linearGradient(listOf(start, end)))
            .clickable(onClick = onClick),
    ) {
        if (course.logo.isNotBlank()) {
            RemoteImage(
                course.logo,
                Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp).size(68.dp).alpha(0.22f),
                placeholderColor = null,
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (course.role == 6) {
                    Text(
                        "旁听",
                        color = Color.White.copy(alpha = 0.95f),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    course.name.ifBlank { course.className },
                    Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 25.sp,
                )
            }
            Row(verticalAlignment = Alignment.Top) {
                Row(
                    Modifier.widthIn(min = 78.dp, max = 112.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(course.teacher.take(1).ifBlank { "师" }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (course.teacherAvatar.isNotBlank()) {
                            RemoteImage(
                                course.teacherAvatar,
                                Modifier.matchParentSize().clip(CircleShape),
                                placeholderColor = null,
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        course.teacher.ifBlank { "教师" },
                        color = Color.White.copy(alpha = 0.97f),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    val term = yktTermLabel(course)
                    Text(
                        if (term.isNotBlank()) "班级 · $term" else "班级",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        yktClassLabel(course),
                        color = Color.White.copy(alpha = 0.97f),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    )
                }
            }
        }
    }
}

private val courseTabs = listOf("课堂", "课件", "作业", "讨论", "公告", "成绩")

@Composable
private fun CourseDetailPane(
    client: YktClient,
    region: YktRegion,
    course: YktCourse,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onOpenLesson: (YktActivity) -> Unit,
    onBackPane: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf<Pair<String, YktPresentation>?>(null) }
    var qaOpen by remember { mutableStateOf(false) }
    val target = open
    if (target != null) {
        PresentationPane(client, target.first, target.second, course.name, onBackPane = { open = null }, onImmersiveChange = onImmersiveChange, courseId = course.courseId)
        return
    }
    if (qaOpen) {
        LectureQaPane(course.name, onBack = { qaOpen = false })
        return
    }
    val (start, end) = yktCoursePalette(course)
    val term = yktTermLabel(course)
    Box(
        Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(start, end))),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.11f), radius = size.height * 0.8f, center = Offset(size.width * 0.9f, size.height * 0.55f))
            drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.4f, center = Offset(size.width * 0.68f, size.height * 0.02f))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            IconButton(onBackPane, modifier = Modifier.padding(top = 4.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(
                    course.name.ifBlank { course.className },
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 25.sp,
                )
                Spacer(Modifier.height(4.dp))
                val meta = buildList {
                    add("教师：${course.teacher.ifBlank { "未标注" }}")
                    if (term.isNotBlank()) add("学期：$term")
                    if (course.role == 6) add("旁听")
                }.joinToString(" · ")
                Text(meta, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    "班级：${yktClassLabel(course)}",
                    color = Color.White.copy(alpha = 0.96f),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth().background(Color.White)) {
        courseTabs.forEachIndexed { i, label ->
            val selected = tab == i
            Column(
                Modifier.weight(1f).clickable { onTabChange(i) }.padding(top = 11.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) Color(0xFF3A7BF7) else Color(0xFF666666),
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier.width(26.dp).height(3.dp).background(
                        if (selected) Color(0xFF3A7BF7) else Color.Transparent,
                        RoundedCornerShape(2.dp),
                    ),
                )
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    when (tab) {
        0 -> ClassroomTab(client, course, onOpenLesson)
        1 -> CoursewareTab(client, course, onOpen = { lessonId, pres -> open = lessonId to pres }, onOpenQa = { qaOpen = true })
        2 -> HomeworkTab(client, course)
        3 -> DiscussionTab(client, course)
        4 -> AnnouncementsTab(client, course)
        else -> ScoresTab(client, course)
    }
}

@Composable
private fun LoadBlock(error: String?, loading: Boolean, onRetry: () -> Unit, content: @Composable () -> Unit) {
    when {
        loading -> XiaouLoading("正在加载…", Modifier.fillMaxSize())
        error != null -> Column(Modifier.padding(20.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton({ onRetry() }, Modifier.padding(top = 12.dp)) { Text("重试") }
        }
        else -> content()
    }
}

@Composable
private fun ClassroomTab(client: YktClient, course: YktCourse, onOpenLesson: (YktActivity) -> Unit) {
    var list by remember { mutableStateOf<List<YktActivity>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client, course.classroomId) {
        list = null; error = null
        yktResult { client.activities(course.classroomId) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, list == null, { reload++ }) {
        val rows = list.orEmpty()
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "没有查到课堂记录。\n可能该课程尚未在雨课堂发布课堂活动。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text(
                        "共 ${rows.size} 条课堂记录",
                        Modifier.padding(start = 18.dp, top = 12.dp, bottom = 4.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
                items(rows) { act ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenLesson(act) }.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                act.title.ifBlank { "课堂" },
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = Color(0xFF222222),
                                lineHeight = 21.sp,
                            )
                            val bits = buildList {
                                formatTs(act.createTime * 1000).takeIf { it.isNotBlank() }?.let { add(it) }
                                add(if (act.finished) "已结束" else "进行中")
                            }.joinToString(" · ")
                            Text(bits, fontSize = 12.sp, color = Color(0xFF8A8F99))
                        }
                        Text("详情 ›", fontSize = 12.sp, color = Color(0xFF3A7BF7))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Color(0xFFEFF1F4))
                }
                item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
            }
        }
    }
}

@Composable
private fun CoursewareTab(client: YktClient, course: YktCourse, onOpen: (String, YktPresentation) -> Unit, onOpenQa: () -> Unit = {}) {
    var list by remember { mutableStateOf<List<YktCourseware>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client, course.classroomId) {
        list = null; error = null
        yktResult { client.courseware(course.classroomId, course.universityId, course.platformId) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, list == null, { reload++ }) {
        val rows = list.orEmpty().flatMap { cw ->
            cw.presentationIds.mapIndexed { i, pid ->
                val title = if (cw.presentationIds.size > 1) "${cw.name}（${i + 1}）" else cw.name
                YktPresentation(pid, title.ifBlank { "课件" }, cw.cover, 0) to cw.lessonId
            }
        }
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "没有查到这门课的课件。\n可能老师未上传课件，或该课程在雨课堂网页端未发布学习内容。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenQa() }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "课件搜索 · 提问",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF3A7BF7),
                            modifier = Modifier.weight(1f),
                        )
                        Text("检索已收录课件文字 / 问课件问题 ›", fontSize = 12.sp, color = Color(0xFF8A8F99))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color(0xFFEFF1F4))
                }
                item {
                    Text(
                        "共 ${rows.size} 个课件",
                        Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
                items(rows) { (pres, lessonId) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(lessonId, pres) }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoursewareThumb(client, lessonId, pres.id, Modifier.width(112.dp).height(63.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                pres.title,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = Color(0xFF222222),
                                lineHeight = 20.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("课件 · 点击查看预览", fontSize = 12.sp, color = Color(0xFF8A8F99))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("›", fontSize = 20.sp, color = Color(0xFFB0B4BB))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color(0xFFEFF1F4))
                }
                item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
            }
        }
    }
}

@Composable
private fun CoursewareThumb(client: YktClient, lessonId: String, presentationId: String, modifier: Modifier) {
    var cover by remember(lessonId, presentationId) { mutableStateOf<String?>(null) }
    var loaded by remember(lessonId, presentationId) { mutableStateOf(false) }
    LaunchedEffect(lessonId, presentationId) {
        val slides = yktResult { client.slides(presentationId, lessonId) }.getOrNull()
        cover = slides?.firstOrNull()?.cover?.takeIf { it.isNotBlank() }?.let { absUrl(client.region.base, it) }
        loaded = true
    }
    Box(
        modifier.clip(RoundedCornerShape(6.dp))
            .background(Color(0xFFF2F3F5))
            .border(1.dp, Color(0xFFE4E7EC), RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val url = cover
        when {
            !url.isNullOrBlank() -> RemoteImage(url, Modifier.fillMaxSize(), placeholderColor = null)
            !loaded -> XiaouLoader(size = 18.dp)
            else -> Text("课件", color = Color(0xFF9AA0A8), fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
        val allLeaves = progress?.leaves.orEmpty()
        val typed = allLeaves.filter { it.leafType == 6 }
        val leaves = if (typed.isNotEmpty()) typed else allLeaves.filter {
            Regex("(作业|试卷|考试|测验|习题)").containsMatchIn(it.name)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (leaves.isEmpty()) {
                item {
                    Text(
                        "没有查到作业条目。该课程的作业可能只在雨课堂网页端发布，或所属学期未同步。",
                        Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item {
                    Text(
                        "共 ${leaves.size} 项作业/测验",
                        Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
            }
            items(leaves) { lf ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lf.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, lineHeight = 21.sp)
                        if (lf.locked) Text("已锁定", fontSize = 11.sp, color = Color(0xFFD9534F))
                    }
                    val bits = mutableListOf<String>()
                    if (lf.deadlineSec > 0) bits += "截止 ${formatTs(lf.deadlineSec * 1000)}"
                    if (lf.userScore != null && lf.totalScore != null) bits += "得分 ${fmtScore(lf.userScore)}/${fmtScore(lf.totalScore)}"
                    else if (lf.userScore != null) bits += "得分 ${fmtScore(lf.userScore)}"
                    if (lf.status.isNotBlank()) bits += lf.status
                    if (bits.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(bits.joinToString(" · "), fontSize = 12.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            item {
                Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp))
            }
        }
    }
}

@Composable
private fun DiscussionTab(client: YktClient, course: YktCourse) {
    var topics by remember { mutableStateOf<List<YktTopic>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        topics = null; error = null
        yktResult { client.topics(course.classroomId) }
            .onSuccess { topics = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, topics == null, { reload++ }) {
        val rows = topics.orEmpty()
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("讨论区还没有帖子。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text(
                        "共 ${rows.size} 条讨论",
                        Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
                items(rows) { t ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(t.title.ifBlank { t.content.take(30) }, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
                        if (t.content.isNotBlank()) Text(t.content, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            listOf(t.author, "${t.replies} 回复", t.time).filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
                item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
            }
        }
    }
}

@Composable
private fun AnnouncementsTab(client: YktClient, course: YktCourse) {
    var list by remember { mutableStateOf<List<YktAnnouncement>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client) {
        list = null; error = null
        yktResult { client.announcements(course.classroomId) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, list == null, { reload++ }) {
        val rows = list.orEmpty()
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("老师还没有发布公告。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text(
                        "共 ${rows.size} 条公告",
                        Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
                items(rows) { a ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 11.dp)) {
                        Text(a.title, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp)
                        if (a.content.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(a.content, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (a.time.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(a.time, fontSize = 11.sp, color = Color(0xFF8A8F99))
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
                item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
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
        val leaves = progress?.leaves.orEmpty()
        val withData = leaves.filter { it.userScore != null || it.status.isNotBlank() || it.total != null || it.totalScore != null }
        val shown = if (withData.isNotEmpty()) withData else leaves
        LazyColumn(Modifier.fillMaxSize()) {
            if (leaves.isNotEmpty()) {
                item {
                    Text(
                        "共 ${leaves.size} 项学习内容 · ${withData.size} 项有得分/状态记录",
                        Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                        fontSize = 12.sp, color = Color(0xFF8A8F99),
                    )
                }
            }
            if (shown.isEmpty()) {
                item { Text("该课程暂无可显示的学情分数。", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(shown) { lf ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lf.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, lineHeight = 21.sp)
                        if (lf.locked) Text("已锁定", fontSize = 11.sp, color = Color(0xFFD9534F))
                    }
                    val bits = mutableListOf<String>()
                    if (lf.userScore != null && lf.totalScore != null) bits += "得分 ${fmtScore(lf.userScore)}/${fmtScore(lf.totalScore)}"
                    else if (lf.userScore != null) bits += "得分 ${fmtScore(lf.userScore)}"
                    if (lf.done != null && lf.total != null) bits += "进度 ${lf.done}/${lf.total}"
                    if (lf.status.isNotBlank()) bits += lf.status
                    if (lf.deadlineSec > 0) bits += "截止 ${formatTs(lf.deadlineSec * 1000)}"
                    if (bits.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(bits.joinToString(" · "), fontSize = 12.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
            item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
        }
    }
}

@Composable
private fun LessonDetailPane(client: YktClient, lesson: YktActivity, onBackPane: () -> Unit, onImmersiveChange: (Boolean) -> Unit) {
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
        PresentationPane(client, lesson.id, current, lesson.title, onBackPane = { openPresentation = null }, onImmersiveChange = onImmersiveChange)
        return
    }

    YktTop(lesson.title.ifBlank { "课堂详情" }, formatTs(lesson.createTime * 1000), onBack = onBackPane)
    LoadBlock(error, presentations == null, { reload++ }) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        lesson.title.ifBlank { "课堂详情" },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                    )
                    val info = buildList {
                        formatTs(lesson.createTime * 1000).takeIf { it.isNotBlank() }?.let { add(it) }
                        add(if (lesson.finished) "已结束" else "进行中")
                    }.joinToString(" · ")
                    Text(info, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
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
            item { Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp)) }
        }
    }
}

@Composable
private fun PresentationPane(
    client: YktClient,
    lessonId: String,
    presentation: YktPresentation,
    sourceLabel: String,
    onBackPane: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
    courseId: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnImmersiveChange by rememberUpdatedState(onImmersiveChange)
    BackHandler { onBackPane() }
    DisposableEffect(presentation.id) {
        latestOnImmersiveChange(true)
        onDispose {
            if (YktOpenPresentationState.current?.presentationId == presentation.id) {
                YktOpenPresentationState.current = null
            }
            latestOnImmersiveChange(false)
        }
    }
    var slides by remember { mutableStateOf<List<YktSlide>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    val lectureStore = remember { LectureContentStore(context) }
    var pageTexts by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var editingPage by remember { mutableStateOf<Int?>(null) }
    var pageDraft by remember { mutableStateOf("") }
    val aiOcrStore = remember { AiCredentialStore(context) }
    val aiOcrGateway = remember(aiOcrStore) { AiGateway(aiOcrStore, ocrProvider = AiGatewayOcrProvider(aiOcrStore)) }
    var ocrBusyPage by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(presentation.id, reload) {
        pageTexts = withContext(Dispatchers.IO) {
            runCatching {
                lectureStore.documents()
                    .firstOrNull { it.id == LecturePipeline.slideDocId(presentation.id) }
                    ?.pages?.filter { it.text.isNotBlank() }?.associate { it.pageIndex to it.text }
                    .orEmpty()
            }.getOrDefault(emptyMap())
        }
    }
    LaunchedEffect(reload, client, presentation.id) {
        slides = null; error = null
        if (YktOpenPresentationState.current?.presentationId == presentation.id) {
            YktOpenPresentationState.current = null
        }
        yktResult { client.slides(presentation.id, lessonId) }
            .onSuccess { list ->
                slides = list
                if (list.isNotEmpty()) {
                    YktOpenPresentationState.current = YktOpenPresentation(
                        presentationId = presentation.id,
                        title = presentation.title.ifBlank { "课件" },
                        course = sourceLabel,
                        slideUrls = list.sortedBy { it.index }.map { absUrl(client.region.base, it.cover) },
                    )
                }
            }
            .onFailure { error = it.message ?: "加载失败" }
    }
    YktTop(
        presentation.title.ifBlank { "课件" },
        "${slides?.size?.let { "$it 页" } ?: "加载中"}",
        onBack = onBackPane,
        action = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    downloading = true
                    scope.launch {
                        val result = yktResult {
                            YuketangDownloader.downloadPresentationPdf(context, client, lessonId, presentation, sourceLabel)
                        }
                        downloading = false
                        result.onSuccess {
                            Toast.makeText(context, "已保存到资料库「雨课堂课件」", Toast.LENGTH_LONG).show()
                        }.onFailure { e ->
                            Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            ) { Text(if (downloading) "保存中…" else "保存到资料库") }
        },
    )
    LoadBlock(error, slides == null, { reload++ }) {
        val data = slides.orEmpty()
        if (data.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("这份课件没有可显示的页面。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().background(Color(0xFFF2F3F5)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(data, key = { it.index }) { s ->
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .padding(bottom = 6.dp),
                    ) {
                        RemoteImage(
                            absUrl(client.region.base, s.cover),
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            placeholderColor = Color(0xFFF4F5F7),
                        )
                        Text(
                            "第 ${s.index} 页" + if (s.hasProblem) " · 含题" else "",
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp),
                            fontSize = 12.sp,
                            color = Color(0xFF8A8F99),
                        )
                        val manual = pageTexts[s.index].orEmpty()
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                manual.ifBlank { "未收录文字" },
                                modifier = Modifier.weight(1f),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = if (manual.isBlank()) Color(0xFFB0B4BB) else Color(0xFF333333),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                enabled = ocrBusyPage == null,
                                onClick = {
                                    ocrBusyPage = s.index
                                    scope.launch {
                                        // 先走本机离线 OCR（ML Kit，免费秒出）；识别不出再走设置里自配的 AI 视觉模型（需模型支持图片）。
                                        val outcome = withContext(Dispatchers.IO) {
                                            val bytes = runCatching { LecturePipeline.slideImage(client, s.cover) }.getOrNull()
                                            if (bytes == null) return@withContext null to "课件图片下载失败，请检查网络后重试"
                                            val local = runCatching { LocalSlideOcrEngine.recognize(bytes) }.getOrNull()
                                            if (!local.isNullOrBlank()) return@withContext local to null
                                            val r = runCatching {
                                                aiOcrGateway.execute(AiTaskRequest(capability = AiCapability.OCR, images = listOf(bytes)))
                                            }.getOrElse { AiResult.Failure("", AiCapability.OCR, "ERROR", it.message ?: "AI 识别失败") }
                                            when (r) {
                                                is AiResult.Success -> r.text to null
                                                is AiResult.Failure -> null to r.message
                                            }
                                        }
                                        val (text, errMsg) = outcome
                                        if (text.isNullOrBlank()) {
                                            ocrBusyPage = null
                                            Toast.makeText(context, "识别失败：${errMsg ?: "没有识别到文字"}", Toast.LENGTH_LONG).show()
                                            return@launch
                                        }
                                        val doc = withContext(Dispatchers.IO) {
                                            runCatching {
                                                LecturePipeline.saveSlidePageText(
                                                    lectureStore, courseId, lessonId, presentation.id,
                                                    presentation.title.ifBlank { "雨课堂课件" }, s.index, text,
                                                    SlideTextSource.OCR,
                                                )
                                            }.getOrNull()
                                        }
                                        ocrBusyPage = null
                                        if (doc != null) {
                                            pageTexts = doc.pages.filter { it.text.isNotBlank() }.associate { it.pageIndex to it.text }
                                            Toast.makeText(context, "已识别第 ${s.index} 页", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "文字已识别但保存失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            ) { Text(if (ocrBusyPage == s.index) "识别中…" else "识别文字", fontSize = 12.sp) }
                            TextButton(onClick = { editingPage = s.index; pageDraft = manual }) {
                                Text(if (manual.isBlank()) "补充文字" else "改文字", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    val edit = editingPage
    if (edit != null) {
        AlertDialog(
            onDismissRequest = { editingPage = null },
            title = { Text("第 $edit 页文字") },
            text = {
                OutlinedTextField(
                    value = pageDraft,
                    onValueChange = { pageDraft = it.take(4000) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("粘贴或输入这一页的文字，用于课件搜索与问答") },
                    minLines = 4,
                    maxLines = 8,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val text = pageDraft
                    editingPage = null
                    scope.launch {
                        val doc = withContext(Dispatchers.IO) {
                            runCatching {
                                LecturePipeline.saveSlidePageText(
                                    lectureStore, courseId, lessonId, presentation.id,
                                    presentation.title.ifBlank { "雨课堂课件" }, edit, text,
                                )
                            }.getOrNull()
                        }
                        if (doc != null) {
                            pageTexts = doc.pages.filter { it.text.isNotBlank() }.associate { it.pageIndex to it.text }
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingPage = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun RemoteImage(
    url: String,
    modifier: Modifier,
    placeholderColor: Color? = Color.Unspecified,
    contentScale: ContentScale = ContentScale.Fit,
) {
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
        Image(b.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        when (placeholderColor) {
            null -> Unit
            Color.Unspecified -> Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
            else -> Box(modifier.background(placeholderColor))
        }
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