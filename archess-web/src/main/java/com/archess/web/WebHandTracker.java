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
    private static final int MAX_LOST_GRACE_FRAMES = 6;
    private static final float EDGE_MARGIN = 0.05f;
    private static final float CURSOR_DEADZONE = 0.0045f;
    private static final float OUTLIER_JUMP_THRESHOLD = 0.24f;
    private static final float OUTLIER_CONFIRM_RADIUS = 0.14f;
    private static final float MAX_SINGLE_STEP = 0.42f;
    private static final float ONE_EURO_MIN_CUTOFF = 0.65f;
    private static final float ONE_EURO_BETA = 7.5f;
    private static final float ONE_EURO_D_CUTOFF = 3.5f;
    private static final float DEFAULT_DT_SEC = 1.0f / 30.0f;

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
    private float filteredVelX = 0.0f;
    private float filteredVelY = 0.0f;
    private long lastFilterTimeMs = 0L;
    private boolean hasSmooth = false;
    private boolean hasPrevRaw = false;
    private float prevRawX = 0.5f;
    private float prevRawY = 0.5f;
    private boolean hasPendingOutlier = false;
    private float pendingOutlierX = 0.5f;
    private float pendingOutlierY = 0.5f;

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
        hasPrevRaw = false;
        hasPendingOutlier = false;
        hasPrevPalm = false;
        filteredVelX = 0.0f;
        filteredVelY = 0.0f;
        lastFilterTimeMs = 0L;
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
        return clamp(smoothX, 0.0f, 1.0f);
    }

    public float getCursorY() {
        return clamp(smoothY, 0.0f, 1.0f);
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
            hasPrevRaw = false;
            hasPendingOutlier = false;
            openPalm = false;
            if (lostFrames > MAX_LOST_GRACE_FRAMES) {
                handDetected = false;
                hasSmooth = false;
                filteredVelX = 0.0f;
                filteredVelY = 0.0f;
                lastFilterTimeMs = 0L;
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

        // Map slightly inset camera region [0.05..0.95] -> [0..1] for comfortable full-board reach
        float mappedX = clamp((hand.getIndexTipX() - EDGE_MARGIN) / (1.0f - 2.0f * EDGE_MARGIN), 0.0f, 1.0f);
        float mappedY = clamp((hand.getIndexTipY() - EDGE_MARGIN) / (1.0f - 2.0f * EDGE_MARGIN), 0.0f, 1.0f);

        float rawSpeed = hasPrevRaw
                ? (float) Math.hypot(mappedX - prevRawX, mappedY - prevRawY)
                : 0.0f;
        prevRawX = mappedX;
        prevRawY = mappedY;
        hasPrevRaw = true;

        // Evaluate pinch state first so confirming/releasing frames anchor the cursor cleanly
        currentGesture = pinchDetector.update(hand, rawSpeed);

        long nowMs = System.currentTimeMillis();
        if (!hasSmooth) {
            smoothX = mappedX;
            smoothY = mappedY;
            filteredVelX = 0.0f;
            filteredVelY = 0.0f;
            lastFilterTimeMs = nowMs;
            hasSmooth = true;
            hasPendingOutlier = false;
        } else if (currentGesture == GestureState.PINCH_CONFIRMING
                || currentGesture == GestureState.PINCH_DETECTED
                || currentGesture == GestureState.RELEASE_CONFIRMING
                || currentGesture == GestureState.PINCH_RELEASED) {
            // Keep cursor anchored at pre-pinch aim or drop point while fingers curl/open
            hasPendingOutlier = false;
            filteredVelX = 0.0f;
            filteredVelY = 0.0f;
            lastFilterTimeMs = nowMs;
        } else {
            float dtSec = resolveFilterDtSeconds(nowMs);
            float dx = mappedX - smoothX;
            float dy = mappedY - smoothY;
            float dist = (float) Math.hypot(dx, dy);

            if (dist > OUTLIER_JUMP_THRESHOLD) {
                if (hasPendingOutlier
                        && Math.hypot(mappedX - pendingOutlierX, mappedY - pendingOutlierY) <= OUTLIER_CONFIRM_RADIUS) {
                    hasPendingOutlier = false;
                    if (dist > MAX_SINGLE_STEP) {
                        float stepScale = MAX_SINGLE_STEP / dist;
                        dx *= stepScale;
                        dy *= stepScale;
                        dist = MAX_SINGLE_STEP;
                    }
                    applyOneEuroMovement(dx, dy, dist, dtSec);
                } else {
                    pendingOutlierX = mappedX;
                    pendingOutlierY = mappedY;
                    hasPendingOutlier = true;
                    filteredVelX *= 0.5f;
                    filteredVelY *= 0.5f;
                }
            } else {
                hasPendingOutlier = false;
                applyOneEuroMovement(dx, dy, dist, dtSec);
            }
        }
        handDetected = true;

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

    private float resolveFilterDtSeconds(long nowMs) {
        float dt = (lastFilterTimeMs > 0L && nowMs > lastFilterTimeMs)
                ? (nowMs - lastFilterTimeMs) / 1000.0f
                : DEFAULT_DT_SEC;
        lastFilterTimeMs = nowMs;
        if (dt < 0.005f) {
            return DEFAULT_DT_SEC;
        }
        return clamp(dt, 0.012f, 0.100f);
    }

    private void applyOneEuroMovement(float dx, float dy, float dist, float dtSec) {
        if (dist <= CURSOR_DEADZONE) {
            filteredVelX *= 0.7f;
            filteredVelY *= 0.7f;
            return;
        }
        float effectiveDist = dist - CURSOR_DEADZONE;
        float scale = effectiveDist / dist;
        float effDx = dx * scale;
        float effDy = dy * scale;

        float rawVelX = effDx / dtSec;
        float rawVelY = effDy / dtSec;
        float alphaD = oneEuroAlpha(dtSec, ONE_EURO_D_CUTOFF);
        filteredVelX += alphaD * (rawVelX - filteredVelX);
        filteredVelY += alphaD * (rawVelY - filteredVelY);

        float speed = (float) Math.hypot(filteredVelX, filteredVelY);
        float cutoff = ONE_EURO_MIN_CUTOFF + ONE_EURO_BETA * speed;
        float alpha = Math.min(0.94f, oneEuroAlpha(dtSec, cutoff));

        smoothX = clamp(smoothX + alpha * effDx, 0.0f, 1.0f);
        smoothY = clamp(smoothY + alpha * effDy, 0.0f, 1.0f);
    }

    private static float oneEuroAlpha(float dtSec, float cutoffHz) {
        float tau = 1.0f / (float) (2.0 * Math.PI * cutoffHz);
        return 1.0f / (1.0f + tau / dtSec);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
