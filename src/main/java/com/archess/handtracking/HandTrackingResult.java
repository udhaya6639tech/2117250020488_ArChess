package com.archess.handtracking;

import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot of hand detection, 21-landmark tracking, smoothed fingertip
 * position, calibrated pinch thresholds, confirmation frame counts, and pinch gesture state
 * passed safely between worker and UI threads.
 */
public final class HandTrackingResult {

    public enum HandStatus {
        HAND_NOT_DETECTED("HAND NOT DETECTED"),
        HAND_DETECTED("HAND DETECTED"),
        HAND_LOST("HAND LOST"),
        TRACKING("TRACKING");

        private final String displayName;

        HandStatus(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final HandStatus handStatus;
    private final GestureState gestureState;
    private final List<HandLandmarks> hands;
    private final float smoothedIndexX;
    private final float smoothedIndexY;
    private final float normalizedPinchDistance;
    private final float pinchStartThreshold;
    private final float pinchReleaseThreshold;
    private final int pinchConfirmFrames;
    private final int releaseConfirmFrames;
    private final int requiredPinchFrames;
    private final int requiredReleaseFrames;
    private final boolean hasCursor;
    private final long timestampNanos;

    private HandTrackingResult(
            HandStatus handStatus,
            GestureState gestureState,
            List<HandLandmarks> hands,
            float smoothedIndexX,
            float smoothedIndexY,
            float normalizedPinchDistance,
            float pinchStartThreshold,
            float pinchReleaseThreshold,
            int pinchConfirmFrames,
            int releaseConfirmFrames,
            int requiredPinchFrames,
            int requiredReleaseFrames,
            boolean hasCursor,
            long timestampNanos
    ) {
        this.handStatus = handStatus;
        this.gestureState = gestureState;
        this.hands = Collections.unmodifiableList(hands);
        this.smoothedIndexX = smoothedIndexX;
        this.smoothedIndexY = smoothedIndexY;
        this.normalizedPinchDistance = normalizedPinchDistance;
        this.pinchStartThreshold = pinchStartThreshold;
        this.pinchReleaseThreshold = pinchReleaseThreshold;
        this.pinchConfirmFrames = pinchConfirmFrames;
        this.releaseConfirmFrames = releaseConfirmFrames;
        this.requiredPinchFrames = requiredPinchFrames;
        this.requiredReleaseFrames = requiredReleaseFrames;
        this.hasCursor = hasCursor;
        this.timestampNanos = timestampNanos;
    }

    public static HandTrackingResult notDetected() {
        return new HandTrackingResult(
                HandStatus.HAND_NOT_DETECTED, GestureState.NO_PINCH, List.of(),
                0.5f, 0.5f, -1.0f,
                PinchDetector.DEFAULT_PINCH_START_THRESHOLD,
                PinchDetector.DEFAULT_PINCH_RELEASE_THRESHOLD,
                0, 0,
                PinchDetector.DEFAULT_PINCH_CONFIRM_FRAMES,
                PinchDetector.DEFAULT_RELEASE_CONFIRM_FRAMES,
                false, System.nanoTime()
        );
    }

    public static HandTrackingResult handLost() {
        return new HandTrackingResult(
                HandStatus.HAND_LOST, GestureState.NO_PINCH, List.of(),
                0.5f, 0.5f, -1.0f,
                PinchDetector.DEFAULT_PINCH_START_THRESHOLD,
                PinchDetector.DEFAULT_PINCH_RELEASE_THRESHOLD,
                0, 0,
                PinchDetector.DEFAULT_PINCH_CONFIRM_FRAMES,
                PinchDetector.DEFAULT_RELEASE_CONFIRM_FRAMES,
                false, System.nanoTime()
        );
    }

    public static HandTrackingResult tracked(
            HandStatus status,
            GestureState gestureState,
            List<HandLandmarks> hands,
            float smoothedIndexX,
            float smoothedIndexY
    ) {
        return tracked(status, gestureState, hands, smoothedIndexX, smoothedIndexY, -1.0f);
    }

    public static HandTrackingResult tracked(
            HandStatus status,
            GestureState gestureState,
            List<HandLandmarks> hands,
            float smoothedIndexX,
            float smoothedIndexY,
            float normalizedPinchDistance
    ) {
        int pFrames = (gestureState == GestureState.PINCH_DETECTED || gestureState == GestureState.PINCH_HOLDING
                || gestureState == GestureState.RELEASE_CONFIRMING) ? PinchDetector.DEFAULT_PINCH_CONFIRM_FRAMES
                : (gestureState == GestureState.PINCH_CONFIRMING ? 1 : 0);
        int rFrames = (gestureState == GestureState.PINCH_RELEASED) ? PinchDetector.DEFAULT_RELEASE_CONFIRM_FRAMES
                : (gestureState == GestureState.RELEASE_CONFIRMING ? 1 : 0);
        return tracked(
                status, gestureState, hands, smoothedIndexX, smoothedIndexY, normalizedPinchDistance,
                PinchDetector.DEFAULT_PINCH_START_THRESHOLD,
                PinchDetector.DEFAULT_PINCH_RELEASE_THRESHOLD,
                pFrames, rFrames,
                PinchDetector.DEFAULT_PINCH_CONFIRM_FRAMES,
                PinchDetector.DEFAULT_RELEASE_CONFIRM_FRAMES
        );
    }

    public static HandTrackingResult tracked(
            HandStatus status,
            GestureState gestureState,
            List<HandLandmarks> hands,
            float smoothedIndexX,
            float smoothedIndexY,
            float normalizedPinchDistance,
            float pinchStartThreshold,
            float pinchReleaseThreshold,
            int pinchConfirmFrames,
            int releaseConfirmFrames,
            int requiredPinchFrames,
            int requiredReleaseFrames
    ) {
        return new HandTrackingResult(
                status, gestureState, List.copyOf(hands),
                smoothedIndexX, smoothedIndexY, normalizedPinchDistance,
                pinchStartThreshold, pinchReleaseThreshold,
                pinchConfirmFrames, releaseConfirmFrames,
                requiredPinchFrames, requiredReleaseFrames,
                true, System.nanoTime()
        );
    }

    public HandTrackingResult withNonEdgeGesture() {
        GestureState next = switch (gestureState) {
            case PINCH_DETECTED -> GestureState.PINCH_HOLDING;
            case PINCH_RELEASED -> GestureState.NO_PINCH;
            default -> gestureState;
        };
        if (next == gestureState) {
            return this;
        }
        return new HandTrackingResult(
                handStatus, next, hands, smoothedIndexX, smoothedIndexY,
                normalizedPinchDistance, pinchStartThreshold, pinchReleaseThreshold,
                pinchConfirmFrames, releaseConfirmFrames,
                requiredPinchFrames, requiredReleaseFrames,
                hasCursor, System.nanoTime()
        );
    }

    public HandStatus getHandStatus() {
        return handStatus;
    }

    public GestureState getGestureState() {
        return gestureState;
    }

    public List<HandLandmarks> getHands() {
        return hands;
    }

    public int getHandCount() {
        return hands.size();
    }

    public float getSmoothedIndexX() {
        return smoothedIndexX;
    }

    public float getSmoothedIndexY() {
        return smoothedIndexY;
    }

    public float getNormalizedPinchDistance() {
        return normalizedPinchDistance;
    }

    public float getPinchStartThreshold() {
        return pinchStartThreshold;
    }

    public float getPinchReleaseThreshold() {
        return pinchReleaseThreshold;
    }

    public int getPinchConfirmFrames() {
        return pinchConfirmFrames;
    }

    public int getReleaseConfirmFrames() {
        return releaseConfirmFrames;
    }

    public int getRequiredPinchFrames() {
        return requiredPinchFrames;
    }

    public int getRequiredReleaseFrames() {
        return requiredReleaseFrames;
    }

    public int getLandmarkCount() {
        return hands.isEmpty() ? 0 : HandLandmarks.LANDMARK_COUNT;
    }

    public boolean hasCursor() {
        return hasCursor;
    }

    public long getTimestampNanos() {
        return timestampNanos;
    }
}
