package com.archess.engine;

import com.archess.engine.ChessPiece.Type;

/**
 * Represents a chess move between two board squares (0..7 file, 0..7 rank),
 * including special move metadata for castling, en passant, and promotion.
 */
public final class ChessMove {

    private final int fromFile;
    private final int fromRank;
    private final int toFile;
    private final int toRank;
    private final Type promotionType;
    private final boolean castling;
    private final boolean enPassant;

    public ChessMove(int fromFile, int fromRank, int toFile, int toRank) {
        this(fromFile, fromRank, toFile, toRank, null, false, false);
    }

    public ChessMove(
            int fromFile,
            int fromRank,
            int toFile,
            int toRank,
            Type promotionType,
            boolean castling,
            boolean enPassant
    ) {
        this.fromFile = fromFile;
        this.fromRank = fromRank;
        this.toFile = toFile;
        this.toRank = toRank;
        this.promotionType = promotionType;
        this.castling = castling;
        this.enPassant = enPassant;
    }

    public int getFromFile() {
        return fromFile;
    }

    public int getFromRank() {
        return fromRank;
    }

    public int getToFile() {
        return toFile;
    }

    public int getToRank() {
        return toRank;
    }

    public Type getPromotionType() {
        return promotionType;
    }

    public boolean isCastling() {
        return castling;
    }

    public boolean isEnPassant() {
        return enPassant;
    }

    public String getFromCoordinate() {
        return toCoord(fromFile, fromRank);
    }

    public String getToCoordinate() {
        return toCoord(toFile, toRank);
    }

    public String getAlgebraic() {
        String base = getFromCoordinate() + " -> " + getToCoordinate();
        if (castling) {
            return (toFile == 6) ? "O-O (" + base + ")" : "O-O-O (" + base + ")";
        }
        if (promotionType != null) {
            return base + "=" + promotionType.name().charAt(0);
        }
        return base;
    }

    public static String toCoord(int file, int rank) {
        return "" + (char) ('A' + file) + (rank + 1);
    }

    @Override
    public String toString() {
        return getAlgebraic();
    }
}
