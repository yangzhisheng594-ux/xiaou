package com.openschedule.app

import com.openschedule.app.go.GoAi
import com.openschedule.app.go.GoGameState
import com.openschedule.app.go.GoPhase
import com.openschedule.app.go.Stone
import com.openschedule.app.xiangqi.engine.Side
import com.openschedule.app.xiangqi.engine.XiangqiAi
import com.openschedule.app.xiangqi.engine.XiangqiGame
import com.openschedule.app.xiangqi.rules.Position
import org.junit.Assert.assertEquals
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
}