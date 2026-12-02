package com.archess.android.arcore;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.Image;
import android.view.Surface;
import com.archess.android.hand.AndroidHandTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.handtracking.HandTrackingResult;
import com.google.ar.core.Frame;
import com.google.ar.core.exceptions.NotYetAvailableException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Feeds CPU frames directly from ARCore's rear camera ({@link Frame#acquireCameraImage()})
 * into the existing {@link AndroidHandTracker} while ARCore owns the rear camera hardware.
 * Never opens CameraX alongside ARCore, keeping rear camera ownership single and safe.
 */
public final class ArCoreHandFrameFeeder {

    public interface Listener {
        void onArHandTracking(HandTrackingResult result, TrackingStatus status, double fps);
    }

    private final Context appContext;
    private final AndroidHandTracker handTracker;
    private final Listener listener;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Matrix rotateMatrix = new Matrix();
    private final int backCameraSensorOrientation;

    private ExecutorService executor;
    private int[] subsampledRgb = new int[0];
    private Bitmap rawBitmap;
    private Bitmap uprightBitmap;
    private Canvas uprightCanvas;

    public ArCoreHandFrameFeeder(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.handTracker = new AndroidHandTracker(this.appContext);
        this.listener = listener;
        this.backCameraSensorOrientation = queryBackSensorOrientation(this.appContext);
    }

    public AndroidHandTracker getHandTracker() {
        return handTracker;
    }

    public void start() {
        if (!active.compareAndSet(false, true)) {
            return;
        }
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ARChess-ARCoreHandFeed");
                t.setDaemon(true);
                return t;
            });
        }
        executor.execute(() -> {
            try {
                handTracker.ensureInitialized();
            } catch (Throwable ignored) {
            }
        });
    }

    public void stop() {
        active.set(false);
        handTracker.resetState();
    }

    public void release() {
        stop();
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
            executor = null;
        }
        handTracker.close();
        if (rawBitmap != null && !rawBitmap.isRecycled()) {
            rawBitmap.recycle();
            rawBitmap = null;
        }
        if (uprightBitmap != null && !uprightBitmap.isRecycled()) {
            uprightBitmap.recycle();
            uprightBitmap = null;
        }
        uprightCanvas = null;
    }

    /**
     * Called on the GL thread right after {@code session.update()}.
     * Copies a subsampled RGB frame quickly (&lt; 2 ms), closes ARCore's CPU {@link Image}
     * immediately, and dispatches ONNX inference onto the background executor.
     */
    public void submitArCoreFrame(Frame frame, int displayRotation) {
        if (!active.get() || frame == null || !busy.compareAndSet(false, true)) {
            return;
        }

        int outW;
        int outH;
        try (Image image = frame.acquireCameraImage()) {
            if (image == null || image.getPlanes().length < 3) {
                busy.set(false);
                return;
            }
            int srcW = image.getWidth();
            int srcH = image.getHeight();
            int step = (srcW >= 600) ? 2 : 1;
            outW = Math.max(1, srcW / step);
            outH = Math.max(1, srcH / step);
            int total = outW * outH;
            if (subsampledRgb.length < total) {
                subsampledRgb = new int[total];
            }
            yuv420ToSubsampledRgb(image, srcW, srcH, step, outW, outH, subsampledRgb);
        } catch (NotYetAvailableException | IllegalStateException ignored) {
            busy.set(false);
            return;
        } catch (Throwable ignored) {
            busy.set(false);
            return;
        }

        final int fW = outW;
        final int fH = outH;
        final int rotationDeg = computeRelativeRotationDegrees(displayRotation);
        ExecutorService exec = this.executor;
        if (exec == null || exec.isShutdown()) {
            busy.set(false);
            return;
        }
        exec.execute(() -> {
            try {
                if (!active.get()) {
                    return;
                }
                handTracker.ensureInitialized();
                if (rawBitmap == null || rawBitmap.isRecycled()
                        || rawBitmap.getWidth() != fW || rawBitmap.getHeight() != fH) {
                    if (rawBitmap != null && !rawBitmap.isRecycled()) {
                        rawBitmap.recycle();
                    }
                    rawBitmap = Bitmap.createBitmap(fW, fH, Bitmap.Config.ARGB_8888);
                }
                rawBitmap.setPixels(subsampledRgb, 0, fW, 0, 0, fW, fH);
                Bitmap oriented = (rotationDeg == 0) ? rawBitmap : rotateToUpright(rawBitmap, rotationDeg);
                if (oriented != null && active.get()) {
                    HandTrackingResult res = handTracker.processFrame(oriented);
                    if (listener != null && active.get()) {
                        listener.onArHandTracking(res, handTracker.getTrackingStatus(), handTracker.getTrackingFps());
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                busy.set(false);
            }
        });
    }

    private Bitmap rotateToUpright(Bitmap src, int rotationDeg) {
        int w = src.getWidth();
        int h = src.getHeight();
        int outW = (rotationDeg == 90 || rotationDeg == 270) ? h : w;
        int outH = (rotationDeg == 90 || rotationDeg == 270) ? w : h;
        if (uprightBitmap == null || uprightBitmap.isRecycled()
                || uprightBitmap.getWidth() != outW || uprightBitmap.getHeight() != outH) {
            if (uprightBitmap != null && !uprightBitmap.isRecycled()) {
                uprightBitmap.recycle();
            }
            uprightBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            uprightCanvas = new Canvas(uprightBitmap);
        }
        rotateMatrix.reset();
        rotateMatrix.postTranslate(-w * 0.5f, -h * 0.5f);
        rotateMatrix.postRotate(rotationDeg);
        rotateMatrix.postTranslate(outW * 0.5f, outH * 0.5f);
        uprightCanvas.drawBitmap(src, rotateMatrix, null);
        return uprightBitmap;
    }

    private int computeRelativeRotationDegrees(int displayRotation) {
        int displayDeg = switch (displayRotation) {
            case Surface.ROTATION_90 -> 90;
            case Surface.ROTATION_180 -> 180;
            case Surface.ROTATION_270 -> 270;
            default -> 0;
        };
        return (backCameraSensorOrientation - displayDeg + 360) % 360;
    }

    private static int queryBackSensorOrientation(Context context) {
        try {
            CameraManager cm = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
            if (cm != null) {
                for (String id : cm.getCameraIdList()) {
                    CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                    Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                        Integer ori = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                        if (ori != null) {
                            return ori;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return 90;
    }

    private static void yuv420ToSubsampledRgb(
            Image image,
            int srcW,
            int srcH,
            int step,
            int outW,
            int outH,
            int[] outRgb
    ) {
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        ByteBuffer uBuf = planes[1].getBuffer();
        ByteBuffer vBuf = planes[2].getBuffer();

        int yRowStride = planes[0].getRowStride();
        int yPixStride = planes[0].getPixelStride();
        int uRowStride = planes[1].getRowStride();
        int uPixStride = planes[1].getPixelStride();
        int vRowStride = planes[2].getRowStride();
        int vPixStride = planes[2].getPixelStride();

        for (int dy = 0; dy < outH; dy++) {
            int sy = Math.min(srcH - 1, dy * step);
            int cy = sy >> 1;
            int yRowOffset = sy * yRowStride;
            int uRowOffset = cy * uRowStride;
            int vRowOffset = cy * vRowStride;
            int rowBase = dy * outW;

            for (int dx = 0; dx < outW; dx++) {
                int sx = Math.min(srcW - 1, dx * step);
                int cx = sx >> 1;

                int y = (yBuf.get(yRowOffset + sx * yPixStride) & 0xFF);
                int u = (uBuf.get(uRowOffset + cx * uPixStride) & 0xFF) - 128;
                int v = (vBuf.get(vRowOffset + cx * vPixStride) & 0xFF) - 128;

                int r = clamp255(y + ((359 * v) >> 8));
                int g = clamp255(y - ((88 * u + 183 * v) >> 8));
                int b = clamp255(y + ((454 * u) >> 8));
                outRgb[rowBase + dx] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
