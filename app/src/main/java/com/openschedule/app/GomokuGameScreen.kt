package com.openschedule.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.gomoku.GOMOKU_BOARD_SIZE
import com.openschedule.app.gomoku.GOMOKU_EMPTY
import com.openschedule.app.gomoku.GOMOKU_SJTU
import com.openschedule.app.gomoku.GOMOKU_XJTU
import com.openschedule.app.gomoku.GomokuAi
import com.openschedule.app.gomoku.GomokuBoard
import com.openschedule.app.gomoku.GomokuDifficulty
import com.openschedule.app.gomoku.GomokuOutcome
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

@Composable
internal fun GomokuGameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptics = rememberGameHaptics()
    var online by rememberSaveable { mutableStateOf(false) }
    if (online) {
        GomokuOnlineScreen(onBack = { online = false })
        return
    }
    val board = remember { GomokuBoard() }
    var version by remember { mutableIntStateOf(0) }
    var turn by remember { mutableIntStateOf(GOMOKU_XJTU) }
    var outcome by remember { mutableStateOf(GomokuOutcome.ONGOING) }
    var aiMode by rememberSaveable { mutableStateOf(true) }
    var difficultyName by rememberSaveable { mutableStateOf(GomokuDifficulty.HARD.name) }
    val difficulty = GomokuDifficulty.entries.firstOrNull { it.name == difficultyName } ?: GomokuDifficulty.HARD
    var thinking by remember { mutableStateOf(false) }
    var wins by remember { mutableIntStateOf(prefs.getInt("gomoku_wins", 0)) }

    fun reset() {
        board.clear()
        turn = GOMOKU_XJTU
        outcome = GomokuOutcome.ONGOING
        thinking = false
        version++
    }

    fun place(row: Int, col: Int, player: Int) {
        if (outcome != GomokuOutcome.ONGOING || !board.isEmpty(row, col)) return
        if (!board.place(row, col, player)) return
        val next = board.outcomeAfter(row, col, player)
        outcome = next
        turn = board.opponentOf(player)
        version++
        haptics.tick()
        GameSound.play(Sfx.KNOCK, 0.75f, if (player == GOMOKU_XJTU) 1f else 0.9f)
        when (next) {
            GomokuOutcome.XJTU_WIN -> {
                haptics.success()
                GameSound.play(Sfx.TADA, 0.85f)
                if (aiMode) {
                    wins++
                    prefs.edit().putInt("gomoku_wins", wins).apply()
                }
            }
            GomokuOutcome.SJTU_WIN -> {
                haptics.error()
                GameSound.play(Sfx.SAD_TROMBONE, 0.65f)
            }
            GomokuOutcome.DRAW -> GameSound.play(Sfx.POP, 0.65f)
            GomokuOutcome.ONGOING -> Unit
        }
    }

    /**
     * 人机模式悔棋：如果最后一手是 AI 下的，就连续退两手，回到你刚落完子的局面；
     * 如果最后一手是你下的（比如你刚赢、想反悔），只退一手。
     */
    fun undo() {
        if (thinking || board.moveCount() == 0) return
        val wasAiWin = aiMode && outcome == GomokuOutcome.XJTU_WIN
        if (aiMode) {
            board.undoLast()
            if (turn == GOMOKU_XJTU && board.moveCount() > 0) board.undoLast()
            turn = GOMOKU_XJTU
        } else {
            board.undoLast()
            turn = if (turn == GOMOKU_XJTU) GOMOKU_SJTU else GOMOKU_XJTU
        }
        outcome = GomokuOutcome.ONGOING
        if (wasAiWin && wins > 0) {
            wins--
            prefs.edit().putInt("gomoku_wins", wins).apply()
        }
        version++
        haptics.tick()
    }

    LaunchedEffect(turn, version, aiMode, difficulty) {
        if (aiMode && turn == GOMOKU_SJTU && outcome == GomokuOutcome.ONGOING) {
            val started = System.nanoTime()
            thinking = true
            delay(220)
            val snapshot = board.copy()
            val move = withContext(Dispatchers.Default) {
                GomokuAi().findMove(
                    snapshot,
                    GOMOKU_SJTU,
                    difficulty,
                    if (difficulty.timeoutMillis > 0) {
                        TimeSource.Monotonic.markNow() + difficulty.timeoutMillis.milliseconds
                    } else {
                        null
                    },
                )
            }
            waitAiThink(started, 950L)
            thinking = false
            if (outcome == GomokuOutcome.ONGOING && board.isEmpty(move.first, move.second)) {
                place(move.first, move.second, GOMOKU_SJTU)
            }
        }
    }

    val status = when {
        outcome == GomokuOutcome.XJTU_WIN -> if (aiMode) "你赢了！五子连珠" else "黑方获胜！五子连珠"
        outcome == GomokuOutcome.SJTU_WIN -> if (aiMode) "小U 赢了，再来一局" else "白方获胜！五子连珠"
        outcome == GomokuOutcome.DRAW -> "棋盘下满，平局"
        thinking -> "小U 思考中…"
        aiMode -> "你执黑，点棋盘落子"
        turn == GOMOKU_XJTU -> "黑方落子"
        else -> "白方落子"
    }

    GameShell(
        "五子棋",
        onBack,
        "15 路棋盘，横竖斜先连成五子获胜；人机模式你执黑先手",
        trailing = {
            TextButton({ undo() }, enabled = !thinking && board.moveCount() > 0) { Text("悔棋") }
            TextButton({ reset() }) { Text("重开") }
        },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(aiMode, { if (!aiMode) { aiMode = true; reset() } }, { Text("人机对战") })
            FilterChip(!aiMode, { if (aiMode) { aiMode = false; reset() } }, { Text("双人同屏") })
            if (GameCloud.enabled) {
                FilterChip(online, { online = true }, { Text("联机对战") })
            }
        }
        if (aiMode) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GomokuDifficulty.entries.forEach { level ->
                    FilterChip(
                        selected = difficulty == level,
                        onClick = {
                            if (difficulty != level) {
                                difficultyName = level.name
                                reset()
                            }
                        },
                        label = { Text(level.label) },
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("手数", board.moveCount().toString(), Modifier.weight(1f))
            StatChip("人机胜", wins.toString(), Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
        Text(
            status,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            color = if (outcome != GomokuOutcome.ONGOING) Color(0xFF2E9B6E) else MaterialTheme.colorScheme.onSurface,
        )
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
                .background(Color(0xFFE2C88F))
                .pointerInput(aiMode, outcome, thinking, turn, version) {
                    detectTapGestures { offset ->
                        if (outcome == GomokuOutcome.ONGOING && !thinking && !(aiMode && turn == GOMOKU_SJTU)) {
                            val cell = size.width / GOMOKU_BOARD_SIZE.toFloat()
                            val pad = cell / 2f
                            val col = ((offset.x - pad) / cell).roundToInt()
                            val row = ((offset.y - pad) / cell).roundToInt()
                            if (row in 0 until GOMOKU_BOARD_SIZE && col in 0 until GOMOKU_BOARD_SIZE && board.isEmpty(row, col)) {
                                if (!aiMode || turn == GOMOKU_XJTU) place(row, col, turn)
                            }
                        }
                    }
                },
        ) {
            val tick = version
            val cell = size.width / GOMOKU_BOARD_SIZE.toFloat()
            val pad = cell / 2f
            val lineColor = Color(0xFF7A5A2E)
            for (i in 0 until GOMOKU_BOARD_SIZE) {
                val p = pad + i * cell
                drawLine(lineColor, Offset(pad, p), Offset(pad + (GOMOKU_BOARD_SIZE - 1) * cell, p), strokeWidth = 1.2.dp.toPx())
                drawLine(lineColor, Offset(p, pad), Offset(p, pad + (GOMOKU_BOARD_SIZE - 1) * cell), strokeWidth = 1.2.dp.toPx())
            }
            for ((sr, sc) in listOf(3 to 3, 3 to 11, 7 to 7, 11 to 3, 11 to 11)) {
                drawCircle(lineColor, radius = cell * 0.11f, center = Offset(pad + sc * cell, pad + sr * cell))
            }
            val last = board.lastMove()
            for (r in 0 until GOMOKU_BOARD_SIZE) for (c in 0 until GOMOKU_BOARD_SIZE) {
                val stone = board.stoneAt(r, c)
                if (stone == GOMOKU_EMPTY) continue
                val center = Offset(pad + c * cell, pad + r * cell)
                val radius = cell * 0.42f
                val brush = if (stone == GOMOKU_XJTU) {
                    Brush.radialGradient(
                        listOf(Color(0xFF606060), Color(0xFF101010)),
                        center = center - Offset(radius * 0.28f, radius * 0.28f),
                        radius = radius * 1.6f,
                    )
                } else {
                    Brush.radialGradient(
                        listOf(Color.White, Color(0xFFD0D0D0)),
                        center = center - Offset(radius * 0.28f, radius * 0.28f),
                        radius = radius * 1.6f,
                    )
                }
                drawCircle(brush = brush, radius = radius, center = center)
                if (last != null && last.first == r && last.second == c) {
                    drawCircle(
                        color = if (stone == GOMOKU_XJTU) Color(0xFF6DAFFD) else Color(0xFFD64545),
                        radius = cell * 0.1f,
                        center = center,
                    )
                }
            }
        }

    }
}