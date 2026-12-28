package com.openschedule.app.go

import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * 9 路围棋的本地启发式 AI。
 * 不做蒙特卡洛，只看每手试下后的提子、气数、打吃/救棋和地盘位置；
 * 足够陪新手/休闲对局，算力开销也固定在毫秒级。
 */
object GoAi {
    fun findMove(board: GoBoard, ai: Stone, rng: Random = Random.Default): GoPoint? {
        if (ai == Stone.EMPTY) return null
        val n = board.size
        val opp = ai.opponent()
        var stoneCount = 0
        for (y in 0 until n) for (x in 0 until n) if (board.stoneAt(x, y) != Stone.EMPTY) stoneCount++
        var best: GoPoint? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (y in 0 until n) for (x in 0 until n) {
            if (board.stoneAt(x, y) != Stone.EMPTY) continue
            val trial = board.deepCopy()
            val result = trial.play(x, y, ai)
            if (result !is PlayResult.Success) continue
            val captured = result.captured
            val libs = trial.libertiesAt(x, y)
            if (captured == 0 && libs <= 1) continue

            var ownNei = 0
            var oppNei = 0
            var emptyNei = 0
            var atariBonus = 0
            var saveBonus = 0
            val seenSave = HashSet<GoPoint>()
            for ((nx, ny) in neighbors(x, y, n)) {
                when (board.stoneAt(nx, ny)) {
                    ai -> {
                        ownNei++
                        val before = board.libertiesAt(nx, ny)
                        if (before == 1 && seenSave.add(GoPoint(nx, ny))) {
                            val after = trial.libertiesAt(nx, ny)
                            if (after >= 2) saveBonus += 36
                        }
                    }
                    opp -> {
                        oppNei++
                        val before = board.libertiesAt(nx, ny)
                        val after = trial.libertiesAt(nx, ny)
                        if (before == 2 && after == 1) atariBonus += 18
                        else if (before == 1 && after == 0) atariBonus += 20
                    }
                    else -> emptyNei++
                }
            }
            // 不替自己填眼，也不往自己已经围住的空里乱下
            if (captured == 0 && oppNei == 0 && ownNei >= 3 && libs <= 1) continue

            val edgeDist = min(min(x, n - 1 - x), min(y, n - 1 - y))
            val centerPull = (n / 2 - abs(x - n / 2) - abs(y - n / 2))
            var score = 0.0
            score += captured * 130.0
            score += libs.coerceAtMost(5) * 5.0
            score += atariBonus + saveBonus
            score += ownNei * 2.5 + oppNei * 2.5 + emptyNei * 0.8
            score += centerPull * 3.0
            if (edgeDist == 0) score -= if (stoneCount < 30) 14.0 else 5.0
            if (stoneCount < 12 && x in 2..6 && y in 2..6) score += 4.0
            if (captured == 0 && ownNei + oppNei == 0) score -= 8.0
            score += rng.nextDouble() * 2.5

            if (score > bestScore) {
                bestScore = score
                best = GoPoint(x, y)
            }
        }
        if (stoneCount >= 45 && bestScore < 0.0) return null
        return best
    }

    private fun neighbors(x: Int, y: Int, n: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(4)
        if (x > 0) out.add(x - 1 to y)
        if (x < n - 1) out.add(x + 1 to y)
        if (y > 0) out.add(x to y - 1)
        if (y < n - 1) out.add(x to y + 1)
        return out
    }
}