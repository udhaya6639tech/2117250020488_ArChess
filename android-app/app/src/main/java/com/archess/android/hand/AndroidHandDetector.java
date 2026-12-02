package com.archess.android.hand;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import com.archess.handtracking.HandLandmarks;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * On-device MediaPipe hand detector &amp; 21-keypoint estimator powered by ONNX Runtime Android.
 * Uses MediaPipe landmark-to-ROI tracking between frames so BlazePalm detection only runs on
 * acquisition or tracking loss, boosting frame rate significantly on mid-range mobile CPUs.
 */
public class AndroidHandDetector {

    public static final String PALM_MODEL_ASSET = "models/palm_detection_mediapipe_2023feb.onnx";
    public static final String HAND_MODEL_ASSET = "models/handpose_estimation_mediapipe_2023feb.onnx";

    public static final int PALM_INPUT_SIZE = 192;
    public static final int HAND_INPUT_SIZE = 224;
    private static final int MAX_HANDS = 1;
    private static final float PALM_SCORE_THRESHOLD = 0.42f;
    private static final float PALM_NMS_IOU_THRESHOLD = 0.30f;
    private static final float HAND_ACQUIRE_CONF_THRESHOLD = 0.42f;
    private static final float HAND_TRACKING_CONF_THRESHOLD = 0.34f;

    private final OrtEnvironment ortEnv;
    private final OrtSession palmSession;
    private final OrtSession handSession;
    private final String palmInputName;
    private final String handInputName;
    private final float[][] anchors;

    private final Bitmap letterboxBitmap = Bitmap.createBitmap(PALM_INPUT_SIZE, PALM_INPUT_SIZE, Bitmap.Config.ARGB_8888);
    private final Canvas letterboxCanvas = new Canvas(letterboxBitmap);
    private final Matrix letterboxMatrix = new Matrix();
    private final int[] palmPixels = new int[PALM_INPUT_SIZE * PALM_INPUT_SIZE];
    private final float[] palmFloats = new float[PALM_INPUT_SIZE * PALM_INPUT_SIZE * 3];

    private final Bitmap cropBitmap = Bitmap.createBitmap(HAND_INPUT_SIZE, HAND_INPUT_SIZE, Bitmap.Config.ARGB_8888);
    private final Canvas cropCanvas = new Canvas(cropBitmap);
    private final Matrix cropMatrix = new Matrix();
    private final float[] cropMatrixValues = new float[9];
    private final int[] handPixels = new int[HAND_INPUT_SIZE * HAND_INPUT_SIZE];
    private final float[] handFloats = new float[HAND_INPUT_SIZE * HAND_INPUT_SIZE * 3];

    private final Paint bilinearPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final long[] palmShape = {1L, PALM_INPUT_SIZE, PALM_INPUT_SIZE, 3L};
    private final long[] handShape = {1L, HAND_INPUT_SIZE, HAND_INPUT_SIZE, 3L};

    // Previous-frame ROI cache for fast landmark-only tracking (skips BlazePalm on steady frames)
    private boolean hasTrackedRoi = false;
    private int trackedFrameW = 0;
    private int trackedFrameH = 0;
    private double trackedCenterX = 0.0;
    private double trackedCenterY = 0.0;
    private double trackedRoiSize = 128.0;
    private double trackedAngleRad = 0.0;

    private boolean closed = false;

    public AndroidHandDetector(Context context) throws IOException, OrtException {
        AssetManager assets = context.getApplicationContext().getAssets();
        byte[] palmBytes = readAllBytes(assets.open(PALM_MODEL_ASSET));
        byte[] handBytes = readAllBytes(assets.open(HAND_MODEL_ASSET));

        this.ortEnv = OrtEnvironment.getEnvironment();
        OrtSession createdPalm = null;
        OrtSession createdHand = null;
        try (OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            opts.setIntraOpNumThreads(2);
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            createdPalm = ortEnv.createSession(palmBytes, opts);
            createdHand = ortEnv.createSession(handBytes, opts);
        } catch (Throwable ex) {
            if (createdPalm != null) {
                try {
                    createdPalm.close();
                } catch (Exception ignored) {
                }
            }
            throw ex;
        }
        this.palmSession = createdPalm;
        this.handSession = createdHand;

        this.palmInputName = palmSession.getInputNames().iterator().next();
        this.handInputName = handSession.getInputNames().iterator().next();
        this.anchors = generateBlazePalmAnchors();
    }

    public synchronized void resetTracking() {
        hasTrackedRoi = false;
        trackedFrameW = 0;
        trackedFrameH = 0;
    }

    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        hasTrackedRoi = false;
        try {
            palmSession.close();
        } catch (Exception ignored) {
        }
        try {
            handSession.close();
        } catch (Exception ignored) {
        }
        letterboxBitmap.recycle();
        cropBitmap.recycle();
    }

    /**
     * Detects the primary hand and estimates 21 normalized landmarks, using the fast
     * landmark-ROI fast-path when tracked from the previous frame.
     */
    public synchronized List<HandLandmarks> detect(Bitmap frameBitmap) {
        if (closed || frameBitmap == null || frameBitmap.isRecycled()) {
            return Collections.emptyList();
        }

        int frameW = frameBitmap.getWidth();
        int frameH = frameBitmap.getHeight();
        if (frameW <= 0 || frameH <= 0) {
            return Collections.emptyList();
        }

        // Fast-path: track directly using previous frame's hand ROI (avoids full 192x192 palm inference)
        if (hasTrackedRoi
                && trackedFrameW == frameW
                && trackedFrameH == frameH
                && Double.isFinite(trackedCenterX)
                && Double.isFinite(trackedCenterY)
                && Double.isFinite(trackedRoiSize)
                && trackedRoiSize >= 32.0
                && Double.isFinite(trackedAngleRad)) {
            HandLandmarks tracked = estimateLandmarksFromRoi(
                    frameBitmap, trackedCenterX, trackedCenterY, trackedRoiSize, trackedAngleRad,
                    HAND_TRACKING_CONF_THRESHOLD);
            if (tracked != null) {
                updateTrackedRoiFromLandmarks(tracked, frameW, frameH);
                return Collections.singletonList(tracked);
            }
            hasTrackedRoi = false;
        }

        // Full BlazePalm acquisition path
        float scale = Math.min((float) PALM_INPUT_SIZE / frameW, (float) PALM_INPUT_SIZE / frameH);
        float scaledW = frameW * scale;
        float scaledH = frameH * scale;
        float padX = (PALM_INPUT_SIZE - scaledW) * 0.5f;
        float padY = (PALM_INPUT_SIZE - scaledH) * 0.5f;

        letterboxCanvas.drawColor(Color.BLACK);
        letterboxMatrix.reset();
        letterboxMatrix.postScale(scale, scale);
        letterboxMatrix.postTranslate(padX, padY);
        letterboxCanvas.drawBitmap(frameBitmap, letterboxMatrix, bilinearPaint);

        bitmapToNhwcFloat(letterboxBitmap, palmPixels, palmFloats);

        List<PalmDetection> palms;
        try (OnnxTensor palmTensor = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(palmFloats), palmShape);
             OrtSession.Result palmRes = palmSession.run(Collections.singletonMap(palmInputName, palmTensor))) {
            palms = decodePalms(palmRes, frameW, frameH, scale, padX, padY);
        } catch (OrtException ex) {
            return Collections.emptyList();
        }

        if (palms.isEmpty()) {
            return Collections.emptyList();
        }

        for (PalmDetection palm : palms) {
            HandLandmarks landmarks = estimateLandmarksFromPalm(frameBitmap, palm);
            if (landmarks != null) {
                updateTrackedRoiFromLandmarks(landmarks, frameW, frameH);
                return Collections.singletonList(landmarks);
            }
        }
        return Collections.emptyList();
    }

    private void updateTrackedRoiFromLandmarks(HandLandmarks lm, int frameW, int frameH) {
        double minX = 1.0, minY = 1.0, maxX = 0.0, maxY = 0.0;
        for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
            double x = lm.getX(i);
            double y = lm.getY(i);
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        double kp0x = lm.getX(HandLandmarks.WRIST) * frameW;
        double kp0y = lm.getY(HandLandmarks.WRIST) * frameH;
        double kp2x = lm.getX(HandLandmarks.MIDDLE_MCP) * frameW;
        double kp2y = lm.getY(HandLandmarks.MIDDLE_MCP) * frameH;

        double boxW = (maxX - minX) * frameW;
        double boxH = (maxY - minY) * frameH;
        this.trackedRoiSize = Math.max(88.0, Math.max(boxW, boxH) * 2.05);
        this.trackedCenterX = ((minX + maxX) * 0.5) * frameW;
        this.trackedCenterY = ((minY + maxY) * 0.5) * frameH;
        this.trackedAngleRad = Math.atan2(kp2y - kp0y, kp2x - kp0x) + Math.PI * 0.5;
        this.trackedFrameW = frameW;
        this.trackedFrameH = frameH;
        this.hasTrackedRoi = true;
    }

    private List<PalmDetection> decodePalms(
            OrtSession.Result res,
            int frameW,
            int frameH,
            float scale,
            float padX,
            float padY
    ) {
        OnnxTensor boxTensor = null;
        OnnxTensor scoreTensor = null;

        Iterator<Map.Entry<String, OnnxValue>> it = res.iterator();
        while (it.hasNext()) {
            OnnxValue val = it.next().getValue();
            if (!(val instanceof OnnxTensor tensor)) {
                continue;
            }
            long[] shape = tensor.getInfo().getShape();
            long lastDim = (shape.length > 0) ? shape[shape.length - 1] : 0;
            if (lastDim == 18) {
                boxTensor = tensor;
            } else if (lastDim == 1) {
                scoreTensor = tensor;
            }
        }

        if (boxTensor == null || scoreTensor == null) {
            return Collections.emptyList();
        }

        FloatBuffer scoreBuf = scoreTensor.getFloatBuffer();
        FloatBuffer boxBuf = boxTensor.getFloatBuffer();
        int numAnchors = Math.min(anchors.length, scoreBuf.remaining());

        List<PalmDetection> candidates = new ArrayList<>();
        for (int i = 0; i < numAnchors; i++) {
            float score = sigmoid(scoreBuf.get(i));
            if (score < PALM_SCORE_THRESHOLD) {
                continue;
            }
            int base = i * 18;
            float ax = anchors[i][0] * PALM_INPUT_SIZE;
            float ay = anchors[i][1] * PALM_INPUT_SIZE;

            float cx = (ax + boxBuf.get(base) - padX) / scale;
            float cy = (ay + boxBuf.get(base + 1) - padY) / scale;
            float bw = boxBuf.get(base + 2) / scale;
            float bh = boxBuf.get(base + 3) / scale;

            float kp0x = (ax + boxBuf.get(base + 4) - padX) / scale;
            float kp0y = (ay + boxBuf.get(base + 5) - padY) / scale;
            float kp2x = (ax + boxBuf.get(base + 8) - padX) / scale;
            float kp2y = (ay + boxBuf.get(base + 9) - padY) / scale;

            float x1 = Math.max(0.0f, cx - bw * 0.5f);
            float y1 = Math.max(0.0f, cy - bh * 0.5f);
            float x2 = Math.min(frameW, cx + bw * 0.5f);
            float y2 = Math.min(frameH, cy + bh * 0.5f);
            if (x2 <= x1 || y2 <= y1) {
                continue;
            }
            candidates.add(new PalmDetection(
                    score, cx, cy, Math.max(bw, bh), kp0x, kp0y, kp2x, kp2y, x1, y1, x2, y2));
        }

        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }
        candidates.sort(Comparator.comparingDouble((PalmDetection p) -> p.score).reversed());

        List<PalmDetection> selected = new ArrayList<>(MAX_HANDS);
        for (PalmDetection cand : candidates) {
            boolean overlaps = false;
            for (PalmDetection kept : selected) {
                if (computeIou(cand, kept) > PALM_NMS_IOU_THRESHOLD) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                selected.add(cand);
                if (selected.size() >= MAX_HANDS) {
                    break;
                }
            }
        }
        return selected;
    }

    private HandLandmarks estimateLandmarksFromPalm(Bitmap frameBitmap, PalmDetection palm) {
        double dx = palm.kp2x - palm.kp0x;
        double dy = palm.kp2y - palm.kp0y;
        double angleRad = Math.atan2(dy, dx) + Math.PI * 0.5;
        double cosA = Math.cos(angleRad);
        double sinA = Math.sin(angleRad);

        double roiSize = Math.max(64.0, palm.size * 2.85);
        double shiftY = -0.42 * palm.size;
        double centerX = palm.cx - shiftY * sinA;
        double centerY = palm.cy + shiftY * cosA;
        return estimateLandmarksFromRoi(
                frameBitmap, centerX, centerY, roiSize, angleRad, HAND_ACQUIRE_CONF_THRESHOLD);
    }

    private HandLandmarks estimateLandmarksFromRoi(
            Bitmap frameBitmap,
            double centerX,
            double centerY,
            double roiSize,
            double angleRad,
            float minConfidence
    ) {
        double cosA = Math.cos(angleRad);
        double sinA = Math.sin(angleRad);
        double scale = HAND_INPUT_SIZE / roiSize;
        double half = HAND_INPUT_SIZE * 0.5;

        double a = scale * cosA;
        double b = scale * sinA;
        double tx = half - a * centerX - b * centerY;
        double ty = half + b * centerX - a * centerY;

        cropMatrixValues[0] = (float) a;
        cropMatrixValues[1] = (float) b;
        cropMatrixValues[2] = (float) tx;
        cropMatrixValues[3] = (float) -b;
        cropMatrixValues[4] = (float) a;
        cropMatrixValues[5] = (float) ty;
        cropMatrixValues[6] = 0.0f;
        cropMatrixValues[7] = 0.0f;
        cropMatrixValues[8] = 1.0f;
        cropMatrix.setValues(cropMatrixValues);

        cropCanvas.drawColor(Color.BLACK);
        cropCanvas.drawBitmap(frameBitmap, cropMatrix, bilinearPaint);
        bitmapToNhwcFloat(cropBitmap, handPixels, handFloats);

        try (OnnxTensor handTensor = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(handFloats), handShape);
             OrtSession.Result res = handSession.run(Collections.singletonMap(handInputName, handTensor))) {

            OnnxTensor lmTensor = null;
            List<OnnxTensor> scalarTensors = new ArrayList<>(3);

            Iterator<Map.Entry<String, OnnxValue>> it = res.iterator();
            while (it.hasNext()) {
                Map.Entry<String, OnnxValue> entry = it.next();
                if (!(entry.getValue() instanceof OnnxTensor t)) {
                    continue;
                }
                int remaining = t.getFloatBuffer().remaining();
                if (remaining == HandLandmarks.LANDMARK_COUNT * 3 && lmTensor == null) {
                    lmTensor = t;
                } else if (remaining == 1) {
                    scalarTensors.add(t);
                }
            }

            if (lmTensor == null || scalarTensors.isEmpty()) {
                return null;
            }

            float confidence = scalarTensors.get(0).getFloatBuffer().get(0);
            if (confidence < minConfidence) {
                return null;
            }

            boolean rightHand = true;
            if (scalarTensors.size() >= 2) {
                rightHand = scalarTensors.get(1).getFloatBuffer().get(0) > 0.5f;
            }

            FloatBuffer lmBuf = lmTensor.getFloatBuffer();
            float[] xs = new float[HandLandmarks.LANDMARK_COUNT];
            float[] ys = new float[HandLandmarks.LANDMARK_COUNT];
            float[] zs = new float[HandLandmarks.LANDMARK_COUNT];

            double invScale = 1.0 / scale;
            float frameW = frameBitmap.getWidth();
            float frameH = frameBitmap.getHeight();

            for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
                double lx = lmBuf.get(i * 3) - half;
                double ly = lmBuf.get(i * 3 + 1) - half;
                double imgX = centerX + invScale * (cosA * lx - sinA * ly);
                double imgY = centerY + invScale * (sinA * lx + cosA * ly);

                xs[i] = clamp01((float) (imgX / frameW));
                ys[i] = clamp01((float) (imgY / frameH));
                zs[i] = lmBuf.get(i * 3 + 2) / HAND_INPUT_SIZE;
            }

            return new HandLandmarks(xs, ys, zs, confidence, rightHand);
        } catch (OrtException ex) {
            return null;
        }
    }

    private static void bitmapToNhwcFloat(Bitmap bmp, int[] pixels, float[] outFloats) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        final float inv255 = 1.0f / 255.0f;
        int n = w * h;
        int j = 0;
        for (int i = 0; i < n; i++) {
            int c = pixels[i];
            outFloats[j++] = ((c >> 16) & 0xFF) * inv255;
            outFloats[j++] = ((c >> 8) & 0xFF) * inv255;
            outFloats[j++] = (c & 0xFF) * inv255;
        }
    }

    public static float[][] generateBlazePalmAnchors() {
        List<float[]> list = new ArrayList<>(2016);
        appendAnchorGrid(list, 24, 2);
        appendAnchorGrid(list, 12, 6);
        return list.toArray(new float[0][]);
    }

    private static void appendAnchorGrid(List<float[]> out, int gridSize, int anchorsPerCell) {
        for (int y = 0; y < gridSize; y++) {
            for (int x = 0; x < gridSize; x++) {
                float cx = (x + 0.5f) / gridSize;
                float cy = (y + 0.5f) / gridSize;
                for (int k = 0; k < anchorsPerCell; k++) {
                    out.add(new float[]{cx, cy});
                }
            }
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        try (InputStream is = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private static float sigmoid(float x) {
        return (float) (1.0 / (1.0 + Math.exp(-Math.max(-50.0f, Math.min(50.0f, x)))));
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static float computeIou(PalmDetection a, PalmDetection b) {
        float ix1 = Math.max(a.x1, b.x1);
        float iy1 = Math.max(a.y1, b.y1);
        float ix2 = Math.min(a.x2, b.x2);
        float iy2 = Math.min(a.y2, b.y2);
        float inter = Math.max(0.0f, ix2 - ix1) * Math.max(0.0f, iy2 - iy1);
        float areaA = (a.x2 - a.x1) * (a.y2 - a.y1);
        float areaB = (b.x2 - b.x1) * (b.y2 - b.y1);
        float union = areaA + areaB - inter;
        return (union > 0.0f) ? (inter / union) : 0.0f;
    }

    private record PalmDetection(
            float score,
            float cx, float cy, float size,
            float kp0x, float kp0y, float kp2x, float kp2y,
            float x1, float y1, float x2, float y2
    ) {
    }
}
