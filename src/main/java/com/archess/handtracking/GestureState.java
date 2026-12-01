package com.archess.handtracking;

/**
 * Discrete pinch gesture states derived from thumb-to-index landmark distance
 * with multi-frame start and release confirmation.
 */
public enum GestureState {
    NO_PINCH("NO PINCH"),
    PINCH_CONFIRMING("PINCH CONFIRMING"),
    PINCH_DETECTED("PINCH START"),
    PINCH_HOLDING("PINCH HOLDING"),
    RELEASE_CONFIRMING("RELEASE CONFIRMING"),
    PINCH_RELEASED("PINCH RELEASED");

    private final String displayName;

    GestureState(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
