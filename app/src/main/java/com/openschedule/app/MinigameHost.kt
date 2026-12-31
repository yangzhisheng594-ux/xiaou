package com.openschedule.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.openschedule.app.games.MinigameManifest
import com.openschedule.app.games.MinigameRules
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import com.openschedule.app.newyear.MomentShareDialog
import com.openschedule.app.newyear.MomentShareRequest
import com.openschedule.app.newyear.NewYearCards
import com.openschedule.app.newyear.NewYearShare
import com.openschedule.core.ui.LocalFloatingNavSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/**
 * 玩家小游戏的 H5 沙箱宿主：
 * - 只放行 https://game.xiaou.local/<id>/<version>/ 下的本地文件，其它请求一律 403；
 * - 关掉 file/content 访问、外跳、多窗口、混合内容；manifest 禁止 network:true；
 * - 只暴露 XiaouGameBridge 白名单方法：ready / submitScore / finishRun / finishRunCleared / shareMoment / bestScore / playSound / haptic / exit。
 */
@Composable
internal fun MinigameHostScreen(manifest: MinigameManifest, dir: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberGameHaptics()
    val scope = rememberCoroutineScope()
    val prefs = remember { gamePrefs(context) }
    var best by remember { mutableIntStateOf(prefs.getInt("minigame_best_${manifest.id}", 0)) }
    var runScore by remember { mutableStateOf<Int?>(null) } // 上一局结束（finishRun）后的分数，出现「发朋友圈」
    var runCleared by remember { mutableStateOf(false) }
    var shareRequest by remember { mutableStateOf<MomentShareRequest?>(null) }
    val openMomentShare: (Int, Boolean) -> Unit = { score, cleared ->
        val v = score.coerceIn(0, 10_000_000)
        runScore = v
        runCleared = cleared
        shareRequest = MomentShareRequest(
            fileName = "小U-${NewYearShare.safeFileName(manifest.name)}-朋友圈.png",
            hint = "海报带你的署名和下载二维码，文案带官网链接；点按钮直接拉起微信发朋友圈",
            makeCard = { nick -> NewYearCards.gameResultCard(manifest.name, v, nickname = nick, cleared = cleared) },
            makeCaption = { nick -> NewYearShare.captionForGame(nick, manifest.name, v, cleared) },
        )
    }
    val latestBack by rememberUpdatedState(onBack)
    val latestHaptics by rememberUpdatedState(haptics)
    var webView by remember { mutableStateOf<WebView?>(null) }
    val soundOn = GameSound.enabled

    // 小游戏音效总开关变化时同步给 H5：桥接 playSound 走 GameSound 自动静音，这里再兜住 H5 自带的 audio/video
    LaunchedEffect(soundOn) {
        webView?.evaluateJavascript(minigameSoundScript(soundOn), null)
    }

    val exitGuard = rememberDoubleBackExitState(manifest.id)
    BackHandler { exitGuard.back { latestBack() } }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    webView?.onPause()
                    webView?.evaluateJavascript("typeof pauseGame === 'function' && pauseGame()", null)
                }
                Lifecycle.Event.ON_RESUME -> {
                    webView?.onResume()
                    webView?.evaluateJavascript("typeof resumeGame === 'function' && resumeGame()", null)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView?.removeJavascriptInterface("XiaouGameBridge")
            webView?.destroy()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize()
                .padding(horizontal = 12.dp)
                .padding(top = 2.dp, bottom = LocalFloatingNavSpace.current + 2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { latestBack() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, "返回", Modifier.size(24.dp))
                }
                Text(
                    manifest.name,
                    Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                )
                runScore?.let { score ->
                    TextButton(
                        onClick = { openMomentShare(score, runCleared) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(Icons.Rounded.Share, "发朋友圈", Modifier.size(19.dp))
                    }
                }
                GameSoundToggleButton(size = 34.dp)
            }
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(top = 1.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF061214)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        createMinigameWebView(
                            context = ctx,
                            manifest = manifest,
                            dir = dir,
                            bridge = MinigameBridge(
                                onSubmitScore = { score ->
                                    val v = score.coerceIn(0, 10_000_000)
                                    runScore = v
                                    if (v > best) {
                                        best = v
                                        prefs.edit().putInt("minigame_best_${manifest.id}", v).apply()
                                    }
                                },
                                onFinishRun = { score, cleared ->
                                    val v = score.coerceIn(0, 10_000_000)
                                    runScore = v
                                    runCleared = cleared
                                    if (v > best) {
                                        best = v
                                        prefs.edit().putInt("minigame_best_${manifest.id}", v).apply()
                                    }
                                },
                                onShareMoment = { score, cleared -> openMomentShare(score, cleared) },
                                onBestScore = { prefs.getInt("minigame_best_${manifest.id}", 0) },
                                onPlaySound = { name, rate ->
                                    val sfx = runCatching { Sfx.valueOf(name.uppercase()) }.getOrNull()
                                    if (sfx != null) GameSound.play(sfx, 0.8f, rate)
                                },
                                onHaptic = { type ->
                                    when (type.lowercase()) {
                                        "success" -> latestHaptics.success()
                                        "error" -> latestHaptics.error()
                                        else -> latestHaptics.tick()
                                    }
                                },
                                onExit = { latestBack() },
                            ),
                            onRendererGone = {
                                webView = null
                                latestBack()
                            },
                        ).also { webView = it }
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        DoubleBackExitHint(
            visible = exitGuard.showHint,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 168.dp),
        )
    }

    shareRequest?.let { request ->
        MomentShareDialog(
            request = request,
            defaultNickname = NewYearShare.displayName(context),
            onDismiss = { shareRequest = null },
        )
    }
}

private class MinigameBridge(
    private val onSubmitScore: (Int) -> Unit,
    private val onFinishRun: (Int, Boolean) -> Unit,
    private val onShareMoment: (Int, Boolean) -> Unit,
    private val onBestScore: () -> Int,
    private val onPlaySound: (String, Float) -> Unit,
    private val onHaptic: (String) -> Unit,
    private val onExit: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun ready() = Unit

    @JavascriptInterface
    fun submitScore(score: Int) {
        main.post { onSubmitScore(score) }
    }

    @JavascriptInterface
    fun finishRun(score: Int) {
        main.post { onFinishRun(score, false) }
    }

    @JavascriptInterface
    fun finishRunCleared(score: Int) {
        main.post { onFinishRun(score, true) }
    }

    @JavascriptInterface
    fun shareMoment(score: Int, cleared: Boolean) {
        main.post { onShareMoment(score, cleared) }
    }

    @JavascriptInterface
    fun bestScore(): Int = onBestScore()

    @JavascriptInterface
    fun playSound(name: String?, rate: Double) {
        val n = name.orEmpty()
        val r = rate.toFloat()
        main.post { onPlaySound(n, r) }
    }

    @JavascriptInterface
    fun haptic(type: String?) {
        val t = type.orEmpty()
        main.post { onHaptic(t) }
    }

    @JavascriptInterface
    fun exit() {
        main.post { onExit() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createMinigameWebView(
    context: Context,
    manifest: MinigameManifest,
    dir: File,
    bridge: MinigameBridge,
    onRendererGone: () -> Unit,
): WebView {
    val host = "https://game.xiaou.local"
    val basePath = "/${manifest.id}/${manifest.version}/"
    val entry = manifest.entry.ifBlank { "index.html" }
    val rootCanon = dir.canonicalFile
    fun blocked() = WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    val web = WebView(context)
    web.setBackgroundColor(0xFF061214.toInt())
    with(web.settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        mediaPlaybackRequiresUserGesture = true
        useWideViewPort = true
        loadWithOverviewMode = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        cacheMode = WebSettings.LOAD_NO_CACHE
        builtInZoomControls = false
        displayZoomControls = false
    }
    web.isVerticalScrollBarEnabled = false
    web.isHorizontalScrollBarEnabled = false
    web.overScrollMode = WebView.OVER_SCROLL_NEVER

    web.webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val uri = request.url
            if (uri.scheme != "https" || uri.host != "game.xiaou.local") return blocked()
            val path = uri.path ?: return blocked()
            if (!path.startsWith(basePath)) return blocked()
            val rel = path.removePrefix(basePath)
            val decoded = runCatching { Uri.decode(rel) }.getOrNull() ?: return blocked()
            if (!MinigameRules.safeRelPath(decoded)) return blocked()
            val file = runCatching { File(rootCanon, decoded).canonicalFile }.getOrNull() ?: return blocked()
            if (!file.path.startsWith(rootCanon.path + File.separator)) return blocked()
            if (!file.isFile) return missing()
            val mime = mimeOf(file.name)
            val encoding = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg")) "utf-8" else null
            return WebResourceResponse(mime, encoding, FileInputStream(file))
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun onPageFinished(view: WebView, url: String?) {
            Log.w("MinigameHost", "onPageFinished url=$url")
            view.evaluateJavascript(minigameSoundScript(GameSound.enabled), null)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) Log.w("MinigameHost", "load error ${error.errorCode} ${error.description} url=${request.url}")
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            view?.let {
                (it.parent as? ViewGroup)?.removeView(it)
                it.destroy()
            }
            Handler(Looper.getMainLooper()).post { onRendererGone() }
            return true
        }
    }
    web.webChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false

        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                Log.w("MinigameHost", "JS ${consoleMessage.sourceId()}:${consoleMessage.lineNumber()} ${consoleMessage.message()}")
            }
            return true
        }
    }
    web.addJavascriptInterface(bridge, "XiaouGameBridge")
    web.loadUrl("$host$basePath$entry")
    return web
}

/** 把全局静音状态同步进 H5 页面：已有/新播放的 <audio>、<video> 跟随静音并暂停。 */
private fun minigameSoundScript(on: Boolean): String = """
    (function(on){
      window.__xiaouSoundOn = !!on;
      var ms = document.querySelectorAll('audio,video');
      for (var i = 0; i < ms.length; i++) {
        try { ms[i].muted = !on; if (!on) ms[i].pause(); } catch (e) {}
      }
      if (!window.__xiaouAudioPatched && window.HTMLMediaElement) {
        window.__xiaouAudioPatched = true;
        var origPlay = HTMLMediaElement.prototype.play;
        HTMLMediaElement.prototype.play = function() {
          if (window.__xiaouSoundOn === false) { try { this.muted = true; } catch (e) {} return Promise.resolve(); }
          return origPlay.apply(this, arguments);
        };
      }
    })(${if (on) "true" else "false"});
""".trimIndent()

private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> "text/html"
    "js", "mjs" -> "application/javascript"
    "css" -> "text/css"
    "json" -> "application/json"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "svg" -> "image/svg+xml"
    "ico" -> "image/x-icon"
    "mp3" -> "audio/mpeg"
    "wav" -> "audio/wav"
    "ogg" -> "audio/ogg"
    "mp4" -> "video/mp4"
    "woff" -> "font/woff"
    "woff2" -> "font/woff2"
    "ttf" -> "font/ttf"
    else -> "application/octet-stream"
}