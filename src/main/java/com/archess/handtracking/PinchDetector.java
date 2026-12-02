package com.archess.handtracking;

/**
 * Detects deliberate pinch gestures between thumb tip (landmark 4) and index fingertip
 * (landmark 8) normalized by palm size, using separate start/release hysteresis thresholds
 * and consecutive-frame confirmation to eliminate accidental activations and flicker.
 */
public class PinchDetector {

    public static final float DEFAULT_PINCH_START_THRESHOLD = 0.28f;
    public static final float DEFAULT_PINCH_RELEASE_THRESHOLD = 0.44f;
    public static final float MIN_START_THRESHOLD = 0.14f;
    public static final float MAX_START_THRESHOLD = 0.48f;
    public static final float MIN_HYSTERESIS_GAP = 0.14f;

    public static final int DEFAULT_PINCH_CONFIRM_FRAMES = 3;
    public static final int DEFAULT_RELEASE_CONFIRM_FRAMES = 3;
    public static final int DEFAULT_POST_RELEASE_COOLDOWN_FRAMES = 3;
    public static final float MAX_PINCH_START_CURSOR_SPEED = 0.065f;

    // Retained alias constants for external inspection
    public static final float PINCH_START_THRESHOLD = DEFAULT_PINCH_START_THRESHOLD;
    public static final float PINCH_RELEASE_THRESHOLD = DEFAULT_PINCH_RELEASE_THRESHOLD;

    private float pinchStartThreshold = DEFAULT_PINCH_START_THRESHOLD;
    private float pinchReleaseThreshold = DEFAULT_PINCH_RELEASE_THRESHOLD;
    private int requiredPinchFrames = DEFAULT_PINCH_CONFIRM_FRAMES;
    private int requiredReleaseFrames = DEFAULT_RELEASE_CONFIRM_FRAMES;
    private int postReleaseCooldownFrames = DEFAULT_POST_RELEASE_COOLDOWN_FRAMES;

    private boolean pinchActive = false;
    private int consecutivePinchFrames = 0;
    private int consecutiveReleaseFrames = 0;
    private int postReleaseCooldownRemaining = 0;
    private float smoothedPalmSize = -1.0f;
    private float lastNormalizedDistance = -1.0f;

    /**
     * Evaluates the next gesture state from the current frame's primary hand landmarks.
     *
     * <ul>
     *   <li>When {@code !pinchActive}: requires {@code normalizedDist <= pinchStartThreshold}
     *       for {@code requiredPinchFrames} consecutive frames before emitting a single
     *       {@link GestureState#PINCH_DETECTED} event. Intermediate frames emit
     *       {@link GestureState#PINCH_CONFIRMING}.</li>
     *   <li>When {@code pinchActive}: requires {@code normalizedDist >= pinchReleaseThreshold}
     *       for {@code requiredReleaseFrames} consecutive frames before emitting a single
     *       {@link GestureState#PINCH_RELEASED} event. Intermediate frames emit
     *       {@link GestureState#RELEASE_CONFIRMING}; held frames emit {@link GestureState#PINCH_HOLDING}.</li>
     * </ul>
     */
    public synchronized GestureState update(HandLandmarks hand) {
        return update(hand, 0.0f);
    }

    /**
     * Evaluates the next gesture state from the current hand landmarks and normalized
     * fingertip cursor speed (per frame), suppressing accidental pinches during rapid motion
     * or immediately after a release, while keeping {@link #lastNormalizedDistance} current.
     */
    public synchronized GestureState update(HandLandmarks hand, float cursorSpeed) {
        if (hand == null) {
            reset();
            return GestureState.NO_PINCH;
        }

        float rawPalm = hand.getPalmSize();
        if (smoothedPalmSize <= 0.0f) {
            smoothedPalmSize = rawPalm;
        } else {
            float clampedPalm = Math.max(smoothedPalmSize * 0.75f, Math.min(smoothedPalmSize * 1.35f, rawPalm));
            smoothedPalmSize = smoothedPalmSize * 0.35f + clampedPalm * 0.65f;
        }

        float tipDist = hand.distance2D(HandLandmarks.THUMB_TIP, HandLandmarks.INDEX_TIP);
        float normalizedDist = tipDist / Math.max(0.001f, smoothedPalmSize);
        this.lastNormalizedDistance = normalizedDist;

        if (!pinchActive) {
            consecutiveReleaseFrames = 0;
            if (postReleaseCooldownRemaining > 0) {
                postReleaseCooldownRemaining--;
                consecutivePinchFrames = 0;
                return GestureState.NO_PINCH;
            }
            if (cursorSpeed > MAX_PINCH_START_CURSOR_SPEED) {
                consecutivePinchFrames = 0;
                return GestureState.NO_PINCH;
            }
            if (normalizedDist <= pinchStartThreshold) {
                consecutivePinchFrames++;
                if (consecutivePinchFrames >= requiredPinchFrames) {
                    pinchActive = true;
                    consecutivePinchFrames = requiredPinchFrames;
                    return GestureState.PINCH_DETECTED;
                }
                return GestureState.PINCH_CONFIRMING;
            } else {
                consecutivePinchFrames = 0;
                return GestureState.NO_PINCH;
            }
        } else {
            postReleaseCooldownRemaining = 0;
            if (normalizedDist >= pinchReleaseThreshold) {
                consecutiveReleaseFrames++;
                if (consecutiveReleaseFrames >= requiredReleaseFrames) {
                    pinchActive = false;
                    consecutivePinchFrames = 0;
                    postReleaseCooldownRemaining = postReleaseCooldownFrames;
                    return GestureState.PINCH_RELEASED;
                }
                return GestureState.RELEASE_CONFIRMING;
            } else {
                consecutiveReleaseFrames = 0;
                return GestureState.PINCH_HOLDING;
            }
        }
    }

    /**
     * Adjusts pinch start and release thresholds safely while enforcing {@code release > start + gap}.
     */
    public synchronized void setThresholds(float startThreshold, float releaseThreshold) {
        float clampedStart = Math.max(MIN_START_THRESHOLD, Math.min(MAX_START_THRESHOLD, startThreshold));
        float clampedRelease = Math.max(clampedStart + MIN_HYSTERESIS_GAP, Math.min(0.85f, releaseThreshold));
        this.pinchStartThreshold = clampedStart;
        this.pinchReleaseThreshold = clampedRelease;
    }

    /**
     * Adjusts pinch sensitivity by shifting start and release thresholds together.
     */
    public synchronized void adjustSensitivity(float delta) {
        float nextStart = Math.max(MIN_START_THRESHOLD, Math.min(MAX_START_THRESHOLD, pinchStartThreshold + delta));
        setThresholds(nextStart, nextStart + 0.16f);
    }

    /**
     * Calibrates pinch start threshold from an observed deliberate user pinch distance.
     */
    public synchronized boolean calibrateFromCurrentHand() {
        if (lastNormalizedDistance <= 0.0f) {
            return false;
        }
        float targetStart = Math.max(MIN_START_THRESHOLD,
                Math.min(MAX_START_THRESHOLD, lastNormalizedDistance + 0.05f));
        setThresholds(targetStart, targetStart + 0.16f);
        return true;
    }

    public synchronized void setConfirmationFrames(int pinchFrames, int releaseFrames) {
        this.requiredPinchFrames = Math.max(1, Math.min(10, pinchFrames));
        this.requiredReleaseFrames = Math.max(1, Math.min(10, releaseFrames));
    }

    /**
     * Clears any active pinch state and confirmation counters safely (e.g., when hand is lost).
     */
    public synchronized void reset() {
        pinchActive = false;
        consecutivePinchFrames = 0;
        consecutiveReleaseFrames = 0;
        postReleaseCooldownRemaining = 0;
        smoothedPalmSize = -1.0f;
        lastNormalizedDistance = -1.0f;
    }

    public synchronized void setPostReleaseCooldownFrames(int frames) {
        this.postReleaseCooldownFrames = Math.max(0, Math.min(10, frames));
    }

    public synchronized int getPostReleaseCooldownFrames() {
        return postReleaseCooldownFrames;
    }

    public synchronized boolean isPinchActive() {
        return pinchActive;
    }

    public synchronized float getLastNormalizedDistance() {
        return lastNormalizedDistance;
    }

    public synchronized float getPinchStartThreshold() {
        return pinchStartThreshold;
    }

    public synchronized float getPinchReleaseThreshold() {
        return pinchReleaseThreshold;
    }

    public synchronized int getConsecutivePinchFrames() {
        return consecutivePinchFrames;
    }

    public synchronized int getConsecutiveReleaseFrames() {
        return consecutiveReleaseFrames;
    }

    public synchronized int getRequiredPinchFrames() {
        return requiredPinchFrames;
    }

    public synchronized int getRequiredReleaseFrames() {
        return requiredReleaseFrames;
    }
}
