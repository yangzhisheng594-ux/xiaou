package com.openschedule.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.TransformOrigin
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
import kotlin.math.sin
import kotlin.math.PI
import kotlin.math.roundToInt
import com.openschedule.core.ui.CardZoomHost
import com.openschedule.core.ui.CardZoomOrigins
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouInk
import com.openschedule.core.ui.ZoomFace
import com.openschedule.core.ui.liquidGlassFill
import com.openschedule.core.ui.luminousGlassHalo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.openschedule.app.games.G2048Dir
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.games.G2048Snapshot
import com.openschedule.app.games.G2048TileKind
import com.openschedule.app.games.G2048UiTile
import com.openschedule.app.games.G2048_UNDO_LIMIT
import com.openschedule.R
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
        if (playingGame) exitGuard.back { game = if (game.startsWith("mall/")) "minigames" else "" } else game = ""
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
                "minigames" -> MinigameHall(onBack = { game = "" }, onOpenOfficial = { id ->
                    game = when (id) {
                        "hop" -> "mall/hop"
                        "drop2026" -> "mall/drop2026"
                        else -> id
                    }
                })
                "drop2026" -> NewYearGameScreen(onBack = { game = "" })
                "mall/drop2026" -> NewYearGameScreen(onBack = { game = "minigames" })
                else -> GamesHub(onBack = onBack, open = { game = it }, scroll = hubScroll)
            }
        }
        DoubleBackExitHint(
            visible = exitGuard.showHint,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 168.dp),
        )
    }
}

internal data class GameItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val art: GameArt,
    val color: Color,
    val record: String,
)

internal fun hopGameItem(prefs: android.content.SharedPreferences): GameItem = GameItem(
    "hop", "跳一跳", "华农地标 · 蓄力起跳", GameArt.HOP, Color(0xFF1E8FD8),
    prefs.getInt("hop_best", 0).takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过",
)

internal fun drop2026Record(prefs: android.content.SharedPreferences): String =
    prefs.getInt("minigame_best_${com.openschedule.app.games.MinigameStore.DROP2026_ID}", 0)
        .takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过 · 点开就开局"

@Composable
private fun GamesHub(onBack: () -> Unit, open: (String) -> Unit, scroll: ScrollState) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val arcade = listOf(
        GameItem(
            "minigames", "小游戏商城", "官方模板 · 作者作品", GameArt.MALL, Color(0xFF2F6FEF),
            "跳一跳模板",
        ),
        hopGameItem(prefs),
        GameItem(
            "slide", "数字华容道", "3×3 / 4×4 滑块拼图", GameArt.SLIDE, Color(0xFF7C3AED),
            prefs.getInt("best_slide3", 0).takeIf { it > 0 }?.let { "3×3 最少 $it 步" } ?: "还没玩过",
        ),
        GameItem(
            "sokoban", "推箱子", "经典仓库益智关卡", GameArt.SOKOBAN, Color(0xFFEA580C),
            prefs.getInt("sokoban_cleared", 0).takeIf { it > 0 }?.let { "已通关 $it 关" } ?: "还没玩过",
        ),
        GameItem(
            "minesweeper", "扫雷", "8×8 / 10×10 · 首格安全", GameArt.MINES, Color(0xFF0F766E),
            prefs.getInt("best_minesweeper", 0).takeIf { it > 0 }?.let { "最快 $it 秒" } ?: "还没玩过",
        ),
        GameItem(
            "memory", "记忆翻牌", "大学学科 + 自定义题库 · 三档难度", GameArt.MEMORY, Color(0xFF2F6FD6),
            prefs.getInt("best_memory_organic_normal", 0).takeIf { it > 0 }?.let { "最少 $it 步" } ?: "还没玩过",
        ),
        GameItem(
            "reaction", "反应挑战", "看准变绿立刻点", GameArt.REACTION, Color(0xFF16A34A),
            prefs.getInt("best_reaction", 0).takeIf { it > 0 }?.let { "最快 $it ms" } ?: "还没玩过",
        ),
    )
    val boards = listOf(
        GameItem(
            "gomoku", "五子棋", "15 路 · 人机 / 双人", GameArt.GOMOKU, Color(0xFF0D9488),
            prefs.getInt("gomoku_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "还没玩过",
        ),
        GameItem(
            "go", "围棋", "9 路 · 人机 / 双人", GameArt.GO, Color(0xFF4F46E5),
            prefs.getInt("go_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "中国规则",
        ),
        GameItem(
            "xiangqi", "中国象棋", "人机 / 双人同屏", GameArt.XIANGQI, Color(0xFFB91C1C),
            prefs.getInt("xiangqi_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "红先黑后",
        ),
        GameItem(
            "tic", "井字棋", "人机 / 双人三连", GameArt.TIC, Color(0xFFC2410C),
            prefs.getInt("tic_wins", 0).takeIf { it > 0 }?.let { "人机胜 $it 局" } ?: "还没玩过",
        ),
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll)
            .padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CampusTitle("小游戏", onBack, trailing = { GameSoundHubToggle() })
        // 元旦限定：点掉挂科（内置 H5 像素空战小游戏，约 2 分钟打到 2027）
        GameFadeIn(0, Modifier.fillMaxWidth()) {
            GameFeatureCard(
                title = "点掉挂科",
                subtitle = "像素空战 · 2 分钟打到 2027",
                art = GameArt.DROP2026,
                color = Color(0xFFE11D48),
                record = drop2026Record(prefs),
                onClick = { open("drop2026") },
            )
        }
        // 2048 主推大卡：整卡彩色渐变 + 右下角游戏专属图标
        val best2048 = prefs.getInt("best_2048", 0)
        GameFadeIn(1, Modifier.fillMaxWidth()) {
            GameFeatureCard(
                title = "合成华农",
                subtitle = "2048 · 华农风物",
                art = GameArt.HZAU2048,
                color = Color(0xFFD97706),
                record = best2048.takeIf { it > 0 }?.let { "最高 $it 分" } ?: "还没玩过 · 点开就开局",
                onClick = { open("2048") },
            )
        }
        arcade.chunked(2).forEachIndexed { rowIndex, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { colIndex, item ->
                    GameFadeIn(2 + rowIndex * 2 + colIndex, Modifier.weight(1f)) {
                        GameColorCard(item, Modifier.fillMaxWidth()) { open(item.id) }
                    }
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
        boards.chunked(2).forEachIndexed { rowIndex, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { colIndex, item ->
                    GameFadeIn(2 + arcade.size + rowIndex * 2 + colIndex, Modifier.weight(1f)) {
                        GameColorCard(item, Modifier.fillMaxWidth()) { open(item.id) }
                    }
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
internal fun GameFeatureCard(
    title: String,
    subtitle: String,
    art: GameArt,
    color: Color,
    record: String,
    onClick: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(26.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val pressFade = rememberCardPressFade(interaction)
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
                alpha = if (CardZoomOrigins.hiddenKey == zoomKey) 0f else pressFade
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
                                GameFeatureFaceBox(art, title, subtitle, record, top, color, bottom, contentWidth, contentHeight, m)
                            },
                            key = zoomKey,
                        )
                    }
                    onClick()
                },
            ),
    ) {
        GameFeatureCardContent(art, title, subtitle, record)
    }
}

@Composable
private fun BoxScope.GameFeatureCardContent(art: GameArt, title: String, subtitle: String, record: String) {
    Column(
        Modifier.fillMaxWidth().padding(start = 18.dp, top = 18.dp, end = 96.dp, bottom = 18.dp),
    ) {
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp)) {
        GameAppIcon(art, size = 62.dp)
    }
}

/** 转场自绘卡面：渐变材质铺满窗口，文字和图标固定按原卡尺寸排在左上。 */
@Composable
private fun GameFeatureFaceBox(
    art: GameArt,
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
            GameFeatureCardContent(art, title, subtitle, record)
        }
    }
}

@Composable
internal fun GameColorCard(item: GameItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val pressFade = rememberCardPressFade(interaction)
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
                alpha = if (CardZoomOrigins.hiddenKey == zoomKey) 0f else pressFade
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
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Text(
            item.title,
            fontSize = 18.sp,
            lineHeight = 22.sp,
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
        Spacer(Modifier.weight(1f))
        Text(
            item.record,
            Modifier
                .padding(end = 40.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color.White.copy(alpha = 0.19f))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp)) {
        GameAppIcon(item.art, size = 44.dp)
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
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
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
    com.openschedule.core.ui.DzhzGlassIconButton(
        icon = if (on) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
        contentDescription = if (on) "关闭小游戏声音" else "打开小游戏声音",
        onClick = {
            GameSound.toggle()
            haptics.tick()
            if (GameSound.enabled) GameSound.play(Sfx.POP, 0.6f)
        },
        modifier = modifier,
        iconSize = (size * 0.58f).coerceIn(18.dp, 24.dp),
        iconTint = if (on) Color(0xFF2F7CF6) else Color(0xFF9CA3AF),
    )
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
    if (showBoard) {
        LeaderboardPage(GameCloud.GAME_2048, "合成华农", uid, localBest = best, onBack = { showBoard = false })
        return
    }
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

private enum class MemRole { EMOJI, EXPR, TERM, DESC }

private data class MemFace(val text: String, val role: MemRole)

private data class MemPair(val a: MemFace, val b: MemFace)

private data class MemTheme(
    val id: String,
    val label: String,
    val accent: Color,
    val emojis: List<String>? = null,
    val pairs: List<MemPair> = emptyList(),
)

private data class MemCard(val pair: Int, val face: MemFace, val matched: Boolean = false, val flipped: Boolean = false)

private fun memExprPair(expr: String, name: String) = MemPair(MemFace(expr, MemRole.EXPR), MemFace(name, MemRole.TERM))

private fun memDescPair(term: String, desc: String) = MemPair(MemFace(term, MemRole.TERM), MemFace(desc, MemRole.DESC))

private fun memBankFace(text: String) = MemFace(text, if (text.length <= 6) MemRole.TERM else MemRole.DESC)

private fun MemoryBankPack.toMemTheme() = MemTheme(
    id = id,
    label = name,
    accent = Color(accentArgb),
    pairs = pairs.map { (a, b) -> MemPair(memBankFace(a), memBankFace(b)) },
)

private val MEM_THEMES = listOf(
    MemTheme(
        id = "organic",
        label = "有机化学",
        accent = Color(0xFFCC6438),
        pairs = listOf(
            memExprPair("C6H12O6", "葡萄糖"),
            memExprPair("C2H5OH", "乙醇"),
            memExprPair("C6H6", "苯环"),
            memExprPair("CH3COOH", "乙酸"),
            memExprPair("CH3COCH3", "丙酮"),
            memExprPair("HCHO", "甲醛"),
            memExprPair("CH3CHO", "乙醛"),
            memExprPair("C6H5OH", "苯酚"),
            memExprPair("C6H5CH3", "甲苯"),
            memExprPair("C2H5OC2H5", "乙醚"),
            memExprPair("C3H5(OH)3", "甘油"),
            memExprPair("HOOCCOOH", "草酸"),
            memExprPair("C6H5NH2", "苯胺"),
            memExprPair("C6H5NO2", "硝基苯"),
            memExprPair("C6H5COOH", "苯甲酸"),
            memExprPair("CH3COOC2H5", "乙酸乙酯"),
        ),
    ),
    MemTheme(
        id = "inorganic",
        label = "无机化学",
        accent = Color(0xFF2A82A8),
        pairs = listOf(
            memExprPair("KMnO4", "高锰酸钾"),
            memExprPair("K2Cr2O7", "重铬酸钾"),
            memExprPair("HClO4", "高氯酸"),
            memExprPair("H2O2", "过氧化氢"),
            memExprPair("Na2S2O3", "硫代硫酸钠"),
            memExprPair("[Cu(NH3)4]2+", "四氨合铜离子"),
            memExprPair("[Co(NH3)6]3+", "六氨合钴离子"),
            memExprPair("[Fe(CN)6]4−", "亚铁氰根"),
            memExprPair("[Fe(CN)6]3−", "铁氰根"),
            memExprPair("NH4+", "铵根"),
            memExprPair("SO4²−", "硫酸根"),
            memExprPair("CO3²−", "碳酸根"),
            memExprPair("PO4³−", "磷酸根"),
            memExprPair("NO3−", "硝酸根"),
            memExprPair("FeCl3", "氯化铁"),
            memExprPair("Al(OH)3", "氢氧化铝"),
        ),
    ),
    MemTheme(
        id = "biology",
        label = "生物",
        accent = Color(0xFFBC7E22),
        pairs = listOf(
            memDescPair("TCA循环", "线粒体基质"),
            memDescPair("卡尔文循环", "叶绿体基质"),
            memDescPair("泛素降解", "蛋白酶体"),
            memDescPair("光反应", "类囊体膜"),
            memDescPair("PCR变性", "94℃解链"),
            memDescPair("mRNA剪接", "剪接体"),
            memDescPair("ATP合酶", "氧化磷酸化"),
            memDescPair("限制酶", "回文序列"),
            memDescPair("Cas9", "RNA引导切割"),
            memDescPair("端粒酶", "逆转录延伸"),
            memDescPair("细胞凋亡", "程序性死亡"),
            memDescPair("糖酵解", "细胞质基质"),
        ),
    ),
    MemTheme(
        id = "physics",
        label = "物理",
        accent = Color(0xFF5962C6),
        pairs = listOf(
            memExprPair("∇·E = ρ/ε₀", "高斯定理"),
            memExprPair("∮B·dl = μ₀I", "安培环路定理"),
            memExprPair("L = Iω", "角动量"),
            memExprPair("η = 1 − Tc/Th", "卡诺效率"),
            memExprPair("ΔxΔp ≥ ħ/2", "不确定性原理"),
            memExprPair("γ = 1/√(1−v²/c²)", "洛伦兹因子"),
            memExprPair("iħ ∂ψ/∂t = Ĥψ", "薛定谔方程"),
            memExprPair("ΔS孤立 ≥ 0", "熵增原理"),
            memExprPair("f' = f(v±vo)/(v∓vs)", "多普勒效应"),
            memExprPair("dW = p dV", "体积功"),
            memExprPair("a = −ω²x", "简谐振动"),
            memExprPair("Ek = hν − W", "光电效应"),
        ),
    ),
    MemTheme(
        id = "math",
        label = "数学",
        accent = Color(0xFFB35793),
        pairs = listOf(
            memExprPair("∮f(z)dz = 2πiΣRes", "留数定理"),
            memExprPair("rank(A)+nullity(A)=n", "秩-零化度"),
            memExprPair("∮Pdx+Qdy = ∬(Qx−Py)dA", "格林公式"),
            memExprPair("e^(iπ) + 1 = 0", "欧拉恒等式"),
            memExprPair("lim(1+1/n)^n = e", "重要极限"),
            memExprPair("∫₀^∞ e^(−x²) dx = √π/2", "高斯积分"),
            memExprPair("Av = λv", "特征值"),
            memExprPair("P(A∩B) = P(A)P(B)", "事件独立"),
            memExprPair("|⟨u,v⟩| ≤ ‖u‖‖v‖", "柯西不等式"),
            memExprPair("∇f = λ∇g", "拉格朗日乘数"),
            memExprPair("∮F·dr = ∬(∇×F)·dS", "斯托克斯公式"),
            memExprPair("独立同分布 → 正态", "中心极限定理"),
        ),
    ),
    MemTheme(
        id = "computer",
        label = "计算机",
        accent = Color(0xFF3F78A8),
        pairs = listOf(
            memDescPair("Dijkstra", "非负权最短路"),
            memDescPair("动态规划", "重叠子问题"),
            memDescPair("TCP三次握手", "建立连接"),
            memDescPair("虚拟内存", "分页映射"),
            memDescPair("红黑树", "近似平衡树"),
            memDescPair("缓存局部性", "时空局部性"),
            memDescPair("死锁", "循环等待资源"),
            memDescPair("NP完全问题", "可归约可验证"),
            memDescPair("哈希表", "O(1) 查找"),
            memDescPair("BFS", "队列逐层遍历"),
            memDescPair("CAP定理", "三者不可兼得"),
            memDescPair("LRU缓存", "最近最少使用"),
        ),
    ),
)

private enum class MemDifficulty(val id: String, val label: String, val pairs: Int) {
    EASY("easy", "低难度", 4),
    NORMAL("normal", "中等难度", 8),
    HARD("hard", "高难度", 12),
}

private fun memoryBestKey(themeId: String, difficultyId: String): String =
    "best_memory_${themeId}_${if (difficultyId == MemDifficulty.EASY.id) "easy_v2" else difficultyId}"

private data class MemoryRound(val deck: List<MemCard>, val pairs: List<MemPair>)

private fun memoryLowFace(pair: MemPair): MemFace {
    fun rank(face: MemFace) = when (face.role) {
        MemRole.TERM, MemRole.EMOJI -> 2
        else -> 1
    }
    val ra = rank(pair.a)
    val rb = rank(pair.b)
    if (ra != rb) return if (ra > rb) pair.a else pair.b
    val aCjk = pair.a.text.count { it.code in 0x4E00..0x9FFF }
    val bCjk = pair.b.text.count { it.code in 0x4E00..0x9FFF }
    return if (aCjk > bCjk) pair.a else pair.b
}

private fun buildMemoryRound(theme: MemTheme, difficulty: MemDifficulty): MemoryRound {
    val deck = ArrayList<MemCard>(24)
    val emojis = theme.emojis
    if (emojis != null) {
        emojis.forEachIndexed { i, emoji ->
            val face = MemFace(emoji, MemRole.EMOJI)
            deck += MemCard(i, face)
            deck += MemCard(i, face)
        }
        return MemoryRound(deck.shuffled(), emptyList())
    }
    val chosen = theme.pairs.shuffled().take(difficulty.pairs)
    chosen.forEachIndexed { i, p ->
        if (difficulty == MemDifficulty.EASY) {
            // 低难度：4 对 8 张，只配中文名，不考化学式辨认
            val face = memoryLowFace(p)
            deck += MemCard(i, face)
            deck += MemCard(i, face)
        } else {
            deck += MemCard(i, p.a)
            deck += MemCard(i, p.b)
        }
    }
    return MemoryRound(deck.shuffled(), chosen)
}

private fun memoryPairSummary(round: MemoryRound, pairId: Int): String? {
    val pair = round.pairs.getOrNull(pairId) ?: return null
    return "${pair.a.text} · ${pair.b.text}"
}

/** 8 对以内：步数不超过 对数+2 为 3 星，不超过 对数+6 为 2 星。 */
private fun memoryStars(moves: Int, pairs: Int): Int = when {
    moves <= pairs + 2 -> 3
    moves <= pairs + 6 -> 2
    else -> 1
}

private val MemBlue = Color(0xFF2F6FD6)
private val MemBlueCard = Color(0xFF4E88DB)
private val MemBlueLight = Color(0xFF86B4F1)
private val MemMatched = Color(0xFFF1F6FF)
private val MemGold = Color(0xFFE8C27A)
private val MemStar = Color(0xFFF0B94A)

@Composable
private fun MemoryGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val haptics = rememberGameHaptics()
    val prefs = remember { gamePrefs(context) }
    val scope = rememberCoroutineScope()
    var packs by remember { mutableStateOf(MemoryBankStore.load(context)) }
    val allThemes = remember(packs) { MEM_THEMES + packs.map { it.toMemTheme() } }
    var themeId by rememberSaveable { mutableStateOf(MEM_THEMES.first().id) }
    val theme = allThemes.firstOrNull { it.id == themeId } ?: MEM_THEMES.first()
    var difficultyId by rememberSaveable { mutableStateOf(MemDifficulty.EASY.id) }
    val difficulty = MemDifficulty.entries.firstOrNull { it.id == difficultyId } ?: MemDifficulty.EASY
    var roundData by remember { mutableStateOf(buildMemoryRound(theme, difficulty)) }
    val deck = roundData.deck
    var open by remember { mutableStateOf<List<Int>>(emptyList()) }
    var round by remember { mutableIntStateOf(0) }
    var moves by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var lastMatched by remember { mutableStateOf<String?>(null) }
    var best by remember { mutableIntStateOf(prefs.getInt(memoryBestKey(theme.id, difficulty.id), 0)) }
    var showBankSheet by remember { mutableStateOf(false) }
    var bankBusy by remember { mutableStateOf(false) }
    var bankMessage by remember { mutableStateOf<String?>(null) }
    val won = deck.isNotEmpty() && deck.all { it.matched }
    val earnedStars = if (won) memoryStars(moves, deck.size / 2) else 0
    val restart: () -> Unit = {
        roundData = buildMemoryRound(theme, difficulty); open = emptyList(); moves = 0; seconds = 0; started = false; lastMatched = null; round++
    }
    val switchTheme: (MemTheme) -> Unit = { next ->
        themeId = next.id
        roundData = buildMemoryRound(next, difficulty)
        open = emptyList(); moves = 0; seconds = 0; started = false; lastMatched = null
        best = prefs.getInt(memoryBestKey(next.id, difficulty.id), 0)
        round++
    }
    val switchDifficulty: (MemDifficulty) -> Unit = { next ->
        difficultyId = next.id
        roundData = buildMemoryRound(theme, next)
        open = emptyList(); moves = 0; seconds = 0; started = false; lastMatched = null
        best = prefs.getInt(memoryBestKey(theme.id, next.id), 0)
        round++
    }
    val applyUpdated: (List<MemoryBankPack>, MemoryBankPack) -> Unit = { next, pack ->
        packs = next
        showBankSheet = false
        switchTheme(pack.toMemTheme())
    }
    val localPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val existing = packs
            scope.launch {
                bankBusy = true
                bankMessage = null
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        } ?: uri.lastPathSegment
                        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.reader(Charsets.UTF_8).use { MemoryBankStore.readLimited(it) }
                        } ?: throw IllegalArgumentException("无法读取这个文件")
                        val pack = MemoryBankStore.fromLocal(existing, fileName, raw)
                        val next = MemoryBankStore.merge(existing, pack)
                        MemoryBankStore.save(context, next)
                        next to pack
                    }
                }
                bankBusy = false
                result.onSuccess { (next, pack) -> applyUpdated(next, pack) }
                    .onFailure { bankMessage = it.message ?: "导入失败，请检查题库格式" }
            }
        }
    }
    val subscribe: (String) -> Unit = { rawUrl ->
        val url = rawUrl.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            bankMessage = "链接需以 http:// 或 https:// 开头"
        } else {
            val existing = packs
            scope.launch {
                bankBusy = true
                bankMessage = null
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val raw = MemoryBankStore.fetch(url)
                        val pack = MemoryBankStore.fromOnline(existing, url, raw)
                        val next = MemoryBankStore.merge(existing, pack)
                        MemoryBankStore.save(context, next)
                        next to pack
                    }
                }
                bankBusy = false
                result.onSuccess { (next, pack) -> applyUpdated(next, pack) }
                    .onFailure { bankMessage = "订阅失败：${it.message ?: "请检查链接和题库格式"}" }
            }
        }
    }
    val deletePack: (MemoryBankPack) -> Unit = { pack ->
        val next = packs.filterNot { it.id == pack.id }
        MemoryBankStore.save(context, next)
        packs = next
        if (themeId == pack.id) switchTheme(MEM_THEMES.first())
    }
    val savePasted: (String, String, String) -> Unit = { name, frontText, backText ->
        val existing = packs
        scope.launch {
            bankBusy = true
            bankMessage = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pack = MemoryBankStore.fromPasted(existing, name, frontText, backText)
                    val next = MemoryBankStore.merge(existing, pack)
                    MemoryBankStore.save(context, next)
                    next to pack
                }
            }
            bankBusy = false
            result.onSuccess { (next, pack) -> applyUpdated(next, pack) }
                .onFailure { bankMessage = it.message ?: "保存失败，请检查两列内容" }
        }
    }
    LaunchedEffect(started, won) {
        while (started && !won) { delay(1000); seconds++ }
    }
    LaunchedEffect(open) {
        if (open.size == 2) {
            val (a, b) = open
            val pairId = deck[a].pair
            val match = pairId == deck[b].pair
            // 配对快判；错配多停一会儿，给足记忆时间
            delay(if (match) 260 else 850)
            if (match) {
                GameSound.play(Sfx.COIN, 0.55f)
                haptics.tick()
                lastMatched = if (difficulty == MemDifficulty.EASY) {
                    roundData.pairs.getOrNull(pairId)?.let { memoryLowFace(it).text }
                } else {
                    memoryPairSummary(roundData, pairId)
                }
            } else {
                GameSound.play(Sfx.TICK, 0.25f, 0.8f)
            }
            roundData = roundData.copy(deck = roundData.deck.mapIndexed { i, c ->
                when {
                    i == a || i == b -> c.copy(matched = match, flipped = match)
                    else -> c
                }
            })
            open = emptyList()
        }
    }
    LaunchedEffect(won) {
        if (won && moves > 0 && (best == 0 || moves < best)) {
            best = moves
            prefs.edit().putInt(memoryBestKey(theme.id, difficulty.id), best).apply()
        }
        if (won) {
            GameSound.play(Sfx.TADA, 0.8f)
            haptics.success()
        }
    }
    GameShell("记忆翻牌", onBack, "",
        trailing = { TextButton(onClick = restart) {
            Text("重开", color = MemBlue, fontWeight = FontWeight.SemiBold)
        } }) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            allThemes.forEach { item ->
                val selected = item.id == theme.id
                Surface(
                    onClick = { if (!selected) switchTheme(item) },
                    shape = RoundedCornerShape(50),
                    color = if (selected) item.accent else if (dark) Color(0xFF1B2638) else Color.White,
                    border = BorderStroke(1.dp, if (selected) item.accent else if (dark) Color(0xFF2C3E5A) else Color(0xFFDCE6F5)),
                    shadowElevation = if (selected) 0.dp else 1.dp,
                ) {
                    Text(
                        item.label,
                        Modifier.widthIn(max = 140.dp).padding(horizontal = 13.dp, vertical = 7.dp),
                        color = if (selected) Color.White else if (dark) Color(0xFFBBD8FF) else Color(0xFF42566F),
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                onClick = { bankMessage = null; showBankSheet = true },
                shape = RoundedCornerShape(50),
                color = if (dark) Color(0xFF1B2638) else Color.White,
                border = BorderStroke(1.dp, if (dark) Color(0xFF2C3E5A) else Color(0xFFC9D9F3)),
                shadowElevation = 1.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = if (dark) Color(0xFFBBD8FF) else MemBlue, modifier = Modifier.size(15.dp))
                    Text("题库", color = if (dark) Color(0xFFBBD8FF) else MemBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MemDifficulty.entries.forEach { item ->
                val selected = item.id == difficulty.id
                Surface(
                    onClick = { if (!selected) switchDifficulty(item) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MemBlue else if (dark) Color(0xFF1B2638) else Color.White,
                    border = BorderStroke(1.dp, if (selected) MemBlue else if (dark) Color(0xFF2C3E5A) else Color(0xFFDCE6F5)),
                    shadowElevation = if (selected) 0.dp else 1.dp,
                ) {
                    Text(
                        item.label,
                        Modifier.padding(vertical = 8.dp),
                        color = if (selected) Color.White else if (dark) Color(0xFFBBD8FF) else Color(0xFF42566F),
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            when (difficulty) {
                MemDifficulty.EASY -> "低难度：4 对 8 张，中文名同面配对"
                MemDifficulty.NORMAL -> "中等难度：正面 ↔ 背面对照"
                MemDifficulty.HARD -> "高难度：12 对，24 张牌"
            },
            fontSize = 11.sp,
            color = if (dark) Color(0xFF9DB7DA) else Color(0xFF74839B),
            modifier = Modifier.padding(start = 4.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("步数", moves.toString(), Modifier.weight(1f))
            StatChip("用时", "${seconds}s", Modifier.weight(1f))
            StatChip("最少", if (best > 0) "${best}步" else "-", Modifier.weight(1f))
        }
        if (won) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (dark) Color(0xFF1C2D4A) else lerp(Color.White, theme.accent, 0.07f),
                border = BorderStroke(1.dp, if (dark) Color(0xFF2E4B7A) else theme.accent.copy(alpha = 0.28f)),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemoryStarRow(earnedStars)
                    Column(Modifier.weight(1f)) {
                        Text(
                            "全部配对完成",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = if (dark) Color(0xFFBBD8FF) else lerp(theme.accent, Color.Black, 0.22f),
                        )
                        Text(
                            "$moves 步 · ${seconds} 秒",
                            fontSize = 11.sp,
                            color = if (dark) Color(0xFF9DB7DA) else Color(0xFF74839B),
                        )
                    }
                    Button(
                        onClick = restart,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = Color.White),
                    ) { Text("再来一局", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        } else {
            lastMatched?.let { summary ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (dark) Color(0xFF1C2D4A) else lerp(Color.White, theme.accent, 0.08f),
                    border = BorderStroke(1.dp, if (dark) Color(0xFF2E4B7A) else theme.accent.copy(alpha = 0.24f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text("已配对", fontSize = 11.sp, color = if (dark) Color(0xFF9DB7DA) else Color(0xFF74839B))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            summary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (dark) Color(0xFFBBD8FF) else Color(0xFF22406E),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        key(round, theme.id) {
            val cardCount = deck.size
            val columns = 4
            val rows = (cardCount + columns - 1) / columns
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in 0 until columns) {
                            val index = r * columns + c
                            if (index < cardCount) {
                                val card = deck[index]
                                MemoryCardFace(
                                    index = index,
                                    face = card.face,
                                    accent = theme.accent,
                                    matched = card.matched,
                                    open = card.flipped || index in open,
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
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
    if (showBankSheet) {
        MemoryBankSheet(
            packs = packs,
            busy = bankBusy,
            message = bankMessage,
            onDismiss = { showBankSheet = false },
            onSavePasted = savePasted,
            onImportLocal = { localPicker.launch(arrayOf("*/*")) },
            onSubscribe = subscribe,
            onRefresh = { pack -> pack.sourceUrl?.let(subscribe) },
            onSelect = { pack -> showBankSheet = false; switchTheme(pack.toMemTheme()) },
            onDelete = deletePack,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryBankSheet(
    packs: List<MemoryBankPack>,
    busy: Boolean,
    message: String?,
    onDismiss: () -> Unit,
    onSavePasted: (String, String, String) -> Unit,
    onImportLocal: () -> Unit,
    onSubscribe: (String) -> Unit,
    onRefresh: (MemoryBankPack) -> Unit,
    onSelect: (MemoryBankPack) -> Unit,
    onDelete: (MemoryBankPack) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var bankName by remember { mutableStateOf("") }
    var frontText by remember { mutableStateOf("") }
    var backText by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<MemoryBankPack?>(null) }
    val frontCount = frontText.lines().count { it.isNotBlank() }
    val backCount = backText.lines().count { it.isNotBlank() }
    val canSavePasted = !busy && frontCount >= 4 && frontCount == backCount
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("记忆题库", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "把两列内容粘进来，行号一一对应，比如左边 100 个化学式、右边 100 个中文名。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let {
                Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(
                value = bankName,
                onValueChange = { bankName = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("题库名称（可选）") },
                placeholder = { Text("如 生物化学 100 题") },
                shape = RoundedCornerShape(14.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = frontText,
                    onValueChange = { frontText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("正面（每行一个）") },
                    placeholder = { Text("CH4\nC2H4\n...") },
                    minLines = 4,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = backText,
                    onValueChange = { backText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("背面（每行一个）") },
                    placeholder = { Text("甲烷\n乙烯\n...") },
                    minLines = 4,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                )
            }
            Text(
                when {
                    frontCount == 0 && backCount == 0 -> "每行一组，至少 4 组；导入后每局随机抽题"
                    frontCount != backCount -> "正面 $frontCount 行，背面 $backCount 行，行数需要一致"
                    else -> "正面 $frontCount 行 · 背面 $backCount 行，一一对应"
                },
                fontSize = 11.sp,
                color = if (frontCount > 0 && frontCount != backCount) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { onSavePasted(bankName, frontText, backText) },
                enabled = canSavePasted,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) "保存中…" else "保存并开始（$frontCount 对）")
            }
            OutlinedButton(
                onClick = onImportLocal,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) { Text("或从文件导入（txt / csv / json）") }
            Text("在线订阅（可选）", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("题库 JSON 链接") },
                placeholder = { Text("https://example.com/bank.json") },
                shape = RoundedCornerShape(14.dp),
            )
            Button(
                onClick = { onSubscribe(url) },
                enabled = !busy && url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("订阅 / 更新")
            }
            Text(
                "文件格式：每行「正面|背面」或「正面,背面」；JSON：{\"name\":\"名称\",\"pairs\":[[\"正面\",\"背面\"]]} 或 {\"front\":[...],\"back\":[...]}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "已有自定义题库",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (packs.isEmpty()) {
                Text("还没有导入或订阅题库", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                packs.forEach { pack ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    pack.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${pack.pairs.size} 对 · ${if (pack.sourceUrl == null) "本地" else "在线"}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { onSelect(pack) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) { Text("使用", fontSize = 12.sp) }
                            if (pack.sourceUrl != null) {
                                TextButton(
                                    onClick = { onRefresh(pack) },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) { Text("更新", fontSize = 12.sp) }
                            }
                            TextButton(
                                onClick = { pendingDelete = pack },
                                enabled = !busy,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) { Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
    pendingDelete?.let { pack ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除「${pack.name}」？") },
            text = { Text("只删除导入的题库，不影响内置学科。") },
            confirmButton = {
                TextButton(onClick = { onDelete(pack); pendingDelete = null }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

/** 结算三星：逐颗弹出，参考 sromku/memory-game 的星级反馈。 */
@Composable
private fun MemoryStarRow(stars: Int) {
    val scales = remember { List(3) { Animatable(1f) } }
    LaunchedEffect(stars) {
        for (i in 0 until 3) {
            if (i < stars) scales[i].snapTo(0.35f) else scales[i].snapTo(1f)
        }
        for (i in 0 until 3) {
            if (i < stars) {
                delay(if (i == 0) 110 else 120)
                scales[i].animateTo(1.22f, tween(150))
                scales[i].animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f))
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        for (i in 0 until 3) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = if (i < stars) MemStar else Color(0xFFD8E5F8),
                modifier = Modifier.size(27.dp).graphicsLayer {
                    scaleX = scales[i].value
                    scaleY = scales[i].value
                },
            )
        }
    }
}

/**
 * 单张牌：纯蓝渐变卡背（无花纹）+ 420ms 翻牌 + 配对起跳/盖勾。
 * emoji 主题保留悬浮呼吸/轻摆，学科主题正面显示公式、名称或功能。
 */
@Composable
private fun RowScope.MemoryCardFace(
    index: Int,
    face: MemFace,
    accent: Color,
    matched: Boolean,
    open: Boolean,
    onClick: () -> Unit,
) {
    val shown = matched || open
    val rotation by animateFloatAsState(
        targetValue = if (shown) 180f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "memCardFlip",
    )
    val idle = rememberInfiniteTransition(label = "memIdle")
    val idlePhase = idle.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2600, easing = LinearEasing)),
        label = "memIdlePhase",
    )
    val phaseOffset = index * 0.17f
    val pop = remember { Animatable(1f) }
    val hop = remember { Animatable(0f) }
    val hopLean = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(matched) {
        if (matched) {
            pop.snapTo(1f)
            pop.animateTo(1.06f, tween(90))
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f))
        } else {
            pop.snapTo(1f)
        }
    }
    LaunchedEffect(matched) {
        if (matched && face.role == MemRole.EMOJI) {
            // 520ms 起跳 + 随机侧倾，落地回正
            hopLean.floatValue = (if (Random.nextBoolean()) 1f else -1f) * (6f + Random.nextFloat() * 8f)
            hop.snapTo(0f)
            hop.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
            hop.snapTo(0f)
        } else {
            hop.snapTo(0f)
        }
    }
    val showFront = rotation > 90f
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier
            .weight(1f)
            .aspectRatio(0.86f)
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 16f * density
                scaleX = pop.value
                scaleY = pop.value
            },
        shape = shape,
        color = Color.Transparent,
        border = when {
            showFront && matched -> BorderStroke(2.dp, accent)
            showFront && open -> BorderStroke(1.5.dp, MemGold)
            showFront -> BorderStroke(1.dp, Color(0xFFE6ECF7))
            else -> BorderStroke(1.dp, Color(0xFF5E8ED8))
        },
        shadowElevation = if (matched) 0.dp else 2.dp,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(
                    when {
                        !showFront -> Brush.verticalGradient(listOf(MemBlueLight, MemBlueCard))
                        matched -> Brush.verticalGradient(
                            listOf(
                                lerp(Color.White, accent, 0.09f),
                                lerp(Color.White, accent, 0.05f),
                            )
                        )
                        else -> Brush.verticalGradient(listOf(Color(0xFFFFFEFA), Color(0xFFFFFAF0)))
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!showFront) {
                // 只留一层极淡顶部光泽，无任何花纹/图案
                Canvas(Modifier.matchParentSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.11f), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.45f,
                        )
                    )
                }
            } else {
                Box(
                    Modifier.fillMaxSize().graphicsLayer { rotationY = 180f },
                    contentAlignment = Alignment.Center,
                ) {
                    if (face.role == MemRole.EMOJI) {
                        // 图标底部柔和落影，让立体图标像站在牌面上
                        Canvas(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 9.dp)
                                .fillMaxWidth(0.50f)
                                .height(14.dp)
                        ) {
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0x244E88DB), Color.Transparent),
                                )
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .graphicsLayer {
                                    val hopP = hop.value
                                    val p = (idlePhase.value + phaseOffset) % 1f
                                    val arc = sin(hopP * PI).toFloat()
                                    if (arc > 0f) {
                                        scaleX = 1f - 0.06f * arc
                                        scaleY = 1f + 0.10f * arc
                                        rotationZ = hopLean.floatValue * arc
                                        translationY = -arc * size.height * 0.20f
                                    } else {
                                        val breath = sin(p * 2f * PI).toFloat()
                                        scaleX = 1f - 0.018f * breath
                                        scaleY = 1f + 0.028f * breath
                                        rotationZ = 2.2f * sin(p * 2f * PI + 1f).toFloat()
                                        translationY = 0f
                                    }
                                    transformOrigin = TransformOrigin(0.5f, 0.82f)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(face.text, fontSize = 32.sp)
                        }
                    } else {
                        Text(
                            text = face.text,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 4.dp),
                            color = if (face.role == MemRole.DESC) Color(0xFF3F526B) else Color(0xFF1E3A60),
                            fontSize = when (face.role) {
                                MemRole.EXPR -> when {
                                    face.text.length <= 4 -> 22.sp
                                    face.text.length <= 6 -> 18.sp
                                    face.text.length <= 9 -> 15.sp
                                    face.text.length <= 14 -> 13.sp
                                    face.text.length <= 24 -> 11.sp
                                    else -> 10.sp
                                }
                                MemRole.TERM -> when {
                                    face.text.length <= 3 -> 21.sp
                                    face.text.length <= 5 -> 17.sp
                                    face.text.length <= 8 -> 14.sp
                                    else -> 12.sp
                                }
                                MemRole.DESC -> when {
                                    face.text.length <= 5 -> 15.sp
                                    face.text.length <= 7 -> 13.sp
                                    face.text.length <= 12 -> 11.sp
                                    else -> 10.sp
                                }
                                MemRole.EMOJI -> 32.sp
                            },
                            fontWeight = if (face.role == MemRole.DESC) FontWeight.Medium else FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (matched) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(18.dp)
                                .background(accent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(11.dp)) {
                                val w = size.width
                                val h = size.height
                                val sw = 1.8.dp.toPx()
                                drawLine(Color.White, Offset(w * 0.12f, h * 0.55f), Offset(w * 0.40f, h * 0.82f), sw, StrokeCap.Round)
                                drawLine(Color.White, Offset(w * 0.40f, h * 0.82f), Offset(w * 0.90f, h * 0.20f), sw, StrokeCap.Round)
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
