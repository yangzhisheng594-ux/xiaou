package com.openschedule.app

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
import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import com.wangzan101.mika.browser.ChooserMimeTypes

// WebTab.kt and UserBrowser.kt, adapted from Mika (Apache-2.0, wangzan101).
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CampusBrowser(start: String, close: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var host by remember { mutableStateOf(Uri.parse(start).host.orEmpty()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var callback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        callback?.onReceiveValue(uri?.let { arrayOf(it) }); callback = null
    }
    val back = { val v = web; if (v != null && v.canGoBack()) v.goBack() else close() }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().padding(bottom = 84.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Rounded.ChevronLeft, "上一页") }
            Text(host, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ web?.reload() }) { Icon(Icons.Rounded.Refresh, "刷新") }
            IconButton(close) { Icon(Icons.Rounded.Close, "关闭浏览器") }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
        AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { context ->
            WebView(context).apply {
                web = this
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    safeBrowsingEnabled = true
                    setGeolocationEnabled(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (request.url.scheme == "https") return false
                        if (request.isForMainFrame) error = "该链接不是 HTTPS，请从学校门户重新进入。"
                        return true
                    }
                    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                        host = Uri.parse(url).host.orEmpty(); loading = true; error = ""
                    }
                    override fun onPageFinished(view: WebView, url: String) { loading = false; CookieManager.getInstance().flush() }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                        if (request.isForMainFrame) { loading = false; error = "网页无法加载。请检查网络，校外请连接 aTrust 后重试。" }
                    }
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (request.isForMainFrame) error = "学校或网站拒绝访问（${response.statusCode}），请切换网络或稍后再试。"
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(v: WebView, result: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                        callback?.onReceiveValue(null); callback = result
                        val types = ChooserMimeTypes.of(params.acceptTypes.orEmpty().toList()) { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
                        runCatching { chooser.launch(types.ifEmpty { listOf("*/*") }.toTypedArray()) }
                            .onFailure { result.onReceiveValue(null); callback = null; error = "无法打开文件选择器，请检查系统设置。" }
                        return true
                    }
                }
                setDownloadListener { url, _, _, _, _ ->
                    if (Uri.parse(url).scheme == "https") runCatching {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                    }.onFailure { error = "请在系统浏览器打开网页下载。" }
                }
                loadUrl(start)
            }
        }, onRelease = { it.stopLoading(); callback?.onReceiveValue(null); callback = null; web = null; it.destroy() })
    }
}
