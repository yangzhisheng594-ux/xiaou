package com.openschedule.yuketang

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                if (newProgress >= 100) loading.value = false
                            }
                        }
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
                                    pageError.value = "页面加载失败，点右上角刷新重试"
                                }
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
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
        }
    }
}
