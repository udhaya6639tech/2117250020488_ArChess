package com.archess.camera;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;

/**
 * Captures webcam frames on a dedicated background thread, converts OpenCV
 * {@link Mat} frames to {@link BufferedImage}, and delivers updates safely to Swing.
 */
public class CameraCapture {

    /**
     * Listener notified on the Swing Event Dispatch Thread for camera lifecycle
     * events and newly captured frames.
     */
    public interface CaptureListener {
        void onCameraConnected(int width, int height);

        void onFrameCaptured(BufferedImage frame);

        void onCameraStopped();

        void onCameraError(String errorDetail);
    }

    private static final long READ_RETRY_DELAY_MS = 20L;
    private static final int MAX_CONSECUTIVE_READ_FAILURES = 30;
    private static final boolean DIAGNOSTICS_ENABLED = Boolean.getBoolean("archess.diagnostics");
    private static final java.util.logging.Logger LOGGER =
            java.util.logging.Logger.getLogger(CameraCapture.class.getName());

    private final CameraManager cameraManager;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean uiFramePending = new AtomicBoolean(false);

    private BufferedImage cachedBufferedImage;
    private byte[] cachedPixelBuffer;
    private byte[] cachedSourceBytes;

    private volatile Consumer<Mat> rawFrameConsumer;
    private volatile boolean backgroundOnly = true;
    private Thread captureThread;
    private volatile double cameraFps = 0.0;
    private long lastFrameTimeNs = 0L;

    /**
     * Creates a capture controller backed by the given {@link CameraManager}.
     *
     * @param cameraManager camera lifecycle manager
     */
    public CameraCapture(CameraManager cameraManager) {
        this.cameraManager = cameraManager;
    }

    /**
     * Configures whether webcam capture runs silently in the background without
     * converting or delivering video preview images to the UI.
     */
    public void setBackgroundOnly(boolean backgroundOnly) {
        this.backgroundOnly = backgroundOnly;
    }

    public boolean isBackgroundOnly() {
        return backgroundOnly;
    }

    /**
     * Registers an optional consumer invoked on the capture thread for each raw
     * mirrored BGR {@link Mat} frame (for example, {@code HandTracker::submitFrame}).
     */
    public void setRawFrameConsumer(Consumer<Mat> consumer) {
        this.rawFrameConsumer = consumer;
    }

    /**
     * Starts webcam initialization and frame capture on a background thread.
     * Repeated calls while already running are ignored to prevent duplicate threads.
     *
     * @param listener Swing UI callback listener
     */
    public synchronized void startCapture(CaptureListener listener) {
        if (running.get() || (captureThread != null && captureThread.isAlive())) {
            return;
        }

        running.set(true);
        uiFramePending.set(false);

        captureThread = new Thread(() -> runCaptureLoop(listener), "ARChess-CameraCapture");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    /**
     * Signals the background capture thread to stop and releases webcam resources.
     */
    public void stopCapture() {
        Thread threadToWait;
        synchronized (this) {
            running.set(false);
            threadToWait = captureThread;
        }

        if (threadToWait != null && threadToWait != Thread.currentThread()) {
            threadToWait.interrupt();
            try {
                threadToWait.join(800L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        synchronized (this) {
            if (captureThread == threadToWait && (threadToWait == null || !threadToWait.isAlive())) {
                captureThread = null;
            }
        }
        cameraManager.closeCamera();
        cameraFps = 0.0;
        lastFrameTimeNs = 0L;
    }

    /**
     * Returns whether frame capture is currently active.
     *
     * @return {@code true} if capture is running
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * Returns the rolling measured camera capture frame rate in FPS.
     *
     * @return camera FPS, or 0.0 if camera is stopped
     */
    public double getCameraFps() {
        return cameraFps;
    }

    private void runCaptureLoop(CaptureListener listener) {
        Mat rawMat = null;
        Mat bgrMat = null;
        boolean opened = false;

        try {
            opened = cameraManager.openCamera();
            if (!opened || !running.get()) {
                if (!opened && listener != null) {
                    String detail = cameraManager.getLastErrorDetail();
                    SwingUtilities.invokeLater(() -> listener.onCameraError(detail));
                }
                return;
            }

            int width = cameraManager.getActualWidth();
            int height = cameraManager.getActualHeight();
            if (listener != null) {
                SwingUtilities.invokeLater(() -> listener.onCameraConnected(width, height));
            }

            rawMat = new Mat();
            bgrMat = new Mat();
            int consecutiveFailures = 0;
            long frameCount = 0;

            while (running.get() && !Thread.currentThread().isInterrupted()) {
                VideoCapture capture = cameraManager.getVideoCapture();
                if (capture == null || !capture.isOpened()) {
                    if (listener != null) {
                        SwingUtilities.invokeLater(() ->
                                listener.onCameraError("Camera device disconnected unexpectedly."));
                    }
                    break;
                }

                boolean readOk = capture.read(rawMat);
                if (!readOk || rawMat.empty()) {
                    consecutiveFailures++;
                    if (consecutiveFailures >= MAX_CONSECUTIVE_READ_FAILURES) {
                        if (listener != null) {
                            SwingUtilities.invokeLater(() ->
                                    listener.onCameraError("Camera stopped delivering frames after "
                                            + MAX_CONSECUTIVE_READ_FAILURES + " attempts."));
                        }
                        break;
                    }
                    try {
                        Thread.sleep(READ_RETRY_DELAY_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                consecutiveFailures = 0;

                // Mirror horizontally so webcam hand movement matches natural screen left/right
                Core.flip(rawMat, rawMat, 1);
                frameCount++;

                long now = System.nanoTime();
                if (lastFrameTimeNs > 0) {
                    long dtNs = now - lastFrameTimeNs;
                    if (dtNs > 0) {
                        double instantFps = 1_000_000_000.0 / dtNs;
                        cameraFps = (cameraFps == 0.0) ? instantFps : (cameraFps * 0.9 + instantFps * 0.1);
                    }
                }
                lastFrameTimeNs = now;

                if (DIAGNOSTICS_ENABLED && (frameCount == 1 || frameCount % 30 == 0)) {
                    LOGGER.info("[Pipeline 1] Webcam frame #" + frameCount
                            + " (" + rawMat.cols() + "x" + rawMat.rows() + ") ts=" + System.nanoTime());
                }

                Consumer<Mat> consumer = rawFrameConsumer;
                if (consumer != null) {
                    consumer.accept(rawMat);
                }

                if (!backgroundOnly) {
                    BufferedImage frameImage = matToBufferedImage(rawMat, bgrMat);
                    if (frameImage != null && listener != null && uiFramePending.compareAndSet(false, true)) {
                        SwingUtilities.invokeLater(() -> {
                            try {
                                listener.onFrameCaptured(frameImage);
                            } finally {
                                uiFramePending.set(false);
                            }
                        });
                    }
                }
            }
        } catch (Exception ex) {
            if (running.get() && listener != null) {
                String message = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                SwingUtilities.invokeLater(() -> listener.onCameraError(message));
            }
        } finally {
            running.set(false);
            if (rawMat != null) {
                rawMat.release();
            }
            if (bgrMat != null) {
                bgrMat.release();
            }
            cameraManager.closeCamera();
            cameraFps = 0.0;
            lastFrameTimeNs = 0L;
            uiFramePending.set(false);

            if (opened && listener != null) {
                SwingUtilities.invokeLater(listener::onCameraStopped);
            }
        }
    }

    /**
     * Converts an OpenCV {@link Mat} into a Swing-compatible {@link BufferedImage},
     * reusing raster buffers where possible to eliminate repeated heap allocations.
     *
     * @param sourceMat captured OpenCV matrix
     * @param bgrMat    reusable scratch matrix for 3-channel conversion
     * @return converted {@link BufferedImage}, or {@code null} if empty
     */
    private BufferedImage matToBufferedImage(Mat sourceMat, Mat bgrMat) {
        if (sourceMat == null || sourceMat.empty()) {
            return null;
        }

        Mat targetMat = sourceMat;
        int imageType = BufferedImage.TYPE_3BYTE_BGR;

        int channels = sourceMat.channels();
        if (channels == 1) {
            imageType = BufferedImage.TYPE_BYTE_GRAY;
        } else if (channels == 4) {
            Imgproc.cvtColor(sourceMat, bgrMat, Imgproc.COLOR_BGRA2BGR);
            targetMat = bgrMat;
        } else if (channels != 3) {
            return null;
        }

        int width = targetMat.cols();
        int height = targetMat.rows();
        int bufferSize = width * height * targetMat.channels();

        if (cachedSourceBytes == null || cachedSourceBytes.length != bufferSize) {
            cachedSourceBytes = new byte[bufferSize];
        }
        targetMat.get(0, 0, cachedSourceBytes);

        if (cachedBufferedImage == null
                || cachedBufferedImage.getWidth() != width
                || cachedBufferedImage.getHeight() != height
                || cachedBufferedImage.getType() != imageType) {
            cachedBufferedImage = new BufferedImage(width, height, imageType);
            cachedPixelBuffer = ((DataBufferByte) cachedBufferedImage.getRaster().getDataBuffer()).getData();
        }

        System.arraycopy(cachedSourceBytes, 0, cachedPixelBuffer, 0, bufferSize);
        return cachedBufferedImage;
    }
}
