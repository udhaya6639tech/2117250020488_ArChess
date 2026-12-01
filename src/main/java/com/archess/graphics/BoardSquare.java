package com.archess.graphics;

/**
 * Represents a single square on the 8x8 chessboard with standard algebraic
 * coordinates (files A-H, ranks 1-8), world position, and square material.
 */
public class BoardSquare {

    private final int fileIndex;
    private final int rankIndex;
    private final char fileChar;
    private final int rankNumber;
    private final boolean lightSquare;
    private final float worldX;
    private final float worldZ;
    private final Material3D material;

    /**
     * Creates a chessboard square at the given zero-based file and rank indices.
     *
     * @param fileIndex  0..7 corresponding to files A..H
     * @param rankIndex  0..7 corresponding to ranks 1..8
     * @param squareSize world-space width/depth of one square
     */
    public BoardSquare(int fileIndex, int rankIndex, float squareSize) {
        this.fileIndex = fileIndex;
        this.rankIndex = rankIndex;
        this.fileChar = (char) ('A' + fileIndex);
        this.rankNumber = rankIndex + 1;
        // Standard FIDE board coloring: A1 (0,0) is a dark square
        this.lightSquare = ((fileIndex + rankIndex) % 2) != 0;
        this.worldX = (fileIndex - 3.5f) * squareSize;
        this.worldZ = (3.5f - rankIndex) * squareSize;
        this.material = lightSquare ? Material3D.LIGHT_SQUARE : Material3D.DARK_SQUARE;
    }

    public int getFileIndex() {
        return fileIndex;
    }

    public int getRankIndex() {
        return rankIndex;
    }

    public char getFileChar() {
        return fileChar;
    }

    public int getRankNumber() {
        return rankNumber;
    }

    public String getCoordinate() {
        return "" + fileChar + rankNumber;
    }

    public boolean isLightSquare() {
        return lightSquare;
    }

    public float getWorldX() {
        return worldX;
    }

    public float getWorldZ() {
        return worldZ;
    }

    public Material3D getMaterial() {
        return material;
    }
}
