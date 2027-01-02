package com.openschedule.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import com.openschedule.app.support.chooserMimeTypes
import com.openschedule.core.ui.WebLoadingScreen
import com.openschedule.core.ui.defaultWebLoadingStages
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// WebTab.kt and UserBrowser.kt, adapted from Mika (Apache-2.0, wangzan101).
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CampusBrowser(
    start: String,
    close: () -> Unit,
    autofillUsername: String? = null,
    autofillPassword: String? = null,
    casTgc: String? = null,
    onCasTgc: (String) -> Unit = {},
    onNeedTgc: suspend () -> String = { "" },
) {
    val autofillUser = rememberUpdatedState(autofillUsername)
    val autofillPass = rememberUpdatedState(autofillPassword)
    var cookieSeed by remember { mutableStateOf(casTgc.orEmpty()) }
    // 已注入 WebView 的 TGC：同值不再重复“先删后写 + flush”，也不因 onPageFinished 回写 cookieSeed 触发 reload 回环。
    var lastInjected by remember { mutableStateOf<String?>(null) }
    // TGC 不再当成进入前的前置门：WebView 立刻创建并加载页面，TGC 缺失时后台并行用已存账密换票。
    // 换到票后由下面的 cookieSeed 效果补注入；只有页面仍停在 CAS 登录页才 reload 一次，避免多等数秒才见到页面。
    LaunchedEffect(Unit) {
        if (cookieSeed.isBlank()) {
            val tgc = try {
                withTimeoutOrNull(6_000L) { onNeedTgc() }.orEmpty()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
            if (tgc.isNotBlank()) {
                cookieSeed = tgc
                onCasTgc(tgc)
            }
        }
        if (cookieSeed.isNotBlank() && lastInjected != cookieSeed) {
            injectCasCookie(CookieManager.getInstance(), cookieSeed)
            lastInjected = cookieSeed
        }
    }
    val initialUri = remember(start) { Uri.parse(start) }
    val startScheme = initialUri.scheme.orEmpty().lowercase()
    val safeStart = (startScheme == "http" || startScheme == "https") && !initialUri.host.isNullOrBlank()
    var web by remember { mutableStateOf<WebView?>(null) }
    // 账号状态异步就绪时也立刻补填一次：不等 onPageFinished，避免首帧加载时账号还没读出来错过自动填单。
    LaunchedEffect(autofillUsername, autofillPassword) {
        val v = web ?: return@LaunchedEffect
        val isCasLogin = isCasLoginUrl(v.url.orEmpty())
        val user = autofillUsername.orEmpty()
        val pass = autofillPassword.orEmpty()
        if (isCasLogin && user.isNotBlank() && pass.isNotBlank()) {
            v.evaluateJavascript(campusAutofillScript(user, pass), null)
        }
    }
    LaunchedEffect(cookieSeed) {
        val v = web ?: return@LaunchedEffect
        if (cookieSeed.isBlank() || cookieSeed == lastInjected) return@LaunchedEffect
        val cookieManager = CookieManager.getInstance()
        val reload = shouldReloadForTgc(v.url.orEmpty(), cookieSeed, lastInjected)
        injectCasCookie(cookieManager, cookieSeed)
        lastInjected = cookieSeed
        if (reload) v.reload()
    }
    var host by remember { mutableStateOf(initialUri.host.orEmpty()) }
    var error by remember { mutableStateOf(if (safeStart) "" else "仅支持打开网页链接，请从学校门户重新进入。") }
    var errorTitle by remember { mutableStateOf("网页打不开") }
    var showEnrollGuide by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(safeStart) }
    var slow by remember { mutableStateOf(false) }
    var callback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val context = LocalContext.current
    LaunchedEffect(loading, host) {
        if (loading) {
            slow = false
            delay(8_000L)
            if (loading) slow = true
        }
    }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        callback?.onReceiveValue(uri?.let { arrayOf(it) }); callback = null
    }
    var generation by remember { mutableIntStateOf(0) }
    var rebuilds by remember { mutableIntStateOf(0) }
    var reloadUrl by remember { mutableStateOf<String?>(null) }
    // 导航序号：每次主框架 onPageStarted 自增，日志和重复 onPageFinished 去重都带同一个 nav=#id。
    val navCounter = remember { AtomicInteger(0) }
    val lastFinishedNav = remember { AtomicInteger(-1) }
    // 门户带 ticket 首次启动的 SPA 已消费完票据并写入登录态，它随后对根路径的整页跳转会再完整启动一次 SPA；
    // 拦掉这一次主框架跳转并清掉地址栏 ticket，省掉第二次约 1 秒的启动。
    val portalTicketKept = remember { AtomicBoolean(false) }
    var loadedWeb by remember { mutableStateOf<WebView?>(null) }
    var desktopMode by rememberSaveable { mutableStateOf(false) }
    val desktopNow = rememberUpdatedState(desktopMode)
    val mobileUa = remember { WebSettings.getDefaultUserAgent(context) }
    val webBackground = MaterialTheme.colorScheme.background.toArgb()
    // 整屏加载页放在 WebView 下层；加载中把真实 WebView 设为 INVISIBLE（既露出加载页，也让加载页上的按钮可点），
    // 探测到首屏可见内容后 160ms 淡入，避免旧页面/白屏在加载过程中闪出来。
    val webAlpha by animateFloatAsState(
        targetValue = if (loading) 0f else 1f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "campus_web_alpha",
    )
    val showLoading = loading || webAlpha < 0.999f
    val loadingTitle = remember(host) {
        when {
            host.contains("portal-paas.hzau.edu.cn", ignoreCase = true) -> "正在进入信息门户"
            host.contains("cas-paas.hzau.edu.cn", ignoreCase = true) -> "正在验证校园身份"
            else -> "正在打开校内系统"
        }
    }
    val loadingStages = remember(host) {
        if (host.contains("portal-paas.hzau.edu.cn", ignoreCase = true)) {
            listOf("正在建立安全连接…", "正在验证校园身份…", "正在加载门户内容…")
        } else {
            defaultWebLoadingStages()
        }
    }
    val reload: () -> Unit = {
        val v = web
        errorTitle = "网页打不开"
        error = if (safeStart) "" else "仅支持打开网页链接，请从学校门户重新进入。"
        slow = false
        loading = v != null && safeStart
        if (safeStart) v?.reload()
        Unit
    }
    val toggleDesktop = {
        desktopMode = !desktopMode
        web?.let { v ->
            v.settings.userAgentString = if (desktopMode) DESKTOP_UA else mobileUa
            if (safeStart) v.reload()
        }
        Unit
    }
    val openInSystem = {
        val current = web?.url
        val fallback = if (current != null && Uri.parse(current).scheme?.lowercase() in listOf("http", "https")) current else start
        val scheme = Uri.parse(fallback).scheme.orEmpty().lowercase()
        if (scheme != "https" && scheme != "http") {
            error = "当前页面不是可打开的网页链接，请复制链接后手动访问。"
        } else try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallback)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            error = "没有可用的系统浏览器，请安装夸克或其他浏览器后重试。"
        } catch (_: Exception) {
            error = "无法在系统浏览器打开，请复制链接手动访问。"
        }
    }
    val back = { val v = web; if (v != null && v.canGoBack()) v.goBack() else close() }
    BackHandler(onBack = back)
    // 每个 WebView 实例只在认证就绪后主动 loadUrl 一次；渲染进程崩溃换新实例时才会再加载一次（目标是崩溃前地址），
    // 避免 factory 里加载一次、重组/回调又重复加载造成多跳闪烁。
    LaunchedEffect(web) {
        val v = web ?: return@LaunchedEffect
        if (!safeStart || loadedWeb === v) return@LaunchedEffect
        loadedWeb = v
        val target = reloadUrl ?: start
        val id = navCounter.incrementAndGet()
        lastFinishedNav.set(-1)
        Log.w("CampusBrowser", "loadUrl nav=#$id url=$target")
        v.loadUrl(target)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.zIndex(2f).fillMaxWidth().background(MaterialTheme.colorScheme.background), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Rounded.ChevronLeft, "上一页") }
            Text(host, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 选课系统（教育教学在线）固定工具栏入口：随时可打开选课指南，不依赖进系统前的那次弹窗。
            if (isEnrollSystemHost(host)) {
                TextButton(onClick = { showEnrollGuide = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("选课指南", fontSize = 12.sp)
                }
            }
            // 不少校内系统（评教、教务等）只适配电脑宽屏，手机上排版挤成一团；一键切电脑版按 1280 宽整页缩放。
            TextButton(onClick = toggleDesktop, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(if (desktopMode) "手机版" else "电脑版", fontSize = 12.sp)
            }
            IconButton(reload) { Icon(Icons.Rounded.Refresh, "刷新") }
            IconButton(close) { Icon(Icons.Rounded.Close, "关闭浏览器") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
            key(generation) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                update = { v ->
                    v.visibility = if (loading) View.INVISIBLE else View.VISIBLE
                    v.alpha = webAlpha
                },
                factory = { context ->
                WebView(context).apply {
                    web = this
                    alpha = 0f
                    // 用不透明主题色打底：透明 WebView 在部分机型/老站点上会整页透明像白屏，这里必须在首帧就有可见底。
                    setBackgroundColor(webBackground)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        safeBrowsingEnabled = true
                        setGeolocationEnabled(false)
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        // 让没有 viewport 的老校内系统按整页概览显示（可双指放大），带 viewport 的站点仍按移动端自适应排版。
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        userAgentString = if (desktopNow.value) DESKTOP_UA else mobileUa
                    }
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                    // 正常情况下已在进页面前注入并 flush；这里兜底只在未注入时补一次。
                    if (cookieSeed.isNotBlank() && lastInjected != cookieSeed) {
                        injectCasCookie(cookieManager, cookieSeed)
                        lastInjected = cookieSeed
                    }
                    webViewClient = object : WebViewClient() {
                        // 页面提交可见时就开始探测真实绘制内容，不必等所有资源 onPageFinished；探测到内容立即淡入页面。
                        // 探测不到（SPA 还没挂载、门户 100vh=0 白屏）就每 60ms 重试，onPageFinished 后最多再等 480ms 兜底放行。
                        private var revealToken = 0
                        private var revealDone = false

                        private fun cancelReveal() {
                            revealToken++
                            revealDone = true
                        }

                        private fun revealPage(view: WebView) {
                            if (revealDone) return
                            revealDone = true
                            loading = false
                            slow = false
                            Log.w("CampusBrowser", "reveal nav=#${navCounter.get()} url=${view.url.orEmpty().substringBefore('?')}")
                        }

                        private fun tryReveal(view: WebView, final: Boolean, attempt: Int = 0) {
                            if (revealDone) return
                            val token = revealToken
                            view.evaluateJavascript(PAGE_REVEAL_PROBE_JS) { raw ->
                                if (token != revealToken || revealDone) return@evaluateJavascript
                                if (raw.trim('"') == "1") {
                                    revealPage(view)
                                    return@evaluateJavascript
                                }
                                if (attempt < REVEAL_MAX_ATTEMPTS) {
                                    view.postDelayed({
                                        if (token == revealToken && !revealDone) tryReveal(view, final, attempt + 1)
                                    }, REVEAL_POLL_MS)
                                } else if (final) {
                                    revealPage(view)
                                }
                            }
                        }

                        override fun onPageCommitVisible(view: WebView, url: String) {
                            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
                            // 首帧前补一次视口修正，避免 100vh=0 的门户在挂载内容后仍是白屏；onPageFinished 再补一次兜底。
                            if (desktopNow.value) view.evaluateJavascript(desktopViewportScript(), null)
                            view.evaluateJavascript(viewportHeightFixScript(), null)
                            tryReveal(view, final = false)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val scheme = request.url.scheme.orEmpty().lowercase()
                            // 学校不少老系统/子系统仍会跳 http 或加载混合资源，只拦非网页 scheme。
                            if (scheme == "https" || scheme == "http" || scheme == "about") {
                                val target = request.url.toString()
                                val current = view.url.orEmpty()
                                if (request.isForMainFrame
                                    && !portalTicketKept.get()
                                    && current.contains("ticket=")
                                    && request.url.host == "portal-paas.hzau.edu.cn"
                                    && !target.contains("ticket=")
                                ) {
                                    portalTicketKept.set(true)
                                    Log.w("CampusBrowser", "skipTicketReload target=$target")
                                    view.post {
                                        view.evaluateJavascript(
                                            "try{history.replaceState(null,'','/main.html'+location.hash)}catch(e){}",
                                            null,
                                        )
                                    }
                                    return true
                                }
                                return false
                            }
                            if (request.isForMainFrame) {
                                val handled = runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }.isSuccess
                                if (!handled) error = "该链接无法在网页或系统应用中打开。"
                            }
                            return true
                        }
                        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                            if (isCasLoginUrl(url)) portalTicketKept.set(false)
                            revealToken++
                            revealDone = false
                            val nav = navCounter.incrementAndGet()
                            lastFinishedNav.set(-1)
                            Log.w("CampusBrowser", "onPageStarted nav=#$nav url=$url")
                            host = Uri.parse(url).host.orEmpty(); loading = true; slow = false; error = ""
                        }
                        override fun onPageFinished(view: WebView, url: String) {
                            val finishedNav = navCounter.get()
                            if (lastFinishedNav.get() == finishedNav) {
                                Log.w("CampusBrowser", "onPageFinished nav=#$finishedNav 重复回调忽略 url=$url")
                                return
                            }
                            lastFinishedNav.set(finishedNav)
                            tryReveal(view, final = true)
                            Log.w("CampusBrowser", "onPageFinished nav=#$finishedNav url=$url")
                            // 先 flush 再把 CAS 下发的 TGC 回写本地；子系统 Session 由各自域名 Cookie 管，不写进 CAS TGC。
                            cookieManager.flush()
                            val liveTgc = readCasTgc(cookieManager)
                            if (liveTgc.isNotBlank() && liveTgc != cookieSeed) {
                                cookieSeed = liveTgc
                                onCasTgc(liveTgc)
                            }
                            // 电脑版：按 1280 宽排版再整页缩到屏幕内，PC-only 的评教/教务系统也能正常点。
                            if (desktopNow.value) view.evaluateJavascript(desktopViewportScript(), null)
                            // 该机型 WebView 在宽视口下会把 100vh 算成 0，门户整页被 overflow:hidden 裁成白屏；检测到后用实际视口像素兜底。
                            view.evaluateJavascript(viewportHeightFixScript(), null)
                            if (!isCasLoginUrl(url)) return
                            // 已保存 CAS 会话时优先靠 TGC 免密直达；TGC 过期才自动填学号+密码并点登录。
                            val user = autofillUser.value.orEmpty()
                            val pass = autofillPass.value.orEmpty()
                            if (user.isNotBlank() && pass.isNotBlank()) {
                                view.evaluateJavascript(campusAutofillScript(user, pass), null)
                            } else if (cookieSeed.isNotBlank()) {
                                // 带了 TGC 仍停在 CAS 登录页：说明 TGC 未被接受或已过期，明确归为认证失败而不是白屏干等。
                                Log.w("CampusBrowser", "nav=#$finishedNav 携带 TGC 仍停在 CAS 登录页，判定 TGC 失效")
                                errorTitle = "统一认证已失效"
                                error = "统一认证会话（TGC）已过期或未被接受，且本机没有保存学号密码可自动登录。请在此页手动登录统一身份认证，或返回校园首页重新登录后再进入。"
                            }
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            // 低内存时系统会回收 WebView 渲染进程，旧 WebView 之后永久白屏；记下地址换一个新 WebView 重新加载。
                            val cur = view.url.orEmpty()
                            reloadUrl = if (cur.startsWith("http://", true) || cur.startsWith("https://", true)) cur else (reloadUrl ?: start)
                            loading = true
                            if (rebuilds >= 3) {
                                // 渲染进程反复崩溃时不再无限重建，否则就是“重建 → 再崩 → 再重建”的闪屏循环。
                                Log.w("CampusBrowser", "渲染进程反复崩溃（已重建 $rebuilds 次），停止重建 url=$cur")
                                loading = false
                                errorTitle = "网页渲染反复崩溃"
                                error = "网页渲染进程反复崩溃，请用系统浏览器打开。"
                                return true
                            }
                            rebuilds++
                            Log.w("CampusBrowser", "渲染进程退出，重建 WebView 第 $rebuilds 次 url=$cur")
                            generation++
                            return true
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                            if (request.isForMainFrame) {
                                val code = failure.errorCode
                                val failureInfo = classifyWebViewError(code, request.url.toString(), host)
                                Log.w("CampusBrowser", "主框架加载失败 kind=${failureInfo.kind} code=$code desc=${failure.description} url=${request.url}")
                                cancelReveal()
                                loading = false
                                slow = false
                                errorTitle = failureInfo.title
                                error = failureInfo.message
                            }
                        }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame) {
                                val failureInfo = classifyHttpError(response.statusCode, request.url.toString(), host)
                                Log.w("CampusBrowser", "主框架 HTTP 错误 kind=${failureInfo.kind} code=${response.statusCode} url=${request.url}")
                                cancelReveal()
                                loading = false
                                slow = false
                                errorTitle = failureInfo.title
                                error = failureInfo.message
                            }
                        }
                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, sslError: android.net.http.SslError) {
                            // 默认实现只会静默取消，页面停在加载遮罩/白屏；这里明确报错并让用户换系统浏览器。
                            Log.w("CampusBrowser", "SSL 证书错误 primaryError=${sslError.primaryError} url=${sslError.url}")
                            handler.cancel()
                            cancelReveal()
                            loading = false
                            slow = false
                            errorTitle = "安全连接失败"
                            error = "网站证书校验失败，无法安全打开。可点下方按钮用系统浏览器再试。"
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(
                            view: WebView,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message,
                        ): Boolean {
                            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                            // 校园门户/教务很多菜单是 target=_blank / window.open，没有 onCreateWindow 会全部点不动。
                            val popup = WebView(view.context)
                            var handedOff = false
                            // 弹窗里 target=_blank 的新页面回灌到当前 WebView 加载；loadUrl 由主框架导航统一递增 nav 序号。
                            fun handoff(url: String) {
                                // 弹窗初始化常先报 about:blank 或自定义 scheme，不能因此把 handedOff 置位而丢掉之后的真实地址。
                                if (handedOff || !isCampusHandoffUrl(url)) return
                                handedOff = true
                                view.post {
                                    Log.w("CampusBrowser", "popup handoff url=$url")
                                    view.loadUrl(url)
                                    runCatching { popup.destroy() }
                                }
                            }
                            popup.webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                                    handoff(request.url.toString())
                                    return true
                                }

                                override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                    if (isCampusHandoffUrl(url)) handoff(url)
                                }
                            }
                            transport.webView = popup
                            resultMsg.sendToTarget()
                            view.postDelayed({ if (!handedOff) runCatching { popup.destroy() } }, 8_000L)
                            return true
                        }

                        override fun onShowFileChooser(v: WebView, result: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            callback?.onReceiveValue(null); callback = result
                            val types = chooserMimeTypes(params.acceptTypes.orEmpty().toList()) { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
                            runCatching { chooser.launch(types.ifEmpty { listOf("*/*") }.toTypedArray()) }
                                .onFailure { result.onReceiveValue(null); callback = null; error = "无法打开文件选择器，请检查系统设置。" }
                            return true
                        }
                    }
                    setDownloadListener { url, _, _, _, _ ->
                        val scheme = Uri.parse(url).scheme.orEmpty().lowercase()
                        if (scheme == "https" || scheme == "http") {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure { error = "请在系统浏览器打开网页下载。" }
                        } else {
                            error = "该下载链接不受支持，请复制链接后手动访问。"
                        }
                    }
                    // 首次 loadUrl 统一由认证就绪后的 LaunchedEffect 执行，这里不再直接加载。
                }
            }, onRelease = { v ->
                v.stopLoading(); callback?.onReceiveValue(null); callback = null
                if (web === v) web = null
                v.destroy()
            })
            }
            if (showLoading) {
                WebLoadingScreen(
                    host = host,
                    title = loadingTitle,
                    stages = loadingStages,
                    slow = slow,
                    onContinueWaiting = { slow = false },
                    onOpenInSystem = openInSystem,
                )
            }
        }
    }
    // 错误/超时用系统 Dialog 提示：Dialog 是独立窗口，能稳定压在 AndroidView(WebView) 之上，
    // 不再用 Compose 遮罩盖 WebView（真实 View 永远画在 Compose 内容上方，会反过来把遮罩挡住）。
    if (error.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { error = "" },
            title = { Text(errorTitle) },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = reload) { Text("重新加载") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = openInSystem) { Text("用系统浏览器") }
                    TextButton(onClick = { error = "" }) { Text("关闭") }
                }
            },
        )
    }
    // 选课系统固定工具栏「选课指南」：独立窗口 Dialog，能压在 WebView 上。
    if (showEnrollGuide) {
        EnrollGuideDialog(onDismiss = { showEnrollGuide = false })
    }
}

private const val CAS_COOKIE_URL = "https://cas-paas.hzau.edu.cn/cas/"
private const val CAS_COOKIE_FALLBACK_URL = "https://cas-paas.hzau.edu.cn/"
private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
private const val REVEAL_MAX_ATTEMPTS = 8
private const val REVEAL_POLL_MS = 60L

/** 判断当前页面是否已经有可见内容（文字或可见媒体/控件），避免 SPA 首帧空白/全屏加载页提前消失闪白。 */
private val PAGE_REVEAL_PROBE_JS = """
(function() {
  try {
    var b = document.body;
    if (!b) return 0;
    var cx = window.innerWidth / 2, cy = window.innerHeight / 2;
    if (cx <= 0 || cy <= 0 || !document.elementFromPoint(cx, cy)) return 0;
    var txt = (b.innerText || '').replace(/\s+/g, '');
    if (txt.length >= 2) return 1;
    var nodes = b.querySelectorAll('canvas,img,video,button,input,select,textarea,iframe,svg');
    for (var i = 0; i < nodes.length; i++) {
      var r = nodes[i].getBoundingClientRect();
      if (r.width > 2 && r.height > 2) return 1;
    }
    return 0;
  } catch (e) { return 0; }
})()
""".trimIndent()

/**
 * 先走学校统一认证（CAS）再回跳目标系统。
 * 门户是静态 SPA，直接打开 main.html 没有 CAS ticket，服务端下发的配置是未授权的空模板，页面会一直白屏；
 * 必须先带着 service 经 CAS 换票，回跳后服务端才下发完整门户配置。带 ticket 的回跳地址原样放行。
 */
internal fun campusEntryUrl(url: String): String {
    val lower = url.lowercase()
    val isPortal = lower == "https://portal-paas.hzau.edu.cn" || lower.startsWith("https://portal-paas.hzau.edu.cn/")
    if (!isPortal || lower.contains("ticket=")) return url
    val service = java.net.URLEncoder.encode("https://portal-paas.hzau.edu.cn/", "UTF-8")
    return "https://cas-paas.hzau.edu.cn/cas/login?service=$service"
}

/** 弹窗窗口只接管真实网页地址：about:blank、weixin:// 等由原页面继续处理，不能占掉 handedOff。 */
internal fun isCampusHandoffUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

/** 把 WebView 主框架错误码翻成可判断原因的中文提示：区分“网络不可达”和“CAS 登录跳转循环”。 */
internal fun describeWebError(code: Int): String = when (code) {
    WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT ->
        "网络不可达，校内系统需校园网或 aTrust"
    WebViewClient.ERROR_REDIRECT_LOOP -> "登录跳转循环，统一认证异常"
    else -> "校内系统（教务、校园卡等）在校外需先连接 aTrust"
}

/** 主框架失败的归因类别：网络不通 / 统一认证（CAS）问题 / 业务系统自身问题 / 证书安全。 */
internal enum class CampusPageErrorKind { NETWORK, AUTH, BUSINESS, SECURITY }

internal data class CampusPageFailure(
    val kind: CampusPageErrorKind,
    val title: String,
    val message: String,
)

/** 是否是学校统一认证（CAS）登录页地址。子系统会话是各子系统自己的 Cookie，只有 CAS 登录页才走 TGC / 账密。 */
internal fun hostOfUrl(url: String): String {
    val s = url.trim()
    val schemeIdx = s.indexOf("://")
    val rest = if (schemeIdx >= 0) s.substring(schemeIdx + 3) else s
    return rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase()
}

internal fun pathOfUrl(url: String): String {
    val s = url.trim()
    val schemeIdx = s.indexOf("://")
    val rest = if (schemeIdx >= 0) s.substring(schemeIdx + 3) else s
    val slash = rest.indexOf('/')
    return if (slash < 0) "" else rest.substring(slash).substringBefore('?').substringBefore('#')
}

internal fun isCasLoginUrl(url: String): Boolean {
    return hostOfUrl(url).endsWith("hzau.edu.cn", ignoreCase = true) &&
        pathOfUrl(url).contains("/cas/login")
}

/** 选课系统（教育教学在线）域名：进入后固定工具栏常驻「选课指南」入口。 */
internal fun isEnrollSystemHost(host: String): Boolean =
    host.equals("jyjx.hzau.edu.cn", ignoreCase = true)

/** WebView 主框架错误归因（纯函数，可单测）。 */
internal fun classifyWebViewError(code: Int, url: String, host: String): CampusPageFailure {
    val h = hostOfUrl(url).ifBlank { host.lowercase() }.ifBlank { "校内系统" }
    return when (code) {
        WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT ->
            CampusPageFailure(
                CampusPageErrorKind.NETWORK,
                "网络不可达",
                "无法连接 $h（${describeWebError(code)}，错误码 $code）。请检查网络，或连接校园网 / aTrust 后重试；也可点下方按钮换系统浏览器。",
            )
        WebViewClient.ERROR_REDIRECT_LOOP ->
            CampusPageFailure(
                CampusPageErrorKind.AUTH,
                "统一认证异常",
                "$h 登录跳转循环（错误码 $code）：CAS 会话可能异常，请返回校园首页重新登录统一身份认证后再进入。",
            )
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
            CampusPageFailure(
                CampusPageErrorKind.SECURITY,
                "安全连接失败",
                "$h 的 HTTPS 握手失败（错误码 $code），已停止加载。可点下方按钮换系统浏览器再试。",
            )
        else ->
            CampusPageFailure(
                CampusPageErrorKind.NETWORK,
                "网页无法加载",
                "无法加载 $h（错误码 $code）：${describeWebError(code)}。可点下方按钮换系统浏览器再试。",
            )
    }
}

/** HTTP 主框架状态码归因（纯函数，可单测）：401/403 归认证，404/5xx 归业务系统。 */
internal fun classifyHttpError(statusCode: Int, url: String, host: String): CampusPageFailure {
    val h = hostOfUrl(url).ifBlank { host.lowercase() }.ifBlank { "校内系统" }
    return when {
        statusCode == 401 || (statusCode == 403 && isCasLoginUrl(url)) ->
            CampusPageFailure(
                CampusPageErrorKind.AUTH,
                "统一认证未通过",
                "$h 返回 $statusCode：CAS 登录态无效或已过期。请返回校园首页重新登录统一身份认证后再进入。",
            )
        statusCode == 403 ->
            CampusPageFailure(
                CampusPageErrorKind.AUTH,
                "没有访问权限",
                "$h 拒绝访问（403）：当前账号可能无权访问该页面，或统一认证的 Service Ticket 未生效，请从校园首页入口重新进入。",
            )
        statusCode == 404 ->
            CampusPageFailure(
                CampusPageErrorKind.BUSINESS,
                "页面不存在",
                "$h 返回 404：页面地址可能已调整，请返回上一级或从校园首页重新进入。",
            )
        statusCode in 500..599 ->
            CampusPageFailure(
                CampusPageErrorKind.BUSINESS,
                "业务系统异常",
                "$h 服务器返回 $statusCode：学校业务系统暂时异常，与你的网络无关，请稍后再试。",
            )
        else ->
            CampusPageFailure(
                CampusPageErrorKind.BUSINESS,
                "业务系统拒绝请求",
                "$h 返回 HTTP $statusCode，请稍后重试或换系统浏览器。",
            )
    }
}

/**
 * TGC 就绪后是否需要注入并刷新：空 TGC 不注入；与上次已注入的值相同不重注入（截断 onPageFinished 回写造成的 reload 回环）；
 * 只有当前页还停在 /cas/login 时才 reload 一次。
 */
internal fun shouldReloadForTgc(currentUrl: String, newTgc: String, lastInjected: String?): Boolean =
    newTgc.isNotBlank() && newTgc != lastInjected && currentUrl.contains("/cas/login")

/** 电脑版页面按 1280 宽排版，WebView 的 loadWithOverviewMode 会把它整页缩放进屏幕，长文/表格也能完整显示。 */
private fun desktopViewportScript(): String = """
(function() {
  var head = document.head || document.getElementsByTagName('head')[0];
  if (!head) return;
  var m = document.querySelector('meta[name="viewport"]');
  if (!m) { m = document.createElement('meta'); m.name = 'viewport'; head.appendChild(m); }
  m.content = 'width=1280';
})();
""".trimIndent()

/** 部分 WebView 在宽视口无 viewport 页面里把 100vh 算成 0（门户 .app-main 高度 0 被裁成白屏）；探测到后用实际 innerHeight 写死根容器高度。 */
private fun viewportHeightFixScript(): String = """
(function() {
  try {
    var probe = document.createElement('div');
    probe.style.cssText = 'position:fixed;left:0;top:0;width:1px;height:100vh;visibility:hidden;pointer-events:none';
    (document.body || document.documentElement).appendChild(probe);
    var h = probe.getBoundingClientRect().height;
    probe.remove();
    if (h > 0 || window.innerHeight <= 0) return;
    var apply = function() {
      var px = window.innerHeight;
      if (!px || px <= 0) return;
      var old = document.getElementById('xiaou-vh-fix');
      if (old) old.remove();
      var style = document.createElement('style');
      style.id = 'xiaou-vh-fix';
      style.textContent = 'html,body{height:' + px + 'px!important}.app-main{height:' + px + 'px!important}';
      (document.head || document.documentElement).appendChild(style);
    };
    if (window.requestAnimationFrame) {
      requestAnimationFrame(function() { requestAnimationFrame(apply); });
    } else {
      apply();
    }
  } catch (e) {}
})();
""".trimIndent()

/** 把原生登录保存的 CAS TGC 注入 WebView，让教务/门户等统一认证子系统直接免密跳转。 */
private fun injectCasCookie(cookieManager: CookieManager, tgc: String) {
    // 清掉旧路径下的同名 Cookie，避免和本次注入的 TGC 重复。
    cookieManager.setCookie(CAS_COOKIE_FALLBACK_URL, "TGC=; Path=/; Max-Age=0")
    cookieManager.setCookie(CAS_COOKIE_URL, "TGC=; Path=/cas/; Max-Age=0")
    if (tgc.isNotBlank()) {
        cookieManager.setCookie(CAS_COOKIE_URL, "TGC=$tgc; Path=/cas")
    }
    cookieManager.flush()
}

private fun readCasTgc(cookieManager: CookieManager): String {
    val all = cookieManager.getCookie(CAS_COOKIE_URL).orEmpty()
    return Regex("(?:^|;\\s*)TGC=([^;]+)").find(all)?.groupValues?.getOrNull(1).orEmpty()
}

/**
 * 华农统一认证页面由 Vue 远端微前端渲染，输入框异步出现且 v-model 绑在组件内部。
 * 这里用原生 value setter + input/change 事件把学号、密码写进当前可见输入框，并短时重试等待渲染完成。
 */
private fun campusAutofillScript(username: String, password: String): String {
    val userLit = org.json.JSONObject.quote(username)
    val passLit = org.json.JSONObject.quote(password)
    return """
(function() {
  var USER = $userLit;
  var PASS = $passLit;
  var attempts = 0;
  function visible(el) {
    if (!el) return false;
    var rect = el.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) return false;
    var style = window.getComputedStyle(el);
    return style.display !== 'none' && style.visibility !== 'hidden' && style.opacity !== '0';
  }
  function setValue(el, value) {
    var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(el, value); } else { el.value = value; }
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function findFields() {
    var inputs = document.querySelectorAll('input');
    var user = null, pass = null, fallback = null;
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i];
      if (!visible(el) || el.disabled || el.readOnly) continue;
      var type = (el.getAttribute('type') || el.type || 'text').toLowerCase();
      if (type === 'password') { if (!pass) pass = el; continue; }
      if (type === 'hidden' || type === 'checkbox' || type === 'radio' || type === 'submit' || type === 'button' || type === 'file' || type === 'image') continue;
      if (!fallback) fallback = el;
      var hint = [el.placeholder, el.name, el.id, el.autocomplete, el.getAttribute('aria-label')].join(' ');
      if (/学号|工号|账号|帐号|用户名|统一身份|username|account|netid|phone|mobile|手机|邮箱|email/i.test(hint)) { user = el; }
    }
    if (!user) {
      var formInputs = document.querySelectorAll('.login-form input');
      for (var j = 0; j < formInputs.length; j++) {
        var f = formInputs[j];
        var ft = (f.getAttribute('type') || f.type || 'text').toLowerCase();
        if (visible(f) && ft !== 'password' && ft !== 'hidden') { user = f; break; }
      }
    }
    if (!user) user = fallback;
    return { user: user, pass: pass };
  }
  function submitHidden() {
    // 同步隐藏表单 #fm1，只调用页面自带的 _passwordLogin()，不点未渲染完成的按钮。
    var hu = document.querySelector('#fm1 #username');
    var hp = document.querySelector('#fm1 #password');
    if (!hu || !hp) return false;
    if (hu.value !== USER) setValue(hu, USER);
    if (hp.value !== PASS) setValue(hp, PASS);
    if (window.__xiaouAutoSubmitted) return true;
    if (typeof window._passwordLogin !== 'function') return false;
    try {
      // CAS 页自带的密码登录函数只读 #fm1 隐藏表单，不依赖 Vue 组件状态同步。
      window._passwordLogin();
      window.__xiaouAutoSubmitted = true;
      return true;
    } catch (e) {
      // 脚本抛错时允许下一次重试，不把状态永久锁死。
      window.__xiaouAutoSubmitted = false;
      return false;
    }
  }
  function submit() {
    if (submitHidden()) return true;
    if (window.__xiaouAutoSubmitted) return true;
    try {
      var btn = document.querySelector('button.login-btn, .login-btn, button[type="submit"], input[type="submit"]');
      if (btn && !btn.disabled) {
        btn.click();
        window.__xiaouAutoSubmitted = true;
        return true;
      }
    } catch (e) {
      window.__xiaouAutoSubmitted = false;
    }
    return false;
  }
  function tick() {
    // 最快路径：CAS 自带 #fm1 隐藏表单和 _passwordLogin() 已就绪时，填完直接提交，不等 Vue 输入框渲染完成。
    if (submitHidden()) return;
    var fields = findFields();
    var u = fields.user, p = fields.pass;
    var done = true;
    if (u) {
      if (u.value !== USER) { setValue(u, USER); }
      if (u.value !== USER) done = false;
    } else { done = false; }
    if (p) {
      if (p.value !== PASS) { setValue(p, PASS); }
      if (p.value !== PASS) done = false;
    } else { done = false; }
    if (done && submit()) return;
    attempts++;
    if (attempts < 60) window.setTimeout(tick, 100);
  }
  tick();
})();
""".trimIndent()
}
