package com.archess.android.hand;

import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import com.archess.handtracking.PinchDetector;
import java.util.List;

/**
 * Pure-Java temporal tracking state machine providing:
 * <ul>
 *   <li>Velocity-adaptive fingertip smoothing &amp; single-frame outlier jump clamping</li>
 *   <li>Time-based tracking-loss grace period (450 ms / 6 frames) preventing status/cursor flicker</li>
 *   <li>Accurate non-inflated FPS measurement from real processed timestamps</li>
 *   <li>Portrait/landscape clamped board coordinate mapping</li>
 * </ul>
 */
public class CursorStateTracker {

    public enum TrackingStatus {
        CAMERA_ACTIVE("CAMERA ACTIVE"),
        SEARCHING_FOR_HAND("SEARCHING FOR HAND"),
        HAND_DETECTED("HAND DETECTED"),
        POINTER_READY("POINTER READY"),
        PINCH_PRESSED("PINCH PRESSED"),
        DRAGGING("DRAGGING"),
        HAND_LOST("HAND LOST");

        private final String label;

        TrackingStatus(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public static final long GRACE_PERIOD_NS = 450_000_000L; // 450 ms
    public static final int MIN_MISSED_FRAMES = 6;
    private static final float MAX_SINGLE_STEP = 0.35f;
    private static final float EDGE_MARGIN = 0.06f;

    private final PinchDetector pinchDetector = new PinchDetector();

    private boolean hasSmoothed = false;
    private float smoothedX = 0.5f;
    private float smoothedY = 0.5f;

    private boolean hadHandPreviously = false;
    private int missedFrames = 0;
    private long firstMissedTimeNs = 0L;
    private boolean handDetectedBannerShown = false;

    private long lastProcessedTimeNs = 0L;
    private double measuredFps = 0.0;
    private HandTrackingResult lastResult = HandTrackingResult.notDetected();
    private TrackingStatus status = TrackingStatus.SEARCHING_FOR_HAND;

    public synchronized void reset() {
        pinchDetector.reset();
        hasSmoothed = false;
        hadHandPreviously = false;
        missedFrames = 0;
        firstMissedTimeNs = 0L;
        handDetectedBannerShown = false;
        lastProcessedTimeNs = 0L;
        measuredFps = 0.0;
        lastResult = HandTrackingResult.notDetected();
        status = TrackingStatus.SEARCHING_FOR_HAND;
    }

    public synchronized PinchDetector getPinchDetector() {
        return pinchDetector;
    }

    public synchronized HandTrackingResult getLastResult() {
        return lastResult;
    }

    public synchronized TrackingStatus getStatus() {
        return status;
    }

    public synchronized double getMeasuredFps() {
        return measuredFps;
    }

    /**
     * Maps normalized rear-camera index coordinates into clamped [0, 1] chessboard coordinates.
     */
    public static float[] mapCameraToBoard(float rawNormX, float rawNormY, boolean portrait) {
        float x = clamp01((rawNormX - EDGE_MARGIN) / (1.0f - 2.0f * EDGE_MARGIN));
        float yMargin = portrait ? EDGE_MARGIN : 0.05f;
        float y = clamp01((rawNormY - yMargin) / (1.0f - 2.0f * yMargin));
        return new float[]{x, y};
    }

    public synchronized HandTrackingResult update(List<HandLandmarks> hands, long timestampNs) {
        if (lastProcessedTimeNs > 0L && timestampNs > lastProcessedTimeNs) {
            long dt = timestampNs - lastProcessedTimeNs;
            double instantFps = 1_000_000_000.0 / dt;
            if (instantFps > 0.1 && instantFps < 120.0) {
                measuredFps = (measuredFps == 0.0) ? instantFps : (measuredFps * 0.85 + instantFps * 0.15);
            }
        }
        lastProcessedTimeNs = timestampNs;

        if (hands == null || hands.isEmpty()) {
            return handleMissedFrame(timestampNs);
        }

        missedFrames = 0;
        firstMissedTimeNs = 0L;

        HandLandmarks primary = hands.get(0);
        float rawX = clamp01(primary.getIndexTipX());
        float rawY = clamp01(primary.getIndexTipY());

        if (!hasSmoothed) {
            smoothedX = rawX;
            smoothedY = rawY;
            hasSmoothed = true;
        } else {
            float dx = rawX - smoothedX;
            float dy = rawY - smoothedY;
            float dist = (float) Math.hypot(dx, dy);

            // Prevent sudden outlier jumps across the board on noisy detections
            if (dist > MAX_SINGLE_STEP) {
                float clampScale = MAX_SINGLE_STEP / dist;
                dx *= clampScale;
                dy *= clampScale;
                dist = MAX_SINGLE_STEP;
            }

            // Velocity-adaptive EMA: steady at slow speeds, snappy on quick swipes
            float alpha = computeAdaptiveAlpha(dist);
            smoothedX = clamp01(smoothedX + alpha * dx);
            smoothedY = clamp01(smoothedY + alpha * dy);
        }

        GestureState gesture = pinchDetector.update(primary);
        HandStatus hs = hadHandPreviously ? HandStatus.TRACKING : HandStatus.HAND_DETECTED;

        if (!hadHandPreviously || !handDetectedBannerShown) {
            status = TrackingStatus.HAND_DETECTED;
            handDetectedBannerShown = true;
        } else if (gesture == GestureState.PINCH_DETECTED) {
            status = TrackingStatus.PINCH_PRESSED;
        } else if (gesture == GestureState.PINCH_HOLDING || gesture == GestureState.RELEASE_CONFIRMING) {
            status = TrackingStatus.DRAGGING;
        } else {
            status = TrackingStatus.POINTER_READY;
        }
        hadHandPreviously = true;

        lastResult = HandTrackingResult.tracked(
                hs, gesture, hands, smoothedX, smoothedY, pinchDetector.getLastNormalizedDistance(),
                pinchDetector.getPinchStartThreshold(),
                pinchDetector.getPinchReleaseThreshold(),
                pinchDetector.getConsecutivePinchFrames(),
                pinchDetector.getConsecutiveReleaseFrames(),
                pinchDetector.getRequiredPinchFrames(),
                pinchDetector.getRequiredReleaseFrames()
        );
        return lastResult;
    }

    private HandTrackingResult handleMissedFrame(long timestampNs) {
        if (!hadHandPreviously) {
            pinchDetector.reset();
            status = TrackingStatus.SEARCHING_FOR_HAND;
            lastResult = HandTrackingResult.notDetected();
            return lastResult;
        }

        if (missedFrames == 0) {
            firstMissedTimeNs = timestampNs;
        }
        missedFrames++;
        long missedElapsed = Math.max(0L, timestampNs - firstMissedTimeNs);

        // Grace period holds cursor steady and prevents flickering on single missed frames
        if (missedFrames < MIN_MISSED_FRAMES || missedElapsed < GRACE_PERIOD_NS) {
            lastResult = lastResult.withNonEdgeGesture();
            return lastResult;
        }

        // Hand genuinely lost: safely clear active pinch/drag and hide cursor
        pinchDetector.reset();
        hasSmoothed = false;
        hadHandPreviously = false;
        missedFrames = 0;
        firstMissedTimeNs = 0L;
        handDetectedBannerShown = false;
        status = TrackingStatus.HAND_LOST;
        lastResult = HandTrackingResult.handLost();
        return lastResult;
    }

    private static float computeAdaptiveAlpha(float dist) {
        final float minDist = 0.012f;
        final float maxDist = 0.065f;
        final float minAlpha = 0.26f;
        final float maxAlpha = 0.68f;
        if (dist <= minDist) {
            return minAlpha;
        }
        if (dist >= maxDist) {
            return maxAlpha;
        }
        float t = (dist - minDist) / (maxDist - minDist);
        return minAlpha + t * (maxAlpha - minAlpha);
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}
