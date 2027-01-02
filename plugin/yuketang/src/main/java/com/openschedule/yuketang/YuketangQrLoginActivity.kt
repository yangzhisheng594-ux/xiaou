package com.openschedule.yuketang

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.XiaouLoader
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException

/**
 * 长江雨课堂原生扫码登录：保存二维码到相册并打开微信 → 微信扫一扫相册选图 → 授权 →
 * 网页版 app-web-login 长轮询自动保存会话。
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
                    primary = Color(0xFF17181B),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFEAF3FF),
                    onPrimaryContainer = Color(0xFF17458A),
                    secondary = Color(0xFF2F6FD6),
                    onSecondary = Color.White,
                    background = Color.White,
                    onBackground = Color(0xFF17181B),
                    surface = Color.White,
                    onSurface = Color(0xFF17181B),
                    surfaceVariant = Color(0xFFF5F6F8),
                    onSurfaceVariant = Color(0xFF5E6470),
                    outline = Color(0xFFD7DAE0),
                    error = Color(0xFFD5483B),
                    onError = Color.White,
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
    var totpCode by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    BackHandler { onClose() }
    // 跳去微信扫码授权期间用前台服务保活，避免系统冻结进程掐断 /app-web-login 长轮询丢掉确认结果。
    DisposableEffect(Unit) {
        YuketangLoginKeepAlive.start(context)
        onDispose { YuketangLoginKeepAlive.stop(context) }
    }

    LaunchedEffect(reloadTick) {
        if (store.loggedIn) {
            onLogged()
            return@LaunchedEffect
        }
        val pending = if (reloadTick == 0) store.pendingLogin() else null
        // alpha105 的微信 OAuth 二维码（wx1|）已被微信限制只能摄像头扫，丢弃旧 pending 重新生成 app-web 二维码。
        val restored = if (pending != null && pending.first == region && !pending.second.startsWith("wx1|")) {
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
            pollState.success -> { YuketangLoginKeepAlive.stop(context); onLogged() }
            pollState.expired -> { YuketangLoginKeepAlive.stop(context); error = "二维码已过期，请刷新二维码" }
            // 50201 人工动态码 / 50202 待绑定：不再需要后台长连接保活，由下方对应面板展示输入框或说明。
            pollState.stage == YktLoginStage.TOTP_REQUIRED -> YuketangLoginKeepAlive.stop(context)
            pollState.stage == YktLoginStage.TOTP_BIND_REQUIRED -> YuketangLoginKeepAlive.stop(context)
            pollState.stage == YktLoginStage.FAILED -> {
                YuketangLoginKeepAlive.stop(context)
                error = pollState.error ?: "登录失败，请刷新二维码重试"
                totpCode = ""
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (store.loggedIn) {
                    onLogged()
                    return@LifecycleEventObserver
                }
                val t = token
                val st = YktLoginPoller.state.value
                if (t != null && !st.success && !st.expired) {
                    // 原长连接还活着就继续等，不要在返回瞬间取消可能已送达的登录结果；断了才用同一 token 重连。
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
                    "保存二维码并打开微信首页，手动点右上角 + → 扫一扫 → 相册选图授权",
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
                    if (loading) XiaouLoader(size = 44.dp)
                    if (!loading && bmp == null) {
                        Text("二维码未生成", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                val activeStage = if (token != null && pollState.token == token) pollState.stage else YktLoginStage.IDLE
                val totpPanel = activeStage == YktLoginStage.TOTP_REQUIRED ||
                    (activeStage == YktLoginStage.VERIFYING && pollState.challengeToken.isNotBlank())
                if (error.isNotBlank()) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (totpPanel) {
                    Text("需要动态码验证", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "该账号已开启动态码验证，请输入身份验证器当前的 6 位动态码。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = totpCode,
                        onValueChange = { input -> totpCode = input.filter(Char::isDigit).take(6) },
                        singleLine = true,
                        label = { Text("6 位动态码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val t = token ?: return@Button
                            YktLoginPoller.submitTotp(context, region, t, pollState.challengeToken, totpCode)
                        },
                        enabled = totpCode.length == 6 && !pollState.running,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (pollState.running) "验证中…" else "验证动态码", fontSize = 15.sp) }
                    if (!pollState.error.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            pollState.error!!,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else if (activeStage == YktLoginStage.TOTP_BIND_REQUIRED) {
                    Text(
                        pollState.error ?: "该账号尚未绑定雨课堂动态码验证器，请先到雨课堂官方渠道完成绑定，再回来刷新二维码登录。",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        if (loading) "正在获取二维码…" else loginStatusText(activeStage),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    val net = pollState.networkError
                    if (token != null && pollState.token == token && !net.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            net,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        val bmp = bitmap ?: return@Button
                        if (!saveQrToGallery(context, bmp)) {
                            Toast.makeText(context, "保存二维码失败，请点刷新重试", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val opened = openWechat(context)
                        Toast.makeText(
                            context,
                            if (opened) "二维码已保存到相册，请打开微信 + → 扫一扫 → 相册选图" else "二维码已保存到相册，请手动打开微信扫一扫",
                            Toast.LENGTH_LONG,
                        ).show()
                    },
                    enabled = !loading && bitmap != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("保存二维码并打开微信", fontSize = 16.sp) }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { reloadTick++ }, enabled = !loading) { Text("刷新二维码") }
                Spacer(Modifier.height(8.dp))
                Text(
                    "步骤：点上面按钮保存并打开微信 → 微信右上角 + → 扫一扫 → 相册选这张二维码 → 点「授权登录」→ 切回小U",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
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

/** 认证状态机各阶段给用户看的一句话。 */
private fun loginStatusText(stage: YktLoginStage): String = when (stage) {
    YktLoginStage.WAITING_SCAN -> "等待扫码确认…"
    YktLoginStage.TOTP_REQUIRED -> "需要动态码验证"
    YktLoginStage.TOTP_BIND_REQUIRED -> "需要先绑定动态码验证器"
    YktLoginStage.VERIFYING -> "正在验证动态码…"
    YktLoginStage.EXCHANGING_SESSION -> "已授权，正在换取网页会话…"
    YktLoginStage.VALIDATING_SESSION -> "正在验证课程接口权限…"
    YktLoginStage.AUTHENTICATED -> "登录成功"
    YktLoginStage.EXPIRED -> "二维码已过期，请刷新二维码"
    YktLoginStage.FAILED -> "登录失败，请刷新二维码重试"
    YktLoginStage.IDLE -> "等待扫码确认…"
}

/** 把当前二维码存到相册 Pictures/小U，方便同机微信「扫一扫 → 相册」选取。 */
private fun saveQrToGallery(context: Context, bitmap: Bitmap): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "小U_雨课堂登录码_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/小U")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return false
    val written = runCatching {
        resolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } ?: false
    }.getOrDefault(false)
    if (!written) {
        runCatching { resolver.delete(uri, null, null) }
        return false
    }
    runCatching { resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) }
    return true
}

/** 只打开微信首页（微信主界面），由用户自己点右上角 + → 扫一扫 → 相册选刚保存的二维码。 */
private fun openWechat(context: Context): Boolean {
    val launch = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
    return runCatching { context.startActivity(launch) }.isSuccess
}
