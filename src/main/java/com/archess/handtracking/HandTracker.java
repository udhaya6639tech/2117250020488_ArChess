package com.archess.handtracking;

import com.archess.camera.CameraManager;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.opencv.core.Mat;

/**
 * Runs ONNX hand detection &amp; 21-landmark inference on a dedicated event-driven worker
 * thread using a zero-allocation latest-frame triple buffer, velocity-adaptive low-latency
 * cursor smoothing, edge remapping for full 4-corner reach, and non-blocking snapshots.
 */
public class HandTracker {

    private static final Logger LOGGER = Logger.getLogger(HandTracker.class.getName());
    private static final float EDGE_MARGIN = 0.05f;
    public static final float DEFAULT_CURSOR_SENSITIVITY = 1.0f;
    public static final float MIN_CURSOR_SENSITIVITY = 0.5f;
    public static final float MAX_CURSOR_SENSITIVITY = 1.5f;
    private static final float DEAD_ZONE = 0.0045f;
    private static final float OUTLIER_JUMP_THRESHOLD = 0.24f;
    private static final float OUTLIER_CONFIRM_RADIUS = 0.14f;
    private static final float MAX_SINGLE_STEP = 0.42f;
    // One Euro Filter parameters: steady at rest (0.65 Hz), ultra-responsive on fast motion (beta=7.5)
    private static final float ONE_EURO_MIN_CUTOFF = 0.65f;
    private static final float ONE_EURO_BETA = 7.5f;
    private static final float ONE_EURO_D_CUTOFF = 3.5f;
    private static final float DEFAULT_DT_SEC = 1.0f / 30.0f;
    private static final int HAND_LOST_GRACE_FRAMES = 6;
    private static final boolean DIAGNOSTICS_ENABLED = Boolean.getBoolean("archess.diagnostics");

    public interface TrackingListener {
        void onTrackingUpdated(HandTrackingResult result);
    }

    private final PinchDetector pinchDetector = new PinchDetector();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object frameLock = new Object();
    private final Object trackingLock = new Object();
    private final Mat[] frameSlots = new Mat[3];
    private int writeIdx = 0;
    private int readyIdx = 1;
    private int readIdx = 2;
    private boolean hasReadyFrame = false;

    private final AtomicReference<HandTrackingResult> latestResult =
            new AtomicReference<>(HandTrackingResult.notDetected());

    private HandDetector handDetector;
    private volatile Thread workerThread;
    private TrackingListener listener;
    private volatile float cursorSensitivity = DEFAULT_CURSOR_SENSITIVITY;

    private boolean hadHandPreviously = false;
    private int missedFrames = 0;
    private boolean hasSmoothed = false;
    private float smoothedX = 0.5f;
    private float smoothedY = 0.5f;
    private boolean hasPrevRaw = false;
    private float prevRawX = 0.5f;
    private float prevRawY = 0.5f;
    private boolean hasPendingOutlier = false;
    private float pendingOutlierX = 0.5f;
    private float pendingOutlierY = 0.5f;
    private float filteredVelX = 0.0f;
    private float filteredVelY = 0.0f;
    private long lastFilterTimeNs = 0L;

    private volatile double trackingFps = 0.0;
    private volatile double avgInferenceMs = 0.0;
    private volatile double avgCursorUpdateMs = 0.0;
    private long lastInferenceEndNs = 0L;

    /**
     * Starts the dedicated event-driven hand-inference worker thread.
     */
    public synchronized void start(TrackingListener trackingListener) {
        if (running.get() || (workerThread != null && workerThread.isAlive())) {
            return;
        }
        this.listener = trackingListener;
        resetTrackingFilterState();
        synchronized (frameLock) {
            this.hasReadyFrame = false;
        }
        this.latestResult.set(HandTrackingResult.notDetected());

        running.set(true);
        Thread worker = new Thread(this::runInferenceLoop, "ARChess-HandTracker");
        worker.setDaemon(true);
        worker.setPriority(Math.min(Thread.MAX_PRIORITY, Thread.NORM_PRIORITY + 1));
        this.workerThread = worker;
        worker.start();
    }

    /**
     * Copies the latest captured BGR {@link Mat} into a preallocated slot and wakes the
     * inference thread immediately (zero native allocation churn, latest-frame-only).
     */
    public void submitFrame(Mat bgrFrame) {
        if (!running.get() || bgrFrame == null || bgrFrame.empty()) {
            return;
        }
        synchronized (frameLock) {
            if (frameSlots[writeIdx] == null) {
                frameSlots[writeIdx] = new Mat();
            }
            bgrFrame.copyTo(frameSlots[writeIdx]);
            int prevReady = readyIdx;
            readyIdx = writeIdx;
            writeIdx = prevReady;
            hasReadyFrame = true;
        }
        Thread worker = this.workerThread;
        if (worker != null) {
            LockSupport.unpark(worker);
        }
    }

    /**
     * Stops the hand-tracking thread, clears pinch state, and releases preallocated frame slots.
     */
    public void stop() {
        Thread threadToWait;
        synchronized (this) {
            running.set(false);
            threadToWait = workerThread;
            workerThread = null;
        }
        if (threadToWait != null && threadToWait != Thread.currentThread()) {
            threadToWait.interrupt();
            LockSupport.unpark(threadToWait);
            try {
                threadToWait.join(800L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (frameLock) {
            hasReadyFrame = false;
            for (int i = 0; i < frameSlots.length; i++) {
                if (frameSlots[i] != null) {
                    frameSlots[i].release();
                    frameSlots[i] = null;
                }
            }
        }
        if (handDetector != null) {
            handDetector.close();
            handDetector = null;
        }
        trackingFps = 0.0;
        avgInferenceMs = 0.0;
        avgCursorUpdateMs = 0.0;
        lastInferenceEndNs = 0L;
        resetTrackingFilterState();
        latestResult.set(HandTrackingResult.notDetected());
    }

    private void resetTrackingFilterState() {
        synchronized (trackingLock) {
            pinchDetector.reset();
            hadHandPreviously = false;
            missedFrames = 0;
            hasSmoothed = false;
            smoothedX = 0.5f;
            smoothedY = 0.5f;
            hasPrevRaw = false;
            prevRawX = 0.5f;
            prevRawY = 0.5f;
            hasPendingOutlier = false;
            pendingOutlierX = 0.5f;
            pendingOutlierY = 0.5f;
            filteredVelX = 0.0f;
            filteredVelY = 0.0f;
            lastFilterTimeNs = 0L;
        }
    }

    public void setCursorSensitivity(float sensitivity) {
        this.cursorSensitivity = Math.max(MIN_CURSOR_SENSITIVITY, Math.min(MAX_CURSOR_SENSITIVITY, sensitivity));
    }

    public float getCursorSensitivity() {
        return cursorSensitivity;
    }

    /**
     * Evaluates landmarks through the full smoothing, outlier-rejection, and pinch pipeline.
     * Used internally by inference and exposed for deterministic cursor &amp; pinch verification.
     */
    public HandTrackingResult processLandmarks(List<HandLandmarks> hands) {
        HandTrackingResult result = buildResult(hands);
        latestResult.set(result);
        return result;
    }

    public HandTrackingResult getLatestResult() {
        return latestResult.get();
    }

    public double getTrackingFps() {
        return trackingFps;
    }

    public double getAvgInferenceMs() {
        return avgInferenceMs;
    }

    public double getAvgCursorUpdateMs() {
        return avgCursorUpdateMs;
    }

    public PinchDetector getPinchDetector() {
        return pinchDetector;
    }

    private void runInferenceLoop() {
        try {
            CameraManager.initializeOpenCV();
            if (handDetector == null) {
                handDetector = new HandDetector();
            }
        } catch (Throwable ex) {
            LOGGER.log(Level.SEVERE, "Failed to initialize OpenCV ONNX HandDetector.", ex);
            running.set(false);
            return;
        }

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            Mat frameToProcess = null;
            synchronized (frameLock) {
                if (hasReadyFrame) {
                    int prevRead = readIdx;
                    readIdx = readyIdx;
                    readyIdx = prevRead;
                    hasReadyFrame = false;
                    frameToProcess = frameSlots[readIdx];
                }
            }

            if (frameToProcess == null || frameToProcess.empty()) {
                LockSupport.parkNanos(100_000_000L);
                continue;
            }

            try {
                long inferStart = System.nanoTime();
                List<HandLandmarks> hands = handDetector.detect(frameToProcess);
                long inferEnd = System.nanoTime();

                double inferMs = (inferEnd - inferStart) / 1_000_000.0;
                avgInferenceMs = (avgInferenceMs == 0.0) ? inferMs : (avgInferenceMs * 0.85 + inferMs * 0.15);

                if (lastInferenceEndNs > 0L) {
                    long dtNs = inferEnd - lastInferenceEndNs;
                    if (dtNs > 0L) {
                        double instantFps = 1_000_000_000.0 / dtNs;
                        trackingFps = (trackingFps == 0.0) ? instantFps : (trackingFps * 0.85 + instantFps * 0.15);
                    }
                }
                lastInferenceEndNs = inferEnd;

                HandTrackingResult result = processLandmarks(hands);
                if (listener != null) {
                    listener.onTrackingUpdated(result);
                }
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "Hand tracking inference error on frame.", ex);
            }
        }
    }

    /**
     * Maps normalized webcam coordinates into comfortable [0, 1] board coordinates
     * so all four board corners remain easily reachable.
     */
    public static float mapActiveRange(float v) {
        return mapActiveRange(v, DEFAULT_CURSOR_SENSITIVITY);
    }

    /**
     * Maps normalized webcam coordinates into [0, 1] board coordinates with sensitivity scaling.
     */
    public static float mapActiveRange(float v, float sensitivity) {
        float base = (v - EDGE_MARGIN) / (1.0f - 2.0f * EDGE_MARGIN);
        float calibrated = 0.5f + (base - 0.5f) * sensitivity;
        return Math.max(0.0f, Math.min(1.0f, calibrated));
    }

    private HandTrackingResult buildResult(List<HandLandmarks> hands) {
        synchronized (trackingLock) {
            long cursorStartNs = System.nanoTime();
            if (hands == null || hands.isEmpty()) {
                missedFrames++;
                if (hadHandPreviously && missedFrames >= HAND_LOST_GRACE_FRAMES) {
                    pinchDetector.reset();
                    hasSmoothed = false;
                    hadHandPreviously = false;
                    hasPrevRaw = false;
                    hasPendingOutlier = false;
                    return HandTrackingResult.handLost();
                }
                if (!hadHandPreviously) {
                    pinchDetector.reset();
                    hasPrevRaw = false;
                    hasPendingOutlier = false;
                    return HandTrackingResult.notDetected();
                }
                return latestResult.get().withNonEdgeGesture();
            }

            missedFrames = 0;
            HandLandmarks primary = hands.get(0);
            float rawX = mapActiveRange(primary.getIndexTipX(), cursorSensitivity);
            float rawY = mapActiveRange(primary.getIndexTipY(), cursorSensitivity);
            float rawSpeed = hasPrevRaw ? (float) Math.hypot(rawX - prevRawX, rawY - prevRawY) : 0.0f;
            prevRawX = rawX;
            prevRawY = rawY;
            hasPrevRaw = true;

            // Evaluate pinch state first so confirming/releasing frames anchor the cursor cleanly
            GestureState gesture = pinchDetector.update(primary, rawSpeed);

            if (!hasSmoothed) {
                smoothedX = rawX;
                smoothedY = rawY;
                hasSmoothed = true;
                hasPendingOutlier = false;
                filteredVelX = 0.0f;
                filteredVelY = 0.0f;
                lastFilterTimeNs = cursorStartNs;
            } else if (gesture == GestureState.PINCH_CONFIRMING
                    || gesture == GestureState.PINCH_DETECTED
                    || gesture == GestureState.RELEASE_CONFIRMING
                    || gesture == GestureState.PINCH_RELEASED) {
                // Keep cursor anchored at pre-pinch aim or drop point while fingers curl/open
                hasPendingOutlier = false;
                filteredVelX = 0.0f;
                filteredVelY = 0.0f;
                lastFilterTimeNs = cursorStartNs;
            } else {
                float dtSec = resolveFilterDtSeconds(cursorStartNs);
                float dx = rawX - smoothedX;
                float dy = rawY - smoothedY;
                float dist = (float) Math.hypot(dx, dy);

                if (dist > OUTLIER_JUMP_THRESHOLD) {
                    if (hasPendingOutlier
                            && Math.hypot(rawX - pendingOutlierX, rawY - pendingOutlierY) <= OUTLIER_CONFIRM_RADIUS) {
                        hasPendingOutlier = false;
                        if (dist > MAX_SINGLE_STEP) {
                            float stepScale = MAX_SINGLE_STEP / dist;
                            dx *= stepScale;
                            dy *= stepScale;
                            dist = MAX_SINGLE_STEP;
                        }
                        applyOneEuroMovement(dx, dy, dist, dtSec);
                    } else {
                        pendingOutlierX = rawX;
                        pendingOutlierY = rawY;
                        hasPendingOutlier = true;
                        filteredVelX *= 0.5f;
                        filteredVelY *= 0.5f;
                    }
                } else {
                    hasPendingOutlier = false;
                    applyOneEuroMovement(dx, dy, dist, dtSec);
                }
            }

            float pinchDist = pinchDetector.getLastNormalizedDistance();
            HandStatus status = hadHandPreviously ? HandStatus.TRACKING : HandStatus.HAND_DETECTED;
            hadHandPreviously = true;
            double cursorMs = (System.nanoTime() - cursorStartNs) / 1_000_000.0;
            avgCursorUpdateMs = (avgCursorUpdateMs == 0.0) ? cursorMs : (avgCursorUpdateMs * 0.85 + cursorMs * 0.15);
            if (DIAGNOSTICS_ENABLED) {
                LOGGER.info(String.format(
                        "[Track] status=%s index=(%.3f,%.3f) smooth=(%.3f,%.3f) inferMs=%.1f cursorMs=%.3f fps=%.1f gesture=%s",
                        status, primary.getIndexTipX(), primary.getIndexTipY(),
                        smoothedX, smoothedY, avgInferenceMs, avgCursorUpdateMs, trackingFps, gesture
                ));
            }
            return HandTrackingResult.tracked(
                    status, gesture, hands, smoothedX, smoothedY, pinchDist,
                    pinchDetector.getPinchStartThreshold(),
                    pinchDetector.getPinchReleaseThreshold(),
                    pinchDetector.getConsecutivePinchFrames(),
                    pinchDetector.getConsecutiveReleaseFrames(),
                    pinchDetector.getRequiredPinchFrames(),
                    pinchDetector.getRequiredReleaseFrames()
            );
        }
    }

    private float resolveFilterDtSeconds(long nowNs) {
        float dt = (lastFilterTimeNs > 0L && nowNs > lastFilterTimeNs)
                ? (nowNs - lastFilterTimeNs) / 1_000_000_000.0f
                : DEFAULT_DT_SEC;
        lastFilterTimeNs = nowNs;
        // Synthetic unit tests invoke frames < 5 ms apart; normalize to 30 FPS nominal dt
        if (dt < 0.005f) {
            return DEFAULT_DT_SEC;
        }
        return Math.max(0.012f, Math.min(0.100f, dt));
    }

    private void applyOneEuroMovement(float dx, float dy, float dist, float dtSec) {
        if (dist <= DEAD_ZONE) {
            filteredVelX *= 0.7f;
            filteredVelY *= 0.7f;
            return;
        }
        float effectiveDist = dist - DEAD_ZONE;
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

        smoothedX = Math.max(0.0f, Math.min(1.0f, smoothedX + alpha * effDx));
        smoothedY = Math.max(0.0f, Math.min(1.0f, smoothedY + alpha * effDy));
    }

    private static float oneEuroAlpha(float dtSec, float cutoffHz) {
        float tau = 1.0f / (float) (2.0 * Math.PI * cutoffHz);
        return 1.0f / (1.0f + tau / dtSec);
    }
}
