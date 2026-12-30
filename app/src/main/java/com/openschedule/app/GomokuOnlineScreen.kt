package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.gomoku.GOMOKU_BOARD_SIZE
import com.openschedule.app.gomoku.GOMOKU_EMPTY
import com.openschedule.app.gomoku.GOMOKU_SJTU
import com.openschedule.app.gomoku.GOMOKU_XJTU
import com.openschedule.app.gomoku.GomokuBoard
import com.openschedule.app.gomoku.GomokuOutcome
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// 退房/认输请求不跟随时页面销毁而取消，否则用户退出瞬间对手会被晾在房间里等超时。
private val onlineCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * 五子棋联机：云端 6 位房间号（Worker + D1）。
 * 房主创建房间 → 把房间号告诉同学 → 对方输入房间号加入 → 双方每秒轮询房间状态同步落子。
 * 服务端校验回合、落子合法性并判五子连珠；客户端只负责展示与提交着法。
 */
@Composable
internal fun GomokuOnlineScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberGameHaptics()
    val scope = rememberCoroutineScope()
    val uid = remember { GameCloud.uid(context) }
    var nick by remember { mutableStateOf(GameCloud.nick(context).ifBlank { "匿名玩家" }) }
    var editNick by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var roomCode by remember { mutableStateOf<String?>(null) }
    var room by remember { mutableStateOf<GamesApi.RoomState?>(null) }
    var sending by remember { mutableStateOf(false) }

    val board = remember { GomokuBoard() }
    var version by remember { mutableIntStateOf(0) }
    var appliedMoves by remember { mutableIntStateOf(0) }
    var outcome by remember { mutableStateOf(GomokuOutcome.ONGOING) }
    var soundSeq by remember { mutableIntStateOf(-1) }

    fun leaveRoom() {
        val code = roomCode ?: return
        val status = room?.status
        roomCode = null
        room = null
        appliedMoves = 0
        soundSeq = -1
        outcome = GomokuOutcome.ONGOING
        board.clear()
        version++
        error = ""
        onlineCleanupScope.launch {
            if (status == "playing") GamesApi.roomResign(code, uid) else GamesApi.roomLeave(code, uid)
        }
    }

    BackHandler { if (roomCode != null) leaveRoom() else onBack() }

    // 房间轮询：只在页面可见时每秒拉一次状态，退到后台/离开房间自动停，省电省流量
    LaunchedEffect(roomCode, lifecycleOwner) {
        val code = roomCode ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val res = withContext(Dispatchers.IO) { GamesApi.roomState(code, uid) }
                res.onSuccess { st ->
                    if (roomCode == code) {
                        room = st
                        if (error == "网络开小差了，正在重试…") error = ""
                    }
                }
                res.onFailure { e ->
                    if (roomCode == code) {
                        if (e.message == "room_not_found") {
                            error = "房间已失效"
                            roomCode = null
                            room = null
                        } else if (error.isBlank() || error == "网络开小差了，正在重试…") {
                            error = "网络开小差了，正在重试…"
                        }
                    }
                }
                delay(1000)
            }
        }
    }

    // 房间着法 → 本地棋盘（每次从房间的 moves 重放，保证和服务端一致）
    val cur = room
    LaunchedEffect(cur?.seq, cur?.status) {
        val r = cur ?: return@LaunchedEffect
        val grew = r.moves.size > appliedMoves
        board.clear()
        outcome = GomokuOutcome.ONGOING
        for (m in r.moves) {
            val player = if (m.side == r.hostSide) GOMOKU_XJTU else GOMOKU_SJTU
            board.place(m.y, m.x, player)
        }
        appliedMoves = r.moves.size
        version++
        if (grew && r.moves.isNotEmpty()) {
            haptics.tick()
            GameSound.play(Sfx.KNOCK, 0.75f, if (r.moves.last().side == r.yourSide) 1f else 0.9f)
        }
        when (r.status) {
            "finished" -> {
                outcome = when {
                    r.winner == 0 -> GomokuOutcome.DRAW
                    r.winner == r.yourSide -> GomokuOutcome.XJTU_WIN
                    r.winner == 3 - r.yourSide -> GomokuOutcome.SJTU_WIN
                    else -> GomokuOutcome.ONGOING
                }
                if (soundSeq != r.seq) {
                    soundSeq = r.seq
                    when (outcome) {
                        GomokuOutcome.DRAW -> GameSound.play(Sfx.POP, 0.65f)
                        GomokuOutcome.XJTU_WIN -> { haptics.success(); GameSound.play(Sfx.TADA, 0.85f) }
                        GomokuOutcome.SJTU_WIN -> { haptics.error(); GameSound.play(Sfx.SAD_TROMBONE, 0.65f) }
                        else -> Unit
                    }
                }
            }
            "cancelled" -> outcome = GomokuOutcome.ONGOING
            else -> Unit
        }
    }

    fun createRoom() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) { GamesApi.createRoom(uid, nick) }
            busy = false
            res.onSuccess { (code, side) ->
                appliedMoves = 0
                soundSeq = -1
                outcome = GomokuOutcome.ONGOING
                board.clear()
                version++
                room = GamesApi.RoomState(
                    code = code,
                    status = "waiting",
                    hostName = nick,
                    guestName = "",
                    hostSide = 1,
                    yourSide = side,
                    turn = 1,
                    seq = 0,
                    moves = emptyList(),
                    winner = null,
                )
                roomCode = code
            }.onFailure { error = "创建失败：${roomError(it.message)}" }
        }
    }

    fun joinRoom() {
        if (busy || codeInput.length != 6) return
        busy = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) { GamesApi.joinRoom(codeInput, uid, nick) }
            busy = false
            res.onSuccess { st ->
                appliedMoves = 0
                soundSeq = -1
                outcome = GomokuOutcome.ONGOING
                board.clear()
                version++
                room = st
                roomCode = st.code
            }.onFailure { error = roomError(it.message) }
        }
    }

    if (roomCode == null) {
        GameShell(
            "五子棋 · 联机对战",
            onBack,
            "创建 6 位房间号，同学输入房间号即可开局；双方轮流落子，服务端判定胜负",
        ) {
            if (!GameCloud.enabled) {
                Text(
                    "联机服务暂未开通：小U 小游戏云服务地址配置好之后会自动出现在这里，本地人机 / 双人同屏照常能玩。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@GameShell
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("我的昵称", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(nick, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    TextButton({ editNick = true }) { Text("改昵称") }
                }
            }
            Button(
                onClick = { createRoom() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text(if (busy) "请稍候…" else "创建房间（我拿房间号）", fontSize = 16.sp) }
            Text("已经有房间号？", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            OutlinedTextField(
                value = codeInput,
                onValueChange = { raw -> codeInput = raw.filter { it.isDigit() }.take(6) },
                label = { Text("输入 6 位房间号") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { joinRoom() },
                enabled = !busy && codeInput.length == 6,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text("加入房间", fontSize = 16.sp) }
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            }
        }
        if (editNick) {
            NickDialog(
                current = if (nick == "匿名玩家") "" else nick,
                onDismiss = { editNick = false },
                onSave = { n ->
                    nick = n
                    GameCloud.setNick(context, n)
                    editNick = false
                },
            )
        }
        return
    }

    val statusText = when {
        cur == null -> "正在连接房间…"
        cur.status == "waiting" -> "等待对方加入…"
        cur.status == "playing" -> if (cur.turn == cur.yourSide) "轮到你落子（${if (cur.yourSide == 1) "黑" else "白"}）" else "等待对方落子…"
        cur.status == "finished" -> when (outcome) {
            GomokuOutcome.DRAW -> "棋盘下满，平局"
            GomokuOutcome.XJTU_WIN -> "你赢了！五子连珠"
            GomokuOutcome.SJTU_WIN -> "对方赢了，再来一局"
            else -> "对局结束"
        }
        cur.status == "cancelled" -> "房间已关闭"
        else -> ""
    }

    GameShell(
        "五子棋 · 房间 ${roomCode.orEmpty()}",
        { leaveRoom() },
        "落子由服务端校验，双方每秒同步；中途退出视为认输",
        trailing = {
            val r = cur
            if (r != null && r.status == "playing") {
                TextButton({
                    onlineCleanupScope.launch { GamesApi.roomResign(r.code, uid) }
                }) { Text("认输") }
            }
            TextButton({ leaveRoom() }) { Text(if (cur?.status == "waiting") "关闭房间" else "退出") }
        },
    ) {
        val r = cur
        if (r == null || r.status == "waiting") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = 18.dp, horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("房间号", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        roomCode.orEmpty(),
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 6.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "把 6 位房间号告诉同学，让 TA 在「五子棋 → 联机对战 → 加入房间」输入；房间 30 分钟无活动会自动失效",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatChip("我执", if (r.yourSide == 1) "黑（先手）" else "白（后手）", Modifier.weight(1f))
                StatChip("手数", r.moves.size.toString(), Modifier.weight(1f))
            }
            Text(
                statusText,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = if (r.status == "finished") Color(0xFF2E9B6E) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFE2C88F))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val now = room ?: return@detectTapGestures
                            if (now.status != "playing" || sending || now.turn != now.yourSide) return@detectTapGestures
                            val cell = size.width / GOMOKU_BOARD_SIZE.toFloat()
                            val pad = cell / 2f
                            val col = ((offset.x - pad) / cell).roundToInt()
                            val row = ((offset.y - pad) / cell).roundToInt()
                            if (row in 0 until GOMOKU_BOARD_SIZE && col in 0 until GOMOKU_BOARD_SIZE && board.isEmpty(row, col)) {
                                sending = true
                                error = ""
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { GamesApi.roomMove(now.code, uid, now.seq, col, row) }
                                    res.onFailure { e ->
                                        val code = e.message.orEmpty()
                                        if (code != "seq_conflict" && code != "not_your_turn") error = "落子失败：${roomError(code)}"
                                    }
                                    withContext(Dispatchers.IO) { GamesApi.roomState(now.code, uid) }.onSuccess { st ->
                                        if (roomCode == now.code) room = st
                                    }
                                    sending = false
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
                for (row in 0 until GOMOKU_BOARD_SIZE) for (col in 0 until GOMOKU_BOARD_SIZE) {
                    val stone = board.stoneAt(row, col)
                    if (stone == GOMOKU_EMPTY) continue
                    val center = Offset(pad + col * cell, pad + row * cell)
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
                    if (last != null && last.first == row && last.second == col) {
                        drawCircle(
                            color = if (stone == GOMOKU_XJTU) Color(0xFF6DAFFD) else Color(0xFFD64545),
                            radius = cell * 0.1f,
                            center = center,
                        )
                    }
                }
                // 让 Canvas 在棋盘版本变化时重绘
                if (tick < 0) drawCircle(Color.Transparent, 0f, Offset.Zero)
            }
            if (r.status == "finished" || r.status == "cancelled") {
                Button({ leaveRoom() }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("回到大厅") }
            }
        }
        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

private fun roomError(code: String?): String = when (code) {
    "room_not_found" -> "房间号不存在，核对一下"
    "room_full" -> "房间已满或对局已开始"
    "room_expired" -> "房间已过期"
    "bad_code" -> "房间号需为 6 位数字"
    "not_your_turn" -> "还没轮到你"
    "seq_conflict" -> "局面已更新，请按最新棋盘落子"
    "not_playing" -> "对局未开始或已结束"
    "timeout" -> "网络超时，稍后重试"
    "failed to connect to" -> "网络连接失败，稍后重试"
    else -> "网络开小差了，稍后重试"
}