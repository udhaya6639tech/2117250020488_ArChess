package com.archess.engine;

import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates and validates fully legal chess moves (including castling,
 * en passant, pawn promotion, check, checkmate, and stalemate).
 */
public final class MoveValidator {

    private static final int[][] KNIGHT_OFFSETS = {
        {1, 2}, {2, 1}, {2, -1}, {1, -2},
        {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}
    };

    private static final int[][] BISHOP_DIRS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] ROOK_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] QUEEN_DIRS = {
        {1, 0}, {-1, 0}, {0, 1}, {0, -1},
        {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private MoveValidator() {
    }

    /**
     * Returns all legal destination moves for the piece at (fromFile, fromRank).
     */
    public static List<ChessMove> getLegalMovesForSquare(ChessBoard board, int fromFile, int fromRank, Color turn) {
        ChessPiece piece = board.getPiece(fromFile, fromRank);
        if (piece == null || piece.getColor() != turn) {
            return List.of();
        }

        List<ChessMove> pseudo = new ArrayList<>();
        generatePseudoMoves(board, fromFile, fromRank, piece, pseudo);

        List<ChessMove> legal = new ArrayList<>(pseudo.size());
        for (ChessMove move : pseudo) {
            ChessBoard next = board.copy();
            next.applyMove(move);
            if (!isKingInCheck(next, turn)) {
                legal.add(move);
            }
        }
        return legal;
    }

    /**
     * Returns all legal moves for the specified side.
     */
    public static List<ChessMove> getAllLegalMoves(ChessBoard board, Color turn) {
        List<ChessMove> all = new ArrayList<>();
        for (int f = 0; f < ChessBoard.SIZE; f++) {
            for (int r = 0; r < ChessBoard.SIZE; r++) {
                ChessPiece p = board.getPiece(f, r);
                if (p != null && p.getColor() == turn) {
                    all.addAll(getLegalMovesForSquare(board, f, r, turn));
                }
            }
        }
        return all;
    }

    /**
     * Finds a matching legal move from (fromFile, fromRank) to (toFile, toRank), or null if illegal.
     */
    public static ChessMove findLegalMove(
            ChessBoard board,
            int fromFile,
            int fromRank,
            int toFile,
            int toRank,
            Color turn
    ) {
        for (ChessMove move : getLegalMovesForSquare(board, fromFile, fromRank, turn)) {
            if (move.getToFile() == toFile && move.getToRank() == toRank) {
                return move;
            }
        }
        return null;
    }

    public static boolean isKingInCheck(ChessBoard board, Color kingColor) {
        int kingFile = -1;
        int kingRank = -1;
        for (int f = 0; f < ChessBoard.SIZE; f++) {
            for (int r = 0; r < ChessBoard.SIZE; r++) {
                ChessPiece p = board.getPiece(f, r);
                if (p != null && p.getColor() == kingColor && p.getType() == Type.KING) {
                    kingFile = f;
                    kingRank = r;
                    break;
                }
            }
        }
        if (kingFile < 0) {
            return false;
        }
        return isSquareAttackedBy(board, kingFile, kingRank, kingColor.opposite());
    }

    public static GameState evaluateGameState(ChessBoard board, Color sideToMove) {
        boolean inCheck = isKingInCheck(board, sideToMove);
        boolean hasMoves = !getAllLegalMoves(board, sideToMove).isEmpty();
        if (!hasMoves) {
            return inCheck ? GameState.CHECKMATE : GameState.STALEMATE;
        }
        return inCheck ? GameState.CHECK : GameState.ACTIVE;
    }

    public static boolean isSquareAttackedBy(ChessBoard board, int targetFile, int targetRank, Color attackerColor) {
        // Pawn attacks
        int pawnDir = (attackerColor == Color.WHITE) ? 1 : -1;
        int attackFromRank = targetRank - pawnDir;
        for (int df : new int[]{-1, 1}) {
            ChessPiece p = board.getPiece(targetFile + df, attackFromRank);
            if (p != null && p.getColor() == attackerColor && p.getType() == Type.PAWN) {
                return true;
            }
        }

        // Knight attacks
        for (int[] off : KNIGHT_OFFSETS) {
            ChessPiece p = board.getPiece(targetFile + off[0], targetRank + off[1]);
            if (p != null && p.getColor() == attackerColor && p.getType() == Type.KNIGHT) {
                return true;
            }
        }

        // King attacks
        for (int[] dir : QUEEN_DIRS) {
            ChessPiece p = board.getPiece(targetFile + dir[0], targetRank + dir[1]);
            if (p != null && p.getColor() == attackerColor && p.getType() == Type.KING) {
                return true;
            }
        }

        // Sliding orthogonal (Rook / Queen)
        if (isAttackedAlongRays(board, targetFile, targetRank, attackerColor, ROOK_DIRS, Type.ROOK, Type.QUEEN)) {
            return true;
        }

        // Sliding diagonal (Bishop / Queen)
        return isAttackedAlongRays(board, targetFile, targetRank, attackerColor, BISHOP_DIRS, Type.BISHOP, Type.QUEEN);
    }

    private static boolean isAttackedAlongRays(
            ChessBoard board,
            int file,
            int rank,
            Color attacker,
            int[][] dirs,
            Type t1,
            Type t2
    ) {
        for (int[] d : dirs) {
            int f = file + d[0];
            int r = rank + d[1];
            while (ChessBoard.isInBounds(f, r)) {
                ChessPiece p = board.getPiece(f, r);
                if (p != null) {
                    if (p.getColor() == attacker && (p.getType() == t1 || p.getType() == t2)) {
                        return true;
                    }
                    break;
                }
                f += d[0];
                r += d[1];
            }
        }
        return false;
    }

    private static void generatePseudoMoves(
            ChessBoard board,
            int f,
            int r,
            ChessPiece piece,
            List<ChessMove> out
    ) {
        switch (piece.getType()) {
            case PAWN -> generatePawnMoves(board, f, r, piece.getColor(), out);
            case KNIGHT -> generateStepMoves(board, f, r, piece.getColor(), KNIGHT_OFFSETS, out);
            case BISHOP -> generateRayMoves(board, f, r, piece.getColor(), BISHOP_DIRS, out);
            case ROOK -> generateRayMoves(board, f, r, piece.getColor(), ROOK_DIRS, out);
            case QUEEN -> generateRayMoves(board, f, r, piece.getColor(), QUEEN_DIRS, out);
            case KING -> {
                generateStepMoves(board, f, r, piece.getColor(), QUEEN_DIRS, out);
                generateCastlingMoves(board, f, r, piece, out);
            }
        }
    }

    private static void generatePawnMoves(ChessBoard board, int f, int r, Color color, List<ChessMove> out) {
        int dir = (color == Color.WHITE) ? 1 : -1;
        int startRank = (color == Color.WHITE) ? 1 : 6;
        int promoRank = (color == Color.WHITE) ? 7 : 0;

        int nextR = r + dir;
        if (ChessBoard.isInBounds(f, nextR) && board.getPiece(f, nextR) == null) {
            Type promo = (nextR == promoRank) ? Type.QUEEN : null;
            out.add(new ChessMove(f, r, f, nextR, promo, false, false));

            int twoR = r + 2 * dir;
            if (r == startRank && board.getPiece(f, twoR) == null) {
                out.add(new ChessMove(f, r, f, twoR));
            }
        }

        // Captures and en passant
        for (int df : new int[]{-1, 1}) {
            int tf = f + df;
            if (!ChessBoard.isInBounds(tf, nextR)) {
                continue;
            }
            ChessPiece target = board.getPiece(tf, nextR);
            if (target != null && target.getColor() != color) {
                Type promo = (nextR == promoRank) ? Type.QUEEN : null;
                out.add(new ChessMove(f, r, tf, nextR, promo, false, false));
            } else if (tf == board.getEnPassantFile() && nextR == board.getEnPassantRank()) {
                ChessPiece adj = board.getPiece(tf, r);
                if (adj != null && adj.getColor() != color && adj.getType() == Type.PAWN) {
                    out.add(new ChessMove(f, r, tf, nextR, null, false, true));
                }
            }
        }
    }

    private static void generateStepMoves(
            ChessBoard board,
            int f,
            int r,
            Color color,
            int[][] offsets,
            List<ChessMove> out
    ) {
        for (int[] off : offsets) {
            int tf = f + off[0];
            int tr = r + off[1];
            if (!ChessBoard.isInBounds(tf, tr)) {
                continue;
            }
            ChessPiece target = board.getPiece(tf, tr);
            if (target == null || target.getColor() != color) {
                out.add(new ChessMove(f, r, tf, tr));
            }
        }
    }

    private static void generateRayMoves(
            ChessBoard board,
            int f,
            int r,
            Color color,
            int[][] dirs,
            List<ChessMove> out
    ) {
        for (int[] d : dirs) {
            int tf = f + d[0];
            int tr = r + d[1];
            while (ChessBoard.isInBounds(tf, tr)) {
                ChessPiece target = board.getPiece(tf, tr);
                if (target == null) {
                    out.add(new ChessMove(f, r, tf, tr));
                } else {
                    if (target.getColor() != color) {
                        out.add(new ChessMove(f, r, tf, tr));
                    }
                    break;
                }
                tf += d[0];
                tr += d[1];
            }
        }
    }

    private static void generateCastlingMoves(ChessBoard board, int f, int r, ChessPiece king, List<ChessMove> out) {
        int homeRank = (king.getColor() == Color.WHITE) ? 0 : 7;
        if (king.hasMoved() || f != 4 || r != homeRank || isKingInCheck(board, king.getColor())) {
            return;
        }
        Color enemy = king.getColor().opposite();

        // Kingside (E -> G)
        ChessPiece kRook = board.getPiece(7, homeRank);
        if (kRook != null && kRook.getColor() == king.getColor() && kRook.getType() == Type.ROOK && !kRook.hasMoved()) {
            if (board.getPiece(5, homeRank) == null && board.getPiece(6, homeRank) == null
                    && !isSquareAttackedBy(board, 5, homeRank, enemy)
                    && !isSquareAttackedBy(board, 6, homeRank, enemy)) {
                out.add(new ChessMove(4, homeRank, 6, homeRank, null, true, false));
            }
        }

        // Queenside (E -> C)
        ChessPiece qRook = board.getPiece(0, homeRank);
        if (qRook != null && qRook.getColor() == king.getColor() && qRook.getType() == Type.ROOK && !qRook.hasMoved()) {
            if (board.getPiece(1, homeRank) == null
                    && board.getPiece(2, homeRank) == null
                    && board.getPiece(3, homeRank) == null
                    && !isSquareAttackedBy(board, 3, homeRank, enemy)
                    && !isSquareAttackedBy(board, 2, homeRank, enemy)) {
                out.add(new ChessMove(4, homeRank, 2, homeRank, null, true, false));
            }
        }
    }
}
