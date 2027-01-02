package com.openschedule.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import com.openschedule.app.xiangqi.engine.EndReason
import com.openschedule.app.xiangqi.engine.Side
import com.openschedule.app.xiangqi.engine.XiangqiAi
import com.openschedule.app.xiangqi.engine.XiangqiDifficulty
import com.openschedule.app.xiangqi.engine.XiangqiGame
import com.openschedule.app.xiangqi.engine.XiangqiStatus
import com.openschedule.app.xiangqi.rules.Piece
import com.openschedule.app.xiangqi.rules.Position
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private fun endReasonLabel(reason: EndReason): String = when (reason) {
    EndReason.CHECKMATE -> "将死"
    EndReason.STALEMATE -> "困毙"
    EndReason.RESIGN -> "认输"
    EndReason.AGREED_DRAW -> "双方同意和棋"
    EndReason.REPETITION -> "循环局面和棋"
    EndReason.PERPETUAL_CHECK -> "长将判负"
    EndReason.PERPETUAL_CHASE -> "长捉判负"
    EndReason.MOVE_LIMIT -> "六十回合无吃子，和棋"
}

@Composable
internal fun XiangqiGameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val game = remember { XiangqiGame() }
    val haptics = rememberGameHaptics()
    var online by rememberSaveable { mutableStateOf(false) }
    if (online) {
        BoardOnlineScreen(BoardOnlineGame.XIANGQI, onBack = { online = false })
        return
    }
    val textMeasurer = rememberTextMeasurer()
    var version by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Position?>(null) }
    var targets by remember { mutableStateOf<List<Position>>(emptyList()) }
    var aiMode by rememberSaveable { mutableStateOf(true) }
    var difficultyName by rememberSaveable { mutableStateOf(XiangqiDifficulty.HARD.name) }
    val difficulty = XiangqiDifficulty.entries.firstOrNull { it.name == difficultyName } ?: XiangqiDifficulty.HARD
    var thinking by remember { mutableStateOf(false) }
    var winRecorded by remember { mutableStateOf(false) }
    var wins by remember { mutableIntStateOf(prefs.getInt("xiangqi_wins", 0)) }
    var showRules by remember { mutableStateOf(false) }

    var snap by remember { mutableStateOf(game.snapshot()) }
    val playing = snap.status == XiangqiStatus.Playing
    val over = snap.status as? XiangqiStatus.Over
    val humanTurn = !aiMode || snap.sideToMove == Side.RED
    val canInteract = playing && !thinking && humanTurn

    fun reset() {
        game.reset()
        snap = game.snapshot()
        selected = null
        targets = emptyList()
        thinking = false
        winRecorded = false
        version++
    }

    LaunchedEffect(snap.sideToMove, snap.status, aiMode) {
        if (!aiMode || snap.status != XiangqiStatus.Playing || snap.sideToMove != Side.BLACK) return@LaunchedEffect
        thinking = true
        try {
            val started = System.nanoTime()
            delay(240)
            val s = game.snapshot()
            val best = withContext(Dispatchers.Default) { XiangqiAi.findMove(s, Side.BLACK, difficulty) }
            waitAiThink(started, 1250L)
            if (best != null && game.status() == XiangqiStatus.Playing && game.sideToMove == Side.BLACK) {
                val captured = s.pieces[best.second.y][best.second.x] != Piece.EMPTY
                if (game.move(best.first, best.second)) {
                    snap = game.snapshot()
                    selected = null
                    targets = emptyList()
                    haptics.tick()
                    GameSound.play(if (captured) Sfx.POP else Sfx.KNOCK, 0.7f)
                    when (game.status()) {
                        is XiangqiStatus.Over -> {
                            haptics.success()
                            GameSound.play(Sfx.TADA, 0.8f)
                        }
                        else -> if (game.isInCheck()) GameSound.play(Sfx.CHIME, 0.6f)
                    }
                    version++
                }
            }
        } finally {
            thinking = false
        }
    }

    LaunchedEffect(snap.status, aiMode) {
        val st = snap.status
        if (aiMode && st is XiangqiStatus.Over && st.winner == Side.RED && !winRecorded) {
            winRecorded = true
            wins++
            prefs.edit().putInt("xiangqi_wins", wins).apply()
        }
    }

    val statusText = when {
        over != null -> {
            val who = when (over.winner) {
                Side.RED -> "红方胜"
                Side.BLACK -> "黑方胜"
                null -> "和棋"
            }
            "$who · ${endReasonLabel(over.reason)}"
        }
        aiMode && thinking -> "小U思考中…"
        snap.inCheck -> "${if (snap.sideToMove == Side.RED) "红方" else "黑方"}被将军！"
        snap.sideToMove == Side.RED -> if (aiMode) "轮到你（红方）走棋" else "红方走棋"
        else -> "黑方走棋"
    }

    val remainingPieces = snap.pieces.sumOf { row -> row.count { it != Piece.EMPTY } }
    val resultTitle = when (over?.winner) {
        Side.RED -> if (aiMode) "你赢了" else "红方获胜"
        Side.BLACK -> if (aiMode) "小U 赢了" else "黑方获胜"
        null -> "和棋"
    }
    val resultSubtitle = over?.let { endReasonLabel(it.reason) }.orEmpty()
    val openOnline: (() -> Unit)? = if (GameCloud.enabled) ({ online = true }) else null
    val xqAccent = Color(0xFFD8432F)

    BoardGameScaffold(
        title = "中国象棋",
        onBack = onBack,
        accent = xqAccent,
        background = Brush.verticalGradient(listOf(Color(0xFFFFE6D6), Color(0xFFFFF4E9), Color(0xFFFFE5E1))),
    ) {
        BoardControlBar(
            aiMode = aiMode,
            online = false,
            accent = xqAccent,
            onSelectAi = { if (!aiMode) { aiMode = true; reset() } },
            onSelectLocal = { if (aiMode) { aiMode = false; reset() } },
            onSelectOnline = openOnline,
            onRulesClick = { showRules = true },
            difficultySlot = if (aiMode) {
                {
                    val levels = XiangqiDifficulty.entries
                    BoardDifficultyRow(
                        labels = levels.map { it.label },
                        selectedIndex = levels.indexOf(difficulty),
                        accent = xqAccent,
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
                    title = if (aiMode) "你" else "红方",
                    badge = "红",
                    badgeColor = xqAccent,
                    active = playing && !thinking && snap.sideToMove == Side.RED,
                ),
                BoardPlayer(
                    title = if (aiMode) "小U" else "黑方",
                    badge = "黑",
                    badgeColor = Color(0xFF2C2C31),
                    active = playing && (thinking || snap.sideToMove == Side.BLACK),
                ),
            ),
            status = statusText,
            stat = buildString {
                append("剩 ").append(remainingPieces)
                if (aiMode) append(" · 胜 ").append(wins)
            },
            accent = xqAccent,
            statusColor = when {
                over != null -> xqAccent
                snap.inCheck && playing -> Color(0xFFC73A32)
                else -> null
            },
        )
        BoardFrame(
            accent = xqAccent,
            rimTop = Color(0xFFD4A05B),
            rimBottom = Color(0xFFA66A2E),
            fieldTop = Color(0xFFF8E2B5),
            fieldBottom = Color(0xFFEBC784),
        ) {
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(21.dp))
                    .pointerInput(version, selected, targets, canInteract) {
                        detectTapGestures { offset ->
                            if (!canInteract) return@detectTapGestures
                            val cell = min(size.width / 9.1f, size.height / 10.1f)
                            val padX = (size.width - cell * 8f) / 2f
                            val padY = (size.height - cell * 9f) / 2f
                            val x = ((offset.x - padX) / cell).roundToInt()
                            val y = ((offset.y - padY) / cell).roundToInt()
                            if (x !in 0..8 || y !in 0..9) return@detectTapGestures
                            val tapped = Position(x, y)
                            val from = selected
                            if (from != null && targets.any { it.x == x && it.y == y }) {
                                val captured = snap.pieces[y][x] != Piece.EMPTY
                                if (game.move(from, tapped)) {
                                    snap = game.snapshot()
                                    selected = null
                                    targets = emptyList()
                                    version++
                                    haptics.tick()
                                    GameSound.play(if (captured) Sfx.POP else Sfx.KNOCK, 0.75f)
                                    when (game.status()) {
                                        is XiangqiStatus.Over -> {
                                            haptics.success()
                                            GameSound.play(Sfx.TADA, 0.8f)
                                        }
                                        else -> if (game.isInCheck()) GameSound.play(Sfx.CHIME, 0.6f)
                                    }
                                }
                            } else {
                                val piece = snap.pieces[y][x]
                                val mine = when (snap.sideToMove) {
                                    Side.RED -> Piece.isRed(piece)
                                    Side.BLACK -> Piece.isBlack(piece)
                                }
                                if (mine) {
                                    selected = tapped
                                    targets = game.legalTargetsAt(x, y)
                                    haptics.tick()
                                    version++
                                } else {
                                    selected = null
                                    targets = emptyList()
                                    version++
                                }
                            }
                        }
                    },
            ) {
                val tick = version
                val cell = min(size.width / 9.1f, size.height / 10.1f)
                val padX = (size.width - cell * 8f) / 2f
                val padY = (size.height - cell * 9f) / 2f
                val line = Color(0xFF7A4D22)
                val stroke = 1.4.dp.toPx()
                fun p(x: Int, y: Int) = Offset(padX + x * cell, padY + y * cell)
                // 外框和横线
                for (y in 0..9) drawLine(line, p(0, y), p(8, y), strokeWidth = stroke)
                // 竖线，中间楚河汉界处断开
                for (x in 0..8) {
                    if (x == 0 || x == 8) {
                        drawLine(line, p(x, 0), p(x, 9), strokeWidth = stroke)
                    } else {
                        drawLine(line, p(x, 0), p(x, 4), strokeWidth = stroke)
                        drawLine(line, p(x, 5), p(x, 9), strokeWidth = stroke)
                    }
                }
                drawRect(line, topLeft = p(0, 0), size = androidx.compose.ui.geometry.Size(cell * 8f, cell * 9f), style = Stroke(stroke * 1.4f))
                // 九宫斜线
                drawLine(line, p(3, 0), p(5, 2), strokeWidth = stroke)
                drawLine(line, p(5, 0), p(3, 2), strokeWidth = stroke)
                drawLine(line, p(3, 7), p(5, 9), strokeWidth = stroke)
                drawLine(line, p(5, 7), p(3, 9), strokeWidth = stroke)
                // 楚河 汉界
                val riverColor = line.copy(alpha = 0.7f)
                val riverStyle = TextStyle(fontSize = (cell * 0.42f).toSp(), color = riverColor, fontWeight = FontWeight.Bold)
                val leftLayout = textMeasurer.measure("楚河", riverStyle)
                val rightLayout = textMeasurer.measure("汉界", riverStyle)
                drawText(leftLayout, topLeft = Offset(p(2, 4).x - leftLayout.size.width / 2f, p(0, 4).y + cell * 0.5f - leftLayout.size.height / 2f))
                drawText(rightLayout, topLeft = Offset(p(6, 4).x - rightLayout.size.width / 2f, p(0, 4).y + cell * 0.5f - rightLayout.size.height / 2f))
                // 落点提示
                for (t in targets) {
                    val center = p(t.x, t.y)
                    if (snap.pieces[t.y][t.x] == Piece.EMPTY) {
                        drawCircle(BoardUiBlue.copy(alpha = 0.55f), radius = cell * 0.14f, center = center)
                    } else {
                        drawCircle(BoardUiBlue.copy(alpha = 0.78f), radius = cell * 0.48f, center = center, style = Stroke(stroke * 1.6f))
                    }
                }
                // 棋子
                val pieceStyleSize = (cell * 0.54f).toSp()
                for (y in 0..9) for (x in 0..8) {
                    val piece = snap.pieces[y][x]
                    if (piece == Piece.EMPTY) continue
                    val center = p(x, y)
                    val radius = cell * 0.42f
                    val red = Piece.isRed(piece)
                    drawCircle(Color(0xFFFFF6E3), radius = radius, center = center)
                    drawCircle(if (red) Color(0xFFB8322A) else Color(0xFF2C2C31), radius = radius * 0.82f, center = center, style = Stroke(stroke * 1.5f))
                    if (selected?.x == x && selected?.y == y) {
                        drawCircle(BoardUiBlue, radius = radius * 1.08f, center = center, style = Stroke(stroke * 2.2f))
                    }
                    if (snap.lastMove?.to?.x == x && snap.lastMove?.to?.y == y) {
                        drawCircle(Color(0xFFF08A3C), radius = cell * 0.07f, center = Offset(center.x + radius * 0.72f, center.y - radius * 0.72f))
                    }
                    val layout = textMeasurer.measure(
                        Piece.getNameByValue(piece).toString(),
                        TextStyle(
                            fontSize = pieceStyleSize,
                            fontWeight = FontWeight.Bold,
                            color = if (red) Color(0xFFB8322A) else Color(0xFF232327),
                        ),
                    )
                    drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
                }
            }
        }
        BoardActionBar {
            BoardActionButton(
                "悔棋",
                {
                    val steps = when {
                        !aiMode -> 1
                        snap.sideToMove == Side.BLACK -> 1
                        else -> 2
                    }
                    var changed = false
                    val wasRedWin = aiMode && over?.winner == Side.RED
                    repeat(steps) { if (game.undo()) changed = true }
                    if (changed) {
                        if (wasRedWin && winRecorded) {
                            winRecorded = false
                            wins = (wins - 1).coerceAtLeast(0)
                            prefs.edit().putInt("xiangqi_wins", wins).apply()
                        }
                        snap = game.snapshot()
                        selected = null
                        targets = emptyList()
                        thinking = false
                        version++
                        haptics.tick()
                    }
                },
                Modifier.weight(1f),
                enabled = snap.canUndo && !thinking,
            )
            BoardActionButton(
                "认输",
                {
                    game.resign(if (aiMode) Side.RED else snap.sideToMove)
                    snap = game.snapshot()
                    selected = null
                    targets = emptyList()
                    version++
                    haptics.error()
                    GameSound.play(Sfx.SAD_TROMBONE, 0.7f)
                },
                Modifier.weight(1f),
                enabled = playing,
                danger = true,
            )
            BoardActionButton("重开", { reset() }, Modifier.weight(1f), accent = xqAccent, primary = true)
        }
    }
    if (showRules) {
        BoardRulesDialog(
            gameTitle = "中国象棋",
            rules = listOf(
                "红先黑后，轮流走子；点自己的棋子，再点提示点落子。",
                "车走直线，马走日（蹩马腿），象走田（塞象眼），炮隔子吃，兵卒过河可横走。",
                "将帅只能在九宫内走，且不能照面。",
                "将死或困毙对方获胜；长将、长捉等按规则判负，六十回合无吃子和棋。",
                "人机对战你执红先手，小U 执黑；终局后可选「再来一盘」或「退出游戏」。",
            ),
            accent = xqAccent,
            onDismiss = { showRules = false },
        )
    }
    if (over != null && !showRules) {
        BoardResultDialog(
            title = resultTitle,
            subtitle = resultSubtitle,
            accent = xqAccent,
            onReplay = { reset() },
            onExit = onBack,
        )
    }
}