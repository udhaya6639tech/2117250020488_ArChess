package com.archess.web;

import com.archess.engine.ChessBoard;
import com.archess.graphics.software.Projection3D;
import com.archess.graphics.software.SoftwareCamera;
import com.archess.graphics.software.SoftwareChessPieceRenderer;
import com.archess.graphics.software.SoftwareChessboardRenderer;
import org.teavm.jso.canvas.CanvasRenderingContext2D;
import org.teavm.jso.canvas.ImageData;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.typedarrays.Uint8ClampedArray;

import java.util.Arrays;
import java.util.Set;

/**
 * Pure Java 21 3D chessboard &amp; piece renderer for the browser, reusing
 * {@link Projection3D}, {@link SoftwareCamera}, {@link SoftwareChessboardRenderer},
 * and {@link SoftwareChessPieceRenderer} and blitting directly to an HTML5 Canvas.
 */
public class Web3DBoardView {

    private final HTMLCanvasElement canvas;
    private final CanvasRenderingContext2D ctx;

    private final SoftwareCamera camera = new SoftwareCamera();
    private final Projection3D projection = new Projection3D();
    private final SoftwareChessboardRenderer boardRenderer = new SoftwareChessboardRenderer();
    private final SoftwareChessPieceRenderer pieceRenderer = new SoftwareChessPieceRenderer();
    private final float[] basisScratch = new float[12];

    private int renderW = 0;
    private int renderH = 0;
    private int[] pixels = new int[0];
    private float[] zBuffer = new float[0];
    private ImageData imageData;
    private Uint8ClampedArray rgbaBytes;

    private ChessBoard boardSnapshot = new ChessBoard();
    private int selectedFile = -1;
    private int selectedRank = -1;
    private int hoverFile = -1;
    private int hoverRank = -1;
    private Set<String> legalCoords = Set.of();
    private boolean draggingPiece = false;
    private float dragWorldX = 0.0f;
    private float dragWorldZ = 0.0f;

    private boolean virtualCursorVisible = false;
    private float virtualCursorNormX = 0.5f;
    private float virtualCursorNormY = 0.5f;
    private boolean virtualPressed = false;
    private boolean dirty = true;
    private boolean autoPortraitZoomApplied = false;

    public Web3DBoardView(HTMLCanvasElement canvas) {
        this.canvas = canvas;
        this.ctx = BrowserInterop.getContext2D(canvas);
        // Start in an angled 3D perspective showcasing square thickness & 32 sculpted pieces
        setPerspectiveView();
    }

    public void setPerspectiveView() {
        resetCameraTo(0.0f, 56.0f, 12.6f);
    }

    public void setTopDownView() {
        resetCameraTo(0.0f, 90.0f, 13.5f);
    }

    private void resetCameraTo(float targetYaw, float targetPitch, float targetDist) {
        camera.orbit(targetYaw - camera.getYawDegrees(), targetPitch - camera.getPitchDegrees());
        camera.zoom(targetDist - camera.getDistance());
        markDirty();
    }

    public void orbit(float deltaYawDeg, float deltaPitchDeg) {
        camera.orbit(deltaYawDeg, deltaPitchDeg);
        markDirty();
    }

    public void zoom(float deltaDistance) {
        camera.zoom(deltaDistance);
        markDirty();
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void updateBoard(ChessBoard snapshot) {
        if (snapshot != null) {
            this.boardSnapshot = snapshot;
            this.dirty = true;
        }
    }

    public void setSelectionState(int selFile, int selRank, int hovFile, int hovRank,
                                  Set<String> legalCoords, boolean dragging, float dragX, float dragZ) {
        if (this.selectedFile != selFile || this.selectedRank != selRank
                || this.hoverFile != hovFile || this.hoverRank != hovRank
                || this.draggingPiece != dragging
                || Math.abs(this.dragWorldX - dragX) > 1e-3f
                || Math.abs(this.dragWorldZ - dragZ) > 1e-3f
                || !this.legalCoords.equals(legalCoords)) {
            this.selectedFile = selFile;
            this.selectedRank = selRank;
            this.hoverFile = hovFile;
            this.hoverRank = hovRank;
            this.legalCoords = legalCoords;
            this.draggingPiece = dragging;
            this.dragWorldX = dragX;
            this.dragWorldZ = dragZ;
            this.dirty = true;
        }
    }

    public void setVirtualCursor(boolean visible, float normX, float normY, boolean pressed) {
        if (this.virtualCursorVisible != visible
                || this.virtualPressed != pressed
                || Math.abs(this.virtualCursorNormX - normX) > 1e-4f
                || Math.abs(this.virtualCursorNormY - normY) > 1e-4f) {
            this.virtualCursorVisible = visible;
            this.virtualCursorNormX = normX;
            this.virtualCursorNormY = normY;
            this.virtualPressed = pressed;
            this.dirty = true;
        }
    }

    public float[] mapScreenToBoard(float normX, float normY) {
        float[] hit = camera.screenToBoardPlane(normX, normY, Math.max(1, renderW), Math.max(1, renderH));
        if (hit == null) {
            return null;
        }
        float wx = hit[0];
        float wz = hit[1];
        int file = Math.max(0, Math.min(7, (int) Math.floor(wx + 4.0f)));
        int rank = Math.max(0, Math.min(7, (int) Math.floor(4.0f - wz)));
        return new float[]{file, rank, wx, wz};
    }

    public void renderIfNeeded(int cssWidth, int cssHeight) {
        // Cap internal software raster resolution for crisp 60fps performance on laptop & mobile
        int targetW = Math.max(320, Math.min(820, (int) Math.round(cssWidth * 0.85)));
        int targetH = Math.max(240, Math.min(680, (int) Math.round(cssHeight * 0.85)));

        if (targetW != renderW || targetH != renderH) {
            renderW = targetW;
            renderH = targetH;
            canvas.setWidth(renderW);
            canvas.setHeight(renderH);
            int len = renderW * renderH;
            pixels = new int[len];
            zBuffer = new float[len];
            imageData = BrowserInterop.createImageData(ctx, renderW, renderH);
            rgbaBytes = BrowserInterop.imageDataBytes(imageData);
            if (renderW < renderH && !autoPortraitZoomApplied) {
                camera.zoom(16.8f - camera.getDistance());
                autoPortraitZoomApplied = true;
            }
            dirty = true;
        }

        if (!dirty) {
            return;
        }
        dirty = false;

        // Deep navy gradient backdrop
        for (int y = 0; y < renderH; y++) {
            float t = (float) y / Math.max(1, renderH - 1);
            int r = (int) (9 + t * 8);
            int g = (int) (13 + t * 12);
            int b = (int) (24 + t * 20);
            int bg = 0xFF000000 | (r << 16) | (g << 8) | b;
            int rowStart = y * renderW;
            Arrays.fill(pixels, rowStart, rowStart + renderW, bg);
        }
        Arrays.fill(zBuffer, Float.POSITIVE_INFINITY);

        camera.copyBasis(basisScratch);

        boardRenderer.render(
                projection, basisScratch, renderW, renderH, pixels, zBuffer,
                selectedFile, selectedRank, hoverFile, hoverRank, legalCoords, 255
        );

        pieceRenderer.render(
                projection, boardSnapshot, basisScratch, renderW, renderH, pixels, zBuffer,
                selectedFile, selectedRank, draggingPiece, dragWorldX, dragWorldZ
        );

        // Blit ARGB int[] -> RGBA Uint8ClampedArray
        int count = renderW * renderH;
        for (int i = 0, j = 0; i < count; i++, j += 4) {
            int argb = pixels[i];
            rgbaBytes.set(j, (argb >> 16) & 0xFF);
            rgbaBytes.set(j + 1, (argb >> 8) & 0xFF);
            rgbaBytes.set(j + 2, argb & 0xFF);
            rgbaBytes.set(j + 3, 255);
        }
        ctx.putImageData(imageData, 0, 0);

        if (virtualCursorVisible) {
            drawVirtualCursor(virtualCursorNormX * renderW, virtualCursorNormY * renderH, virtualPressed);
        }
    }

    private void drawVirtualCursor(double cx, double cy, boolean pressed) {
        ctx.save();
        ctx.translate(cx, cy);

        // Drop shadow
        ctx.setFillStyle("rgba(0,0,0,0.45)");
        ctx.beginPath();
        ctx.moveTo(2, 2);
        ctx.lineTo(2, 21);
        ctx.lineTo(7, 17);
        ctx.lineTo(10, 24);
        ctx.lineTo(13, 22);
        ctx.lineTo(10, 15);
        ctx.lineTo(16, 15);
        ctx.closePath();
        ctx.fill();

        // Arrow cursor
        ctx.setFillStyle(pressed ? "#bae6fd" : "#ffffff");
        ctx.setStrokeStyle("#090d18");
        ctx.setLineWidth(2.0);
        ctx.beginPath();
        ctx.moveTo(0, 0);
        ctx.lineTo(0, 19);
        ctx.lineTo(5, 15);
        ctx.lineTo(8, 22);
        ctx.lineTo(11, 20);
        ctx.lineTo(8, 13);
        ctx.lineTo(14, 13);
        ctx.closePath();
        ctx.fill();
        ctx.stroke();

        // Pinch ring indicator
        if (pressed) {
            ctx.setStrokeStyle("#38bdf8");
            ctx.setLineWidth(2.0);
            ctx.beginPath();
            ctx.arc(0, 0, 11, 0, Math.PI * 2);
            ctx.stroke();
        }
        ctx.restore();
    }
}
