package com.archess.web;

import com.archess.handtracking.GestureState;
import org.teavm.jso.canvas.CanvasRenderingContext2D;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.typedarrays.Uint8ClampedArray;

/**
 * Real-time pure Java 21 browser webcam hand, fingertip, pinch, and open-palm tracker.
 * Reads mirrored frames via an offscreen canvas (continuing even when preview is hidden),
 * adapts to lighting and skin-tone variations, isolates the dominant hand cluster,
 * predicts fingertip velocity to reduce lag, and detects both thumb-index pinch and
 * open-palm rotation gestures.
 */
public class WebHandTracker {

    private static final int SAMPLE_W = 128;
    private static final int SAMPLE_H = 96;
    private static final int GRID_CELL = 4;
    private static final int GRID_W = SAMPLE_W / GRID_CELL;
    private static final int GRID_H = SAMPLE_H / GRID_CELL;
    private static final int MIN_SKIN_PIXELS = 85;
    private static final int CONFIRM_PINCH_FRAMES = 2;
    private static final int CONFIRM_RELEASE_FRAMES = 2;
    private static final int COOLDOWN_FRAMES = 3;
    private static final int MAX_LOST_GRACE_FRAMES = 8;

    private final String videoId;
    private final CanvasRenderingContext2D offscreenCtx;
    private final boolean[] skinMask = new boolean[SAMPLE_W * SAMPLE_H];
    private final int[] gridCounts = new int[GRID_W * GRID_H];

    private boolean trackingEnabled = false;
    private boolean handDetected = false;
    private boolean openPalm = false;

    private float smoothX = 0.5f;
    private float smoothY = 0.5f;
    private float velX = 0.0f;
    private float velY = 0.0f;
    private boolean hasSmooth = false;

    private float prevPalmX = 0.5f;
    private float prevPalmY = 0.5f;
    private float palmDeltaX = 0.0f;
    private float palmDeltaY = 0.0f;
    private boolean hasPrevPalm = false;

    private float pinchStartThreshold = 0.36f;
    private float pinchReleaseThreshold = 0.52f;
    private float lastPinchMetric = 1.0f;
    private boolean pinchActive = false;
    private int consecutivePinch = 0;
    private int consecutiveRelease = 0;
    private int cooldownRemaining = 0;
    private int lostFrames = 0;

    private GestureState currentGesture = GestureState.NO_PINCH;

    public WebHandTracker(String videoId, HTMLCanvasElement offscreenCanvas) {
        this.videoId = videoId;
        offscreenCanvas.setWidth(SAMPLE_W);
        offscreenCanvas.setHeight(SAMPLE_H);
        this.offscreenCtx = BrowserInterop.getContext2D(offscreenCanvas);
    }

    public void setCameraActive(boolean active) {
        this.trackingEnabled = active;
        if (!active) {
            reset();
        }
    }

    public boolean isCameraActive() {
        return trackingEnabled;
    }

    public void reset() {
        handDetected = false;
        openPalm = false;
        hasSmooth = false;
        hasPrevPalm = false;
        velX = 0.0f;
        velY = 0.0f;
        palmDeltaX = 0.0f;
        palmDeltaY = 0.0f;
        pinchActive = false;
        consecutivePinch = 0;
        consecutiveRelease = 0;
        cooldownRemaining = 0;
        lostFrames = 0;
        currentGesture = GestureState.NO_PINCH;
    }

    public void adjustSensitivity(float delta) {
        pinchStartThreshold = clamp(pinchStartThreshold + delta, 0.20f, 0.58f);
        pinchReleaseThreshold = Math.min(0.78f, pinchStartThreshold + 0.16f);
    }

    public boolean calibrateFromCurrentHand() {
        if (!handDetected) {
            return false;
        }
        pinchStartThreshold = clamp(lastPinchMetric * 0.80f, 0.20f, 0.58f);
        pinchReleaseThreshold = Math.min(0.78f, pinchStartThreshold + 0.16f);
        return true;
    }

    public float getPinchStartThreshold() {
        return pinchStartThreshold;
    }

    public float getPinchReleaseThreshold() {
        return pinchReleaseThreshold;
    }

    public boolean isHandDetected() {
        return handDetected;
    }

    public boolean isOpenPalm() {
        return handDetected && openPalm && !pinchActive;
    }

    public float getCursorX() {
        return clamp(smoothX + velX * 0.30f, 0.0f, 1.0f);
    }

    public float getCursorY() {
        return clamp(smoothY + velY * 0.30f, 0.0f, 1.0f);
    }

    public float getPalmDeltaX() {
        return palmDeltaX;
    }

    public float getPalmDeltaY() {
        return palmDeltaY;
    }

    public GestureState getGestureState() {
        return currentGesture;
    }

    /**
     * Captures and processes one mirrored webcam frame with zero per-frame allocations.
     */
    public boolean processFrame() {
        palmDeltaX = 0.0f;
        palmDeltaY = 0.0f;

        if (!trackingEnabled || !BrowserInterop.isVideoReady(videoId)) {
            return false;
        }

        Uint8ClampedArray rgba = BrowserInterop.captureMirroredFrame(offscreenCtx, videoId, SAMPLE_W, SAMPLE_H);
        if (rgba == null) {
            return false;
        }

        // Clear coarse grid counts
        for (int i = 0; i < gridCounts.length; i++) {
            gridCounts[i] = 0;
        }

        // Compute adaptive frame brightness
        long lumaSum = 0;
        int totalPixels = SAMPLE_W * SAMPLE_H;
        for (int i = 0, p = 0; p < totalPixels; p++, i += 4) {
            int r = rgba.get(i);
            int g = rgba.get(i + 1);
            int b = rgba.get(i + 2);
            lumaSum += (77 * r + 150 * g + 29 * b) >> 8;
        }
        float avgLuma = (float) lumaSum / totalPixels;
        float minSkinY = clamp(avgLuma * 0.38f, 28.0f, 68.0f);

        int skinCount = 0;
        for (int y = 0; y < SAMPLE_H; y++) {
            int rowOffset = y * SAMPLE_W;
            int gy = y / GRID_CELL;
            for (int x = 0; x < SAMPLE_W; x++) {
                int idx = (rowOffset + x) * 4;
                int r = rgba.get(idx);
                int g = rgba.get(idx + 1);
                int b = rgba.get(idx + 2);

                boolean isSkin = isAdaptiveSkin(r, g, b, minSkinY);
                skinMask[rowOffset + x] = isSkin;
                if (isSkin) {
                    skinCount++;
                    gridCounts[gy * GRID_W + (x / GRID_CELL)]++;
                }
            }
        }

        if (skinCount < MIN_SKIN_PIXELS) {
            handleLostFrame();
            return true;
        }

        // Find peak density cell in coarse grid to anchor on the primary hand
        int bestGx = -1, bestGy = -1, bestCellCount = 0;
        for (int gy = 0; gy < GRID_H; gy++) {
            for (int gx = 0; gx < GRID_W; gx++) {
                int c = gridCounts[gy * GRID_W + gx];
                if (c > bestCellCount) {
                    bestCellCount = c;
                    bestGx = gx;
                    bestGy = gy;
                }
            }
        }
        if (bestCellCount < 4) {
            handleLostFrame();
            return true;
        }

        float anchorX = (bestGx + 0.5f) * GRID_CELL;
        float anchorY = (bestGy + 0.5f) * GRID_CELL;

        // Gather bounding box around the dominant cluster
        int minX = SAMPLE_W, maxX = -1, minY = SAMPLE_H, maxY = -1;
        int clusterCount = 0;
        int sumX = 0, sumY = 0;
        for (int y = 0; y < SAMPLE_H; y++) {
            int rowOffset = y * SAMPLE_W;
            for (int x = 0; x < SAMPLE_W; x++) {
                if (!skinMask[rowOffset + x]) continue;
                if (Math.abs(x - anchorX) <= 38 && Math.abs(y - anchorY) <= 40) {
                    clusterCount++;
                    sumX += x;
                    sumY += y;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }

        if (clusterCount < MIN_SKIN_PIXELS || maxY <= minY + 10 || maxX <= minX + 6) {
            handleLostFrame();
            return true;
        }

        lostFrames = 0;
        int handW = maxX - minX;
        int handH = maxY - minY;
        float palmCenterX = ((float) sumX / clusterCount) / SAMPLE_W;
        float palmCenterY = ((float) sumY / clusterCount) / SAMPLE_H;

        // Track index fingertip (top 18% of hand region)
        int topBandMaxY = minY + Math.max(3, (int) (handH * 0.18f));
        int tipSumX = 0, tipSumY = 0, tipCount = 0;
        int topMinX = SAMPLE_W, topMaxX = -1;
        for (int y = minY; y <= topBandMaxY; y++) {
            int rowOffset = y * SAMPLE_W;
            for (int x = minX; x <= maxX; x++) {
                if (skinMask[rowOffset + x]) {
                    tipSumX += x;
                    tipSumY += y;
                    tipCount++;
                    if (x < topMinX) topMinX = x;
                    if (x > topMaxX) topMaxX = x;
                }
            }
        }

        // Track thumb-side lateral extremity (25%-65% height band)
        int thumbBandMinY = minY + (int) (handH * 0.25f);
        int thumbBandMaxY = minY + (int) (handH * 0.65f);
        int thumbEdgeX = (tipCount > 0) ? (tipSumX / tipCount) : (sumX / clusterCount);
        int thumbEdgeY = thumbBandMinY;
        int maxLateralDist = -1;
        for (int y = thumbBandMinY; y <= thumbBandMaxY; y++) {
            int rowOffset = y * SAMPLE_W;
            for (int x = minX; x <= maxX; x++) {
                if (skinMask[rowOffset + x]) {
                    int dist = Math.abs(x - ((tipCount > 0) ? (tipSumX / tipCount) : (sumX / clusterCount)));
                    if (dist > maxLateralDist) {
                        maxLateralDist = dist;
                        thumbEdgeX = x;
                        thumbEdgeY = y;
                    }
                }
            }
        }

        float rawTipX = (tipCount > 0) ? ((float) tipSumX / tipCount) / SAMPLE_W : palmCenterX;
        float rawTipY = (tipCount > 0) ? ((float) tipSumY / tipCount) / SAMPLE_H : ((float) minY / SAMPLE_H);

        float mappedX = clamp((rawTipX - 0.10f) / 0.80f, 0.0f, 1.0f);
        float mappedY = clamp((rawTipY - 0.10f) / 0.80f, 0.0f, 1.0f);

        if (!hasSmooth) {
            smoothX = mappedX;
            smoothY = mappedY;
            velX = 0.0f;
            velY = 0.0f;
            hasSmooth = true;
        } else {
            float dx = mappedX - smoothX;
            float dy = mappedY - smoothY;
            float speed = (float) Math.sqrt(dx * dx + dy * dy);
            // Adaptive smoothing: steady when aiming, responsive when moving fast
            float alpha = clamp(0.22f + speed * 2.4f, 0.22f, 0.60f);
            float nextX = smoothX + alpha * dx;
            float nextY = smoothY + alpha * dy;
            velX = nextX - smoothX;
            velY = nextY - smoothY;
            smoothX = nextX;
            smoothY = nextY;
        }
        handDetected = true;

        // Combined pinch metric: upper spread ratio + normalized thumb-index separation
        float topSpan = (topMaxX >= topMinX) ? (float) (topMaxX - topMinX + 1) : handW;
        float spreadRatio = topSpan / Math.max(8.0f, (float) handW);

        float idxPx = (tipCount > 0) ? ((float) tipSumX / tipCount) : (sumX / (float) clusterCount);
        float idxPy = (tipCount > 0) ? ((float) tipSumY / tipCount) : minY;
        float thumbIdxDist = (float) Math.hypot(idxPx - thumbEdgeX, idxPy - thumbEdgeY);
        float normThumbDist = thumbIdxDist / Math.max(10.0f, (float) Math.max(handW, handH));

        lastPinchMetric = 0.60f * spreadRatio + 0.40f * normThumbDist;

        // Open-palm check: wide spread & solid fill when not pinching
        float fillRatio = (float) clusterCount / Math.max(1.0f, (float) (handW * handH));
        openPalm = !pinchActive && (spreadRatio >= 0.56f || (fillRatio >= 0.44f && lastPinchMetric > pinchReleaseThreshold));

        if (openPalm && hasPrevPalm) {
            float pdx = palmCenterX - prevPalmX;
            float pdy = palmCenterY - prevPalmY;
            // Deadzone against micro-jitter
            if (Math.abs(pdx) > 0.004f) palmDeltaX = pdx;
            if (Math.abs(pdy) > 0.004f) palmDeltaY = pdy;
        }
        prevPalmX = palmCenterX;
        prevPalmY = palmCenterY;
        hasPrevPalm = true;

        updatePinchState(lastPinchMetric);
        return true;
    }

    private void handleLostFrame() {
        lostFrames++;
        hasPrevPalm = false;
        openPalm = false;
        // Keep hand/pinch state alive during brief occlusion (up to MAX_LOST_GRACE_FRAMES)
        if (lostFrames > MAX_LOST_GRACE_FRAMES) {
            handDetected = false;
            if (pinchActive) {
                pinchActive = false;
                cooldownRemaining = COOLDOWN_FRAMES;
                currentGesture = GestureState.PINCH_RELEASED;
            } else {
                currentGesture = GestureState.NO_PINCH;
            }
            consecutivePinch = 0;
            consecutiveRelease = 0;
        }
    }

    private void updatePinchState(float metric) {
        if (!pinchActive) {
            consecutiveRelease = 0;
            if (cooldownRemaining > 0) {
                cooldownRemaining--;
                consecutivePinch = 0;
                currentGesture = GestureState.NO_PINCH;
                return;
            }
            if (metric <= pinchStartThreshold) {
                consecutivePinch++;
                if (consecutivePinch >= CONFIRM_PINCH_FRAMES) {
                    pinchActive = true;
                    currentGesture = GestureState.PINCH_DETECTED;
                } else {
                    currentGesture = GestureState.PINCH_CONFIRMING;
                }
            } else {
                consecutivePinch = 0;
                currentGesture = GestureState.NO_PINCH;
            }
        } else {
            if (metric >= pinchReleaseThreshold) {
                consecutiveRelease++;
                if (consecutiveRelease >= CONFIRM_RELEASE_FRAMES) {
                    pinchActive = false;
                    consecutivePinch = 0;
                    cooldownRemaining = COOLDOWN_FRAMES;
                    currentGesture = GestureState.PINCH_RELEASED;
                } else {
                    currentGesture = GestureState.RELEASE_CONFIRMING;
                }
            } else {
                consecutiveRelease = 0;
                currentGesture = GestureState.PINCH_HOLDING;
            }
        }
    }

    private static boolean isAdaptiveSkin(int r, int g, int b, float minY) {
        if (r < 42 || r < g || r < b) {
            return false;
        }
        float y = 0.299f * r + 0.587f * g + 0.114f * b;
        float cb = 128.0f - 0.168736f * r - 0.331264f * g + 0.5f * b;
        float cr = 128.0f + 0.5f * r - 0.418688f * g - 0.081312f * b;
        if (y < minY) {
            return false;
        }
        // Standard + warm/darker skin-tone YCbCr envelope
        return cb >= 72.0f && cb <= 135.0f && cr >= 130.0f && cr <= 182.0f && (cr - cb) >= 8.0f;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
