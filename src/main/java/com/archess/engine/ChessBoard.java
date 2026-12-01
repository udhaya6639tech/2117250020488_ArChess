package com.archess.engine;

import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;

/**
 * 8x8 chess board state storing piece placements and en-passant target square.
 * File 0..7 = A..H, Rank 0..7 = 1..8.
 */
public class ChessBoard {

    public static final int SIZE = 8;

    private static final Type[] BACK_RANK = {
        Type.ROOK, Type.KNIGHT, Type.BISHOP, Type.QUEEN,
        Type.KING, Type.BISHOP, Type.KNIGHT, Type.ROOK
    };

    private final ChessPiece[][] grid = new ChessPiece[SIZE][SIZE];
    private int enPassantFile = -1;
    private int enPassantRank = -1;

    public ChessBoard() {
        resetStartingPosition();
    }

    private ChessBoard(ChessBoard source) {
        for (int f = 0; f < SIZE; f++) {
            System.arraycopy(source.grid[f], 0, this.grid[f], 0, SIZE);
        }
        this.enPassantFile = source.enPassantFile;
        this.enPassantRank = source.enPassantRank;
    }

    public ChessBoard copy() {
        return new ChessBoard(this);
    }

    public void resetStartingPosition() {
        for (int f = 0; f < SIZE; f++) {
            for (int r = 0; r < SIZE; r++) {
                grid[f][r] = null;
            }
        }
        for (int f = 0; f < SIZE; f++) {
            grid[f][0] = new ChessPiece(Color.WHITE, BACK_RANK[f], false);
            grid[f][1] = new ChessPiece(Color.WHITE, Type.PAWN, false);
            grid[f][6] = new ChessPiece(Color.BLACK, Type.PAWN, false);
            grid[f][7] = new ChessPiece(Color.BLACK, BACK_RANK[f], false);
        }
        enPassantFile = -1;
        enPassantRank = -1;
    }

    public static boolean isInBounds(int file, int rank) {
        return file >= 0 && file < SIZE && rank >= 0 && rank < SIZE;
    }

    public ChessPiece getPiece(int file, int rank) {
        return isInBounds(file, rank) ? grid[file][rank] : null;
    }

    public void setPiece(int file, int rank, ChessPiece piece) {
        if (isInBounds(file, rank)) {
            grid[file][rank] = piece;
        }
    }

    public int getEnPassantFile() {
        return enPassantFile;
    }

    public int getEnPassantRank() {
        return enPassantRank;
    }

    public void setEnPassantTarget(int file, int rank) {
        this.enPassantFile = file;
        this.enPassantRank = rank;
    }

    public void clearEnPassantTarget() {
        this.enPassantFile = -1;
        this.enPassantRank = -1;
    }

    /**
     * Applies a validated or pseudo-legal move onto this board instance.
     */
    public void applyMove(ChessMove move) {
        ChessPiece moving = getPiece(move.getFromFile(), move.getFromRank());
        if (moving == null) {
            return;
        }

        // Handle en passant capture (removes pawn behind destination square)
        if (move.isEnPassant()) {
            setPiece(move.getToFile(), move.getFromRank(), null);
        }

        // Handle castling rook shift
        if (move.isCastling()) {
            int rank = move.getFromRank();
            if (move.getToFile() == 6) {
                ChessPiece rook = getPiece(7, rank);
                setPiece(7, rank, null);
                setPiece(5, rank, (rook != null) ? rook.withMoved() : null);
            } else if (move.getToFile() == 2) {
                ChessPiece rook = getPiece(0, rank);
                setPiece(0, rank, null);
                setPiece(3, rank, (rook != null) ? rook.withMoved() : null);
            }
        }

        // Update en passant target if pawn advances two squares
        clearEnPassantTarget();
        if (moving.getType() == Type.PAWN && Math.abs(move.getToRank() - move.getFromRank()) == 2) {
            setEnPassantTarget(move.getFromFile(), (move.getFromRank() + move.getToRank()) / 2);
        }

        ChessPiece placed = (move.getPromotionType() != null)
                ? moving.promotedTo(move.getPromotionType())
                : moving.withMoved();

        setPiece(move.getFromFile(), move.getFromRank(), null);
        setPiece(move.getToFile(), move.getToRank(), placed);
    }
}
