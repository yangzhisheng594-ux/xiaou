package com.openschedule.app.go

import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/** 四档人机强度：从只看眼前的贪心到带对手反击评估的两层判断。 */
enum class GoDifficulty(
    val label: String,
    val randomSpread: Double,
    val topRandomChoices: Int,
) {
    EASY("简单", 18.0, 5),
    MEDIUM("中等", 6.0, 2),
    HARD("难", 1.5, 1),
    EXPERT("困难", 0.4, 1),
}

/**
 * 9 路围棋的本地启发式 AI。
 * 不做蒙特卡洛，只看每手试下后的提子、气数、打吃/救棋和地盘位置；
 * 足够陪新手/休闲对局，算力开销也固定在毫秒级。
 *
 * 四档差异：
 * - 简单：高随机扰动，在前 5 个候选里随机挑，偶尔会下缓手。
 * - 中等：少量随机，基本选当前评分最高的一手。
 * - 难：降低随机，并评估落子后己方是否会被打吃。
 * - 困难：在难的基础上，再看一眼对手下一手能提多少子。
 */
object GoAi {
    fun findMove(
        board: GoBoard,
        ai: Stone,
        rng: Random = Random.Default,
        difficulty: GoDifficulty = GoDifficulty.HARD,
    ): GoPoint? {
        if (ai == Stone.EMPTY) return null
        if (board.isFull()) return null
        val n = board.size
        val opp = ai.opponent()
        var stoneCount = 0
        for (y in 0 until n) for (x in 0 until n) if (board.stoneAt(x, y) != Stone.EMPTY) stoneCount++

        val captureWeight = when (difficulty) {
            GoDifficulty.EASY -> 90.0
            GoDifficulty.MEDIUM, GoDifficulty.HARD -> 130.0
            GoDifficulty.EXPERT -> 155.0
        }
        val libWeight = if (difficulty == GoDifficulty.EXPERT) 6.0 else 5.0
        val atariWeight = when (difficulty) {
            GoDifficulty.EASY -> 0.4
            GoDifficulty.MEDIUM -> 0.7
            GoDifficulty.HARD -> 1.0
            GoDifficulty.EXPERT -> 1.2
        }
        val saveWeight = when (difficulty) {
            GoDifficulty.EASY -> 0.35
            GoDifficulty.MEDIUM -> 0.7
            GoDifficulty.HARD -> 1.0
            GoDifficulty.EXPERT -> 1.25
        }

        val candidates = ArrayList<Pair<GoPoint, Double>>()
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
            score += captured * captureWeight
            score += libs.coerceAtMost(5) * libWeight
            score += atariBonus * atariWeight + saveBonus * saveWeight
            score += ownNei * 2.5 + oppNei * 2.5 + emptyNei * 0.8
            score += centerPull * 3.0
            if (edgeDist == 0) score -= if (stoneCount < 30) 14.0 else 5.0
            if (stoneCount < 12 && x in 2..6 && y in 2..6) score += 4.0
            if (captured == 0 && ownNei + oppNei == 0) score -= 8.0
            score += rng.nextDouble() * difficulty.randomSpread

            candidates.add(GoPoint(x, y) to score)
        }
        if (candidates.isEmpty()) return null
        candidates.sortByDescending { it.second }

        val pool = when (difficulty) {
            GoDifficulty.EASY -> candidates.take(min(difficulty.topRandomChoices, candidates.size))
            GoDifficulty.MEDIUM -> candidates.take(min(difficulty.topRandomChoices, candidates.size))
            GoDifficulty.HARD, GoDifficulty.EXPERT -> candidates.take(min(14, candidates.size))
        }

        val refined = if (difficulty == GoDifficulty.HARD || difficulty == GoDifficulty.EXPERT) {
            val threatWeight = if (difficulty == GoDifficulty.EXPERT) 95.0 else 45.0
            val riskWeight = if (difficulty == GoDifficulty.EXPERT) 12.0 else 5.0
            pool.map { (point, baseScore) ->
                val trial = board.deepCopy()
                val played = trial.play(point.x, point.y, ai)
                if (played !is PlayResult.Success) {
                    point to baseScore
                } else {
                    var adjusted = baseScore
                    adjusted -= ownAtariRisk(trial, ai) * riskWeight
                    adjusted -= bestImmediateCapture(trial, opp) * threatWeight
                    point to adjusted
                }
            }.sortedByDescending { it.second }
        } else {
            pool
        }

        if (stoneCount >= 45 && refined.first().second < 0.0) return null
        return when (difficulty) {
            GoDifficulty.EASY -> refined[rng.nextInt(refined.size)].first
            GoDifficulty.MEDIUM -> {
                if (refined.size > 1 && rng.nextDouble() < 0.35) refined[1 + rng.nextInt(refined.size - 1)].first
                else refined.first().first
            }
            GoDifficulty.HARD, GoDifficulty.EXPERT -> refined.first().first
        }
    }

    /** 落子后己方有多少颗棋子所在的棋块只剩一口气（被对面提走的直接风险）。 */
    private fun ownAtariRisk(board: GoBoard, ai: Stone): Int {
        var risk = 0
        val n = board.size
        for (y in 0 until n) for (x in 0 until n) {
            if (board.stoneAt(x, y) == ai && board.libertiesAt(x, y) == 1) risk++
        }
        return risk
    }

    /** 对手在现盘面下一手最多能直接提掉多少颗子。 */
    private fun bestImmediateCapture(board: GoBoard, opponent: Stone): Int {
        var best = 0
        val n = board.size
        for (y in 0 until n) for (x in 0 until n) {
            if (board.stoneAt(x, y) != Stone.EMPTY) continue
            val trial = board.deepCopy()
            val result = trial.play(x, y, opponent)
            if (result is PlayResult.Success && result.captured > best) best = result.captured
        }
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
