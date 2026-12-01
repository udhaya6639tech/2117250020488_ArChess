package com.archess.graphics.software;

import com.archess.engine.ChessBoard;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import java.util.EnumMap;
import java.util.Map;

/**
 * Renders all active 3D chess pieces with cached {@link Mesh3D} geometry,
 * ground contact shadows, ivory/charcoal materials, and dragged-piece elevation.
 */
public class SoftwareChessPieceRenderer {

    private final Map<Type, Mesh3D> pieceMeshes = new EnumMap<>(Type.class);
    private final Mesh3D shadowDisc;

    public SoftwareChessPieceRenderer() {
        for (Type type : Type.values()) {
            pieceMeshes.put(type, Mesh3D.createForPiece(type));
        }
        this.shadowDisc = Mesh3D.createDisc(0.37f, 0.004f, 14);
    }

    public void render(
            Projection3D projection,
            ChessBoard board,
            float[] basis,
            int width, int height,
            int[] pixels, float[] zBuffer,
            int selectedFile, int selectedRank,
            boolean dragging,
            float dragWorldX, float dragWorldZ
    ) {
        if (board == null) {
            return;
        }

        for (int rank = 0; rank < ChessBoard.SIZE; rank++) {
            float wz = (3.5f - rank);
            for (int file = 0; file < ChessBoard.SIZE; file++) {
                ChessPiece piece = board.getPiece(file, rank);
                if (piece == null) {
                    continue;
                }

                float wx = (file - 3.5f);
                boolean isDragged = dragging && file == selectedFile && rank == selectedRank;

                float px = isDragged ? dragWorldX : wx;
                float py = isDragged ? 0.42f : 0.0f;
                float pz = isDragged ? dragWorldZ : wz;
                float yaw = (piece.getColor() == Color.WHITE) ? 0.0f : (float) Math.PI;

                // Soft contact shadow on the board surface
                projection.renderMesh(shadowDisc, px, 0.0f, pz, 0.0f,
                        8, 12, 20, 120, 0.0f, basis, width, height, pixels, zBuffer);

                boolean white = (piece.getColor() == Color.WHITE);
                int r = white ? 240 : 54;
                int g = white ? 232 : 60;
                int b = white ? 216 : 74;
                float spec = white ? 0.35f : 0.48f;

                Mesh3D mesh = pieceMeshes.get(piece.getType());
                projection.renderMesh(mesh, px, py, pz, yaw,
                        r, g, b, 255, spec, basis, width, height, pixels, zBuffer);
            }
        }
    }
}
