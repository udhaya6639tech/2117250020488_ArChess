package com.archess.handtracking;

import com.archess.camera.CameraManager;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.opencv.core.Mat;

/**
 * Runs ONNX hand detection &amp; 21-landmark inference on a dedicated worker thread,
 * smooths fingertip coordinates, detects pinch gestures, and publishes immutable
 * {@link HandTrackingResult} snapshots without blocking camera capture or OpenGL.
 */
public class HandTracker {

    private static final Logger LOGGER = Logger.getLogger(HandTracker.class.getName());
    private static final float EMA_ALPHA = 0.42f;
    private static final int HAND_LOST_GRACE_FRAMES = 6;
    private static final boolean DIAGNOSTICS_ENABLED = Boolean.getBoolean("archess.diagnostics");

    public interface TrackingListener {
        void onTrackingUpdated(HandTrackingResult result);
    }

    private final PinchDetector pinchDetector = new PinchDetector();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<Mat> pendingFrame = new AtomicReference<>();
    private final AtomicReference<HandTrackingResult> latestResult =
            new AtomicReference<>(HandTrackingResult.notDetected());

    private HandDetector handDetector;
    private Thread workerThread;
    private TrackingListener listener;

    private boolean hadHandPreviously = false;
    private int missedFrames = 0;
    private boolean hasSmoothed = false;
    private float smoothedX = 0.5f;
    private float smoothedY = 0.5f;

    private volatile double trackingFps = 0.0;
    private long lastInferenceTimeNs = 0L;

    /**
     * Starts the dedicated hand-inference worker thread.
     */
    public synchronized void start(TrackingListener trackingListener) {
        if (running.get() || (workerThread != null && workerThread.isAlive())) {
            return;
        }
        this.listener = trackingListener;
        this.hadHandPreviously = false;
        this.missedFrames = 0;
        this.hasSmoothed = false;
        this.pinchDetector.reset();
        this.latestResult.set(HandTrackingResult.notDetected());

        running.set(true);
        workerThread = new Thread(this::runInferenceLoop, "ARChess-HandTracker");
        workerThread.setDaemon(true);
        workerThread.start();
    }

    /**
     * Submits a webcam frame for asynchronous hand tracking, replacing any
     * unconsumed older frame to minimize latency.
     */
    public void submitFrame(Mat bgrFrame) {
        if (!running.get() || bgrFrame == null || bgrFrame.empty()) {
            return;
        }
        Mat copy = bgrFrame.clone();
        Mat old = pendingFrame.getAndSet(copy);
        if (old != null) {
            old.release();
        }
    }

    /**
     * Stops the hand-tracking thread, clears pinch state, and releases pending frames.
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
            try {
                threadToWait.join(600L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        Mat leftover = pendingFrame.getAndSet(null);
        if (leftover != null) {
            leftover.release();
        }
        if (handDetector != null) {
            handDetector.close();
            handDetector = null;
        }
        trackingFps = 0.0;
        lastInferenceTimeNs = 0L;
        pinchDetector.reset();
        hadHandPreviously = false;
        hasSmoothed = false;
        latestResult.set(HandTrackingResult.notDetected());
    }

    public HandTrackingResult getLatestResult() {
        return latestResult.get();
    }

    public double getTrackingFps() {
        return trackingFps;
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
            Mat frame = pendingFrame.getAndSet(null);
            if (frame == null) {
                try {
                    Thread.sleep(10L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }

            try {
                long now = System.nanoTime();
                if (lastInferenceTimeNs > 0) {
                    long dtNs = now - lastInferenceTimeNs;
                    if (dtNs > 0) {
                        double instantFps = 1_000_000_000.0 / dtNs;
                        trackingFps = (trackingFps == 0.0) ? instantFps : (trackingFps * 0.9 + instantFps * 0.1);
                    }
                }
                lastInferenceTimeNs = now;

                List<HandLandmarks> hands = handDetector.detect(frame);
                HandTrackingResult result = buildResult(hands);
                latestResult.set(result);
                if (listener != null) {
                    listener.onTrackingUpdated(result);
                }
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "Hand tracking inference error on frame.", ex);
            } finally {
                frame.release();
            }
        }
    }

    private HandTrackingResult buildResult(List<HandLandmarks> hands) {
        if (hands.isEmpty()) {
            missedFrames++;
            if (hadHandPreviously && missedFrames >= HAND_LOST_GRACE_FRAMES) {
                pinchDetector.reset();
                hasSmoothed = false;
                hadHandPreviously = false;
                if (DIAGNOSTICS_ENABLED) {
                    LOGGER.info("[Pipeline 2-8] Hand LOST after missedFrames=" + missedFrames);
                }
                return HandTrackingResult.handLost();
            }
            if (!hadHandPreviously) {
                pinchDetector.reset();
                return HandTrackingResult.notDetected();
            }
            // Brief grace window to avoid flicker without replaying edge-triggered pinch events
            return latestResult.get().withNonEdgeGesture();
        }

        missedFrames = 0;
        HandLandmarks primary = hands.get(0);
        float rawX = primary.getIndexTipX();
        float rawY = primary.getIndexTipY();

        if (!hasSmoothed) {
            smoothedX = rawX;
            smoothedY = rawY;
            hasSmoothed = true;
        } else {
            smoothedX += EMA_ALPHA * (rawX - smoothedX);
            smoothedY += EMA_ALPHA * (rawY - smoothedY);
        }

        GestureState gesture = pinchDetector.update(primary);
        float pinchDist = pinchDetector.getLastNormalizedDistance();
        HandStatus status = hadHandPreviously ? HandStatus.TRACKING : HandStatus.HAND_DETECTED;
        hadHandPreviously = true;
        if (DIAGNOSTICS_ENABLED) {
            LOGGER.info(String.format(
                    "[Pipeline 2-8] status=%s hands=%d lm=21 thumb=(%.3f,%.3f) index=(%.3f,%.3f) pinchDist=%.3f gesture=%s",
                    status, hands.size(),
                    primary.getThumbTipX(), primary.getThumbTipY(),
                    rawX, rawY, pinchDist, gesture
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
