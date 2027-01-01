package com.openschedule.app

import kotlinx.coroutines.delay

/**
 * 人机对战的最短思考展示时间：AI 算得太快时补足等待，避免机器瞬间落子。
 * 调用方在开始思考时记下 [System.nanoTime]，算完落子前调用本函数。
 */
internal suspend fun waitAiThink(startedAtNanos: Long, minVisibleMs: Long) {
    val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000L
    val remain = minVisibleMs - elapsedMs
    if (remain > 0) delay(remain)
}
