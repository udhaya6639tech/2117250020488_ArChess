package com.archess.web;

import com.archess.engine.ChessGame;
import com.archess.engine.ChessGame.MoveOutcome;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import com.archess.engine.GameState;
import com.archess.handtracking.GestureState;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.dom.html.HTMLElement;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * TeaVM browser entry point for AR CHESS – Play Chess in the Real World.
 * Manages the 3D software renderer, original Java {@link ChessGame} engine,
 * deterministic webcam + MediaPipe 21-landmark hand-tracking lifecycle, and UI.
 */
public class WebMain {

    private enum CameraState {
        IDLE,
        REQUESTING,
        RUNNING,
        ERROR
    }

    private static final float PIECE_SELECT_BORDER_SNAP = 0.24f;
    private static final float DROP_TARGET_BORDER_SNAP = 0.20f;
    private static final float CLICK_DRAG_DEADZONE_WORLD = 0.20f;

    private final ChessGame chessGame = new ChessGame();
    private final Deque<ChessMove> redoStack = new ArrayDeque<>();

    private Web3DBoardView boardView;
    private WebHandTracker handTracker;

    // Selection & drag state
    private int selectedFile = -1;
    private int selectedRank = -1;
    private int hoverFile = -1;
    private int hoverRank = -1;
    private ChessPiece selectedPiece = null;
    private List<ChessMove> activeLegalMoves = List.of();
    private boolean pointerDown = false;
    private boolean dragging = false;
    private boolean selectedByClickIdle = false;
    private float pressWorldX = 0.0f;
    private float pressWorldZ = 0.0f;
    private float dragWorldX = 0.0f;
    private float dragWorldZ = 0.0f;

    // Camera orbit state (360-degree touch & mouse rotation)
    private boolean orbiting = false;
    private boolean touchOrbiting = false;
    private boolean touchPieceActive = false;
    private double lastOrbitX = 0.0;
    private double lastOrbitY = 0.0;
    private boolean topDownMode = false;

    // Pending promotion
    private int promoFromFile = -1;
    private int promoFromRank = -1;
    private int promoToFile = -1;
    private int promoToRank = -1;
    private boolean promoModalOpen = false;

    // Deterministic webcam & animation lifecycle
    private CameraState cameraState = CameraState.IDLE;
    private boolean cameraPreviewVisible = false;
    private boolean virtualPinchDown = false;
    private boolean animationLoopStarted = false;
    private long lastHandSampleMs = 0L;

    // Cached DOM elements
    private HTMLElement welcomeScreen;
    private HTMLElement gameScreen;
    private HTMLElement gameRoot;
    private HTMLCanvasElement boardCanvas;
    private HTMLElement statusTurnEl;
    private HTMLElement statusStateEl;
    private HTMLElement statusActionEl;
    private HTMLElement statusCameraEl;
    private HTMLElement statusHandEl;
    private HTMLElement statusGestureEl;
    private HTMLElement statusHandsEl;
    private HTMLElement statusPieceEl;
    private HTMLElement statusLastMoveEl;
    private HTMLElement statusFooterEl;
    private HTMLElement moveHistoryEl;
    private HTMLElement btnUndo;
    private HTMLElement btnRedo;
    private HTMLElement btnTrackingToggle;
    private HTMLElement btnCamToggle;
    private HTMLElement btnViewMode;
    private HTMLElement btnFullscreen;
    private HTMLElement pipContainer;
    private HTMLElement pinchThresholdEl;
    private HTMLElement errorBanner;
    private HTMLElement errorText;
    private HTMLElement promoModal;
    private HTMLElement gameOverBanner;
    private HTMLElement gameOverText;

    public static void main(String[] args) {
        new WebMain().init();
    }

    private void init() {
        welcomeScreen = BrowserInterop.byId("welcome-screen");
        gameScreen = BrowserInterop.byId("game-screen");
        gameRoot = BrowserInterop.byId("app-root");
        boardCanvas = BrowserInterop.canvasById("chess-canvas");

        statusTurnEl = BrowserInterop.byId("status-turn");
        statusStateEl = BrowserInterop.byId("status-state");
        statusActionEl = BrowserInterop.byId("status-action");
        statusCameraEl = BrowserInterop.byId("status-camera");
        statusHandEl = BrowserInterop.byId("status-hand");
        statusGestureEl = BrowserInterop.byId("status-gesture");
        statusHandsEl = BrowserInterop.byId("status-hands");
        statusPieceEl = BrowserInterop.byId("status-piece");
        statusLastMoveEl = BrowserInterop.byId("status-last-move");
        statusFooterEl = BrowserInterop.byId("status-footer-text");
        moveHistoryEl = BrowserInterop.byId("move-history-list");

        btnUndo = BrowserInterop.byId("btn-undo");
        btnRedo = BrowserInterop.byId("btn-redo");
        btnTrackingToggle = BrowserInterop.byId("btn-tracking-toggle");
        btnCamToggle = BrowserInterop.byId("btn-cam-toggle");
        btnViewMode = BrowserInterop.byId("btn-view-mode");
        btnFullscreen = BrowserInterop.byId("btn-fullscreen");
        pipContainer = BrowserInterop.byId("camera-pip");
        pinchThresholdEl = BrowserInterop.byId("pinch-threshold-label");
        errorBanner = BrowserInterop.byId("error-banner");
        errorText = BrowserInterop.byId("error-text");
        promoModal = BrowserInterop.byId("promotion-modal");
        gameOverBanner = BrowserInterop.byId("gameover-banner");
        gameOverText = BrowserInterop.byId("gameover-text");

        boardView = new Web3DBoardView(boardCanvas);
        HTMLCanvasElement previewCanvas = BrowserInterop.canvasById("webcam-preview-canvas");
        handTracker = new WebHandTracker("webcam-video", previewCanvas);

        bindUiEvents();
        bindCanvasEvents();
        syncAllUi("WHITE TO MOVE");

        HTMLElement loadingOverlay = BrowserInterop.byId("loading-overlay");
        if (loadingOverlay != null) {
            BrowserInterop.addClass(loadingOverlay, "hidden");
        }

        startAnimationLoop();
    }

    private void bindUiEvents() {
        BrowserInterop.on(BrowserInterop.byId("btn-start-game"), "click", e -> showGameScreen());
        BrowserInterop.on(BrowserInterop.byId("btn-back-welcome"), "click", e -> showWelcomeScreen());

        BrowserInterop.on(btnUndo, "click", e -> undoMove());
        BrowserInterop.on(btnRedo, "click", e -> redoMove());
        BrowserInterop.on(BrowserInterop.byId("btn-restart"), "click", e -> restartGame());
        BrowserInterop.on(BrowserInterop.byId("btn-gameover-restart"), "click", e -> restartGame());

        BrowserInterop.on(btnTrackingToggle, "click", e -> toggleTracking());
        BrowserInterop.on(btnCamToggle, "click", e -> toggleCameraPreview());
        BrowserInterop.on(BrowserInterop.byId("btn-retry-camera"), "click", e -> retryTracking());
        BrowserInterop.on(btnViewMode, "click", e -> toggleViewMode());
        BrowserInterop.on(BrowserInterop.byId("btn-reset-camera"), "click", e -> resetCameraView());
        BrowserInterop.on(btnFullscreen, "click", e -> BrowserInterop.toggleFullscreen(gameRoot));

        BrowserInterop.on(BrowserInterop.byId("btn-orbit-left"), "click", e -> boardView.orbit(-22f, 0f));
        BrowserInterop.on(BrowserInterop.byId("btn-orbit-right"), "click", e -> boardView.orbit(22f, 0f));
        BrowserInterop.on(BrowserInterop.byId("btn-orbit-up"), "click", e -> boardView.orbit(0f, 10f));
        BrowserInterop.on(BrowserInterop.byId("btn-orbit-down"), "click", e -> boardView.orbit(0f, -10f));
        BrowserInterop.on(BrowserInterop.byId("btn-zoom-in"), "click", e -> boardView.zoom(-1.2f));
        BrowserInterop.on(BrowserInterop.byId("btn-zoom-out"), "click", e -> boardView.zoom(1.2f));

        BrowserInterop.on(BrowserInterop.byId("btn-pinch-minus"), "click", e -> {
            handTracker.adjustSensitivity(-0.03f);
            updatePinchLabel();
        });
        BrowserInterop.on(BrowserInterop.byId("btn-pinch-plus"), "click", e -> {
            handTracker.adjustSensitivity(0.03f);
            updatePinchLabel();
        });
        BrowserInterop.on(BrowserInterop.byId("btn-pinch-calibrate"), "click", e -> {
            if (handTracker.calibrateFromCurrentHand()) {
                updatePinchLabel();
                setActionStatus("PINCH CALIBRATED FROM LIVE HAND", "emerald");
            } else {
                setActionStatus("SHOW HAND IN CAMERA TO CALIBRATE", "amber");
            }
        });
        BrowserInterop.on(BrowserInterop.byId("btn-dismiss-error"), "click", e -> hideError());

        BrowserInterop.on(BrowserInterop.byId("promo-queen"), "click", e -> completePromotion(Type.QUEEN));
        BrowserInterop.on(BrowserInterop.byId("promo-rook"), "click", e -> completePromotion(Type.ROOK));
        BrowserInterop.on(BrowserInterop.byId("promo-bishop"), "click", e -> completePromotion(Type.BISHOP));
        BrowserInterop.on(BrowserInterop.byId("promo-knight"), "click", e -> completePromotion(Type.KNIGHT));
    }

    private void bindCanvasEvents() {
        BrowserInterop.on(boardCanvas, "contextmenu", BrowserInterop::preventDefault);

        BrowserInterop.on(boardCanvas, "mousedown", e -> {
            int btn = BrowserInterop.mouseButton(e);
            double cx = BrowserInterop.clientX(e);
            double cy = BrowserInterop.clientY(e);
            float[] norm = toNormalizedCoords(cx, cy);

            if (btn == 2 || btn == 1) {
                orbiting = true;
                lastOrbitX = cx;
                lastOrbitY = cy;
                return;
            }
            if (btn == 0) {
                if (selectedPiece == null) {
                    float[] m = boardView.mapScreenToBoard(norm[0], norm[1]);
                    boolean hasFriendly = m != null && resolveSelectablePieceSquare(
                            (int) m[0], (int) m[1], m[2], m[3], chessGame.getCurrentTurn()) != null;
                    if (!hasFriendly) {
                        orbiting = true;
                        lastOrbitX = cx;
                        lastOrbitY = cy;
                        return;
                    }
                }
                onPointerDown(norm[0], norm[1], false);
            }
        });

        BrowserInterop.on(boardCanvas, "mousemove", e -> {
            double cx = BrowserInterop.clientX(e);
            double cy = BrowserInterop.clientY(e);
            if (orbiting) {
                float dx = (float) (cx - lastOrbitX);
                float dy = (float) (cy - lastOrbitY);
                lastOrbitX = cx;
                lastOrbitY = cy;
                boardView.orbit(-dx * 0.45f, dy * 0.35f);
                return;
            }
            float[] norm = toNormalizedCoords(cx, cy);
            onPointerMove(norm[0], norm[1]);
        });

        BrowserInterop.on(boardCanvas, "mouseup", e -> {
            int btn = BrowserInterop.mouseButton(e);
            if (orbiting && (btn == 2 || btn == 1 || btn == 0)) {
                orbiting = false;
                if (btn != 0 || !pointerDown) {
                    return;
                }
            }
            if (btn == 0) {
                float[] norm = toNormalizedCoords(BrowserInterop.clientX(e), BrowserInterop.clientY(e));
                onPointerUp(norm[0], norm[1]);
            }
        });

        BrowserInterop.on(boardCanvas, "mouseleave", e -> {
            orbiting = false;
            hoverFile = -1;
            hoverRank = -1;
            syncSelectionToView();
        });

        BrowserInterop.on(boardCanvas, "wheel", e -> {
            BrowserInterop.preventDefault(e);
            double dy = BrowserInterop.wheelDeltaY(e);
            boardView.zoom(dy > 0 ? 0.9f : -0.9f);
        });

        BrowserInterop.on(boardCanvas, "touchstart", e -> {
            BrowserInterop.preventDefault(e);
            double tx = BrowserInterop.touchX(e);
            double ty = BrowserInterop.touchY(e);
            float[] norm = toNormalizedCoords(tx, ty);
            float[] mapped = boardView.mapScreenToBoard(norm[0], norm[1]);
            boolean touchedPieceOrLegal = false;
            if (mapped != null) {
                int tf = (int) mapped[0];
                int tr = (int) mapped[1];
                ChessPiece tp = chessGame.getPiece(tf, tr);
                if (tp != null && tp.getColor() == chessGame.getCurrentTurn()) {
                    touchedPieceOrLegal = true;
                } else if (selectedPiece != null && resolveLegalDestinationSquare(tf, tr, mapped[2], mapped[3]) != null) {
                    touchedPieceOrLegal = true;
                }
            }
            if (touchedPieceOrLegal) {
                touchPieceActive = true;
                touchOrbiting = false;
                onPointerDown(norm[0], norm[1], false);
            } else {
                touchPieceActive = false;
                touchOrbiting = true;
                lastOrbitX = tx;
                lastOrbitY = ty;
            }
        });
        BrowserInterop.on(boardCanvas, "touchmove", e -> {
            BrowserInterop.preventDefault(e);
            double tx = BrowserInterop.touchX(e);
            double ty = BrowserInterop.touchY(e);
            if (touchOrbiting) {
                float dx = (float) (tx - lastOrbitX);
                float dy = (float) (ty - lastOrbitY);
                lastOrbitX = tx;
                lastOrbitY = ty;
                boardView.orbit(-dx * 0.45f, dy * 0.35f);
                return;
            }
            if (touchPieceActive) {
                float[] norm = toNormalizedCoords(tx, ty);
                onPointerMove(norm[0], norm[1]);
            }
        });
        BrowserInterop.on(boardCanvas, "touchend", e -> {
            BrowserInterop.preventDefault(e);
            if (touchOrbiting) {
                touchOrbiting = false;
                return;
            }
            if (touchPieceActive) {
                touchPieceActive = false;
                float[] norm = toNormalizedCoords(BrowserInterop.touchX(e), BrowserInterop.touchY(e));
                onPointerUp(norm[0], norm[1]);
            }
        });
        BrowserInterop.on(boardCanvas, "touchcancel", e -> {
            touchOrbiting = false;
            touchPieceActive = false;
        });
    }

    private float[] toNormalizedCoords(double clientX, double clientY) {
        double left = BrowserInterop.rectLeft(boardCanvas);
        double top = BrowserInterop.rectTop(boardCanvas);
        double w = Math.max(1.0, BrowserInterop.rectWidth(boardCanvas));
        double h = Math.max(1.0, BrowserInterop.rectHeight(boardCanvas));
        float nx = clamp01((float) ((clientX - left) / w));
        float ny = clamp01((float) ((clientY - top) / h));
        return new float[]{nx, ny};
    }

    private void showWelcomeScreen() {
        stopTracking();
        BrowserInterop.removeClass(welcomeScreen, "hidden");
        BrowserInterop.addClass(gameScreen, "hidden");
    }

    private void showGameScreen() {
        BrowserInterop.addClass(welcomeScreen, "hidden");
        BrowserInterop.removeClass(gameScreen, "hidden");
        boardView.markDirty();
        if (cameraState == CameraState.IDLE) {
            startTracking();
        }
    }

    private void toggleViewMode() {
        topDownMode = !topDownMode;
        if (topDownMode) {
            boardView.setTopDownView();
            BrowserInterop.setText(btnViewMode, "View: Top-Down");
        } else {
            boardView.resetView();
            BrowserInterop.setText(btnViewMode, "View: 3D Angle");
        }
    }

    private void resetCameraView() {
        topDownMode = false;
        boardView.resetView();
        BrowserInterop.setText(btnViewMode, "View: 3D Angle");
        setActionStatus("CAMERA VIEW RESET", "cyan");
    }

    private void toggleTracking() {
        if (cameraState == CameraState.REQUESTING) {
            return;
        }
        if (cameraState == CameraState.RUNNING) {
            stopTracking();
        } else {
            startTracking();
        }
    }

    private void retryTracking() {
        hideError();
        if (cameraState != CameraState.RUNNING && cameraState != CameraState.REQUESTING) {
            startTracking();
        }
    }

    private void startTracking() {
        if (cameraState == CameraState.REQUESTING || cameraState == CameraState.RUNNING) {
            return;
        }
        hideError();
        cameraState = CameraState.REQUESTING;
        BrowserInterop.setText(statusCameraEl, "REQUESTING...");
        BrowserInterop.setDisabled(btnTrackingToggle, true);

        if (!handTracker.ensureInitialized(this::handleTrackingError)) {
            cameraState = CameraState.ERROR;
            BrowserInterop.setDisabled(btnTrackingToggle, false);
            BrowserInterop.setText(statusCameraEl, "MODEL ERROR");
            return;
        }

        BrowserInterop.startWebcam("webcam-video", () -> {
            if (cameraState != CameraState.REQUESTING) {
                return;
            }
            cameraState = CameraState.RUNNING;
            handTracker.setTrackingEnabled(true);
            BrowserInterop.setDisabled(btnTrackingToggle, false);
            BrowserInterop.setText(btnTrackingToggle, "Tracking: ON");
            BrowserInterop.addClass(btnTrackingToggle, "btn-active");
            updateCameraPreviewUi();
            setActionStatus("HAND TRACKING ACTIVE – POINT TO AIM, PINCH TO MOVE", "emerald");
        }, msg -> {
            cameraState = CameraState.ERROR;
            handTracker.setTrackingEnabled(false);
            BrowserInterop.setDisabled(btnTrackingToggle, false);
            BrowserInterop.setText(btnTrackingToggle, "Tracking: OFF");
            BrowserInterop.removeClass(btnTrackingToggle, "btn-active");
            BrowserInterop.setText(statusCameraEl, "DENIED");
            BrowserInterop.setText(statusHandEl, "HAND NOT DETECTED");
            BrowserInterop.setText(statusFooterEl, "STATUS: CAMERA PERMISSION DENIED | MOUSE & TOUCH ACTIVE");
            showError("Webcam unavailable: " + msg + " Mouse & touch controls remain active.");
        });
    }

    private void handleTrackingError(String msg) {
        showError(msg);
        BrowserInterop.setText(statusHandEl, "TRACKER ERROR");
    }

    private void stopTracking() {
        cameraState = CameraState.IDLE;
        virtualPinchDown = false;
        handTracker.setTrackingEnabled(false);
        BrowserInterop.stopWebcam("webcam-video");
        boardView.setVirtualCursor(false, 0.5f, 0.5f, false);
        BrowserInterop.setText(btnTrackingToggle, "Tracking: OFF");
        BrowserInterop.removeClass(btnTrackingToggle, "btn-active");
        BrowserInterop.addClass(pipContainer, "hidden");
        BrowserInterop.setText(statusCameraEl, "CAMERA OFF");
        BrowserInterop.setText(statusHandEl, "HAND NOT DETECTED");
        BrowserInterop.setText(statusGestureEl, "NO PINCH");
        BrowserInterop.setText(statusHandsEl, "0");
        BrowserInterop.setText(statusFooterEl, "STATUS: CAMERA OFF | PHYSICAL MOUSE & TOUCH ACTIVE");
        setActionStatus("TRACKING STOPPED – MOUSE/TOUCH ACTIVE", "cyan");
    }

    private void toggleCameraPreview() {
        cameraPreviewVisible = !cameraPreviewVisible;
        updateCameraPreviewUi();
    }

    private void updateCameraPreviewUi() {
        if (cameraPreviewVisible) {
            BrowserInterop.setText(btnCamToggle, "CAMERA VIEW: ON");
            BrowserInterop.addClass(btnCamToggle, "btn-active");
        } else {
            BrowserInterop.setText(btnCamToggle, "CAMERA VIEW: OFF");
            BrowserInterop.removeClass(btnCamToggle, "btn-active");
        }

        if (cameraState != CameraState.RUNNING) {
            BrowserInterop.addClass(pipContainer, "hidden");
            if (cameraState == CameraState.IDLE) {
                BrowserInterop.setText(statusCameraEl, "CAMERA OFF");
                BrowserInterop.setText(statusFooterEl, "STATUS: CAMERA OFF | PHYSICAL MOUSE & TOUCH ACTIVE");
            }
            return;
        }

        if (cameraPreviewVisible) {
            BrowserInterop.removeClass(pipContainer, "hidden");
            BrowserInterop.setText(statusCameraEl, "CAMERA VIEW VISIBLE");
            BrowserInterop.setText(statusFooterEl, "STATUS: CAMERA VIEW VISIBLE | FINGER VIRTUAL MOUSE ACTIVE");
        } else {
            BrowserInterop.addClass(pipContainer, "hidden");
            BrowserInterop.setText(statusCameraEl, "CAMERA RUNNING IN BG");
            BrowserInterop.setText(statusFooterEl, "STATUS: CAMERA RUNNING IN BACKGROUND | FINGER VIRTUAL MOUSE ACTIVE");
        }
    }

    // --- Chess interaction logic (mouse, touch, and pinch-to-move) ---

    private void onPointerDown(float normX, float normY, boolean fromPinch) {
        if (promoModalOpen) {
            return;
        }
        if (chessGame.getGameState() == GameState.CHECKMATE || chessGame.getGameState() == GameState.STALEMATE) {
            return;
        }
        float[] mapped = boardView.mapScreenToBoard(normX, normY);
        if (mapped == null) {
            return;
        }
        int f = (int) mapped[0];
        int r = (int) mapped[1];
        float wx = mapped[2];
        float wz = mapped[3];

        pointerDown = true;
        pressWorldX = wx;
        pressWorldZ = wz;
        dragWorldX = wx;
        dragWorldZ = wz;

        if (selectedPiece != null && !dragging && selectedByClickIdle) {
            if (f == selectedFile && r == selectedRank) {
                clearSelection();
                setActionStatus("DESELECTED", "cyan");
                return;
            }
            int[] dest = resolveLegalDestinationSquare(f, r, wx, wz);
            if (dest != null) {
                attemptOrPromptMove(selectedFile, selectedRank, dest[0], dest[1]);
                pointerDown = false;
                return;
            }
            ChessPiece clickedOwn = chessGame.getPiece(f, r);
            if (clickedOwn != null && clickedOwn.getColor() == chessGame.getCurrentTurn()) {
                selectPiece(f, r, clickedOwn, wx, wz);
                if (fromPinch) {
                    dragging = true;
                    syncSelectionToView();
                    setActionStatus("DRAGGING " + clickedOwn.getDisplayName(), "cyan");
                }
                return;
            }
            clearSelection();
            setActionStatus("ILLEGAL MOVE – RESTORED", "amber");
            return;
        }

        int[] picked = resolveSelectablePieceSquare(f, r, wx, wz, chessGame.getCurrentTurn());
        if (picked != null) {
            ChessPiece piece = chessGame.getPiece(picked[0], picked[1]);
            selectPiece(picked[0], picked[1], piece, wx, wz);
            if (fromPinch) {
                dragging = true;
                syncSelectionToView();
                setActionStatus("DRAGGING " + piece.getDisplayName(), "cyan");
            }
        } else {
            clearSelection();
            ChessPiece direct = chessGame.getPiece(f, r);
            setActionStatus(direct != null ? "OPPONENT PIECE" : "EMPTY SQUARE", "amber");
        }
    }

    private void onPointerMove(float normX, float normY) {
        if (promoModalOpen) {
            return;
        }
        float[] mapped = boardView.mapScreenToBoard(normX, normY);
        if (mapped == null) {
            return;
        }
        hoverFile = (int) mapped[0];
        hoverRank = (int) mapped[1];
        float wx = mapped[2];
        float wz = mapped[3];

        if (pointerDown && selectedPiece != null) {
            float dx = wx - pressWorldX;
            float dz = wz - pressWorldZ;
            if (!dragging && (dx * dx + dz * dz) >= CLICK_DRAG_DEADZONE_WORLD * CLICK_DRAG_DEADZONE_WORLD) {
                dragging = true;
            }
            if (dragging) {
                dragWorldX = wx;
                dragWorldZ = wz;
            }
        }
        syncSelectionToView();
    }

    private void onPointerUp(float normX, float normY) {
        if (!pointerDown) {
            return;
        }
        pointerDown = false;
        if (promoModalOpen || selectedPiece == null) {
            dragging = false;
            syncSelectionToView();
            return;
        }
        float[] mapped = boardView.mapScreenToBoard(normX, normY);
        if (mapped == null) {
            dragging = false;
            clearSelection();
            setActionStatus("ILLEGAL DROP – PIECE RESTORED", "red");
            return;
        }
        int f = (int) mapped[0];
        int r = (int) mapped[1];
        float wx = mapped[2];
        float wz = mapped[3];

        if (!dragging || (f == selectedFile && r == selectedRank)) {
            dragging = false;
            selectedByClickIdle = true;
            syncSelectionToView();
            setActionStatus("READY (CLICK TARGET OR SAME SQUARE TO DESELECT)", "cyan");
            return;
        }

        dragging = false;
        int[] dest = resolveLegalDestinationSquare(f, r, wx, wz);
        if (dest != null) {
            attemptOrPromptMove(selectedFile, selectedRank, dest[0], dest[1]);
        } else {
            clearSelection();
            setActionStatus("ILLEGAL MOVE – RESTORED", "red");
        }
    }

    private void selectPiece(int file, int rank, ChessPiece piece, float wx, float wz) {
        selectedFile = file;
        selectedRank = rank;
        selectedPiece = piece;
        activeLegalMoves = chessGame.getLegalMovesFrom(file, rank);
        dragging = false;
        dragWorldX = wx;
        dragWorldZ = wz;
        syncSelectionToView();
        setActionStatus("SELECTED " + piece.getDisplayName() + " (" + activeLegalMoves.size() + " LEGAL)", "cyan");
    }

    private void clearSelection() {
        selectedFile = -1;
        selectedRank = -1;
        selectedPiece = null;
        activeLegalMoves = List.of();
        dragging = false;
        selectedByClickIdle = false;
        syncSelectionToView();
    }

    private void attemptOrPromptMove(int fromF, int fromR, int toF, int toR) {
        if (chessGame.isPromotionMove(fromF, fromR, toF, toR)) {
            promoFromFile = fromF;
            promoFromRank = fromR;
            promoToFile = toF;
            promoToRank = toR;
            promoModalOpen = true;
            BrowserInterop.removeClass(promoModal, "hidden");
            return;
        }
        executeMove(fromF, fromR, toF, toR, null);
    }

    private void completePromotion(Type choice) {
        promoModalOpen = false;
        BrowserInterop.addClass(promoModal, "hidden");
        executeMove(promoFromFile, promoFromRank, promoToFile, promoToRank, choice);
    }

    private void executeMove(int fromF, int fromR, int toF, int toR, Type promoChoice) {
        String pieceName = (selectedPiece != null) ? selectedPiece.getDisplayName() : "PIECE";
        MoveOutcome outcome = chessGame.tryMoveWithResult(fromF, fromR, toF, toR, promoChoice);
        clearSelection();
        if (outcome != null) {
            redoStack.clear();
            String msg = pieceName + " MOVED (" + chessGame.getLastMoveText() + ")";
            syncAllUi(msg);
        } else {
            syncAllUi("ILLEGAL MOVE – RESTORED");
        }
    }

    private void undoMove() {
        if (promoModalOpen) {
            return;
        }
        MoveOutcome undone = chessGame.getLastMoveOutcome();
        if (chessGame.undo()) {
            if (undone != null && undone.move() != null) {
                redoStack.push(undone.move());
            }
            clearSelection();
            syncAllUi("MOVE UNDONE (BACK)");
        }
    }

    private void redoMove() {
        if (promoModalOpen || redoStack.isEmpty()) {
            return;
        }
        ChessMove move = redoStack.pop();
        MoveOutcome outcome = chessGame.tryMoveWithResult(
                move.getFromFile(), move.getFromRank(),
                move.getToFile(), move.getToRank(),
                move.getPromotionType()
        );
        clearSelection();
        if (outcome != null) {
            syncAllUi("MOVE REPLAYED (FORWARD)");
        }
    }

    private void restartGame() {
        promoModalOpen = false;
        BrowserInterop.addClass(promoModal, "hidden");
        chessGame.restart();
        redoStack.clear();
        clearSelection();
        syncAllUi("NEW GAME STARTED – WHITE TO MOVE");
    }

    private void syncAllUi(String actionMsg) {
        boardView.updateBoard(chessGame.getBoardSnapshot());
        syncSelectionToView();

        Color turn = chessGame.getCurrentTurn();
        GameState state = chessGame.getGameState();
        BrowserInterop.setText(statusTurnEl, turn == Color.WHITE ? "WHITE" : "BLACK");
        BrowserInterop.setText(statusStateEl, state.name());
        BrowserInterop.setText(statusLastMoveEl, chessGame.getLastMoveText());
        BrowserInterop.setText(statusPieceEl, selectedPiece != null ? selectedPiece.getDisplayName() : "NONE");
        setActionStatus(actionMsg, state == GameState.CHECK ? "amber" : "emerald");

        BrowserInterop.setDisabled(btnUndo, !chessGame.canUndo());
        BrowserInterop.setDisabled(btnRedo, redoStack.isEmpty());

        if (state == GameState.CHECKMATE) {
            String winner = (turn == Color.WHITE) ? "BLACK" : "WHITE";
            BrowserInterop.setText(gameOverText, "CHECKMATE! " + winner + " WINS THE MATCH.");
            BrowserInterop.removeClass(gameOverBanner, "hidden");
        } else if (state == GameState.STALEMATE) {
            BrowserInterop.setText(gameOverText, "DRAW BY STALEMATE!");
            BrowserInterop.removeClass(gameOverBanner, "hidden");
        } else {
            BrowserInterop.addClass(gameOverBanner, "hidden");
        }

        renderMoveHistory();
        updatePinchLabel();
        updateCameraPreviewUi();
    }

    private void renderMoveHistory() {
        List<String> history = chessGame.getMoveHistory();
        if (history.isEmpty()) {
            BrowserInterop.setHtml(moveHistoryEl, "<div class='history-empty'>No moves yet. Make your opening move!</div>");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < history.size(); i += 2) {
            int moveNum = (i / 2) + 1;
            String whiteMove = escapeHtml(history.get(i));
            String blackMove = (i + 1 < history.size()) ? escapeHtml(history.get(i + 1)) : "";
            sb.append("<div class='history-row'>")
              .append("<span class='move-num'>").append(moveNum).append(".</span>")
              .append("<span class='move-white'>").append(whiteMove).append("</span>")
              .append("<span class='move-black'>").append(blackMove).append("</span>")
              .append("</div>");
        }
        BrowserInterop.setHtml(moveHistoryEl, sb.toString());
    }

    private void syncSelectionToView() {
        Set<String> coords = new HashSet<>();
        for (ChessMove m : activeLegalMoves) {
            coords.add("" + (char) ('A' + m.getToFile()) + (m.getToRank() + 1));
        }
        BrowserInterop.setText(statusPieceEl, selectedPiece != null ? selectedPiece.getDisplayName() : "NONE");
        boardView.setSelectionState(selectedFile, selectedRank, hoverFile, hoverRank, coords,
                dragging, dragWorldX, dragWorldZ);
    }

    private void setActionStatus(String text, String tone) {
        BrowserInterop.setText(statusActionEl, text);
        BrowserInterop.removeClass(statusActionEl, "tone-text-cyan");
        BrowserInterop.removeClass(statusActionEl, "tone-text-emerald");
        BrowserInterop.removeClass(statusActionEl, "tone-text-amber");
        BrowserInterop.removeClass(statusActionEl, "tone-text-red");
        BrowserInterop.addClass(statusActionEl, "tone-text-" + tone);
    }

    private void updatePinchLabel() {
        int startPct = Math.round(handTracker.getPinchStartThreshold() * 100);
        int relPct = Math.round(handTracker.getPinchReleaseThreshold() * 100);
        BrowserInterop.setText(pinchThresholdEl, "Start " + startPct + "% / Rel " + relPct + "%");
    }

    private void showError(String msg) {
        BrowserInterop.setText(errorText, msg);
        BrowserInterop.removeClass(errorBanner, "hidden");
    }

    private void hideError() {
        BrowserInterop.addClass(errorBanner, "hidden");
    }

    private int[] resolveSelectablePieceSquare(int fileIdx, int rankIdx, float worldX, float worldZ, Color turn) {
        ChessPiece exact = chessGame.getPiece(fileIdx, rankIdx);
        if (exact != null && exact.getColor() == turn) {
            return new int[]{fileIdx, rankIdx};
        }
        int bestFile = -1;
        int bestRank = -1;
        float bestDistSq = Float.MAX_VALUE;
        for (int df = -1; df <= 1; df++) {
            for (int dr = -1; dr <= 1; dr++) {
                if (df == 0 && dr == 0) continue;
                int nf = fileIdx + df;
                int nr = rankIdx + dr;
                if (nf < 0 || nf >= 8 || nr < 0 || nr >= 8) continue;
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
        for (ChessMove m : activeLegalMoves) {
            if (m.getToFile() == fileIdx && m.getToRank() == rankIdx) {
                return new int[]{fileIdx, rankIdx};
            }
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

    private void startAnimationLoop() {
        if (animationLoopStarted) {
            return;
        }
        animationLoopStarted = true;
        BrowserInterop.requestAnimationFrame(this::onAnimationFrame);
    }

    private void onAnimationFrame(double timestampMs) {
        if (cameraState == CameraState.RUNNING && (timestampMs - lastHandSampleMs) >= 30.0) {
            lastHandSampleMs = (long) timestampMs;
            handTracker.tick(cameraPreviewVisible);

            if (handTracker.isHandDetected()) {
                float nx = handTracker.getCursorX();
                float ny = handTracker.getCursorY();
                GestureState gs = handTracker.getGestureState();
                boolean pinching = gs == GestureState.PINCH_DETECTED
                        || gs == GestureState.PINCH_HOLDING
                        || gs == GestureState.RELEASE_CONFIRMING;
                boardView.setVirtualCursor(true, nx, ny, pinching);
                BrowserInterop.setText(statusHandEl, "TRACKING");
                BrowserInterop.setText(statusGestureEl, gs.getDisplayName());
                BrowserInterop.setText(statusHandsEl, "1");

                if (gs == GestureState.PINCH_DETECTED && !virtualPinchDown) {
                    virtualPinchDown = true;
                    onPointerDown(nx, ny, true);
                } else if (virtualPinchDown && (gs == GestureState.PINCH_HOLDING || gs == GestureState.RELEASE_CONFIRMING)) {
                    onPointerMove(nx, ny);
                } else if (virtualPinchDown && (gs == GestureState.PINCH_RELEASED || gs == GestureState.NO_PINCH)) {
                    virtualPinchDown = false;
                    onPointerUp(nx, ny);
                } else {
                    onPointerMove(nx, ny);
                }
            } else {
                boardView.setVirtualCursor(false, 0.5f, 0.5f, false);
                BrowserInterop.setText(statusHandEl, "HAND NOT DETECTED");
                BrowserInterop.setText(statusGestureEl, "NO PINCH");
                BrowserInterop.setText(statusHandsEl, "0");
                if (virtualPinchDown) {
                    virtualPinchDown = false;
                    clearSelection();
                    setActionStatus("HAND LOST – CANCELLED", "amber");
                }
            }
        }

        int cssW = (int) Math.max(320, BrowserInterop.rectWidth(boardCanvas));
        int cssH = (int) Math.max(240, BrowserInterop.rectHeight(boardCanvas));
        boardView.renderIfNeeded(cssW, cssH);

        BrowserInterop.requestAnimationFrame(this::onAnimationFrame);
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
