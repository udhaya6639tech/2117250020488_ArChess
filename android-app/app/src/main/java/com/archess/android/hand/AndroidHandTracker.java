package com.archess.android.hand;

import android.content.Context;
import android.graphics.Bitmap;
import ai.onnxruntime.OrtException;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.PinchDetector;
import java.io.IOException;
import java.util.List;

/**
 * Coordinates Android ONNX hand detection with {@link CursorStateTracker} for
 * responsive smoothing, tracking-loss grace period, and accurate FPS measurement.
 */
public class AndroidHandTracker {

    private final Context appContext;
    private final CursorStateTracker stateTracker = new CursorStateTracker();
    private AndroidHandDetector detector;

    public AndroidHandTracker(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public synchronized void ensureInitialized() throws IOException, OrtException {
        if (detector == null) {
            detector = new AndroidHandDetector(appContext);
        }
    }

    /**
     * Runs on-device palm/ROI tracking + 21-keypoint inference + cursor state tracking.
     */
    public HandTrackingResult processFrame(Bitmap uprightFrame) {
        AndroidHandDetector activeDetector;
        synchronized (this) {
            activeDetector = this.detector;
        }
        if (activeDetector == null || uprightFrame == null || uprightFrame.isRecycled()) {
            return stateTracker.update(List.of(), System.nanoTime());
        }
        List<HandLandmarks> hands = activeDetector.detect(uprightFrame);
        return stateTracker.update(hands, System.nanoTime());
    }

    public synchronized void resetState() {
        stateTracker.reset();
        if (detector != null) {
            detector.resetTracking();
        }
    }

    public synchronized void close() {
        stateTracker.reset();
        if (detector != null) {
            detector.close();
            detector = null;
        }
    }

    public PinchDetector getPinchDetector() {
        return stateTracker.getPinchDetector();
    }

    public TrackingStatus getTrackingStatus() {
        return stateTracker.getStatus();
    }

    public HandTrackingResult getLatestResult() {
        return stateTracker.getLastResult();
    }

    public double getTrackingFps() {
        return stateTracker.getMeasuredFps();
    }
}
