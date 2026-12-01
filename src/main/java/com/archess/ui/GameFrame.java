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
 * Embedded AR CHESS gameplay &amp; webcam workspace panel hosted directly inside
 * the single main {@link WelcomeFrame} window (strict single-window architecture):
 * <ul>
 *   <li>Top-down 3D chessboard &amp; 32 pieces ({@link Software3DRenderer})</li>
 *   <li>Embedded live OpenCV webcam background when Start Camera is clicked</li>
 *   <li>ONNX 21-landmark hand skeleton, WHITE/YELLOW/GREEN midpoint pinch indicator, and move validation</li>
 *   <li>Full chess rules engine ({@link ChessGame}), {@link StatusHUD}, and {@link DiagnosticPanel}</li>
 * </ul>
 */
public class GameFrame extends JPanel
        implements CameraCapture.CaptureListener, OpenGLCanvas.GraphicsListener, HandTracker.TrackingListener {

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

    private int selectedFile = -1;
    private int selectedRank = -1;
    private ChessPiece selectedPiece = null;
    private List<ChessMove> activeLegalMoves = List.of();
    private boolean dragging = false;

    public GameFrame(WelcomeFrame welcomeFrame) {
        this(welcomeFrame, OpenGLCanvas::new);
    }

    GameFrame(WelcomeFrame welcomeFrame, Supplier<OpenGLCanvas> canvasFactory) {
        super(new BorderLayout());
        setBackground(BG_NAVY);
        setOpaque(true);

        this.welcomeFrame = welcomeFrame;
        this.openGLCanvas = createOpenGLCanvasSafely(canvasFactory);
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
                e -> startCamera(),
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
     * Starts the embedded 3D render loop when this panel becomes active inside the main window.
     */
    public void activateView() {
        if (openGLCanvas != null) {
            openGLCanvas.startRenderLoop();
        } else if (software3DRenderer != null) {
            software3DRenderer.startRenderLoop();
        }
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
        if (!isDisplayable()) {
            return;
        }
        cameraControls.getStartCameraButton().setEnabled(false);
        cameraControls.getStopCameraButton().setEnabled(true);
        statusHud.setCameraState("ON (" + width + "x" + height + ")", ACCENT_EMERALD);
        diagnosticPanel.setCameraActive(true);
        statusPanel.setStatus("CAMERA ON (" + width + " x " + height + ") | HAND TRACKING ACTIVE", ACCENT_EMERALD);
    }

    @Override
    public void onFrameCaptured(BufferedImage frame) {
        if (!isDisplayable()) {
            return;
        }
        if (openGLCanvas != null) {
            openGLCanvas.updateCameraBackground(frame);
        }
        if (software3DRenderer != null) {
            software3DRenderer.updateCameraFrame(frame);
        }
    }

    @Override
    public void onCameraStopped() {
        cameraStarting.set(false);
        if (!isDisplayable()) {
            return;
        }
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
        if (!isDisplayable()) {
            return;
        }
        handTracker.stop();
        if (dragging || selectedPiece != null) {
            clearSelectionState();
            syncInteractionToRenderers(0.0f, 0.0f);
            diagnosticPanel.setReleaseStatus("CANCELLED", false);
        }
        cameraControls.getStartCameraButton().setEnabled(true);
        cameraControls.getStopCameraButton().setEnabled(false);
        statusHud.setCameraState("ERROR", ACCENT_RED);
        statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "CAMERA ERROR", ACCENT_RED);
        statusPanel.setStatus("CAMERA ERROR: " + errorDetail, ACCENT_RED);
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
        viewportCardContainer.removeAll();
        viewportCardContainer.add(software3DRenderer, BorderLayout.CENTER);
        viewportCardContainer.revalidate();
        viewportCardContainer.repaint();
        software3DRenderer.startRenderLoop();
        syncBoardViews();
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
     * Processes a hand-tracking snapshot on the Swing EDT to drive pinch selection,
     * smoothed piece dragging, and validated chess moves.
     */
    public void handleTrackingResult(HandTrackingResult result) {
        if (result == null) {
            return;
        }
        if (DIAGNOSTICS_ENABLED) {
            LOGGER.info("[Pipeline 9-10] GameFrame tracking callback ts=" + result.getTimestampNanos()
                    + " status=" + result.getHandStatus() + " gesture=" + result.getGestureState());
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
            if (software3DRenderer != null) {
                software3DRenderer.setHoverSquare(-1, -1);
            }
            diagnosticPanel.setTrackingValues(
                    handStatus == HandStatus.HAND_LOST ? "LOST" : "NOT DETECTED", handColor,
                    0, -1.0f, 0, "--, --", "--, --", -1.0f,
                    result.getPinchStartThreshold(), result.getPinchReleaseThreshold(),
                    "IDLE", TEXT_MUTED,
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
                        (handStatus == HandStatus.HAND_LOST) ? "HAND LOST – CANCELLED" : "READY", ACCENT_AMBER);
            }
            return;
        }

        if (!result.hasCursor()
                || !Float.isFinite(result.getSmoothedIndexX())
                || !Float.isFinite(result.getSmoothedIndexY())) {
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
        int fileIdx;
        int rankIdx;
        float worldX;
        float worldZ;
        if (software3DRenderer != null) {
            float[] mapped = software3DRenderer.mapFingertipToBoard(nx, ny);
            fileIdx = (int) mapped[0];
            rankIdx = (int) mapped[1];
            worldX = mapped[2];
            worldZ = mapped[3];
            software3DRenderer.setHoverSquare(fileIdx, rankIdx);
        } else {
            fileIdx = clampIndex((int) Math.floor(nx * 8.0f));
            rankIdx = clampIndex(7 - (int) Math.floor(ny * 8.0f));
            worldX = (nx - 0.5f) * 8.0f * Chessboard3D.SQUARE_SIZE;
            worldZ = (ny - 0.5f) * 8.0f * Chessboard3D.SQUARE_SIZE;
        }
        String squareCoord = "" + (char) ('A' + fileIdx) + (rankIdx + 1);
        String thumbStr = result.getHands().isEmpty() ? "--, --"
                : String.format("%.3f, %.3f", result.getHands().get(0).getThumbTipX(), result.getHands().get(0).getThumbTipY());
        String indexStr = String.format("%.3f, %.3f", nx, ny);
        float conf = result.getHands().isEmpty() ? -1.0f : result.getHands().get(0).getConfidence();

        // Strict state machine:
        // IDLE -> PINCH_START_CONFIRMATION -> PIECE_SELECTED -> DRAGGING -> RELEASE_CONFIRMATION -> MOVE_VALIDATION -> IDLE
        if (gesture == GestureState.PINCH_CONFIRMING) {
            // Confirming deliberate pinch start: never select or move any piece yet
            if (!dragging && selectedPiece == null) {
                diagnosticPanel.setInteractionValues("NONE", false);
                statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED,
                        "CONFIRMING PINCH (" + result.getPinchConfirmFrames() + "/" + result.getRequiredPinchFrames() + ")",
                        ACCENT_AMBER);
            }
        } else if (gesture == GestureState.PINCH_DETECTED) {
            if (!this.dragging && this.selectedPiece == null) {
                ChessPiece candidate = chessGame.getPiece(fileIdx, rankIdx);
                if (candidate != null && candidate.getColor() == chessGame.getCurrentTurn()) {
                    this.selectedFile = fileIdx;
                    this.selectedRank = rankIdx;
                    this.selectedPiece = candidate;
                    this.activeLegalMoves = chessGame.getLegalMovesFrom(fileIdx, rankIdx);
                    this.dragging = true;
                    syncInteractionToRenderers(worldX, worldZ);
                    diagnosticPanel.setInteractionValues(candidate.getDisplayName(), true);
                    diagnosticPanel.setReleaseStatus("WAITING", true);
                    statusHud.setPieceAndAction(candidate.getDisplayName(), ACCENT_EMERALD,
                            "PIECE SELECTED", ACCENT_CYAN);
                } else {
                    clearSelectionState();
                    syncInteractionToRenderers(0.0f, 0.0f);
                    diagnosticPanel.setInteractionValues("NONE", false);
                    diagnosticPanel.setReleaseStatus("--", false);
                    statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED,
                            (candidate != null) ? "OPPONENT PIECE" : "EMPTY SQUARE", ACCENT_AMBER);
                }
            }
        } else if (gesture == GestureState.PINCH_HOLDING) {
            // Drag selected piece using index fingertip; unselected/open hands never pick up or move pieces
            if (dragging && selectedPiece != null) {
                syncInteractionToRenderers(worldX, worldZ);
                diagnosticPanel.setInteractionValues(selectedPiece.getDisplayName(), true);
                diagnosticPanel.setReleaseStatus("WAITING", true);
                statusHud.setPieceAndAction(selectedPiece.getDisplayName(), ACCENT_EMERALD,
                        "MOVING " + selectedPiece.getDisplayName(), ACCENT_CYAN);
            } else {
                diagnosticPanel.setInteractionValues("NONE", false);
            }
        } else if (gesture == GestureState.RELEASE_CONFIRMING) {
            // Require stable finger separation before committing move
            if (dragging && selectedPiece != null) {
                syncInteractionToRenderers(worldX, worldZ);
                diagnosticPanel.setInteractionValues(selectedPiece.getDisplayName(), true);
                diagnosticPanel.setReleaseStatus("CONFIRMING...", true);
                statusHud.setPieceAndAction(selectedPiece.getDisplayName(), ACCENT_EMERALD,
                        "CONFIRMING RELEASE (" + result.getReleaseConfirmFrames() + "/" + result.getRequiredReleaseFrames() + ")",
                        ACCENT_AMBER);
            }
        } else if (gesture == GestureState.PINCH_RELEASED) {
            // Confirmed PINCH_RELEASE event: validate and commit move exactly once
            if (selectedPiece != null && dragging) {
                String pieceName = selectedPiece.getDisplayName();
                int fromF = selectedFile;
                int fromR = selectedRank;
                boolean moved = chessGame.tryMove(fromF, fromR, fileIdx, rankIdx);
                if (DIAGNOSTICS_ENABLED) {
                    LOGGER.info("[Pipeline 15-16] Confirmed Release on " + squareCoord + " piece=" + pieceName + " moved=" + moved);
                }
                clearSelectionState();
                syncBoardViews();
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus(moved ? "SUCCESS" : "ILLEGAL MOVE", moved);
                if (moved) {
                    statusHud.setPieceAndAction(pieceName, ACCENT_EMERALD, "MOVE SUCCESSFUL", ACCENT_EMERALD);
                } else {
                    statusHud.setPieceAndAction(pieceName, ACCENT_AMBER, "ILLEGAL MOVE", ACCENT_RED);
                }
            } else {
                clearSelectionState();
                diagnosticPanel.setInteractionValues("NONE", false);
                if ("WAITING".equals(diagnosticPanel.getReleaseVal().getText())
                        || "CONFIRMING...".equals(diagnosticPanel.getReleaseVal().getText())) {
                    diagnosticPanel.setReleaseStatus("--", false);
                }
            }
        } else if (gesture == GestureState.NO_PINCH) {
            // Open hand: never commit a move without confirmed PINCH_RELEASED; clear any orphan drag safely
            if (selectedPiece != null || dragging) {
                clearSelectionState();
                syncInteractionToRenderers(0.0f, 0.0f);
                diagnosticPanel.setInteractionValues("NONE", false);
                diagnosticPanel.setReleaseStatus("CANCELLED", false);
                statusHud.setPieceAndAction("NO PIECE SELECTED", TEXT_MUTED, "CANCELLED", ACCENT_AMBER);
            } else if ("WAITING".equals(diagnosticPanel.getReleaseVal().getText())
                    || "CONFIRMING...".equals(diagnosticPanel.getReleaseVal().getText())) {
                diagnosticPanel.setReleaseStatus("--", false);
            }
        }

        String indicatorAndState = Software3DRenderer.getIndicatorStateLabel(gesture);
        diagnosticPanel.setTrackingValues(
                "DETECTED", ACCENT_EMERALD,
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
