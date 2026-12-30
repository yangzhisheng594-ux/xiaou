package com.openschedule.app

import com.openschedule.app.games.G2048Dir
import com.openschedule.app.games.G2048State
import com.openschedule.app.games.G2048TileKind
import com.openschedule.app.games.G2048UiTile
import com.openschedule.app.games.g2048ApplyMove
import com.openschedule.app.games.g2048CanMove
import com.openschedule.app.games.g2048Move
import com.openschedule.app.games.g2048MoveSfx
import com.openschedule.app.games.g2048NextTiles
import com.openschedule.app.games.g2048PopRate
import com.openschedule.app.games.g2048SfxEvents
import com.openschedule.app.games.g2048Spawn
import com.openschedule.app.games.g2048TraceMove
import com.openschedule.app.games.resolveG2048Swipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 合成华农 2048：规则 + 对齐岱宗 GPA 2048 的音效事件表。 */
class Game2048Test {
    private fun board(vararg rows: IntArray): List<Int> = rows.flatMap { it.toList() }

    private fun fixedRandom(seed: Int = 1) = Random(seed)

    @Test fun mergesEachTileOnlyOncePerMove() {
        val b = board(
            intArrayOf(2, 2, 2, 2),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        )
        val res = g2048Move(b, G2048Dir.LEFT)
        assertTrue(res.moved)
        assertEquals(listOf(4, 4, 0, 0), res.board.take(4))
        assertEquals(8, res.gained)
    }

    @Test fun rightAndDownMovesPackToOppositeEdge() {
        val b = board(
            intArrayOf(2, 0, 0, 2),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(4, 0, 0, 0),
            intArrayOf(4, 0, 0, 0),
        )
        assertEquals(listOf(0, 0, 0, 4), g2048Move(b, G2048Dir.RIGHT).board.take(4))
        val down = g2048Move(b, G2048Dir.DOWN).board
        assertEquals(8, down[3 * 4 + 0])
        assertEquals(2, down[2 * 4 + 0])
        assertEquals(2, down[3 * 4 + 3])
    }

    @Test fun maxTileDoesNotMergeAndFullMaxBoardIsOver() {
        val b = board(
            intArrayOf(2048, 2048, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        )
        val res = g2048Move(b, G2048Dir.LEFT)
        assertFalse(res.moved)
        assertEquals(b, res.board)

        val full = List(16) { 2048 }
        assertFalse(g2048CanMove(full))
    }

    @Test fun swipeNeedsThresholdAndPicksDominantAxis() {
        assertNull(resolveG2048Swipe(10f, 5f, 24f))
        assertNull(resolveG2048Swipe(-23f, 23f, 24f))
        assertEquals(G2048Dir.RIGHT, resolveG2048Swipe(30f, 0f, 24f))
        assertEquals(G2048Dir.LEFT, resolveG2048Swipe(-30f, 0f, 24f))
        assertEquals(G2048Dir.DOWN, resolveG2048Swipe(0f, 30f, 24f))
        assertEquals(G2048Dir.UP, resolveG2048Swipe(0f, -30f, 24f))
        assertEquals(G2048Dir.RIGHT, resolveG2048Swipe(26f, 12f, 24f))
    }

    @Test fun popRateFollowsElevenLevelChainFromDToAPlus() {
        val expected = mapOf(
            4 to 0.88f, 8 to 0.96f, 16 to 1.04f, 32 to 1.12f, 64 to 1.20f,
            128 to 1.28f, 256 to 1.36f, 512 to 1.44f, 1024 to 1.52f, 2048 to 1.60f,
        )
        for ((value, rate) in expected) {
            assertEquals("value=$value", rate, g2048PopRate(value), 0.0001f)
        }
    }

    @Test fun moveWithoutMergePlaysOnlySwishAt035() {
        val before = G2048State(board = board(
            intArrayOf(2, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        ))
        val after = g2048ApplyMove(before, G2048Dir.RIGHT, fixedRandom())
        val events = g2048SfxEvents(before, after, topMergedValue = null)
        assertEquals(1, events.size)
        val e = events[0]
        assertEquals("SWISH", e.sfx)
        assertEquals(0.35f, e.volume, 0.0001f)
        assertEquals(1f, e.rate, 0.0001f)
    }

    @Test fun mergePlaysSinglePopWithLevelRate() {
        val before = G2048State(board = board(
            intArrayOf(2, 2, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        ))
        val after = g2048ApplyMove(before, G2048Dir.LEFT, fixedRandom())
        val events = g2048SfxEvents(before, after, topMergedValue = 4)
        assertEquals(1, events.size)
        assertEquals("POP", events[0].sfx)
        assertEquals(0.8f, events[0].volume, 0.0001f)
        assertEquals(0.88f, events[0].rate, 0.0001f)
        assertTrue(after.score == 4)

        // 最高档 2048 合并：rate 1.6
        val top = g2048MoveSfx(2048)
        assertEquals("POP", top.sfx)
        assertEquals(1.6f, top.rate, 0.0001f)
    }

    @Test fun invalidMoveIsSilent() {
        val before = G2048State(board = board(
            intArrayOf(2, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        ))
        val after = g2048ApplyMove(before, G2048Dir.LEFT, fixedRandom())
        assertEquals(before, after)
        assertTrue(g2048SfxEvents(before, after, null).isEmpty())
    }

    @Test fun firstAPlusPlaysTadaOnlyOnce() {
        val before = G2048State(board = board(
            intArrayOf(1024, 1024, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        ))
        val after = g2048ApplyMove(before, G2048Dir.LEFT, fixedRandom())
        assertTrue(after.hasWon)
        val events = g2048SfxEvents(before, after, topMergedValue = 2048)
        assertEquals(listOf("POP", "TADA"), events.map { it.sfx })
        assertEquals(1f, events[1].volume, 0.0001f)
        assertEquals(1.6f, events[0].rate, 0.0001f)

        // 已经赢过之后再怎么合都不再 TADA
        val later = before.copy(hasWon = true)
        val laterAfter = g2048ApplyMove(later, G2048Dir.LEFT, fixedRandom())
        assertEquals(listOf("POP"), g2048SfxEvents(later, laterAfter, 2048).map { it.sfx })
    }

    @Test fun gameOverPlaysSadTromboneAt08() {
        val before = G2048State(board = board(
            intArrayOf(2, 2, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        ))
        val after = g2048ApplyMove(before, G2048Dir.LEFT, fixedRandom()).copy(isOver = true)
        val events = g2048SfxEvents(before, after, topMergedValue = 4)
        assertEquals(listOf("POP", "SAD_TROMBONE"), events.map { it.sfx })
        assertEquals(0.8f, events[1].volume, 0.0001f)
    }

    @Test fun traceAndNextTilesBuildGhostMergedAndSpawn() {
        val before = board(
            intArrayOf(2, 2, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0),
        )
        val trace = g2048TraceMove(before, G2048Dir.LEFT)
        assertEquals(listOf(0 to 0, 1 to 0), trace.map { it.from to it.to })
        assertTrue(trace.all { it.merged })
        val after = g2048ApplyMove(G2048State(board = before), G2048Dir.LEFT, fixedRandom())
        val moved = g2048Move(before, G2048Dir.LEFT).board
        val tiles = listOf(
            G2048UiTile(1, 2, 0, G2048TileKind.STILL, 0),
            G2048UiTile(2, 2, 1, G2048TileKind.STILL, 0),
        )
        val (next, nextId) = g2048NextTiles(tiles, moved, after.board, trace, stamp = 1, nextId = 3)
        assertEquals(4L, nextId)
        val ghost = next.single { it.kind == G2048TileKind.GHOST }
        val merged = next.single { it.kind == G2048TileKind.MERGED }
        val spawn = next.single { it.kind == G2048TileKind.SPAWN }
        assertEquals(2, ghost.value)
        assertEquals(0, ghost.index)
        assertEquals(4, merged.value)
        assertEquals(0, merged.index)
        assertEquals(1, merged.id)
        assertTrue(spawn.index in 1..3)
        assertEquals(after.board[spawn.index], spawn.value)
    }

    @Test fun spawnNeverProducesInvalidTile() {
        var b = List(16) { 0 }
        val rnd = Random(42)
        repeat(16) { b = g2048Spawn(b, rnd) }
        assertTrue(b.all { it == 2 || it == 4 })
        assertTrue(g2048Spawn(b, rnd) === b)
    }
}