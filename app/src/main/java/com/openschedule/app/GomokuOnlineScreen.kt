package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import com.openschedule.app.go.GoBoard
import com.openschedule.app.go.Stone
import com.openschedule.app.gomoku.GOMOKU_BOARD_SIZE
import com.openschedule.app.gomoku.GOMOKU_EMPTY
import com.openschedule.app.gomoku.GOMOKU_SJTU
import com.openschedule.app.gomoku.GOMOKU_XJTU
import com.openschedule.app.gomoku.GomokuBoard
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics
import com.openschedule.app.xiangqi.rules.Board
import com.openschedule.app.xiangqi.rules.Move
import com.openschedule.app.xiangqi.rules.Piece
import com.openschedule.app.xiangqi.rules.Position
import com.openschedule.app.xiangqi.rules.Rule
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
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

internal enum class BoardOnlineGame(
    val id: String,
    val label: String,
    val art: GameArt,
    val accent: Color,
    val help: String,
    val firstSide: String,
    val secondSide: String,
    val action: String,
) {
    GOMOKU("gomoku", "五子棋", GameArt.GOMOKU, Color(0xFF1E8FD8), "五子连珠获胜 · 退出视为认输", "黑", "白", "落子"),
    GO("go", "围棋", GameArt.GO, Color(0xFF14B8A6), "9 路围棋 · 连续两次虚手自动数子 · 退出视为认输", "黑", "白", "落子"),
    XIANGQI("xiangqi", "中国象棋", GameArt.XIANGQI, Color(0xFFC81E1E), "红先黑后 · 将死或困毙判负 · 退出视为认输", "红", "黑", "走棋"),
    TIC("tic", "井字棋", GameArt.TIC, Color(0xFF0EA5E9), "三子连线获胜 · 退出视为认输", "X", "O", "落子");

    fun sideName(side: Int): String = if (side == 1) firstSide else secondSide

    companion object {
        fun fromId(id: String?): BoardOnlineGame? = entries.firstOrNull { it.id == id }
    }
}

@Composable
internal fun GomokuOnlineScreen(onBack: () -> Unit) {
    BoardOnlineScreen(BoardOnlineGame.GOMOKU, onBack)
}

/**
 * 棋类联机：统一房间大厅（五子棋 / 围棋 / 中国象棋 / 井字棋），6 位房间号 + 房间列表。
 * 房主选 1V1（2 人）或 3V3（6 人，两队按入座顺序轮流出子）创建房间；
 * 满员自动开局，服务端按对应棋种校验落子/走棋并判胜负。
 */
@Composable
internal fun BoardOnlineScreen(game: BoardOnlineGame, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberGameHaptics()
    val scope = rememberCoroutineScope()
    val uid = remember { GameCloud.uid(context) }
    var selectedGameId by rememberSaveable { mutableStateOf(game.id) }
    val selectedGame = remember(selectedGameId) { BoardOnlineGame.fromId(selectedGameId) ?: game }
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

    val gomokuBoard = remember { GomokuBoard() }
    var goBoard by remember { mutableStateOf(GoBoard(9)) }
    var xqBoard by remember { mutableStateOf(Board()) }
    var ticCells by remember { mutableStateOf(List(9) { 0 }) }
    var xqSelected by remember { mutableStateOf<Position?>(null) }
    var xqTargets by remember { mutableStateOf<List<Position>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    var appliedMoves by remember { mutableIntStateOf(0) }
    var soundSeq by remember { mutableIntStateOf(-1) }

    fun resetBoards() {
        gomokuBoard.clear()
        goBoard = GoBoard(9)
        xqBoard = Board()
        ticCells = List(9) { 0 }
        xqSelected = null
        xqTargets = emptyList()
        appliedMoves = 0
        soundSeq = -1
        version++
    }

    fun leaveRoom() {
        val code = roomCode ?: return
        val status = room?.status
        roomCode = null
        room = null
        resetBoards()
        error = ""
        onlineCleanupScope.launch {
            if (status == "playing") GamesApi.roomResign(code, uid) else GamesApi.roomLeave(code, uid)
        }
    }

    BackHandler { if (roomCode != null) leaveRoom() else onBack() }

    // 大厅轮询：页面可见时每 2 秒刷新当前棋种的未满房间
    LaunchedEffect(roomCode, refreshTick, lifecycleOwner, selectedGameId) {
        if (roomCode != null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (roomCode == null) {
                val res = withContext(Dispatchers.IO) { GamesApi.listRooms(uid, selectedGame.id) }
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

    // 房间着法 → 本地棋盘（按棋种从房间的 moves 重放，保证和服务端一致）
    val cur = room
    LaunchedEffect(cur?.seq, cur?.status, cur?.game) {
        val r = cur ?: return@LaunchedEffect
        val g = BoardOnlineGame.fromId(r.game) ?: BoardOnlineGame.GOMOKU
        val grew = r.moves.size > appliedMoves
        gomokuBoard.clear()
        val nextGo = GoBoard(9)
        val nextXq = Board()
        val nextTic = MutableList(9) { 0 }
        for (m in r.moves) {
            when (g) {
                BoardOnlineGame.GOMOKU -> {
                    if (m.x in 0 until GOMOKU_BOARD_SIZE && m.y in 0 until GOMOKU_BOARD_SIZE) {
                        gomokuBoard.place(m.y, m.x, if (m.side == 1) GOMOKU_XJTU else GOMOKU_SJTU)
                    }
                }
                BoardOnlineGame.GO -> {
                    if (m.pass) nextGo.pass()
                    else nextGo.play(m.x, m.y, if (m.side == 1) Stone.BLACK else Stone.WHITE)
                }
                BoardOnlineGame.XIANGQI -> {
                    val tx = m.toX
                    val ty = m.toY
                    if (tx != null && ty != null) nextXq.doMove(Move(Position(m.x, m.y), Position(tx, ty)))
                }
                BoardOnlineGame.TIC -> {
                    if (m.x in 0..2 && m.y in 0..2) nextTic[m.y * 3 + m.x] = m.side
                }
            }
        }
        when (g) {
            BoardOnlineGame.GO -> goBoard = nextGo
            BoardOnlineGame.XIANGQI -> xqBoard = nextXq
            BoardOnlineGame.TIC -> ticCells = nextTic
            else -> Unit
        }
        appliedMoves = r.moves.size
        xqSelected = null
        xqTargets = emptyList()
        version++
        if (grew && r.moves.isNotEmpty()) {
            haptics.tick()
            GameSound.play(Sfx.KNOCK, 0.75f, if (r.moves.last().side == r.yourSide) 1f else 0.9f)
        }
        val w = r.winner
        if (r.status == "finished" && w != null && soundSeq != r.seq) {
            soundSeq = r.seq
            when (w) {
                0 -> GameSound.play(Sfx.POP, 0.65f)
                r.yourSide -> { haptics.success(); GameSound.play(Sfx.TADA, 0.85f) }
                else -> { haptics.error(); GameSound.play(Sfx.SAD_TROMBONE, 0.65f) }
            }
        }
    }

    fun enterRoom(st: GamesApi.RoomState) {
        BoardOnlineGame.fromId(st.game)?.let { if (it.id != selectedGameId) selectedGameId = it.id }
        resetBoards()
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
                    game = selectedGame.id,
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
            "棋类 · 联机大厅",
            onBack,
            "五子棋 / 围棋 / 中国象棋 / 井字棋 · 1V1 / 3V3",
        ) {
            if (!GameCloud.enabled) {
                Text(
                    "联机服务暂未开通",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@GameShell
            }
            GameSelectorRow(
                selected = selectedGame,
                onSelect = { g ->
                    if (g.id != selectedGameId) {
                        selectedGameId = g.id
                        rooms = emptyList()
                        roomsLoaded = false
                        lobbyError = ""
                        error = ""
                        refreshTick++
                    }
                },
            )
            OnlineIdentityCard(nick = nick, onEditNick = { editNick = true })
            JoinRoomCodeCard(
                game = selectedGame,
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
                game = selectedGame,
                nick = nick,
                mode = creatingMode,
                onModeChange = { creatingMode = it },
                roomTitle = roomTitle,
                onRoomTitleChange = { roomTitle = it.take(16) },
                busy = busy,
                onCreate = { createRoom() },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${selectedGame.label} · 房间大厅", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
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
                EmptyLobbyCard(game = selectedGame, loading = !roomsLoaded)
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

    val roomGame = BoardOnlineGame.fromId(cur?.game) ?: selectedGame
    val statusText = when {
        cur == null -> "正在连接房间…"
        cur.status == "waiting" -> "等待加入 · 还缺 ${cur.missing} 人"
        cur.status == "playing" -> when {
            cur.isMyTurn -> "轮到你${roomGame.action}（${roomGame.sideName(cur.yourSide)}${if (cur.teamSize > 1) "队" else ""}）"
            cur.yourSide == cur.turn -> "队友 ${cur.turnName.ifBlank { "队友" }} ${roomGame.action}中…"
            else -> "等待 ${cur.turnName.ifBlank { "对方" }} ${roomGame.action}…"
        }
        cur.status == "finished" -> when (cur.winner) {
            0 -> "平局"
            cur.yourSide -> if (cur.teamSize > 1) "我方获胜！" else "你赢了！"
            else -> if (cur.teamSize > 1) "对方获胜，再来一局" else "对方赢了，再来一局"
        }
        cur.status == "cancelled" -> "房间已关闭"
        else -> ""
    }

    fun sendMove(x: Int, y: Int, toX: Int? = null, toY: Int? = null) {
        val now = room ?: return
        if (sending) return
        sending = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                GamesApi.roomMove(now.code, uid, now.seq, x, y, toX, toY)
            }
            res.onFailure { e ->
                val code = e.message.orEmpty()
                if (code != "seq_conflict" && code != "not_your_turn") {
                    error = "${roomGame.action}失败：${roomError(code)}"
                }
            }
            withContext(Dispatchers.IO) { GamesApi.roomState(now.code, uid) }.onSuccess { st ->
                if (roomCode == now.code) room = st
            }
            sending = false
        }
    }

    GameShell(
        "${roomGame.label} · 房间 ${roomCode.orEmpty()}",
        { leaveRoom() },
        if (cur?.status == "waiting") "满员自动开局 · 30 分钟无活动失效" else roomGame.help,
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
            RoomHeroCard(game = roomGame, room = r, roomCode = roomCode.orEmpty())
            if (r != null) WaitingRoster(r, roomGame)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatChip(
                    "我执",
                    if (r.teamSize > 1) "${roomGame.sideName(r.yourSide)}队 · 座位 ${r.yourSeat + 1}/${r.maxPlayers}"
                    else "${roomGame.sideName(r.yourSide)}（${if (r.yourSide == 1) "先手" else "后手"}）",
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
                    if (!finished) OnlineSideDot(roomGame, r.yourSide, 18.dp)
                    Text(
                        statusText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = if (finished) Color(0xFF2E9B6E) else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            val playable = r.status == "playing" && !sending && r.isMyTurn
            if (roomGame == BoardOnlineGame.GO) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ sendMove(-1, -1) }, enabled = playable) { Text("虚手") }
                }
            }
            when (roomGame) {
                BoardOnlineGame.GOMOKU -> OnlineGomokuBoard(
                    board = gomokuBoard,
                    enabled = playable,
                    version = version,
                    onTap = { row, col ->
                        if (gomokuBoard.isEmpty(row, col)) sendMove(col, row)
                    },
                )
                BoardOnlineGame.GO -> OnlineGoBoard(
                    board = goBoard,
                    enabled = playable,
                    version = version,
                    onTap = { x, y -> sendMove(x, y) },
                )
                BoardOnlineGame.XIANGQI -> OnlineXiangqiBoard(
                    board = xqBoard,
                    selected = xqSelected,
                    targets = xqTargets,
                    lastMove = r.moves.lastOrNull(),
                    enabled = playable,
                    version = version,
                    onTap = { x, y ->
                        if (playable) {
                            val from = xqSelected
                            val tapped = Position(x, y)
                            if (from != null && xqTargets.any { it.x == x && it.y == y }) {
                                xqSelected = null
                                xqTargets = emptyList()
                                sendMove(from.x, from.y, x, y)
                            } else {
                                val piece = xqBoard.getPieceByPosition(x, y)
                                val mine = if (r.yourSide == 1) Piece.isRed(piece) else Piece.isBlack(piece)
                                if (Piece.isValid(piece) && mine) {
                                    val sideKing = if (r.yourSide == 1) Piece.WSHUAI else Piece.BJIANG
                                    xqSelected = tapped
                                    xqTargets = Rule.PossibleToPositions(piece, x, y, xqBoard)
                                        .filter { Rule.isLegalMove(sideKing, Move(Position(x, y), it), xqBoard) }
                                    haptics.tick()
                                } else {
                                    xqSelected = null
                                    xqTargets = emptyList()
                                }
                                version++
                            }
                        }
                    },
                )
                BoardOnlineGame.TIC -> OnlineTicBoard(
                    cells = ticCells,
                    enabled = playable,
                    onTap = { x, y ->
                        if (ticCells.getOrNull(y * 3 + x) == 0) sendMove(x, y)
                    },
                )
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
private fun GameSelectorRow(selected: BoardOnlineGame, onSelect: (BoardOnlineGame) -> Unit) {
    val dark = LocalIsDarkTheme.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoardOnlineGame.entries.forEach { g ->
            val isSelected = g == selected
            val shape = RoundedCornerShape(50)
            val idleBg = if (dark) Color(0xFF232832) else Color.White
            Row(
                Modifier.clip(shape)
                    .background(
                        if (isSelected) Brush.linearGradient(listOf(g.accent, g.accent.copy(alpha = 0.82f)))
                        else Brush.linearGradient(listOf(idleBg, idleBg)),
                    )
                    .border(
                        1.dp,
                        if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        shape,
                    )
                    .clickable { onSelect(g) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GameAppIcon(g.art, size = 22.dp, shadow = false)
                Text(
                    g.label,
                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun OnlineSideDot(game: BoardOnlineGame, side: Int, size: Dp = 18.dp) {
    when (game) {
        BoardOnlineGame.GOMOKU, BoardOnlineGame.GO -> StoneDot(side, size)
        BoardOnlineGame.XIANGQI -> Box(
            Modifier.size(size).clip(CircleShape)
                .background(if (side == 1) Color(0xFFC81E1E) else Color(0xFF232327)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (side == 1) "帅" else "将",
                color = Color.White,
                fontSize = (size.value * 0.48f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
        BoardOnlineGame.TIC -> Text(
            if (side == 1) "✕" else "○",
            color = if (side == 1) OnlineBlue else MaterialTheme.colorScheme.onSurface,
            fontSize = (size.value * 0.9f).sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun OnlineGomokuBoard(
    board: GomokuBoard,
    enabled: Boolean,
    version: Int,
    onTap: (row: Int, col: Int) -> Unit,
) {
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFE2C88F))
            .pointerInput(enabled) {
                detectTapGestures { offset ->
                    if (!enabled) return@detectTapGestures
                    val cell = size.width / GOMOKU_BOARD_SIZE.toFloat()
                    val pad = cell / 2f
                    val col = ((offset.x - pad) / cell).roundToInt()
                    val row = ((offset.y - pad) / cell).roundToInt()
                    if (row in 0 until GOMOKU_BOARD_SIZE && col in 0 until GOMOKU_BOARD_SIZE) {
                        onTap(row, col)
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
        if (tick < 0) drawCircle(Color.Transparent, 0f, Offset.Zero)
    }
}

@Composable
private fun OnlineGoBoard(
    board: GoBoard,
    enabled: Boolean,
    version: Int,
    onTap: (x: Int, y: Int) -> Unit,
) {
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFD9B87C))
            .pointerInput(enabled) {
                detectTapGestures { offset ->
                    if (!enabled) return@detectTapGestures
                    val cell = size.width / 9.6f
                    val pad = cell * 0.8f
                    val x = ((offset.x - pad) / cell).roundToInt()
                    val y = ((offset.y - pad) / cell).roundToInt()
                    if (x in 0..8 && y in 0..8) onTap(x, y)
                }
            },
    ) {
        val tick = version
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
        val last = board.lastMove
        for (y in 0..8) for (x in 0..8) {
            val stone = board.stoneAt(x, y)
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
        }
        if (tick < 0) drawCircle(Color.Transparent, 0f, Offset.Zero)
    }
}

@Composable
private fun OnlineXiangqiBoard(
    board: Board,
    selected: Position?,
    targets: List<Position>,
    lastMove: GamesApi.RoomMove?,
    enabled: Boolean,
    version: Int,
    onTap: (x: Int, y: Int) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF1D9A8))
            .pointerInput(enabled, selected, targets, version) {
                detectTapGestures { offset ->
                    if (!enabled) return@detectTapGestures
                    val cell = min(size.width / 9.1f, size.height / 10.1f)
                    val padX = (size.width - cell * 8f) / 2f
                    val padY = (size.height - cell * 9f) / 2f
                    val x = ((offset.x - padX) / cell).roundToInt()
                    val y = ((offset.y - padY) / cell).roundToInt()
                    if (x in 0..8 && y in 0..9) onTap(x, y)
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
        for (y in 0..9) drawLine(line, p(0, y), p(8, y), strokeWidth = stroke)
        for (x in 0..8) {
            if (x == 0 || x == 8) {
                drawLine(line, p(x, 0), p(x, 9), strokeWidth = stroke)
            } else {
                drawLine(line, p(x, 0), p(x, 4), strokeWidth = stroke)
                drawLine(line, p(x, 5), p(x, 9), strokeWidth = stroke)
            }
        }
        drawRect(line, topLeft = p(0, 0), size = androidx.compose.ui.geometry.Size(cell * 8f, cell * 9f), style = Stroke(stroke * 1.4f))
        drawLine(line, p(3, 0), p(5, 2), strokeWidth = stroke)
        drawLine(line, p(5, 0), p(3, 2), strokeWidth = stroke)
        drawLine(line, p(3, 7), p(5, 9), strokeWidth = stroke)
        drawLine(line, p(5, 7), p(3, 9), strokeWidth = stroke)
        val riverColor = line.copy(alpha = 0.7f)
        val riverStyle = TextStyle(fontSize = (cell * 0.42f).toSp(), color = riverColor, fontWeight = FontWeight.Bold)
        val leftLayout = textMeasurer.measure("楚河", riverStyle)
        val rightLayout = textMeasurer.measure("汉界", riverStyle)
        drawText(leftLayout, topLeft = Offset(p(2, 4).x - leftLayout.size.width / 2f, p(0, 4).y + cell * 0.5f - leftLayout.size.height / 2f))
        drawText(rightLayout, topLeft = Offset(p(6, 4).x - rightLayout.size.width / 2f, p(0, 4).y + cell * 0.5f - rightLayout.size.height / 2f))
        for (t in targets) {
            val center = p(t.x, t.y)
            if (board.getPieceByPosition(t.x, t.y) == Piece.EMPTY) {
                drawCircle(Color(0xFF2E9B6E).copy(alpha = 0.55f), radius = cell * 0.14f, center = center)
            } else {
                drawCircle(Color(0xFF2E9B6E).copy(alpha = 0.75f), radius = cell * 0.48f, center = center, style = Stroke(stroke * 1.6f))
            }
        }
        val pieceStyleSize = (cell * 0.54f).toSp()
        for (y in 0..9) for (x in 0..8) {
            val piece = board.getPieceByPosition(x, y)
            if (piece == Piece.EMPTY) continue
            val center = p(x, y)
            val radius = cell * 0.42f
            val red = Piece.isRed(piece)
            drawCircle(Color(0xFFFFF6E3), radius = radius, center = center)
            drawCircle(if (red) Color(0xFFB8322A) else Color(0xFF2C2C31), radius = radius * 0.82f, center = center, style = Stroke(stroke * 1.5f))
            if (selected?.x == x && selected.y == y) {
                drawCircle(Color(0xFF6DAFFD), radius = radius * 1.08f, center = center, style = Stroke(stroke * 2.2f))
            }
            if (lastMove?.toX == x && lastMove.toY == y) {
                drawCircle(Color(0xFF2E9B6E), radius = cell * 0.07f, center = Offset(center.x + radius * 0.72f, center.y - radius * 0.72f))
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
        if (tick < 0) drawCircle(Color.Transparent, 0f, Offset.Zero)
    }
}

@Composable
private fun OnlineTicBoard(
    cells: List<Int>,
    enabled: Boolean,
    onTap: (x: Int, y: Int) -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    Column(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp))
            .background(if (dark) Color(0xFF1D222B) else Color(0xFFEEF2F7))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (r in 0 until 3) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0 until 3) {
                    val index = r * 3 + c
                    val value = cells.getOrElse(index) { 0 }
                    Surface(
                        onClick = { onTap(c, r) },
                        enabled = enabled && value == 0,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (value == 0) MaterialTheme.colorScheme.surface
                        else if (dark) Color(0xFF223044) else Color(0xFFEAF3FF),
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
    game: BoardOnlineGame,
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
            GameAppIcon(game.art, size = 38.dp, shadow = false)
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
    game: BoardOnlineGame,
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
                    subtitle = "2 人 · ${game.sideName(1)}先手",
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
private fun EmptyLobbyCard(game: BoardOnlineGame, loading: Boolean) {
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
            if (loading) {
                XiaouLoader(size = 32.dp)
            } else {
                GameAppIcon(game.art, size = 56.dp, shadow = false)
            }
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
    val roomGame = BoardOnlineGame.fromId(room.game) ?: BoardOnlineGame.GOMOKU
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
                        "${roomGame.label} · 房主 ${room.hostName} · 房间 ${room.code}",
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
private fun RoomHeroCard(game: BoardOnlineGame, room: GamesApi.RoomState?, roomCode: String) {
    val maxPlayers = room?.maxPlayers ?: 2
    val playerCount = room?.playerCount ?: 1
    val missing = (maxPlayers - playerCount).coerceAtLeast(0)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(game.accent, Color(0xFF6D5EF7)))),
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
                    game.label,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.24f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Text(
                    modeLabel(maxPlayers),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Text(
                    room?.title ?: "房间",
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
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
private fun TeamRosterHeader(game: BoardOnlineGame, side: Int, title: String, subtitle: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OnlineSideDot(game, side, 18.dp)
        Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WaitingRoster(room: GamesApi.RoomState, game: BoardOnlineGame) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (room.teamSize <= 1) {
                val first = room.players.firstOrNull { it.seat == 0 }
                val second = room.players.firstOrNull { it.seat == 1 }
                RosterSlot("${game.sideName(1)}方 · 先手", first?.name, first?.you == true, first?.host == true, SeatGradients[0], game = game, side = 1)
                RosterSlot("${game.sideName(2)}方 · 后手", second?.name, second?.you == true, second?.host == true, SeatGradients[1], game = game, side = 2)
            } else {
                TeamRosterHeader(game, 1, "${game.sideName(1)}队", "先手")
                listOf(0, 2, 4).forEach { seat ->
                    val p = room.players.firstOrNull { it.seat == seat }
                    RosterSlot("${game.sideName(1)}队 ${seat / 2 + 1} 号位", p?.name, p?.you == true, p?.host == true, SeatGradients[seat % SeatGradients.size])
                }
                Spacer(Modifier.height(2.dp))
                TeamRosterHeader(game, 2, "${game.sideName(2)}队", "后手")
                listOf(1, 3, 5).forEach { seat ->
                    val p = room.players.firstOrNull { it.seat == seat }
                    RosterSlot("${game.sideName(2)}队 ${(seat + 1) / 2} 号位", p?.name, p?.you == true, p?.host == true, SeatGradients[seat % SeatGradients.size])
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
    game: BoardOnlineGame? = null,
    side: Int? = null,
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
        if (side != null && game != null) OnlineSideDot(game, side, 26.dp) else OnlineAvatar(name, 34.dp, colors)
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
    "bad_uid" -> "身份信息失效，重启小U再试"
    "unknown_game" -> "暂不支持这个棋种的联机"
    "bad_room_size" -> "房间人数不支持"
    "code_exhausted" -> "房间号已用完，稍后再试"
    "room_not_found" -> "房间号不存在，核对一下"
    "room_full" -> "房间已满或对局已开始"
    "room_expired" -> "房间已过期"
    "bad_code" -> "房间号需为 6 位数字"
    "bad_room_size" -> "房间人数不支持"
    "not_your_turn" -> "还没轮到你"
    "seq_conflict" -> "局面已更新，请按最新棋盘落子"
    "not_playing" -> "对局未开始或已结束"
    "bad_point" -> "落点不合法"
    "cell_taken" -> "这个位置已经有棋子了"
    "suicide" -> "不能下自杀手"
    "ko" -> "打劫禁着：不能马上提回"
    "illegal_move" -> "这步棋不合规则"
    "self_check" -> "不能送将"
    "bad_state" -> "棋局状态异常，请重新开局"
    "timeout" -> "网络超时，稍后重试"
    "failed to connect to" -> "网络连接失败，稍后重试"
    else -> "网络开小差了，稍后重试"
}
