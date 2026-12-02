package com.archess.ui;

import com.archess.camera.CameraCapture;
import com.archess.camera.CameraManager;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.engine.GameState;
import com.archess.graphics.ChessScene;
import com.archess.graphics.Chessboard3D;
import com.archess.graphics.OpenGLCanvas;
import com.archess.graphics.software.Software3DRenderer;
import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandTracker;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Embedded AR CHESS gameplay workspace panel hosted directly inside
 * the single main {@link WelcomeFrame} window (strict single-window architecture):
 * <ul>
 *   <li>3D chessboard &amp; 32 pieces ({@link Software3DRenderer})</li>
 *   <li>Hidden background OpenCV webcam tracking index fingertip as a virtual mouse cursor</li>
 *   <li>Pinch-to-click-and-drag and physical laptop mouse fallback</li>
 *   <li>Full chess rules engine ({@link ChessGame}), {@link StatusHUD}, and {@link DiagnosticPanel}</li>
 * </ul>
 */
public class GameFrame extends JPanel
        implements CameraCapture.CaptureListener, OpenGLCanvas.GraphicsListener,
        HandTracker.TrackingListener, Software3DRenderer.PointerListener {

    private static final long serialVersionUID = 1L;
    private static final Logger LOGGER = Logger.getLogger(GameFrame.class.getName());
    private static final boolean DIAGNOSTICS_ENABLED = Boolean.getBoolean("archess.diagnostics");

    private static final Color BG_NAVY = new Color(11, 17, 32);
    private static final Color CARD_BG = new Color(17, 25, 44);
    private static final Color CARD_BORDER = new Color(36, 52, 82);
    private static final Color ACCENT_CYAN = new Color(56, 189, 248);
    private static final Color ACCENT_EMERALD = new Color(52, 211, 153);
    private static final Color ACCENT_AMBER = new Color(251, 191, 36);
    private static final Color ACCENT_RED = new Color(248, 113, 113);
    private static final Color TEXT_MUTED = new Color(148, 163, 184);

    private final WelcomeFrame welcomeFrame;
    private final ChessGame chessGame = new ChessGame();
    private final CameraManager cameraManager = new CameraManager();
    private final CameraCapture cameraCapture = new CameraCapture(cameraManager);
    private final HandTracker handTracker = new HandTracker();
    private final OpenGLCanvas openGLCanvas;
    private final Thread shutdownHook;
    private final AtomicBoolean cameraStarting = new AtomicBoolean(false);

    private final StatusHUD statusHud;
    private final CameraControls cameraControls;
    private final StatusPanel statusPanel;
    private final JPanel viewportCardContainer;
    private final DiagnosticPanel diagnosticPanel;

    private Software3DRenderer software3DRenderer;

    private static final float PIECE_SELECT_BORDER_SNAP = 0.18f;
    private static final float DROP_TARGET_BORDER_SNAP = 0.15f;
    private static final float CLICK_DRAG_DEADZONE_WORLD = 0.22f;

    private int selectedFile = -1;
    private int selectedRank = -1;
    private ChessPiece selectedPiece = null;
    private List<ChessMove> activeLegalMoves = List.of();
    private boolean dragging = false;
    private boolean virtualMouseButtonDown = false;
    private boolean selectedByClickIdle = false;
    private float pressWorldX = 0.0f;
    private float pressWorldZ = 0.0f;
    private volatile boolean cameraViewVisible = false;
    private volatile boolean cameraErrorActive = false;

    public GameFrame(WelcomeFrame welcomeFrame) {
        this(welcomeFrame, OpenGLCanvas::new);
    }

    GameFrame(WelcomeFrame welcomeFrame, Supplier<OpenGLCanvas> canvasFactory) {
        super(new BorderLayout());
        setBackground(BG_NAVY);
        setOpaque(true);

        this.welcomeFrame = welcomeFrame;
        this.openGLCanvas = createOpenGLCanvasSafely(canvasFactory);
        this.cameraCapture.setBackgroundOnly(true);
        this.cameraCapture.setRawFrameConsumer(handTracker::submitFrame);

        this.shutdownHook = new Thread(this::releaseAllResources, "ARChess-ResourceCleanup");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        this.statusHud = new StatusHUD(openGLCanvas != null);
        this.diagnosticPanel = new DiagnosticPanel(
                e -> adjustPinchSensitivity(-0.03f),
                e -> adjustPinchSensitivity(0.03f),
                e -> calibratePinchSensitivity()
        );
        this.diagnosticPanel.setVisible(DIAGNOSTICS_ENABLED);
        this.cameraControls = new CameraControls(
                e -> toggleCameraView(),
                e -> stopCamera(),
                e -> undoMove(),
                e -> restartGame(),
                e -> toggleDiagnostics(),
                e -> toggleHandLandmarks(),
                e -> returnToHome()
        );
        this.statusPanel = new StatusPanel(
                (openGLCanvas != null)
                        ? "CAMERA OFF | 3D BOARD READY"
                        : "CAMERA OFF | " + Software3DRenderer.MODE_STATUS_TEXT
        );
        if (openGLCanvas == null) {
            statusPanel.setStatus("CAMERA OFF | " + Software3DRenderer.MODE_STATUS_TEXT, ACCENT_CYAN);
        }

        this.viewportCardContainer = new JPanel(new BorderLayout());
        this.viewportCardContainer.setBackground(CARD_BG);
        this.viewportCardContainer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(CARD_BORDER, 1),
                BorderFactory.createEmptyBorder(10, 10, 10, 10)
        ));

        if (openGLCanvas != null) {
            viewportCardContainer.add(openGLCanvas, BorderLayout.CENTER);
        } else {
            this.software3DRenderer = new Software3DRenderer();
            this.software3DRenderer.setPointerListener(this);
            viewportCardContainer.add(software3DRenderer, BorderLayout.CENTER);
        }

        JPanel workspace = new JPanel(new BorderLayout(0, 12));
        workspace.setOpaque(false);
        workspace.setBorder(BorderFactory.createEmptyBorder(14, 24, 10, 24));
        workspace.add(statusHud, BorderLayout.NORTH);
        workspace.add(viewportCardContainer, BorderLayout.CENTER);
        workspace.add(diagnosticPanel, BorderLayout.EAST);
        workspace.add(cameraControls, BorderLayout.SOUTH);

        add(workspace, BorderLayout.CENTER);
        add(statusPanel, BorderLayout.SOUTH);

        syncBoardViews();
    }

    /**
     * Starts the 3D render loop and automatically launches the hidden background webcam
     * for finger-controlled virtual mouse tracking.
     */
    public void activateView() {
        if (openGLCanvas != null) {
            openGLCanvas.startRenderLoop();
        } else if (software3DRenderer != null) {
            software3DRenderer.startRenderLoop();
        }
        startCamera();
    }

    public Container getContentPane() {
        return this;
    }

    private OpenGLCanvas createOpenGLCanvasSafely(Supplier<OpenGLCanvas> canvasFactory) {
        String rendererProp = System.getProperty("archess.renderer", "software");
        if (!"opengl".equalsIgnoreCase(rendererProp)) {
            LOGGER.info("Software 3D AR renderer active (set -Darchess.renderer=opengl to request LWJGL OpenGL).");
            return null;
        }
        try {
            OpenGLCanvas canvas = canvasFactory.get();
            if (canvas != null) {
                canvas.setGraphicsListener(this);
            }
            return canvas;
        } catch (Throwable t) {
            LOGGER.log(Level.SEVERE, "LWJGL/OpenGL initialization failed; switching to Java 21 Software3DRenderer.", t);
            t.printStackTrace(System.err);
            return null;
        }
    }

    public synchronized void startCamera() {
        if (cameraCapture.isRunning() || !cameraStarting.compareAndSet(false, true)) {
            return;
        }
        cameraControls.getStartCameraButton().setEnabled(false);
        cameraControls.getStopCameraButton().setEnabled(true);
        statusHud.setCameraState("CONNECTING...", ACCENT_CYAN);
        statusPanel.setStatus("CONNECTING WEBCAM...", ACCENT_CYAN);

        handTracker.start(this);
        cameraCapture.startCapture(this);
    }

    public synchronized void stopCamera() {
        cameraStarting.set(false);
        virtualMouseButtonDown = false;
        cameraCapture.stopCapture();
        handTracker.stop();
        clearSelectionState();
        if (openGLCanvas != null) {
            openGLCanvas.clearCameraBackground();
        }
        if (software3DRenderer != null) {
            software3DRenderer.clearCameraOverlay();
        }
        applyStoppedCameraUi();
    }

    /**
     * Toggles CAMERA VIEW visibility [ON / OFF] without stopping or interrupting
     * background webcam capture, ONNX inference, or virtual mouse tracking.
     */
    public void toggleCameraView() {
        setCameraViewVisible(!cameraViewVisible);
    }

    public synchronized void setCameraViewVisible(boolean visible) {
        this.cameraViewVisible = visible;
        cameraCapture.setBackgroundOnly(!visible);
        if (software3DRenderer != null) {
            software3DRenderer.setCameraViewVisible(visible);
        }
        cameraControls.setCameraViewVisible(visible);
        if (visible && !cameraCapture.isRunning() && !cameraStarting.get()) {
            startCamera();
        }
        updateCameraStatusLabels();
    }

    public boolean isCameraViewVisible() {
        return cameraViewVisible;
    }

    private void updateCameraStatusLabels() {
        if (cameraErrorActive && !cameraCapture.isRunning()) {
            statusHud.setCameraState("CAMERA ERROR", ACCENT_RED);
            statusPanel.setStatus("CAMERA ERROR | PHYSICAL MOUSE FALLBACK ACTIVE", ACCENT_RED);
            return;
        }
        if (cameraCapture.isRunning()) {
            String msg = cameraViewVisible ? "CAMERA VIEW VISIBLE" : "CAMERA RUNNING IN BACKGROUND";
            statusHud.setCameraState(msg, cameraViewVisible ? ACCENT_CYAN : ACCENT_EMERALD);
            statusPanel.setStatus(msg + " | FINGER VIRTUAL MOUSE ACTIVE",
                    cameraViewVisible ? ACCENT_CYAN : ACCENT_EMERALD);
        }
    }

    public void toggleDiagnostics() {
        boolean visible = !diagnosticPanel.isVisible();
        diagnosticPanel.setVisible(visible);
        revalidate();
        repaint();
    }

    public void toggleHandLandmarks() {
        if (software3DRenderer != null) {
            software3DRenderer.setShowHandLandmarks(cameraControls.getShowLandmarksCheckBox().isSelected());
        }
    }

    public void adjustPinchSensitivity(float delta) {
        var pd = handTracker.getPinchDetector();
        pd.adjustSensitivity(delta);
        diagnosticPanel.setThresholdDisplay(pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold());
        statusPanel.setStatus(String.format("PINCH THRESHOLDS UPDATED: START %.2f / RELEASE %.2f",
                pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold()), ACCENT_CYAN);
    }

    public void calibratePinchSensitivity() {
        var pd = handTracker.getPinchDetector();
        if (pd.calibrateFromCurrentHand()) {
            diagnosticPanel.setThresholdDisplay(pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold());
            statusPanel.setStatus(String.format("PINCH CALIBRATED FROM LIVE HAND: START %.2f / RELEASE %.2f",
                    pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold()), ACCENT_EMERALD);
        } else {
            statusPanel.setStatus("CALIBRATION REQUIRES AN ACTIVE HAND IN VIEW", ACCENT_AMBER);
        }
    }

    public void undoMove() {
        if (chessGame.undo()) {
            clearSelectionState();
            syncBoardViews();
            statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "MOVE UNDONE", ACCENT_CYAN);
        }
    }

    public void restartGame() {
        chessGame.restart();
        clearSelectionState();
        syncBoardViews();
        statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "GAME RESTARTED", ACCENT_CYAN);
    }

    public void shutdownPanel() {
        cameraStarting.set(false);
        releaseAllResources();
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException ignored) {
            // Shutdown already in progress
        }
    }

    public void returnToHome() {
        shutdownPanel();
        if (welcomeFrame != null) {
            welcomeFrame.showWelcomeScreen();
        }
    }

    private void releaseAllResources() {
        cameraCapture.stopCapture();
        handTracker.stop();
        if (openGLCanvas != null) {
            openGLCanvas.shutdown();
        }
        if (software3DRenderer != null) {
            software3DRenderer.shutdown();
        }
    }

    // --- CameraCapture.CaptureListener ---

    @Override
    public void onCameraConnected(int width, int height) {
        cameraStarting.set(false);
        cameraErrorActive = false;
        if (!isDisplayable()) {
            return;
        }
        cameraControls.getStartCameraButton().setEnabled(false);
        cameraControls.getStopCameraButton().setEnabled(true);
        cameraCapture.setBackgroundOnly(!cameraViewVisible);
        if (software3DRenderer != null) {
            software3DRenderer.setCameraViewVisible(cameraViewVisible);
        }
        cameraControls.setCameraViewVisible(cameraViewVisible);
        diagnosticPanel.setCameraActive(true);
        updateCameraStatusLabels();
    }

    @Override
    public void onFrameCaptured(BufferedImage frame) {
        if (!isDisplayable() || !cameraViewVisible) {
            return;
        }
        if (software3DRenderer != null) {
            software3DRenderer.updateCameraFrame(frame);
        }
    }

    @Override
    public void onCameraStopped() {
        cameraStarting.set(false);
        cameraViewVisible = false;
        virtualMouseButtonDown = false;
        if (!isDisplayable()) {
            return;
        }
        if (software3DRenderer != null) {
            software3DRenderer.setCameraViewVisible(false);
            software3DRenderer.updateVirtualCursor(false, 0.5f, 0.5f, false);
        }
        cameraControls.setCameraViewVisible(false);
        if (dragging || selectedPiece != null) {
            clearSelectionState();
            syncInteractionToRenderers(0.0f, 0.0f);
            diagnosticPanel.setReleaseStatus("CANCELLED", false);
        }
        applyStoppedCameraUi();
    }

    @Override
    public void onCameraError(String errorDetail) {
        cameraStarting.set(false);
        cameraErrorActive = true;
        cameraViewVisible = false;
        virtualMouseButtonDown = false;
        if (!isDisplayable()) {
            return;
        }
        handTracker.stop();
        if (software3DRenderer != null) {
            software3DRenderer.setCameraViewVisible(false);
            software3DRenderer.updateVirtualCursor(false, 0.5f, 0.5f, false);
        }
        cameraControls.setCameraViewVisible(false);
        if (dragging || selectedPiece != null) {
            clearSelectionState();
            syncInteractionToRenderers(0.0f, 0.0f);
            diagnosticPanel.setReleaseStatus("CANCELLED", false);
        }
        cameraControls.getStartCameraButton().setEnabled(true);
        cameraControls.getStopCameraButton().setEnabled(false);
        statusHud.setCameraState("CAMERA ERROR", ACCENT_RED);
        statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "PHYSICAL MOUSE READY", ACCENT_CYAN);
        statusPanel.setStatus("CAMERA ERROR (" + errorDetail + ") | PHYSICAL MOUSE FALLBACK ACTIVE", ACCENT_RED);
    }

    // --- OpenGLCanvas.GraphicsListener ---

    @Override
    public void onGraphicsInitialized(String glInfo) {
        if (!isDisplayable()) {
            return;
        }
        statusHud.setModeText("3D OPENGL AR (" + glInfo + ")", ACCENT_EMERALD);
        syncBoardViews();
    }

    @Override
    public void onGraphicsError(String errorMessage) {
        if (!isDisplayable()) {
            return;
        }
        LOGGER.log(Level.SEVERE, "OpenGL runtime error: {0}", errorMessage);
        statusHud.setModeText(Software3DRenderer.MODE_STATUS_TEXT, ACCENT_CYAN);
        this.software3DRenderer = new Software3DRenderer();
        this.software3DRenderer.setPointerListener(this);
        viewportCardContainer.removeAll();
        viewportCardContainer.add(software3DRenderer, BorderLayout.CENTER);
        viewportCardContainer.revalidate();
        viewportCardContainer.repaint();
        software3DRenderer.startRenderLoop();
        syncBoardViews();
    }

    // --- Software3DRenderer.PointerListener (shared by Virtual Mouse & Physical Mouse) ---

    @Override
    public void onPointerMove(float normX, float normY) {
        float[] mapped = mapNormalizedPoint(normX, normY);
        int fileIdx = (int) mapped[0];
        int rankIdx = (int) mapped[1];
        if (software3DRenderer != null) {
            software3DRenderer.setHoverSquare(fileIdx, rankIdx);
            software3DRenderer.requestCanvasRepaint();
        }
    }

    @Override
    public void onPointerLeftDown(float normX, float normY) {
        float[] mapped = mapNormalizedPoint(normX, normY);
        int fileIdx = (int) mapped[0];
        int rankIdx = (int) mapped[1];
        float worldX = mapped[2];
        float worldZ = mapped[3];
        if (software3DRenderer != null) {
            software3DRenderer.setHoverSquare(fileIdx, rankIdx);
        }

        if (selectedPiece != null && !dragging && selectedByClickIdle) {
            if (fileIdx == selectedFile && rankIdx == selectedRank) {
                clearSelectionState();
                syncInteractionToRenderers(0.0f, 0.0f);
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus("DESELECTED", false);
                statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "DESELECTED", ACCENT_CYAN);
                return;
            }
            ChessPiece directHoverPiece = chessGame.getPiece(fileIdx, rankIdx);
            boolean clickedAnotherFriendlyPiece = directHoverPiece != null
                    && directHoverPiece.getColor() == chessGame.getCurrentTurn()
                    && !isLegalDestination(fileIdx, rankIdx);
            if (!clickedAnotherFriendlyPiece) {
                int[] resolvedLegal = resolveLegalDestinationSquare(fileIdx, rankIdx, worldX, worldZ);
                if (resolvedLegal != null) {
                    commitOrRejectMove(resolvedLegal[0], resolvedLegal[1]);
                    return;
                }
            }
        }

        if (dragging && selectedPiece != null) {
            return;
        }

        int[] pickSquare = resolveSelectablePieceSquare(fileIdx, rankIdx, worldX, worldZ);
        if (pickSquare != null) {
            int pickFile = pickSquare[0];
            int pickRank = pickSquare[1];
            ChessPiece candidate = chessGame.getPiece(pickFile, pickRank);
            if (candidate != null && candidate.getColor() == chessGame.getCurrentTurn()) {
                this.selectedFile = pickFile;
                this.selectedRank = pickRank;
                this.selectedPiece = candidate;
                this.activeLegalMoves = chessGame.getLegalMovesFrom(pickFile, pickRank);
                this.dragging = true;
                this.selectedByClickIdle = false;
                this.pressWorldX = worldX;
                this.pressWorldZ = worldZ;
                if (software3DRenderer != null) {
                    software3DRenderer.setHoverSquare(pickFile, pickRank);
                }
                syncInteractionToRenderers(worldX, worldZ);
                diagnosticPanel.setInteractionValues(candidate.getDisplayName(), true);
                diagnosticPanel.setReleaseStatus("MOUSE DOWN", true);
                statusHud.setPieceAndAction(candidate.getDisplayName(), ACCENT_EMERALD, "PIECE SELECTED", ACCENT_CYAN);
                return;
            }
        }

        ChessPiece directPiece = chessGame.getPiece(fileIdx, rankIdx);
        clearSelectionState();
        syncInteractionToRenderers(0.0f, 0.0f);
        diagnosticPanel.setInteractionValues("NONE", false);
        diagnosticPanel.setReleaseStatus("--", false);
        statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED,
                (directPiece != null) ? "OPPONENT PIECE" : "EMPTY SQUARE", ACCENT_AMBER);
    }

    @Override
    public void onPointerLeftDrag(float normX, float normY) {
        float[] mapped = mapNormalizedPoint(normX, normY);
        int fileIdx = (int) mapped[0];
        int rankIdx = (int) mapped[1];
        float worldX = mapped[2];
        float worldZ = mapped[3];
        if (software3DRenderer != null) {
            software3DRenderer.setHoverSquare(fileIdx, rankIdx);
        }
        if (dragging && selectedPiece != null) {
            syncInteractionToRenderers(worldX, worldZ);
            diagnosticPanel.setInteractionValues(selectedPiece.getDisplayName(), true);
            diagnosticPanel.setReleaseStatus("DRAGGING", true);
            statusHud.setPieceAndAction(selectedPiece.getDisplayName(), ACCENT_EMERALD,
                    "DRAGGING " + selectedPiece.getDisplayName(), ACCENT_CYAN);
        }
    }

    @Override
    public void onPointerLeftUp(float normX, float normY) {
        float[] mapped = mapNormalizedPoint(normX, normY);
        int fileIdx = (int) mapped[0];
        int rankIdx = (int) mapped[1];
        float worldX = mapped[2];
        float worldZ = mapped[3];
        if (software3DRenderer != null) {
            software3DRenderer.setHoverSquare(fileIdx, rankIdx);
        }
        if (selectedPiece != null && dragging) {
            if (fileIdx == selectedFile && rankIdx == selectedRank) {
                keepPieceSelectedIdle();
                return;
            }
            int[] resolvedLegal = resolveLegalDestinationSquare(fileIdx, rankIdx, worldX, worldZ);
            if (resolvedLegal != null) {
                commitOrRejectMove(resolvedLegal[0], resolvedLegal[1]);
                return;
            }
            if (Math.hypot(worldX - pressWorldX, worldZ - pressWorldZ) < CLICK_DRAG_DEADZONE_WORLD) {
                // Minor border tremor right around the pinched piece counts as click-select, not an illegal move
                keepPieceSelectedIdle();
                return;
            }
            commitOrRejectMove(fileIdx, rankIdx);
        } else {
            diagnosticPanel.setInteractionValues(selectedPiece != null ? selectedPiece.getDisplayName() : "NONE", false);
        }
    }

    private void keepPieceSelectedIdle() {
        this.dragging = false;
        this.selectedByClickIdle = true;
        syncInteractionToRenderers(0.0f, 0.0f);
        diagnosticPanel.setInteractionValues(selectedPiece.getDisplayName(), false);
        diagnosticPanel.setReleaseStatus("SELECTED", true);
        statusHud.setPieceAndAction(selectedPiece.getDisplayName(), ACCENT_EMERALD,
                "READY (CLICK TARGET OR SAME SQUARE TO DESELECT)", ACCENT_CYAN);
    }

    private int[] resolveSelectablePieceSquare(int fileIdx, int rankIdx, float worldX, float worldZ) {
        ChessPiece direct = chessGame.getPiece(fileIdx, rankIdx);
        if (direct != null) {
            return (direct.getColor() == chessGame.getCurrentTurn())
                    ? new int[]{fileIdx, rankIdx}
                    : null;
        }
        ChessPiece.Color turn = chessGame.getCurrentTurn();
        int bestFile = -1;
        int bestRank = -1;
        float bestDistSq = Float.MAX_VALUE;
        for (int df = -1; df <= 1; df++) {
            for (int dr = -1; dr <= 1; dr++) {
                if (df == 0 && dr == 0) {
                    continue;
                }
                int nf = fileIdx + df;
                int nr = rankIdx + dr;
                if (nf < 0 || nf >= 8 || nr < 0 || nr >= 8) {
                    continue;
                }
                ChessPiece neighbor = chessGame.getPiece(nf, nr);
                if (neighbor != null && neighbor.getColor() == turn
                        && isWithinSquareSnap(nf, nr, worldX, worldZ, PIECE_SELECT_BORDER_SNAP)) {
                    float distSq = distanceSqToSquareCenter(nf, nr, worldX, worldZ);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        bestFile = nf;
                        bestRank = nr;
                    }
                }
            }
        }
        return (bestFile >= 0) ? new int[]{bestFile, bestRank} : null;
    }

    private int[] resolveLegalDestinationSquare(int fileIdx, int rankIdx, float worldX, float worldZ) {
        if (isLegalDestination(fileIdx, rankIdx)) {
            return new int[]{fileIdx, rankIdx};
        }
        int bestFile = -1;
        int bestRank = -1;
        float bestDistSq = Float.MAX_VALUE;
        for (ChessMove move : activeLegalMoves) {
            int tf = move.getToFile();
            int tr = move.getToRank();
            if (isWithinSquareSnap(tf, tr, worldX, worldZ, DROP_TARGET_BORDER_SNAP)) {
                float distSq = distanceSqToSquareCenter(tf, tr, worldX, worldZ);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestFile = tf;
                    bestRank = tr;
                }
            }
        }
        return (bestFile >= 0) ? new int[]{bestFile, bestRank} : null;
    }

    private static boolean isWithinSquareSnap(int fileIdx, int rankIdx, float worldX, float worldZ, float snap) {
        float cx = fileIdx - 3.5f;
        float cz = 3.5f - rankIdx;
        return Math.abs(worldX - cx) <= 0.5f + snap && Math.abs(worldZ - cz) <= 0.5f + snap;
    }

    private static float distanceSqToSquareCenter(int fileIdx, int rankIdx, float worldX, float worldZ) {
        float dx = worldX - (fileIdx - 3.5f);
        float dz = worldZ - (3.5f - rankIdx);
        return dx * dx + dz * dz;
    }

    private void commitOrRejectMove(int toFile, int toRank) {
        String pieceName = selectedPiece.getDisplayName();
        int fromF = selectedFile;
        int fromR = selectedRank;
        boolean moved = chessGame.tryMove(fromF, fromR, toFile, toRank);
        clearSelectionState();
        syncBoardViews();
        diagnosticPanel.setInteractionValues("NONE", false);
        diagnosticPanel.setReleaseStatus(moved ? "SUCCESS" : "ILLEGAL MOVE", moved);
        if (moved) {
            statusHud.setPieceAndAction(pieceName, ACCENT_EMERALD, "MOVE SUCCESSFUL", ACCENT_EMERALD);
        } else {
            statusHud.setPieceAndAction(pieceName, ACCENT_AMBER, "ILLEGAL MOVE – RESTORED", ACCENT_RED);
        }
    }

    private boolean isLegalDestination(int fileIdx, int rankIdx) {
        for (ChessMove m : activeLegalMoves) {
            if (m.getToFile() == fileIdx && m.getToRank() == rankIdx) {
                return true;
            }
        }
        return false;
    }

    private float[] mapNormalizedPoint(float nx, float ny) {
        if (software3DRenderer != null) {
            return software3DRenderer.mapScreenToBoard(nx, ny);
        }
        int f = clampIndex((int) Math.floor(nx * 8.0f));
        int r = clampIndex(7 - (int) Math.floor(ny * 8.0f));
        float wx = (nx - 0.5f) * 8.0f * Chessboard3D.SQUARE_SIZE;
        float wz = (ny - 0.5f) * 8.0f * Chessboard3D.SQUARE_SIZE;
        return new float[]{f, r, wx, wz};
    }

    // --- HandTracker.TrackingListener ---

    @Override
    public void onTrackingUpdated(HandTrackingResult result) {
        SwingUtilities.invokeLater(() -> {
            if (isDisplayable()) {
                handleTrackingResult(result);
            }
        });
    }

    /**
     * Converts finger-tracking updates into virtual mouse cursor movement and
     * single-edge left mouse button DOWN / DRAG / UP events.
     */
    public void handleTrackingResult(HandTrackingResult result) {
        if (result == null) {
            return;
        }
        if (software3DRenderer != null) {
            software3DRenderer.updateTracking(result);
        }

        HandStatus handStatus = result.getHandStatus();
        GestureState gesture = result.getGestureState();

        Color handColor = switch (handStatus) {
            case HAND_DETECTED, TRACKING -> ACCENT_EMERALD;
            case HAND_LOST -> ACCENT_RED;
            case HAND_NOT_DETECTED -> TEXT_MUTED;
        };
        Color gestureColor = switch (gesture) {
            case PINCH_DETECTED, PINCH_HOLDING -> ACCENT_EMERALD;
            case PINCH_CONFIRMING, RELEASE_CONFIRMING -> ACCENT_AMBER;
            default -> Color.WHITE;
        };
        statusHud.setHandState(handStatus.getDisplayName(), handColor,
                gesture.getDisplayName(), gestureColor, result.getHandCount());

        if (handStatus == HandStatus.HAND_LOST || handStatus == HandStatus.HAND_NOT_DETECTED) {
            virtualMouseButtonDown = false;
            if (software3DRenderer != null) {
                software3DRenderer.updateVirtualCursor(false, 0.5f, 0.5f, false);
                software3DRenderer.setHoverSquare(-1, -1);
            }
            diagnosticPanel.setTrackingValues(
                    handStatus == HandStatus.HAND_LOST ? "LOST" : "NOT DETECTED", handColor,
                    0, -1.0f, 0, "--, --", "--, --", -1.0f,
                    result.getPinchStartThreshold(), result.getPinchReleaseThreshold(),
                    "HIDDEN", TEXT_MUTED,
                    0, result.getRequiredPinchFrames(),
                    0, result.getRequiredReleaseFrames(),
                    "--"
            );
            diagnosticPanel.setFpsValues(
                    cameraCapture.getCameraFps(),
                    handTracker.getTrackingFps(),
                    (software3DRenderer != null) ? software3DRenderer.getRenderFps() : 0.0
            );
            if (dragging || selectedPiece != null) {
                clearSelectionState();
                syncInteractionToRenderers(0.0f, 0.0f);
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus("CANCELLED", false);
                statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED,
                        (handStatus == HandStatus.HAND_LOST) ? "TRACKING LOST – CANCELLED" : "READY", ACCENT_AMBER);
            }
            return;
        }

        if (!result.hasCursor()
                || !Float.isFinite(result.getSmoothedIndexX())
                || !Float.isFinite(result.getSmoothedIndexY())) {
            virtualMouseButtonDown = false;
            if (software3DRenderer != null) {
                software3DRenderer.updateVirtualCursor(false, 0.5f, 0.5f, false);
            }
            if (dragging || selectedPiece != null) {
                clearSelectionState();
                syncInteractionToRenderers(0.0f, 0.0f);
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus("CANCELLED", false);
                statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "INVALID TRACKING – CANCELLED", ACCENT_RED);
            }
            return;
        }

        float nx = result.getSmoothedIndexX();
        float ny = result.getSmoothedIndexY();
        float[] mapped = mapNormalizedPoint(nx, ny);
        int fileIdx = (int) mapped[0];
        int rankIdx = (int) mapped[1];

        if (gesture == GestureState.PINCH_DETECTED) {
            if (!virtualMouseButtonDown) {
                virtualMouseButtonDown = true;
                if (software3DRenderer != null) {
                    software3DRenderer.updateVirtualCursor(true, nx, ny, true);
                }
                onPointerLeftDown(nx, ny);
            } else {
                if (software3DRenderer != null) {
                    software3DRenderer.updateVirtualCursor(true, nx, ny, true);
                }
                onPointerLeftDrag(nx, ny);
            }
        } else if (gesture == GestureState.PINCH_HOLDING || gesture == GestureState.RELEASE_CONFIRMING) {
            if (software3DRenderer != null) {
                software3DRenderer.updateVirtualCursor(true, nx, ny, virtualMouseButtonDown);
            }
            if (virtualMouseButtonDown) {
                onPointerLeftDrag(nx, ny);
            } else {
                onPointerMove(nx, ny);
            }
        } else if (gesture == GestureState.PINCH_RELEASED) {
            boolean wasDown = virtualMouseButtonDown;
            virtualMouseButtonDown = false;
            if (software3DRenderer != null) {
                software3DRenderer.updateVirtualCursor(true, nx, ny, false);
            }
            if (wasDown) {
                onPointerLeftUp(nx, ny);
            } else {
                onPointerMove(nx, ny);
            }
        } else {
            virtualMouseButtonDown = false;
            if (software3DRenderer != null) {
                software3DRenderer.updateVirtualCursor(true, nx, ny, false);
            }
            if (dragging) {
                clearSelectionState();
                syncInteractionToRenderers(0.0f, 0.0f);
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus("CANCELLED", false);
            }
            onPointerMove(nx, ny);
        }

        if (diagnosticPanel.isVisible()) {
            String squareCoord = "" + (char) ('A' + fileIdx) + (rankIdx + 1);
            String thumbStr = result.getHands().isEmpty() ? "--, --"
                    : String.format("%.3f, %.3f", result.getHands().get(0).getThumbTipX(), result.getHands().get(0).getThumbTipY());
            String indexStr = String.format("%.3f, %.3f", nx, ny);
            float conf = result.getHands().isEmpty() ? -1.0f : result.getHands().get(0).getConfidence();
            String indicatorAndState = Software3DRenderer.getIndicatorStateLabel(gesture);
            diagnosticPanel.setTrackingValues(
                    "VIRTUAL MOUSE", ACCENT_EMERALD,
                    result.getHandCount(),
                    conf,
                    result.getLandmarkCount(),
                    thumbStr, indexStr,
                    result.getNormalizedPinchDistance(),
                    result.getPinchStartThreshold(),
                    result.getPinchReleaseThreshold(),
                    indicatorAndState, gestureColor,
                    result.getPinchConfirmFrames(), result.getRequiredPinchFrames(),
                    result.getReleaseConfirmFrames(), result.getRequiredReleaseFrames(),
                    squareCoord
            );
            diagnosticPanel.setFpsValues(
                    cameraCapture.getCameraFps(),
                    handTracker.getTrackingFps(),
                    (software3DRenderer != null) ? software3DRenderer.getRenderFps() : 0.0
            );
        }
    }

    private void syncBoardViews() {
        if (openGLCanvas != null) {
            ChessScene scene = openGLCanvas.getRenderer().getScene();
            scene.syncFromBoard(chessGame.getBoardSnapshot());
            scene.setInteractionState(selectedFile, selectedRank, activeLegalMoves, dragging, 0.0f, 0.0f);
        }
        if (software3DRenderer != null) {
            software3DRenderer.updateBoardSnapshot(chessGame.getBoardSnapshot());
            software3DRenderer.setInteractionState(selectedFile, selectedRank, activeLegalMoves, dragging, 0.0f, 0.0f);
        }
        cameraControls.getUndoButton().setEnabled(chessGame.canUndo());

        GameState gs = chessGame.getGameState();
        Color resultColor = switch (gs) {
            case ACTIVE -> ACCENT_EMERALD;
            case CHECK -> ACCENT_AMBER;
            case CHECKMATE, STALEMATE -> ACCENT_RED;
        };
        statusHud.setChessMatchState(
                chessGame.getCurrentTurn().name(),
                chessGame.getLastMoveText(),
                gs.name(),
                resultColor
        );
    }

    private void syncInteractionToRenderers(float worldX, float worldZ) {
        if (openGLCanvas != null) {
            openGLCanvas.getRenderer().getScene().setInteractionState(
                    selectedFile, selectedRank, activeLegalMoves, dragging, worldX, worldZ
            );
        }
        if (software3DRenderer != null) {
            software3DRenderer.setInteractionState(
                    selectedFile, selectedRank, activeLegalMoves, dragging, worldX, worldZ
            );
        }
    }

    private void clearSelectionState() {
        this.selectedFile = -1;
        this.selectedRank = -1;
        this.selectedPiece = null;
        this.activeLegalMoves = List.of();
        this.dragging = false;
        this.selectedByClickIdle = false;
        this.pressWorldX = 0.0f;
        this.pressWorldZ = 0.0f;
    }

    private void applyStoppedCameraUi() {
        cameraControls.getStartCameraButton().setEnabled(true);
        cameraControls.getStopCameraButton().setEnabled(false);
        statusHud.setCameraState("OFF", ACCENT_AMBER);
        statusHud.setHandState("HAND NOT DETECTED", TEXT_MUTED, "NO PINCH", TEXT_MUTED, 0);
        diagnosticPanel.setCameraActive(false);
        diagnosticPanel.setTrackingValues("LOST", TEXT_MUTED, 0, "--, --", "--, --", -1.0f, "NO PINCH", TEXT_MUTED, "--");
        diagnosticPanel.setInteractionValues("NONE", false);
        diagnosticPanel.setReleaseStatus("--", false);
        diagnosticPanel.setFpsValues(0.0, 0.0, (software3DRenderer != null) ? software3DRenderer.getRenderFps() : 0.0);
        statusPanel.setStatus(
                (openGLCanvas != null)
                        ? "CAMERA OFF | 3D BOARD READY"
                        : "CAMERA OFF | " + Software3DRenderer.MODE_STATUS_TEXT,
                (openGLCanvas != null) ? ACCENT_AMBER : ACCENT_CYAN
        );
    }

    private static int clampIndex(int idx) {
        return Math.max(0, Math.min(7, idx));
    }

    public ChessGame getChessGame() {
        return chessGame;
    }

    public StatusHUD getStatusHud() {
        return statusHud;
    }

    public JButton getCameraViewToggleButton() {
        return cameraControls.getCameraViewToggleButton();
    }

    public JButton getStartCameraButton() {
        return cameraControls.getStartCameraButton();
    }

    public JButton getStopCameraButton() {
        return cameraControls.getStopCameraButton();
    }

    public JButton getUndoButton() {
        return cameraControls.getUndoButton();
    }

    public JButton getRestartButton() {
        return cameraControls.getRestartButton();
    }

    public JButton getBackToHomeButton() {
        return cameraControls.getBackToHomeButton();
    }

    public OpenGLCanvas getOpenGLCanvas() {
        return openGLCanvas;
    }

    public Software3DRenderer getSoftware3DRenderer() {
        return software3DRenderer;
    }

    public DiagnosticPanel getDiagnosticPanel() {
        return diagnosticPanel;
    }

    public JButton getDiagnosticsButton() {
        return cameraControls.getDiagnosticsButton();
    }

    public javax.swing.JCheckBox getShowLandmarksCheckBox() {
        return cameraControls.getShowLandmarksCheckBox();
    }

    public CameraCapture getCameraCapture() {
        return cameraCapture;
    }

    public HandTracker getHandTracker() {
        return handTracker;
    }
}
