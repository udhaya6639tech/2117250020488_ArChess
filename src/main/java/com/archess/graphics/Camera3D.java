package com.archess.graphics;

/**
 * Provides an orbit-capable 3D perspective camera centered on the chessboard,
 * with clamped pitch and zoom limits plus column-major 4x4 matrix utilities.
 */
public class Camera3D {

    public static final float MIN_PITCH_DEG = 18.0f;
    public static final float MAX_PITCH_DEG = 80.0f;
    public static final float MIN_DISTANCE = 6.5f;
    public static final float MAX_DISTANCE = 22.0f;

    private float targetX = 0.0f;
    private float targetY = 0.25f;
    private float targetZ = 0.0f;

    private float yawDegrees = 22.0f;
    private float pitchDegrees = 38.0f;
    private float distance = 13.5f;

    private float posX;
    private float posY;
    private float posZ;

    private float fovDegrees = 45.0f;
    private float aspectRatio = 1.0f;
    private float nearPlane = 0.1f;
    private float farPlane = 100.0f;

    public Camera3D() {
        updatePositionFromOrbit();
    }

    /**
     * Rotates the camera around the centered chessboard target.
     *
     * @param deltaYawDegrees   horizontal rotation delta in degrees
     * @param deltaPitchDegrees vertical angle delta in degrees (clamped to prevent flipping)
     */
    public synchronized void orbit(float deltaYawDegrees, float deltaPitchDegrees) {
        yawDegrees = (yawDegrees + deltaYawDegrees) % 360.0f;
        pitchDegrees = clamp(pitchDegrees + deltaPitchDegrees, MIN_PITCH_DEG, MAX_PITCH_DEG);
        updatePositionFromOrbit();
    }

    /**
     * Adjusts camera distance from the board within safe zoom limits.
     *
     * @param deltaDistance zoom delta (negative zooms in, positive zooms out)
     */
    public synchronized void zoom(float deltaDistance) {
        distance = clamp(distance + deltaDistance, MIN_DISTANCE, MAX_DISTANCE);
        updatePositionFromOrbit();
    }

    public synchronized void setAspectRatio(float aspectRatio) {
        if (aspectRatio > 0.0f && Float.isFinite(aspectRatio)) {
            this.aspectRatio = aspectRatio;
        }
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

    public synchronized float getPosX() {
        return posX;
    }

    public synchronized float getPosY() {
        return posY;
    }

    public synchronized float getPosZ() {
        return posZ;
    }

    private void updatePositionFromOrbit() {
        double yawRad = Math.toRadians(yawDegrees);
        double pitchRad = Math.toRadians(pitchDegrees);
        double horizDist = distance * Math.cos(pitchRad);

        this.posX = targetX + (float) (horizDist * Math.sin(yawRad));
        this.posY = targetY + (float) (distance * Math.sin(pitchRad));
        this.posZ = targetZ + (float) (horizDist * Math.cos(yawRad));
    }

    /**
     * Computes a column-major 4x4 perspective projection matrix.
     */
    public synchronized float[] getProjectionMatrix() {
        float[] m = new float[16];
        float f = (float) (1.0 / Math.tan(Math.toRadians(fovDegrees) / 2.0));
        float rangeInv = 1.0f / (nearPlane - farPlane);

        m[0] = f / aspectRatio;
        m[5] = f;
        m[10] = (farPlane + nearPlane) * rangeInv;
        m[11] = -1.0f;
        m[14] = (2.0f * farPlane * nearPlane) * rangeInv;
        return m;
    }

    /**
     * Computes a column-major 4x4 look-at view matrix from camera position to target.
     */
    public synchronized float[] getViewMatrix() {
        float fx = targetX - posX;
        float fy = targetY - posY;
        float fz = targetZ - posZ;
        float fLen = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fLen > 0.0f) {
            fx /= fLen;
            fy /= fLen;
            fz /= fLen;
        }

        // World up = (0, 1, 0); s = normalize(f x up)
        float sx = -fz;
        float sy = 0.0f;
        float sz = fx;
        float sLen = (float) Math.sqrt(sx * sx + sz * sz);
        if (sLen > 0.0f) {
            sx /= sLen;
            sz /= sLen;
        }

        // u = s x f
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;

        float[] m = new float[16];
        m[0] = sx;
        m[4] = sy;
        m[8] = sz;
        m[12] = -(sx * posX + sy * posY + sz * posZ);

        m[1] = ux;
        m[5] = uy;
        m[9] = uz;
        m[13] = -(ux * posX + uy * posY + uz * posZ);

        m[2] = -fx;
        m[6] = -fy;
        m[10] = -fz;
        m[14] = (fx * posX + fy * posY + fz * posZ);

        m[15] = 1.0f;
        return m;
    }

    public static float[] createIdentity() {
        return new float[]{
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
        };
    }

    public static float[] createTranslation(float tx, float ty, float tz) {
        return new float[]{
            1,  0,  0,  0,
            0,  1,  0,  0,
            0,  0,  1,  0,
            tx, ty, tz, 1
        };
    }

    public static float[] createTranslationAndRotationY(float tx, float ty, float tz, float yawRad) {
        float c = (float) Math.cos(yawRad);
        float s = (float) Math.sin(yawRad);
        return new float[]{
            c,  0, -s, 0,
            0,  1,  0, 0,
            s,  0,  c, 0,
            tx, ty, tz, 1
        };
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
