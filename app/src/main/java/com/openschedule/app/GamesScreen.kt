package com.openschedule.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import com.openschedule.core.ui.CardZoomHost
import com.openschedule.core.ui.CardZoomOrigins
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouInk
import com.openschedule.core.ui.ZoomFace
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.openschedule.app.games.G2048Dir
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.games.G2048Snapshot
import com.openschedule.app.games.G2048TileKind
import com.openschedule.app.games.G2048UiTile
import com.openschedule.app.games.G2048_UNDO_LIMIT
import com.openschedule.app.games.g2048ApplyMove
import com.openschedule.app.games.g2048Move
import com.openschedule.app.games.g2048NewGame
import com.openschedule.app.games.g2048NextTiles
import com.openschedule.app.games.g2048SfxEvents
import com.openschedule.app.games.g2048TraceMove
import com.openschedule.app.games.resolveG2048Swipe
import com.openschedule.app.hop.HopScreen
import com.openschedule.app.hop.rememberHopLandmarks
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity

internal fun gamePrefs(context: Context): SharedPreferences =
    context.getSharedPreferences("xiaou_games", Context.MODE_PRIVATE)

/** 小U 小游戏：离线可玩，记录只存本机，不接广告、不联网、不占额外资源。 */
@Composable
internal fun GamesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        com.openschedule.app.hop.GameSound.init(context)
        com.openschedule.app.hop.GameSound.prepare()
    }
    var game by rememberSaveable { mutableStateOf("") }
    val playingGame = game.isNotEmpty() && game != "minigames"
    val exitGuard = rememberDoubleBackExitState(game)
    BackHandler(game.isNotEmpty()) {
        if (playingGame) exitGuard.back { game = if (game == "mall/hop") "minigames" else "" } else game = ""
    }
    // 小游戏页滚动位置放到内层 CardZoomHost 外面，进出单个游戏返回时不丢滚动位置/不闪回顶部。
    val hubScroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        CardZoomHost(
            targetState = game,
            stateKey = { it },
            depthOf = { if (it.isEmpty()) 0 else 1 },
            modifier = Modifier.fillMaxSize(),
            pageBackground = MaterialTheme.colorScheme.background,
        ) { currentGame ->
            when (currentGame) {
                "hop" -> HopScreen(onBack = { game = "" }, landmarkImages = rememberHopLandmarks(LocalContext.current))
                "mall/hop" -> HopScreen(onBack = { game = "minigames" }, landmarkImages = rememberHopLandmarks(LocalContext.current))
                "2048" -> Game2048(onBack = { game = "" })
                "slide" -> SlidingPuzzleGame(onBack = { game = "" })
                "sokoban" -> SokobanGame(onBack = { game = "" })
                "minesweeper" -> MinesweeperGame(onBack = { game = "" })
                "tic" -> TicTacToeGame(onBack = { game = "" })
                "gomoku" -> GomokuGameScreen(onBack = { game = "" })
                "xiangqi" -> XiangqiGameScreen(onBack = { game = "" })
                "go" -> GoGameScreen(onBack = { game = "" })
                "memory" -> MemoryGame(onBack = { game = "" })
                "reaction" -> ReactionGame(onBack = { game = "" })
                "minigames" -> MinigameHall(onBack = { game = "" }, onOpenOfficial = { id -> game = if (id == "hop") "mall/hop" else id })
                "drop2026" -> NewYearGameScreen(onBack = { game = "" })
                else -> GamesHub(onBack = onBack, open = { game = it }, scroll = hubScroll)
            }
        }
        DoubleBackExitHint(
            visible = exitGuard.showHint,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 168.dp),
        )
    }
}

private data class GameItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val color: Color,
    val record: String,
)

@Composable
private fun GamesHub(onBack: () -> Unit, open: (String) -> Unit, scroll: ScrollState) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val arcade = listOf(
        GameItem(
            "minigames", "小游戏商城", "官方模板 · 作者作品", Icons.Rounded.Extension, Color(0xFF0EA5E9),
            "跳一跳模板 · 作者入驻",
        ),
        GameItem(
            "hop", "跳一跳", "华农地标 · 蓄力起跳", Icons.Rounded.EmojiEvents, Color(0xFF1E8FD8),
            prefs.getInt("hop_best", 0).takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过",
        ),
        GameItem(
            "slide", "数字华容道", "3×3 / 4×4 滑块拼图", Icons.Rounded.Dashboard, Color(0xFF7C3AED),
            prefs.getInt("best_slide3", 0).takeIf { it > 0 }?.let { "3×3 最少 $it 步" } ?: "还没玩过",
        ),
        GameItem(
            "sokoban", "推箱子", "经典仓库益智关卡", Icons.Rounded.Widgets, Color(0xFFEA580C),
            prefs.getInt("sokoban_cleared", 0).takeIf { it > 0 }?.let { "已通关 $it 关" } ?: "还没玩过",
        ),
        GameItem(
            "minesweeper", "扫雷", "8×8 / 10×10 · 首格安全", Icons.Rounded.BugReport, Color(0xFF0F766E),
            prefs.getInt("best_minesweeper", 0).takeIf { it > 0 }?.let { "最快 $it 秒" } ?: "还没玩过",
        ),
        GameItem(
            "memory", "记忆翻牌", "校园 emoji 配对", Icons.Rounded.Style, Color(0xFFDB2777),
            prefs.getInt("best_memory", 0).takeIf { it > 0 }?.let { "最少 $it 步" } ?: "还没玩过",
        ),
        GameItem(
            "reaction", "反应挑战", "看准变绿立刻点", Icons.Rounded.Bolt, Color(0xFF16A34A),
            prefs.getInt("best_reaction", 0).takeIf { it > 0 }?.let { "最快 $it ms" } ?: "还没玩过",
        ),
    )
    val boards = listOf(
        GameItem(
            "gomoku", "五子棋", "15 路 · 人机 / 双人", Icons.Rounded.BlurOn, Color(0xFF0D9488),
            prefs.getInt("gomoku_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "还没玩过",
        ),
        GameItem(
            "go", "围棋", "9 路 · 人机 / 双人", Icons.Rounded.Circle, Color(0xFF4F46E5),
            prefs.getInt("go_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "中国规则",
        ),
        GameItem(
            "xiangqi", "中国象棋", "人机 / 双人同屏", Icons.Rounded.SportsEsports, Color(0xFFB91C1C),
            prefs.getInt("xiangqi_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "红先黑后",
        ),
        GameItem(
            "tic", "井字棋", "人机 / 双人三连", Icons.Rounded.Apps, Color(0xFFC2410C),
            prefs.getInt("tic_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "还没玩过",
        ),
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll)
            .padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CampusTitle("小游戏", onBack, trailing = { GameSoundHubToggle() })
        // 元旦限定：点掉 2026（内置 H5 小游戏，15 秒一局）
        val drop2026Best = prefs.getInt("minigame_best_${com.openschedule.app.games.MinigameStore.DROP2026_ID}", 0)
        GameFeatureCard(
            title = "点掉 2026",
            subtitle = "元旦限定 · 15 秒一局",
            icon = Icons.Rounded.Celebration,
            color = Color(0xFFE11D48),
            record = drop2026Best.takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过 · 点开就开局",
            onClick = { open("drop2026") },
        )
        // 2048 主推大卡：岱宗盒子游戏合集同款整卡彩色渐变 + 右下角放大水印图标
        val best2048 = prefs.getInt("best_2048", 0)
        GameFeatureCard(
            title = "合成华农",
            subtitle = "2048 · 华农风物",
            icon = Icons.Rounded.GridView,
            color = Color(0xFFD97706),
            record = best2048.takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过 · 点开就开局",
            onClick = { open("2048") },
        )
        arcade.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { item ->
                    GameColorCard(item, Modifier.weight(1f)) { open(item.id) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "棋类对弈",
            fontSize = 20.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 2.dp),
        )
        boards.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { item ->
                    GameColorCard(item, Modifier.weight(1f)) { open(item.id) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal fun gameCardTop(color: Color, dark: Boolean): Color =
    lerp(color, Color.White, if (dark) 0.08f else 0.16f)

internal fun gameCardBottom(color: Color, dark: Boolean): Color =
    lerp(color, Color.Black, if (dark) 0.32f else 0.18f)

@Composable
internal fun rememberGameCardPress(interaction: MutableInteractionSource) = animateFloatAsState(
    targetValue = if (interaction.collectIsPressedAsState().value) 0.96f else 1f,
    animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
    label = "gameCardPress",
)

@Composable
private fun GameFeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    record: String,
    onClick: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(26.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val top = gameCardTop(color, dark)
    val bottom = gameCardBottom(color, dark)
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val cornerPx = with(density) { 26.dp.toPx() }
    val zoomKey = "game_feature:$title"
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 136.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .graphicsLayer {
                scaleX = press.value
                scaleY = press.value
                alpha = if (CardZoomOrigins.hiddenKey == zoomKey) 0f else 1f
            }
            .shadow(
                5.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.08f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.26f else 0.12f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, color, bottom)))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = "打开$title",
                onClick = {
                    bounds?.let { bounds ->
                        val contentWidth = with(density) { bounds.width.toDp() }
                        val contentHeight = with(density) { bounds.height.toDp() }
                        CardZoomOrigins.arm(
                            bounds, cornerPx, 0.02f,
                            face = ZoomFace { m ->
                                GameFeatureFaceBox(icon, title, subtitle, record, top, color, bottom, contentWidth, contentHeight, m)
                            },
                            key = zoomKey,
                        )
                    }
                    onClick()
                },
            ),
    ) {
        GameFeatureCardContent(icon, title, subtitle, record)
    }
}

@Composable
private fun BoxScope.GameFeatureCardContent(icon: ImageVector, title: String, subtitle: String, record: String) {
    Icon(
        icon,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.18f),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .offset(x = 20.dp, y = 18.dp)
            .size(124.dp),
    )
    Row(
        Modifier.fillMaxWidth().padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(25.dp), tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.86f))
            Spacer(Modifier.height(2.dp))
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(
                record,
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White.copy(alpha = 0.20f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), tint = Color.White.copy(alpha = 0.88f))
    }
}

/** 转场自绘卡面：渐变材质铺满窗口，文字和图标固定按原卡尺寸排在左上。 */
@Composable
private fun GameFeatureFaceBox(
    icon: ImageVector,
    title: String,
    subtitle: String,
    record: String,
    top: Color,
    color: Color,
    bottom: Color,
    contentWidth: Dp,
    contentHeight: Dp,
    modifier: Modifier,
) {
    Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, color, bottom)))) {
        Box(
            Modifier
                .width(contentWidth.coerceAtLeast(1.dp))
                .height(contentHeight.coerceAtLeast(1.dp)),
        ) {
            GameFeatureCardContent(icon, title, subtitle, record)
        }
    }
}

@Composable
private fun GameColorCard(item: GameItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val top = gameCardTop(item.color, dark)
    val bottom = gameCardBottom(item.color, dark)
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val cornerPx = with(density) { 22.dp.toPx() }
    val zoomKey = "game_card:${item.id}"
    Box(
        modifier = modifier
            .height(148.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .graphicsLayer {
                scaleX = press.value
                scaleY = press.value
                alpha = if (CardZoomOrigins.hiddenKey == zoomKey) 0f else 1f
            }
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.20f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.10f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, item.color, bottom)))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = "打开${item.title}",
                onClick = {
                    bounds?.let { bounds ->
                        val contentWidth = with(density) { bounds.width.toDp() }
                        val contentHeight = with(density) { bounds.height.toDp() }
                        CardZoomOrigins.arm(
                            bounds, cornerPx, 0.02f,
                            face = ZoomFace { m ->
                                GameColorFaceBox(item, top, bottom, contentWidth, contentHeight, m)
                            },
                            key = zoomKey,
                        )
                    }
                    onClick()
                },
            ),
    ) {
        GameColorCardContent(item)
    }
}

@Composable
private fun BoxScope.GameColorCardContent(item: GameItem) {
    Icon(
        item.icon,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.16f),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .offset(x = 16.dp, y = 14.dp)
            .size(94.dp),
    )
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.icon, null, Modifier.size(20.dp), tint = Color.White)
        }
        Spacer(Modifier.weight(1f))
        Text(
            item.title,
            fontSize = 17.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.1).sp,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            item.subtitle,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = Color.White.copy(alpha = 0.84f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            item.record,
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(Color.White.copy(alpha = 0.19f))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 转场自绘卡面：渐变材质铺满窗口，内容固定按原卡尺寸排在左上。 */
@Composable
private fun GameColorFaceBox(
    item: GameItem,
    top: Color,
    bottom: Color,
    contentWidth: Dp,
    contentHeight: Dp,
    modifier: Modifier,
) {
    Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, item.color, bottom)))) {
        Box(
            Modifier
                .width(contentWidth.coerceAtLeast(1.dp))
                .height(contentHeight.coerceAtLeast(1.dp)),
        ) {
            GameColorCardContent(item)
        }
    }
}

@Composable
internal fun GameShell(title: String, onBack: () -> Unit, subtitle: String = "", trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CampusTitle(title, onBack, trailing = {
            trailing()
            GameSoundToggleButton()
        })
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        content()
    }
}

/** 小游戏音效总开关（全局）：所有原生小游戏和玩家 H5 小游戏共用同一个静音状态，记在本机。 */
@Composable
internal fun GameSoundToggleButton(modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val haptics = rememberGameHaptics()
    val on = GameSound.enabled
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                GameSound.toggle()
                haptics.tick()
                if (GameSound.enabled) GameSound.play(Sfx.POP, 0.6f)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (on) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
            contentDescription = if (on) "关闭小游戏声音" else "打开小游戏声音",
            tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.62f),
        )
    }
}

/** 游戏大厅顶部的全局音效开关，带文字，一眼看出现在是不是静音。 */
@Composable
private fun GameSoundHubToggle() {
    val haptics = rememberGameHaptics()
    val on = GameSound.enabled
    TextButton(onClick = {
        GameSound.toggle()
        haptics.tick()
        if (GameSound.enabled) GameSound.play(Sfx.POP, 0.6f)
    }) {
        Icon(
            if (on) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(if (on) "全部音效开" else "全部静音", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/* ---------------- 合成华农 2048（音效/动效对齐岱宗 GPA 2048） ---------------- */

private const val G2048_SLIDE_MS = 110
private val G2048_GAP = 8.dp
private val G2048_DRAG_THRESHOLD = 24.dp

// 合成华农牌面：由浅到深的蓝灰单色阶，起始牌保留清晰色块，不接近纯白
private fun tileColor(v: Int): Color = when (v) {
    0 -> Color(0xFFEEF1F5)
    2 -> Color(0xFFC9D9EC)
    4 -> Color(0xFFB9CCE5)
    8 -> Color(0xFFA7BEDA)
    16 -> Color(0xFF93AECF)
    32 -> Color(0xFF7E9EC3)
    64 -> Color(0xFF688DB6)
    128 -> Color(0xFF547DA9)
    256 -> Color(0xFF436C98)
    512 -> Color(0xFF355C86)
    1024 -> Color(0xFF284C72)
    2048 -> Color(0xFF1D3C5D)
    else -> Color(0xFF12263D)
}

private fun hzauTileLabel(v: Int): String = when (v) {
    2 -> "种子"
    4 -> "嫩芽"
    8 -> "叶片"
    16 -> "幼苗"
    32 -> "稻穗"
    64 -> "银杏"
    128 -> "图书馆"
    256 -> "西大门"
    512 -> "主楼"
    1024 -> "校训石"
    else -> "华中农业大学"
}

private val TILE_CROP_FILES = listOf("seed.png", "sprout.png", "leaf.png", "seedling.png", "rice.png", "ginkgo.png")

private fun hzauTileCrop(v: Int): Int? = when (v) {
    2 -> 0
    4 -> 1
    8 -> 2
    16 -> 3
    32 -> 4
    64 -> 5
    else -> null
}

private fun hzauTileLandmark(v: Int): Int? = when (v) {
    128 -> 0
    512 -> 2
    1024 -> 5
    else -> null
}

@Composable
private fun Game2048(onBack: () -> Unit) {
    val context = LocalContext.current
    var showBoard by remember { mutableStateOf(false) }
    val uid = remember { GameCloud.uid(context) }
    if (showBoard) {
        LeaderboardPage(GameCloud.GAME_2048, "合成华农", uid, onBack = { showBoard = false })
        return
    }
    val landmarks = rememberHopLandmarks(context)
    val haptics = rememberGameHaptics()
    val crops = remember {
        TILE_CROP_FILES.mapNotNull { name ->
            runCatching {
                context.assets.open("tiles/$name").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    val gate = remember {
        runCatching { context.assets.open("tiles/gate.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
    }
    val prefs = remember { gamePrefs(context) }

    var nextId by remember { mutableStateOf(0L) }
    var stamp by remember { mutableIntStateOf(0) }
    fun tilesOf(board: List<Int>, kind: G2048TileKind): List<G2048UiTile> =
        board.mapIndexedNotNull { i, v -> if (v > 0) G2048UiTile(nextId++, v, i, kind, stamp) else null }

    var state by remember { mutableStateOf(g2048NewGame()) }
    var tiles by remember { mutableStateOf(tilesOf(state.board, G2048TileKind.SPAWN)) }
    var history by remember { mutableStateOf(listOf<G2048Snapshot>()) }
    var undoLeft by remember { mutableIntStateOf(G2048_UNDO_LIMIT) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_2048", 0)) }
    var lastGain by remember { mutableIntStateOf(0) }
    var gainStamp by remember { mutableIntStateOf(0) }
    var winDismissed by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var boardResult by remember { mutableStateOf<GamesApi.SubmitResult?>(null) }
    var askNick by remember { mutableStateOf(false) }

    // 只在整局结束时报榜；失败静默，不打扰玩家。够前 100 且还没设过昵称才问一次
    LaunchedEffect(state.isOver) {
        boardResult = null
        if (state.isOver && state.score > 0 && GameCloud.enabled) {
            val nick = GameCloud.nick(context).ifBlank { "匿名玩家" }
            val res = withContext(Dispatchers.IO) { GamesApi.submitScore(GameCloud.GAME_2048, uid, nick, state.score).getOrNull() }
            boardResult = res
            if (res != null && res.top100 && GameCloud.nick(context).isBlank()) askNick = true
        }
    }

    // 合并时被吃掉的那块当影子垫底滑到目标格，滑到位就撤掉
    LaunchedEffect(stamp) {
        delay(G2048_SLIDE_MS + 40L)
        if (tiles.any { it.kind == G2048TileKind.GHOST }) tiles = tiles.filter { it.kind != G2048TileKind.GHOST }
    }

    fun restart() {
        stamp++
        state = g2048NewGame()
        tiles = tilesOf(state.board, G2048TileKind.SPAWN)
        history = emptyList()
        undoLeft = G2048_UNDO_LIMIT
        winDismissed = false
        lastGain = 0
    }

    fun undo() {
        val snap = history.lastOrNull() ?: return
        if (undoLeft <= 0) return
        stamp++
        history = history.dropLast(1)
        state = snap.state
        tiles = snap.tiles.map { it.copy(kind = G2048TileKind.STILL, stamp = stamp) }
        undoLeft--
        lastGain = 0
        if (!snap.state.hasWon) winDismissed = false
    }

    val move: (G2048Dir) -> Unit = move@{ dir ->
        val before = state
        if (before.isOver) return@move
        val res = g2048Move(before.board, dir)
        // 无效滑动直接 return：不发声、不震动（与 GPA 2048 一致）
        if (!res.moved) return@move
        val trace = g2048TraceMove(before.board, dir)
        val after = g2048ApplyMove(before, dir, Random.Default)
        stamp++
        val live = tiles.filter { it.kind != G2048TileKind.GHOST }
        val (next, id) = g2048NextTiles(live, res.board, after.board, trace, stamp, nextId)
        nextId = id
        history = (history + G2048Snapshot(before, live)).takeLast(G2048_UNDO_LIMIT)
        state = after
        tiles = next
        if (res.gained > 0) {
            lastGain = res.gained
            gainStamp++
            haptics.tick()
        }
        // 有合并只「啵」一次（按最高合并档变调）；只是滑动就「沙沙」一下
        val topMerge = next.filter { it.kind == G2048TileKind.MERGED }.maxOfOrNull { it.value }
        g2048SfxEvents(before, after, topMerge).forEach { ev -> GameSound.play(Sfx.valueOf(ev.sfx), ev.volume, ev.rate) }
        if (after.isOver) haptics.error()
        if (after.hasWon && !before.hasWon) haptics.success()
        if (after.score > best) {
            best = after.score
            prefs.edit().putInt("best_2048", best).apply()
        }
    }
    val latestMove by rememberUpdatedState(move)
    val inProgress = state.score > 0 && !state.isOver

    GameShell("合成华农 2048", onBack, if (state.hasWon) "已合成「华中农业大学」" else "从种子一路合成到华中农业大学",
        trailing = {
            if (GameCloud.enabled) TextButton({ showBoard = true }) { Text("排行榜") }
            TextButton({ if (inProgress) confirmRestart = true else restart() }) { Text("新开一局") }
        }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                StatChip("得分", state.score.toString(), Modifier.fillMaxWidth())
                // 加分飘字：每次合成从得分卡右上角向上冒 18dp 再淡出，650ms
                if (lastGain > 0) {
                    val anim = remember(gainStamp) { Animatable(0f) }
                    LaunchedEffect(gainStamp) { anim.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
                    Text(
                        "+$lastGain",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 6.dp).graphicsLayer {
                            translationY = -18.dp.toPx() * anim.value
                            alpha = 1f - anim.value
                        },
                    )
                }
            }
            StatChip("最高", best.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("滑动合并相同风物", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { undo() }, enabled = undoLeft > 0 && history.isNotEmpty()) {
                Text("撤销 $undoLeft", fontSize = 13.sp)
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(Color(0xFFE4EAF2))
                .pointerInput(Unit) {
                    // 超过 24dp 拖动中就立刻响应、不等抬手；一次手势只触发一次
                    val threshold = G2048_DRAG_THRESHOLD.toPx()
                    var dx = 0f
                    var dy = 0f
                    var fired = false
                    detectDragGestures(
                        onDragStart = { dx = 0f; dy = 0f; fired = false },
                        onDrag = { change, amount ->
                            change.consume()
                            dx += amount.x
                            dy += amount.y
                            if (!fired) {
                                resolveG2048Swipe(dx, dy, threshold)?.let { dir ->
                                    fired = true
                                    latestMove(dir)
                                }
                            }
                        },
                    )
                },
        ) {
            val density = LocalDensity.current
            val gapPx = with(density) { G2048_GAP.roundToPx() }
            val cellPx = ((constraints.maxWidth - gapPx * 5) / 4f).roundToInt().coerceAtLeast(1)
            val cellDp = with(density) { cellPx.toDp() }
            for (i in 0 until 16) {
                val r = i / 4
                val c = i % 4
                Box(
                    Modifier
                        .offset { IntOffset(gapPx + c * (cellPx + gapPx), gapPx + r * (cellPx + gapPx)) }
                        .size(cellDp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tileColor(0)),
                )
            }
            // 影子先画，压在留下来的那块下面
            tiles.sortedBy { if (it.kind == G2048TileKind.GHOST) 0 else 1 }.forEach { tile ->
                key(tile.id) { Tile2048View(tile, cellDp, cellPx, gapPx, crops, landmarks, gate) }
            }
            val overAnim = remember { Animatable(0f) }
            LaunchedEffect(state.isOver) { overAnim.animateTo(if (state.isOver) 1f else 0f, tween(220)) }
            if (state.isOver || overAnim.value > 0f) {
                val overlayColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                val overlayInk = MaterialTheme.colorScheme.onSurface
                Box(Modifier.fillMaxSize().graphicsLayer {
                    alpha = overAnim.value
                    scaleX = 0.92f + 0.08f * overAnim.value
                    scaleY = 0.92f + 0.08f * overAnim.value
                }.background(overlayColor), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("没有可合并的风物了", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = overlayInk)
                        if (boardResult != null) {
                            val r = boardResult!!
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (r.improved) "全服第 ${r.rank} 名" else "历史最佳 ${r.best} 分 · 全服第 ${r.rank} 名",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button({ restart() }) { Text("再来一局") }
                        if (GameCloud.enabled) TextButton({ showBoard = true }) { Text("查看排行榜") }
                    }
                }
            } else if (state.hasWon && !winDismissed) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("已合成「华中农业大学」", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton({ winDismissed = true }) { Text("继续玩") }
                            Button({ restart() }) { Text("重新开始") }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton({ move(G2048Dir.LEFT) }) { Text("← 左", fontSize = 16.sp) }
            TextButton({ move(G2048Dir.UP) }) { Text("↑ 上", fontSize = 16.sp) }
            TextButton({ move(G2048Dir.DOWN) }) { Text("↓ 下", fontSize = 16.sp) }
            TextButton({ move(G2048Dir.RIGHT) }) { Text("右 →", fontSize = 16.sp) }
        }
    }
    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text("重新开始？") },
            text = { Text("本局 ${state.score} 分还没结束，重开会清零。") },
            confirmButton = { TextButton({ confirmRestart = false; restart() }) { Text("重开") } },
            dismissButton = { TextButton({ confirmRestart = false }) { Text("继续") } },
        )
    }
    if (askNick) {
        NickDialog(
            current = "",
            onDismiss = { askNick = false },
            onSave = { name ->
                askNick = false
                GameCloud.setNick(context, name)
                val scoreNow = state.score
                scope.launch {
                    val res = withContext(Dispatchers.IO) { GamesApi.submitScore(GameCloud.GAME_2048, uid, name, scoreNow).getOrNull() }
                    if (res != null) boardResult = res
                }
            },
        )
    }
}

@Composable
private fun Tile2048View(
    tile: G2048UiTile,
    cell: Dp,
    cellPx: Int,
    gapPx: Int,
    crops: List<ImageBitmap>,
    landmarks: List<ImageBitmap>,
    gate: ImageBitmap?,
) {
    val r = tile.index / 4
    val c = tile.index % 4
    val target = IntOffset(gapPx + c * (cellPx + gapPx), gapPx + r * (cellPx + gapPx))
    val pos by animateIntOffsetAsState(target, tween(G2048_SLIDE_MS, easing = FastOutSlowInEasing), label = "tile2048")
    val scale = remember { Animatable(if (tile.kind == G2048TileKind.SPAWN) 0f else 1f) }
    LaunchedEffect(tile.stamp, tile.kind) {
        when (tile.kind) {
            G2048TileKind.SPAWN -> {
                // 先等旧方块滑完（110ms）再从 0 弹到 1
                delay(G2048_SLIDE_MS.toLong())
                scale.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
            }
            G2048TileKind.MERGED -> {
                // 滑动快到位时先弹到 1.14 倍再回落——「合成的时候动一下」
                delay(G2048_SLIDE_MS - 20L)
                scale.animateTo(1.14f, tween(80))
                scale.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
            }
            // 连滑太快时上一段弹跳/冒出还没播完就被打断，直接归位，别卡在半大不小
            else -> scale.snapTo(1f)
        }
    }
    val v = tile.value
    Box(
        Modifier
            .offset { pos }
            .size(cell)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(RoundedCornerShape(12.dp))
            .background(tileColor(v)),
        contentAlignment = Alignment.Center,
    ) {
        val crop = hzauTileCrop(v)?.takeIf { it < crops.size }
        val landmark = hzauTileLandmark(v)?.takeIf { it < landmarks.size }
        when {
            (v == 256 || v >= 2048) && gate != null -> Image(
                bitmap = gate,
                contentDescription = hzauTileLabel(v),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(if (v == 256) 8.dp else 6.dp),
            )
            crop != null -> Image(
                bitmap = crops[crop],
                contentDescription = hzauTileLabel(v),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(
                    when (crop) { 0 -> 18.dp; 1 -> 12.dp; 2 -> 6.dp; 3 -> 8.dp; else -> 6.dp },
                ),
            )
            landmark != null -> Image(
                bitmap = landmarks[landmark],
                contentDescription = hzauTileLabel(v),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            v >= 2048 -> Icon(
                imageVector = Icons.Rounded.School,
                contentDescription = hzauTileLabel(v),
                tint = Color.White,
                modifier = Modifier.size(58.dp),
            )
        }
    }
}

@Composable
internal fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Text(value, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* ---------------- 记忆翻牌 ---------------- */

private data class MemCard(val emoji: String, val matched: Boolean = false, val flipped: Boolean = false)

private val MEM_EMOJIS = listOf("📚", "📝", "🎓", "☕", "🚲", "🏀", "🧪", "🌱")

private fun newMemoryDeck(): List<MemCard> = (MEM_EMOJIS + MEM_EMOJIS).shuffled().map { MemCard(it) }

@Composable
private fun MemoryGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val haptics = rememberGameHaptics()
    val prefs = remember { gamePrefs(context) }
    var deck by remember { mutableStateOf(newMemoryDeck()) }
    var open by remember { mutableStateOf<List<Int>>(emptyList()) }
    var moves by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_memory", 0)) }
    val won = deck.all { it.matched }
    LaunchedEffect(started, won) {
        while (started && !won) { delay(1000); seconds++ }
    }
    LaunchedEffect(open) {
        if (open.size == 2) {
            val (a, b) = open
            delay(650)
            val match = deck[a].emoji == deck[b].emoji
            if (match) {
                GameSound.play(Sfx.COIN, 0.55f)
                haptics.tick()
            } else {
                GameSound.play(Sfx.TICK, 0.25f, 0.8f)
            }
            deck = deck.mapIndexed { i, c ->
                when {
                    i == a || i == b -> c.copy(matched = match, flipped = match)
                    else -> c
                }
            }
            open = emptyList()
        }
    }
    LaunchedEffect(won) {
        if (won && moves > 0 && (best == 0 || moves < best)) {
            best = moves
            prefs.edit().putInt("best_memory", best).apply()
        }
        if (won) {
            GameSound.play(Sfx.TADA, 0.8f)
            haptics.success()
        }
    }
    GameShell("记忆翻牌", onBack, "翻开两张相同图案就配对，步数越少越好",
        trailing = { TextButton({
            deck = newMemoryDeck(); open = emptyList(); moves = 0; seconds = 0; started = false
        }) { Text("重开") } }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("步数", moves.toString(), Modifier.weight(1f))
            StatChip("用时", "${seconds}s", Modifier.weight(1f))
            StatChip("最少", if (best > 0) "${best}步" else "-", Modifier.weight(1f))
        }
        if (won) {
            Surface(shape = RoundedCornerShape(16.dp), color = if (dark) Color(0xFF203044) else Color(0xFFEAF3FF)) {
                Text("全部配对完成！用了 $moves 步、$seconds 秒。", Modifier.fillMaxWidth().padding(12.dp), color = if (dark) Color(0xFFB9D8FF) else XiaouInk, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until 4) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in 0 until 4) {
                        val index = r * 4 + c
                        val card = deck[index]
                        val shown = card.matched || card.flipped || index in open
                        Surface(
                            onClick = {
                                if (!won && index !in open && open.size < 2 && !card.matched) {
                                    if (!started) started = true
                                    val next = open + index
                                    open = next
                                    GameSound.play(Sfx.TICK, 0.4f)
                                    haptics.lowTick()
                                    if (next.size == 2) moves++
                                }
                            },
                            modifier = Modifier.weight(1f).aspectRatio(0.86f),
                            shape = RoundedCornerShape(16.dp),
                            color = when {
                                card.matched -> if (dark) Color(0xFF223247) else Color(0xFFE3EEFB)
                                shown -> if (dark) Color(0xFF1B2029) else Color.White
                                else -> if (dark) Color(0xFF2A3749) else Color(0xFFB9CBE0)
                            },
                            border = BorderStroke(1.dp, if (shown) {
                                if (dark) Color(0xFF355178) else Color(0xFFD3DFEE)
                            } else Color.Transparent),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (shown) Text(card.emoji, fontSize = 30.sp)
                                else Icon(Icons.Rounded.Style, null, tint = if (dark) Color(0xFFB9D8FF).copy(alpha = 0.78f) else Color(0xFF1F3B63).copy(alpha = 0.68f), modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- 反应挑战 ---------------- */

@Composable
private fun ReactionGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberGameHaptics()
    val prefs = remember { gamePrefs(context) }
    var phase by remember { mutableStateOf("idle") } // idle, wait, go, early, done
    var readyAt by remember { mutableLongStateOf(0L) }
    var result by remember { mutableIntStateOf(0) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_reaction", 0)) }
    LaunchedEffect(phase) {
        if (phase == "wait") {
            delay(Random.nextLong(1500, 4500))
            if (phase == "wait") {
                readyAt = SystemClock.elapsedRealtime()
                phase = "go"
                GameSound.play(Sfx.CHIME, 0.75f)
                haptics.tick()
            }
        }
    }
    val tap: () -> Unit = {
        when (phase) {
            "idle", "early", "done" -> {
                result = 0
                phase = "wait"
                GameSound.play(Sfx.TICK, 0.4f)
                haptics.lowTick()
            }
            "wait" -> {
                phase = "early"
                GameSound.play(Sfx.SAD_TROMBONE, 0.55f)
                haptics.error()
            }
            "go" -> {
                result = (SystemClock.elapsedRealtime() - readyAt).toInt().coerceAtLeast(1)
                haptics.tick()
                if (best == 0 || result < best) {
                    best = result
                    prefs.edit().putInt("best_reaction", best).apply()
                    GameSound.play(Sfx.COIN, 0.7f)
                    haptics.success()
                } else {
                    GameSound.play(Sfx.POP, 0.65f)
                }
                phase = "done"
            }
        }
    }
    GameShell("反应挑战", onBack, "") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("最快", if (best > 0) "${best}ms" else "-", Modifier.weight(1f))
            StatChip("本次", if (result > 0) "${result}ms" else "-", Modifier.weight(1f))
        }
        Box(
            Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(0.9f).clip(RoundedCornerShape(24.dp))
                .background(
                    when (phase) {
                        "go" -> Brush.linearGradient(listOf(Color(0xFF34C759), Color(0xFF15803D)))
                        "wait" -> Brush.linearGradient(listOf(Color(0xFF4C5A6D), Color(0xFF2E3845)))
                        "early" -> Brush.linearGradient(listOf(Color(0xFFE05245), Color(0xFFA82E24)))
                        else -> Brush.linearGradient(listOf(Color(0xFF8A94A3), Color(0xFF606A78)))
                    },
                ).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "反应区", onClick = tap),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                Icon(when (phase) { "go" -> Icons.Rounded.TouchApp; "wait" -> Icons.Rounded.HourglassTop; "early" -> Icons.Rounded.Warning; else -> Icons.Rounded.Bolt }, null, tint = Color.White, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    when (phase) {
                        "wait" -> "等它变绿…"
                        "go" -> "现在点！"
                        "early" -> "抢跑了，点一下重来"
                        "done" -> "$result ms · 点一下再来"
                        else -> "点一下开始"
                    },
                    color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}
