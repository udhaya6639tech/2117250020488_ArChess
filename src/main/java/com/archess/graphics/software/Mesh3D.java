package com.archess.graphics.software;

import com.archess.engine.ChessPiece.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Stores reusable primitive-array 3D triangle mesh data for board geometry and
 * all six chess piece types, avoiding per-frame object allocation.
 */
public final class Mesh3D {

    private static final int LATHE_SEGMENTS = 18;

    public final float[] vx;
    public final float[] vy;
    public final float[] vz;
    public final float[] nx;
    public final float[] ny;
    public final float[] nz;
    public final int vertexCount;
    public final int triangleCount;

    private Mesh3D(float[] interleaved) {
        this.vertexCount = interleaved.length / 6;
        this.triangleCount = vertexCount / 3;
        this.vx = new float[vertexCount];
        this.vy = new float[vertexCount];
        this.vz = new float[vertexCount];
        this.nx = new float[vertexCount];
        this.ny = new float[vertexCount];
        this.nz = new float[vertexCount];

        for (int i = 0; i < vertexCount; i++) {
            int b = i * 6;
            vx[i] = interleaved[b];
            vy[i] = interleaved[b + 1];
            vz[i] = interleaved[b + 2];
            nx[i] = interleaved[b + 3];
            ny[i] = interleaved[b + 4];
            nz[i] = interleaved[b + 5];
        }
    }

    public static Mesh3D createBox(float cx, float cy, float cz, float sx, float sy, float sz) {
        List<Float> out = new ArrayList<>(36 * 6);
        addBox(out, cx, cy, cz, sx, sy, sz);
        return fromList(out);
    }

    public static Mesh3D createDisc(float radius, float y, int segments) {
        List<Float> out = new ArrayList<>(segments * 3 * 6);
        for (int i = 0; i < segments; i++) {
            double a0 = i * (Math.PI * 2.0 / segments);
            double a1 = (i + 1) * (Math.PI * 2.0 / segments);
            float x0 = (float) (Math.cos(a0) * radius);
            float z0 = (float) (Math.sin(a0) * radius);
            float x1 = (float) (Math.cos(a1) * radius);
            float z1 = (float) (Math.sin(a1) * radius);
            addVertex(out, 0f, y, 0f, 0f, 1f, 0f);
            addVertex(out, x1, y, z1, 0f, 1f, 0f);
            addVertex(out, x0, y, z0, 0f, 1f, 0f);
        }
        return fromList(out);
    }

    public static Mesh3D createForPiece(Type type) {
        List<Float> out = new ArrayList<>();
        switch (type) {
            case PAWN -> buildPawn(out);
            case ROOK -> buildRook(out);
            case KNIGHT -> buildKnight(out);
            case BISHOP -> buildBishop(out);
            case QUEEN -> buildQueen(out);
            case KING -> buildKing(out);
        }
        return fromList(out);
    }

    private static Mesh3D fromList(List<Float> list) {
        float[] arr = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            arr[i] = list.get(i);
        }
        return new Mesh3D(arr);
    }

    private static void buildPawn(List<Float> out) {
        float[] r = {0.0f, 0.30f, 0.30f, 0.24f, 0.16f, 0.11f, 0.16f, 0.19f, 0.18f, 0.12f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.08f, 0.16f, 0.30f, 0.48f, 0.53f, 0.62f, 0.72f, 0.80f, 0.83f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);
    }

    private static void buildRook(List<Float> out) {
        float[] r = {0.0f, 0.33f, 0.33f, 0.26f, 0.22f, 0.21f, 0.27f, 0.27f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.10f, 0.18f, 0.56f, 0.72f, 0.78f, 0.90f, 0.90f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);

        float offset = 0.19f;
        addBox(out,  offset, 0.96f,  offset, 0.11f, 0.12f, 0.11f);
        addBox(out, -offset, 0.96f,  offset, 0.11f, 0.12f, 0.11f);
        addBox(out,  offset, 0.96f, -offset, 0.11f, 0.12f, 0.11f);
        addBox(out, -offset, 0.96f, -offset, 0.11f, 0.12f, 0.11f);
    }

    private static void buildKnight(List<Float> out) {
        float[] r = {0.0f, 0.33f, 0.33f, 0.25f, 0.19f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.10f, 0.18f, 0.34f, 0.34f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);

        addBox(out, 0.0f, 0.50f,  0.03f, 0.24f, 0.36f, 0.28f);
        addBox(out, 0.0f, 0.78f, -0.02f, 0.22f, 0.28f, 0.30f);
        addBox(out, 0.0f, 0.76f, -0.22f, 0.16f, 0.16f, 0.22f);
        addBox(out, -0.07f, 0.98f, 0.03f, 0.06f, 0.14f, 0.08f);
        addBox(out,  0.07f, 0.98f, 0.03f, 0.06f, 0.14f, 0.08f);
    }

    private static void buildBishop(List<Float> out) {
        float[] r = {0.0f, 0.33f, 0.33f, 0.25f, 0.17f, 0.13f, 0.20f, 0.19f, 0.13f, 0.05f, 0.07f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.10f, 0.18f, 0.45f, 0.68f, 0.75f, 0.88f, 1.04f, 1.14f, 1.18f, 1.24f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);
        addBox(out, 0.0f, 0.94f, -0.14f, 0.06f, 0.14f, 0.08f);
    }

    private static void buildQueen(List<Float> out) {
        float[] r = {0.0f, 0.35f, 0.35f, 0.27f, 0.18f, 0.13f, 0.21f, 0.16f, 0.24f, 0.18f, 0.08f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.10f, 0.20f, 0.56f, 0.84f, 0.92f, 1.06f, 1.22f, 1.28f, 1.38f, 1.42f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);

        for (int i = 0; i < 6; i++) {
            double angle = i * (Math.PI * 2.0 / 6.0);
            float cx = (float) (Math.cos(angle) * 0.18);
            float cz = (float) (Math.sin(angle) * 0.18);
            addBox(out, cx, 1.30f, cz, 0.06f, 0.14f, 0.06f);
        }
    }

    private static void buildKing(List<Float> out) {
        float[] r = {0.0f, 0.36f, 0.36f, 0.28f, 0.19f, 0.15f, 0.23f, 0.19f, 0.25f, 0.20f, 0.0f};
        float[] y = {0.00f, 0.00f, 0.11f, 0.22f, 0.62f, 0.94f, 1.02f, 1.18f, 1.32f, 1.36f, 1.36f};
        addLatheProfile(out, r, y, LATHE_SEGMENTS);

        addBox(out, 0.0f, 1.47f, 0.0f, 0.06f, 0.22f, 0.06f);
        addBox(out, 0.0f, 1.50f, 0.0f, 0.18f, 0.06f, 0.06f);
    }

    private static void addLatheProfile(List<Float> out, float[] radii, float[] heights, int segments) {
        for (int ring = 0; ring < radii.length - 1; ring++) {
            float r0 = radii[ring];
            float y0 = heights[ring];
            float r1 = radii[ring + 1];
            float y1 = heights[ring + 1];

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
                    addTriangle(out, x00, y0, z00, x10, y1, z10, x01, y0, z01);
                }
                if (r1 > 0.0f) {
                    addTriangle(out, x01, y0, z01, x10, y1, z10, x11, y1, z11);
                }
            }
        }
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

    private static void addTriangle(
            List<Float> out,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2
    ) {
        float ux = x1 - x0, uy = y1 - y0, uz = z1 - z0;
        float vx = x2 - x0, vy = y2 - y0, vz = z2 - z0;
        float nx = uy * vz - uz * vy;
        float ny = uz * vx - ux * vz;
        float nz = ux * vy - uy * vx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-6f) {
            nx /= len;
            ny /= len;
            nz /= len;
        } else {
            nx = 0f;
            ny = 1f;
            nz = 0f;
        }
        addVertex(out, x0, y0, z0, nx, ny, nz);
        addVertex(out, x1, y1, z1, nx, ny, nz);
        addVertex(out, x2, y2, z2, nx, ny, nz);
    }

    private static void addVertex(List<Float> out, float x, float y, float z, float nx, float ny, float nz) {
        out.add(x);
        out.add(y);
        out.add(z);
        out.add(nx);
        out.add(ny);
        out.add(nz);
    }
}
