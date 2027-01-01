package com.openschedule.app.games

import kotlin.math.ln
import kotlin.math.min
import kotlin.random.Random

/** 合成华农 2048 的纯规则层：不依赖 Android / Compose，单测直接在 JVM 跑。 */
const val G2048_SIZE = 4
const val G2048_MAX = 2048
const val G2048_UNDO_LIMIT = 3

enum class G2048Dir { LEFT, RIGHT, UP, DOWN }

enum class G2048TileKind { STILL, SPAWN, MERGED, GHOST }

/** 一局完整状态。「赢过」和盘面还有没有 2048 是两回事：第一次合出 2048 只庆祝一次。 */
data class G2048State(
    val board: List<Int> = List(G2048_SIZE * G2048_SIZE) { 0 },
    val score: Int = 0,
    val hasWon: Boolean = false,
    val isOver: Boolean = false,
)

data class G2048MoveResult(val board: List<Int>, val moved: Boolean, val gained: Int)

/** 一次移动里某一格的去向，合并的两格 [to] 相同，排在前面的（离目标端近的）留下来。 */
data class G2048TileMove(val from: Int, val to: Int, val merged: Boolean)

/** 画面上的方块：带稳定 id，滑动/合并/新块各自有状态。 */
data class G2048UiTile(val id: Long, val value: Int, val index: Int, val kind: G2048TileKind, val stamp: Int)

data class G2048Snapshot(val state: G2048State, val tiles: List<G2048UiTile>)

/** 一条待播放的音效事件（与岱宗 GPA 2048 的 Sfx 名对齐，UI 层按名字映射回 Sfx）。 */
data class G2048Sfx(val sfx: String, val volume: Float, val rate: Float)

fun g2048NewGame(random: Random = Random.Default): G2048State {
    var board = List(G2048_SIZE * G2048_SIZE) { 0 }
    board = g2048Spawn(board, random)
    board = g2048Spawn(board, random)
    return G2048State(board = board)
}

/** 随机空格生成新块：90% 是 2（种子），10% 是 4（嫩芽）。没空格原样返回。 */
fun g2048Spawn(board: List<Int>, random: Random): List<Int> {
    val empty = board.indices.filter { board[it] == 0 }
    if (empty.isEmpty()) return board
    val index = empty[random.nextInt(empty.size)]
    val value = if (random.nextInt(10) == 0) 4 else 2
    return board.toMutableList().also { it[index] = value }
}

fun g2048Move(board: List<Int>, dir: G2048Dir): G2048MoveResult {
    val out = MutableList(G2048_SIZE * G2048_SIZE) { 0 }
    var moved = false
    var gained = 0
    for (k in 0 until G2048_SIZE) {
        val positions = g2048LinePositions(k, dir)
        val values = positions.map { board[it] }.filter { it != 0 }
        val merged = mutableListOf<Int>()
        var i = 0
        while (i < values.size) {
            val cur = values[i]
            val next = values.getOrNull(i + 1)
            // 满级（2048）不参与合并：两个华中农业大学相遇只是并排放着
            if (next != null && next == cur && cur != G2048_MAX) {
                merged += cur * 2
                gained += cur * 2
                i += 2
            } else {
                merged += cur
                i += 1
            }
        }
        for ((slot, pos) in positions.withIndex()) {
            val v = merged.getOrElse(slot) { 0 }
            out[pos] = v
            if (v != board[pos]) moved = true
        }
    }
    return G2048MoveResult(out, moved, gained)
}

/** 第 [k] 条线上的格子下标，从压缩的目标端开始排（与 [g2048Move] 一致）。 */
internal fun g2048LinePositions(k: Int, dir: G2048Dir): List<Int> = when (dir) {
    G2048Dir.LEFT -> (0 until G2048_SIZE).map { c -> k * G2048_SIZE + c }
    G2048Dir.RIGHT -> (0 until G2048_SIZE).map { c -> k * G2048_SIZE + (G2048_SIZE - 1 - c) }
    G2048Dir.UP -> (0 until G2048_SIZE).map { r -> r * G2048_SIZE + k }
    G2048Dir.DOWN -> (0 until G2048_SIZE).map { r -> (G2048_SIZE - 1 - r) * G2048_SIZE + k }
}

/** 与 [g2048Move] 同一套规则，只记录每个非空格滑到哪——UI 做滑动/合并动画用。 */
fun g2048TraceMove(board: List<Int>, dir: G2048Dir): List<G2048TileMove> {
    val moves = mutableListOf<G2048TileMove>()
    for (k in 0 until G2048_SIZE) {
        val positions = g2048LinePositions(k, dir)
        val occupied = positions.filter { board[it] != 0 }
        var target = 0
        var i = 0
        while (i < occupied.size) {
            val cur = board[occupied[i]]
            val next = occupied.getOrNull(i + 1)?.let { board[it] }
            if (next != null && next == cur && cur != G2048_MAX) {
                moves += G2048TileMove(occupied[i], positions[target], merged = true)
                moves += G2048TileMove(occupied[i + 1], positions[target], merged = true)
                i += 2
            } else {
                moves += G2048TileMove(occupied[i], positions[target], merged = false)
                i += 1
            }
            target++
        }
    }
    return moves
}

/** 无路可走：棋盘满了且没有任何一对相邻同值（满级彼此相邻不算）能合并。 */
fun g2048CanMove(board: List<Int>): Boolean {
    if (board.any { it == 0 }) return true
    for (r in 0 until G2048_SIZE) {
        for (c in 0 until G2048_SIZE) {
            val v = board[r * G2048_SIZE + c]
            if (v == G2048_MAX) continue
            if (c + 1 < G2048_SIZE && board[r * G2048_SIZE + c + 1] == v) return true
            if (r + 1 < G2048_SIZE && board[(r + 1) * G2048_SIZE + c] == v) return true
        }
    }
    return false
}

fun g2048ApplyMove(state: G2048State, dir: G2048Dir, random: Random): G2048State {
    if (state.isOver) return state
    val res = g2048Move(state.board, dir)
    if (!res.moved) return state
    val spawned = g2048Spawn(res.board, random)
    val newScore = state.score + res.gained
    val justWon = !state.hasWon && spawned.any { it >= G2048_MAX }
    return G2048State(
        board = spawned,
        score = newScore,
        hasWon = state.hasWon || justWon,
        isOver = !g2048CanMove(spawned),
    )
}

/** 合并出的方块值 → 等级序号（2→0，4→1，…，2048→10），与岱宗 GPA 2048 的 11 档一一对应。 */
fun g2048LevelOf(value: Int): Int {
    if (value < 2) return 0
    return (ln(value.toDouble()) / ln(2.0)).toInt() - 1
}

/**
 * 合并成 [mergedValue] 档时的 POP 变调倍率：rate = 0.8 + level * 0.08，上限 1.6。
 * 4（D）→ 0.88，8→0.96，…，2048（A+）→ 1.60。
 */
fun g2048PopRate(mergedValue: Int): Float =
    min(1.6f, 0.8f + g2048LevelOf(mergedValue) * 0.08f)

/** 这一步的第一声：有合并只响一次 POP（按最高合并档变调），只是滑动就 SWISH（沙沙声）。 */
fun g2048MoveSfx(topMergedValue: Int?): G2048Sfx =
    if (topMergedValue == null) G2048Sfx("SWISH", 0.35f, 1f)
    else G2048Sfx("POP", 0.8f, g2048PopRate(topMergedValue))

/**
 * 照抄岱宗 GPA 2048 的整步音效编排：
 * - 无效滑动：静默；
 * - 有效移动：只响一声（POP 或 SWISH），不叠 CHIME/COIN/TICK；
 * - 最新一步导致无路可走：SAD_TROMBONE(0.8)；
 * - 第一次合成 2048：TADA(默认音量)。
 */
fun g2048SfxEvents(before: G2048State, after: G2048State, topMergedValue: Int?): List<G2048Sfx> {
    if (after.board == before.board) return emptyList()
    val out = mutableListOf(g2048MoveSfx(topMergedValue))
    if (after.isOver) out += G2048Sfx("SAD_TROMBONE", 0.8f, 1f)
    if (after.hasWon && !before.hasWon) out += G2048Sfx("TADA", 1f, 1f)
    return out
}

/** 拖动位移 → 滑动方向：超过阈值才响应，取位移绝对值更大的轴。 */
fun resolveG2048Swipe(dx: Float, dy: Float, thresholdPx: Float): G2048Dir? {
    if (kotlin.math.abs(dx) < thresholdPx && kotlin.math.abs(dy) < thresholdPx) return null
    return if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
        if (dx > 0) G2048Dir.RIGHT else G2048Dir.LEFT
    } else {
        if (dy > 0) G2048Dir.DOWN else G2048Dir.UP
    }
}

/**
 * 按 [trace] 把上一帧方块换算成下一帧：被吃掉的当 GHOST 垫底、留下的升一级当 MERGED、
 * 没合并的照常 STILL，再在 [afterBoard] 比 [movedBoard] 多出来的那一格补一个 SPAWN。
 * 返回（新方块列表, 下一个可用 id）。
 */
fun g2048NextTiles(
    tiles: List<G2048UiTile>,
    movedBoard: List<Int>,
    afterBoard: List<Int>,
    trace: List<G2048TileMove>,
    stamp: Int,
    nextId: Long,
): Pair<List<G2048UiTile>, Long> {
    var id = nextId
    val current = tiles.filter { it.kind != G2048TileKind.GHOST }.associateBy { it.index }
    val next = mutableListOf<G2048UiTile>()
    trace.groupBy { it.to }.forEach { (to, group) ->
        val first = current[group[0].from] ?: return@forEach
        if (group.size == 2) {
            val second = current[group[1].from] ?: return@forEach
            next += second.copy(index = to, kind = G2048TileKind.GHOST, stamp = stamp)
            next += first.copy(index = to, value = first.value * 2, kind = G2048TileKind.MERGED, stamp = stamp)
        } else {
            next += first.copy(index = to, kind = G2048TileKind.STILL, stamp = stamp)
        }
    }
    val spawnIndex = afterBoard.indices.firstOrNull { movedBoard[it] == 0 && afterBoard[it] != 0 }
    if (spawnIndex != null) {
        next += G2048UiTile(id++, afterBoard[spawnIndex], spawnIndex, G2048TileKind.SPAWN, stamp)
    }
    return next to id
}