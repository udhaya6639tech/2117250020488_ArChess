package com.archess.camera;

import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Manages OpenCV initialization, webcam device opening, resolution configuration,
 * status reporting, and safe resource release.
 */
public class CameraManager {

    public static final int DEFAULT_CAMERA_INDEX = 0;
    public static final int DEFAULT_WIDTH = 640;
    public static final int DEFAULT_HEIGHT = 480;

    private static volatile boolean openCvLoaded = false;

    private final int cameraIndex;
    private final int requestedWidth;
    private final int requestedHeight;

    private VideoCapture videoCapture;
    private int actualWidth;
    private int actualHeight;
    private String statusMessage = "CAMERA STOPPED";
    private String lastErrorDetail = "";

    /**
     * Creates a camera manager for the default webcam (index 0) at 640x480.
     */
    public CameraManager() {
        this(DEFAULT_CAMERA_INDEX, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    /**
     * Creates a camera manager for the specified camera index and resolution.
     *
     * @param cameraIndex     zero-based camera device index
     * @param requestedWidth  preferred frame width in pixels
     * @param requestedHeight preferred frame height in pixels
     */
    public CameraManager(int cameraIndex, int requestedWidth, int requestedHeight) {
        this.cameraIndex = cameraIndex;
        this.requestedWidth = requestedWidth;
        this.requestedHeight = requestedHeight;
    }

    /**
     * Loads the packaged OpenCV native library once per JVM session using {@code OpenCV.loadLocally()}
     * (Java 21 compatible; avoids {@code OpenCV.loadShared()} errors).
     */
    public static synchronized void initializeOpenCV() {
        if (!openCvLoaded) {
            OpenCV.loadLocally();
            Core.setNumThreads(Math.max(4, Runtime.getRuntime().availableProcessors()));
            openCvLoaded = true;
        }
    }

    /**
     * Initializes OpenCV and opens the configured webcam device.
     *
     * @return {@code true} if the webcam opened successfully, {@code false} otherwise
     */
    public synchronized boolean openCamera() {
        closeCamera();
        lastErrorDetail = "";

        try {
            initializeOpenCV();
        } catch (Throwable t) {
            statusMessage = "OPENCV LOAD FAILED";
            lastErrorDetail = "Failed to load OpenCV native library: "
                    + t.getClass().getSimpleName() + " - " + t.getMessage();
            return false;
        }

        try {
            // Prefer Media Foundation (CAP_MSMF) then DirectShow (CAP_DSHOW) with CAP_PROP_SETTINGS=0
            // so Windows never opens an external camera properties/VfW dialog window.
            VideoCapture capture = tryOpenWithBackend(Videoio.CAP_MSMF);
            if (capture == null) {
                capture = tryOpenWithBackend(Videoio.CAP_DSHOW);
            }
            if (capture == null) {
                capture = tryOpenWithBackend(Videoio.CAP_ANY);
            }

            if (capture == null) {
                statusMessage = "CAMERA UNAVAILABLE";
                lastErrorDetail = "OpenCV VideoCapture(" + cameraIndex
                        + ") could not stream frames using CAP_DSHOW or default MSMF backend.";
                return false;
            }

            int width = (int) Math.round(capture.get(Videoio.CAP_PROP_FRAME_WIDTH));
            int height = (int) Math.round(capture.get(Videoio.CAP_PROP_FRAME_HEIGHT));

            this.videoCapture = capture;
            this.actualWidth = (width > 0) ? width : requestedWidth;
            this.actualHeight = (height > 0) ? height : requestedHeight;
            this.statusMessage = "CAMERA CONNECTED";
            return true;
        } catch (Exception ex) {
            statusMessage = "CAMERA ERROR";
            lastErrorDetail = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            closeCamera();
            return false;
        }
    }

    private VideoCapture tryOpenWithBackend(int apiPreference) {
        VideoCapture capture = (apiPreference == Videoio.CAP_ANY)
                ? new VideoCapture(cameraIndex)
                : new VideoCapture(cameraIndex, apiPreference);

        if (!capture.isOpened()) {
            capture.release();
            return null;
        }

        // Explicitly suppress any driver/DirectShow popup dialog windows and minimize capture buffer latency
        capture.set(Videoio.CAP_PROP_SETTINGS, 0);
        capture.set(Videoio.CAP_PROP_BUFFERSIZE, 1);
        capture.set(Videoio.CAP_PROP_FPS, 30);
        capture.set(Videoio.CAP_PROP_FRAME_WIDTH, requestedWidth);
        capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, requestedHeight);

        // Probe a few frames to confirm the backend actually delivers frames
        Mat probe = new Mat();
        try {
            for (int attempt = 0; attempt < 5; attempt++) {
                if (capture.read(probe) && !probe.empty()) {
                    return capture;
                }
                try {
                    Thread.sleep(40L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } finally {
            probe.release();
        }

        capture.release();
        return null;
    }

    /**
     * Returns whether the webcam is currently open and ready.
     *
     * @return {@code true} if the underlying {@link VideoCapture} is open
     */
    public synchronized boolean isCameraOpen() {
        return videoCapture != null && videoCapture.isOpened();
    }

    /**
     * Returns the active {@link VideoCapture} instance, or {@code null} if closed.
     *
     * @return active {@link VideoCapture} or {@code null}
     */
    public synchronized VideoCapture getVideoCapture() {
        return videoCapture;
    }

    /**
     * Releases the {@link VideoCapture} device safely.
     */
    public synchronized void closeCamera() {
        if (videoCapture != null) {
            try {
                if (videoCapture.isOpened()) {
                    videoCapture.release();
                }
            } catch (Exception ignored) {
                // Ensure reference is cleared even if native release reports an error
            } finally {
                videoCapture = null;
            }
        }
        actualWidth = 0;
        actualHeight = 0;
        if ("CAMERA CONNECTED".equals(statusMessage)) {
            statusMessage = "CAMERA STOPPED";
        }
    }

    public synchronized String getStatusMessage() {
        return statusMessage;
    }

    public synchronized String getLastErrorDetail() {
        return lastErrorDetail;
    }

    public synchronized int getActualWidth() {
        return actualWidth;
    }

    public synchronized int getActualHeight() {
        return actualHeight;
    }

    public synchronized String getResolutionText() {
        if (actualWidth > 0 && actualHeight > 0) {
            return actualWidth + " x " + actualHeight;
        }
        return "--";
    }

    public int getCameraIndex() {
        return cameraIndex;
    }
}
