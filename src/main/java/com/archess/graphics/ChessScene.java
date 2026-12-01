package com.archess.graphics;

import com.archess.engine.ChessBoard;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.graphics.ChessPiece3D.PieceColor;
import com.archess.graphics.ChessPiece3D.PieceType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Coordinates the complete Phase 4 3D chess scene: chessboard, all 32 starting
 * pieces, reusable GPU meshes, materials, lighting, and orbit camera.
 */
public class ChessScene {

    private static final PieceType[] BACK_RANK_ORDER = {
        PieceType.ROOK,
        PieceType.KNIGHT,
        PieceType.BISHOP,
        PieceType.QUEEN,
        PieceType.KING,
        PieceType.BISHOP,
        PieceType.KNIGHT,
        PieceType.ROOK
    };

    private final Chessboard3D board = new Chessboard3D();
    private final LightingManager lighting = new LightingManager();
    private final Camera3D camera = new Camera3D();
    private final Map<PieceType, PieceGeometry> geometries = new EnumMap<>(PieceType.class);
    private final List<ChessPiece3D> pieces = new ArrayList<>(32);

    private volatile int selectedFile = -1;
    private volatile int selectedRank = -1;
    private volatile Set<String> legalCoordinates = Set.of();
    private volatile boolean draggingPiece = false;
    private volatile float dragWorldX = 0.0f;
    private volatile float dragWorldZ = 0.0f;

    private boolean initialized = false;

    /**
     * Constructs the logical 3D chess scene (64 squares and 32 starting pieces).
     * Call {@link #init()} on an active OpenGL thread to allocate GPU buffers.
     */
    public ChessScene() {
        populateStartingPieces();
    }

    /**
     * Initializes GPU meshes for the 8x8 board and all 6 piece types,
     * then binds them to the 32 pieces in standard FIDE starting positions.
     */
    public void init() {
        if (initialized) {
            return;
        }
        board.init();
        for (PieceType type : PieceType.values()) {
            geometries.put(type, PieceGeometry.createForType(type));
        }
        populateStartingPieces();
        initialized = true;
    }

    private void populateStartingPieces() {
        pieces.clear();

        // White back rank (Rank 1) and pawns (Rank 2)
        for (int fileIdx = 0; fileIdx < Chessboard3D.BOARD_DIMENSION; fileIdx++) {
            char file = (char) ('A' + fileIdx);
            PieceType backType = BACK_RANK_ORDER[fileIdx];
            pieces.add(new ChessPiece3D(PieceColor.WHITE, backType,
                    board.getSquare(file, 1), geometries.get(backType)));
            pieces.add(new ChessPiece3D(PieceColor.WHITE, PieceType.PAWN,
                    board.getSquare(file, 2), geometries.get(PieceType.PAWN)));
        }

        // Black pawns (Rank 7) and back rank (Rank 8)
        for (int fileIdx = 0; fileIdx < Chessboard3D.BOARD_DIMENSION; fileIdx++) {
            char file = (char) ('A' + fileIdx);
            PieceType backType = BACK_RANK_ORDER[fileIdx];
            pieces.add(new ChessPiece3D(PieceColor.BLACK, PieceType.PAWN,
                    board.getSquare(file, 7), geometries.get(PieceType.PAWN)));
            pieces.add(new ChessPiece3D(PieceColor.BLACK, backType,
                    board.getSquare(file, 8), geometries.get(backType)));
        }
    }

    /**
     * Synchronizes the 3D scene pieces from the authoritative {@link ChessBoard} state.
     */
    public synchronized void syncFromBoard(ChessBoard engineBoard) {
        if (engineBoard == null) {
            return;
        }
        pieces.clear();
        for (int f = 0; f < ChessBoard.SIZE; f++) {
            char fileChar = (char) ('A' + f);
            for (int r = 0; r < ChessBoard.SIZE; r++) {
                ChessPiece p = engineBoard.getPiece(f, r);
                if (p != null) {
                    PieceColor color = (p.getColor() == ChessPiece.Color.WHITE)
                            ? PieceColor.WHITE : PieceColor.BLACK;
                    PieceType type = PieceType.valueOf(p.getType().name());
                    pieces.add(new ChessPiece3D(color, type,
                            board.getSquare(fileChar, r + 1), geometries.get(type)));
                }
            }
        }
    }

    /**
     * Updates selection highlights and active dragged-piece coordinates.
     */
    public void setInteractionState(
            int selectedFile,
            int selectedRank,
            List<ChessMove> legalMoves,
            boolean dragging,
            float dragWorldX,
            float dragWorldZ
    ) {
        this.selectedFile = selectedFile;
        this.selectedRank = selectedRank;
        if (legalMoves == null || legalMoves.isEmpty()) {
            this.legalCoordinates = Set.of();
        } else {
            Set<String> coords = new HashSet<>(legalMoves.size());
            for (ChessMove m : legalMoves) {
                coords.add(m.getToCoordinate());
            }
            this.legalCoordinates = Collections.unmodifiableSet(coords);
        }
        this.draggingPiece = dragging;
        this.dragWorldX = dragWorldX;
        this.dragWorldZ = dragWorldZ;
    }

    /**
     * Renders the complete 3D chessboard, square highlights, and active pieces.
     */
    public synchronized void render(ShaderProgram shader) {
        if (!initialized) {
            return;
        }
        shader.bind();
        shader.setUniformMatrix4fv("uView", camera.getViewMatrix());
        shader.setUniformMatrix4fv("uProjection", camera.getProjectionMatrix());
        lighting.applyToShader(shader, camera);

        board.render(shader, selectedFile, selectedRank, legalCoordinates);
        for (ChessPiece3D piece : pieces) {
            BoardSquare sq = piece.getSquare();
            if (draggingPiece && sq.getFileIndex() == selectedFile && sq.getRankIndex() == selectedRank) {
                PieceGeometry geom = geometries.get(piece.getType());
                if (geom != null) {
                    float yaw = (piece.getColor() == PieceColor.WHITE) ? 0.0f : (float) Math.PI;
                    shader.setUniformMatrix4fv("uModel",
                            Camera3D.createTranslationAndRotationY(dragWorldX, 0.35f, dragWorldZ, yaw));
                    Material3D mat = (piece.getColor() == PieceColor.WHITE)
                            ? Material3D.WHITE_PIECE : Material3D.BLACK_PIECE;
                    mat.applyToShader(shader);
                    geom.render();
                }
            } else {
                piece.render(shader);
            }
        }
        shader.unbind();
    }

    public Chessboard3D getBoard() {
        return board;
    }

    public List<ChessPiece3D> getPieces() {
        return Collections.unmodifiableList(pieces);
    }

    public Camera3D getCamera() {
        return camera;
    }

    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Releases all board and piece GPU buffers.
     */
    public void dispose() {
        initialized = false;
        pieces.clear();
        board.dispose();
        for (PieceGeometry geom : geometries.values()) {
            geom.dispose();
        }
        geometries.clear();
    }
}
