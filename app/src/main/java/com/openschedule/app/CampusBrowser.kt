package com.openschedule.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import com.openschedule.app.support.chooserMimeTypes
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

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
    var bootstrapDone by remember {
        mutableStateOf(cookieSeed.isNotBlank() || autofillPassword.isNullOrBlank())
    }
    LaunchedEffect(Unit) {
        if (!bootstrapDone) {
            // 拿 TGC 只是加速免密，不能把整页卡在启动页：最多等 1.5 秒，
            // 拿不到就直接打开页面走密码自动填充，避免点网站后一直“正在准备校园账号…”。
            val tgc = try {
                withTimeoutOrNull(1_500L) { onNeedTgc() }.orEmpty()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
            if (tgc.isNotBlank()) {
                cookieSeed = tgc
                onCasTgc(tgc)
            }
            bootstrapDone = true
        }
    }
    val initialUri = remember(start) { Uri.parse(start) }
    val startScheme = initialUri.scheme.orEmpty().lowercase()
    val safeStart = (startScheme == "http" || startScheme == "https") && !initialUri.host.isNullOrBlank()
    var web by remember { mutableStateOf<WebView?>(null) }
    var host by remember { mutableStateOf(initialUri.host.orEmpty()) }
    var error by remember { mutableStateOf(if (safeStart) "" else "仅支持打开网页链接，请从学校门户重新进入。") }
    var loading by remember { mutableStateOf(safeStart) }
    var firstPageLoaded by remember { mutableStateOf(!safeStart) }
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
    var reloadUrl by remember { mutableStateOf<String?>(null) }
    var desktopMode by rememberSaveable { mutableStateOf(false) }
    val desktopNow = rememberUpdatedState(desktopMode)
    val mobileUa = remember { WebSettings.getDefaultUserAgent(context) }
    val reload: () -> Unit = {
        val v = web
        if (error.isNotBlank()) firstPageLoaded = false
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
    Column(Modifier.fillMaxSize().padding(bottom = 84.dp)) {
        Row(Modifier.zIndex(2f).fillMaxWidth().background(MaterialTheme.colorScheme.background), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Rounded.ChevronLeft, "上一页") }
            Text(host, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 不少校内系统（评教、教务等）只适配电脑宽屏，手机上排版挤成一团；一键切电脑版按 1280 宽整页缩放。
            TextButton(onClick = toggleDesktop, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(if (desktopMode) "手机版" else "电脑版", fontSize = 12.sp)
            }
            IconButton(reload) { Icon(Icons.Rounded.Refresh, "刷新") }
            IconButton(close) { Icon(Icons.Rounded.Close, "关闭浏览器") }
        }
        // 进度条常驻占位：加载状态每次切换不能把下面 WebView 顶下去/弹回来（多跳重定向会连续跳）。
        Box(Modifier.zIndex(2f).fillMaxWidth().height(4.dp)) {
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
        if (!bootstrapDone) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在准备校园账号…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
            key(generation) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                WebView(context).apply {
                    web = this
                    // WebView 默认白底：转场或首帧未绘制完时会漏出一大块白，深色模式尤其刺眼。
                    // 透明底 + 外层主题色底，页面提交前只看到和页面一致的底色，不再闪白。
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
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
                    injectCasCookie(cookieManager, cookieSeed)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val scheme = request.url.scheme.orEmpty().lowercase()
                            // 学校不少老系统/子系统仍会跳 http 或加载混合资源，只拦非网页 scheme。
                            if (scheme == "https" || scheme == "http" || scheme == "about") return false
                            if (request.isForMainFrame) {
                                val handled = runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }.isSuccess
                                if (!handled) error = "该链接无法在网页或系统应用中打开。"
                            }
                            return true
                        }
                        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                            host = Uri.parse(url).host.orEmpty(); loading = true; slow = false; error = ""
                        }
                        // 页面内容真正提交到屏幕后再撤掉整屏遮罩，避免 onPageFinished 早于首帧绘制造成白闪。
                        override fun onPageCommitVisible(view: WebView, url: String?) {
                            firstPageLoaded = true
                        }
                        override fun onPageFinished(view: WebView, url: String) {
                            loading = false
                            slow = false
                            view.postDelayed({ firstPageLoaded = true }, 90L)
                            cookieManager.flush()
                            val liveTgc = readCasTgc(cookieManager)
                            if (liveTgc.isNotBlank() && liveTgc != cookieSeed) {
                                cookieSeed = liveTgc
                                onCasTgc(liveTgc)
                            }
                            // 电脑版：按 1280 宽排版再整页缩到屏幕内，PC-only 的评教/教务系统也能正常点。
                            if (desktopNow.value) view.evaluateJavascript(desktopViewportScript(), null)
                            val isCasLogin = Uri.parse(url).let { host ->
                                host.host.orEmpty().endsWith("hzau.edu.cn") && host.path.orEmpty().contains("/cas/login")
                            }
                            if (!isCasLogin) return
                            // 已保存 CAS 会话时优先靠 TGC 免密直达；TGC 过期才自动填学号+密码并点登录。
                            val user = autofillUser.value.orEmpty()
                            val pass = autofillPass.value.orEmpty()
                            if (user.isNotBlank() && pass.isNotBlank()) {
                                view.evaluateJavascript(campusAutofillScript(user, pass), null)
                            }
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            // 低内存时系统会回收 WebView 渲染进程，旧 WebView 之后永久白屏；记下地址换一个新 WebView 重新加载。
                            val cur = view.url.orEmpty()
                            reloadUrl = if (cur.startsWith("http://", true) || cur.startsWith("https://", true)) cur else (reloadUrl ?: start)
                            error = ""
                            slow = false
                            loading = true
                            firstPageLoaded = false
                            generation++
                            return true
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                            if (request.isForMainFrame) { loading = false; slow = false; error = "网页无法加载。校内系统（教务、校园卡等）在校外需先连接 aTrust；也可点下方按钮换系统浏览器再试。" }
                        }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame) { loading = false; slow = false; error = "学校或网站拒绝访问（${response.statusCode}），请切换网络或稍后再试。" }
                        }
                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, sslError: android.net.http.SslError) {
                            // 默认实现只会静默取消，页面停在加载遮罩/白屏；这里明确报错并让用户换系统浏览器。
                            handler.cancel()
                            loading = false
                            slow = false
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
                            fun handoff(url: String) {
                                if (handedOff) return
                                handedOff = true
                                view.post {
                                    if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                                        view.loadUrl(url)
                                    }
                                    runCatching { popup.destroy() }
                                }
                            }
                            popup.webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                                    handoff(request.url.toString())
                                    return true
                                }

                                override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                    if (url.startsWith("http://", true) || url.startsWith("https://", true)) handoff(url)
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
                    if (safeStart) loadUrl(reloadUrl ?: start)
                }
            }, onRelease = { v ->
                v.stopLoading(); callback?.onReceiveValue(null); callback = null
                if (web === v) web = null
                v.destroy()
            })
            }
            // 加载/超时/错误时盖一层明确的状态页，避免学校站点慢或校外连不上时只剩一片白。
            // 仅首次加载显示整屏遮罩；CAS/教务多跳重定向时只用顶部进度条，避免每次跳转整屏淡入淡出闪屏。
            androidx.compose.animation.AnimatedVisibility(
                visible = error.isNotBlank() || slow || (loading && !firstPageLoaded),
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(140)),
            ) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier.padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            error.isNotBlank() -> {
                                Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    FilledTonalButton(onClick = reload) { Text("重新加载") }
                                    Button(onClick = openInSystem) { Text("用系统浏览器打开") }
                                }
                            }
                            slow -> {
                                Icon(Icons.Rounded.WifiOff, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                Text("${host} 加载较慢", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "校内系统（教务、校园卡等）在校外通常需要先连接 aTrust。可以继续等，或换系统浏览器打开。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    FilledTonalButton(onClick = reload) { Text("继续重试") }
                                    Button(onClick = openInSystem) { Text("用系统浏览器打开") }
                                }
                            }
                            else -> {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text("正在加载 ${host}…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val CAS_COOKIE_URL = "https://cas-paas.hzau.edu.cn/cas/"
private const val CAS_COOKIE_FALLBACK_URL = "https://cas-paas.hzau.edu.cn/"
private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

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
  function submit() {
    // 同步隐藏表单 #fm1，提交函数会直接读它的 username/password。
    var hu = document.querySelector('#fm1 #username');
    var hp = document.querySelector('#fm1 #password');
    if (hu && hu.value !== USER) setValue(hu, USER);
    if (hp && hp.value !== PASS) setValue(hp, PASS);
    if (window.__xiaouAutoSubmitted) return true;
    try {
      // 直接调用 CAS 页自带的密码登录函数最稳：它只读 #fm1 隐藏表单，不依赖 Vue 组件状态同步。
      if (typeof window._passwordLogin === 'function') {
        window._passwordLogin();
        window.__xiaouAutoSubmitted = true;
        return true;
      }
      var btn = document.querySelector('button.login-btn, .login-btn, button[type="submit"], input[type="submit"]');
      if (btn && !btn.disabled) {
        btn.click();
        window.__xiaouAutoSubmitted = true;
        return true;
      }
    } catch (e) {
      // 脚本抛错时允许下一次重试，不把状态永久锁死。
      window.__xiaouAutoSubmitted = false;
    }
    return false;
  }
  function tick() {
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
    if (done) {
      window.setTimeout(function() {
        if (submit()) return;
        attempts++;
        if (attempts < 40) window.setTimeout(tick, 300);
      }, 800);
    } else {
      attempts++;
      if (attempts < 40) window.setTimeout(tick, 250);
    }
  }
  tick();
})();
""".trimIndent()
}
