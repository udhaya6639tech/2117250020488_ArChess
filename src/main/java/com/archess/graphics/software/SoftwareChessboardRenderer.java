package com.archess.graphics.software;

import com.archess.engine.ChessBoard;
import java.util.Set;

/**
 * Renders the 3D chessboard (64 alternating squares, border frame, and elevated
 * pedestal base) using reusable {@link Mesh3D} instances and {@link Projection3D}.
 */
public class SoftwareChessboardRenderer {

    private static final float SQUARE_SIZE = 1.0f;
    private static final float SQUARE_THICKNESS = 0.08f;

    private final Mesh3D squareMesh;
    private final Mesh3D borderMesh;
    private final Mesh3D baseMesh;

    public SoftwareChessboardRenderer() {
        this.squareMesh = Mesh3D.createBox(0.0f, -SQUARE_THICKNESS * 0.5f, 0.0f,
                SQUARE_SIZE, SQUARE_THICKNESS, SQUARE_SIZE);
        this.borderMesh = Mesh3D.createBox(0.0f, -0.14f, 0.0f, 8.9f, 0.24f, 8.9f);
        this.baseMesh = Mesh3D.createBox(0.0f, -0.39f, 0.0f, 9.5f, 0.26f, 9.5f);
    }

    public void render(
            Projection3D projection,
            float[] basis,
            int width, int height,
            int[] pixels, float[] zBuffer,
            int selectedFile, int selectedRank,
            int hoverFile, int hoverRank,
            Set<String> legalCoords,
            int boardAlpha
    ) {
        // Elevated pedestal base & border frame
        projection.renderMesh(baseMesh, 0f, 0f, 0f, 0f, 20, 26, 40, boardAlpha, 0.12f,
                basis, width, height, pixels, zBuffer);
        projection.renderMesh(borderMesh, 0f, 0f, 0f, 0f, 33, 41, 61, boardAlpha, 0.18f,
                basis, width, height, pixels, zBuffer);

        // 64 alternating squares: file 0..7 = A..H (+X), rank 0..7 = 1..8 (+Z to -Z)
        for (int rank = 0; rank < ChessBoard.SIZE; rank++) {
            float wz = (3.5f - rank) * SQUARE_SIZE;
            for (int file = 0; file < ChessBoard.SIZE; file++) {
                float wx = (file - 3.5f) * SQUARE_SIZE;
                boolean light = ((file + rank) % 2) != 0;

                int r, g, b;
                float spec = 0.12f;
                String coord = "" + (char) ('A' + file) + (rank + 1);

                if (file == selectedFile && rank == selectedRank) {
                    r = 56; g = 189; b = 248; spec = 0.35f;
                } else if (legalCoords != null && legalCoords.contains(coord)) {
                    r = 52; g = 211; b = 153; spec = 0.30f;
                } else if (file == hoverFile && rank == hoverRank) {
                    r = 251; g = 191; b = 36; spec = 0.28f;
                } else if (light) {
                    r = 214; g = 196; b = 166;
                } else {
                    r = 63; g = 77; b = 102;
                }

                projection.renderMesh(squareMesh, wx, 0.0f, wz, 0.0f, r, g, b, boardAlpha, spec,
                        basis, width, height, pixels, zBuffer);
            }
        }
    }
}
