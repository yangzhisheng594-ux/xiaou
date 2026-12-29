package com.openschedule.feature.settings

import android.graphics.RuntimeShader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.CampusAccount
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.CampusLoginResult
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 「我的」页：按岱宗盒子（XJTUToolbox）ProfileTab.kt / ProfileComponents.kt（GPL-3.0）的
 * 结构、尺寸和色号移植：大标题 + 40dp 玻璃圆钮、HeroMesh 身份卡、统一身份认证登录卡、
 * 24dp 菜单分组卡。数据与小U真实能力对齐（学号 + 统一认证密码、小贴士、反馈中心）。
 */

private val DzhPrimary = Color(0xFF3482FF)
private val DzhError = Color(0xFFE94634)
private const val PROFILE_RADIUS_DP = 24
private const val PROFILE_GAP_DP = 14

private val LightPageBg = Color(0xFFF0F1F2)
private val LightCardBg = Color.White
private val LightMuted = Color(0x99000000)
private val LightPlaceholder = Color(0xFFA9A9A9)
private val LightFieldBg = Color(0xFFF0F0F0)

private val DarkPageBg = Color(0xFF000000)
private val DarkCardBg = Color(0xFF242424)
private val DarkMuted = Color(0x80FFFFFF)
private val DarkPlaceholder = Color(0xFF7C7C7C)
private val DarkFieldBg = Color(0xFF2C2C2E)

private val TintOrange = Color(0xFFFFA726)
private val TintBlue = Color(0xFF42A5F5)
private val TintPurple = Color(0xFF7E57C2)

/** 岱宗盒子 ScanIcon：四个取景角 + 中间一条扫描线，线宽 2、圆角端点。 */
private val DzhScanIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Scan",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(3f, 8f); verticalLineTo(6f)
            arcToRelative(3f, 3f, 0f, false, true, 3f, -3f); horizontalLineToRelative(2f)
            moveTo(16f, 3f); horizontalLineToRelative(2f)
            arcToRelative(3f, 3f, 0f, false, true, 3f, 3f); verticalLineToRelative(2f)
            moveTo(21f, 16f); verticalLineToRelative(2f)
            arcToRelative(3f, 3f, 0f, false, true, -3f, 3f); horizontalLineToRelative(-2f)
            moveTo(8f, 21f); horizontalLineTo(6f)
            arcToRelative(3f, 3f, 0f, false, true, -3f, -3f); verticalLineToRelative(-2f)
            moveTo(7f, 12f); horizontalLineTo(17f)
        }
    }.build()
}

@Composable
private fun rememberAccount(store: CampusAccountStore?): CampusAccount {
    if (store == null) return CampusAccount()
    return store.account.collectAsStateWithLifecycle().value
}

@Composable
internal fun ProfileHome(
    store: CampusAccountStore?,
    profileLogoRes: Int?,
    versionName: String,
    onOpenSettings: () -> Unit,
    onAccountChanged: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenLoginSheet: () -> Unit,
) {
    val account = rememberAccount(store)
    var showTips by rememberSaveable { mutableStateOf(false) }
    var showFeedback by rememberSaveable { mutableStateOf(false) }
    var showScanInfo by remember { mutableStateOf(false) }
    var showAccountDetail by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    if (showFeedbackDialog) {
        FeedbackDialog("小U $versionName 使用反馈") { showFeedbackDialog = false }
    }

    BackHandler(enabled = showTips) { showTips = false }
    BackHandler(enabled = showFeedback) { showFeedback = false }

    if (showTips) {
        TipsPage(onBack = { showTips = false })
        return
    }
    if (showFeedback) {
        FeedbackCenterPage(
            onBack = { showFeedback = false },
            onWriteFeedback = { showFeedbackDialog = true },
            onOpenTips = {
                showFeedback = false
                showTips = true
            },
        )
        return
    }

    val dark = LocalIsDarkTheme.current
    val pageBg = if (dark) DarkPageBg else LightPageBg
    val cardBg = if (dark) DarkCardBg else LightCardBg
    val ink = if (dark) Color(0xFFF2F2F2) else Color.Black
    val muted = if (dark) DarkMuted else LightMuted
    val navigationSpace = LocalFloatingNavSpace.current

    Box(modifier = Modifier.fillMaxSize().background(pageBg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = navigationSpace + 24.dp),
        ) {
            ProfileTopBar(
                dark = dark,
                ink = ink,
                onScan = { showScanInfo = true },
                onSettings = onOpenSettings,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(PROFILE_GAP_DP.dp),
            ) {
                val loggedIn = account.isConfigured
                val hero = if (loggedIn) splitProfileDisplay(account) else ("小U" to "登录以使用全部功能")
                ProfileHeroCard(
                    loggedIn = loggedIn,
                    name = hero.first,
                    subtitle = hero.second,
                    tags = if (loggedIn) {
                        listOf("华中农业大学", accountStatus(account))
                    } else {
                        emptyList()
                    },
                    logoRes = profileLogoRes,
                    cardBg = cardBg,
                    ink = ink,
                    muted = muted,
                    dark = dark,
                    onClick = { if (loggedIn) showAccountDetail = true },
                )

                if (!loggedIn) {
                    DzhLoginCard(
                        store = store,
                        cardBg = cardBg,
                        ink = ink,
                        muted = muted,
                        dark = dark,
                        onLoggedIn = onLoggedIn,
                    )
                    ProfileMenuGroup(cardBg = cardBg) {
                        DzhMenuRow(
                            icon = Icons.Filled.Lightbulb,
                            tint = TintOrange,
                            title = "小贴士",
                            subtitle = "冷门功能和常见问题",
                            ink = ink,
                            muted = muted,
                            onClick = { showTips = true },
                        )
                    }
                    ProfileMenuGroup(cardBg = cardBg) {
                        DzhMenuRow(
                            icon = Icons.Filled.Feedback,
                            tint = TintBlue,
                            title = "反馈中心",
                            subtitle = "不用登录，提反馈、给建议",
                            ink = ink,
                            muted = muted,
                            onClick = { showFeedback = true },
                        )
                    }
                } else {
                    ProfileMenuGroup(cardBg = cardBg) {
                        DzhMenuRow(
                            icon = Icons.Filled.Lightbulb,
                            tint = TintOrange,
                            title = "小贴士",
                            subtitle = "冷门功能和常见问题",
                            ink = ink,
                            muted = muted,
                            onClick = { showTips = true },
                        )
                    }
                    ProfileMenuGroup(cardBg = cardBg) {
                        DzhMenuRow(
                            icon = Icons.Filled.Feedback,
                            tint = TintBlue,
                            title = "反馈中心",
                            subtitle = "不用登录，提反馈、给建议",
                            ink = ink,
                            muted = muted,
                            onClick = { showFeedback = true },
                        )
                    }
                    ProfileMenuGroup(cardBg = cardBg) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .pressOverlay(onClick = { confirmLogout = true })
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                tint = DzhError,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = "退出登录",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = DzhError,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showScanInfo) {
        AlertDialog(
            onDismissRequest = { showScanInfo = false },
            containerColor = cardBg,
            title = { Text("扫一扫") },
            text = {
                Text(
                    text = "用于扫描电脑端统一身份认证登录二维码，或图书馆座位码。\n当前版本先保留入口，扫码识别后续接入。",
                    color = muted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { showScanInfo = false }) { Text("知道了") }
            },
        )
    }

    if (showAccountDetail && account.isConfigured) {
        val detail = splitProfileDisplay(account)
        AlertDialog(
            onDismissRequest = { showAccountDetail = false },
            containerColor = cardBg,
            title = { Text("华农统一账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = detail.first.ifBlank { "未填写姓名" },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                    )
                    if (detail.second.isNotBlank()) {
                        Text(
                            text = "专业 ${detail.second}",
                            fontSize = 14.sp,
                            color = muted,
                        )
                    }
                    Text(
                        text = "学号 ${account.username}",
                        fontSize = 14.sp,
                        color = muted,
                    )
                    Text(
                        text = "状态 ${accountStatus(account)}",
                        fontSize = 13.sp,
                        color = muted,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccountDetail = false
                    onOpenLoginSheet()
                }) { Text("重新登录", color = DzhPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDetail = false }) { Text("关闭", color = muted) }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = cardBg,
            title = { Text("确认退出") },
            text = { Text("账号和缓存会保留，之后可重新登录。", color = muted, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    store?.clear()
                    onAccountChanged()
                }) { Text("退出登录", color = DzhError) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消", color = muted) }
            },
        )
    }
}

private fun accountStatus(account: CampusAccount): String = when {
    account.portalToken.isNotBlank() || account.casTgc.isNotBlank() -> "已授权"
    else -> "待验证"
}

/** Hero 卡外显只放姓名 + 专业；学号留在点进详情后再展示。 */
private fun splitProfileDisplay(account: CampusAccount): Pair<String, String> {
    val raw = account.displayName.trim()
    val parts = raw.split("·", "・", "•", "|", "｜").map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        parts.size >= 2 -> parts.first() to parts.drop(1).joinToString(" · ")
        raw.isNotEmpty() -> raw to "已登录"
        else -> "小U" to "已登录"
    }
}

@Composable
private fun ProfileTopBar(
    dark: Boolean,
    ink: Color,
    onScan: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 10.dp, top = 8.dp)
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "我的",
            fontSize = 40.sp,
            lineHeight = 46.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.6).sp,
            color = ink,
            modifier = Modifier.weight(1f),
        )
        DzhGlassIconButton(onClick = onScan, description = "扫一扫", dark = dark) {
            Icon(
                imageVector = DzhScanIcon,
                contentDescription = "扫一扫",
                tint = ink,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(2.dp))
        DzhGlassIconButton(onClick = onSettings, description = "设置", dark = dark) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "设置",
                tint = ink,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** COUI TopAppBarButton 的 40dp 视觉圆 + 48dp 交互区，白玻璃底与轻投影。 */
@Composable
private fun DzhGlassIconButton(
    onClick: () -> Unit,
    description: String,
    dark: Boolean,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "profileTopButtonScale",
    )
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = 6.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.05f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.40f else 0.09f),
                )
                .clip(shape)
                .drawBehind {
                    if (dark) {
                        drawRect(
                            Brush.verticalGradient(
                                listOf(Color(0xFF3A3A3C), Color(0xFF262628)),
                            ),
                        )
                    } else {
                        drawRect(
                            Brush.verticalGradient(
                                listOf(Color(0xFFFFFFFF), Color(0xFFF2F4F7)),
                            ),
                        )
                        drawCircle(
                            Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.75f), Color.Transparent),
                                center = Offset(size.width * 0.30f, 0f),
                                radius = size.width * 0.72f,
                            ),
                        )
                    }
                    if (pressed) drawRect(inkOverlay(dark))
                }
                .border(
                    width = 0.9.dp,
                    color = if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.95f),
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

private fun inkOverlay(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

@Composable
private fun ProfileHeroCard(
    loggedIn: Boolean,
    name: String,
    subtitle: String,
    tags: List<String>,
    logoRes: Int?,
    cardBg: Color,
    ink: Color,
    muted: Color,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PROFILE_RADIUS_DP.dp)
    val clickModifier = if (loggedIn) {
        Modifier.pressOverlay(onClick = onClick)
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 16.dp,
                shape = shape,
                clip = false,
                ambientColor = if (dark) Color.Black.copy(alpha = 0f) else DzhPrimary.copy(alpha = 0.10f),
                spotColor = if (dark) Color.Black.copy(alpha = 0f) else DzhPrimary.copy(alpha = 0.10f),
            )
            .clip(shape)
            .background(cardBg)
            .then(clickModifier),
    ) {
        HeroMesh(
            base = cardBg,
            accent = DzhPrimary,
            modifier = Modifier.matchParentSize(),
            runForMillis = 4_000L,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(DzhPrimary)
                    .border(3.dp, cardBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (logoRes != null) {
                    Image(
                        painter = painterResource(logoRes),
                        contentDescription = "小U",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (loggedIn && tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tag ->
                            Text(
                                text = tag,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                color = DzhPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DzhPrimary.copy(alpha = 0.10f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            if (loggedIn) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = muted.copy(alpha = 0.6f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/** 岱宗盒子 DefaultHeroMeshWeights 3x3 顶点权重，右上最浓、往下渐淡。 */
private val HeroMeshWeights = listOf(
    listOf(0.15f, 0.08f, 0.24f),
    listOf(0.07f, 0.12f, 0.08f),
    listOf(0.03f, 0.02f, 0.05f),
)

private const val TWO_PI = (2 * Math.PI).toFloat()

/** 移植岱宗 MeshBackground 的 3x3 AGSL 网格光照；旧系统退回两层静态柔光。 */
@Composable
private fun HeroMesh(
    base: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    runForMillis: Long = 4_000L,
) {
    val colors = remember(base, accent) {
        HeroMeshWeights.map { row -> row.map { t -> lerp(base, accent, t) } }
    }
    if (Build.VERSION.SDK_INT < 33) {
        Box(modifier = modifier) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset(Float.POSITIVE_INFINITY, 0f),
                            radius = 520f,
                        ),
                    ),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, accent.copy(alpha = 0.03f)),
                        ),
                    ),
            )
        }
        return
    }
    val shader = remember { RuntimeShader(HERO_MESH_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val phase = remember { mutableFloatStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val stopAt = System.nanoTime() + runForMillis * 1_000_000L
        var last = System.nanoTime()
        while (System.nanoTime() < stopAt) {
            val now = System.nanoTime()
            val advance = (now - last) / 1_000_000f / 12_000f * TWO_PI
            last = now
            phase.floatValue = (phase.floatValue + advance) % TWO_PI
            delay(33L)
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawWithCache {
                shader.setFloatUniform("size", size.width, size.height)
                for (row in 0..2) {
                    for (col in 0..2) {
                        val c = colors[row][col]
                        shader.setFloatUniform("c$row$col", c.red, c.green, c.blue, c.alpha)
                    }
                }
                onDrawBehind {
                    val p = phase.floatValue
                    val amp = 0.12f * min(size.width, size.height)
                    if (size.width > 0f && size.height > 0f) {
                        shader.setFloatUniform(
                            "drift",
                            amp * cos(p) / size.width,
                            amp * sin(p * 1.3f) / size.height,
                        )
                    }
                    drawRect(brush)
                }
            },
    )
}

private const val HERO_MESH_AGSL = """
uniform float2 size;
uniform float2 drift;
uniform half4 c00; uniform half4 c01; uniform half4 c02;
uniform half4 c10; uniform half4 c11; uniform half4 c12;
uniform half4 c20; uniform half4 c21; uniform half4 c22;

half4 main(float2 coord) {
    float2 uv = coord / size;
    float bump = sin(3.14159265 * uv.x) * sin(3.14159265 * uv.y);
    float2 q = clamp(uv - drift * bump, 0.0, 1.0) * 2.0;
    float2 f = fract(q);
    if (q.x >= 2.0) { f.x = 1.0; }
    if (q.y >= 2.0) { f.y = 1.0; }
    f = f * f * (3.0 - 2.0 * f);
    bool right = q.x >= 1.0;
    bool bottom = q.y >= 1.0;
    half4 a; half4 b; half4 c; half4 d;
    if (!bottom && !right) { a = c00; b = c01; c = c10; d = c11; }
    else if (!bottom) { a = c01; b = c02; c = c11; d = c12; }
    else if (!right) { a = c10; b = c11; c = c20; d = c21; }
    else { a = c11; b = c12; c = c21; d = c22; }
    return mix(mix(a, b, half(f.x)), mix(c, d, half(f.x)), half(f.y));
}
"""

@Composable
private fun DzhLoginCard(
    store: CampusAccountStore?,
    cardBg: Color,
    ink: Color,
    muted: Color,
    dark: Boolean,
    onLoggedIn: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val account = rememberAccount(store)
    var username by remember(account.username) { mutableStateOf(account.username) }
    var password by remember(account.password) { mutableStateOf(account.password) }
    var passwordVisible by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var mfaSessionId by remember { mutableStateOf<String?>(null) }
    var mfaPhone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    val fieldBg = if (dark) DarkFieldBg else LightFieldBg
    val placeholder = if (dark) DarkPlaceholder else LightPlaceholder

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PROFILE_RADIUS_DP.dp))
            .background(cardBg)
            .padding(20.dp),
    ) {
        Text(
            text = "统一身份认证",
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Bold,
            color = ink,
        )
        Text(
            text = "用学号和统一认证密码登录",
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = muted,
        )
        Spacer(Modifier.height(18.dp))
        DzhTextField(
            value = username,
            onValueChange = {
                username = it
                error = null
            },
            label = "学号",
            enabled = !loading,
            ink = ink,
            placeholder = placeholder,
            fieldBg = fieldBg,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        DzhTextField(
            value = password,
            onValueChange = {
                password = it
                error = null
            },
            label = "密码",
            enabled = !loading,
            ink = ink,
            placeholder = placeholder,
            fieldBg = fieldBg,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                        tint = ink,
                        modifier = Modifier.size(24.dp),
                    )
                }
            },
        )
        if (mfaSessionId != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = statusText ?: "需要短信验证（$mfaPhone）",
                fontSize = 13.sp,
                color = DzhPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DzhTextField(
                    value = smsCode,
                    onValueChange = {
                        smsCode = it
                        error = null
                    },
                    label = "短信验证码",
                    enabled = !loading,
                    ink = ink,
                    placeholder = placeholder,
                    fieldBg = fieldBg,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "发送验证码",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (loading) DzhPrimary.copy(alpha = 0.4f) else DzhPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !loading) {
                            val sid = mfaSessionId ?: return@clickable
                            loading = true
                            scope.launch {
                                val r = store?.sendSmsCode(sid)
                                loading = false
                                statusText = if (r?.isSuccess == true) {
                                    "验证码已发送"
                                } else {
                                    "发送失败：${r?.exceptionOrNull()?.message ?: "未知错误"}"
                                }
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                text = it,
                fontSize = 13.sp,
                color = DzhError,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        DzhPrimaryButton(
            text = when {
                loading -> "认证中…"
                mfaSessionId != null -> "验证并登录"
                else -> "登录"
            },
            loading = loading,
            enabled = !loading && store != null,
            onClick = {
                if (username.isBlank() || password.isBlank()) {
                    error = "请输入学号和密码"
                    return@DzhPrimaryButton
                }
                val target = store ?: return@DzhPrimaryButton
                loading = true
                error = null
                scope.launch {
                    val sid = mfaSessionId
                    val res = if (sid != null && smsCode.isNotBlank()) {
                        target.submitSmsCode(username.trim(), password, sid, smsCode)
                    } else {
                        target.loginAndVerify(username.trim(), password)
                    }
                    loading = false
                    when (res) {
                        is CampusLoginResult.Success -> {
                            mfaSessionId = null
                            smsCode = ""
                            statusText = null
                            onLoggedIn()
                        }
                        is CampusLoginResult.MfaRequired -> {
                            mfaSessionId = res.sessionId
                            mfaPhone = res.phone
                            statusText = "请获取并填写短信验证码"
                            error = null
                        }
                        is CampusLoginResult.Error -> {
                            error = "登录失败：${res.message}"
                        }
                    }
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = muted.copy(alpha = 0.6f),
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "密码加密保存在本机，只发往学校统一认证",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = muted.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Miuix TextField 的 16dp 圆角灰底样式：16dp 内边距、17sp 占位、聚焦 2dp 主题色描边、有字标签上浮。 */
@Composable
private fun DzhTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    ink: Color,
    placeholder: Color,
    fieldBg: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderWidth by animateDpAsState(
        targetValue = if (focused && enabled) 2.dp else 0.dp,
        label = "dzhFieldBorderWidth",
    )
    val borderColor by animateColorAsState(
        targetValue = if (focused && enabled) DzhPrimary else fieldBg,
        label = "dzhFieldBorderColor",
    )
    val hasValue = value.isNotEmpty()
    val labelOffset by animateDpAsState(
        targetValue = if (hasValue) (-8).dp else 0.dp,
        label = "dzhFieldLabelOffset",
    )
    val labelScale by animateFloatAsState(
        targetValue = if (hasValue) 10f / 17f else 1f,
        label = "dzhFieldLabelScale",
    )
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            color = ink,
            fontWeight = FontWeight.Normal,
        ),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        interactionSource = interaction,
        cursorBrush = SolidColor(DzhPrimary),
        modifier = modifier,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(fieldBg)
                    .border(borderWidth, borderColor, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                start = 16.dp,
                                end = if (trailingIcon == null) 16.dp else 0.dp,
                                top = 16.dp,
                                bottom = 16.dp,
                            ),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = label,
                            fontSize = 17.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Medium,
                            color = placeholder,
                            modifier = Modifier.graphicsLayer {
                                translationY = labelOffset.toPx()
                                scaleX = labelScale
                                scaleY = labelScale
                                transformOrigin = TransformOrigin(0f, 0f)
                            },
                        )
                        Box(
                            modifier = Modifier
                                .graphicsLayer { translationY = if (hasValue) 8.dp.toPx() else 0f }
                                .padding(top = if (hasValue) 2.dp else 0.dp),
                        ) {
                            innerTextField()
                        }
                    }
                    trailingIcon?.invoke()
                }
            }
        },
    )
}

@Composable
private fun DzhPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "dzhPrimaryButtonScale",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) DzhPrimary else DzhPrimary.copy(alpha = 0.38f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
                Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Text(
                text = text,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ProfileMenuGroup(
    cardBg: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PROFILE_RADIUS_DP.dp))
            .background(cardBg),
        content = content,
    )
}

@Composable
private fun DzhMenuRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    ink: Color,
    muted: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .pressOverlay(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = muted.copy(alpha = 0.55f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 岱宗 pressHighlight：按压时盖一层 onSurface 7% 遮罩，松手渐退。 */
@Composable
private fun Modifier.pressOverlay(
    onClick: () -> Unit,
    enabled: Boolean = true,
): Modifier {
    val dark = LocalIsDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(if (pressed) 120 else 320),
        label = "profilePressOverlay",
    )
    val tint = if (dark) Color.White else Color.Black
    return this
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
        .drawWithContent {
            drawContent()
            if (alpha > 0f) {
                drawRect(tint.copy(alpha = 0.07f * alpha))
            }
        }
}

@Composable
private fun DzhSubPage(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val pageBg = if (dark) DarkPageBg else LightPageBg
    val ink = if (dark) Color(0xFFF2F2F2) else Color.Black
    val navigationSpace = LocalFloatingNavSpace.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .verticalScroll(rememberScrollState())
            .padding(bottom = navigationSpace + 24.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 8.dp)
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = ink,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = title,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = ink,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(PROFILE_GAP_DP.dp),
            content = content,
        )
    }
}

@Composable
private fun SubSectionTitle(text: String) {
    val muted = if (LocalIsDarkTheme.current) DarkMuted else LightMuted
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = muted,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
    )
}

@Composable
private fun DzhInfoCard(title: String, body: String) {
    val dark = LocalIsDarkTheme.current
    val cardBg = if (dark) DarkCardBg else LightCardBg
    val ink = if (dark) Color(0xFFF2F2F2) else Color.Black
    val muted = if (dark) DarkMuted else LightMuted
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PROFILE_RADIUS_DP.dp))
            .background(cardBg)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Bold,
            color = ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = body,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = muted,
        )
    }
}

@Composable
private fun TipsPage(onBack: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val cardBg = if (dark) DarkCardBg else LightCardBg
    DzhSubPage(title = "小贴士与常见问题", onBack = onBack) {
        SubSectionTitle("常用功能")
        DzhInfoCard(
            title = "按住或点一下悬浮球",
            body = "点悬浮球，底部导航会原位变成输入栏，可以直接问课表、成绩、空教室、通知公告；输入栏上滑还能展开完整对话。",
        )
        DzhInfoCard(
            title = "登录后自动导入课表",
            body = "在「我的」用学号和统一认证密码登录，登录成功后会把本学期课表自动导入课表页；之后课表、成绩和空教室共用这个账号。",
        )
        DzhInfoCard(
            title = "通知公告和待办",
            body = "在「学堂 → 通知公告」查看学校公告；通知里提到要办的事会汇总到待办，不用自己逐条记。",
        )
        DzhInfoCard(
            title = "空教室怎么查",
            body = "在「学堂 → 空教室」选择楼栋、楼层、日期和节次，查看对应时段的一教至四教空教室。",
        )

        SubSectionTitle("外观与桌面")
        DzhInfoCard(
            title = "主题和壁纸",
            body = "点「我的」右上角设置 → 外观，可以切系统/浅色/深色主题，也能给全局或单个页面设置壁纸。",
        )
        DzhInfoCard(
            title = "桌面小组件",
            body = "在「全部设置 → 桌面小组件」可以把一键热水、考试倒计时、下一节课、课表等小组件放到手机桌面。",
        )
        DzhInfoCard(
            title = "小游戏",
            body = "小游戏页有合成华农 2048、跳一跳、五子棋等，打开即玩，最高分会保存在本机。",
        )
    }
}

@Composable
private fun FeedbackCenterPage(
    onBack: () -> Unit,
    onWriteFeedback: () -> Unit,
    onOpenTips: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val cardBg = if (dark) DarkCardBg else LightCardBg
    val ink = if (dark) Color(0xFFF2F2F2) else Color.Black
    val muted = if (dark) DarkMuted else LightMuted
    DzhSubPage(title = "反馈中心", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PROFILE_RADIUS_DP.dp))
                .background(cardBg)
                .padding(20.dp),
        ) {
            Text(
                text = "提反馈",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = ink,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "不用登录，写下遇到的问题、建议或新点子，写好后再选微信、QQ、邮件等任意方式发给小U团队。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = muted,
            )
            Spacer(Modifier.height(18.dp))
            DzhPrimaryButton(text = "写反馈", onClick = onWriteFeedback)
            Spacer(Modifier.height(12.dp))
            Text(
                text = "反馈内容由你手动发送，不会读取账号密码等隐私信息。",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = muted.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
        ProfileMenuGroup(cardBg = cardBg) {
            DzhMenuRow(
                icon = Icons.Filled.Lightbulb,
                tint = TintOrange,
                title = "小贴士与常见问题",
                subtitle = "冷门功能和常见问题",
                ink = ink,
                muted = muted,
                onClick = onOpenTips,
            )
        }
    }
}
