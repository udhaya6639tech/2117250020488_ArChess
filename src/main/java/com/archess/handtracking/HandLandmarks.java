package com.archess.handtracking;

/**
 * Immutable container for 21 normalized 3D hand landmarks in [0, 1] image space,
 * confidence score, and handedness.
 */
public final class HandLandmarks {

    public static final int LANDMARK_COUNT = 21;
    public static final int WRIST = 0;
    public static final int THUMB_TIP = 4;
    public static final int INDEX_MCP = 5;
    public static final int INDEX_TIP = 8;
    public static final int MIDDLE_MCP = 9;
    public static final int PINKY_MCP = 17;

    /**
     * Standard 21-keypoint MediaPipe hand skeleton bone connections.
     */
    public static final int[][] CONNECTIONS = {
        {0, 1}, {1, 2}, {2, 3}, {3, 4},       // Thumb
        {0, 5}, {5, 6}, {6, 7}, {7, 8},       // Index
        {5, 9}, {9, 10}, {10, 11}, {11, 12},  // Middle
        {9, 13}, {13, 14}, {14, 15}, {15, 16},// Ring
        {13, 17}, {0, 17}, {17, 18}, {18, 19}, {19, 20} // Pinky & palm base
    };

    private final float[] xs;
    private final float[] ys;
    private final float[] zs;
    private final float confidence;
    private final boolean rightHand;

    public HandLandmarks(float[] xs, float[] ys, float[] zs, float confidence, boolean rightHand) {
        if (xs.length != LANDMARK_COUNT || ys.length != LANDMARK_COUNT || zs.length != LANDMARK_COUNT) {
            throw new IllegalArgumentException("Expected 21 landmarks.");
        }
        this.xs = xs.clone();
        this.ys = ys.clone();
        this.zs = zs.clone();
        this.confidence = confidence;
        this.rightHand = rightHand;
    }

    public float getX(int index) {
        return xs[index];
    }

    public float getY(int index) {
        return ys[index];
    }

    public float getZ(int index) {
        return zs[index];
    }

    public float getThumbTipX() {
        return xs[THUMB_TIP];
    }

    public float getThumbTipY() {
        return ys[THUMB_TIP];
    }

    public float getIndexTipX() {
        return xs[INDEX_TIP];
    }

    public float getIndexTipY() {
        return ys[INDEX_TIP];
    }

    public float getConfidence() {
        return confidence;
    }

    public boolean isRightHand() {
        return rightHand;
    }

    /**
     * Computes scale-invariant palm reference size in normalized coordinates.
     */
    public float getPalmSize() {
        float wristToMiddle = distance2D(WRIST, MIDDLE_MCP);
        float palmWidth = distance2D(INDEX_MCP, PINKY_MCP);
        return Math.max(0.02f, Math.max(wristToMiddle, palmWidth));
    }

    public float distance2D(int idxA, int idxB) {
        float dx = xs[idxA] - xs[idxB];
        float dy = ys[idxA] - ys[idxB];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
