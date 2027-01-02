package com.openschedule.yuketang

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.View
import com.openschedule.core.ui.WebLoadingScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 兜底网页登录窗口：承载长江雨课堂官方网页登录（原生扫码不可用时的备用入口）。
 * 脱离主页面 liquidBackdropSource/RenderNode 录制子树，避免内嵌 WebView 闪屏、卡顿或点不开。
 */
class YuketangWebLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        window.setBackgroundDrawable(ColorDrawable(AndroidColor.WHITE))
        val region = YktSessionStore(this).region
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF2F6FD6),
                    background = Color.White,
                    surface = Color.White,
                ),
            ) {
                YuketangLoginPage(
                    region = region,
                    onClose = { finish() },
                    onLogged = {
                        setResult(Activity.RESULT_OK)
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun YuketangLoginPage(region: YktRegion, onClose: () -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    val loading = remember { mutableStateOf(true) }
    val pageError = remember { mutableStateOf("") }
    val webView = remember { mutableStateOf<WebView?>(null) }
    val fitJs = remember { yktLoginFitJs() }
    // 加载期间隐藏真实 WebView，露出下层整屏加载页；探测到可见内容后 160ms 淡入，替换旧版顶部 2dp 细进度条。
    val webAlpha by animateFloatAsState(
        targetValue = if (loading.value) 0f else 1f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "ykt_web_alpha",
    )
    BackHandler { onClose() }

    LaunchedEffect(Unit) {
        var invalidSid = ""
        while (isActive) {
            delay(350)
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
            if (err is YktException && err.needLogin) invalidSid = sid
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color.White) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            YktTop(
                "长江雨课堂",
                onBack = onClose,
                action = {
                    TextButton({
                        pageError.value = ""
                        webView.value?.reload()
                    }) { Text("刷新") }
                },
            )
            if (pageError.value.isNotBlank()) {
                Text(
                    pageError.value,
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                update = { v ->
                    v.visibility = if (loading.value) View.INVISIBLE else View.VISIBLE
                    v.alpha = webAlpha
                },
                factory = { ctx ->
                    WebView(ctx).apply {
                        alpha = 0f
                        setBackgroundColor(AndroidColor.WHITE)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.userAgentString = YktClient.UA
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            private var revealToken = 0
                            private var revealDone = false

                            private fun cancelReveal() {
                                revealToken++
                                revealDone = true
                            }

                            private fun revealPage() {
                                if (revealDone) return
                                revealDone = true
                                loading.value = false
                            }

                            private fun tryReveal(view: WebView, final: Boolean, attempt: Int = 0) {
                                if (revealDone) return
                                val token = revealToken
                                view.evaluateJavascript(YKT_PAGE_REVEAL_PROBE_JS) { raw ->
                                    if (token != revealToken || revealDone) return@evaluateJavascript
                                    if (raw.trim('"') == "1") {
                                        revealPage()
                                    } else if (attempt < REVEAL_MAX_ATTEMPTS) {
                                        view.postDelayed({
                                            if (token == revealToken && !revealDone) tryReveal(view, final, attempt + 1)
                                        }, REVEAL_POLL_MS)
                                    } else if (final) {
                                        revealPage()
                                    }
                                }
                            }

                            override fun onPageCommitVisible(view: WebView, url: String?) {
                                if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) return
                                view.evaluateJavascript(fitJs, null)
                                tryReveal(view, final = false)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                revealToken++
                                revealDone = false
                                loading.value = true
                                pageError.value = ""
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                tryReveal(view, final = true)
                                view.evaluateJavascript(fitJs, null)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) {
                                    cancelReveal()
                                    loading.value = false
                                    pageError.value = "页面加载失败，点右上角刷新重试"
                                }
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                                    cancelReveal()
                                    loading.value = false
                                    pageError.value = "页面加载失败（HTTP ${errorResponse.statusCode}），点右上角刷新重试"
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
                                    // 微信开放平台授权页、腾讯验证码与雨课堂自有域名都留在 WebView 内，避免 OAuth 回跳 Cookie 落到系统浏览器。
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
            if (loading.value || webAlpha < 0.999f) {
                WebLoadingScreen(
                    host = "长江雨课堂",
                    title = "正在进入长江雨课堂",
                    stages = YktWebLoadingStages,
                )
            }
            }
        }
    }
}

private val YktWebLoadingStages = listOf(
    "正在打开登录页…",
    "正在建立安全连接…",
    "正在加载页面内容…",
)

private const val REVEAL_MAX_ATTEMPTS = 8
private const val REVEAL_POLL_MS = 60L
private val YKT_PAGE_REVEAL_PROBE_JS = """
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
