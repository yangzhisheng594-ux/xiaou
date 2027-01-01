package com.openschedule.app.xiangqi.engine

import com.openschedule.app.xiangqi.rules.Board
import com.openschedule.app.xiangqi.rules.Move
import com.openschedule.app.xiangqi.rules.Piece
import com.openschedule.app.xiangqi.rules.Position
import com.openschedule.app.xiangqi.rules.Rule
import kotlin.math.abs
import kotlin.random.Random

/** 四档人机强度：逐档加深搜索，低档在靠前着法里保留随机选择。 */
enum class XiangqiDifficulty(
    val label: String,
    val maxDepth: Int,
    val timeMs: Long,
    val topChoices: Int,
) {
    EASY("简单", 1, 250L, 5),
    MEDIUM("中等", 2, 550L, 3),
    HARD("难", 3, 1_050L, 1),
    EXPERT("困难", 4, 1_600L, 1),
}

/** 人机象棋：负极大 + Alpha-Beta，带时间上限，保证低端机也不会卡死。 */
object XiangqiAi {
    private const val MATE = 1_000_000
    private const val INF = 10_000_000

    private class SearchTimeout : RuntimeException()

    private var nodes = 0

    fun findMove(snapshot: XiangqiSnapshot, side: Side, timeMs: Long = 1200L): Pair<Position, Position>? =
        findMove(snapshot, side, XiangqiDifficulty.HARD, timeMs)

    fun findMove(
        snapshot: XiangqiSnapshot,
        side: Side,
        difficulty: XiangqiDifficulty,
        timeMsOverride: Long? = null,
    ): Pair<Position, Position>? {
        val board = Board().apply {
            clear()
            for (y in 0 until Board.BOARD_PIECE_HEIGHT) {
                for (x in 0 until Board.BOARD_PIECE_WIDTH) {
                    setPieceByPosition(x, y, snapshot.pieces[y][x])
                }
            }
            bRedGo = side == Side.RED
        }
        val rootMoves = legalMoves(board, side)
        if (rootMoves.isEmpty()) return null
        if (rootMoves.size == 1) return rootMoves[0].fromPosition!! to rootMoves[0].toPosition!!

        val timeMs = timeMsOverride ?: difficulty.timeMs
        val deadline = System.nanoTime() + timeMs * 1_000_000L
        var bestMove = rootMoves.first()
        var bestScore = -INF
        var lastScored: List<Pair<Move, Int>> = emptyList()
        nodes = 0
        for (depth in 1..difficulty.maxDepth) {
            try {
                val ordered = orderMoves(board, rootMoves)
                var alpha = -INF
                val scored = ArrayList<Pair<Move, Int>>(ordered.size)
                for (m in ordered) {
                    val child = applyMove(board, m)
                    val score = -negamax(child, side.opposite, depth - 1, -INF, -alpha, deadline, 1)
                    scored.add(m to score)
                    if (score > alpha) alpha = score
                }
                val sorted = scored.sortedByDescending { it.second }
                lastScored = sorted
                bestMove = sorted.first().first
                bestScore = sorted.first().second
                if (bestScore > MATE / 2) break
            } catch (_: SearchTimeout) {
                break
            }
        }
        val chosen = if (difficulty.topChoices > 1 && lastScored.size > 1) {
            val pool = lastScored.take(difficulty.topChoices.coerceAtMost(lastScored.size))
            // 用局面哈希固定种子：同一局面结果可复现，不同局面会自然换着下。
            val rng = Random(snapshot.hashCode() * 31 + side.ordinal)
            pool[rng.nextInt(pool.size)].first
        } else {
            bestMove
        }
        return chosen.fromPosition!! to chosen.toPosition!!
    }

    private fun negamax(
        board: Board,
        side: Side,
        depth: Int,
        alphaIn: Int,
        beta: Int,
        deadline: Long,
        ply: Int,
    ): Int {
        nodes++
        if (nodes and 31 == 0 && System.nanoTime() > deadline) throw SearchTimeout()
        val moves = legalMoves(board, side)
        if (moves.isEmpty()) return -MATE + ply
        if (depth <= 0) return evaluate(board, side)

        var alpha = alphaIn
        var best = -INF
        for (m in orderMoves(board, moves)) {
            val child = applyMove(board, m)
            val score = -negamax(child, side.opposite, depth - 1, -beta, -alpha, deadline, ply + 1)
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        return best
    }

    private fun legalMoves(board: Board, side: Side): List<Move> {
        val out = ArrayList<Move>(48)
        val king = side.kingPiece
        for (y in 0 until Board.BOARD_PIECE_HEIGHT) {
            for (x in 0 until Board.BOARD_PIECE_WIDTH) {
                val p = board.getPieceByPosition(x, y)
                if (!Piece.isValid(p)) continue
                if (side == Side.RED && !Piece.isRed(p)) continue
                if (side == Side.BLACK && !Piece.isBlack(p)) continue
                val from = Position(x, y)
                for (to in Rule.PossibleToPositions(p, x, y, board)) {
                    val mv = Move(from, to)
                    if (Rule.isLegalMove(king, mv, board)) out.add(mv)
                }
            }
        }
        return out
    }

    private fun orderMoves(board: Board, moves: List<Move>): List<Move> {
        return moves.sortedByDescending { m ->
            val target = board.getPieceByPosition(m.toPosition!!)
            if (Piece.isValid(target)) pieceValue(target) else 0
        }
    }

    private fun applyMove(board: Board, move: Move): Board {
        val from = move.fromPosition!!
        val to = move.toPosition!!
        val piece = board.getPieceByPosition(from)
        val next = Board(board)
        next.setPieceByPosition(to.x, to.y, piece)
        next.setPieceByPosition(from.x, from.y, Piece.EMPTY)
        next.bRedGo = !next.bRedGo
        next.rounds += 1
        return next
    }

    private fun pieceValue(p: Int): Int = when (p) {
        Piece.WSHUAI, Piece.BJIANG -> 10000
        Piece.WJU, Piece.BJU -> 900
        Piece.WPAO, Piece.BPAO -> 450
        Piece.WMA, Piece.BMA -> 400
        Piece.WXIANG, Piece.BXIANG -> 200
        Piece.WSHI, Piece.BSHI -> 200
        Piece.WBING, Piece.BZU -> 100
        else -> 0
    }

    /** 从 [side] 视角评估：子力 + 兵过河/占中 + 马炮占中。 */
    private fun evaluate(board: Board, side: Side): Int {
        var redScore = 0
        for (y in 0 until Board.BOARD_PIECE_HEIGHT) {
            for (x in 0 until Board.BOARD_PIECE_WIDTH) {
                val p = board.getPieceByPosition(x, y)
                if (!Piece.isValid(p)) continue
                val red = Piece.isRed(p)
                var v = pieceValue(p)
                when (p) {
                    Piece.WBING -> {
                        if (y <= 4) v += 35 + (4 - y) * 12
                        if (x == 4) v += 12
                    }
                    Piece.BZU -> {
                        if (y >= 5) v += 35 + (y - 5) * 12
                        if (x == 4) v += 12
                    }
                    Piece.WMA, Piece.BMA, Piece.WPAO, Piece.BPAO -> {
                        v += (4 - abs(x - 4)) * 4
                    }
                }
                if (red) redScore += v else redScore -= v
            }
        }
        return if (side == Side.RED) redScore else -redScore
    }
}