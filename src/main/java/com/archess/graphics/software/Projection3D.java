package com.archess.graphics.software;

/**
 * Software 3D projection and Z-buffered Blinn-Phong scanline triangle rasterizer
 * operating directly on an ARGB integer pixel buffer with reusable scratch arrays.
 */
public class Projection3D {

    private static final float NEAR_Z = 0.25f;
    private static final float LIGHT_X = 0.42f;
    private static final float LIGHT_Y = 0.82f;
    private static final float LIGHT_Z = 0.45f;

    private final float lightDirX;
    private final float lightDirY;
    private final float lightDirZ;

    private float[] screenX = new float[2048];
    private float[] screenY = new float[2048];
    private float[] viewZ = new float[2048];
    private int[] shadeR = new int[2048];
    private int[] shadeG = new int[2048];
    private int[] shadeB = new int[2048];

    public Projection3D() {
        float len = (float) Math.sqrt(LIGHT_X * LIGHT_X + LIGHT_Y * LIGHT_Y + LIGHT_Z * LIGHT_Z);
        this.lightDirX = LIGHT_X / len;
        this.lightDirY = LIGHT_Y / len;
        this.lightDirZ = LIGHT_Z / len;
    }

    /**
     * Projects and rasterizes a {@link Mesh3D} into the target ARGB pixel &amp; depth buffers.
     */
    public void renderMesh(
            Mesh3D mesh,
            float tx, float ty, float tz,
            float yawRad,
            int baseR, int baseG, int baseB,
            int alpha,
            float specularStrength,
            float[] basis,
            int width, int height,
            int[] pixels, float[] zBuffer
    ) {
        int vCount = mesh.vertexCount;
        ensureCapacity(vCount);

        float cosY = (float) Math.cos(yawRad);
        float sinY = (float) Math.sin(yawRad);

        float camX = basis[0], camY = basis[1], camZ = basis[2];
        float rx = basis[3],   ry = basis[4],   rz = basis[5];
        float ux = basis[6],   uy = basis[7],   uz = basis[8];
        float fx = basis[9],   fy = basis[10],  fz = basis[11];

        float tanHalfFov = (float) Math.tan(Math.toRadians(SoftwareCamera.FOV_DEGREES) * 0.5);
        float focalY = (height * 0.5f) / tanHalfFov;
        float focalX = focalY;
        float halfW = width * 0.5f;
        float halfH = height * 0.5f;

        for (int i = 0; i < vCount; i++) {
            // Model transform: Y-rotation then translation
            float lx = mesh.vx[i];
            float ly = mesh.vy[i];
            float lz = mesh.vz[i];
            float wx = lx * cosY + lz * sinY + tx;
            float wy = ly + ty;
            float wz = -lx * sinY + lz * cosY + tz;

            float lnx = mesh.nx[i];
            float lny = mesh.ny[i];
            float lnz = mesh.nz[i];
            float wnx = lnx * cosY + lnz * sinY;
            float wny = lny;
            float wnz = -lnx * sinY + lnz * cosY;

            // Camera view transform
            float dx = wx - camX;
            float dy = wy - camY;
            float dz = wz - camZ;

            float vxCam = dx * rx + dy * ry + dz * rz;
            float vyCam = dx * ux + dy * uy + dz * uz;
            float vzCam = dx * fx + dy * fy + dz * fz;

            viewZ[i] = vzCam;
            if (vzCam > NEAR_Z) {
                float invZ = 1.0f / vzCam;
                screenX[i] = halfW + vxCam * invZ * focalX;
                screenY[i] = halfH - vyCam * invZ * focalY;
            }

            // Blinn-Phong directional + ambient + subtle rim shading
            float ndl = Math.max(0.0f, wnx * lightDirX + wny * lightDirY + wnz * lightDirZ);
            float spec = 0.0f;
            if (ndl > 0.0f && specularStrength > 0.0f) {
                float vdx = camX - wx, vdy = camY - wy, vdz = camZ - wz;
                float vLen = (float) Math.sqrt(vdx * vdx + vdy * vdy + vdz * vdz);
                if (vLen > 1e-4f) {
                    float hx = lightDirX + vdx / vLen;
                    float hy = lightDirY + vdy / vLen;
                    float hz = lightDirZ + vdz / vLen;
                    float hLen = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
                    if (hLen > 1e-4f) {
                        float ndh = Math.max(0.0f, (wnx * hx + wny * hy + wnz * hz) / hLen);
                        float p2 = ndh * ndh;
                        float p4 = p2 * p2;
                        float p16 = p4 * p4 * p4 * p4;
                        spec = specularStrength * p16 * 255.0f;
                    }
                }
            }
            float shade = 0.34f + 0.68f * ndl;
            shadeR[i] = clamp255(Math.round(baseR * shade + spec));
            shadeG[i] = clamp255(Math.round(baseG * shade + spec));
            shadeB[i] = clamp255(Math.round(baseB * shade + spec));
        }

        int triCount = mesh.triangleCount;
        for (int t = 0; t < triCount; t++) {
            int i0 = t * 3;
            int i1 = i0 + 1;
            int i2 = i0 + 2;

            float z0 = viewZ[i0], z1 = viewZ[i1], z2 = viewZ[i2];
            if (z0 <= NEAR_Z || z1 <= NEAR_Z || z2 <= NEAR_Z) {
                continue;
            }

            float x0 = screenX[i0], y0 = screenY[i0];
            float x1 = screenX[i1], y1 = screenY[i1];
            float x2 = screenX[i2], y2 = screenY[i2];

            // Screen-space back-face culling (CCW in OpenGL becomes negative area in Y-down screen)
            float cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (cross >= 0.0f) {
                continue;
            }

            int r = (shadeR[i0] + shadeR[i1] + shadeR[i2]) / 3;
            int g = (shadeG[i0] + shadeG[i1] + shadeG[i2]) / 3;
            int b = (shadeB[i0] + shadeB[i1] + shadeB[i2]) / 3;
            int argb = (alpha << 24) | (r << 16) | (g << 8) | b;

            rasterizeTriangle(x0, y0, z0, x1, y1, z1, x2, y2, z2, argb, alpha, width, height, pixels, zBuffer);
        }
    }

    private static void rasterizeTriangle(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            int argb, int alpha,
            int width, int height,
            int[] pixels, float[] zBuffer
    ) {
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) {
            return;
        }

        float denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(denom) < 1e-5f) {
            return;
        }
        float invDenom = 1.0f / denom;

        // Incremental barycentric step sizes per +1 X and +1 Y pixel
        float dw0dx = (y1 - y2) * invDenom;
        float dw0dy = (x2 - x1) * invDenom;
        float dw1dx = (y2 - y0) * invDenom;
        float dw1dy = (x0 - x2) * invDenom;

        float startCx = minX + 0.5f;
        float startCy = minY + 0.5f;
        float rowW0 = ((y1 - y2) * (startCx - x2) + (x2 - x1) * (startCy - y2)) * invDenom;
        float rowW1 = ((y2 - y0) * (startCx - x2) + (x0 - x2) * (startCy - y2)) * invDenom;

        float dz0 = z0 - z2;
        float dz1 = z1 - z2;

        for (int py = minY; py <= maxY; py++) {
            int rowOffset = py * width;
            float w0 = rowW0;
            float w1 = rowW1;
            for (int px = minX; px <= maxX; px++) {
                if (w0 >= -1e-4f && w1 >= -1e-4f) {
                    float w2 = 1.0f - w0 - w1;
                    if (w2 >= -1e-4f) {
                        float depth = z2 + w0 * dz0 + w1 * dz1;
                        int idx = rowOffset + px;
                        if (depth < zBuffer[idx]) {
                            if (alpha >= 255) {
                                zBuffer[idx] = depth;
                                pixels[idx] = argb;
                            } else {
                                pixels[idx] = blendOver(argb, pixels[idx], alpha);
                            }
                        }
                    }
                }
                w0 += dw0dx;
                w1 += dw1dx;
            }
            rowW0 += dw0dy;
            rowW1 += dw1dy;
        }
    }

    private static int blendOver(int srcArgb, int dstArgb, int alpha) {
        int dstA = (dstArgb >>> 24) & 0xFF;
        if (dstA == 0) {
            return srcArgb;
        }
        int invA = 255 - alpha;
        int sr = (srcArgb >>> 16) & 0xFF;
        int sg = (srcArgb >>> 8) & 0xFF;
        int sb = srcArgb & 0xFF;

        int dr = (dstArgb >>> 16) & 0xFF;
        int dg = (dstArgb >>> 8) & 0xFF;
        int db = dstArgb & 0xFF;

        int r = (sr * alpha + dr * invA) >> 8;
        int g = (sg * alpha + dg * invA) >> 8;
        int b = (sb * alpha + db * invA) >> 8;
        int outA = Math.min(255, alpha + ((dstA * invA) >> 8));
        return (outA << 24) | (r << 16) | (g << 8) | b;
    }

    private void ensureCapacity(int vCount) {
        if (screenX.length < vCount) {
            int newCap = Math.max(vCount, screenX.length * 2);
            screenX = new float[newCap];
            screenY = new float[newCap];
            viewZ = new float[newCap];
            shadeR = new int[newCap];
            shadeG = new int[newCap];
            shadeB = new int[newCap];
        }
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
