package com.archess.handtracking;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

/**
 * OpenCV DNN hand detector and 21-landmark estimator using official Apache-2.0
 * OpenCV Zoo ONNX models:
 * <ul>
 *   <li>{@code palm_detection_mediapipe_2023feb.onnx} (BlazePalm 192x192)</li>
 *   <li>{@code handpose_estimation_mediapipe_2023feb.onnx} (21-keypoint 224x224)</li>
 * </ul>
 */
public class HandDetector {

    private static final String PALM_MODEL_RESOURCE = "/models/palm_detection_mediapipe_2023feb.onnx";
    private static final String HAND_MODEL_RESOURCE = "/models/handpose_estimation_mediapipe_2023feb.onnx";

    private static final int PALM_INPUT_SIZE = 192;
    private static final int HAND_INPUT_SIZE = 224;
    private static final int MAX_HANDS = 2;
    private static final float PALM_SCORE_THRESHOLD = 0.45f;
    private static final float PALM_NMS_IOU_THRESHOLD = 0.30f;
    private static final float HAND_CONFIDENCE_THRESHOLD = 0.40f;

    private final Net palmNet;
    private final Net handNet;
    private final List<String> palmOutNames;
    private final List<String> handOutNames;
    private final float[][] anchors;

    // Preallocated scratch matrices to eliminate per-frame native and heap allocations
    private final Mat letterboxMat = new Mat(PALM_INPUT_SIZE, PALM_INPUT_SIZE, CvType.CV_8UC3, new Scalar(0, 0, 0));
    private final Mat resizedMat = new Mat();
    private final Mat palmRgbMat = new Mat();
    private final Mat palmFloatMat = new Mat();
    private final Mat warpMat = new Mat(2, 3, CvType.CV_64F);
    private final Mat cropMat = new Mat();
    private final Mat handRgbMat = new Mat();
    private final Mat handFloatMat = new Mat();

    public HandDetector() throws IOException {
        this.palmNet = loadOnnxFromResource(PALM_MODEL_RESOURCE, "src/main/resources/models/palm_detection_mediapipe_2023feb.onnx");
        this.handNet = loadOnnxFromResource(HAND_MODEL_RESOURCE, "src/main/resources/models/handpose_estimation_mediapipe_2023feb.onnx");

        this.palmNet.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        this.palmNet.setPreferableTarget(Dnn.DNN_TARGET_CPU);
        this.handNet.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        this.handNet.setPreferableTarget(Dnn.DNN_TARGET_CPU);

        this.palmOutNames = palmNet.getUnconnectedOutLayersNames();
        this.handOutNames = handNet.getUnconnectedOutLayersNames();
        this.anchors = generateBlazePalmAnchors();
    }

    private static Net loadOnnxFromResource(String resourcePath, String fallbackFile) throws IOException {
        byte[] bytes;
        try (InputStream is = HandDetector.class.getResourceAsStream(resourcePath)) {
            if (is != null) {
                bytes = is.readAllBytes();
            } else {
                Path p = Path.of(fallbackFile);
                if (!Files.exists(p)) {
                    throw new IOException("Missing ONNX model resource: " + resourcePath);
                }
                bytes = Files.readAllBytes(p);
            }
        }
        MatOfByte buffer = new MatOfByte(bytes);
        try {
            Net net = Dnn.readNetFromONNX(buffer);
            if (net.empty()) {
                throw new IOException("OpenCV failed to load ONNX model: " + resourcePath);
            }
            return net;
        } finally {
            buffer.release();
        }
    }

    /**
     * Releases preallocated scratch OpenCV matrices.
     */
    public synchronized void close() {
        letterboxMat.release();
        resizedMat.release();
        palmRgbMat.release();
        palmFloatMat.release();
        warpMat.release();
        cropMat.release();
        handRgbMat.release();
        handFloatMat.release();
    }

    /**
     * Detects up to two hands and estimates 21 normalized landmarks per hand.
     *
     * @param bgrFrame input webcam frame in BGR format
     * @return list of detected {@link HandLandmarks} (0..2 hands)
     */
    public synchronized List<HandLandmarks> detect(Mat bgrFrame) {
        if (bgrFrame == null || bgrFrame.empty()) {
            return List.of();
        }

        int frameW = bgrFrame.cols();
        int frameH = bgrFrame.rows();

        // Letterbox into 192x192 square preserving aspect ratio
        float scale = Math.min((float) PALM_INPUT_SIZE / frameW, (float) PALM_INPUT_SIZE / frameH);
        int scaledW = Math.max(1, Math.round(frameW * scale));
        int scaledH = Math.max(1, Math.round(frameH * scale));
        int padX = (PALM_INPUT_SIZE - scaledW) / 2;
        int padY = (PALM_INPUT_SIZE - scaledH) / 2;

        letterboxMat.setTo(new Scalar(0, 0, 0));
        Mat palmBlob = null;
        List<Mat> palmOuts = new ArrayList<>(2);

        try {
            Imgproc.resize(bgrFrame, resizedMat, new Size(scaledW, scaledH));
            Mat roi = letterboxMat.submat(padY, padY + scaledH, padX, padX + scaledW);
            resizedMat.copyTo(roi);
            roi.release();

            palmBlob = toNhwcFloatBlob(letterboxMat, palmRgbMat, palmFloatMat, PALM_INPUT_SIZE, PALM_INPUT_SIZE);
            palmNet.setInput(palmBlob);
            palmNet.forward(palmOuts, palmOutNames);

            List<PalmDetection> palms = decodePalms(palmOuts, frameW, frameH, scale, padX, padY);
            if (palms.isEmpty()) {
                return List.of();
            }

            List<HandLandmarks> results = new ArrayList<>(palms.size());
            for (PalmDetection palm : palms) {
                HandLandmarks landmarks = estimateLandmarks(bgrFrame, palm);
                if (landmarks != null) {
                    results.add(landmarks);
                }
            }
            return results;
        } finally {
            for (Mat m : palmOuts) {
                m.release();
            }
            if (palmBlob != null) {
                palmBlob.release();
            }
        }
    }

    private List<PalmDetection> decodePalms(
            List<Mat> outs,
            int frameW,
            int frameH,
            float scale,
            int padX,
            int padY
    ) {
        if (outs.size() < 2) {
            return List.of();
        }
        Mat boxMat = outs.get(0);
        Mat scoreMat = outs.get(1);
        if (boxMat.size(2) == 1 && scoreMat.size(2) == 18) {
            Mat tmp = boxMat;
            boxMat = scoreMat;
            scoreMat = tmp;
        }

        int numAnchors = Math.min(anchors.length, scoreMat.size(1));
        float[] rawScores = new float[numAnchors];
        float[] rawBoxes = new float[numAnchors * 18];
        scoreMat.get(new int[]{0, 0, 0}, rawScores);
        boxMat.get(new int[]{0, 0, 0}, rawBoxes);

        List<PalmDetection> candidates = new ArrayList<>();
        for (int i = 0; i < numAnchors; i++) {
            float score = sigmoid(rawScores[i]);
            if (score < PALM_SCORE_THRESHOLD) {
                continue;
            }
            int base = i * 18;
            float ax = anchors[i][0] * PALM_INPUT_SIZE;
            float ay = anchors[i][1] * PALM_INPUT_SIZE;

            float cx = (ax + rawBoxes[base] - padX) / scale;
            float cy = (ay + rawBoxes[base + 1] - padY) / scale;
            float bw = rawBoxes[base + 2] / scale;
            float bh = rawBoxes[base + 3] / scale;

            // Keypoint 0 = wrist center, Keypoint 2 = middle finger MCP
            float kp0x = (ax + rawBoxes[base + 4] - padX) / scale;
            float kp0y = (ay + rawBoxes[base + 5] - padY) / scale;
            float kp2x = (ax + rawBoxes[base + 8] - padX) / scale;
            float kp2y = (ay + rawBoxes[base + 9] - padY) / scale;

            float x1 = Math.max(0.0f, cx - bw * 0.5f);
            float y1 = Math.max(0.0f, cy - bh * 0.5f);
            float x2 = Math.min(frameW, cx + bw * 0.5f);
            float y2 = Math.min(frameH, cy + bh * 0.5f);
            if (x2 <= x1 || y2 <= y1) {
                continue;
            }
            candidates.add(new PalmDetection(score, cx, cy, Math.max(bw, bh), kp0x, kp0y, kp2x, kp2y, x1, y1, x2, y2));
        }

        if (candidates.isEmpty()) {
            return List.of();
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

    private HandLandmarks estimateLandmarks(Mat bgrFrame, PalmDetection palm) {
        // Compute palm orientation angle so fingers point upward in the 224x224 crop
        double dx = palm.kp2x - palm.kp0x;
        double dy = palm.kp2y - palm.kp0y;
        double angleRad = Math.atan2(dy, dx) + Math.PI * 0.5;
        double cosA = Math.cos(angleRad);
        double sinA = Math.sin(angleRad);

        // Shift ROI center slightly toward fingers and scale to cover full hand
        double roiSize = Math.max(64.0, palm.size * 2.75);
        double shiftY = -0.42 * palm.size;
        double centerX = palm.cx - shiftY * sinA;
        double centerY = palm.cy + shiftY * cosA;

        // Affine matrix mapping crop (224x224) -> frame, and frame -> crop
        double scale = HAND_INPUT_SIZE / roiSize;
        double half = HAND_INPUT_SIZE * 0.5;

        double a = scale * cosA;
        double b = scale * sinA;
        double tx = half - a * centerX - b * centerY;
        double ty = half + b * centerX - a * centerY;
        warpMat.put(0, 0, a, b, tx, -b, a, ty);

        Mat handBlob = null;
        List<Mat> handOuts = new ArrayList<>(4);

        try {
            Imgproc.warpAffine(bgrFrame, cropMat, warpMat, new Size(HAND_INPUT_SIZE, HAND_INPUT_SIZE),
                    Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, new Scalar(0, 0, 0));

            handBlob = toNhwcFloatBlob(cropMat, handRgbMat, handFloatMat, HAND_INPUT_SIZE, HAND_INPUT_SIZE);
            handNet.setInput(handBlob);
            handNet.forward(handOuts, handOutNames);

            if (handOuts.size() < 3) {
                return null;
            }
            float[] confArr = new float[1];
            handOuts.get(1).get(0, 0, confArr);
            float confidence = confArr[0];
            if (confidence < HAND_CONFIDENCE_THRESHOLD) {
                return null;
            }

            float[] handedArr = new float[1];
            handOuts.get(2).get(0, 0, handedArr);
            boolean rightHand = handedArr[0] > 0.5f;

            float[] rawLm = new float[HandLandmarks.LANDMARK_COUNT * 3];
            handOuts.get(0).get(0, 0, rawLm);

            float[] xs = new float[HandLandmarks.LANDMARK_COUNT];
            float[] ys = new float[HandLandmarks.LANDMARK_COUNT];
            float[] zs = new float[HandLandmarks.LANDMARK_COUNT];

            double invScale = 1.0 / scale;
            float frameW = bgrFrame.cols();
            float frameH = bgrFrame.rows();

            for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
                double lx = rawLm[i * 3] - half;
                double ly = rawLm[i * 3 + 1] - half;
                double imgX = centerX + invScale * (cosA * lx - sinA * ly);
                double imgY = centerY + invScale * (sinA * lx + cosA * ly);

                xs[i] = clamp01((float) (imgX / frameW));
                ys[i] = clamp01((float) (imgY / frameH));
                zs[i] = rawLm[i * 3 + 2] / HAND_INPUT_SIZE;
            }

            return new HandLandmarks(xs, ys, zs, confidence, rightHand);
        } finally {
            for (Mat m : handOuts) {
                m.release();
            }
            if (handBlob != null) {
                handBlob.release();
            }
        }
    }

    private static Mat toNhwcFloatBlob(Mat bgr, Mat rgbScratch, Mat floatScratch, int width, int height) {
        Imgproc.cvtColor(bgr, rgbScratch, Imgproc.COLOR_BGR2RGB);
        rgbScratch.convertTo(floatScratch, CvType.CV_32FC3, 1.0 / 255.0);
        return floatScratch.reshape(1, new int[]{1, height, width, 3});
    }

    private static float[][] generateBlazePalmAnchors() {
        List<float[]> list = new ArrayList<>(2016);
        // Layer 0: stride 8 -> 24x24, 2 anchors per cell (1152)
        appendAnchorGrid(list, 24, 2);
        // Layer 1: stride 16 -> 12x12, 6 anchors per cell (864)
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
