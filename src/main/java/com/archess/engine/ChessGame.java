package com.archess.engine;

import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Thread-safe chess match controller managing turns, move validation,
 * move history (undo/restart), pawn promotion choice, and current game state.
 */
public class ChessGame {

    public record MoveOutcome(
            ChessMove move,
            ChessPiece movedPiece,
            ChessPiece capturedPiece,
            int capturedFile,
            int capturedRank,
            long stateVersion
    ) {
    }

    private record HistorySnapshot(
            ChessBoard board,
            Color turn,
            GameState state,
            String lastMoveText,
            MoveOutcome lastOutcome
    ) {
    }

    private ChessBoard board = new ChessBoard();
    private Color currentTurn = Color.WHITE;
    private GameState gameState = GameState.ACTIVE;
    private String lastMoveText = "NONE";
    private MoveOutcome lastMoveOutcome = null;
    private long stateVersion = 0L;
    private final List<String> moveHistory = new ArrayList<>();
    private final Deque<HistorySnapshot> history = new ArrayDeque<>();

    public synchronized void restart() {
        board.resetStartingPosition();
        currentTurn = Color.WHITE;
        gameState = GameState.ACTIVE;
        lastMoveText = "NONE";
        lastMoveOutcome = null;
        moveHistory.clear();
        history.clear();
        stateVersion++;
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
        this.lastMoveOutcome = prev.lastOutcome();
        if (!moveHistory.isEmpty()) {
            moveHistory.remove(moveHistory.size() - 1);
        }
        stateVersion++;
        return true;
    }

    public synchronized boolean isPromotionMove(int fromFile, int fromRank, int toFile, int toRank) {
        if (gameState == GameState.CHECKMATE || gameState == GameState.STALEMATE) {
            return false;
        }
        ChessMove legal = MoveValidator.findLegalMove(board, fromFile, fromRank, toFile, toRank, currentTurn);
        return legal != null && legal.getPromotionType() != null;
    }

    /**
     * Attempts to execute a move from (fromFile, fromRank) to (toFile, toRank),
     * defaulting pawn promotion to Queen when {@code promotionChoice} is null.
     *
     * @return {@code true} if the move was legal and executed, {@code false} otherwise
     */
    public synchronized boolean tryMove(int fromFile, int fromRank, int toFile, int toRank) {
        return tryMoveWithResult(fromFile, fromRank, toFile, toRank, null) != null;
    }

    /**
     * Attempts to execute a legal move with an optional promotion piece choice and
     * returns rich move/capture metadata for 3D animations and AR synchronization.
     */
    public synchronized MoveOutcome tryMoveWithResult(
            int fromFile,
            int fromRank,
            int toFile,
            int toRank,
            Type promotionChoice
    ) {
        if (gameState == GameState.CHECKMATE || gameState == GameState.STALEMATE) {
            return null;
        }
        ChessMove legal = MoveValidator.findLegalMove(board, fromFile, fromRank, toFile, toRank, currentTurn);
        if (legal == null) {
            return null;
        }

        ChessMove executedMove = legal;
        if (legal.getPromotionType() != null && promotionChoice != null
                && (promotionChoice == Type.QUEEN
                || promotionChoice == Type.ROOK
                || promotionChoice == Type.BISHOP
                || promotionChoice == Type.KNIGHT)) {
            executedMove = new ChessMove(
                    legal.getFromFile(),
                    legal.getFromRank(),
                    legal.getToFile(),
                    legal.getToRank(),
                    promotionChoice,
                    false,
                    false
            );
        }

        ChessPiece movingPiece = board.getPiece(fromFile, fromRank);
        int capturedFile = executedMove.getToFile();
        int capturedRank = executedMove.isEnPassant() ? executedMove.getFromRank() : executedMove.getToRank();
        ChessPiece capturedPiece = board.getPiece(capturedFile, capturedRank);

        history.push(new HistorySnapshot(board.copy(), currentTurn, gameState, lastMoveText, lastMoveOutcome));
        board.applyMove(executedMove);
        currentTurn = currentTurn.opposite();
        gameState = MoveValidator.evaluateGameState(board, currentTurn);
        lastMoveText = executedMove.getAlgebraic();
        moveHistory.add(lastMoveText);
        stateVersion++;
        lastMoveOutcome = new MoveOutcome(
                executedMove,
                movingPiece,
                capturedPiece,
                capturedFile,
                capturedRank,
                stateVersion
        );
        return lastMoveOutcome;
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

    public synchronized MoveOutcome getLastMoveOutcome() {
        return lastMoveOutcome;
    }

    public synchronized List<String> getMoveHistory() {
        return List.copyOf(moveHistory);
    }

    public synchronized long getStateVersion() {
        return stateVersion;
    }

    public synchronized boolean canUndo() {
        return !history.isEmpty();
    }
}
