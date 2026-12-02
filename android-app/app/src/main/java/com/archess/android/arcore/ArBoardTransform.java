package com.archess.android.arcore;

import com.archess.engine.ChessBoard;

/**
 * Pure-Java 3D board spatial utilities for real-world ARCore floor placement:
 * board scale presets, model matrix construction relative to a stable anchor pose,
 * and screen-ray unprojection onto the board's raised playing surface.
 */
public final class ArBoardTransform {

    public enum BoardSize {
        SMALL(0.42f, "Small (42 cm)"),
        MEDIUM(0.60f, "Medium (60 cm)"),
        LARGE(0.85f, "Large (85 cm)");

        private final float sizeMeters;
        private final String label;

        BoardSize(float sizeMeters, String label) {
            this.sizeMeters = sizeMeters;
            this.label = label;
        }

        public float getSizeMeters() {
            return sizeMeters;
        }

        public String getLabel() {
            return label;
        }

        public BoardSize next() {
            BoardSize[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public static final float BOARD_LOCAL_SIZE = 8.0f;
    public static final float PLINTH_HEIGHT = 0.24f;
    public static final float TILE_HEIGHT = 0.04f;
    public static final float BOARD_TOP_Y = PLINTH_HEIGHT + TILE_HEIGHT; // 0.28f

    private ArBoardTransform() {
    }

    /**
     * Converts board square indices (file 0..7 = A..H, rank 0..7 = 1..8) into board-local XZ.
     * File 0 is left (-3.5), File 7 is right (+3.5).
     * Rank 0 (White) is near (+3.5), Rank 7 (Black) is far (-3.5).
     */
    public static float squareCenterLocalX(int file) {
        return file - 3.5f;
    }

    public static float squareCenterLocalZ(int rank) {
        return 3.5f - rank;
    }

    /**
     * Computes horizontal yaw degrees around +Y so the White side (+Z local) faces
     * toward the user's phone camera when placing the board.
     */
    public static float computeFacingYawDegrees(
            float anchorX,
            float anchorZ,
            float cameraX,
            float cameraZ
    ) {
        float dx = cameraX - anchorX;
        float dz = cameraZ - anchorZ;
        if (Math.hypot(dx, dz) < 1e-4) {
            return 0.0f;
        }
        // Rotating +Z by angle theta in right-handed XZ gives (sin(theta), cos(theta))
        return (float) Math.toDegrees(Math.atan2(dx, dz));
    }

    /**
     * Builds {@code outModel16 = anchorMatrix16 * rotateY(yawDegrees) * scale(boardSizeMeters / 8.0)}.
     * All matrices are column-major 4x4 OpenGL ES layout.
     */
    public static void buildBoardModelMatrix(
            float[] anchorMatrix16,
            float yawDegrees,
            float boardSizeMeters,
            float[] outModel16
    ) {
        float scale = Math.max(0.10f, boardSizeMeters) / BOARD_LOCAL_SIZE;
        double rad = Math.toRadians(yawDegrees);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);

        float[] localTransform = {
                 c * scale, 0f, -s * scale, 0f,
                 0f,        scale, 0f,      0f,
                 s * scale, 0f,  c * scale, 0f,
                 0f,        0f,  0f,        1f
        };
        multiplyMM(outModel16, anchorMatrix16, localTransform);
    }

    /**
     * Intersects a screen touch/cursor ray with the placed chessboard's top playing plane
     * ({@code y = BOARD_TOP_Y} in board-local space), returning
     * {@code {file, rank, localX, localZ}} or {@code null} if outside the 8x8 grid.
     */
    public static float[] screenRayToBoardSquare(
            float screenX,
            float screenY,
            int viewW,
            int viewH,
            float[] viewMatrix16,
            float[] projMatrix16,
            float[] boardModel16
    ) {
        if (viewW <= 0 || viewH <= 0 || viewMatrix16 == null || projMatrix16 == null || boardModel16 == null) {
            return null;
        }

        float ndcX = (2.0f * screenX / viewW) - 1.0f;
        float ndcY = 1.0f - (2.0f * screenY / viewH);

        float[] vp = new float[16];
        multiplyMM(vp, projMatrix16, viewMatrix16);
        float[] invVp = new float[16];
        if (!invert4x4(invVp, vp)) {
            return null;
        }
        float[] invModel = new float[16];
        if (!invert4x4(invModel, boardModel16)) {
            return null;
        }

        float[] worldNear = unprojectPoint(invVp, ndcX, ndcY, -1.0f);
        float[] worldFar = unprojectPoint(invVp, ndcX, ndcY, 1.0f);
        if (worldNear == null || worldFar == null) {
            return null;
        }

        float[] localNear = new float[4];
        float[] localFar = new float[4];
        multiplyMV(localNear, invModel, new float[]{worldNear[0], worldNear[1], worldNear[2], 1.0f});
        multiplyMV(localFar, invModel, new float[]{worldFar[0], worldFar[1], worldFar[2], 1.0f});

        float dirX = localFar[0] - localNear[0];
        float dirY = localFar[1] - localNear[1];
        float dirZ = localFar[2] - localNear[2];
        if (Math.abs(dirY) < 1e-6f) {
            return null;
        }

        float t = (BOARD_TOP_Y - localNear[1]) / dirY;
        if (t <= 0.0f) {
            return null;
        }

        float lx = localNear[0] + t * dirX;
        float lz = localNear[2] + t * dirZ;
        int file = (int) Math.floor(lx + 4.0f);
        int rank = (int) Math.floor(4.0f - lz);
        if (!ChessBoard.isInBounds(file, rank)) {
            return null;
        }
        return new float[]{file, rank, lx, lz};
    }

    private static float[] unprojectPoint(float[] invVp, float ndcX, float ndcY, float ndcZ) {
        float[] clip = {ndcX, ndcY, ndcZ, 1.0f};
        float[] out = new float[4];
        multiplyMV(out, invVp, clip);
        if (Math.abs(out[3]) < 1e-7f) {
            return null;
        }
        float invW = 1.0f / out[3];
        return new float[]{out[0] * invW, out[1] * invW, out[2] * invW};
    }

    public static void multiplyMM(float[] result, float[] lhs, float[] rhs) {
        for (int col = 0; col < 4; col++) {
            float r0 = rhs[col * 4];
            float r1 = rhs[col * 4 + 1];
            float r2 = rhs[col * 4 + 2];
            float r3 = rhs[col * 4 + 3];
            for (int row = 0; row < 4; row++) {
                result[col * 4 + row] = lhs[row] * r0
                        + lhs[4 + row] * r1
                        + lhs[8 + row] * r2
                        + lhs[12 + row] * r3;
            }
        }
    }

    public static void multiplyMV(float[] resultVec4, float[] mat16, float[] vec4) {
        float v0 = vec4[0];
        float v1 = vec4[1];
        float v2 = vec4[2];
        float v3 = vec4[3];
        for (int row = 0; row < 4; row++) {
            resultVec4[row] = mat16[row] * v0
                    + mat16[4 + row] * v1
                    + mat16[8 + row] * v2
                    + mat16[12 + row] * v3;
        }
    }

    public static void setIdentity(float[] m) {
        for (int i = 0; i < 16; i++) {
            m[i] = (i % 5 == 0) ? 1.0f : 0.0f;
        }
    }

    public static void computeNormalMatrix3x3(float[] modelView16, float[] outNormalMat9) {
        float a00 = modelView16[0], a01 = modelView16[4], a02 = modelView16[8];
        float a10 = modelView16[1], a11 = modelView16[5], a12 = modelView16[9];
        float a20 = modelView16[2], a21 = modelView16[6], a22 = modelView16[10];

        float b01 = a22 * a11 - a12 * a21;
        float b11 = -a22 * a10 + a12 * a20;
        float b21 = a21 * a10 - a11 * a20;
        float det = a00 * b01 + a01 * b11 + a02 * b21;
        if (Math.abs(det) < 1e-8f) {
            outNormalMat9[0] = 1f; outNormalMat9[1] = 0f; outNormalMat9[2] = 0f;
            outNormalMat9[3] = 0f; outNormalMat9[4] = 1f; outNormalMat9[5] = 0f;
            outNormalMat9[6] = 0f; outNormalMat9[7] = 0f; outNormalMat9[8] = 1f;
            return;
        }
        float invDet = 1.0f / det;
        // Inverse-transpose of upper-left 3x3 stored column-major for GLSL mat3
        outNormalMat9[0] = b01 * invDet;
        outNormalMat9[3] = (-a22 * a01 + a02 * a21) * invDet;
        outNormalMat9[6] = (a12 * a01 - a02 * a11) * invDet;
        outNormalMat9[1] = b11 * invDet;
        outNormalMat9[4] = (a22 * a00 - a02 * a20) * invDet;
        outNormalMat9[7] = (-a12 * a00 + a02 * a10) * invDet;
        outNormalMat9[2] = b21 * invDet;
        outNormalMat9[5] = (-a21 * a00 + a01 * a20) * invDet;
        outNormalMat9[8] = (a11 * a00 - a01 * a10) * invDet;
    }

    public static boolean invert4x4(float[] invOut, float[] m) {
        float[] inv = new float[16];
        inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15]
                + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
        inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15]
                - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
        inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15]
                + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
        inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14]
                - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
        inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15]
                - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
        inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15]
                + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
        inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15]
                - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
        inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14]
                + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
        inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15]
                + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
        inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15]
                - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
        inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15]
                + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
        inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14]
                - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11]
                - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11]
                + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11]
                - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10]
                + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];

        float det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
        if (Math.abs(det) < 1e-8f) {
            return false;
        }
        float invDet = 1.0f / det;
        for (int i = 0; i < 16; i++) {
            invOut[i] = inv[i] * invDet;
        }
        return true;
    }
}
