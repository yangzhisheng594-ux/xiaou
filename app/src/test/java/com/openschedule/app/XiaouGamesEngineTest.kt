package com.openschedule.app

import com.openschedule.app.go.GoAi
import com.openschedule.app.go.GoDifficulty
import com.openschedule.app.go.GoGameState
import com.openschedule.app.go.GoPhase
import com.openschedule.app.go.Stone
import com.openschedule.app.gomoku.GOMOKU_BOARD_SIZE
import com.openschedule.app.gomoku.GOMOKU_SJTU
import com.openschedule.app.gomoku.GOMOKU_XJTU
import com.openschedule.app.gomoku.GomokuAi
import com.openschedule.app.gomoku.GomokuBoard
import com.openschedule.app.gomoku.GomokuDifficulty
import com.openschedule.app.xiangqi.engine.Side
import com.openschedule.app.xiangqi.engine.XiangqiAi
import com.openschedule.app.xiangqi.engine.XiangqiDifficulty
import com.openschedule.app.xiangqi.engine.XiangqiGame
import com.openschedule.app.xiangqi.rules.Position
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XiaouGamesEngineTest {
    @Test fun xiangqiAiRepliesWithALegalMove() {
        val game = XiangqiGame()
        assertTrue(game.move(Position(1, 7), Position(4, 7)))
        val move = XiangqiAi.findMove(game.snapshot(), Side.BLACK, 1000L)
        assertNotNull(move)
        assertTrue(game.move(move!!.first, move.second))
        assertEquals(Side.RED, game.snapshot().sideToMove)
    }

    @Test fun goAiMovesOnItsOwnTurnWithoutTouchingOriginalBoard() {
        val state = GoGameState(9)
        state.tapIntersection(4, 4)
        val board = state.board
        val copy = board.deepCopy()
        assertTrue(copy.play(0, 0, Stone.WHITE) is com.openschedule.app.go.PlayResult.Success)
        assertEquals(Stone.EMPTY, board.stoneAt(0, 0))
        assertEquals(Stone.BLACK, board.stoneAt(4, 4))

        val move = GoAi.findMove(board, Stone.WHITE)
        assertNotNull(move)
        state.tapIntersection(move!!.x, move.y)
        assertEquals(Stone.WHITE, state.board.stoneAt(move.x, move.y))
        assertEquals(GoPhase.PLAYING, state.phase)
        assertEquals(Stone.BLACK, state.turn)
    }

    @Test fun allThreeGamesExposeFourDifficultyLevels() {
        val expected = listOf("简单", "中等", "难", "困难")
        assertEquals(expected, GomokuDifficulty.entries.map { it.label })
        assertEquals(expected, GoDifficulty.entries.map { it.label })
        assertEquals(expected, XiangqiDifficulty.entries.map { it.label })
    }

    @Test fun gomokuAiReturnsLegalMoveAtEveryDifficulty() {
        val board = GomokuBoard(GOMOKU_BOARD_SIZE)
        assertTrue(board.place(7, 7, GOMOKU_XJTU))
        for (level in GomokuDifficulty.entries) {
            val ai = GomokuAi(Random(7))
            val move = ai.findMove(
                board,
                GOMOKU_SJTU,
                level,
                if (level.timeoutMillis > 0) TimeSource.Monotonic.markNow() + level.timeoutMillis.milliseconds else null,
            )
            assertTrue("${level.label} 应返回棋盘内落点", board.isEmpty(move.first, move.second))
        }
    }

    @Test fun goAiReturnsLegalMoveAtEveryDifficulty() {
        val state = GoGameState(9)
        state.tapIntersection(4, 4)
        for (level in GoDifficulty.entries) {
            val move = GoAi.findMove(state.board, Stone.WHITE, Random(3), level)
            assertNotNull("${level.label} 应返回落点", move)
            assertTrue("${level.label} 落点应为空位", state.board.stoneAt(move!!.x, move.y) == Stone.EMPTY)
        }
    }

    @Test fun xiangqiAiReturnsLegalMoveAtEveryDifficulty() {
        for (level in XiangqiDifficulty.entries) {
            val game = XiangqiGame()
            assertTrue(game.move(Position(1, 7), Position(4, 7)))
            val move = XiangqiAi.findMove(game.snapshot(), Side.BLACK, level)
            assertNotNull("${level.label} 应返回着法", move)
            assertTrue("${level.label} 应返回合法着法", game.move(move!!.first, move.second))
        }
    }

    @Test fun goFullBoardAutoFinishesAndDeclaresWinner() {
        val state = GoGameState(3)
        val field = state.board.javaClass.getDeclaredField("cells")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val cells = field.get(state.board) as Array<Stone>
        for (i in cells.indices) {
            cells[i] = if (i % 2 == 0) Stone.BLACK else Stone.WHITE
        }
        assertTrue(state.board.isFull())
        state.pass()
        assertEquals(GoPhase.FINISHED, state.phase)
        assertNotNull(state.result)
        assertNotNull(state.winner)
        assertFalse(state.canUndo())
    }
}