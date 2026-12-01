package com.archess.engine;

import com.archess.engine.ChessPiece.Color;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Thread-safe chess match controller managing turns, move validation,
 * move history (undo/restart), and current game state.
 */
public class ChessGame {

    private record HistorySnapshot(ChessBoard board, Color turn, GameState state, String lastMoveText) {
    }

    private ChessBoard board = new ChessBoard();
    private Color currentTurn = Color.WHITE;
    private GameState gameState = GameState.ACTIVE;
    private String lastMoveText = "NONE";
    private final Deque<HistorySnapshot> history = new ArrayDeque<>();

    public synchronized void restart() {
        board.resetStartingPosition();
        currentTurn = Color.WHITE;
        gameState = GameState.ACTIVE;
        lastMoveText = "NONE";
        history.clear();
    }

    public synchronized boolean undo() {
        if (history.isEmpty()) {
            return false;
        }
        HistorySnapshot prev = history.pop();
        this.board = prev.board();
        this.currentTurn = prev.turn();
        this.gameState = prev.state();
        this.lastMoveText = prev.lastMoveText();
        return true;
    }

    /**
     * Attempts to execute a move from (fromFile, fromRank) to (toFile, toRank).
     *
     * @return {@code true} if the move was legal and executed, {@code false} otherwise
     */
    public synchronized boolean tryMove(int fromFile, int fromRank, int toFile, int toRank) {
        if (gameState == GameState.CHECKMATE || gameState == GameState.STALEMATE) {
            return false;
        }
        ChessMove legal = MoveValidator.findLegalMove(board, fromFile, fromRank, toFile, toRank, currentTurn);
        if (legal == null) {
            return false;
        }

        history.push(new HistorySnapshot(board.copy(), currentTurn, gameState, lastMoveText));
        board.applyMove(legal);
        currentTurn = currentTurn.opposite();
        gameState = MoveValidator.evaluateGameState(board, currentTurn);
        lastMoveText = legal.getAlgebraic();
        return true;
    }

    public synchronized List<ChessMove> getLegalMovesFrom(int file, int rank) {
        if (gameState == GameState.CHECKMATE || gameState == GameState.STALEMATE) {
            return List.of();
        }
        return MoveValidator.getLegalMovesForSquare(board, file, rank, currentTurn);
    }

    public synchronized ChessPiece getPiece(int file, int rank) {
        return board.getPiece(file, rank);
    }

    public synchronized ChessBoard getBoardSnapshot() {
        return board.copy();
    }

    public synchronized Color getCurrentTurn() {
        return currentTurn;
    }

    public synchronized GameState getGameState() {
        return gameState;
    }

    public synchronized String getLastMoveText() {
        return lastMoveText;
    }

    public synchronized boolean canUndo() {
        return !history.isEmpty();
    }
}
