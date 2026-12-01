package com.archess.graphics;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * Generates and renders the 8x8 3D chessboard (64 squares), outer border frame,
 * and elevated pedestal base using reusable VAO/VBO meshes.
 */
public class Chessboard3D {

    public static final int BOARD_DIMENSION = 8;
    public static final float SQUARE_SIZE = 1.0f;
    private static final float SQUARE_THICKNESS = 0.08f;

    private final List<BoardSquare> squares;

    private int squareVao;
    private int squareVbo;
    private int borderVao;
    private int borderVbo;
    private int baseVao;
    private int baseVbo;
    private boolean initialized = false;

    /**
     * Constructs the logical 8x8 grid of 64 {@link BoardSquare} instances.
     */
    public Chessboard3D() {
        List<BoardSquare> built = new ArrayList<>(BOARD_DIMENSION * BOARD_DIMENSION);
        for (int rank = 0; rank < BOARD_DIMENSION; rank++) {
            for (int file = 0; file < BOARD_DIMENSION; file++) {
                built.add(new BoardSquare(file, rank, SQUARE_SIZE));
            }
        }
        this.squares = Collections.unmodifiableList(built);
    }

    /**
     * Allocates reusable GPU meshes for the board squares, border, and pedestal base.
     */
    public void init() {
        if (initialized) {
            return;
        }
        int[] squareMesh = createBoxMesh(0.0f, -SQUARE_THICKNESS * 0.5f, 0.0f,
                SQUARE_SIZE, SQUARE_THICKNESS, SQUARE_SIZE);
        this.squareVao = squareMesh[0];
        this.squareVbo = squareMesh[1];

        int[] borderMesh = createBoxMesh(0.0f, -0.14f, 0.0f, 8.9f, 0.24f, 8.9f);
        this.borderVao = borderMesh[0];
        this.borderVbo = borderMesh[1];

        int[] baseMesh = createBoxMesh(0.0f, -0.39f, 0.0f, 9.5f, 0.26f, 9.5f);
        this.baseVao = baseMesh[0];
        this.baseVbo = baseMesh[1];

        initialized = true;
    }

    /**
     * Renders the elevated base, border frame, and all 64 alternating squares.
     */
    public void render(ShaderProgram shader) {
        render(shader, -1, -1, java.util.Collections.emptySet());
    }

    /**
     * Renders the elevated base, border frame, and all 64 squares with optional
     * selected and legal-move square highlights.
     */
    public void render(
            ShaderProgram shader,
            int selectedFile,
            int selectedRank,
            java.util.Set<String> legalCoords
    ) {
        if (!initialized) {
            return;
        }

        float[] identity = Camera3D.createIdentity();

        // Elevated pedestal base
        shader.setUniformMatrix4fv("uModel", identity);
        Material3D.BOARD_BASE.applyToShader(shader);
        drawBoxVao(baseVao);

        // Board border frame
        Material3D.BOARD_BORDER.applyToShader(shader);
        drawBoxVao(borderVao);

        // 64 chessboard squares
        GL30.glBindVertexArray(squareVao);
        for (BoardSquare square : squares) {
            shader.setUniformMatrix4fv("uModel",
                    Camera3D.createTranslation(square.getWorldX(), 0.0f, square.getWorldZ()));
            Material3D mat = square.getMaterial();
            if (square.getFileIndex() == selectedFile && square.getRankIndex() == selectedRank) {
                mat = Material3D.HIGHLIGHT_SELECTED;
            } else if (legalCoords != null && legalCoords.contains(square.getCoordinate())) {
                mat = Material3D.HIGHLIGHT_LEGAL;
            }
            mat.applyToShader(shader);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 36);
        }
        GL30.glBindVertexArray(0);
    }

    /**
     * Looks up a square by algebraic file ('A'..'H') and rank (1..8).
     */
    public BoardSquare getSquare(char file, int rank) {
        char upperFile = Character.toUpperCase(file);
        int fileIndex = upperFile - 'A';
        int rankIndex = rank - 1;
        if (fileIndex < 0 || fileIndex >= BOARD_DIMENSION || rankIndex < 0 || rankIndex >= BOARD_DIMENSION) {
            throw new IllegalArgumentException("Invalid square coordinate: " + file + rank);
        }
        return squares.get(rankIndex * BOARD_DIMENSION + fileIndex);
    }

    public List<BoardSquare> getSquares() {
        return squares;
    }

    public void dispose() {
        initialized = false;
        deleteMesh(squareVao, squareVbo);
        squareVao = 0;
        squareVbo = 0;

        deleteMesh(borderVao, borderVbo);
        borderVao = 0;
        borderVbo = 0;

        deleteMesh(baseVao, baseVbo);
        baseVao = 0;
        baseVbo = 0;
    }

    private static void drawBoxVao(int vao) {
        GL30.glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 36);
        GL30.glBindVertexArray(0);
    }

    private static int[] createBoxMesh(float cx, float cy, float cz, float sx, float sy, float sz) {
        List<Float> list = new ArrayList<>(36 * 6);
        PieceGeometry.addBox(list, cx, cy, cz, sx, sy, sz);
        float[] data = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            data[i] = list.get(i);
        }

        int vao = GL30.glGenVertexArrays();
        int vbo = GL15.glGenBuffers();

        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);

        FloatBuffer buffer = MemoryUtil.memAllocFloat(data.length);
        try {
            buffer.put(data).flip();
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STATIC_DRAW);
        } finally {
            MemoryUtil.memFree(buffer);
        }

        int stride = 6 * Float.BYTES;
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, 0L);
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(1, 3, GL11.GL_FLOAT, false, stride, 3L * Float.BYTES);
        GL20.glEnableVertexAttribArray(1);

        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GL30.glBindVertexArray(0);
        return new int[]{vao, vbo};
    }

    private static void deleteMesh(int vao, int vbo) {
        if (vbo != 0) {
            GL15.glDeleteBuffers(vbo);
        }
        if (vao != 0) {
            GL30.glDeleteVertexArrays(vao);
        }
    }
}
