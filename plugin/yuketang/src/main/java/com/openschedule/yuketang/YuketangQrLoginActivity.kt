package com.openschedule.yuketang

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException

/**
 * 长江雨课堂原生扫码登录：微信/雨课堂 App 扫码 → 网页版 app-web-login 长轮询 → 自动保存会话。
 * WebView 网页登录降级为备用入口（YuketangWebLoginActivity）。
 */
class YuketangQrLoginActivity : ComponentActivity() {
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
                    background = Color(0xFFF7F8FA),
                    surface = Color.White,
                ),
            ) {
                YuketangQrLoginPage(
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
private fun YuketangQrLoginPage(region: YktRegion, onClose: () -> Unit, onLogged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { YktSessionStore(context) }
    val pollState by YktLoginPoller.state.collectAsState()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    val webLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onLogged()
    }
    BackHandler { onClose() }

    LaunchedEffect(reloadTick) {
        val pending = if (reloadTick == 0) store.pendingLogin() else null
        val restored = if (pending != null && pending.first == region) {
            store.pendingQrImage()?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
        } else null
        if (pending != null && restored != null) {
            token = pending.second
            bitmap = restored
            loading = false
            error = ""
            YktLoginPoller.recheck(context, region, pending.second, force = false)
            return@LaunchedEffect
        }

        loading = true
        error = ""
        bitmap = null
        token = null
        YktLoginPoller.cancel()
        store.clearPending()
        try {
            val ticket = YktClient.requestQr(region)
            val bmp = BitmapFactory.decodeByteArray(ticket.image, 0, ticket.image.size)
                ?: throw YktException("二维码图片解析失败，请刷新重试")
            store.savePending(region, ticket.token, ticket.image)
            token = ticket.token
            bitmap = bmp
            loading = false
            YktLoginPoller.start(context, region, ticket.token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            error = e.message ?: "获取二维码失败，请检查网络后重试"
        }
    }

    LaunchedEffect(pollState, token) {
        val current = token ?: return@LaunchedEffect
        if (pollState.token != current) return@LaunchedEffect
        when {
            pollState.success -> onLogged()
            pollState.expired -> error = "二维码已过期，请刷新二维码"
            !pollState.error.isNullOrBlank() -> error = pollState.error!!
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val t = token
                val st = YktLoginPoller.state.value
                if (t != null && !st.success && !st.expired) {
                    YktLoginPoller.recheck(context, region, t, force = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            YktTop(
                "长江雨课堂",
                onBack = onClose,
                action = {
                    TextButton(onClick = { reloadTick++ }, enabled = !loading) { Text("刷新二维码") }
                },
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("微信扫码登录", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "用微信或雨课堂 App 扫一扫，在手机上确认登录",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Box(
                    Modifier.size(280.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = bitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "雨课堂登录二维码",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    if (loading) CircularProgressIndicator()
                    if (!loading && bmp == null) {
                        Text("二维码未生成", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (error.isNotBlank()) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        if (loading) "正在获取二维码…" else "等待扫码确认…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(24.dp))
                OutlinedButton(onClick = { reloadTick++ }, enabled = !loading) { Text("刷新二维码") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = {
                    YktLoginPoller.cancel()
                    store.clearPending()
                    webLauncher.launch(Intent(context, YuketangWebLoginActivity::class.java))
                }) { Text("网页登录（备用）") }
                Spacer(Modifier.height(10.dp))
                Text(
                    "登录一次后自动保持会话，课程、课件、通知直接在小U内查看",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
