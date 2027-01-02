package com.openschedule.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.go.GoAi
import com.openschedule.app.go.GoDifficulty
import com.openschedule.app.go.GoGameState
import com.openschedule.app.go.GoPhase
import com.openschedule.app.go.GoPoint
import com.openschedule.app.go.GoRejection
import com.openschedule.app.go.Stone
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun GoGameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptics = rememberGameHaptics()
    var online by rememberSaveable { mutableStateOf(false) }
    if (online) {
        BoardOnlineScreen(BoardOnlineGame.GO, onBack = { online = false })
        return
    }
    val state = remember { GoGameState(9) }
    var version by remember { mutableIntStateOf(0) }
    var aiMode by rememberSaveable { mutableStateOf(true) }
    var difficultyName by rememberSaveable { mutableStateOf(GoDifficulty.HARD.name) }
    val difficulty = GoDifficulty.entries.firstOrNull { it.name == difficultyName } ?: GoDifficulty.HARD
    var thinking by remember { mutableStateOf(false) }
    var wins by remember { mutableIntStateOf(prefs.getInt("go_wins", 0)) }
    var showRules by remember { mutableStateOf(false) }

    val tick = state.version
    val phase = state.phase
    val turn = state.turn
    val rejection = state.rejection
    val autoPassed = state.autoPassed
    val dead = state.deadStones.toSet()
    val result = state.result
    val winner = state.winner
    val actualWinner = result?.winner ?: winner
    val humanTurn = !aiMode || turn == Stone.BLACK
    val canPlay = phase == GoPhase.PLAYING && !thinking && humanTurn
    val canTapBoard = canPlay || phase == GoPhase.SCORING

    fun reset() {
        state.newGame()
        thinking = false
        version++
    }

    LaunchedEffect(phase, turn, aiMode) {
        if (!aiMode || phase != GoPhase.PLAYING || turn != Stone.WHITE) return@LaunchedEffect
        thinking = true
        try {
            val started = System.nanoTime()
            delay(220)
            val snapshot = state.board.deepCopy()
            val move = withContext(Dispatchers.Default) { GoAi.findMove(snapshot, Stone.WHITE, difficulty = difficulty) }
            waitAiThink(started, 900L)
            if (state.phase == GoPhase.PLAYING && state.turn == Stone.WHITE) {
                val before = state.board.lastMove
                if (move != null) state.tapIntersection(move.x, move.y) else state.pass()
                if (state.board.lastMove != before) {
                    haptics.tick()
                }
                version++
            }
        } finally {
            thinking = false
        }
    }

    LaunchedEffect(phase, actualWinner, aiMode) {
        if (aiMode && phase == GoPhase.FINISHED && actualWinner == Stone.BLACK) {
            wins++
            prefs.edit().putInt("go_wins", wins).apply()
        }
    }

    LaunchedEffect(phase) {
        if (phase == GoPhase.FINISHED) {
            if (state.result != null) {
                GameSound.play(Sfx.TADA, 0.8f)
                haptics.success()
            } else {
                GameSound.play(Sfx.SAD_TROMBONE, 0.65f)
                haptics.error()
            }
        }
    }

    fun sideName(stone: Stone) = when (stone) {
        Stone.BLACK -> "黑"
        Stone.WHITE -> "白"
        Stone.EMPTY -> "空"
    }

    val statusText = when (phase) {
        GoPhase.PLAYING -> when {
            aiMode && thinking -> "小U思考中…"
            autoPassed != null -> "${sideName(autoPassed)}方无处可下，已自动虚手；轮到${sideName(turn)}棋"
            rejection == GoRejection.OCCUPIED -> "这里已经有棋子了"
            rejection == GoRejection.SUICIDE -> "不能下自杀手（落子后整块无气）"
            rejection == GoRejection.KO -> "打劫禁着：不能马上提回刚才那一子"
            aiMode -> if (turn == Stone.BLACK) "轮到你了（黑棋）" else "小U落子中"
            else -> "轮到${sideName(turn)}棋落子"
        }
        GoPhase.SCORING -> "数子阶段：点掉死子，再确认数子"
        GoPhase.FINISHED -> when {
            result != null -> {
                val w = when (result.winner) {
                    Stone.BLACK -> "黑"
                    Stone.WHITE -> "白"
                    Stone.EMPTY -> "和"
                }
                "${w}胜 ${"%.2f".format(result.margin)} 子 · 黑 ${"%.2f".format(result.blackFinal)} / 白 ${"%.2f".format(result.whiteFinal)}"
            }
            winner != null -> "${sideName(winner)}获胜（对方认输）"
            else -> "对局结束"
        }
    }

    val phaseLabel = when (phase) {
        GoPhase.PLAYING -> "对弈"
        GoPhase.SCORING -> "数子"
        GoPhase.FINISHED -> "终局"
    }
    val resultTitle = when {
        result != null -> when (result.winner) {
            Stone.BLACK -> if (aiMode) "你赢了" else "黑方获胜"
            Stone.WHITE -> if (aiMode) "小U 赢了" else "白方获胜"
            Stone.EMPTY -> "和棋"
        }
        winner != null -> when (winner) {
            Stone.BLACK -> if (aiMode) "你赢了" else "黑方获胜"
            Stone.WHITE -> if (aiMode) "小U 赢了" else "白方获胜"
            Stone.EMPTY -> "和棋"
        }
        else -> "对局结束"
    }
    val resultSubtitle = when {
        result != null -> "黑 ${"%.2f".format(result.blackFinal)} 子 · 白 ${"%.2f".format(result.whiteFinal)} 子"
        winner != null -> "对方认输"
        else -> ""
    }
    val openOnline: (() -> Unit)? = if (GameCloud.enabled) ({ online = true }) else null
    val goAccent = Color(0xFF4557DC)

    BoardGameScaffold(
        title = "围棋 · 9 路",
        onBack = onBack,
        accent = goAccent,
        background = Brush.verticalGradient(listOf(Color(0xFFE3ECFF), Color(0xFFF4F7FF), Color(0xFFFFF2E6))),
    ) {
        BoardControlBar(
            aiMode = aiMode,
            online = false,
            accent = goAccent,
            onSelectAi = { if (!aiMode) { aiMode = true; reset() } },
            onSelectLocal = { if (aiMode) { aiMode = false; reset() } },
            onSelectOnline = openOnline,
            onRulesClick = { showRules = true },
            difficultySlot = if (aiMode) {
                {
                    val levels = GoDifficulty.entries
                    BoardDifficultyRow(
                        labels = levels.map { it.label },
                        selectedIndex = levels.indexOf(difficulty),
                        accent = goAccent,
                        onSelect = { index ->
                            val level = levels[index]
                            if (difficulty != level) {
                                difficultyName = level.name
                                reset()
                            }
                        },
                    )
                }
            } else null,
        )
        BoardStatusPanel(
            players = listOf(
                BoardPlayer(
                    title = if (aiMode) "你" else "黑方",
                    badge = "黑",
                    badgeColor = Color(0xFF1F2329),
                    active = phase == GoPhase.PLAYING && !thinking && turn == Stone.BLACK,
                ),
                BoardPlayer(
                    title = if (aiMode) "小U" else "白方",
                    badge = "白",
                    badgeColor = Color.White,
                    badgeTextColor = Color(0xFF1F2329),
                    badgeBorder = Color(0xFFB8C6D9),
                    active = phase == GoPhase.PLAYING && (thinking || turn == Stone.WHITE),
                ),
            ),
            status = statusText,
            stat = if (aiMode) "胜 $wins · $phaseLabel" else phaseLabel,
            accent = goAccent,
            statusColor = when {
                rejection != null && phase == GoPhase.PLAYING -> Color(0xFFC73A32)
                phase == GoPhase.FINISHED -> goAccent
                else -> null
            },
        )
        BoardFrame(
            accent = goAccent,
            rimTop = Color(0xFFC98B46),
            rimBottom = Color(0xFF9F6629),
            fieldTop = Color(0xFFF2D49A),
            fieldBottom = Color(0xFFDCAE68),
        ) {
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(21.dp))
                    .pointerInput(phase, version, canTapBoard) {
                        detectTapGestures { offset ->
                            if (canTapBoard) {
                                val cell = size.width / 9.6f
                                val pad = cell * 0.8f
                                val x = ((offset.x - pad) / cell).roundToInt()
                                val y = ((offset.y - pad) / cell).roundToInt()
                                if (x in 0..8 && y in 0..8) {
                                    val before = state.rejection
                                    state.tapIntersection(x, y)
                                    if (state.rejection != null && state.rejection != before) {
                                        GameSound.play(Sfx.SAD_TROMBONE, 0.4f)
                                        haptics.error()
                                    } else {
                                        // 落子/提子声音由 GoGameState 统一播放，这里只处理数子阶段点死子与触感，避免落子响两声。
                                        if (phase == GoPhase.SCORING) GameSound.play(Sfx.KNOCK, 0.5f)
                                        haptics.tick()
                                    }
                                    version++
                                }
                            }
                        }
                    },
            ) {
                val t = state.version
                val cell = size.width / 9.6f
                val pad = cell * 0.8f
                val lineColor = Color(0xFF5D4220)
                val stroke = 1.1.dp.toPx()
                for (i in 0..8) {
                    val q = pad + i * cell
                    drawLine(lineColor, Offset(pad, q), Offset(pad + 8 * cell, q), strokeWidth = stroke)
                    drawLine(lineColor, Offset(q, pad), Offset(q, pad + 8 * cell), strokeWidth = stroke)
                }
                for ((sx, sy) in listOf(2 to 2, 2 to 6, 4 to 4, 6 to 2, 6 to 6)) {
                    drawCircle(lineColor, radius = cell * 0.08f, center = Offset(pad + sx * cell, pad + sy * cell))
                }
                val last = state.board.lastMove
                for (y in 0..8) for (x in 0..8) {
                    val stone = state.board.stoneAt(x, y)
                    if (stone == Stone.EMPTY) continue
                    val center = Offset(pad + x * cell, pad + y * cell)
                    val radius = cell * 0.44f
                    val brush = if (stone == Stone.BLACK) {
                        Brush.radialGradient(
                            listOf(Color(0xFF5A5A5A), Color(0xFF0E0E0E)),
                            center = center - Offset(radius * 0.3f, radius * 0.3f),
                            radius = radius * 1.6f,
                        )
                    } else {
                        Brush.radialGradient(
                            listOf(Color.White, Color(0xFFCFCFCF)),
                            center = center - Offset(radius * 0.3f, radius * 0.3f),
                            radius = radius * 1.6f,
                        )
                    }
                    drawCircle(brush = brush, radius = radius, center = center)
                    if (last != null && last.x == x && last.y == y) {
                        drawCircle(
                            color = if (stone == Stone.BLACK) Color(0xFF6DAFFD) else Color(0xFFD64545),
                            radius = cell * 0.09f,
                            center = center,
                        )
                    }
                    if (phase == GoPhase.SCORING && dead.contains(GoPoint(x, y))) {
                        val r = radius * 0.62f
                        drawLine(Color(0xFFD64545), Offset(center.x - r, center.y - r), Offset(center.x + r, center.y + r), strokeWidth = cell * 0.12f, cap = StrokeCap.Round)
                        drawLine(Color(0xFFD64545), Offset(center.x - r, center.y + r), Offset(center.x + r, center.y - r), strokeWidth = cell * 0.12f, cap = StrokeCap.Round)
                    }
                }
            }
        }
        when (phase) {
            GoPhase.PLAYING -> BoardActionBar {
                BoardActionButton(
                    "虚手",
                    {
                        state.pass()
                        version++
                        GameSound.play(Sfx.SWISH, 0.45f)
                    },
                    Modifier.weight(1f),
                    accent = goAccent,
                    enabled = canPlay,
                    primary = true,
                )
                BoardActionButton(
                    "悔棋",
                    {
                        val steps = if (!aiMode) 1 else if (turn == Stone.WHITE) 1 else 2
                        repeat(steps) { state.undo() }
                        version++
                        GameSound.play(Sfx.SWISH, 0.4f)
                        haptics.lowTick()
                    },
                    Modifier.weight(1f),
                    enabled = !thinking && state.canUndo(),
                )
                BoardActionButton(
                    "认输",
                    {
                        state.resign(if (aiMode) Stone.BLACK else state.turn)
                        version++
                    },
                    Modifier.weight(1f),
                    enabled = !thinking,
                    danger = true,
                )
                BoardActionButton("重开", { reset() }, Modifier.weight(1f))
            }
            GoPhase.SCORING -> BoardActionBar {
                BoardActionButton(
                    "确认数子",
                    { state.confirmScore(); version++ },
                    Modifier.weight(2f),
                    accent = goAccent,
                    primary = true,
                )
                BoardActionButton("重开", { reset() }, Modifier.weight(1f))
            }
            GoPhase.FINISHED -> Unit
        }
    }
    if (showRules) {
        BoardRulesDialog(
            gameTitle = "围棋",
            rules = listOf(
                "9 路棋盘，黑先白后轮流落子。",
                "气尽提子；不能下自杀手，也不能打劫（全局同形再现）。",
                "双方连续虚手后进入数子阶段；点掉死子再点「确认数子」。",
                "中国规则数子，黑贴 3.75 子，子数多者获胜。",
                "人机对战你执黑先手，小U 执白；终局后可选「再来一盘」或「退出游戏」。",
            ),
            accent = goAccent,
            onDismiss = { showRules = false },
        )
    }
    if (phase == GoPhase.FINISHED && !showRules) {
        BoardResultDialog(
            title = resultTitle,
            subtitle = resultSubtitle,
            accent = goAccent,
            onReplay = { reset() },
            onExit = onBack,
        )
    }
}