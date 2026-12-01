package com.archess.engine;

/**
 * Immutable representation of a chess piece's color, type, and movement history flag.
 */
public final class ChessPiece {

    public enum Color {
        WHITE,
        BLACK;

        public Color opposite() {
            return (this == WHITE) ? BLACK : WHITE;
        }
    }

    public enum Type {
        PAWN("PAWN"),
        ROOK("ROOK"),
        KNIGHT("KNIGHT"),
        BISHOP("BISHOP"),
        QUEEN("QUEEN"),
        KING("KING");

        private final String displayName;

        Type(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final Color color;
    private final Type type;
    private final boolean hasMoved;

    public ChessPiece(Color color, Type type) {
        this(color, type, false);
    }

    public ChessPiece(Color color, Type type, boolean hasMoved) {
        this.color = color;
        this.type = type;
        this.hasMoved = hasMoved;
    }

    public Color getColor() {
        return color;
    }

    public Type getType() {
        return type;
    }

    public boolean hasMoved() {
        return hasMoved;
    }

    public ChessPiece withMoved() {
        return hasMoved ? this : new ChessPiece(color, type, true);
    }

    public ChessPiece promotedTo(Type newType) {
        return new ChessPiece(color, newType, true);
    }

    public String getDisplayName() {
        return color.name() + " " + type.getDisplayName();
    }

    @Override
    public String toString() {
        return getDisplayName();
    }
}
