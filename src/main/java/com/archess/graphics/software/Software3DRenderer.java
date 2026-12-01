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
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/**
 * Pure Java 21 software 3D renderer displaying a perspective 3D chessboard,
 * all 32 sculpted 3D pieces, Z-buffered Blinn-Phong lighting, soft shadows,
 * orbit/zoom mouse controls, live OpenCV webcam background compositing, and
 * 21-landmark hand skeleton overlays without requiring LWJGL native DLLs.
 */
public class Software3DRenderer extends JPanel {

    private static final long serialVersionUID = 1L;
    public static final String MODE_STATUS_TEXT = "3D Software AR Renderer (Java 21) – 21 Landmarks Active";

    private static final Color BG_NAVY = new Color(9, 13, 24);
    private static final Color STATUS_CYAN = new Color(56, 189, 248);

    // Reusable drawing objects for zero-allocation 21-landmark overlay rendering
    private static final BasicStroke SKELETON_OUTER_STROKE =
            new BasicStroke(5.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke SKELETON_INNER_STROKE =
            new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke PINCH_OUTER_STROKE =
            new BasicStroke(5.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke PINCH_ACTIVE_STROKE =
            new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke TIP_RING_STROKE = new BasicStroke(2.0f);
    private static final BasicStroke JOINT_RING_STROKE = new BasicStroke(1.3f);
    private static final BasicStroke INDICATOR_OUTLINE_STROKE = new BasicStroke(2.8f);

    private static final Color OUTLINE_DARK = new Color(9, 13, 24, 245);
    private static final Color INDICATOR_WHITE = new Color(255, 255, 255);      // Open / Confirmed Release
    private static final Color INDICATOR_YELLOW = new Color(250, 204, 21);      // 3-frame Confirmation in progress
    private static final Color INDICATOR_GREEN = new Color(34, 255, 102);       // Confirmed Pinch / Active Drag
    private static final Color INDICATOR_GREEN_GLOW = new Color(34, 255, 102, 95);
    private static final Color INDICATOR_YELLOW_GLOW = new Color(250, 204, 21, 95);
    private static final Color PALM_BONE_COLOR = new Color(226, 232, 240);
    private static final Color WRIST_COLOR = new Color(248, 113, 113);        // 0: Red-Coral
    private static final Color THUMB_COLOR = new Color(250, 204, 21);         // 1-4: Bright Gold/Yellow
    private static final Color INDEX_COLOR = new Color(52, 211, 153);         // 5-8: Bright Emerald Green
    private static final Color MIDDLE_COLOR = new Color(56, 189, 248);        // 9-12: Sky Cyan
    private static final Color RING_COLOR = new Color(192, 132, 252);         // 13-16: Bright Violet
    private static final Color PINKY_COLOR = new Color(251, 146, 60);         // 17-20: Vivid Orange
    private static final Color PINCH_LINE_COLOR = new Color(244, 114, 182);   // Magenta pinch connector
    private static final Color LABEL_BG = new Color(9, 13, 24, 215);
    private static final Color BADGE_BG = new Color(9, 13, 24, 205);
    private static final Color BADGE_BORDER = new Color(56, 189, 248, 185);
    private static final Font LANDMARK_NUM_FONT = new Font("Consolas", Font.BOLD, 11);
    private static final Font PINCH_LABEL_FONT = new Font("Segoe UI", Font.BOLD, 11);
    private static final Font HAND_TAG_FONT = new Font("Segoe UI", Font.BOLD, 10);
    private static final Font BADGE_FONT = new Font("Segoe UI", Font.BOLD, 11);

    private static final boolean DIAGNOSTICS_ENABLED = Boolean.getBoolean("archess.diagnostics");
    private volatile long lastTrackingLogMs = 0L;
    private volatile long lastLandmarkDrawLogMs = 0L;

    private final SoftwareCamera camera = new SoftwareCamera();
    private final Projection3D projection = new Projection3D();
    private final SoftwareChessboardRenderer boardRenderer = new SoftwareChessboardRenderer();
    private final SoftwareChessPieceRenderer pieceRenderer = new SoftwareChessPieceRenderer();
    private final float[] basisScratch = new float[12];
    private final int[] lmPxScratch = new int[HandLandmarks.LANDMARK_COUNT];
    private final int[] lmPyScratch = new int[HandLandmarks.LANDMARK_COUNT];

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final RenderCanvas renderCanvas = new RenderCanvas();
    private final java.util.concurrent.atomic.AtomicBoolean canvasRepaintPending = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final JLabel modeStatusLabel;

    private volatile ChessBoard boardSnapshot = new ChessBoard();
    private volatile BufferedImage cameraFrame;
    private volatile HandTrackingResult trackingResult = HandTrackingResult.notDetected();

    private volatile int selectedFile = -1;
    private volatile int selectedRank = -1;
    private volatile int hoverFile = -1;
    private volatile int hoverRank = -1;
    private volatile Set<String> legalCoordinates = Set.of();
    private volatile boolean draggingPiece = false;
    private volatile float dragWorldX = 0.0f;
    private volatile float dragWorldZ = 0.0f;

    private volatile float renderScale = 0.85f;
    private volatile int targetFps = 45;
    private volatile boolean showHandLandmarks = true;
    private volatile boolean showLandmarkNumbers = true;
    private volatile BufferedImage presentedFrame;
    private volatile BufferedImage presentedComposite;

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

        renderCanvas.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        installMouseControls();

        add(renderCanvas, BorderLayout.CENTER);
        add(modeStatusLabel, BorderLayout.SOUTH);
    }

    private void installMouseControls() {
        renderCanvas.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                lastMouseX = e.getX();
                lastMouseY = e.getY();
            }
        });
        renderCanvas.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (SwingUtilities.isLeftMouseButton(e)) {
                    camera.orbit(-dx * 0.45f, dy * 0.35f);
                }
            }
        });
        renderCanvas.addMouseWheelListener((MouseWheelEvent e) ->
                camera.zoom((float) (e.getPreciseWheelRotation() * 0.9))
        );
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
            try {
                toStop.join(500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        renderFps = 0.0;
        lastRenderTimeNs = 0L;
    }

    public void setRenderScale(float scale) {
        this.renderScale = Math.max(0.4f, Math.min(1.0f, scale));
    }

    public void setTargetFps(int fps) {
        this.targetFps = Math.max(15, Math.min(60, fps));
    }

    public void setShowHandLandmarks(boolean show) {
        this.showHandLandmarks = show;
        renderCanvas.repaint();
    }

    public boolean isShowHandLandmarks() {
        return showHandLandmarks;
    }

    public void setShowLandmarkNumbers(boolean showNumbers) {
        this.showLandmarkNumbers = showNumbers;
        renderCanvas.repaint();
    }

    public boolean isShowLandmarkNumbers() {
        return showLandmarkNumbers;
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
        }
    }

    public void updateCameraFrame(BufferedImage frame) {
        this.cameraFrame = frame;
    }

    public BufferedImage getCameraFrame() {
        return cameraFrame;
    }

    public void clearCameraOverlay() {
        this.cameraFrame = null;
        this.trackingResult = HandTrackingResult.notDetected();
        this.draggingPiece = false;
        this.hoverFile = -1;
        this.hoverRank = -1;
        this.presentedComposite = null;
        requestCanvasRepaint();
    }

    public void setHoverSquare(int file, int rank) {
        this.hoverFile = file;
        this.hoverRank = rank;
    }

    public void updateTracking(HandTrackingResult result) {
        if (result != null) {
            this.trackingResult = result;
            long now = System.currentTimeMillis();
            if ((DIAGNOSTICS_ENABLED || now - lastTrackingLogMs >= 2000L) && result.getHandCount() > 0) {
                lastTrackingLogMs = now;
                HandLandmarks hl = result.getHands().get(0);
                System.out.printf("[updateTracking] Hand detected! lmCount=%d status=%s wrist=(%.3f,%.3f) thumb4=(%.3f,%.3f) index8=(%.3f,%.3f)%n",
                        result.getHandCount() * HandLandmarks.LANDMARK_COUNT,
                        result.getHandStatus(),
                        hl.getX(0), hl.getY(0),
                        hl.getThumbTipX(), hl.getThumbTipY(),
                        hl.getIndexTipX(), hl.getIndexTipY());
            }
            requestCanvasRepaint();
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
    }

    /**
     * Maps camera-normalized fingertip coordinates (normX, normY in [0, 1]) through
     * the live camera viewport transform onto the 3D board plane using
     * {@link SoftwareCamera#screenToBoardPlane} and returns {fileIdx, rankIdx, worldX, worldZ}.
     */
    public float[] mapFingertipToBoard(float normX, float normY) {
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
        float panelNormX = normX;
        float panelNormY = normY;
        BufferedImage cam = cameraFrame;
        if (cam != null) {
            int[] rect = computeCameraViewport(cam, w, h);
            panelNormX = (rect[0] + normX * rect[2]) / w;
            panelNormY = (rect[1] + normY * rect[3]) / h;
        }
        float[] hit = camera.screenToBoardPlane(panelNormX, panelNormY, w, h);
        if (hit == null) {
            int f = Math.max(0, Math.min(7, (int) Math.floor(panelNormX * 8.0f)));
            int r = Math.max(0, Math.min(7, 7 - (int) Math.floor(panelNormY * 8.0f)));
            return new float[]{f, r, f - 3.5f, 3.5f - r};
        }
        float wx = Math.max(-3.99f, Math.min(3.99f, hit[0]));
        float wz = Math.max(-3.99f, Math.min(3.99f, hit[1]));
        int fileIdx = Math.max(0, Math.min(7, (int) Math.floor(wx + 4.0f)));
        int rankIdx = Math.max(0, Math.min(7, (int) Math.floor(4.0f - wz)));
        return new float[]{fileIdx, rankIdx, wx, wz};
    }

    private static int[] computeCameraViewport(BufferedImage cam, int w, int h) {
        double scale = Math.max((double) w / cam.getWidth(), (double) h / cam.getHeight());
        int dw = (int) Math.round(cam.getWidth() * scale);
        int dh = (int) Math.round(cam.getHeight() * scale);
        int ox = (w - dw) / 2;
        int oy = (h - dh) / 2;
        return new int[]{ox, oy, dw, dh};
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

        boolean hasCam = (cameraFrame != null);
        Arrays.fill(workPixels, hasCam ? 0x00000000 : 0xFF090D18);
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

    /**
     * Returns the rolling measured software 3D rendering frame rate in FPS.
     *
     * @return render FPS, or 0.0 if not running
     */
    public double getRenderFps() {
        return renderFps;
    }

    private void runLoop() {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            long frameStart = System.nanoTime();
            int w = renderCanvas.getWidth();
            int h = renderCanvas.getHeight();
            if (isShowing() && w > 0 && h > 0) {
                presentedComposite = renderCompositeFrame(w, h);
                long now = System.nanoTime();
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

            long frameMs = 1000L / targetFps;
            long elapsedMs = (System.nanoTime() - frameStart) / 1_000_000L;
            long sleepMs = Math.max(2L, frameMs - elapsedMs);
            try {
                Thread.sleep(sleepMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Renders and composites the full AR frame:
     * 1. Live mirrored webcam background (visible around the board)
     * 2. Virtual 3D chessboard and 32 pieces clearly above the webcam background (never obscured by hand pixels)
     * 3. All 21 real hand landmarks &amp; color-coded skeleton above the chessboard for up to 2 hands
     * 4. Foreground AR HUD badge
     * Executed on the background worker thread using double-buffered reusable images.
     */
    public synchronized BufferedImage renderCompositeFrame(int w, int h) {
        int safeW = Math.max(1, w);
        int safeH = Math.max(1, h);
        ensureCompositeBuffers(safeW, safeH);

        BufferedImage frame3d = renderSingleFrame(safeW, safeH);
        this.presentedFrame = frame3d;

        Graphics2D g2 = compositeWorkBuffer.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setColor(BG_NAVY);
            g2.fillRect(0, 0, safeW, safeH);

            // 1. Live mirrored webcam background (physical hand remains naturally visible outside the board area)
            BufferedImage cam = cameraFrame;
            int ox = 0;
            int oy = 0;
            int dw = safeW;
            int dh = safeH;
            if (cam != null) {
                int[] rect = computeCameraViewport(cam, safeW, safeH);
                ox = rect[0];
                oy = rect[1];
                dw = rect[2];
                dh = rect[3];
                g2.drawImage(cam, ox, oy, dw, dh, null);
            }

            // 2. Virtual 3D chessboard + 32 pieces rendered clearly above webcam (no opaque hand mask hiding pieces)
            if (frame3d != null) {
                g2.drawImage(frame3d, 0, 0, safeW, safeH, null);
            }

            // 3. All 21 real hand landmarks & complete color-coded skeleton in the foreground above the board
            HandTrackingResult tr = trackingResult;
            if (showHandLandmarks && tr != null && tr.getHandCount() > 0) {
                drawHandLandmarks(g2, ox, oy, dw, dh, tr);
            }

            // 4. Live thumb-index midpoint pinch indicator dot (WHITE / YELLOW / GREEN) drawn on top
            if (tr != null && tr.getHandCount() > 0) {
                drawPinchMidpointIndicator(g2, ox, oy, dw, dh, tr);
            }

            // 5. Foreground AR gesture badge when camera is active
            if (cam != null && tr != null) {
                drawForegroundGestureBadge(g2, tr);
            }
        } finally {
            g2.dispose();
        }

        BufferedImage completed = compositeWorkBuffer;
        compositeWorkBuffer = compositeFrontBuffer;
        compositeFrontBuffer = completed;
        return completed;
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

    private static Color getBoneColor(int a, int b) {
        int hi = Math.max(a, b);
        int lo = Math.min(a, b);
        if ((lo == 5 && hi == 9) || (lo == 9 && hi == 13) || (lo == 13 && hi == 17)) {
            return PALM_BONE_COLOR;
        }
        if (hi <= 4) {
            return THUMB_COLOR;
        }
        if (hi <= 8) {
            return INDEX_COLOR;
        }
        if (hi <= 12) {
            return MIDDLE_COLOR;
        }
        if (hi <= 16) {
            return RING_COLOR;
        }
        return PINKY_COLOR;
    }

    private static Color getLandmarkColor(int idx) {
        if (idx == 0) {
            return WRIST_COLOR;
        }
        if (idx <= 4) {
            return THUMB_COLOR;
        }
        if (idx <= 8) {
            return INDEX_COLOR;
        }
        if (idx <= 12) {
            return MIDDLE_COLOR;
        }
        if (idx <= 16) {
            return RING_COLOR;
        }
        return PINKY_COLOR;
    }

    private void drawHandLandmarks(
            Graphics2D g2, int ox, int oy, int dw, int dh, HandTrackingResult tr
    ) {
        List<HandLandmarks> hands = tr.getHands();
        if (hands.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (DIAGNOSTICS_ENABLED || now - lastLandmarkDrawLogMs >= 2000L) {
            lastLandmarkDrawLogMs = now;
            System.out.println("LANDMARK DRAW METHOD CALLED");
            System.out.println("LANDMARK COUNT: " + (hands.size() * HandLandmarks.LANDMARK_COUNT));
            System.out.println("LANDMARK OVERLAY: VISIBLE");
        }

        GestureState primaryGesture = tr.getGestureState();

        for (int handIdx = 0; handIdx < hands.size(); handIdx++) {
            HandLandmarks hand = hands.get(handIdx);

            // Map all 21 landmarks through the exact webcam viewport transformation
            for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
                lmPxScratch[i] = ox + Math.round(hand.getX(i) * dw);
                lmPyScratch[i] = oy + Math.round(hand.getY(i) * dh);
            }

            // 1. Complete MediaPipe 21-keypoint skeleton: dark outer stroke for contrast
            g2.setStroke(SKELETON_OUTER_STROKE);
            g2.setColor(OUTLINE_DARK);
            for (int[] conn : HandLandmarks.CONNECTIONS) {
                g2.drawLine(lmPxScratch[conn[0]], lmPyScratch[conn[0]],
                        lmPxScratch[conn[1]], lmPyScratch[conn[1]]);
            }

            // 2. Finger-distinguishable colored inner bone lines
            g2.setStroke(SKELETON_INNER_STROKE);
            for (int[] conn : HandLandmarks.CONNECTIONS) {
                g2.setColor(getBoneColor(conn[0], conn[1]));
                g2.drawLine(lmPxScratch[conn[0]], lmPyScratch[conn[0]],
                        lmPxScratch[conn[1]], lmPyScratch[conn[1]]);
            }

            // 3. Thumb-to-index pinch connection line (landmarks 4 & 8)
            int tx = lmPxScratch[HandLandmarks.THUMB_TIP];
            int ty = lmPyScratch[HandLandmarks.THUMB_TIP];
            int ix = lmPxScratch[HandLandmarks.INDEX_TIP];
            int iy = lmPyScratch[HandLandmarks.INDEX_TIP];

            if (handIdx == 0) {
                boolean confirmedGreen = (primaryGesture == GestureState.PINCH_DETECTED
                        || primaryGesture == GestureState.PINCH_HOLDING);
                boolean confirmingYellow = (primaryGesture == GestureState.PINCH_CONFIRMING
                        || primaryGesture == GestureState.RELEASE_CONFIRMING);
                if (confirmedGreen || confirmingYellow) {
                    g2.setStroke(PINCH_OUTER_STROKE);
                    g2.setColor(OUTLINE_DARK);
                    g2.drawLine(tx, ty, ix, iy);

                    g2.setStroke(PINCH_ACTIVE_STROKE);
                    g2.setColor(confirmedGreen ? INDICATOR_GREEN : INDICATOR_YELLOW);
                    g2.drawLine(tx, ty, ix, iy);
                } else {
                    g2.setStroke(JOINT_RING_STROKE);
                    g2.setColor(PALM_BONE_COLOR);
                    g2.drawLine(tx, ty, ix, iy);
                }
            } else {
                g2.setStroke(JOINT_RING_STROKE);
                g2.setColor(BADGE_BORDER);
                g2.drawLine(tx, ty, ix, iy);
            }

            // 4. Independent hand badge when two hands are visible
            if (hands.size() > 1) {
                int wx = lmPxScratch[HandLandmarks.WRIST];
                int wy = lmPyScratch[HandLandmarks.WRIST] + 22;
                String handTag = "HAND " + (handIdx + 1) + (handIdx == 0 ? " (ACTIVE)" : "");
                g2.setFont(HAND_TAG_FONT);
                int tagW = g2.getFontMetrics().stringWidth(handTag);
                g2.setColor(LABEL_BG);
                g2.fillRoundRect(wx - tagW / 2 - 6, wy - 12, tagW + 12, 16, 6, 6);
                g2.setColor(handIdx == 0 ? INDEX_COLOR : MIDDLE_COLOR);
                g2.drawRoundRect(wx - tagW / 2 - 6, wy - 12, tagW + 12, 16, 6, 6);
                g2.setColor(Color.WHITE);
                g2.drawString(handTag, wx - tagW / 2, wy);
            }

            // 5. All 21 landmarks: Wrist (0), Thumb (1-4), Index (5-8), Middle (9-12), Ring (13-16), Pinky (17-20)
            g2.setFont(LANDMARK_NUM_FONT);
            for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
                int px = lmPxScratch[i];
                int py = lmPyScratch[i];

                boolean isFingertip = (i == 4 || i == 8 || i == 12 || i == 16 || i == 20);
                boolean isWrist = (i == 0);
                int r = isFingertip ? 9 : (isWrist ? 8 : 6);
                Color dotColor = getLandmarkColor(i);

                // High-contrast dark drop halo
                g2.setColor(OUTLINE_DARK);
                g2.fillOval(px - r - 2, py - r - 2, (r + 2) * 2, (r + 2) * 2);

                // Colored landmark core
                g2.setColor(dotColor);
                g2.fillOval(px - r, py - r, r * 2, r * 2);

                // Crisp ring highlight (thick white ring on wrist & fingertips, subtle ring on joints)
                if (isFingertip || isWrist) {
                    g2.setStroke(TIP_RING_STROKE);
                    g2.setColor(Color.WHITE);
                    g2.drawOval(px - r - 1, py - r - 1, (r + 1) * 2, (r + 1) * 2);
                } else {
                    g2.setStroke(JOINT_RING_STROKE);
                    g2.setColor(Color.WHITE);
                    g2.drawOval(px - r, py - r, r * 2, r * 2);
                }

                // Readable landmark numbers 0-20
                if (showLandmarkNumbers) {
                    String num = Integer.toString(i);
                    int numW = (i >= 10) ? 14 : 8;
                    int lx = px + r + 4;
                    int ly = py + 4;
                    g2.setColor(LABEL_BG);
                    g2.fillRoundRect(lx - 2, ly - 11, numW + 4, 14, 4, 4);
                    g2.setColor(Color.WHITE);
                    g2.drawString(num, lx, ly);
                }
            }
        }
    }

    /**
     * Resolves the state-driven midpoint indicator dot color name for diagnostics/UI.
     */
    public static String getIndicatorStateLabel(GestureState gesture) {
        if (gesture == null) {
            return "WHITE (OPEN)";
        }
        return switch (gesture) {
            case PINCH_DETECTED, PINCH_HOLDING -> "GREEN (PINCH)";
            case PINCH_CONFIRMING -> "YELLOW (PINCH CONFIRM)";
            case RELEASE_CONFIRMING -> "YELLOW (RELEASE CONFIRM)";
            case PINCH_RELEASED -> "WHITE (RELEASED)";
            case NO_PINCH -> "WHITE (OPEN)";
        };
    }

    /**
     * Draws a high-contrast circular pinch indicator dot at the exact real-time midpoint
     * between Thumb Tip (landmark 4) and Index Fingertip (landmark 8) using the mirrored
     * webcam viewport transformation:
     * <ul>
     *   <li>{@code WHITE}: Open hand or confirmed 3-frame release (no active drag)</li>
     *   <li>{@code YELLOW}: 3-frame pinch or release confirmation in progress</li>
     *   <li>{@code BRIGHT GREEN}: Confirmed 3-frame pinch &amp; active drag</li>
     * </ul>
     */
    private void drawPinchMidpointIndicator(
            Graphics2D g2, int ox, int oy, int dw, int dh, HandTrackingResult tr
    ) {
        List<HandLandmarks> hands = tr.getHands();
        if (hands.isEmpty()) {
            return;
        }
        HandLandmarks primary = hands.get(0);
        float midpointX = (primary.getThumbTipX() + primary.getIndexTipX()) * 0.5f;
        float midpointY = (primary.getThumbTipY() + primary.getIndexTipY()) * 0.5f;

        int mx = ox + Math.round(midpointX * dw);
        int my = oy + Math.round(midpointY * dh);

        GestureState gesture = tr.getGestureState();
        Color dotColor;
        Color glowColor = null;
        if (gesture == GestureState.PINCH_DETECTED || gesture == GestureState.PINCH_HOLDING) {
            dotColor = INDICATOR_GREEN;
            glowColor = INDICATOR_GREEN_GLOW;
        } else if (gesture == GestureState.PINCH_CONFIRMING || gesture == GestureState.RELEASE_CONFIRMING) {
            dotColor = INDICATOR_YELLOW;
            glowColor = INDICATOR_YELLOW_GLOW;
        } else {
            dotColor = INDICATOR_WHITE;
        }

        int radius = 11;

        // Soft outer state glow during confirmation or confirmed green pinch
        if (glowColor != null) {
            int glowR = radius + 7;
            g2.setColor(glowColor);
            g2.fillOval(mx - glowR, my - glowR, glowR * 2, glowR * 2);
        }

        // High-contrast dark outline against bright webcam backgrounds
        int borderR = radius + 3;
        g2.setColor(OUTLINE_DARK);
        g2.fillOval(mx - borderR, my - borderR, borderR * 2, borderR * 2);

        // Solid state-driven midpoint dot (WHITE, YELLOW, or BRIGHT GREEN)
        g2.setColor(dotColor);
        g2.fillOval(mx - radius, my - radius, radius * 2, radius * 2);

        // Crisp dark inner-border stroke for sharpness
        g2.setStroke(INDICATOR_OUTLINE_STROKE);
        g2.setColor(OUTLINE_DARK);
        g2.drawOval(mx - radius - 1, my - radius - 1, (radius + 1) * 2, (radius + 1) * 2);
    }

    private void drawForegroundGestureBadge(Graphics2D g2, HandTrackingResult tr) {
        String handStatus = tr.getHandStatus().getDisplayName();
        String dotState = getIndicatorStateLabel(tr.getGestureState());
        float pinchDist = tr.getNormalizedPinchDistance();
        String distStr = pinchDist >= 0.0f ? String.format("%.2f", pinchDist) : "--";

        String tipStr = "--";
        if (tr.getHandCount() > 0) {
            HandLandmarks hl = tr.getHands().get(0);
            tipStr = String.format("(%.2f, %.2f)", hl.getIndexTipX(), hl.getIndexTipY());
        }

        String fpsStr = renderFps > 0.0 ? String.format("%.0f FPS", renderFps) : "--";
        String handsStr = Integer.toString(tr.getHandCount());
        String badge = String.format(
                "HAND: %s (%s)  |  DOT: %s  |  DIST: %s  |  INDEX: %s  |  RENDER: %s",
                handStatus, handsStr, dotState, distStr, tipStr, fpsStr);
        g2.setFont(BADGE_FONT);
        int textW = g2.getFontMetrics().stringWidth(badge);
        g2.setColor(BADGE_BG);
        g2.fillRoundRect(12, 10, textW + 20, 24, 8, 8);
        GestureState gs = tr.getGestureState();
        Color borderCol = (gs == GestureState.PINCH_DETECTED || gs == GestureState.PINCH_HOLDING)
                ? INDICATOR_GREEN
                : ((gs == GestureState.PINCH_CONFIRMING || gs == GestureState.RELEASE_CONFIRMING)
                        ? INDICATOR_YELLOW : BADGE_BORDER);
        g2.setColor(borderCol);
        g2.drawRoundRect(12, 10, textW + 20, 24, 8, 8);
        g2.setColor(Color.WHITE);
        g2.drawString(badge, 22, 26);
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
            // Lightweight blit on Swing EDT; synchronous fallback only if render loop is not running (e.g. headless snapshot test)
            BufferedImage frame = presentedComposite;
            if (frame == null || !running.get()) {
                frame = renderCompositeFrame(w, h);
                presentedComposite = frame;
            }
            if (frame != null) {
                g.drawImage(frame, 0, 0, w, h, null);
            }
        }
    }
}
