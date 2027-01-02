package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.hop.GameSound
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import kotlinx.coroutines.delay

private val TIC_LINES = arrayOf(
    intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
    intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
    intArrayOf(0, 4, 8), intArrayOf(2, 4, 6),
)

/** 0 空位，1 = X，2 = O。返回 0 未结束，1 X 胜，2 O 胜，3 平局。 */
private fun ticWinner(board: List<Int>): Int {
    for (line in TIC_LINES) {
        val a = board[line[0]]
        if (a != 0 && a == board[line[1]] && a == board[line[2]]) return a
    }
    return if (board.all { it != 0 }) 3 else 0
}

private fun ticWinningCells(board: List<Int>): Set<Int> {
    for (line in TIC_LINES) {
        val a = board[line[0]]
        if (a != 0 && a == board[line[1]] && a == board[line[2]]) return line.toSet()
    }
    return emptySet()
}

private fun minimaxTic(board: MutableList<Int>, aiTurn: Boolean, depth: Int): Int {
    val w = ticWinner(board)
    if (w == 2) return 10 - depth
    if (w == 1) return depth - 10
    if (w == 3) return 0
    var best = if (aiTurn) Int.MIN_VALUE else Int.MAX_VALUE
    for (i in 0 until 9) {
        if (board[i] != 0) continue
        board[i] = if (aiTurn) 2 else 1
        val score = minimaxTic(board, !aiTurn, depth + 1)
        board[i] = 0
        best = if (aiTurn) maxOf(best, score) else minOf(best, score)
    }
    return best
}

private fun bestTicMove(board: List<Int>): Int {
    var bestScore = Int.MIN_VALUE
    var bestIndex = -1
    for (i in listOf(4, 0, 2, 6, 8, 1, 3, 5, 7)) {
        if (board[i] != 0) continue
        val test = board.toMutableList()
        test[i] = 2
        val score = minimaxTic(test, false, 0)
        if (score > bestScore) {
            bestScore = score
            bestIndex = i
        }
    }
    return bestIndex
}

@Composable
internal fun TicTacToeGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val prefs = remember { gamePrefs(context) }
    val haptics = rememberGameHaptics()
    var online by rememberSaveable { mutableStateOf(false) }
    if (online) {
        BoardOnlineScreen(BoardOnlineGame.TIC, onBack = { online = false })
        return
    }
    var aiMode by rememberSaveable { mutableStateOf(true) }
    var board by remember { mutableStateOf(List(9) { 0 }) }
    var turn by remember { mutableIntStateOf(1) }
    var wins by remember { mutableIntStateOf(prefs.getInt("tic_wins", 0)) }
    var lastMove by remember { mutableIntStateOf(-1) }
    var showRules by remember { mutableStateOf(false) }
    val winner = ticWinner(board)
    val winningCells = ticWinningCells(board)
    val over = winner != 0
    val thinking = aiMode && turn == 2 && !over

    fun reset(keepMode: Boolean = true) {
        board = List(9) { 0 }
        turn = 1
        lastMove = -1
        if (!keepMode) aiMode = true
    }

    LaunchedEffect(board, aiMode) {
        when (ticWinner(board)) {
            1 -> if (aiMode) {
                wins++
                prefs.edit().putInt("tic_wins", wins).apply()
                haptics.success()
                GameSound.play(Sfx.TADA, 0.8f)
            } else {
                GameSound.play(Sfx.KNOCK, 0.7f)
            }
            2 -> {
                haptics.error()
                GameSound.play(Sfx.SAD_TROMBONE, 0.65f)
            }
            3 -> GameSound.play(Sfx.POP, 0.6f)
        }
    }

    LaunchedEffect(turn, board, aiMode) {
        if (aiMode && turn == 2 && ticWinner(board) == 0) {
            val started = System.nanoTime()
            delay(160)
            val move = bestTicMove(board)
            waitAiThink(started, 780L)
            if (move >= 0 && board[move] == 0) {
                board = board.toMutableList().also { it[move] = 2 }
                lastMove = move
                turn = 1
                haptics.tick()
                GameSound.play(Sfx.KNOCK, 0.7f)
            }
        }
    }

    val status = when {
        winner == 1 -> if (aiMode) "你赢了！" else "X 获胜！"
        winner == 2 -> if (aiMode) "小U 赢了" else "O 获胜！"
        winner == 3 -> "平局"
        thinking -> "小U 思考中…"
        aiMode -> "轮到你落子（✕）"
        turn == 1 -> "X 落子"
        else -> "O 落子"
    }
    val resultTitle = when (winner) {
        1 -> if (aiMode) "你赢了" else "X 获胜"
        2 -> if (aiMode) "小U 赢了" else "O 获胜"
        else -> "平局"
    }
    val resultSubtitle = if (winner == 3) "棋盘已下满" else "三子连珠"
    val openOnline: (() -> Unit)? = if (GameCloud.enabled) ({ online = true }) else null
    val ticOrange = Color(0xFFEF7A2F)

    BoardGameScaffold(
        title = "井字棋",
        onBack = onBack,
        accent = BoardUiBlue,
        background = Brush.verticalGradient(listOf(Color(0xFFDDF1FF), Color(0xFFF5FAFF), Color(0xFFFFF0DA))),
    ) {
        BoardControlBar(
            aiMode = aiMode,
            online = false,
            accent = BoardUiBlue,
            onSelectAi = { if (!aiMode) { aiMode = true; reset() } },
            onSelectLocal = { if (aiMode) { aiMode = false; reset() } },
            onSelectOnline = openOnline,
            onRulesClick = { showRules = true },
        )
        BoardStatusPanel(
            players = listOf(
                BoardPlayer(
                    title = if (aiMode) "你" else "X 方",
                    badge = "✕",
                    badgeColor = BoardUiBlue,
                    active = !over && turn == 1,
                ),
                BoardPlayer(
                    title = if (aiMode) "小U" else "O 方",
                    badge = "○",
                    badgeColor = ticOrange,
                    active = !over && turn == 2,
                ),
            ),
            status = status,
            stat = if (aiMode) "胜 $wins" else null,
            accent = BoardUiBlue,
        )
        BoardFrame(
            accent = BoardUiBlue,
            rimTop = Color(0xFF4A8DF8),
            rimBottom = Color(0xFF2560D0),
            fieldTop = Color(0xFFF4FAFF),
            fieldBottom = Color(0xFFDCEEFF),
        ) {
            Column(
                Modifier.fillMaxWidth().aspectRatio(1f).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (r in 0 until 3) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in 0 until 3) {
                            val index = r * 3 + c
                            val value = board[index]
                            val enabled = value == 0 && !over && !(aiMode && turn == 2)
                            val isWin = index in winningCells
                            val isLast = index == lastMove
                            Surface(
                                onClick = {
                                    if (board[index] == 0 && ticWinner(board) == 0 && !(aiMode && turn == 2)) {
                                        board = board.toMutableList().also { it[index] = turn }
                                        lastMove = index
                                        turn = if (turn == 1) 2 else 1
                                        haptics.tick()
                                        GameSound.play(Sfx.TICK, 0.75f)
                                    }
                                },
                                enabled = enabled,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                shape = RoundedCornerShape(18.dp),
                                color = when {
                                    isWin -> Color(0xFFFFF0C2)
                                    else -> Color.White
                                },
                                border = BorderStroke(
                                    when {
                                        isWin -> 2.dp
                                        isLast -> 1.5.dp
                                        else -> 1.dp
                                    },
                                    when {
                                        isWin -> Color(0xFFF0B94A)
                                        isLast -> BoardUiBlue.copy(alpha = 0.45f)
                                        else -> Color(0xFFD7E6FA)
                                    },
                                ),
                                shadowElevation = if (isWin) 2.dp else if (value == 0 && enabled) 1.dp else 0.dp,
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    when (value) {
                                        1 -> Text(
                                            "✕",
                                            fontSize = 44.sp,
                                            fontWeight = FontWeight.Black,
                                            color = BoardUiBlue,
                                        )
                                        2 -> Text(
                                            "○",
                                            fontSize = 42.sp,
                                            fontWeight = FontWeight.Black,
                                            color = ticOrange,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        BoardActionBar {
            BoardActionButton("重开", { reset() }, Modifier.weight(1f), accent = BoardUiBlue, primary = true)
        }
    }
    if (showRules) {
        BoardRulesDialog(
            gameTitle = "井字棋",
            rules = listOf(
                "3×3 棋盘，X 先手、O 后手轮流落子。",
                "横、竖、斜先连成三子即获胜；棋盘填满无三连则平局。",
                "人机对战你执 X 先手，小U 执 O 后手；双人同屏轮流落子。",
                "终局后可选「再来一盘」或「退出游戏」。",
            ),
            accent = BoardUiBlue,
            onDismiss = { showRules = false },
        )
    }
    if (over && !showRules) {
        BoardResultDialog(
            title = resultTitle,
            subtitle = resultSubtitle,
            accent = BoardUiBlue,
            onReplay = { reset() },
            onExit = onBack,
        )
    }
}