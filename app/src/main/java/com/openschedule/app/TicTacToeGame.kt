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
    val winner = ticWinner(board)
    val over = winner != 0
    val thinking = aiMode && turn == 2 && !over

    fun reset(keepMode: Boolean = true) {
        board = List(9) { 0 }
        turn = 1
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
                turn = 1
                haptics.tick()
                GameSound.play(Sfx.KNOCK, 0.7f)
            }
        }
    }

    GameShell(
        "井字棋",
        onBack,
        "横、竖、斜连成三子就赢；人机模式小U执 O 后手",
        trailing = { TextButton({ reset() }) { Text("重开") } },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(aiMode, { if (!aiMode) { aiMode = true; reset() } }, { Text("人机对战") })
            FilterChip(!aiMode, { if (aiMode) { aiMode = false; reset() } }, { Text("双人同屏") })
            if (GameCloud.enabled) {
                FilterChip(online, { online = true }, { Text("联机对战") })
            }
            Spacer(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("你", if (aiMode) "✕" else "X", Modifier.weight(1f))
            StatChip("对手", if (aiMode) "小U ○" else "O", Modifier.weight(1f))
            StatChip("人机胜", wins.toString(), Modifier.weight(1f))
        }
        Text(
            when {
                winner == 1 -> if (aiMode) "你赢了！" else "X 获胜！"
                winner == 2 -> if (aiMode) "小U 赢了，再来一局" else "O 获胜！"
                winner == 3 -> "平局"
                thinking -> "小U 思考中…"
                aiMode -> "轮到你落子（✕）"
                turn == 1 -> "X 落子"
                else -> "O 落子"
            },
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            color = if (over) Color(0xFF2E9B6E) else MaterialTheme.colorScheme.onSurface,
        )
        Column(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(if (dark) Color(0xFF1D222B) else Color(0xFFEEF2F7)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (r in 0 until 3) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in 0 until 3) {
                        val index = r * 3 + c
                        val value = board[index]
                        val enabled = value == 0 && !over && !(aiMode && turn == 2)
                        Surface(
                            onClick = {
                                if (board[index] == 0 && ticWinner(board) == 0 && !(aiMode && turn == 2)) {
                                    board = board.toMutableList().also { it[index] = turn }
                                    turn = if (turn == 1) 2 else 1
                                    haptics.tick()
                                    GameSound.play(Sfx.TICK, 0.75f)
                                }
                            },
                            enabled = enabled,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            shape = RoundedCornerShape(18.dp),
                            color = if (value == 0) MaterialTheme.colorScheme.surface else if (dark) Color(0xFF223044) else Color(0xFFEAF3FF),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                when (value) {
                                    1 -> Text("✕", fontSize = 42.sp, fontWeight = FontWeight.Black, color = if (dark) Color(0xFF8FBEFF) else Color(0xFF2F6FD6))
                                    2 -> Text("○", fontSize = 40.sp, fontWeight = FontWeight.Black, color = if (dark) Color(0xFFF3F5F8) else Color(0xFF17181B))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}