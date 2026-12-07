package com.archess.web;

import com.archess.graphics.software.SoftwareCamera;

/**
 * Smooth 360-degree orbit camera for the TeaVM browser edition.
 * Supports full 360-degree horizontal yaw, 22-89.5 degree vertical pitch,
 * smooth exponential damping, mouse/hand rotation, wheel zoom, and reset.
 */
public class WebCamera3D {

    public static final float MIN_PITCH_DEG = 22.0f;
    public static final float MAX_PITCH_DEG = 89.5f;
    public static final float MIN_DISTANCE = 6.0f;
    public static final float MAX_DISTANCE = 22.0f;
    public static final float DEFAULT_YAW_DEG = 0.0f;
    public static final float DEFAULT_PITCH_DEG = 56.0f;
    public static final float DEFAULT_DISTANCE = 12.6f;

    private float targetYaw = DEFAULT_YAW_DEG;
    private float targetPitch = DEFAULT_PITCH_DEG;
    private float targetDistance = DEFAULT_DISTANCE;

    private float currentYaw = DEFAULT_YAW_DEG;
    private float currentPitch = DEFAULT_PITCH_DEG;
    private float currentDistance = DEFAULT_DISTANCE;

    private float posX, posY, posZ;
    private float rightX, rightY, rightZ;
    private float upX, upY, upZ;
    private float fwdX, fwdY, fwdZ;

    public WebCamera3D() {
        recomputeBasis();
    }

    public void orbit(float deltaYawDeg, float deltaPitchDeg) {
        targetYaw = normalizeAngle360(targetYaw + deltaYawDeg);
        targetPitch = clamp(targetPitch + deltaPitchDeg, MIN_PITCH_DEG, MAX_PITCH_DEG);
    }

    public void zoom(float deltaDistance) {
        targetDistance = clamp(targetDistance + deltaDistance, MIN_DISTANCE, MAX_DISTANCE);
    }

    public void setView(float yawDeg, float pitchDeg, float distance) {
        this.targetYaw = normalizeAngle360(yawDeg);
        this.targetPitch = clamp(pitchDeg, MIN_PITCH_DEG, MAX_PITCH_DEG);
        this.targetDistance = clamp(distance, MIN_DISTANCE, MAX_DISTANCE);
    }

    public void resetView(boolean portrait) {
        setView(DEFAULT_YAW_DEG, DEFAULT_PITCH_DEG, portrait ? 16.5f : DEFAULT_DISTANCE);
    }

    public void setTopDownView(boolean portrait) {
        setView(0.0f, MAX_PITCH_DEG, portrait ? 17.5f : 13.5f);
    }

    /**
     * Advances smooth camera interpolation; returns true if the camera moved.
     */
    public boolean updateSmooth() {
        float yawDiff = shortestAngleDelta(currentYaw, targetYaw);
        float pitchDiff = targetPitch - currentPitch;
        float distDiff = targetDistance - currentDistance;

        if (Math.abs(yawDiff) < 0.04f && Math.abs(pitchDiff) < 0.04f && Math.abs(distDiff) < 0.01f) {
            boolean snapped = (yawDiff != 0f || pitchDiff != 0f || distDiff != 0f);
            currentYaw = targetYaw;
            currentPitch = targetPitch;
            currentDistance = targetDistance;
            if (snapped) {
                recomputeBasis();
            }
            return snapped;
        }

        float factor = 0.28f;
        currentYaw = normalizeAngle360(currentYaw + yawDiff * factor);
        currentPitch += pitchDiff * factor;
        currentDistance += distDiff * factor;
        recomputeBasis();
        return true;
    }

    public void copyBasis(float[] outBasis12) {
        outBasis12[0] = posX;   outBasis12[1] = posY;   outBasis12[2] = posZ;
        outBasis12[3] = rightX; outBasis12[4] = rightY; outBasis12[5] = rightZ;
        outBasis12[6] = upX;    outBasis12[7] = upY;    outBasis12[8] = upZ;
        outBasis12[9] = fwdX;   outBasis12[10] = fwdY;  outBasis12[11] = fwdZ;
    }

    public float[] screenToBoardPlane(float normX, float normY, int width, int height) {
        float aspect = (height > 0) ? (float) width / height : 1.0f;
        float tanHalfFov = (float) Math.tan(Math.toRadians(SoftwareCamera.FOV_DEGREES) * 0.5);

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
        double yawRad = Math.toRadians(currentYaw);
        double pitchRad = Math.toRadians(currentPitch);
        double horiz = currentDistance * Math.cos(pitchRad);

        posX = (float) (horiz * Math.sin(yawRad));
        posY = (float) (currentDistance * Math.sin(pitchRad));
        posZ = (float) (horiz * Math.cos(yawRad));

        float fx = -posX;
        float fy = -posY;
        float fz = -posZ;
        float fLen = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fLen < 1e-5f) fLen = 1.0f;
        fwdX = fx / fLen;
        fwdY = fy / fLen;
        fwdZ = fz / fLen;

        // World up (0, 1, 0) cross fwd -> right = fwd x worldUp
        float rx = -fwdZ;
        float ry = 0.0f;
        float rz = fwdX;
        float rLen = (float) Math.sqrt(rx * rx + rz * rz);
        if (rLen < 1e-5f) {
            rightX = (float) Math.cos(yawRad);
            rightY = 0.0f;
            rightZ = -(float) Math.sin(yawRad);
        } else {
            rightX = rx / rLen;
            rightY = ry;
            rightZ = rz / rLen;
        }

        // up = right x fwd
        upX = rightY * fwdZ - rightZ * fwdY;
        upY = rightZ * fwdX - rightX * fwdZ;
        upZ = rightX * fwdY - rightY * fwdX;
    }

    private static float normalizeAngle360(float deg) {
        float r = deg % 360.0f;
        return (r < 0.0f) ? r + 360.0f : r;
    }

    private static float shortestAngleDelta(float fromDeg, float toDeg) {
        float diff = (toDeg - fromDeg) % 360.0f;
        if (diff > 180.0f) diff -= 360.0f;
        if (diff < -180.0f) diff += 360.0f;
        return diff;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
