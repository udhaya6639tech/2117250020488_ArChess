package com.archess.graphics.software;

/**
 * Orbit-capable 3D perspective camera for the pure-Java software renderer,
 * providing thread-safe rotation, zoom, basis vectors, and ray-to-board-plane
 * intersection for fingertip-to-square mapping.
 */
public class SoftwareCamera {

    public static final float MIN_PITCH_DEG = 45.0f;
    public static final float MAX_PITCH_DEG = 90.0f;
    public static final float MIN_DISTANCE = 6.5f;
    public static final float MAX_DISTANCE = 22.0f;
    public static final float FOV_DEGREES = 45.0f;

    private float targetX = 0.0f;
    private float targetY = 0.0f;
    private float targetZ = 0.0f;

    // Straight top-down view facing the webcam directly
    private float yawDegrees = 0.0f;
    private float pitchDegrees = 90.0f;
    private float distance = 13.5f;

    private float posX, posY, posZ;
    private float rightX, rightY, rightZ;
    private float upX, upY, upZ;
    private float fwdX, fwdY, fwdZ;

    public SoftwareCamera() {
        recomputeBasis();
    }

    public synchronized void orbit(float deltaYawDeg, float deltaPitchDeg) {
        yawDegrees = (yawDegrees + deltaYawDeg) % 360.0f;
        pitchDegrees = clamp(pitchDegrees + deltaPitchDeg, MIN_PITCH_DEG, MAX_PITCH_DEG);
        recomputeBasis();
    }

    public synchronized void zoom(float deltaDistance) {
        distance = clamp(distance + deltaDistance, MIN_DISTANCE, MAX_DISTANCE);
        recomputeBasis();
    }

    public synchronized float getYawDegrees() {
        return yawDegrees;
    }

    public synchronized float getPitchDegrees() {
        return pitchDegrees;
    }

    public synchronized float getDistance() {
        return distance;
    }

    public synchronized void copyBasis(float[] outBasis12) {
        outBasis12[0] = posX;   outBasis12[1] = posY;   outBasis12[2] = posZ;
        outBasis12[3] = rightX; outBasis12[4] = rightY; outBasis12[5] = rightZ;
        outBasis12[6] = upX;    outBasis12[7] = upY;    outBasis12[8] = upZ;
        outBasis12[9] = fwdX;   outBasis12[10] = fwdY;  outBasis12[11] = fwdZ;
    }

    /**
     * Intersects a normalized screen coordinate (nx, ny in [0, 1]) with the
     * horizontal chessboard plane (y = 0) and returns {worldX, worldZ}, or null
     * if parallel.
     */
    public synchronized float[] screenToBoardPlane(float normX, float normY, int width, int height) {
        float aspect = (height > 0) ? (float) width / height : 1.0f;
        float tanHalfFov = (float) Math.tan(Math.toRadians(FOV_DEGREES) * 0.5);

        float ndcX = (normX * 2.0f - 1.0f) * aspect * tanHalfFov;
        float ndcY = (1.0f - normY * 2.0f) * tanHalfFov;

        float dirX = fwdX + rightX * ndcX + upX * ndcY;
        float dirY = fwdY + rightY * ndcX + upY * ndcY;
        float dirZ = fwdZ + rightZ * ndcX + upZ * ndcY;

        if (Math.abs(dirY) < 1e-4f) {
            return null;
        }
        float t = -posY / dirY;
        if (t <= 0.0f) {
            return null;
        }
        return new float[]{posX + dirX * t, posZ + dirZ * t};
    }

    private void recomputeBasis() {
        double yawRad = Math.toRadians(yawDegrees);
        double pitchRad = Math.toRadians(pitchDegrees);
        double horiz = distance * Math.cos(pitchRad);

        posX = targetX + (float) (horiz * Math.sin(yawRad));
        posY = targetY + (float) (distance * Math.sin(pitchRad));
        posZ = targetZ + (float) (horiz * Math.cos(yawRad));

        float fx = targetX - posX;
        float fy = targetY - posY;
        float fz = targetZ - posZ;
        float fLen = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fwdX = fx / fLen;
        fwdY = fy / fLen;
        fwdZ = fz / fLen;

        // Gimbal-safe right and up calculation:
        // When pitch is close to 90 degrees (looking straight down at board),
        // world up (0, 1, 0) becomes nearly parallel to fwd.
        // For top-down chess, White is at +Z (screen bottom), Black is at -Z (screen top),
        // File A is -X (screen left), File H is +X (screen right).
        if (Math.abs(fwdY) > 0.995f) {
            // Looking straight down:
            // Screen Right = +X (1, 0, 0)
            // Screen Up = -Z (0, 0, -1)
            rightX = 1.0f;
            rightY = 0.0f;
            rightZ = 0.0f;

            upX = 0.0f;
            upY = 0.0f;
            upZ = (fwdY < 0.0f) ? -1.0f : 1.0f;
        } else {
            // right = normalize(fwd x (0, 1, 0))
            float rx = -fwdZ;
            float rz = fwdX;
            float rLen = (float) Math.sqrt(rx * rx + rz * rz);
            rightX = (rLen > 1e-6f) ? rx / rLen : 1.0f;
            rightY = 0.0f;
            rightZ = (rLen > 1e-6f) ? rz / rLen : 0.0f;

            // up = right x fwd
            upX = rightY * fwdZ - rightZ * fwdY;
            upY = rightZ * fwdX - rightX * fwdZ;
            upZ = rightX * fwdY - rightY * fwdX;
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
