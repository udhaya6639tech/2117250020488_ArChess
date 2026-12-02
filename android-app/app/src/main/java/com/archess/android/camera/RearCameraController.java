package com.archess.android.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import com.archess.android.hand.AndroidHandTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.handtracking.HandTrackingResult;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages a single shared CameraX rear-camera session ({@link CameraSelector#DEFAULT_BACK_CAMERA})
 * binding both {@link Preview} and 320x240 {@link ImageAnalysis}. Toggling the preview surface
 * between a live {@code PreviewView.getSurfaceProvider()} and {@code null} switches CAMERA VIEW
 * visibility [ON / OFF] seamlessly without stopping, unbinding, or interrupting background tracking.
 */
public class RearCameraController {

    public interface Callback {
        void onCameraStarted();
        void onCameraStopped();
        void onCameraError(String message);
        void onTrackingFrame(HandTrackingResult result, TrackingStatus status, double trackingFps);
    }

    private final Context appContext;
    private final AndroidHandTracker handTracker;
    private final Callback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean frameProcessing = new AtomicBoolean(false);
    private final Matrix rotateMatrix = new Matrix();
    private final Object bufferLock = new Object();

    private ProcessCameraProvider cameraProvider;
    private Preview previewUseCase;
    private volatile Preview.SurfaceProvider pendingSurfaceProvider;
    private ExecutorService analyzerExecutor;

    private Bitmap reusableUprightBitmap;
    private Canvas reusableUprightCanvas;

    public RearCameraController(Context context, AndroidHandTracker handTracker, Callback callback) {
        this.appContext = context.getApplicationContext();
        this.handTracker = handTracker;
        this.callback = callback;
    }

    public boolean isActive() {
        return active.get();
    }

    /**
     * Attaches or detaches the live Preview surface without disturbing active background ImageAnalysis.
     * Pass {@code null} when CAMERA VIEW is OFF to hide the preview while continuing tracking.
     */
    public void setPreviewSurfaceProvider(@Nullable Preview.SurfaceProvider surfaceProvider) {
        this.pendingSurfaceProvider = surfaceProvider;
        Preview preview = this.previewUseCase;
        if (preview != null) {
            Runnable apply = () -> preview.setSurfaceProvider(surfaceProvider);
            if (Looper.myLooper() == Looper.getMainLooper()) {
                apply.run();
            } else {
                mainHandler.post(apply);
            }
        }
    }

    /**
     * Binds both {@link Preview} and {@link ImageAnalysis} together under the single rear-camera
     * CameraX lifecycle so CAMERA VIEW visibility can toggle without creating duplicate camera sessions.
     */
    public void startRearCamera(@NonNull LifecycleOwner lifecycleOwner) {
        if (!active.compareAndSet(false, true)) {
            return;
        }

        if (analyzerExecutor == null || analyzerExecutor.isShutdown()) {
            analyzerExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ARChess-AndroidAnalyzer");
                t.setDaemon(true);
                return t;
            });
        }

        analyzerExecutor.execute(() -> {
            try {
                handTracker.ensureInitialized();
            } catch (Throwable ex) {
                active.set(false);
                mainHandler.post(() -> callback.onCameraError("ONNX model initialization failed: " + ex.getMessage()));
            }
        });

        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(appContext);
        future.addListener(() -> {
            if (!active.get()) {
                return;
            }
            try {
                ProcessCameraProvider provider = future.get();
                this.cameraProvider = provider;

                if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    active.set(false);
                    callback.onCameraError("Rear camera is unavailable. Touch Mode remains active.");
                    return;
                }

                provider.unbindAll();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(pendingSurfaceProvider);
                this.previewUseCase = preview;

                ResolutionSelector resSelector = new ResolutionSelector.Builder()
                        .setResolutionStrategy(new ResolutionStrategy(
                                new Size(320, 240),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build();

                ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                        .setResolutionSelector(resSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                imageAnalysis.setAnalyzer(analyzerExecutor, this::analyzeImageProxy);

                provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageAnalysis
                );
                callback.onCameraStarted();
            } catch (Throwable ex) {
                active.set(false);
                callback.onCameraError("Failed to start rear camera: " + ex.getMessage());
            }
        }, ContextCompat.getMainExecutor(appContext));
    }

    public void stopCamera() {
        boolean wasActive = active.getAndSet(false);
        Preview preview = this.previewUseCase;
        if (preview != null) {
            Runnable clear = () -> preview.setSurfaceProvider(null);
            if (Looper.myLooper() == Looper.getMainLooper()) {
                clear.run();
            } else {
                mainHandler.post(clear);
            }
            this.previewUseCase = null;
        }
        ProcessCameraProvider provider = this.cameraProvider;
        if (provider != null) {
            try {
                provider.unbindAll();
            } catch (Exception ignored) {
            }
        }
        handTracker.resetState();
        if (wasActive) {
            mainHandler.post(callback::onCameraStopped);
        }
    }

    public void release() {
        stopCamera();
        if (analyzerExecutor != null && !analyzerExecutor.isShutdown()) {
            analyzerExecutor.shutdownNow();
            analyzerExecutor = null;
        }
        synchronized (bufferLock) {
            if (reusableUprightBitmap != null && !reusableUprightBitmap.isRecycled()) {
                reusableUprightBitmap.recycle();
                reusableUprightBitmap = null;
            }
            reusableUprightCanvas = null;
        }
    }

    private void analyzeImageProxy(@NonNull ImageProxy imageProxy) {
        if (!active.get() || !frameProcessing.compareAndSet(false, true)) {
            imageProxy.close();
            return;
        }
        Bitmap rawBitmap = null;
        try {
            rawBitmap = imageProxy.toBitmap();
            if (!active.get() || rawBitmap == null || rawBitmap.isRecycled()) {
                return;
            }

            int rotationDeg = ((imageProxy.getImageInfo().getRotationDegrees() % 360) + 360) % 360;
            Bitmap upright = (rotationDeg == 0) ? rawBitmap : drawRotatedIntoReusable(rawBitmap, rotationDeg);
            if (upright != null && active.get()) {
                HandTrackingResult result = handTracker.processFrame(upright);
                callback.onTrackingFrame(result, handTracker.getTrackingStatus(), handTracker.getTrackingFps());
            }
        } catch (Throwable ignored) {
        } finally {
            if (rawBitmap != null && !rawBitmap.isRecycled()) {
                rawBitmap.recycle();
            }
            frameProcessing.set(false);
            imageProxy.close();
        }
    }

    private Bitmap drawRotatedIntoReusable(Bitmap src, int rotationDeg) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        int outW = (rotationDeg == 90 || rotationDeg == 270) ? h : w;
        int outH = (rotationDeg == 90 || rotationDeg == 270) ? w : h;

        synchronized (bufferLock) {
            if (!active.get()) {
                return null;
            }
            if (reusableUprightBitmap == null || reusableUprightBitmap.isRecycled()
                    || reusableUprightBitmap.getWidth() != outW || reusableUprightBitmap.getHeight() != outH) {
                if (reusableUprightBitmap != null && !reusableUprightBitmap.isRecycled()) {
                    reusableUprightBitmap.recycle();
                }
                reusableUprightBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                reusableUprightCanvas = new Canvas(reusableUprightBitmap);
            }

            rotateMatrix.reset();
            rotateMatrix.postTranslate(-w * 0.5f, -h * 0.5f);
            rotateMatrix.postRotate(rotationDeg);
            rotateMatrix.postTranslate(outW * 0.5f, outH * 0.5f);
            reusableUprightCanvas.drawBitmap(src, rotateMatrix, null);
            return reusableUprightBitmap;
        }
    }
}
