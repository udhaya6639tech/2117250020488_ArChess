package com.archess.web;

import com.archess.handtracking.GestureState;
import org.teavm.jso.canvas.CanvasRenderingContext2D;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.typedarrays.Uint8ClampedArray;

/**
 * Pure Java 21 browser webcam hand &amp; pinch tracker.
 * Reads mirrored frames from an HTML5 &lt;video&gt; element via an offscreen &lt;canvas&gt;
 * (continuing seamlessly even when the camera preview is hidden), segments skin-tone
 * hand regions in YCbCr color space, tracks the smoothed fingertip cursor, and runs
 * a hysteresis-stabilized pinch state machine.
 */
public class WebHandTracker {

    private static final int SAMPLE_W = 128;
    private static final int SAMPLE_H = 96;
    private static final int MIN_SKIN_PIXELS = 90;
    private static final int CONFIRM_FRAMES = 3;

    private final String videoId;
    private final CanvasRenderingContext2D offscreenCtx;
    private final boolean[] skinMask = new boolean[SAMPLE_W * SAMPLE_H];

    private boolean cameraActive = false;
    private boolean handDetected = false;
    private float smoothX = 0.5f;
    private float smoothY = 0.5f;
    private boolean hasSmooth = false;

    private float pinchStartThreshold = 0.42f;
    private float pinchReleaseThreshold = 0.58f;
    private float lastPinchMetric = 1.0f;
    private boolean pinchActive = false;
    private int consecutivePinch = 0;
    private int consecutiveRelease = 0;
    private int lostFrames = 0;

    private GestureState currentGesture = GestureState.NO_PINCH;

    public WebHandTracker(String videoId, HTMLCanvasElement offscreenCanvas) {
        this.videoId = videoId;
        offscreenCanvas.setWidth(SAMPLE_W);
        offscreenCanvas.setHeight(SAMPLE_H);
        this.offscreenCtx = BrowserInterop.getContext2D(offscreenCanvas);
    }

    public void setCameraActive(boolean active) {
        this.cameraActive = active;
        if (!active) {
            reset();
        }
    }

    public boolean isCameraActive() {
        return cameraActive;
    }

    public void reset() {
        handDetected = false;
        hasSmooth = false;
        pinchActive = false;
        consecutivePinch = 0;
        consecutiveRelease = 0;
        lostFrames = 0;
        currentGesture = GestureState.NO_PINCH;
    }

    public void adjustSensitivity(float delta) {
        pinchStartThreshold = clamp(pinchStartThreshold + delta, 0.24f, 0.62f);
        pinchReleaseThreshold = Math.min(0.82f, pinchStartThreshold + 0.16f);
    }

    public boolean calibrateFromCurrentHand() {
        if (!handDetected) {
            return false;
        }
        pinchStartThreshold = clamp(lastPinchMetric * 0.82f, 0.24f, 0.62f);
        pinchReleaseThreshold = Math.min(0.82f, pinchStartThreshold + 0.16f);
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

    public float getCursorX() {
        return smoothX;
    }

    public float getCursorY() {
        return smoothY;
    }

    public GestureState getGestureState() {
        return currentGesture;
    }

    /**
     * Captures and processes one frame from the webcam in pure Java.
     * Returns true if a valid frame was processed.
     */
    public boolean processFrame() {
        if (!cameraActive || !BrowserInterop.isVideoReady(videoId)) {
            return false;
        }

        Uint8ClampedArray rgba = BrowserInterop.captureMirroredFrame(offscreenCtx, videoId, SAMPLE_W, SAMPLE_H);
        if (rgba == null) {
            return false;
        }

        int skinCount = 0;
        int sumX = 0;
        int sumY = 0;
        for (int y = 0; y < SAMPLE_H; y++) {
            int rowOffset = y * SAMPLE_W;
            for (int x = 0; x < SAMPLE_W; x++) {
                int idx = (rowOffset + x) * 4;
                int r = rgba.get(idx);
                int g = rgba.get(idx + 1);
                int b = rgba.get(idx + 2);

                boolean isSkin = isSkinYCbCr(r, g, b);
                skinMask[rowOffset + x] = isSkin;
                if (isSkin) {
                    skinCount++;
                    sumX += x;
                    sumY += y;
                }
            }
        }

        if (skinCount < MIN_SKIN_PIXELS) {
            lostFrames++;
            if (lostFrames > 5) {
                handDetected = false;
                if (pinchActive) {
                    pinchActive = false;
                    currentGesture = GestureState.PINCH_RELEASED;
                } else {
                    currentGesture = GestureState.NO_PINCH;
                }
                consecutivePinch = 0;
                consecutiveRelease = 0;
            }
            return true;
        }

        lostFrames = 0;
        float cx = (float) sumX / skinCount;
        float cy = (float) sumY / skinCount;

        // Compute bounding box around pixels within reasonable distance of centroid to reject background outliers
        int minX = SAMPLE_W, maxX = -1, minY = SAMPLE_H, maxY = -1;
        int filteredCount = 0;
        for (int y = 0; y < SAMPLE_H; y++) {
            int rowOffset = y * SAMPLE_W;
            for (int x = 0; x < SAMPLE_W; x++) {
                if (!skinMask[rowOffset + x]) {
                    continue;
                }
                if (Math.abs(x - cx) <= 44 && Math.abs(y - cy) <= 44) {
                    filteredCount++;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }

        if (filteredCount < MIN_SKIN_PIXELS || maxY <= minY + 8 || maxX <= minX + 6) {
            handDetected = false;
            currentGesture = GestureState.NO_PINCH;
            return true;
        }

        int handH = maxY - minY;
        int handW = maxX - minX;

        // Locate index fingertip in the top 22% of the hand region
        int topBandMaxY = minY + Math.max(4, (int) (handH * 0.22f));
        int tipSumX = 0;
        int tipSumY = 0;
        int tipCount = 0;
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

        float rawTipX = (tipCount > 0) ? ((float) tipSumX / tipCount) / SAMPLE_W : (cx / SAMPLE_W);
        float rawTipY = (tipCount > 0) ? ((float) tipSumY / tipCount) / SAMPLE_H : ((float) minY / SAMPLE_H);

        // Map slightly inset active region [0.12..0.88] -> [0..1] for comfortable edge reach
        float mappedX = clamp((rawTipX - 0.10f) / 0.80f, 0.0f, 1.0f);
        float mappedY = clamp((rawTipY - 0.10f) / 0.80f, 0.0f, 1.0f);

        if (!hasSmooth) {
            smoothX = mappedX;
            smoothY = mappedY;
            hasSmooth = true;
        } else {
            float alpha = 0.34f;
            smoothX = smoothX + alpha * (mappedX - smoothX);
            smoothY = smoothY + alpha * (mappedY - smoothY);
        }
        handDetected = true;

        // Pinch metric: upper fingertip spread width normalized by hand bounding width
        float topSpan = (topMaxX >= topMinX) ? (float) (topMaxX - topMinX + 1) : handW;
        lastPinchMetric = topSpan / Math.max(8.0f, (float) handW);

        updatePinchState(lastPinchMetric);
        return true;
    }

    private void updatePinchState(float metric) {
        if (!pinchActive) {
            consecutiveRelease = 0;
            if (metric <= pinchStartThreshold) {
                consecutivePinch++;
                if (consecutivePinch >= CONFIRM_FRAMES) {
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
                if (consecutiveRelease >= CONFIRM_FRAMES) {
                    pinchActive = false;
                    consecutivePinch = 0;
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

    private static boolean isSkinYCbCr(int r, int g, int b) {
        if (r < 55 || r <= g || r <= b || Math.abs(r - g) < 12) {
            return false;
        }
        float y = 0.299f * r + 0.587f * g + 0.114f * b;
        float cb = 128.0f - 0.168736f * r - 0.331264f * g + 0.5f * b;
        float cr = 128.0f + 0.5f * r - 0.418688f * g - 0.081312f * b;
        return y > 55.0f && cb >= 77.0f && cb <= 129.0f && cr >= 133.0f && cr <= 176.0f;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
