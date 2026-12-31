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
    val pollState by YktLoginPoller.state.collectAsState()
    LaunchedEffect(logged) { if (logged) store.clearUnseenLogin() }
    // 从微信扫码回来：后台轮询可能已经写好 session（或 Activity 重建后状态没同步），
    // 回前台直接以落盘登录态为准切课程页，不再只等 pollState 这一条路。
    val screenLifecycle = LocalLifecycleOwner.current
    DisposableEffect(screenLifecycle, store) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !logged && store.loggedIn) logged = true
        }
        screenLifecycle.lifecycle.addObserver(observer)
        onDispose { screenLifecycle.lifecycle.removeObserver(observer) }
    }
    // 进程级轮询在后台（微信里扫码确认、App 退后台）完成时，回到前台这里必须自己切去课程页。
    LaunchedEffect(pollState.success, pollState.token) {
        if (store.loggedIn) logged = true
    }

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
                !logged -> LoginPane(store, region, onLogged = { logged = true })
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

@Composable
private fun LoginPane(store: YktSessionStore, region: YktRegion, onLogged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialPending = remember { store.pendingLogin() }
    var ticket by remember {
        mutableStateOf(initialPending?.let { p -> store.pendingQrImage()?.let { YktQrTicket(p.second, it) } })
    }
    var status by remember { mutableStateOf(if (ticket != null) "检测到刚才的微信授权仍在有效期内，等待确认…" else "") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var webLogin by remember { mutableStateOf(false) }
    var awaitingReturn by remember { mutableStateOf(false) }
    val qr = remember(ticket) {
        ticket?.image?.let { bytes -> runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() }
    }
    val pollState by YktLoginPoller.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    // 从微信扫完码切回小U：保留原长轮询，同时补一条探测请求立即确认结果（不取消可能已收到确认的原连接）。
    DisposableEffect(lifecycleOwner, ticket?.token) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (store.loggedIn) {
                    // 登录态已经落盘（后台轮询成功 / 进程恢复后读到 sessionid），直接切课程页。
                    status = "登录成功，正在进入课程…"
                    onLogged()
                    return@LifecycleEventObserver
                }
                val pending = store.pendingLogin()
                if (pending != null) {
                    val (pendingRegion, pendingToken) = pending
                    if (ticket?.token != pendingToken) store.pendingQrImage()?.let { ticket = YktQrTicket(pendingToken, it) }
                    val cameFromWeChat = awaitingReturn
                    status = if (cameFromWeChat) "已回到小U，正在确认微信授权…" else "正在确认登录结果…"
                    awaitingReturn = false
                    // 回前台不打断仍在等待的原长连接（和官方网页版一样一条连接等满 180 秒）；连接已断开才用同一 token 重连。
                    YktLoginPoller.recheck(context, pendingRegion, pendingToken, force = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (webLogin) {
        YktWebLoginPane(region, onBack = { webLogin = false }, onLogged = { webLogin = false; onLogged() })
        return
    }

    LaunchedEffect(ticket?.token, region) {
        val t = ticket ?: return@LaunchedEffect
        YktLoginPoller.start(context, region, t.token)
    }

    LaunchedEffect(ticket?.token, pollState) {
        val t = ticket ?: return@LaunchedEffect
        if (pollState.token == t.token && pollState.error == null && store.loggedIn) {
            status = "登录成功，正在进入课程…"
            onLogged()
            return@LaunchedEffect
        }
        if (pollState.token != t.token) return@LaunchedEffect
        when {
            pollState.success -> {
                status = "登录成功，正在进入课程…"
                Toast.makeText(context, "雨课堂登录成功", Toast.LENGTH_SHORT).show()
                onLogged()
            }
            pollState.expired -> {
                store.clearPending()
                status = "二维码已过期，请重新获取"
                ticket = null
            }
            pollState.error != null -> {
                store.clearPending()
                error = pollState.error.orEmpty()
                status = ""
                ticket = null
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        YktTop("长江雨课堂")
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (busy) return@Button
                busy = true
                error = ""
                awaitingReturn = false
                status = "正在获取二维码…"
                ticket = null
                YktLoginPoller.cancel()
                store.clearPending()
                scope.launch {
                    try {
                        val got = YktClient.requestQr(region)
                        store.savePending(region, got.token, got.image)
                        status = "等待微信确认登录…"
                        ticket = got
                        busy = false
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
            Button(
                onClick = {
                    val bmp = qr ?: return@Button
                    val ok = saveQrToGallery(context, bmp)
                    if (!ok) {
                        status = "保存失败，请检查相册权限"
                        return@Button
                    }
                    status = "已保存到相册，正在打开微信…"
                    val opened = openWeChat(context)
                    if (opened) awaitingReturn = true
                    status = if (opened) {
                        "已保存到相册并打开微信：点右上角 + → 扫一扫 → 相册选刚保存的二维码 → 确认后返回小U"
                    } else {
                        "已保存到相册，但打不开微信"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存二维码并打开微信") }
        }
        if (status.isNotBlank()) Text(status, Modifier.padding(top = 12.dp), fontSize = 15.sp)
        if (error.isNotBlank()) Text(error, Modifier.padding(top = 12.dp), fontSize = 15.sp, color = MaterialTheme.colorScheme.error)
        if (ticket != null) {
            Button(
                onClick = {
                    val t = ticket ?: return@Button
                    if (refreshing) return@Button
                    error = ""
                    status = "正在确认登录结果…"
                    awaitingReturn = false
                    refreshing = true
                    YktLoginPoller.recheck(context, region, t.token, force = true)
                    scope.launch {
                        delay(8_000)
                        refreshing = false
                        if (!store.loggedIn && ticket?.token == t.token) {
                            status = "暂未确认到登录结果：请确认微信端已显示授权成功，再点一次刷新"
                        }
                    }
                },
                enabled = !refreshing,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    if (refreshing) "正在确认登录结果…" else "我已扫码确认，刷新登录状态",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        OutlinedButton(onClick = { webLogin = true }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) { Text("用账号密码登录（内置网页）") }
    }
}

private const val YKT_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private inline fun <T> yktResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** 内置网页登录：打开雨课堂官方网页版（账号密码登录），登录后从 WebView 的 Cookie 取回 sessionid。 */
@Composable
private fun YktWebLoginPane(region: YktRegion, onBack: () -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    var status by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize()) {
        YktTop("长江雨课堂 · 网页登录", onBack = onBack)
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
                            val scheme = request.url.scheme.orEmpty().lowercase()
                            if (scheme == "https" || scheme == "http") return false
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            return true
                        }
                    }
                    loadUrl(region.base + "/web")
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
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
                user = yktResult { YktClient.verify(region, sid) }.getOrNull()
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
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/小U")
        }
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    val ok = runCatching {
        resolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } ?: false
    }.getOrDefault(false)
    if (!ok) {
        runCatching { resolver.delete(uri, null, null) }
        return false
    }
    values.clear()
    values.put(MediaStore.Images.Media.IS_PENDING, 0)
    runCatching { resolver.update(uri, values, null, null) }
    true
}.getOrDefault(false)

/** 只打开微信首页（微信主界面），由用户自己点右上角 + → 扫一扫 → 相册选刚保存的二维码。 */
private fun openWeChat(context: Context): Boolean {
    val layout = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
    if (layout == null) {
        Toast.makeText(context, "未安装微信", Toast.LENGTH_SHORT).show()
        return false
    }
    return runCatching {
        context.startActivity(layout.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Toast.makeText(context, "打不开微信：${it.message}", Toast.LENGTH_SHORT).show()
    }.isSuccess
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
        yktResult { client.courses() }
            .onSuccess { courses = it }
            .onFailure {
                error = it.message ?: "加载失败"
                needLogin = (it as? YktException)?.needLogin == true
            }
    }
    YktTop(
        "长江雨课堂 · ${store.userName.ifBlank { "已登录" }}",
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
    var slides by remember { mutableStateOf<List<YktSlide>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, client, presentation.id) {
        slides = null; error = null
        yktResult { client.slides(presentation.id, lessonId) }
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