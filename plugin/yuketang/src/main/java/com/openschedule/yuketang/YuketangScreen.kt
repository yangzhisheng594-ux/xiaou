package com.openschedule.yuketang

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
    var logged by remember { mutableStateOf(store.loggedIn) }
    var course by remember { mutableStateOf<YktCourse?>(null) }
    var lesson by remember { mutableStateOf<YktActivity?>(null) }
    val sid = if (logged) store.sessionId else ""
    val client = remember(region, sid, logged) { YktClient(region, sid) }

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
                !logged -> LoginPane(store, region, { region = it }, onLogged = { logged = true })
                lesson != null -> LessonDetailPane(client, lesson!!, onBackPane = { lesson = null })
                course != null -> CourseDetailPane(client, region, course!!, onBackPane = { course = null }, onOpenLesson = { lesson = it })
                else -> CourseListPane(client, store, region, onLoginExpired = { logged = false }, onLogout = { logged = false }, onOpenCourse = { course = it })
            }
        }
    }
}

@Composable
private fun YktTop(title: String, subtitle: String = "", onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginPane(store: YktSessionStore, region: YktRegion, onRegion: (YktRegion) -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingRegion by remember { mutableStateOf<YktRegion?>(null) }
    var ticket by remember {
        val pending = store.pendingLogin()
        mutableStateOf(
            pending?.let { (r, token) ->
                pendingRegion = r
                YktQrTicket("", token)
            },
        )
    }
    var status by remember { mutableStateOf(if (ticket != null) "检测到刚才的微信授权仍在有效期内，等待确认…" else "") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var webLogin by remember { mutableStateOf(false) }
    val qr = remember(ticket) { ticket?.qrContent?.takeIf { it.isNotBlank() }?.let { qrBitmap(it, 640) } }

    if (webLogin) {
        YktWebLoginPane(region, onBack = { webLogin = false }, onLogged = { webLogin = false; onLogged() })
        return
    }

    LaunchedEffect(ticket, region) {
        val t = ticket ?: return@LaunchedEffect
        if (pendingRegion != null && pendingRegion != region) {
            ticket = null
            pendingRegion = null
            return@LaunchedEffect
        }
        pendingRegion = null
        busy = true
        error = ""
        if (status.isBlank()) status = "等待微信确认登录…"
        val deadline = System.currentTimeMillis() + 280_000
        try {
            while (isActive && System.currentTimeMillis() < deadline) {
                val result = YktClient.pollLogin(region, t.token)
                if (result != null) {
                    store.clearPending()
                    store.save(region, result.first, result.second.name, result.second.userId)
                    status = "登录成功"
                    onLogged()
                    return@LaunchedEffect
                }
            }
            if (isActive) {
                store.clearPending()
                status = "二维码已过期，请重新获取"
                ticket = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.clearPending()
            error = e.message ?: "登录失败，请检查网络"
            ticket = null
        } finally {
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        YktTop("雨课堂", "小U 原生登录 · 微信授权 / 账号密码")
        Spacer(Modifier.height(16.dp))
        Text("选择学校使用的雨课堂分区（选错区登录后看不到课）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YktRegion.entries.forEach { r ->
                FilterChip(selected = region == r, onClick = { if (!busy) { onRegion(r); ticket = null; status = ""; error = "" } }, label = { Text(r.label) })
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (busy) return@Button
                busy = true
                error = ""
                status = "正在获取二维码…"
                ticket = null
                scope.launch {
                    try {
                        val got = YktClient.requestQr(region)
                        store.savePending(region, got.token)
                        ticket = got
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: "获取二维码失败，请检查网络"
                        status = ""
                        busy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        ) { Text(if (ticket == null) "获取微信授权二维码" else "刷新二维码") }
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (qr != null) {
                Image(qr.asImageBitmap(), contentDescription = "登录二维码", modifier = Modifier.size(240.dp))
            }
        }
        if (qr != null) {
            Text(
                "同一台手机也能授权：① 存二维码到相册 → ② 打开微信「扫一扫」→ 右上角「相册」选刚存的二维码 → 确认登录，小U 自动进入。",
                Modifier.padding(top = 10.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val bmp = qr ?: return@Button
                        val ok = saveQrToGallery(context, bmp)
                        status = if (ok) "已存到相册（Pictures/小U）。打开微信 → 扫一扫 → 相册 → 选刚存的二维码 → 确认登录"
                        else "保存失败，请检查相册权限"
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("① 保存二维码") }
                FilledTonalButton(onClick = { openWeChat(context) }, modifier = Modifier.weight(1f)) { Text("② 打开微信") }
            }
        }
        if (status.isNotBlank()) Text(status, Modifier.padding(top = 12.dp), fontSize = 14.sp)
        if (error.isNotBlank()) Text(error, Modifier.padding(top = 12.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { webLogin = true }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) { Text("用账号密码登录（内置网页）") }
        Text(
            "在雨课堂公众号「我的 → 设置 → 登录密码」设过密码的，可在小U 内置网页里切到「账号密码登录」；登录成功会自动取回会话。",
            Modifier.padding(top = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "登录后小U 只读取你的课程、课件、回放时间线、成绩和讨论区；不会代替你签到或答题。sessionid 只存在本机 App 私有目录。",
            Modifier.padding(top = 12.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val YKT_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** 内置网页登录：打开雨课堂官方网页版（账号密码登录），登录后从 WebView 的 Cookie 取回 sessionid。 */
@Composable
private fun YktWebLoginPane(region: YktRegion, onBack: () -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    var status by remember { mutableStateOf("在页面右上角切到「账号密码登录」，输入手机号/邮箱 + 密码；登录成功后自动取回会话") }
    var done by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize()) {
        YktTop("雨课堂 · 网页登录", region.label, onBack = onBack)
        Text(status, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.userAgentString = YKT_DESKTOP_UA
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        // 官方网页版是 PC 布局且写死了 device-width 视口，改成 1280 宽让 WebView 整体缩放到屏内
                        override fun onPageFinished(view: WebView, url: String?) {
                            view.evaluateJavascript(
                                "(function(){var m=document.querySelector('meta[name=viewport]');" +
                                    "if(m&&m.content.indexOf('1280')<0){m.content='width=1280';}})()",
                                null,
                            )
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val u = request.url.toString()
                            if (u.startsWith("weixin://")) {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                return true
                            }
                            return false
                        }
                    }
                    loadUrl(region.base + "/web")
                }
            },
        )
    }
    LaunchedEffect(region) {
        while (isActive && !done) {
            delay(700)
            val cm = CookieManager.getInstance()
            val cookies = buildList {
                add(cm.getCookie(region.base + "/web").orEmpty())
                add(cm.getCookie(region.base).orEmpty())
                add(cm.getCookie("https://www.yuketang.cn").orEmpty())
                add(cm.getCookie("https://changjiang.yuketang.cn").orEmpty())
            }.joinToString(";")
            val sid = cookies.split(";").map { it.trim() }
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null else part.substring(0, idx).trim().takeIf { it == "sessionid" }
                        ?.let { part.substring(idx + 1).trim() }
                }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            if (sid.isEmpty()) continue
            var user: YktUser? = null
            for (i in 0 until 2) {
                user = runCatching { YktClient.verify(region, sid) }.getOrNull()
                if (user != null) break
                delay(400)
            }
            done = true
            // 只要页面已经写入 sessionid 就先进课程页；verify 失败时由课程接口再判定，不再卡在登录页
            store.save(region, sid, user?.name.orEmpty(), user?.userId.orEmpty())
            status = "登录成功"
            onLogged()
        }
    }
}

/** 把二维码存进系统相册（Pictures/小U），供微信「扫一扫 → 相册」在同一台手机上识别。 */
private fun saveQrToGallery(context: Context, bitmap: Bitmap): Boolean = runCatching {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "xiaou_yuketang_qr_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/小U")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    val ok = resolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } ?: false
    values.clear()
    values.put(MediaStore.Images.Media.IS_PENDING, 0)
    resolver.update(uri, values, null, null)
    ok
}.getOrDefault(false)

private fun openWeChat(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
    if (intent == null) {
        Toast.makeText(context, "未安装微信", Toast.LENGTH_SHORT).show()
    } else {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(context, "打不开微信：${it.message}", Toast.LENGTH_SHORT).show() }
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
    var courses by remember { mutableStateOf<List<YktCourse>?>(null) }
    var error by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client, region) {
        courses = null
        error = ""
        runCatching { client.courses() }
            .onSuccess { courses = it }
            .onFailure {
                error = it.message ?: "加载失败"
                needLogin = (it as? YktException)?.needLogin == true
            }
    }
    YktTop(
        "雨课堂 · ${store.userName.ifBlank { "已登录" }}",
        region.label,
        action = {
            TextButton({ store.clear(); onLogout() }) { Text("退出登录") }
        },
    )
    when {
        needLogin -> Column(Modifier.padding(20.dp)) {
            Text("登录已失效，请重新登录。")
            Button({ store.clear(); onLoginExpired() }, Modifier.padding(top = 12.dp)) { Text("重新登录") }
        }
        courses == null && error.isBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error.isNotBlank() -> Column(Modifier.padding(20.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton({ reload++ }, Modifier.padding(top = 12.dp)) { Text("重试") }
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(courses.orEmpty(), key = { it.classroomId + it.courseId }) { c ->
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
                item { Text("没有查到课程。可确认一下选的分区是否正确，或该账号是否加入了班级。", Modifier.padding(20.dp)) }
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
        runCatching { client.activities(course.classroomId) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, list == null, { reload++ }) {
        val data = list.orEmpty()
        if (data.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("这门课在雨课堂还没有课堂记录。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(data, key = { it.id }) { a ->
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
        runCatching { client.courseProgress(course.classroomId, course.courseId) }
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
            items(leaves, key = { it.leafId }) { lf ->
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
                Text("作业在线作答与提交：接口尚未用真实账号验证，下一轮接入。", Modifier.padding(20.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        runCatching { client.announcements(course.classroomId) to client.topics(course.classroomId) }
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
                Text("发帖 / 回复 / 点赞：下一轮接入。", Modifier.padding(20.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        runCatching { client.courseProgress(course.classroomId, course.courseId) }
            .onSuccess { progress = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    LoadBlock(error, progress == null, { reload++ }) {
        val scored = progress?.leaves.orEmpty().filter { it.userScore != null || it.status.isNotBlank() || it.total != null }
        LazyColumn(Modifier.fillMaxSize()) {
            if (scored.isEmpty()) {
                item { Text("该课程暂无可显示的学情分数。", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(scored, key = { it.leafId }) { lf ->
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
        runCatching {
            val p = runCatching { client.lessonSummary(lesson.id) }.getOrElse { emptyList() }
            val r = runCatching { client.replay(lesson.id) }.getOrNull()
            val s = runCatching { client.scoreDetail(lesson.id) }.getOrNull()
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
            items(pres, key = { it.id }) { p ->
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
                    Text("回放视频播放地址（m3u8）未在只读接口里提供，暂只能看时间线；播放器接入放在下一轮。", Modifier.padding(20.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun PresentationPane(client: YktClient, lessonId: String, presentation: YktPresentation, onBackPane: () -> Unit) {
    var slides by remember { mutableStateOf<List<YktSlide>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client, presentation.id) {
        slides = null; error = null
        runCatching { client.slides(presentation.id, lessonId) }
            .onSuccess { slides = it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    YktTop(presentation.title.ifBlank { "课件" }, "${slides?.size ?: presentation.slidesCount} 页", onBack = onBackPane)
    LoadBlock(error, slides == null, { reload++ }) {
        val data = slides.orEmpty()
        if (data.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("这份课件没有可显示的页面。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(2), Modifier.fillMaxSize().padding(8.dp)) {
                items(data, key = { it.index }) { s ->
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
        value = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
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