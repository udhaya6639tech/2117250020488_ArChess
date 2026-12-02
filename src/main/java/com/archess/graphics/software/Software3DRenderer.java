package com.archess.graphics.software;

import com.archess.engine.ChessBoard;
import com.archess.engine.ChessMove;
import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.HandTrackingResult;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/**
 * Pure Java 21 software 3D renderer displaying a perspective 3D chessboard,
 * all 32 sculpted 3D pieces, Z-buffered Blinn-Phong lighting, soft shadows,
 * finger-controlled virtual mouse arrow cursor, and physical laptop mouse controls.
 */
public class Software3DRenderer extends JPanel {

    public interface PointerListener {
        void onPointerMove(float normX, float normY);

        void onPointerLeftDown(float normX, float normY);

        void onPointerLeftDrag(float normX, float normY);

        void onPointerLeftUp(float normX, float normY);
    }

    private static final long serialVersionUID = 1L;
    public static final String MODE_STATUS_TEXT = "3D Chessboard – Finger Virtual Mouse & Physical Mouse";

    private static final Color BG_NAVY = new Color(9, 13, 24);
    private static final Color STATUS_CYAN = new Color(56, 189, 248);
    private static final Color CURSOR_OUTLINE = new Color(9, 13, 24);
    private static final Color CURSOR_SHADOW = new Color(0, 0, 0, 115);
    private static final Color CURSOR_FILL_IDLE = Color.WHITE;
    private static final Color CURSOR_FILL_PRESSED = new Color(186, 230, 253);
    private static final BasicStroke CURSOR_OUTLINE_STROKE =
            new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    // Classic mouse arrow shape anchored with tip at (0, 0)
    private static final int[] ARROW_X = {0, 0, 5, 8, 11, 8, 14};
    private static final int[] ARROW_Y = {0, 19, 15, 22, 20, 13, 13};

    private final SoftwareCamera camera = new SoftwareCamera();
    private final Projection3D projection = new Projection3D();
    private final SoftwareChessboardRenderer boardRenderer = new SoftwareChessboardRenderer();
    private final SoftwareChessPieceRenderer pieceRenderer = new SoftwareChessPieceRenderer();
    private final float[] basisScratch = new float[12];
    private final Polygon cursorPoly = new Polygon();
    private final Polygon cursorShadowPoly = new Polygon();

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final RenderCanvas renderCanvas = new RenderCanvas();
    private final java.util.concurrent.atomic.AtomicBoolean canvasRepaintPending = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final JLabel modeStatusLabel;

    private volatile PointerListener pointerListener;
    private volatile ChessBoard boardSnapshot = new ChessBoard();
    private volatile HandTrackingResult trackingResult = HandTrackingResult.notDetected();

    private volatile boolean cameraViewVisible = false;
    private volatile BufferedImage cameraPreviewFrame;
    private volatile int pipX = -1;
    private volatile int pipY = 12;
    private static final int PIP_WIDTH = 188;
    private static final int PIP_HEIGHT = 141;
    private static final int PIP_HEADER_HEIGHT = 20;
    private static final Font PIP_FONT = new Font("Segoe UI", Font.BOLD, 10);
    private boolean draggingPip = false;
    private int pipDragOffsetX;
    private int pipDragOffsetY;

    private volatile boolean virtualCursorVisible = false;
    private volatile float virtualCursorNormX = 0.5f;
    private volatile float virtualCursorNormY = 0.5f;
    private volatile boolean virtualLeftButtonDown = false;

    private volatile int selectedFile = -1;
    private volatile int selectedRank = -1;
    private volatile int hoverFile = -1;
    private volatile int hoverRank = -1;
    private volatile Set<String> legalCoordinates = Set.of();
    private volatile boolean draggingPiece = false;
    private volatile float dragWorldX = 0.0f;
    private volatile float dragWorldZ = 0.0f;

    private volatile float renderScale = 0.85f;
    private volatile int targetFps = 60;
    private volatile boolean sceneDirty = true;
    private volatile boolean backdropDirty = true;
    private int cachedSceneW = 0;
    private int cachedSceneH = 0;
    private volatile BufferedImage presentedFrame;
    private volatile BufferedImage presentedComposite;
    private volatile double cursorUpdateFps = 0.0;
    private long lastCursorUpdateNs = 0L;

    private BufferedImage frontBuffer;
    private int[] frontPixels;
    private BufferedImage workBuffer;
    private int[] workPixels;
    private float[] zBuffer;
    private BufferedImage compositeWorkBuffer;
    private BufferedImage compositeFrontBuffer;

    private Thread renderThread;
    private int lastMouseX;
    private int lastMouseY;
    private volatile double renderFps = 0.0;
    private long lastRenderTimeNs = 0L;

    public Software3DRenderer() {
        setLayout(new BorderLayout());
        setBackground(BG_NAVY);
        setOpaque(true);
        setPreferredSize(new Dimension(760, 480));
        setMinimumSize(new Dimension(360, 280));

        this.modeStatusLabel = new JLabel(MODE_STATUS_TEXT, SwingConstants.CENTER);
        this.modeStatusLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        this.modeStatusLabel.setForeground(STATUS_CYAN);
        this.modeStatusLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 5, 8));

        renderCanvas.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
        installMouseControls();

        add(renderCanvas, BorderLayout.CENTER);
        add(modeStatusLabel, BorderLayout.SOUTH);
    }

    public void setPointerListener(PointerListener listener) {
        this.pointerListener = listener;
    }

    public JPanel getRenderCanvas() {
        return renderCanvas;
    }

    private void installMouseControls() {
        renderCanvas.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (SwingUtilities.isLeftMouseButton(e)) {
                    if (isPointInPip(e.getX(), e.getY())) {
                        draggingPip = true;
                        int px = resolvePipX(Math.max(1, renderCanvas.getWidth()));
                        int py = resolvePipY(Math.max(1, renderCanvas.getHeight()));
                        pipDragOffsetX = e.getX() - px;
                        pipDragOffsetY = e.getY() - py;
                        return;
                    }
                    draggingPip = false;
                    PointerListener pl = pointerListener;
                    if (pl != null) {
                        pl.onPointerLeftDown(toNormX(e.getX()), toNormY(e.getY()));
                    }
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    if (draggingPip) {
                        draggingPip = false;
                        return;
                    }
                    PointerListener pl = pointerListener;
                    if (pl != null) {
                        pl.onPointerLeftUp(toNormX(e.getX()), toNormY(e.getY()));
                    }
                }
            }
        });
        renderCanvas.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                PointerListener pl = pointerListener;
                if (pl != null && !isPointInPip(e.getX(), e.getY())) {
                    pl.onPointerMove(toNormX(e.getX()), toNormY(e.getY()));
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (draggingPip) {
                    int cw = Math.max(1, renderCanvas.getWidth());
                    int ch = Math.max(1, renderCanvas.getHeight());
                    pipX = Math.max(8, Math.min(cw - PIP_WIDTH - 8, e.getX() - pipDragOffsetX));
                    pipY = Math.max(8, Math.min(ch - PIP_HEIGHT - PIP_HEADER_HEIGHT - 8, e.getY() - pipDragOffsetY));
                    requestCanvasRepaint();
                    return;
                }
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (SwingUtilities.isLeftMouseButton(e) && draggingPiece) {
                    PointerListener pl = pointerListener;
                    if (pl != null) {
                        pl.onPointerLeftDrag(toNormX(e.getX()), toNormY(e.getY()));
                    }
                } else {
                    camera.orbit(-dx * 0.45f, dy * 0.35f);
                    sceneDirty = true;
                    backdropDirty = true;
                    requestCanvasRepaint();
                }
            }
        });
        renderCanvas.addMouseWheelListener((MouseWheelEvent e) -> {
            camera.zoom((float) (e.getPreciseWheelRotation() * 0.9));
            sceneDirty = true;
            backdropDirty = true;
            requestCanvasRepaint();
        });
    }

    private float toNormX(int x) {
        int w = Math.max(1, renderCanvas.getWidth());
        return Math.max(0.0f, Math.min(1.0f, (float) x / w));
    }

    private float toNormY(int y) {
        int h = Math.max(1, renderCanvas.getHeight());
        return Math.max(0.0f, Math.min(1.0f, (float) y / h));
    }

    public synchronized void startRenderLoop() {
        if (running.get() || (renderThread != null && renderThread.isAlive())) {
            return;
        }
        running.set(true);
        renderThread = new Thread(this::runLoop, "ARChess-Software3DRender");
        renderThread.setDaemon(true);
        renderThread.start();
    }

    public void shutdown() {
        Thread toStop;
        synchronized (this) {
            running.set(false);
            toStop = renderThread;
            renderThread = null;
        }
        if (toStop != null && toStop != Thread.currentThread()) {
            toStop.interrupt();
            LockSupport.unpark(toStop);
            try {
                toStop.join(500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        renderFps = 0.0;
        avgRenderMs = 0.0;
        lastRenderTimeNs = 0L;
    }

    public void setRenderScale(float scale) {
        this.renderScale = Math.max(0.4f, Math.min(1.0f, scale));
    }

    public void setTargetFps(int fps) {
        this.targetFps = Math.max(15, Math.min(60, fps));
    }

    public void setShowHandLandmarks(boolean show) {
        // Landmark visualizations intentionally removed; only normal virtual mouse arrow cursor is displayed
    }

    public boolean isShowHandLandmarks() {
        return false;
    }

    public void setShowLandmarkNumbers(boolean showNumbers) {
        // Landmark numbers intentionally disabled
    }

    public boolean isShowLandmarkNumbers() {
        return false;
    }

    public void requestCanvasRepaint() {
        if (canvasRepaintPending.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                canvasRepaintPending.set(false);
                renderCanvas.repaint();
            });
        }
    }

    public void updateBoardSnapshot(ChessBoard snapshot) {
        if (snapshot != null) {
            this.boardSnapshot = snapshot;
            this.sceneDirty = true;
            this.backdropDirty = true;
            wakeRenderThread();
        }
    }

    public void setCameraViewVisible(boolean visible) {
        this.cameraViewVisible = visible;
        if (!visible) {
            this.cameraPreviewFrame = null;
        }
        this.backdropDirty = true;
        wakeRenderThread();
        requestCanvasRepaint();
    }

    public boolean isCameraViewVisible() {
        return cameraViewVisible;
    }

    public void updateCameraFrame(BufferedImage frame) {
        if (cameraViewVisible) {
            this.cameraPreviewFrame = frame;
            this.backdropDirty = true;
        } else {
            this.cameraPreviewFrame = null;
        }
    }

    public BufferedImage getCameraFrame() {
        return cameraViewVisible ? cameraPreviewFrame : null;
    }

    public void clearCameraOverlay() {
        this.cameraPreviewFrame = null;
        this.trackingResult = HandTrackingResult.notDetected();
        this.virtualCursorVisible = false;
        this.virtualLeftButtonDown = false;
        this.draggingPiece = false;
        this.hoverFile = -1;
        this.hoverRank = -1;
        this.cursorUpdateFps = 0.0;
        this.lastCursorUpdateNs = 0L;
        this.sceneDirty = true;
        this.backdropDirty = true;
        requestCanvasRepaint();
    }

    public void updateVirtualCursor(boolean visible, float normX, float normY, boolean leftButtonDown) {
        long now = System.nanoTime();
        if (visible && lastCursorUpdateNs > 0L) {
            long dt = now - lastCursorUpdateNs;
            if (dt > 0L) {
                double instFps = 1_000_000_000.0 / dt;
                cursorUpdateFps = (cursorUpdateFps == 0.0) ? instFps : (cursorUpdateFps * 0.85 + instFps * 0.15);
            }
        }
        lastCursorUpdateNs = visible ? now : 0L;
        if (!visible) {
            cursorUpdateFps = 0.0;
        }
        this.virtualCursorVisible = visible;
        this.virtualCursorNormX = Math.max(0.0f, Math.min(1.0f, normX));
        this.virtualCursorNormY = Math.max(0.0f, Math.min(1.0f, normY));
        this.virtualLeftButtonDown = leftButtonDown;
        // Direct lightweight EDT cursor repaint without blocking on 3D or webcam PiP
        if (SwingUtilities.isEventDispatchThread()) {
            renderCanvas.repaint();
        } else {
            requestCanvasRepaint();
        }
    }

    public double getCursorUpdateFps() {
        return cursorUpdateFps;
    }

    public boolean isVirtualCursorVisible() {
        return virtualCursorVisible;
    }

    public float getVirtualCursorNormX() {
        return virtualCursorNormX;
    }

    public float getVirtualCursorNormY() {
        return virtualCursorNormY;
    }

    public boolean isVirtualLeftButtonDown() {
        return virtualLeftButtonDown;
    }

    public void setHoverSquare(int file, int rank) {
        if (this.hoverFile != file || this.hoverRank != rank) {
            this.hoverFile = file;
            this.hoverRank = rank;
            this.sceneDirty = true;
            this.backdropDirty = true;
            wakeRenderThread();
        }
    }

    public void updateTracking(HandTrackingResult result) {
        if (result != null) {
            this.trackingResult = result;
        }
    }

    public void setInteractionState(
            int selectedFile,
            int selectedRank,
            List<ChessMove> legalMoves,
            boolean dragging,
            float dragWorldX,
            float dragWorldZ
    ) {
        this.selectedFile = selectedFile;
        this.selectedRank = selectedRank;
        this.draggingPiece = dragging;
        this.dragWorldX = dragWorldX;
        this.dragWorldZ = dragWorldZ;
        if (legalMoves == null || legalMoves.isEmpty()) {
            this.legalCoordinates = Set.of();
        } else {
            Set<String> coords = new HashSet<>(legalMoves.size());
            for (ChessMove m : legalMoves) {
                coords.add(m.getToCoordinate());
            }
            this.legalCoordinates = coords;
        }
        this.sceneDirty = true;
        this.backdropDirty = true;
        wakeRenderThread();
    }

    private void wakeRenderThread() {
        Thread rt = this.renderThread;
        if (rt != null) {
            LockSupport.unpark(rt);
        }
    }

    /**
     * Maps normalized canvas coordinates (normX, normY in [0, 1]) directly onto the
     * 3D chessboard plane using {@link SoftwareCamera#screenToBoardPlane}.
     */
    public float[] mapScreenToBoard(float normX, float normY) {
        int w = renderCanvas.getWidth();
        int h = renderCanvas.getHeight();
        if (w <= 1 || h <= 1) {
            w = getWidth();
            h = getHeight();
        }
        if (w <= 1 || h <= 1) {
            w = 800;
            h = 600;
        }
        float clampedX = Math.max(0.0f, Math.min(1.0f, normX));
        float clampedY = Math.max(0.0f, Math.min(1.0f, normY));
        float[] hit = camera.screenToBoardPlane(clampedX, clampedY, w, h);
        if (hit == null) {
            int f = Math.max(0, Math.min(7, (int) Math.floor(clampedX * 8.0f)));
            int r = Math.max(0, Math.min(7, 7 - (int) Math.floor(clampedY * 8.0f)));
            return new float[]{f, r, f - 3.5f, 3.5f - r};
        }
        float wx = Math.max(-3.99f, Math.min(3.99f, hit[0]));
        float wz = Math.max(-3.99f, Math.min(3.99f, hit[1]));
        int fileIdx = Math.max(0, Math.min(7, (int) Math.floor(wx + 4.0f)));
        int rankIdx = Math.max(0, Math.min(7, (int) Math.floor(4.0f - wz)));
        return new float[]{fileIdx, rankIdx, wx, wz};
    }

    /**
     * Alias delegating to {@link #mapScreenToBoard(float, float)}.
     */
    public float[] mapFingertipToBoard(float normX, float normY) {
        return mapScreenToBoard(normX, normY);
    }

    public SoftwareCamera getCamera() {
        return camera;
    }

    public JLabel getModeStatusLabel() {
        return modeStatusLabel;
    }

    public boolean isRenderLoopRunning() {
        return running.get();
    }

    public int getPieceCount() {
        int count = 0;
        ChessBoard b = boardSnapshot;
        for (int f = 0; f < ChessBoard.SIZE; f++) {
            for (int r = 0; r < ChessBoard.SIZE; r++) {
                if (b.getPiece(f, r) != null) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Renders one complete 3D frame into a reusable {@link BufferedImage}.
     * Package-private/public so automated tests can also render synchronously if needed.
     */
    public synchronized BufferedImage renderSingleFrame(int targetWidth, int targetHeight) {
        int rw = Math.max(160, Math.round(targetWidth * renderScale));
        int rh = Math.max(120, Math.round(targetHeight * renderScale));
        ensureWorkBuffers(rw, rh);

        Arrays.fill(workPixels, 0xFF090D18);
        Arrays.fill(zBuffer, Float.MAX_VALUE);

        camera.copyBasis(basisScratch);
        int boardAlpha = 255;

        boardRenderer.render(
                projection, basisScratch, rw, rh, workPixels, zBuffer,
                selectedFile, selectedRank, hoverFile, hoverRank, legalCoordinates, boardAlpha
        );
        pieceRenderer.render(
                projection, boardSnapshot, basisScratch, rw, rh, workPixels, zBuffer,
                selectedFile, selectedRank, draggingPiece, dragWorldX, dragWorldZ
        );

        // Swap back/front buffers so Swing EDT never reads a buffer being cleared/drawn
        BufferedImage completed = workBuffer;
        int[] completedPixels = workPixels;
        workBuffer = frontBuffer;
        workPixels = frontPixels;
        frontBuffer = completed;
        frontPixels = completedPixels;
        return completed;
    }

    private volatile double avgRenderMs = 0.0;

    /**
     * Returns the rolling measured software 3D rendering frame rate in FPS.
     *
     * @return render FPS, or 0.0 if not running
     */
    public double getRenderFps() {
        return renderFps;
    }

    public double getAvgRenderMs() {
        return avgRenderMs;
    }

    private void runLoop() {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            long frameStart = System.nanoTime();
            int w = renderCanvas.getWidth();
            int h = renderCanvas.getHeight();
            if (isShowing() && w > 0 && h > 0) {
                boolean needRender = backdropDirty || sceneDirty
                        || presentedComposite == null || w != cachedSceneW || h != cachedSceneH;
                if (needRender) {
                    presentedComposite = renderBackdropComposite(w, h);
                    backdropDirty = false;
                    long now = System.nanoTime();
                    double renderMs = (now - frameStart) / 1_000_000.0;
                    avgRenderMs = (avgRenderMs == 0.0) ? renderMs : (avgRenderMs * 0.9 + renderMs * 0.1);
                    if (lastRenderTimeNs > 0) {
                        long dtNs = now - lastRenderTimeNs;
                        if (dtNs > 0) {
                            double instantFps = 1_000_000_000.0 / dtNs;
                            renderFps = (renderFps == 0.0) ? instantFps : (renderFps * 0.9 + instantFps * 0.1);
                        }
                    }
                    lastRenderTimeNs = now;
                    requestCanvasRepaint();
                }
            }

            long frameMs = 1000L / targetFps;
            long elapsedMs = (System.nanoTime() - frameStart) / 1_000_000L;
            long sleepMs = Math.max(2L, frameMs - elapsedMs);
            LockSupport.parkNanos(sleepMs * 1_000_000L);
        }
    }

    private synchronized BufferedImage getOrRenderSceneFrame(int w, int h) {
        if (!sceneDirty && presentedFrame != null && w == cachedSceneW && h == cachedSceneH) {
            return presentedFrame;
        }
        BufferedImage frame3d = renderSingleFrame(w, h);
        this.presentedFrame = frame3d;
        this.cachedSceneW = w;
        this.cachedSceneH = h;
        this.sceneDirty = false;
        return frame3d;
    }

    /**
     * Composites cached/fresh 3D board + optional PiP camera preview (cursor drawn live on EDT).
     */
    private synchronized BufferedImage renderBackdropComposite(int w, int h) {
        int safeW = Math.max(1, w);
        int safeH = Math.max(1, h);
        ensureCompositeBuffers(safeW, safeH);

        BufferedImage frame3d = getOrRenderSceneFrame(safeW, safeH);

        Graphics2D g2 = compositeWorkBuffer.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setColor(BG_NAVY);
            g2.fillRect(0, 0, safeW, safeH);

            if (frame3d != null) {
                g2.drawImage(frame3d, 0, 0, safeW, safeH, null);
            }

            if (cameraViewVisible && cameraPreviewFrame != null) {
                drawCameraPipPreview(g2, safeW, safeH, cameraPreviewFrame);
            }
        } finally {
            g2.dispose();
        }

        BufferedImage completed = compositeWorkBuffer;
        compositeWorkBuffer = compositeFrontBuffer;
        compositeFrontBuffer = completed;
        return completed;
    }

    /**
     * Renders a complete snapshot including 3D board, optional PiP preview, and virtual cursor.
     */
    public synchronized BufferedImage renderCompositeFrame(int w, int h) {
        int safeW = Math.max(1, w);
        int safeH = Math.max(1, h);
        ensureCompositeBuffers(safeW, safeH);

        BufferedImage frame3d = renderSingleFrame(safeW, safeH);
        this.presentedFrame = frame3d;
        this.cachedSceneW = safeW;
        this.cachedSceneH = safeH;
        this.sceneDirty = false;

        Graphics2D g2 = compositeWorkBuffer.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setColor(BG_NAVY);
            g2.fillRect(0, 0, safeW, safeH);

            if (frame3d != null) {
                g2.drawImage(frame3d, 0, 0, safeW, safeH, null);
            }

            if (cameraViewVisible && cameraPreviewFrame != null) {
                drawCameraPipPreview(g2, safeW, safeH, cameraPreviewFrame);
            }

            if (virtualCursorVisible) {
                drawVirtualMouseCursor(g2, safeW, safeH);
            }
        } finally {
            g2.dispose();
        }

        BufferedImage completed = compositeWorkBuffer;
        compositeWorkBuffer = compositeFrontBuffer;
        compositeFrontBuffer = completed;
        return completed;
    }

    private int resolvePipX(int canvasW) {
        if (pipX < 0) {
            return Math.max(8, canvasW - PIP_WIDTH - 12);
        }
        return Math.max(8, Math.min(canvasW - PIP_WIDTH - 8, pipX));
    }

    private int resolvePipY(int canvasH) {
        return Math.max(8, Math.min(canvasH - PIP_HEIGHT - PIP_HEADER_HEIGHT - 8, pipY));
    }

    private boolean isPointInPip(int x, int y) {
        if (!cameraViewVisible || cameraPreviewFrame == null) {
            return false;
        }
        int cw = Math.max(1, renderCanvas.getWidth());
        int ch = Math.max(1, renderCanvas.getHeight());
        int px = resolvePipX(cw);
        int py = resolvePipY(ch);
        return x >= px && x <= px + PIP_WIDTH && y >= py && y <= py + PIP_HEIGHT + PIP_HEADER_HEIGHT;
    }

    private void drawCameraPipPreview(Graphics2D g2, int w, int h, BufferedImage preview) {
        int px = resolvePipX(w);
        int py = resolvePipY(h);
        int totalH = PIP_HEIGHT + PIP_HEADER_HEIGHT;

        g2.setColor(new Color(0, 0, 0, 140));
        g2.fillRoundRect(px + 3, py + 4, PIP_WIDTH, totalH, 10, 10);

        g2.setColor(new Color(15, 23, 42, 240));
        g2.fillRoundRect(px, py, PIP_WIDTH, totalH, 10, 10);

        g2.setFont(PIP_FONT);
        g2.setColor(STATUS_CYAN);
        g2.drawString("CAMERA VIEW (DRAG TO MOVE)", px + 8, py + 14);

        g2.drawImage(preview, px + 3, py + PIP_HEADER_HEIGHT, PIP_WIDTH - 6, PIP_HEIGHT - 3, null);

        g2.setStroke(new BasicStroke(1.6f));
        g2.setColor(STATUS_CYAN);
        g2.drawRoundRect(px, py, PIP_WIDTH, totalH, 10, 10);
    }

    private void drawVirtualMouseCursor(Graphics2D g2, int w, int h) {
        int cx = Math.max(0, Math.min(w - 1, Math.round(virtualCursorNormX * w)));
        int cy = Math.max(0, Math.min(h - 1, Math.round(virtualCursorNormY * h)));

        cursorShadowPoly.reset();
        cursorPoly.reset();
        for (int i = 0; i < ARROW_X.length; i++) {
            cursorShadowPoly.addPoint(cx + ARROW_X[i] + 2, cy + ARROW_Y[i] + 2);
            cursorPoly.addPoint(cx + ARROW_X[i], cy + ARROW_Y[i]);
        }

        g2.setColor(CURSOR_SHADOW);
        g2.fillPolygon(cursorShadowPoly);

        g2.setColor(virtualLeftButtonDown ? CURSOR_FILL_PRESSED : CURSOR_FILL_IDLE);
        g2.fillPolygon(cursorPoly);

        g2.setStroke(CURSOR_OUTLINE_STROKE);
        g2.setColor(CURSOR_OUTLINE);
        g2.drawPolygon(cursorPoly);
    }

    private void ensureCompositeBuffers(int w, int h) {
        if (compositeWorkBuffer == null || compositeWorkBuffer.getWidth() != w || compositeWorkBuffer.getHeight() != h) {
            compositeWorkBuffer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        }
        if (compositeFrontBuffer == null || compositeFrontBuffer.getWidth() != w || compositeFrontBuffer.getHeight() != h) {
            compositeFrontBuffer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        }
    }

    private void ensureWorkBuffers(int rw, int rh) {
        if (workBuffer == null || workBuffer.getWidth() != rw || workBuffer.getHeight() != rh) {
            workBuffer = new BufferedImage(rw, rh, BufferedImage.TYPE_INT_ARGB);
            workPixels = ((DataBufferInt) workBuffer.getRaster().getDataBuffer()).getData();
        }
        if (frontBuffer == null || frontBuffer.getWidth() != rw || frontBuffer.getHeight() != rh) {
            frontBuffer = new BufferedImage(rw, rh, BufferedImage.TYPE_INT_ARGB);
            frontPixels = ((DataBufferInt) frontBuffer.getRaster().getDataBuffer()).getData();
        }
        if (zBuffer == null || zBuffer.length != rw * rh) {
            zBuffer = new float[rw * rh];
        }
    }

    /**
     * Resolves the virtual mouse button label for diagnostics/HUD.
     */
    public static String getIndicatorStateLabel(GestureState gesture) {
        if (gesture == null) {
            return "RELEASED";
        }
        return switch (gesture) {
            case PINCH_DETECTED, PINCH_HOLDING -> "MOUSE DOWN (PINCH)";
            case PINCH_CONFIRMING -> "CONFIRMING CLICK";
            case RELEASE_CONFIRMING -> "CONFIRMING RELEASE";
            case PINCH_RELEASED, NO_PINCH -> "MOUSE UP";
        };
    }

    private final class RenderCanvas extends JPanel {

        private static final long serialVersionUID = 1L;

        private RenderCanvas() {
            setBackground(BG_NAVY);
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            BufferedImage backdrop = presentedComposite;
            if (backdrop == null || !running.get() || backdrop.getWidth() != w || backdrop.getHeight() != h) {
                backdrop = renderBackdropComposite(w, h);
                presentedComposite = backdrop;
            }
            if (backdrop != null) {
                g.drawImage(backdrop, 0, 0, w, h, null);
            }
            // Draw virtual mouse cursor live on EDT for instant zero-lag response
            if (virtualCursorVisible) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    drawVirtualMouseCursor(g2, w, h);
                } finally {
                    g2.dispose();
                }
            }
        }
    }
}
