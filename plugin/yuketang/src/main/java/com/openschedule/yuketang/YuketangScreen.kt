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
                !logged -> YktWebLoginPane(region, onBack = onBack, onLogged = { logged = true })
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

private const val YKT_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private inline fun <T> yktResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

private val YKT_IN_APP_HOSTS = setOf(
    "changjiang.yuketang.cn",
    "open.weixin.qq.com",
    "login.weixin.qq.com",
    "mp.weixin.qq.com",
    "turing.captcha.qcloud.com",
)

private fun isYktInAppHost(host: String?): Boolean {
    val h = host?.lowercase().orEmpty()
    return h == "yuketang.cn" || h.endsWith(".yuketang.cn") || h in YKT_IN_APP_HOSTS
}

private const val YKT_NARROW_CSS = """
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
private fun yktLoginFitJs(): String {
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

private object YktWebLogin {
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

private fun launchExternal(context: Context, uri: Uri): Boolean = runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

/** 主登录入口：App 内 WebView 打开长江雨课堂官方登录页，账号密码/短信验证码/微信授权都走官方页，登录后读取本容器 sessionid 并校验。 */
@Composable
private fun YktWebLoginPane(region: YktRegion, onBack: () -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    val loading = remember { mutableStateOf(true) }
    val pageError = remember { mutableStateOf("") }
    val webView = remember { mutableStateOf<WebView?>(null) }
    val fitJs = remember { yktLoginFitJs() }
    val web = webView.value
    BackHandler { onBack() }

    LaunchedEffect(web, region) {
        if (web == null) return@LaunchedEffect
        var invalidSid = ""
        while (isActive) {
            delay(600)
            val sid = YktWebLogin.sessionId(region)
            if (sid.isBlank() || sid == invalidSid) continue
            val attempt = try {
                Result.success(YktClient.verify(region, sid))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val user = attempt.getOrNull()
            if (user != null) {
                CookieManager.getInstance().flush()
                store.save(region, sid, user.name, user.userId)
                onLogged()
                return@LaunchedEffect
            }
            val err = attempt.exceptionOrNull()
            if (err is YktException && err.needLogin) invalidSid = sid else delay(1500)
        }
    }

    Column(Modifier.fillMaxSize()) {
        YktTop(
            "长江雨课堂",
            onBack = onBack,
            action = { TextButton({ pageError.value = ""; webView.value?.reload() }) { Text("刷新") } },
        )
        if (loading.value) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        if (pageError.value.isNotBlank()) {
            Text(
                pageError.value,
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.error,
            )
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.userAgentString = YKT_MOBILE_UA
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            loading.value = true
                            pageError.value = ""
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            loading.value = false
                            view.evaluateJavascript(fitJs, null)
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) {
                                loading.value = false
                                pageError.value = "页面加载失败，点右上角刷新"
                            }
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            val scheme = uri.scheme.orEmpty().lowercase()
                            if (scheme == "weixin") {
                                val current = view.url?.let { Uri.parse(it).host }
                                val ok = isYktInAppHost(current) && launchExternal(ctx, uri)
                                if (!ok) pageError.value = "未安装微信"
                                return true
                            }
                            if (!request.isForMainFrame) return false
                            if (scheme == "http" || scheme == "https") {
                                if (isYktInAppHost(uri.host)) return false
                                if (!launchExternal(ctx, uri)) pageError.value = "打开链接失败"
                                return true
                            }
                            if (scheme == "about" || scheme == "javascript" || scheme == "data") return false
                            launchExternal(ctx, uri)
                            return true
                        }
                    }
                    loadUrl(region.base + "/web")
                }.also { webView.value = it }
            },
            onRelease = { view ->
                webView.value = null
                view.stopLoading()
                view.destroy()
            },
        )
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
            TextButton({ YktWebLogin.clearCookies(region); store.clear(); onLogout() }) { Text("退出登录") }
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