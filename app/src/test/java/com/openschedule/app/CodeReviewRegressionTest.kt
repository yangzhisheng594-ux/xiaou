package com.openschedule.app

import com.openschedule.app.xiangqi.rules.Board
import com.openschedule.app.xiangqi.rules.Move
import com.openschedule.app.xiangqi.rules.Piece
import com.openschedule.app.xiangqi.rules.Position
import com.openschedule.core.model.WeekMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CodeReviewRegressionTest {
    @Test fun fenRestoreClearsStalePieces() {
        val board = Board()
        val fen = "4k4/9/9/9/9/9/9/9/9/4K4 w - - 0 1"
        assertTrue(board.restoreFromFEN(fen))
        for (y in 0 until Board.BOARD_PIECE_HEIGHT) {
            for (x in 0 until Board.BOARD_PIECE_WIDTH) {
                val expected = when {
                    x == 4 && y == 0 -> Piece.BJIANG
                    x == 4 && y == 9 -> Piece.WSHUAI
                    else -> Piece.EMPTY
                }
                assertEquals(expected, board.getPieceByPosition(x, y))
            }
        }
    }

    @Test fun fenRejectsMalformedWithoutCorruptingBoard() {
        val board = Board()
        val before = board.toFENString()
        assertFalse(board.restoreFromFEN("9/9/9/9/9/9/9/9/9/9/9 w - - 0 1"))
        assertFalse(board.restoreFromFEN("9/9/9/9/9/9/9/9/9/9/9"))
        assertFalse(board.restoreFromFEN("8K1/9/9/9/9/9/9/9/9/9 w - - 0 1"))
        assertFalse(board.restoreFromFEN("K/9/9/9/9/9/9/9/9/9 w - - 0 1"))
        assertFalse(board.restoreFromFEN("9/9/9/9/9/9/9/9/9 w - - 0 1"))
        assertFalse(board.restoreFromFEN("4k4/9/9/9/9/9/9/9/9/4K4 w - - 0 x"))
        assertEquals(before, board.toFENString())
    }

    @Test fun fenAcceptsExtraWhitespace() {
        val board = Board()
        assertTrue(board.restoreFromFEN("  4k4/9/9/9/9/9/9/9/9/4K4   w  -  -  0  1  "))
        assertEquals(Piece.WSHUAI, board.getPieceByPosition(4, 9))
        assertEquals(Piece.BJIANG, board.getPieceByPosition(4, 0))
    }

    @Test fun invalidUcciDoesNotMutateMove() {
        val board = Board()
        val move = Move(Position(0, 9), Position(0, 8), board)
        assertFalse(move.fromUCCIString("a0z9"))
        assertEquals(Position(0, 9), move.fromPosition)
        assertEquals(Position(0, 8), move.toPosition)
        assertTrue(move.fromUCCIString("a0a1"))
        assertEquals(Position(0, 9), move.fromPosition)
        assertEquals(Position(0, 8), move.toPosition)
    }

    @Test fun weekMathHandlesZeroTotalWeeks() {
        val date = LocalDate.of(2026, 12, 30)
        assertEquals(1, WeekMath.currentWeek(date, LocalDate.of(2026, 8, 31), 0, 1))
        assertEquals(1, WeekMath.currentWeek(date, null, 0, 1))
    }
}