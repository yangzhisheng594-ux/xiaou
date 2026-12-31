package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.openschedule.core.ui.LocalIsDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// 退房/认输请求不跟随时页面销毁而取消，否则退出瞬间队友/对手会被晾在房间里等超时。
private val onlineCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private val OnlineBlue = Color(0xFF2F6FEF)
private val OnlineViolet = Color(0xFF7C3AED)
private val OnlineOrange = Color(0xFFEA580C)

private val SeatGradients = listOf(
    listOf(Color(0xFF60A5FA), Color(0xFF2563EB)),
    listOf(Color(0xFFC084FC), Color(0xFF7C3AED)),
    listOf(Color(0xFFFB923C), Color(0xFFEA580C)),
    listOf(Color(0xFF2DD4BF), Color(0xFF0D9488)),
    listOf(Color(0xFFF472B6), Color(0xFFDB2777)),
    listOf(Color(0xFF4ADE80), Color(0xFF16A34A)),
)

/**
 * 五子棋联机：CF 式房间大厅（6 位房间号 + 房间列表）。
 * 房主选 1V1（2 人）或 3V3（6 人，黑队/白队按入座顺序轮流出子）创建房间；
 * 大厅每 2 秒刷新未满房间，显示人数/缺几人，点击卡片或“加入”直接进房；
 * 满员自动开局，服务端校验当前座位、落子合法性并判五子连珠。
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
    var lobbyError by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var joiningCode by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var roomCode by remember { mutableStateOf<String?>(null) }
    var room by remember { mutableStateOf<GamesApi.RoomState?>(null) }
    var sending by remember { mutableStateOf(false) }
    var creatingMode by rememberSaveable { mutableIntStateOf(2) }
    var roomTitle by rememberSaveable { mutableStateOf("") }
    var rooms by remember { mutableStateOf<List<GamesApi.RoomSummary>>(emptyList()) }
    var roomsLoaded by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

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

    // 大厅轮询：页面可见时每 2 秒刷新未满房间
    LaunchedEffect(roomCode, refreshTick, lifecycleOwner) {
        if (roomCode != null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (roomCode == null) {
                val res = withContext(Dispatchers.IO) { GamesApi.listRooms(uid, "gomoku") }
                res.onSuccess {
                    rooms = it
                    roomsLoaded = true
                    lobbyError = ""
                }.onFailure {
                    roomsLoaded = true
                    if (lobbyError.isBlank()) lobbyError = "大厅刷新失败，稍后自动重试"
                }
                delay(2000)
            }
        }
    }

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
            val player = if (m.side == 1) GOMOKU_XJTU else GOMOKU_SJTU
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

    fun enterRoom(st: GamesApi.RoomState) {
        appliedMoves = 0
        soundSeq = -1
        outcome = GomokuOutcome.ONGOING
        board.clear()
        version++
        room = st
        roomCode = st.code
        error = ""
        lobbyError = ""
    }

    fun createRoom() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                GamesApi.createRoom(
                    uid = uid,
                    name = nick,
                    maxPlayers = creatingMode,
                    title = roomTitle.trim().ifBlank { "${nick}的房间" },
                )
            }
            busy = false
            res.onSuccess { enterRoom(it) }.onFailure { error = "创建失败：${roomError(it.message)}" }
        }
    }

    fun joinRoom(code: String) {
        if (busy || joiningCode.isNotBlank()) return
        if (code.length != 6) {
            error = roomError("bad_code")
            return
        }
        joiningCode = code
        busy = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) { GamesApi.joinRoom(code, uid, nick) }
            busy = false
            joiningCode = ""
            res.onSuccess { enterRoom(it) }.onFailure {
                error = roomError(it.message)
                refreshTick++
            }
        }
    }

    if (roomCode == null) {
        GameShell(
            "五子棋 · 联机大厅",
            onBack,
            "1V1 / 3V3 · 满员自动开局",
        ) {
            if (!GameCloud.enabled) {
                Text(
                    "联机服务暂未开通",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@GameShell
            }
            OnlineIdentityCard(nick = nick, onEditNick = { editNick = true })
            JoinRoomCodeCard(
                code = codeInput,
                onCodeChange = { codeInput = it },
                joining = joiningCode.isNotBlank(),
                enabled = joiningCode.isBlank() && !busy,
                onJoin = { joinRoom(codeInput) },
            )
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            }
            CreateRoomCard(
                nick = nick,
                mode = creatingMode,
                onModeChange = { creatingMode = it },
                roomTitle = roomTitle,
                onRoomTitleChange = { roomTitle = it.take(16) },
                busy = busy,
                onCreate = { createRoom() },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("房间大厅", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                if (rooms.isNotEmpty()) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(rooms.size.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton({ refreshTick++ }, enabled = !busy) { Text("刷新") }
            }
            if (rooms.isEmpty()) {
                EmptyLobbyCard(loading = !roomsLoaded)
            } else {
                rooms.forEach { item ->
                    LobbyRoomCard(
                        room = item,
                        joining = joiningCode == item.code,
                        enabled = joiningCode.isBlank() && !busy,
                        onJoin = { joinRoom(item.code) },
                    )
                }
            }
            if (lobbyError.isNotBlank()) {
                Text(lobbyError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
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
        cur.status == "waiting" -> "等待加入 · 还缺 ${cur.missing} 人"
        cur.status == "playing" -> when {
            cur.isMyTurn -> "轮到你落子（${if (cur.yourSide == 1) "黑队" else "白队"}）"
            cur.yourSide == cur.turn -> "队友 ${cur.turnName.ifBlank { "队友" }} 落子中…"
            else -> "等待 ${cur.turnName.ifBlank { "对方" }} 落子…"
        }
        cur.status == "finished" -> when (outcome) {
            GomokuOutcome.DRAW -> "棋盘下满，平局"
            GomokuOutcome.XJTU_WIN -> if (cur.teamSize > 1) "我方获胜！五子连珠" else "你赢了！五子连珠"
            GomokuOutcome.SJTU_WIN -> if (cur.teamSize > 1) "对方获胜，再来一局" else "对方赢了，再来一局"
            else -> "对局结束"
        }
        cur.status == "cancelled" -> "房间已关闭"
        else -> ""
    }

    GameShell(
        "五子棋 · 房间 ${roomCode.orEmpty()}",
        { leaveRoom() },
        if (cur?.status == "waiting") "满员自动开局 · 30 分钟无活动失效" else "退出视为认输",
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
            RoomHeroCard(room = r, roomCode = roomCode.orEmpty())
            if (r != null) WaitingRoster(r)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatChip(
                    "我执",
                    if (r.teamSize > 1) "${if (r.yourSide == 1) "黑队" else "白队"} · 座位 ${r.yourSeat + 1}/${r.maxPlayers}"
                    else if (r.yourSide == 1) "黑（先手）" else "白（后手）",
                    Modifier.weight(1f),
                )
                StatChip("手数", r.moves.size.toString(), Modifier.weight(1f))
            }
            val finished = r.status == "finished"
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (finished) Color(0xFF2E9B6E).copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    if (!finished) StoneDot(if (r.yourSide == 1) 1 else 2, 18.dp)
                    Text(
                        statusText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = if (finished) Color(0xFF2E9B6E) else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFE2C88F))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val now = room ?: return@detectTapGestures
                            if (now.status != "playing" || sending || !now.isMyTurn) return@detectTapGestures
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

private fun modeLabel(maxPlayers: Int): String = if (maxPlayers >= 6) "3V3" else "1V1"

@Composable
private fun OnlineAvatar(
    name: String?,
    size: Dp,
    colors: List<Color> = SeatGradients[0],
) {
    val filled = !name.isNullOrBlank()
    val label = if (filled) name.orEmpty().trim().take(1).ifBlank { "玩" } else "+"
    Box(
        Modifier.size(size).clip(CircleShape).background(
            if (filled) Brush.linearGradient(colors)
            else Brush.linearGradient(listOf(Color(0x228A8A93), Color(0x338A8A93))),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (filled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun StoneDot(side: Int, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        if (side == 1) {
            drawCircle(Color(0xFF17181B), radius, center)
            drawCircle(Color.White.copy(alpha = 0.28f), radius, center, style = Stroke(1.dp.toPx()))
        } else {
            drawCircle(Color(0xFFF7F7FA), radius, center)
            drawCircle(Color(0x33000000), radius, center, style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun SmallTag(text: String, color: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun OnlineIdentityCard(nick: String, onEditNick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OnlineAvatar(nick, 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("我的昵称", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(nick, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                    .clickable(onClick = onEditNick)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text("改昵称", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun SixDigitCodeField(
    code: String,
    enabled: Boolean,
    onCodeChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val activeIndex = if (focused) code.length.coerceIn(0, 5) else -1
    BasicTextField(
        value = code,
        onValueChange = { raw -> onCodeChange(raw.filter { it.isDigit() }.take(6)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        cursorBrush = SolidColor(Color.Transparent),
        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged { focused = it.isFocused },
        decorationBox = { innerTextField ->
            Box(
                Modifier.fillMaxWidth().clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                ) { focusRequester.requestFocus() },
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (i in 0 until 6) {
                        val digit = code.getOrNull(i)?.toString().orEmpty()
                        val active = i == activeIndex
                        Box(
                            Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(13.dp))
                                .background(if (active) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.14f))
                                .then(
                                    if (active) Modifier.border(1.5.dp, Color.White, RoundedCornerShape(13.dp))
                                    else Modifier,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (digit.isNotEmpty()) {
                                Text(digit, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            } else if (active) {
                                Box(
                                    Modifier.width(2.dp).height(22.dp).clip(RoundedCornerShape(1.dp))
                                        .background(Color.White.copy(alpha = 0.9f)),
                                )
                            }
                        }
                    }
                }
                Box(Modifier.size(1.dp)) { innerTextField() }
            }
        },
    )
}

@Composable
private fun JoinRoomCodeCard(
    code: String,
    onCodeChange: (String) -> Unit,
    joining: Boolean,
    enabled: Boolean,
    onJoin: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(OnlineBlue, Color(0xFF5B6CF6))))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GameAppIcon(GameArt.GOMOKU, size = 38.dp, shadow = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("输入房间号加入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("6 位数字", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
            }
        }
        SixDigitCodeField(
            code = code,
            enabled = enabled,
            onCodeChange = onCodeChange,
            onDone = { if (code.length == 6) onJoin() },
        )
        Button(
            onClick = onJoin,
            enabled = enabled && code.length == 6,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = OnlineBlue,
                disabledContainerColor = Color.White.copy(alpha = 0.22f),
                disabledContentColor = Color.White.copy(alpha = 0.62f),
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
        ) {
            Text(if (joining) "加入中…" else "加入房间", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ModeChoiceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val dark = LocalIsDarkTheme.current
    val idleBg = if (dark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f) else Color(0xFFF3F5F9)
    Box(
        modifier.clip(shape)
            .background(if (selected) Brush.linearGradient(colors) else Brush.linearGradient(listOf(idleBg, idleBg)))
            .border(
                1.dp,
                if (selected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                if (selected) {
                    Box(
                        Modifier.size(18.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                }
            }
            Text(
                subtitle,
                fontSize = 11.sp,
                color = if (selected) Color.White.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreateRoomCard(
    nick: String,
    mode: Int,
    onModeChange: (Int) -> Unit,
    roomTitle: String,
    onRoomTitleChange: (String) -> Unit,
    busy: Boolean,
    onCreate: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(OnlineBlue),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Text("创建房间", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModeChoiceCard(
                    title = "1V1",
                    subtitle = "2 人 · 黑方先手",
                    selected = mode == 2,
                    colors = listOf(OnlineBlue, Color(0xFF1E5FD6)),
                    modifier = Modifier.weight(1f),
                ) { onModeChange(2) }
                ModeChoiceCard(
                    title = "3V3",
                    subtitle = "6 人 · 两队轮流",
                    selected = mode == 6,
                    colors = listOf(Color(0xFF8B5CF6), Color(0xFF5B21B6)),
                    modifier = Modifier.weight(1f),
                ) { onModeChange(6) }
            }
            OutlinedTextField(
                value = roomTitle,
                onValueChange = onRoomTitleChange,
                label = { Text("房间名（选填）") },
                placeholder = { Text("${nick}的房间") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onCreate,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = OnlineBlue, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
            ) {
                Text(if (busy) "创建中…" else "创建房间", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EmptyLobbyCard(loading: Boolean) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GameAppIcon(GameArt.GOMOKU, size = 56.dp, shadow = false)
            Text(
                if (loading) "正在加载房间…" else "还没有空房间",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!loading) {
                Text("创建一个，等朋友来", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LobbyRoomCard(
    room: GamesApi.RoomSummary,
    joining: Boolean,
    enabled: Boolean,
    onJoin: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val pressFade = rememberCardPressFade(interaction)
    val isTeam = room.maxPlayers >= 6
    val accentStart = if (isTeam) Color(0xFF8B5CF6) else OnlineBlue
    val accentEnd = if (isTeam) Color(0xFF6D28D9) else Color(0xFF1E5FD6)
    val cardBg = if (dark) Color(0xFF1B1F26) else Color.White
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val missingBg = if (dark) Color(0x33FB923C) else Color(0xFFFFF0E2)
    val missingColor = if (dark) Color(0xFFFDBA74) else OnlineOrange
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer { scaleX = press.value; scaleY = press.value; alpha = pressFade }
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.26f else 0.10f),
            )
            .clip(shape)
            .background(cardBg)
            .border(1.dp, borderColor, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onJoin,
            ),
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(accentStart, accentEnd))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(modeLabel(room.maxPlayers), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        room.title.ifBlank { "${room.hostName}的房间" },
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "房主 ${room.hostName} · 房间 ${room.code}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(missingBg)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        "缺 ${room.missing} 人",
                        color = missingColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val seats = room.maxPlayers.coerceIn(2, 6)
                val avatarSize = if (seats <= 2) 34.dp else 28.dp
                for (seat in 0 until seats) {
                    val player = room.players.firstOrNull { it.seat == seat }
                    OnlineAvatar(player?.name, avatarSize, SeatGradients[seat % SeatGradients.size])
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "${room.playerCount}/${room.maxPlayers} 人",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (room.missing > 0) "还缺 ${room.missing} 人，满员自动开局" else "已满员，自动开局",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onJoin,
                    enabled = enabled,
                    modifier = Modifier.height(38.dp),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = accentStart, contentColor = Color.White),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) {
                    Text(
                        when {
                            joining -> "加入中…"
                            room.joined -> "回到房间"
                            else -> "加入"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun RoomHeroCard(room: GamesApi.RoomState?, roomCode: String) {
    val maxPlayers = room?.maxPlayers ?: 2
    val playerCount = room?.playerCount ?: 1
    val missing = (maxPlayers - playerCount).coerceAtLeast(0)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(OnlineBlue, Color(0xFF6D5EF7)))),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val step = 30.dp.toPx()
            var x = step
            while (x < size.width) {
                drawLine(Color.White.copy(alpha = 0.07f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                x += step
            }
            var y = step
            while (y < size.height) {
                drawLine(Color.White.copy(alpha = 0.07f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += step
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    modeLabel(maxPlayers),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.20f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Text(
                    room?.title ?: "房间",
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text("房间号", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
            Text(
                roomCode,
                color = Color.White,
                fontSize = 40.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 7.sp,
                maxLines = 1,
            )
            Text(
                if (missing > 0) "$playerCount/$maxPlayers 人 · 还缺 $missing 人" else "$playerCount/$maxPlayers 人 · 即将开局",
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TeamRosterHeader(title: String, subtitle: String, black: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StoneDot(if (black) 1 else 2, 18.dp)
        Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WaitingRoster(room: GamesApi.RoomState) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (room.teamSize <= 1) {
                val black = room.players.firstOrNull { it.seat == 0 }
                val white = room.players.firstOrNull { it.seat == 1 }
                RosterSlot("黑方 · 先手", black?.name, black?.you == true, black?.host == true, SeatGradients[0], stoneSide = 1)
                RosterSlot("白方 · 后手", white?.name, white?.you == true, white?.host == true, SeatGradients[1], stoneSide = 2)
            } else {
                TeamRosterHeader("黑队", "先手", black = true)
                listOf(0, 2, 4).forEach { seat ->
                    val p = room.players.firstOrNull { it.seat == seat }
                    RosterSlot("黑队 ${seat / 2 + 1} 号位", p?.name, p?.you == true, p?.host == true, SeatGradients[seat % SeatGradients.size])
                }
                Spacer(Modifier.height(2.dp))
                TeamRosterHeader("白队", "后手", black = false)
                listOf(1, 3, 5).forEach { seat ->
                    val p = room.players.firstOrNull { it.seat == seat }
                    RosterSlot("白队 ${(seat + 1) / 2} 号位", p?.name, p?.you == true, p?.host == true, SeatGradients[seat % SeatGradients.size])
                }
            }
        }
    }
}

@Composable
private fun RosterSlot(
    label: String,
    name: String?,
    you: Boolean,
    host: Boolean,
    colors: List<Color>,
    stoneSide: Int? = null,
) {
    val dark = LocalIsDarkTheme.current
    val filled = !name.isNullOrBlank()
    val shape = RoundedCornerShape(16.dp)
    val bg = if (filled) {
        if (dark) colors.last().copy(alpha = 0.24f) else colors.first().copy(alpha = 0.10f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
    }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(bg).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (stoneSide != null) StoneDot(stoneSide, 26.dp) else OnlineAvatar(name, 34.dp, colors)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (filled) name.orEmpty() else "等待加入…",
                fontSize = 14.sp,
                fontWeight = if (filled) FontWeight.Bold else FontWeight.Normal,
                color = if (filled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (host) SmallTag("房主", OnlineViolet)
        if (you) SmallTag("我", OnlineBlue)
    }
}

private fun roomError(code: String?): String = when (code) {
    "room_not_found" -> "房间号不存在，核对一下"
    "room_full" -> "房间已满或对局已开始"
    "room_expired" -> "房间已过期"
    "bad_code" -> "房间号需为 6 位数字"
    "bad_room_size" -> "房间人数不支持"
    "not_your_turn" -> "还没轮到你"
    "seq_conflict" -> "局面已更新，请按最新棋盘落子"
    "not_playing" -> "对局未开始或已结束"
    "timeout" -> "网络超时，稍后重试"
    "failed to connect to" -> "网络连接失败，稍后重试"
    else -> "网络开小差了，稍后重试"
}
