package com.archess.android.arcore;

import com.archess.engine.ChessPiece.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates smooth 3D interleaved triangle meshes {@code [x, y, z, nx, ny, nz]}
 * for the AR hologram chessboard plinth, raised beveled squares, trim, contact shadows,
 * placement preview grid, and all 6 Staunton-proportioned chess piece types.
 */
public final class ArPieceMeshBuilder {

    public static final int FLOATS_PER_VERTEX = 6;
    private static final int PIECE_SEGMENTS = 32;

    private ArPieceMeshBuilder() {
    }

    public static float[] buildBoardPlinthMesh() {
        List<Float> out = new ArrayList<>();
        // Main heavy plinth resting flush at floor y = 0 up to y = 0.21
        addBox(out, 0f, 0.105f, 0f, 8.86f, 0.21f, 8.86f);
        // Slightly inset upper deck from y = 0.21 to y = 0.24
        addBox(out, 0f, 0.225f, 0f, 8.48f, 0.03f, 8.48f);
        return toFloatArray(out);
    }

    public static float[] buildBoardTrimMesh() {
        List<Float> out = new ArrayList<>();
        float y = 0.248f;
        float h = 0.016f;
        float barLen = 8.16f;
        float barThick = 0.06f;
        addBox(out, 0f, y,  4.05f, barLen, h, barThick);
        addBox(out, 0f, y, -4.05f, barLen, h, barThick);
        addBox(out,  4.05f, y, 0f, barThick, h, barLen);
        addBox(out, -4.05f, y, 0f, barThick, h, barLen);
        return toFloatArray(out);
    }

    /**
     * Raised beveled square sitting on top of the plinth from y = 0.24 to y = 0.28.
     */
    public static float[] buildRaisedSquareMesh() {
        List<Float> out = new ArrayList<>();
        addBox(out, 0f, ArBoardTransform.PLINTH_HEIGHT + 0.015f, 0f, 0.985f, 0.03f, 0.985f);
        addBox(out, 0f, ArBoardTransform.PLINTH_HEIGHT + 0.035f, 0f, 0.945f, 0.01f, 0.945f);
        return toFloatArray(out);
    }

    /**
     * Radial disc for soft contact shadows (stores radial factor {@code 0..1} in {@code nx}).
     */
    public static float[] buildShadowDiscMesh(int segments) {
        int segs = Math.max(12, segments);
        List<Float> out = new ArrayList<>(segs * 3 * FLOATS_PER_VERTEX);
        for (int i = 0; i < segs; i++) {
            double a0 = i * (Math.PI * 2.0 / segs);
            double a1 = (i + 1) * (Math.PI * 2.0 / segs);
            float x0 = (float) Math.cos(a0);
            float z0 = (float) Math.sin(a0);
            float x1 = (float) Math.cos(a1);
            float z1 = (float) Math.sin(a1);
            // nx carries edge radial intensity: 0 at center, 1 at outer rim
            addVertex(out, 0f, 0f, 0f, 0f, 1f, 0f);
            addVertex(out, x1, 0f, z1, 1f, 1f, 0f);
            addVertex(out, x0, 0f, z0, 1f, 1f, 0f);
        }
        return toFloatArray(out);
    }

    public static float[] buildHighlightTileMesh() {
        List<Float> out = new ArrayList<>(6 * FLOATS_PER_VERTEX);
        addQuad(out,
                -0.46f, 0f,  0.46f,
                 0.46f, 0f,  0.46f,
                 0.46f, 0f, -0.46f,
                -0.46f, 0f, -0.46f,
                0f, 1f, 0f);
        return toFloatArray(out);
    }

    public static float[] buildHighlightRingMesh() {
        List<Float> out = new ArrayList<>();
        float inner = 0.28f;
        float outer = 0.43f;
        int segs = 28;
        for (int i = 0; i < segs; i++) {
            double a0 = i * (Math.PI * 2.0 / segs);
            double a1 = (i + 1) * (Math.PI * 2.0 / segs);
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            addQuad(out,
                    inner * c0, 0f, inner * s0,
                    outer * c0, 0f, outer * s0,
                    outer * c1, 0f, outer * s1,
                    inner * c1, 0f, inner * s1,
                    0f, 1f, 0f);
        }
        return toFloatArray(out);
    }

    /**
     * Holographic 8x8 footprint + corner reticle brackets used prior to anchor placement.
     */
    public static float[] buildPlacementPreviewMesh() {
        List<Float> out = new ArrayList<>();
        float y = 0.006f;
        float half = 4.0f;
        float lineHalf = 0.045f;
        for (int i = 0; i <= 8; i++) {
            float pos = -half + i;
            addThinLineQuad(out, -half, pos, half, pos, y, lineHalf);
            addThinLineQuad(out, pos, -half, pos, half, y, lineHalf);
        }
        // Corner L-brackets slightly outside footprint
        float outer = 4.35f;
        float arm = 1.2f;
        float thick = 0.08f;
        addThinLineQuad(out, -outer,  outer, -outer + arm,  outer, y + 0.002f, thick);
        addThinLineQuad(out, -outer,  outer - arm, -outer,  outer, y + 0.002f, thick);
        addThinLineQuad(out,  outer - arm,  outer,  outer,  outer, y + 0.002f, thick);
        addThinLineQuad(out,  outer,  outer - arm,  outer,  outer, y + 0.002f, thick);
        addThinLineQuad(out, -outer, -outer, -outer + arm, -outer, y + 0.002f, thick);
        addThinLineQuad(out, -outer, -outer, -outer, -outer + arm, y + 0.002f, thick);
        addThinLineQuad(out,  outer - arm, -outer,  outer, -outer, y + 0.002f, thick);
        addThinLineQuad(out,  outer, -outer,  outer, -outer + arm, y + 0.002f, thick);
        return toFloatArray(out);
    }

    public static float[] buildPieceMesh(Type type) {
        List<Float> out = new ArrayList<>();
        switch (type) {
            case PAWN -> buildPawn(out);
            case ROOK -> buildRook(out);
            case KNIGHT -> buildKnight(out);
            case BISHOP -> buildBishop(out);
            case QUEEN -> buildQueen(out);
            case KING -> buildKing(out);
        }
        return toFloatArray(out);
    }

    private static void buildPawn(List<Float> out) {
        float[] r = {0.0f, 0.31f, 0.32f, 0.28f, 0.21f, 0.14f, 0.10f, 0.17f, 0.11f, 0.17f, 0.19f, 0.15f, 0.08f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.06f, 0.13f, 0.21f, 0.35f, 0.50f, 0.54f, 0.58f, 0.65f, 0.74f, 0.82f, 0.87f, 0.89f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);
    }

    private static void buildRook(List<Float> out) {
        float[] r = {0.0f, 0.34f, 0.35f, 0.30f, 0.24f, 0.21f, 0.20f, 0.27f, 0.28f, 0.21f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.07f, 0.15f, 0.24f, 0.55f, 0.72f, 0.78f, 0.90f, 0.90f, 0.84f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);

        for (int i = 0; i < 6; i++) {
            double ang = i * (Math.PI * 2.0 / 6.0);
            float cx = (float) Math.cos(ang) * 0.23f;
            float cz = (float) Math.sin(ang) * 0.23f;
            addBox(out, cx, 0.97f, cz, 0.10f, 0.14f, 0.10f);
        }
    }

    private static void buildKnight(List<Float> out) {
        float[] r = {0.0f, 0.34f, 0.35f, 0.29f, 0.23f, 0.19f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.07f, 0.15f, 0.23f, 0.34f, 0.34f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);

        // Sculpted arched horse body, neck crest, forward-facing muzzle (-Z), and ears
        addBox(out, 0.0f, 0.45f, 0.04f, 0.25f, 0.24f, 0.31f);
        addBox(out, 0.0f, 0.66f, 0.01f, 0.22f, 0.28f, 0.27f);
        addBox(out, 0.0f, 0.87f, -0.04f, 0.19f, 0.23f, 0.25f);
        // Snout / muzzle tapering forward (-Z)
        addBox(out, 0.0f, 0.82f, -0.22f, 0.14f, 0.14f, 0.22f);
        addBox(out, 0.0f, 0.78f, -0.34f, 0.10f, 0.10f, 0.10f);
        // Mane ridge along the back (+Z)
        addBox(out, 0.0f, 0.72f, 0.15f, 0.07f, 0.40f, 0.08f);
        // Pointed ears
        addBox(out, -0.065f, 1.04f, 0.01f, 0.055f, 0.14f, 0.07f);
        addBox(out,  0.065f, 1.04f, 0.01f, 0.055f, 0.14f, 0.07f);
    }

    private static void buildBishop(List<Float> out) {
        float[] r = {0.0f, 0.33f, 0.34f, 0.28f, 0.21f, 0.15f, 0.12f, 0.20f, 0.14f, 0.20f, 0.17f, 0.09f, 0.04f, 0.075f, 0.04f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.07f, 0.16f, 0.24f, 0.48f, 0.68f, 0.74f, 0.79f, 0.91f, 1.04f, 1.16f, 1.22f, 1.27f, 1.32f, 1.34f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);
        addBox(out, 0.0f, 0.98f, -0.14f, 0.045f, 0.14f, 0.08f);
    }

    private static void buildQueen(List<Float> out) {
        float[] r = {0.0f, 0.36f, 0.37f, 0.31f, 0.23f, 0.16f, 0.12f, 0.22f, 0.15f, 0.24f, 0.20f, 0.08f, 0.06f, 0.09f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.08f, 0.18f, 0.28f, 0.58f, 0.85f, 0.92f, 0.99f, 1.20f, 1.28f, 1.35f, 1.40f, 1.45f, 1.49f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);

        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI * 2.0 / 8.0);
            float cx = (float) Math.cos(ang) * 0.20f;
            float cz = (float) Math.sin(ang) * 0.20f;
            addBox(out, cx, 1.31f, cz, 0.055f, 0.14f, 0.055f);
        }
    }

    private static void buildKing(List<Float> out) {
        float[] r = {0.0f, 0.38f, 0.39f, 0.32f, 0.24f, 0.17f, 0.13f, 0.24f, 0.17f, 0.25f, 0.22f, 0.10f, 0.0f};
        float[] y = {0.0f, 0.00f, 0.08f, 0.19f, 0.30f, 0.64f, 0.94f, 1.02f, 1.11f, 1.31f, 1.38f, 1.42f, 1.42f};
        addSmoothLathe(out, r, y, PIECE_SEGMENTS);

        // Regal cross finial
        addBox(out, 0.0f, 1.54f, 0.0f, 0.065f, 0.25f, 0.065f);
        addBox(out, 0.0f, 1.57f, 0.0f, 0.20f, 0.065f, 0.065f);
    }

    /**
     * Generates smooth-shaded lathe rings by computing radial + vertical slope normals per ring.
     */
    private static void addSmoothLathe(List<Float> out, float[] radii, float[] heights, int segments) {
        int ringCount = radii.length;
        float[] ringNr = new float[ringCount];
        float[] ringNy = new float[ringCount];
        for (int i = 0; i < ringCount; i++) {
            int iPrev = Math.max(0, i - 1);
            int iNext = Math.min(ringCount - 1, i + 1);
            float dr = radii[iNext] - radii[iPrev];
            float dy = heights[iNext] - heights[iPrev];
            // Outward profile tangent is (dr, dy) -> outward normal is (dy, -dr)
            float nr = dy;
            float ny = -dr;
            if (radii[i] <= 0.0001f) {
                nr = 0.0f;
                ny = (i == 0) ? -1.0f : 1.0f;
            }
            float len = (float) Math.hypot(nr, ny);
            if (len > 1e-6f) {
                nr /= len;
                ny /= len;
            } else {
                nr = 1.0f;
                ny = 0.0f;
            }
            ringNr[i] = nr;
            ringNy[i] = ny;
        }

        for (int ring = 0; ring < ringCount - 1; ring++) {
            float r0 = radii[ring], y0 = heights[ring];
            float r1 = radii[ring + 1], y1 = heights[ring + 1];
            float nr0 = ringNr[ring], ny0 = ringNy[ring];
            float nr1 = ringNr[ring + 1], ny1 = ringNy[ring + 1];

            for (int seg = 0; seg < segments; seg++) {
                double a0 = seg * (Math.PI * 2.0 / segments);
                double a1 = (seg + 1) * (Math.PI * 2.0 / segments);
                float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
                float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

                float x00 = r0 * c0, z00 = r0 * s0;
                float x01 = r0 * c1, z01 = r0 * s1;
                float x10 = r1 * c0, z10 = r1 * s0;
                float x11 = r1 * c1, z11 = r1 * s1;

                if (r0 > 0.0f) {
                    addVertex(out, x00, y0, z00, nr0 * c0, ny0, nr0 * s0);
                    addVertex(out, x10, y1, z10, nr1 * c0, ny1, nr1 * s0);
                    addVertex(out, x01, y0, z01, nr0 * c1, ny0, nr0 * s1);
                }
                if (r1 > 0.0f) {
                    addVertex(out, x01, y0, z01, nr0 * c1, ny0, nr0 * s1);
                    addVertex(out, x10, y1, z10, nr1 * c0, ny1, nr1 * s0);
                    addVertex(out, x11, y1, z11, nr1 * c1, ny1, nr1 * s1);
                }
            }
        }
    }

    private static void addThinLineQuad(
            List<Float> out,
            float x0, float z0,
            float x1, float z1,
            float y,
            float halfWidth
    ) {
        float minX = Math.min(x0, x1) - halfWidth;
        float maxX = Math.max(x0, x1) + halfWidth;
        float minZ = Math.min(z0, z1) - halfWidth;
        float maxZ = Math.max(z0, z1) + halfWidth;
        addQuad(out, minX, y, maxZ, maxX, y, maxZ, maxX, y, minZ, minX, y, minZ, 0f, 1f, 0f);
    }

    private static void addBox(List<Float> out, float cx, float cy, float cz, float sx, float sy, float sz) {
        float hx = sx * 0.5f, hy = sy * 0.5f, hz = sz * 0.5f;
        float x0 = cx - hx, x1 = cx + hx;
        float y0 = cy - hy, y1 = cy + hy;
        float z0 = cz - hz, z1 = cz + hz;

        addQuad(out, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,  0,  0,  1);
        addQuad(out, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,  0,  0, -1);
        addQuad(out, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1,  0,  0);
        addQuad(out, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1,  1,  0,  0);
        addQuad(out, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0,  0,  1,  0);
        addQuad(out, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1,  0, -1,  0);
    }

    private static void addQuad(
            List<Float> out,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz
    ) {
        addVertex(out, x0, y0, z0, nx, ny, nz);
        addVertex(out, x1, y1, z1, nx, ny, nz);
        addVertex(out, x2, y2, z2, nx, ny, nz);
        addVertex(out, x0, y0, z0, nx, ny, nz);
        addVertex(out, x2, y2, z2, nx, ny, nz);
        addVertex(out, x3, y3, z3, nx, ny, nz);
    }

    private static void addVertex(List<Float> out, float x, float y, float z, float nx, float ny, float nz) {
        out.add(x);
        out.add(y);
        out.add(z);
        out.add(nx);
        out.add(ny);
        out.add(nz);
    }

    private static float[] toFloatArray(List<Float> list) {
        float[] arr = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            arr[i] = list.get(i);
        }
        return arr;
    }
}
