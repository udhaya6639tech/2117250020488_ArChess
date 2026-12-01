package com.archess.graphics;

/**
 * Represents a single 3D chess piece placed on a {@link BoardSquare}
 * with shared {@link PieceGeometry} and color {@link Material3D}.
 */
public class ChessPiece3D {

    public enum PieceColor {
        WHITE,
        BLACK
    }

    public enum PieceType {
        PAWN,
        ROOK,
        KNIGHT,
        BISHOP,
        QUEEN,
        KING
    }

    private final PieceColor color;
    private final PieceType type;
    private final BoardSquare square;
    private final Material3D material;
    private final PieceGeometry geometry;
    private final float facingYawRad;

    /**
     * Creates a 3D chess piece anchored on the given starting square.
     */
    public ChessPiece3D(
            PieceColor color,
            PieceType type,
            BoardSquare square,
            PieceGeometry geometry
    ) {
        this.color = color;
        this.type = type;
        this.square = square;
        this.geometry = geometry;
        this.material = (color == PieceColor.WHITE) ? Material3D.WHITE_PIECE : Material3D.BLACK_PIECE;
        // White pieces face -Z (toward rank 8); Black pieces face +Z (toward rank 1)
        this.facingYawRad = (color == PieceColor.WHITE) ? 0.0f : (float) Math.PI;
    }

    /**
     * Uploads this piece's model transform and material, then draws its shared mesh.
     */
    public void render(ShaderProgram shader) {
        if (geometry == null) {
            return;
        }
        float[] model = Camera3D.createTranslationAndRotationY(
                square.getWorldX(),
                0.0f,
                square.getWorldZ(),
                facingYawRad
        );
        shader.setUniformMatrix4fv("uModel", model);
        material.applyToShader(shader);
        geometry.render();
    }

    public PieceColor getColor() {
        return color;
    }

    public PieceType getType() {
        return type;
    }

    public BoardSquare getSquare() {
        return square;
    }

    public String getCoordinate() {
        return square.getCoordinate();
    }
}
