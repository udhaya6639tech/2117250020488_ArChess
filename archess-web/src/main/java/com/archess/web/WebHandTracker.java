package com.archess.web;

import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.PinchDetector;
import org.teavm.jso.canvas.CanvasRenderingContext2D;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.typedarrays.Float32Array;

/**
 * Real-time Java 21 browser hand tracker powered by MediaPipe 21-landmark detection
 * and reusing the desktop {@link HandLandmarks} and {@link PinchDetector} classes.
 */
public class WebHandTracker {

    private static final int PREVIEW_W = 192;
    private static final int PREVIEW_H = 144;
    private static final int MAX_LOST_GRACE_FRAMES = 8;
    private static final float CURSOR_DEADZONE = 0.008f;

    private final String videoId;
    private final CanvasRenderingContext2D previewCtx;
    private final PinchDetector pinchDetector = new PinchDetector();

    private final float[] lmX = new float[HandLandmarks.LANDMARK_COUNT];
    private final float[] lmY = new float[HandLandmarks.LANDMARK_COUNT];
    private final float[] lmZ = new float[HandLandmarks.LANDMARK_COUNT];

    private boolean detectorInitialized = false;
    private boolean trackingEnabled = false;
    private boolean frameInFlight = false;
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

    private int lostFrames = 0;
    private GestureState currentGesture = GestureState.NO_PINCH;
    private HandLandmarks latestLandmarks = null;
    private BrowserInterop.CameraErrorCallback errorCallback;

    public WebHandTracker(String videoId, HTMLCanvasElement previewCanvas) {
        this.videoId = videoId;
        if (previewCanvas != null) {
            previewCanvas.setWidth(PREVIEW_W);
            previewCanvas.setHeight(PREVIEW_H);
            this.previewCtx = BrowserInterop.getContext2D(previewCanvas);
        } else {
            this.previewCtx = null;
        }
    }

    public boolean ensureInitialized(BrowserInterop.CameraErrorCallback onError) {
        this.errorCallback = onError;
        if (detectorInitialized) {
            return true;
        }
        detectorInitialized = BrowserInterop.initMediaPipeHands(this::onMediaPipeResults, msg -> {
            if (errorCallback != null) {
                errorCallback.onError(msg);
            }
        });
        return detectorInitialized;
    }

    public void setTrackingEnabled(boolean enabled) {
        this.trackingEnabled = enabled;
        if (!enabled) {
            reset();
        }
    }

    public boolean isTrackingEnabled() {
        return trackingEnabled;
    }

    public void reset() {
        frameInFlight = false;
        handDetected = false;
        openPalm = false;
        hasSmooth = false;
        hasPrevPalm = false;
        velX = 0.0f;
        velY = 0.0f;
        palmDeltaX = 0.0f;
        palmDeltaY = 0.0f;
        lostFrames = 0;
        latestLandmarks = null;
        currentGesture = GestureState.NO_PINCH;
        pinchDetector.reset();
    }

    public void adjustSensitivity(float delta) {
        pinchDetector.adjustSensitivity(delta);
    }

    public boolean calibrateFromCurrentHand() {
        return pinchDetector.calibrateFromCurrentHand();
    }

    public float getPinchStartThreshold() {
        return pinchDetector.getPinchStartThreshold();
    }

    public float getPinchReleaseThreshold() {
        return pinchDetector.getPinchReleaseThreshold();
    }

    public boolean isHandDetected() {
        return handDetected;
    }

    public boolean isOpenPalm() {
        return handDetected && openPalm && !pinchDetector.isPinchActive();
    }

    public float getCursorX() {
        return clamp(smoothX + velX * 0.25f, 0.0f, 1.0f);
    }

    public float getCursorY() {
        return clamp(smoothY + velY * 0.25f, 0.0f, 1.0f);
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
     * Submits a video frame to MediaPipe Hands if the video is ready and no frame is in flight.
     * Also updates the live preview canvas with the mirrored webcam + 21-landmark skeleton.
     */
    public void tick(boolean drawPreview) {
        if (!trackingEnabled || !detectorInitialized || !BrowserInterop.isVideoReady(videoId)) {
            return;
        }

        if (drawPreview && previewCtx != null) {
            BrowserInterop.drawMirroredVideo(previewCtx, videoId, PREVIEW_W, PREVIEW_H);
            if (handDetected && latestLandmarks != null) {
                drawSkeletonOverlay(latestLandmarks);
            }
        }

        if (!frameInFlight) {
            frameInFlight = true;
            BrowserInterop.sendVideoToMediaPipe(
                    videoId,
                    () -> frameInFlight = false,
                    msg -> {
                        frameInFlight = false;
                        if (errorCallback != null) {
                            errorCallback.onError(msg);
                        }
                    }
            );
        }
    }

    private void onMediaPipeResults(boolean detected, Float32Array coords63) {
        palmDeltaX = 0.0f;
        palmDeltaY = 0.0f;

        if (!trackingEnabled) {
            return;
        }

        if (!detected) {
            lostFrames++;
            hasPrevPalm = false;
            openPalm = false;
            if (lostFrames > MAX_LOST_GRACE_FRAMES) {
                handDetected = false;
                latestLandmarks = null;
                currentGesture = pinchDetector.update(null, 0.0f);
            }
            return;
        }

        lostFrames = 0;
        for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
            int base = i * 3;
            lmX[i] = coords63.get(base);
            lmY[i] = coords63.get(base + 1);
            lmZ[i] = coords63.get(base + 2);
        }

        HandLandmarks hand = new HandLandmarks(lmX, lmY, lmZ, 0.95f, true);
        this.latestLandmarks = hand;

        // Map slightly inset camera region [0.08..0.92] -> [0..1] for comfortable edge reach
        float mappedX = clamp((hand.getIndexTipX() - 0.08f) / 0.84f, 0.0f, 1.0f);
        float mappedY = clamp((hand.getIndexTipY() - 0.08f) / 0.84f, 0.0f, 1.0f);

        float cursorSpeed = 0.0f;
        if (!hasSmooth) {
            smoothX = mappedX;
            smoothY = mappedY;
            velX = 0.0f;
            velY = 0.0f;
            hasSmooth = true;
        } else {
            float dx = mappedX - smoothX;
            float dy = mappedY - smoothY;
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            cursorSpeed = dist;
            if (dist < CURSOR_DEADZONE) {
                velX = 0.0f;
                velY = 0.0f;
            } else {
                float alpha = clamp(0.28f + dist * 2.2f, 0.28f, 0.65f);
                float nextX = smoothX + alpha * dx;
                float nextY = smoothY + alpha * dy;
                velX = nextX - smoothX;
                velY = nextY - smoothY;
                smoothX = nextX;
                smoothY = nextY;
            }
        }
        handDetected = true;

        // Reuse the exact desktop PinchDetector (thumb tip 4 vs index tip 8 normalized by palm size)
        currentGesture = pinchDetector.update(hand, cursorSpeed);

        // Open-palm detection: all 4 fingers extended (tip Y < PIP Y) & not pinching
        boolean fourFingersOpen = (lmY[8] < lmY[6])
                && (lmY[12] < lmY[10])
                && (lmY[16] < lmY[14])
                && (lmY[20] < lmY[18]);
        openPalm = fourFingersOpen && !pinchDetector.isPinchActive();

        float palmX = hand.getX(HandLandmarks.MIDDLE_MCP);
        float palmY = hand.getY(HandLandmarks.MIDDLE_MCP);
        if (openPalm && hasPrevPalm) {
            float pdx = palmX - prevPalmX;
            float pdy = palmY - prevPalmY;
            if (Math.abs(pdx) > 0.006f) palmDeltaX = pdx;
            if (Math.abs(pdy) > 0.006f) palmDeltaY = pdy;
        }
        prevPalmX = palmX;
        prevPalmY = palmY;
        hasPrevPalm = true;
    }

    private void drawSkeletonOverlay(HandLandmarks hand) {
        boolean pinching = pinchDetector.isPinchActive();
        previewCtx.setStrokeStyle(pinching ? "#38bdf8" : (openPalm ? "#fbbf24" : "#34d399"));
        previewCtx.setLineWidth(1.5);
        for (int[] bone : HandLandmarks.CONNECTIONS) {
            previewCtx.beginPath();
            previewCtx.moveTo(hand.getX(bone[0]) * PREVIEW_W, hand.getY(bone[0]) * PREVIEW_H);
            previewCtx.lineTo(hand.getX(bone[1]) * PREVIEW_W, hand.getY(bone[1]) * PREVIEW_H);
            previewCtx.stroke();
        }
        // Highlight index fingertip (8) and thumb tip (4)
        previewCtx.setFillStyle(pinching ? "#38bdf8" : "#34d399");
        previewCtx.beginPath();
        previewCtx.arc(hand.getIndexTipX() * PREVIEW_W, hand.getIndexTipY() * PREVIEW_H, 4.0, 0, Math.PI * 2);
        previewCtx.fill();

        previewCtx.setFillStyle("#fbbf24");
        previewCtx.beginPath();
        previewCtx.arc(hand.getThumbTipX() * PREVIEW_W, hand.getThumbTipY() * PREVIEW_H, 3.5, 0, Math.PI * 2);
        previewCtx.fill();
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
