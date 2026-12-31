package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

// 退房/认输请求不跟随时页面销毁而取消，否则退出瞬间队友/对手会被晾在房间里等超时。
private val onlineCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
            "创建 1V1 或 3V3 房间，或点大厅里的房间直接加入；满员自动开局",
        ) {
            if (!GameCloud.enabled) {
                Text(
                    "联机服务暂未开通：小游戏云服务地址配置好之后会自动出现在这里，本地人机 / 双人同屏照常能玩。",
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
                        Text(nick, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton({ editNick = true }) { Text("改昵称") }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("创建房间", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        FilterChip(creatingMode == 2, { creatingMode = 2 }, { Text("1V1") })
                        Spacer(Modifier.padding(horizontal = 2.dp))
                        FilterChip(creatingMode == 6, { creatingMode = 6 }, { Text("3V3") })
                    }
                    Text(
                        if (creatingMode == 2) "1V1 · 2 人 · 黑方先手" else "3V3 · 6 人 · 黑队/白队轮流落子",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = roomTitle,
                        onValueChange = { roomTitle = it.take(16) },
                        label = { Text("房间名（可不填）") },
                        placeholder = { Text("${nick}的房间") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { createRoom() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text(if (busy) "请稍候…" else "创建房间", fontSize = 16.sp) }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("房间大厅", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                TextButton({ refreshTick++ }, enabled = !busy) { Text("刷新") }
            }
            if (rooms.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (!roomsLoaded) "正在加载房间…" else "还没有未满的房间，创建一个等人来吧",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 14.dp),
                    )
                }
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

            Text("有房间号？直接加入", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw -> codeInput = raw.filter { it.isDigit() }.take(6) },
                    placeholder = { Text("6 位房间号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { joinRoom(codeInput) },
                    enabled = !busy && codeInput.length == 6,
                    modifier = Modifier.height(52.dp),
                ) { Text("加入") }
            }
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
        if (cur?.status == "waiting") "满员自动开局；房间 30 分钟无活动会自动失效" else "落子由服务端校验，当前座位每秒同步；中途退出视为认输",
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
                    Text(r?.title ?: "房间", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        roomCode.orEmpty(),
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 6.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                    val maxPlayers = r?.maxPlayers ?: 2
                    val playerCount = r?.playerCount ?: 1
                    Text(
                        "五子棋 · ${modeLabel(maxPlayers)} · $playerCount/$maxPlayers 人 · 还缺 ${(maxPlayers - playerCount).coerceAtLeast(0)} 人",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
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
private fun LobbyRoomCard(
    room: GamesApi.RoomSummary,
    joining: Boolean,
    enabled: Boolean,
    onJoin: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onJoin),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    room.title.ifBlank { "${room.hostName}的房间" },
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                ) {
                    Text(
                        "缺 ${room.missing} 人",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "五子棋 · ${modeLabel(room.maxPlayers)} · ${room.playerCount}/${room.maxPlayers} 人 · 房主 ${room.hostName}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "房间 ${room.code}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (room.players.isNotEmpty()) {
                Text(
                    room.players.joinToString(" · ") { p -> p.name + if (p.host) "（房主）" else "" },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "已有 ${room.playerCount} 人，满员自动开局",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onJoin, enabled = enabled, modifier = Modifier.height(38.dp)) {
                    Text(
                        when {
                            joining -> "加入中…"
                            room.joined -> "回到房间"
                            else -> "加入"
                        },
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaitingRoster(room: GamesApi.RoomState) {
    val teams = if (room.teamSize > 1) 2 else 1
    if (teams == 1) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RosterSlot("黑方（先手）", room.players.firstOrNull { it.seat == 0 }?.name, room.players.firstOrNull { it.seat == 0 }?.you == true)
                RosterSlot("白方（后手）", room.players.firstOrNull { it.seat == 1 }?.name, room.players.firstOrNull { it.seat == 1 }?.you == true)
            }
        }
        return
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("黑队（先手）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            listOf(0, 2, 4).forEach { seat ->
                val p = room.players.firstOrNull { it.seat == seat }
                RosterSlot("黑队 ${seat / 2 + 1} 号位", p?.name, p?.you == true, p?.host == true)
            }
            Spacer(Modifier.height(2.dp))
            Text("白队（后手）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            listOf(1, 3, 5).forEach { seat ->
                val p = room.players.firstOrNull { it.seat == seat }
                RosterSlot("白队 ${(seat + 1) / 2} 号位", p?.name, p?.you == true, p?.host == true)
            }
            Text("同队按 1→2→3 号位轮流出子", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RosterSlot(label: String, name: String?, you: Boolean, host: Boolean = false) {
    val suffix = buildString {
        if (host) append(" · 房主")
        if (you) append(" · 我")
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            if (name.isNullOrBlank()) "等待加入" else name + suffix,
            fontSize = 13.sp,
            fontWeight = if (name.isNullOrBlank()) FontWeight.Normal else FontWeight.SemiBold,
            color = if (name.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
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
