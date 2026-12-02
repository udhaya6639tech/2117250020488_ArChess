package com.archess.android.arcore;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.view.Display;
import android.view.WindowManager;
import com.archess.android.arcore.ArBoardTransform.BoardSize;
import com.archess.android.game.SharedChessSession;
import com.archess.engine.ChessBoard;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessGame.MoveOutcome;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.Frame;
import com.google.ar.core.HitResult;
import com.google.ar.core.LightEstimate;
import com.google.ar.core.Plane;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.Trackable;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.NotYetAvailableException;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Real-world Google ARCore + OpenGL ES 3D Floor Hologram Chess renderer.
 * Manages live AR camera pass-through, horizontal floor plane detection,
 * single-anchor placement, Environmental HDR lighting, optional Depth API occlusion,
 * smooth 3D piece animations, and touchscreen + Finger Mouse board raycasting.
 */
public final class ArChessGlRenderer implements GLSurfaceView.Renderer {

    public enum BoardPlacementState {
        SCANNING_FLOOR,
        FLOOR_READY,
        PLACED,
        TRACKING_LOST
    }

    public interface RendererListener {
        void onPlacementStateChanged(BoardPlacementState state);
        void onMoveCommitted(String algebraic, ChessGame game);
        void onSelectionChanged(ChessPiece piece, String actionText);
        void onFeedbackMessage(String message);
        void onPromotionRequired(int fromFile, int fromRank, int toFile, int toRank);
        void onDepthStateUpdated(boolean depthReceiving);
    }

    private final Context context;
    private final RendererListener listener;
    private final ChessGame chessGame = SharedChessSession.getGame();
    private final PieceMoveAnimator moveAnimator = new PieceMoveAnimator();

    private final ArCameraBackgroundRenderer backgroundRenderer = new ArCameraBackgroundRenderer();
    private final ArPlaneRenderer planeRenderer = new ArPlaneRenderer();

    private ArGlMesh plinthMesh;
    private ArGlMesh trimMesh;
    private ArGlMesh raisedSquareMesh;
    private ArGlMesh shadowDiscMesh;
    private ArGlMesh highlightTileMesh;
    private ArGlMesh highlightRingMesh;
    private ArGlMesh previewGridMesh;
    private final Map<Type, ArGlMesh> pieceMeshes = new EnumMap<>(Type.class);

    private int litProgram = 0;
    private int uLitMvpLoc = -1;
    private int uLitMvLoc = -1;
    private int uLitNormalMatLoc = -1;
    private int uLitBaseColorLoc = -1;
    private int uLitSpecLoc = -1;
    private int uLitShininessLoc = -1;
    private int uLitHoloRimLoc = -1;
    private int uLitViewLightDirLoc = -1;
    private int uLitLightColorLoc = -1;
    private int uLitAmbientColorLoc = -1;
    private int uLitColorCorrLoc = -1;
    private int uLitUseDepthLoc = -1;
    private int uLitDepthTexLoc = -1;
    private int uLitScreenSizeLoc = -1;
    private int uLitDepthOriginLoc = -1;
    private int uLitDepthAxisXLoc = -1;
    private int uLitDepthAxisYLoc = -1;
    private int aLitPosLoc = -1;
    private int aLitNormLoc = -1;

    private int overlayProgram = 0;
    private int uOvMvpLoc = -1;
    private int uOvMvLoc = -1;
    private int uOvColorLoc = -1;
    private int uOvRadialFadeLoc = -1;
    private int uOvUseDepthLoc = -1;
    private int uOvDepthTexLoc = -1;
    private int uOvScreenSizeLoc = -1;
    private int uOvDepthOriginLoc = -1;
    private int uOvDepthAxisXLoc = -1;
    private int uOvDepthAxisYLoc = -1;
    private int aOvPosLoc = -1;
    private int aOvNormLoc = -1;

    private volatile Session session;
    private volatile ArCoreHandFrameFeeder handFeeder;
    private volatile boolean depthSupported = false;
    private volatile boolean depthOcclusionEnabled = true;
    private boolean lastDepthReceiving = false;

    private int viewportWidth = 1;
    private int viewportHeight = 1;
    private boolean viewportDirty = true;

    private Anchor placedAnchor;
    private BoardSize boardSize = BoardSize.MEDIUM;
    private float boardYawDeg = 0.0f;
    private BoardPlacementState lastReportedState = null;
    private boolean hadTrackingOnce = false;

    // Board & chess interaction state (GL thread owned)
    private long lastObservedStateVersion = -1L;
    private int selectedFile = -1;
    private int selectedRank = -1;
    private ChessPiece selectedPiece = null;
    private Set<String> legalCoords = Set.of();
    private boolean draggingPiece = false;
    private boolean selectedByClickIdle = false;
    private int hoverFile = -1;
    private int hoverRank = -1;
    private float dragLocalX = 0f;
    private float dragLocalZ = 0f;

    // Pending actions posted safely from UI / tracking thread
    private final Object actionLock = new Object();
    private Float pendingTapX = null;
    private Float pendingTapY = null;
    private boolean pendingReposition = false;
    private Float pendingRotateDelta = null;
    private BoardSize pendingBoardSize = null;
    private boolean pendingPointerMove = false;
    private float pendingMoveX = 0f;
    private float pendingMoveY = 0f;
    private boolean pendingPointerDown = false;
    private float pendingDownX = 0f;
    private float pendingDownY = 0f;
    private boolean pendingPointerDrag = false;
    private float pendingDragX = 0f;
    private float pendingDragY = 0f;
    private boolean pendingPointerUp = false;
    private float pendingUpX = 0f;
    private float pendingUpY = 0f;
    private boolean pendingCancelDrag = false;

    // Per-frame scratch matrices (zero GL-thread allocations)
    private final float[] viewMatrix = new float[16];
    private final float[] projMatrix = new float[16];
    private final float[] vpMatrix = new float[16];
    private final float[] anchorMatrix = new float[16];
    private final float[] boardModelMatrix = new float[16];
    private final float[] pieceLocalMatrix = new float[16];
    private final float[] pieceModelMatrix = new float[16];
    private final float[] mvMatrix = new float[16];
    private final float[] mvpMatrix = new float[16];
    private final float[] normalMat9 = new float[9];
    private final float[] poseSampleScratch = new float[4];
    private final Type[] typeScratch = new Type[1];
    private final float[] depthOrigin = new float[2];
    private final float[] depthAxisX = new float[2];
    private final float[] depthAxisY = new float[2];
    private final float[] worldLightDir = {0.28f, 0.90f, 0.34f};
    private final float[] viewLightDir = {0.28f, 0.90f, 0.34f};
    private final float[] lightColor = {0.86f, 0.85f, 0.82f};
    private final float[] ambientColor = {0.38f, 0.40f, 0.44f};
    private final float[] colorCorrection = {1.0f, 1.0f, 1.0f};
    private final float[] camTranslation = new float[3];
    private final float[] anchorTranslation = new float[3];

    public ArChessGlRenderer(Context context, RendererListener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.lastObservedStateVersion = chessGame.getStateVersion();
    }

    public void setSession(Session session, boolean depthSupported) {
        this.session = session;
        this.depthSupported = depthSupported;
        this.viewportDirty = true;
        if (session != null && backgroundRenderer.getCameraTextureId() != 0) {
            session.setCameraTextureName(backgroundRenderer.getCameraTextureId());
        }
    }

    public void setHandFeeder(ArCoreHandFrameFeeder feeder) {
        this.handFeeder = feeder;
    }

    public void setDepthOcclusionEnabled(boolean enabled) {
        this.depthOcclusionEnabled = enabled;
    }

    public boolean isDepthOcclusionEnabled() {
        return depthOcclusionEnabled;
    }

    public BoardSize getBoardSize() {
        return boardSize;
    }

    public void queueTap(float screenX, float screenY) {
        synchronized (actionLock) {
            pendingTapX = screenX;
            pendingTapY = screenY;
        }
    }

    public void queuePointerMove(float screenX, float screenY) {
        synchronized (actionLock) {
            pendingPointerMove = true;
            pendingMoveX = screenX;
            pendingMoveY = screenY;
        }
    }

    public void queuePointerDown(float screenX, float screenY) {
        synchronized (actionLock) {
            pendingPointerDown = true;
            pendingDownX = screenX;
            pendingDownY = screenY;
        }
    }

    public void queuePointerDrag(float screenX, float screenY) {
        synchronized (actionLock) {
            pendingPointerDrag = true;
            pendingDragX = screenX;
            pendingDragY = screenY;
        }
    }

    public void queuePointerUp(float screenX, float screenY) {
        synchronized (actionLock) {
            pendingPointerUp = true;
            pendingUpX = screenX;
            pendingUpY = screenY;
        }
    }

    public void queueCancelDrag() {
        synchronized (actionLock) {
            pendingCancelDrag = true;
        }
    }

    public void queueReposition() {
        synchronized (actionLock) {
            pendingReposition = true;
        }
    }

    public void queueRotateBoard(float deltaDegrees) {
        synchronized (actionLock) {
            pendingRotateDelta = (pendingRotateDelta == null ? 0f : pendingRotateDelta) + deltaDegrees;
        }
    }

    public void queueBoardSize(BoardSize nextSize) {
        synchronized (actionLock) {
            pendingBoardSize = nextSize;
        }
    }

    public boolean isBoardPlaced() {
        return placedAnchor != null;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.05f, 0.08f, 0.14f, 1.0f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);

        backgroundRenderer.initGl();
        planeRenderer.initGl();

        if (session != null && backgroundRenderer.getCameraTextureId() != 0) {
            session.setCameraTextureName(backgroundRenderer.getCameraTextureId());
        }

        litProgram = ArGlShaders.createProgram(ArGlShaders.LIT_VERTEX, ArGlShaders.LIT_FRAGMENT);
        uLitMvpLoc = GLES20.glGetUniformLocation(litProgram, "uMvpMatrix");
        uLitMvLoc = GLES20.glGetUniformLocation(litProgram, "uModelViewMatrix");
        uLitNormalMatLoc = GLES20.glGetUniformLocation(litProgram, "uNormalMatrix");
        uLitBaseColorLoc = GLES20.glGetUniformLocation(litProgram, "uBaseColor");
        uLitSpecLoc = GLES20.glGetUniformLocation(litProgram, "uSpecStrength");
        uLitShininessLoc = GLES20.glGetUniformLocation(litProgram, "uShininess");
        uLitHoloRimLoc = GLES20.glGetUniformLocation(litProgram, "uHolRim");
        uLitViewLightDirLoc = GLES20.glGetUniformLocation(litProgram, "uViewLightDir");
        uLitLightColorLoc = GLES20.glGetUniformLocation(litProgram, "uLightColor");
        uLitAmbientColorLoc = GLES20.glGetUniformLocation(litProgram, "uAmbientColor");
        uLitColorCorrLoc = GLES20.glGetUniformLocation(litProgram, "uColorCorrection");
        uLitUseDepthLoc = GLES20.glGetUniformLocation(litProgram, "uUseDepth");
        uLitDepthTexLoc = GLES20.glGetUniformLocation(litProgram, "uDepthTexture");
        uLitScreenSizeLoc = GLES20.glGetUniformLocation(litProgram, "uScreenSize");
        uLitDepthOriginLoc = GLES20.glGetUniformLocation(litProgram, "uDepthUvOrigin");
        uLitDepthAxisXLoc = GLES20.glGetUniformLocation(litProgram, "uDepthUvAxisX");
        uLitDepthAxisYLoc = GLES20.glGetUniformLocation(litProgram, "uDepthUvAxisY");
        aLitPosLoc = GLES20.glGetAttribLocation(litProgram, "aPosition");
        aLitNormLoc = GLES20.glGetAttribLocation(litProgram, "aNormal");

        overlayProgram = ArGlShaders.createProgram(ArGlShaders.OVERLAY_VERTEX, ArGlShaders.OVERLAY_FRAGMENT);
        uOvMvpLoc = GLES20.glGetUniformLocation(overlayProgram, "uMvpMatrix");
        uOvMvLoc = GLES20.glGetUniformLocation(overlayProgram, "uModelViewMatrix");
        uOvColorLoc = GLES20.glGetUniformLocation(overlayProgram, "uColor");
        uOvRadialFadeLoc = GLES20.glGetUniformLocation(overlayProgram, "uRadialFade");
        uOvUseDepthLoc = GLES20.glGetUniformLocation(overlayProgram, "uUseDepth");
        uOvDepthTexLoc = GLES20.glGetUniformLocation(overlayProgram, "uDepthTexture");
        uOvScreenSizeLoc = GLES20.glGetUniformLocation(overlayProgram, "uScreenSize");
        uOvDepthOriginLoc = GLES20.glGetUniformLocation(overlayProgram, "uDepthUvOrigin");
        uOvDepthAxisXLoc = GLES20.glGetUniformLocation(overlayProgram, "uDepthUvAxisX");
        uOvDepthAxisYLoc = GLES20.glGetUniformLocation(overlayProgram, "uDepthUvAxisY");
        aOvPosLoc = GLES20.glGetAttribLocation(overlayProgram, "aPosition");
        aOvNormLoc = GLES20.glGetAttribLocation(overlayProgram, "aNormal");

        plinthMesh = new ArGlMesh(ArPieceMeshBuilder.buildBoardPlinthMesh());
        trimMesh = new ArGlMesh(ArPieceMeshBuilder.buildBoardTrimMesh());
        raisedSquareMesh = new ArGlMesh(ArPieceMeshBuilder.buildRaisedSquareMesh());
        shadowDiscMesh = new ArGlMesh(ArPieceMeshBuilder.buildShadowDiscMesh(28));
        highlightTileMesh = new ArGlMesh(ArPieceMeshBuilder.buildHighlightTileMesh());
        highlightRingMesh = new ArGlMesh(ArPieceMeshBuilder.buildHighlightRingMesh());
        previewGridMesh = new ArGlMesh(ArPieceMeshBuilder.buildPlacementPreviewMesh());
        for (Type type : Type.values()) {
            pieceMeshes.put(type, new ArGlMesh(ArPieceMeshBuilder.buildPieceMesh(type)));
        }
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        GLES20.glViewport(0, 0, Math.max(1, width), Math.max(1, height));
        this.viewportWidth = Math.max(1, width);
        this.viewportHeight = Math.max(1, height);
        this.viewportDirty = true;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        Session activeSession = this.session;
        if (activeSession == null) {
            return;
        }

        int displayRot = getDisplayRotation();
        if (viewportDirty) {
            activeSession.setDisplayGeometry(displayRot, viewportWidth, viewportHeight);
            viewportDirty = false;
        }

        Frame frame;
        try {
            frame = activeSession.update();
        } catch (CameraNotAvailableException | IllegalStateException ex) {
            reportPlacementState(BoardPlacementState.TRACKING_LOST);
            return;
        }

        backgroundRenderer.draw(frame);

        ArCoreHandFrameFeeder feeder = this.handFeeder;
        if (feeder != null) {
            feeder.submitArCoreFrame(frame, displayRot);
        }

        updateDepthTextureIfAvailable(frame);
        syncSharedChessStateAnimation();

        Camera camera = frame.getCamera();
        camera.getViewMatrix(viewMatrix, 0);
        camera.getProjectionMatrix(projMatrix, 0, 0.08f, 40.0f);
        ArBoardTransform.multiplyMM(vpMatrix, projMatrix, viewMatrix);
        updateLightingFromEstimate(frame);

        if (camera.getTrackingState() != TrackingState.TRACKING) {
            clearPendingPointerActions();
            if (hadTrackingOnce || placedAnchor != null) {
                reportPlacementState(BoardPlacementState.TRACKING_LOST);
            } else {
                reportPlacementState(BoardPlacementState.SCANNING_FLOOR);
            }
            return;
        }
        hadTrackingOnce = true;

        processPendingConfigurationActions();

        Collection<Plane> allPlanes = activeSession.getAllTrackables(Plane.class);
        boolean showScanningVisuals = (placedAnchor == null);
        int floorPlaneCount = planeRenderer.drawFloorPlanes(
                allPlanes, viewMatrix, projMatrix, showScanningVisuals, 1.0f);

        if (placedAnchor == null) {
            reportPlacementState(floorPlaneCount > 0
                    ? BoardPlacementState.FLOOR_READY
                    : BoardPlacementState.SCANNING_FLOOR);

            // Render movable 8x8 holographic floor footprint at center-screen floor hit
            HitResult centerHit = findHorizontalFloorHit(frame, viewportWidth * 0.5f, viewportHeight * 0.54f);
            if (centerHit != null) {
                Pose previewPose = centerHit.getHitPose();
                previewPose.toMatrix(anchorMatrix, 0);
                previewPose.getTranslation(anchorTranslation, 0);
                camera.getPose().getTranslation(camTranslation, 0);
                float previewYaw = ArBoardTransform.computeFacingYawDegrees(
                        anchorTranslation[0], anchorTranslation[2], camTranslation[0], camTranslation[2])
                        + boardYawDeg;
                ArBoardTransform.buildBoardModelMatrix(
                        anchorMatrix, previewYaw, boardSize.getSizeMeters(), boardModelMatrix);
                drawPreviewFootprint(boardModelMatrix);
            }

            // Place the ONE stable floor anchor on tap
            Float tapX;
            Float tapY;
            synchronized (actionLock) {
                tapX = pendingTapX;
                tapY = pendingTapY;
                pendingTapX = null;
                pendingTapY = null;
            }
            if (tapX != null && tapY != null) {
                HitResult tapHit = findHorizontalFloorHit(frame, tapX, tapY);
                if (tapHit == null) {
                    tapHit = findHorizontalFloorHit(frame, viewportWidth * 0.5f, viewportHeight * 0.54f);
                }
                if (tapHit != null) {
                    placedAnchor = tapHit.createAnchor();
                    Pose p = placedAnchor.getPose();
                    p.getTranslation(anchorTranslation, 0);
                    camera.getPose().getTranslation(camTranslation, 0);
                    boardYawDeg = ArBoardTransform.computeFacingYawDegrees(
                            anchorTranslation[0], anchorTranslation[2], camTranslation[0], camTranslation[2]);
                    reportPlacementState(BoardPlacementState.PLACED);
                } else if (listener != null) {
                    listener.onFeedbackMessage("Point slightly downward at the detected floor grid, then tap to place.");
                }
            }
            clearPendingPointerActions();
            return;
        }

        if (placedAnchor.getTrackingState() == TrackingState.STOPPED) {
            placedAnchor = null;
            clearSelection();
            reportPlacementState(floorPlaneCount > 0
                    ? BoardPlacementState.FLOOR_READY
                    : BoardPlacementState.SCANNING_FLOOR);
            return;
        }

        reportPlacementState(BoardPlacementState.PLACED);
        placedAnchor.getPose().toMatrix(anchorMatrix, 0);
        ArBoardTransform.buildBoardModelMatrix(
                anchorMatrix, boardYawDeg, boardSize.getSizeMeters(), boardModelMatrix);

        processPlacedInteractionActions(boardModelMatrix);
        drawPlacedBoardAndPieces(boardModelMatrix);
    }

    public void releaseGlResources() {
        backgroundRenderer.release();
        planeRenderer.release();
        if (litProgram != 0) {
            GLES20.glDeleteProgram(litProgram);
            litProgram = 0;
        }
        if (overlayProgram != 0) {
            GLES20.glDeleteProgram(overlayProgram);
            overlayProgram = 0;
        }
        if (plinthMesh != null) plinthMesh.release();
        if (trimMesh != null) trimMesh.release();
        if (raisedSquareMesh != null) raisedSquareMesh.release();
        if (shadowDiscMesh != null) shadowDiscMesh.release();
        if (highlightTileMesh != null) highlightTileMesh.release();
        if (highlightRingMesh != null) highlightRingMesh.release();
        if (previewGridMesh != null) previewGridMesh.release();
        for (ArGlMesh m : pieceMeshes.values()) {
            m.release();
        }
        pieceMeshes.clear();
        if (placedAnchor != null) {
            placedAnchor.detach();
            placedAnchor = null;
        }
    }

    private void updateDepthTextureIfAvailable(Frame frame) {
        if (!depthSupported || !depthOcclusionEnabled) {
            backgroundRenderer.clearDepthData();
            if (lastDepthReceiving) {
                lastDepthReceiving = false;
                if (listener != null) listener.onDepthStateUpdated(false);
            }
            return;
        }
        try (android.media.Image depthImage = frame.acquireDepthImage16Bits()) {
            backgroundRenderer.updateDepthImage(depthImage);
            if (!lastDepthReceiving) {
                lastDepthReceiving = true;
                if (listener != null) listener.onDepthStateUpdated(true);
            }
        } catch (NotYetAvailableException | IllegalStateException ignored) {
        }
    }

    private void syncSharedChessStateAnimation() {
        long ver = chessGame.getStateVersion();
        if (ver != lastObservedStateVersion) {
            MoveOutcome outcome = chessGame.getLastMoveOutcome();
            if (ver == lastObservedStateVersion + 1 && outcome != null
                    && outcome.stateVersion() == ver) {
                moveAnimator.startMoveAnimation(outcome, System.nanoTime());
            } else {
                moveAnimator.clear();
                clearSelection();
            }
            lastObservedStateVersion = ver;
        }
    }

    private void updateLightingFromEstimate(Frame frame) {
        LightEstimate estimate = frame.getLightEstimate();
        if (estimate == null || estimate.getState() != LightEstimate.State.VALID) {
            return;
        }
        try {
            float[] hdrDir = estimate.getEnvironmentalHdrMainLightDirection();
            float[] hdrInt = estimate.getEnvironmentalHdrMainLightIntensity();
            float[] sh = estimate.getEnvironmentalHdrAmbientSphericalHarmonics();
            if (hdrDir != null && hdrInt != null) {
                float lx = hdrDir[0], ly = Math.max(0.25f, hdrDir[1]), lz = hdrDir[2];
                float len = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);
                worldLightDir[0] = lx / len;
                worldLightDir[1] = ly / len;
                worldLightDir[2] = lz / len;

                float maxC = Math.max(1.0f, Math.max(hdrInt[0], Math.max(hdrInt[1], hdrInt[2])));
                float scale = (maxC > 1.8f) ? (1.15f / maxC) : 0.90f;
                lightColor[0] = clamp(hdrInt[0] * scale, 0.45f, 1.05f);
                lightColor[1] = clamp(hdrInt[1] * scale, 0.45f, 1.05f);
                lightColor[2] = clamp(hdrInt[2] * scale, 0.45f, 1.05f);
            }
            if (sh != null && sh.length >= 3) {
                ambientColor[0] = clamp(0.30f + Math.max(0f, sh[0]) * 0.45f, 0.28f, 0.70f);
                ambientColor[1] = clamp(0.32f + Math.max(0f, sh[1]) * 0.45f, 0.28f, 0.70f);
                ambientColor[2] = clamp(0.35f + Math.max(0f, sh[2]) * 0.45f, 0.28f, 0.70f);
            }
            colorCorrection[0] = 1.0f;
            colorCorrection[1] = 1.0f;
            colorCorrection[2] = 1.0f;
        } catch (Throwable fallbackAmbientIntensity) {
            float intensity = clamp(estimate.getPixelIntensity(), 0.35f, 1.25f);
            lightColor[0] = 0.85f * intensity;
            lightColor[1] = 0.84f * intensity;
            lightColor[2] = 0.80f * intensity;
            ambientColor[0] = 0.38f * intensity;
            ambientColor[1] = 0.40f * intensity;
            ambientColor[2] = 0.44f * intensity;
        }

        // Transform world light direction into view coordinates
        viewLightDir[0] = viewMatrix[0] * worldLightDir[0] + viewMatrix[4] * worldLightDir[1] + viewMatrix[8] * worldLightDir[2];
        viewLightDir[1] = viewMatrix[1] * worldLightDir[0] + viewMatrix[5] * worldLightDir[1] + viewMatrix[9] * worldLightDir[2];
        viewLightDir[2] = viewMatrix[2] * worldLightDir[0] + viewMatrix[6] * worldLightDir[1] + viewMatrix[10] * worldLightDir[2];
    }

    private void processPendingConfigurationActions() {
        boolean reposition;
        Float rotDelta;
        BoardSize nextSize;
        synchronized (actionLock) {
            reposition = pendingReposition;
            pendingReposition = false;
            rotDelta = pendingRotateDelta;
            pendingRotateDelta = null;
            nextSize = pendingBoardSize;
            pendingBoardSize = null;
        }
        if (nextSize != null) {
            this.boardSize = nextSize;
        }
        if (rotDelta != null) {
            this.boardYawDeg = (this.boardYawDeg + rotDelta) % 360.0f;
        }
        if (reposition) {
            if (placedAnchor != null) {
                placedAnchor.detach();
                placedAnchor = null;
            }
            clearSelection();
            clearPendingPointerActions();
            lastReportedState = null;
        }
    }

    private void processPlacedInteractionActions(float[] boardModel) {
        Float tapX, tapY;
        boolean doMove, doDown, doDrag, doUp, doCancel;
        float mx, my, dx, dy, px, py, ux, uy;
        synchronized (actionLock) {
            tapX = pendingTapX; tapY = pendingTapY;
            pendingTapX = null; pendingTapY = null;
            doMove = pendingPointerMove; mx = pendingMoveX; my = pendingMoveY; pendingPointerMove = false;
            doDown = pendingPointerDown; dx = pendingDownX; dy = pendingDownY; pendingPointerDown = false;
            doDrag = pendingPointerDrag; px = pendingDragX; py = pendingDragY; pendingPointerDrag = false;
            doUp = pendingPointerUp; ux = pendingUpX; uy = pendingUpY; pendingPointerUp = false;
            doCancel = pendingCancelDrag; pendingCancelDrag = false;
        }

        if (doCancel) {
            clearSelection();
        }
        if (doMove) {
            float[] hit = ArBoardTransform.screenRayToBoardSquare(
                    mx, my, viewportWidth, viewportHeight, viewMatrix, projMatrix, boardModel);
            if (hit != null) {
                hoverFile = (int) hit[0];
                hoverRank = (int) hit[1];
            } else {
                hoverFile = -1;
                hoverRank = -1;
            }
        }
        if (doDown) {
            handlePointerDownAtScreen(dx, dy, boardModel);
        }
        if (doDrag && draggingPiece && selectedPiece != null) {
            float[] hit = ArBoardTransform.screenRayToBoardSquare(
                    px, py, viewportWidth, viewportHeight, viewMatrix, projMatrix, boardModel);
            if (hit != null) {
                hoverFile = (int) hit[0];
                hoverRank = (int) hit[1];
                dragLocalX = clamp(hit[2], -4.0f, 4.0f);
                dragLocalZ = clamp(hit[3], -4.0f, 4.0f);
            }
        }
        if (doUp) {
            handlePointerUpAtScreen(ux, uy, boardModel);
        }
        if (tapX != null && tapY != null) {
            handleTapAtScreen(tapX, tapY, boardModel);
        }
    }

    private void handleTapAtScreen(float sx, float sy, float[] boardModel) {
        float[] hit = ArBoardTransform.screenRayToBoardSquare(
                sx, sy, viewportWidth, viewportHeight, viewMatrix, projMatrix, boardModel);
        if (hit == null) {
            if (selectedPiece != null) {
                clearSelection();
                notifySelection("Selection cleared");
            }
            return;
        }
        int f = (int) hit[0];
        int r = (int) hit[1];
        hoverFile = f;
        hoverRank = r;

        if (selectedPiece != null) {
            if (f == selectedFile && r == selectedRank) {
                clearSelection();
                notifySelection("Deselected");
                return;
            }
            String coord = ChessMove.toCoord(f, r);
            if (legalCoords.contains(coord)) {
                commitMoveOrRequestPromotion(selectedFile, selectedRank, f, r);
                return;
            }
        }

        ChessPiece candidate = chessGame.getPiece(f, r);
        if (candidate != null && candidate.getColor() == chessGame.getCurrentTurn()) {
            selectSquare(f, r, candidate);
            selectedByClickIdle = true;
            notifySelection("Selected " + candidate.getDisplayName() + " — tap highlighted square");
        } else {
            if (selectedPiece != null && !legalCoords.contains(ChessMove.toCoord(f, r))) {
                clearSelection();
            }
            notifySelection(candidate != null ? "Opponent piece" : "Empty square");
        }
    }

    private void handlePointerDownAtScreen(float sx, float sy, float[] boardModel) {
        float[] hit = ArBoardTransform.screenRayToBoardSquare(
                sx, sy, viewportWidth, viewportHeight, viewMatrix, projMatrix, boardModel);
        if (hit == null) {
            clearSelection();
            return;
        }
        int f = (int) hit[0];
        int r = (int) hit[1];
        hoverFile = f;
        hoverRank = r;

        if (selectedPiece != null && !draggingPiece && selectedByClickIdle) {
            if (f == selectedFile && r == selectedRank) {
                clearSelection();
                notifySelection("Deselected");
                return;
            }
            if (legalCoords.contains(ChessMove.toCoord(f, r))) {
                commitMoveOrRequestPromotion(selectedFile, selectedRank, f, r);
                return;
            }
        }

        ChessPiece candidate = chessGame.getPiece(f, r);
        if (candidate != null && candidate.getColor() == chessGame.getCurrentTurn()) {
            selectSquare(f, r, candidate);
            draggingPiece = true;
            selectedByClickIdle = false;
            dragLocalX = clamp(hit[2], -4.0f, 4.0f);
            dragLocalZ = clamp(hit[3], -4.0f, 4.0f);
            notifySelection("Dragging " + candidate.getDisplayName());
        } else {
            clearSelection();
        }
    }

    private void handlePointerUpAtScreen(float sx, float sy, float[] boardModel) {
        if (!draggingPiece || selectedPiece == null) {
            return;
        }
        float[] hit = ArBoardTransform.screenRayToBoardSquare(
                sx, sy, viewportWidth, viewportHeight, viewMatrix, projMatrix, boardModel);
        if (hit == null) {
            clearSelection();
            notifySelection("Move cancelled");
            return;
        }
        int f = (int) hit[0];
        int r = (int) hit[1];
        hoverFile = f;
        hoverRank = r;

        if (f == selectedFile && r == selectedRank) {
            draggingPiece = false;
            selectedByClickIdle = true;
            notifySelection("Pinch destination or same square to deselect");
            return;
        }
        commitMoveOrRequestPromotion(selectedFile, selectedRank, f, r);
    }

    private void commitMoveOrRequestPromotion(int fromF, int fromR, int toF, int toR) {
        if (chessGame.isPromotionMove(fromF, fromR, toF, toR) && listener != null) {
            clearSelection();
            listener.onPromotionRequired(fromF, fromR, toF, toR);
            return;
        }
        MoveOutcome outcome = chessGame.tryMoveWithResult(fromF, fromR, toF, toR, null);
        clearSelection();
        if (outcome != null) {
            lastObservedStateVersion = outcome.stateVersion();
            moveAnimator.startMoveAnimation(outcome, System.nanoTime());
            if (listener != null) {
                listener.onMoveCommitted(chessGame.getLastMoveText(), chessGame);
            }
        } else if (listener != null) {
            listener.onFeedbackMessage("Illegal move — piece remains at original square.");
        }
    }

    private void selectSquare(int file, int rank, ChessPiece piece) {
        selectedFile = file;
        selectedRank = rank;
        selectedPiece = piece;
        List<ChessMove> moves = chessGame.getLegalMovesFrom(file, rank);
        Set<String> coords = new HashSet<>(moves.size());
        for (ChessMove m : moves) {
            coords.add(m.getToCoordinate());
        }
        legalCoords = coords;
    }

    private void clearSelection() {
        selectedFile = -1;
        selectedRank = -1;
        selectedPiece = null;
        legalCoords = Set.of();
        draggingPiece = false;
        selectedByClickIdle = false;
    }

    private void drawPreviewFootprint(float[] boardModel) {
        if (overlayProgram == 0 || previewGridMesh == null) {
            return;
        }
        GLES20.glUseProgram(overlayProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);

        prepareOverlayCommonUniforms(0.0f);
        drawOverlayMesh(previewGridMesh, boardModel, 0.22f, 0.88f, 1.0f, 0.82f);

        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void drawPlacedBoardAndPieces(float[] boardModel) {
        long nowNs = System.nanoTime();
        boolean useDepth = (depthSupported && depthOcclusionEnabled && backgroundRenderer.hasDepthData());

        // 1. Soft radial ground shadow under the plinth
        if (overlayProgram != 0 && shadowDiscMesh != null) {
            GLES20.glUseProgram(overlayProgram);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            prepareOverlayCommonUniforms(1.0f);
            setLocalTransform(pieceLocalMatrix, 0f, 0.002f, 0f, 0f, 5.45f, 1f, 5.45f);
            ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);
            drawOverlayMesh(shadowDiscMesh, pieceModelMatrix, 0.02f, 0.03f, 0.06f, 0.42f);
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }

        // 2. Plinth, gold trim, and 64 alternating raised beveled squares
        if (litProgram != 0) {
            GLES20.glUseProgram(litProgram);
            prepareLitCommonUniforms(useDepth);

            drawLitMesh(plinthMesh, boardModel, 0.13f, 0.11f, 0.10f, 1.0f, 0.22f, 24.0f, 0.16f);
            drawLitMesh(trimMesh, boardModel, 0.78f, 0.64f, 0.34f, 1.0f, 0.55f, 48.0f, 0.20f);

            MoveOutcome lastOutcome = chessGame.getLastMoveOutcome();
            ChessMove lastMove = (lastOutcome != null) ? lastOutcome.move() : null;

            for (int rank = 0; rank < ChessBoard.SIZE; rank++) {
                float wz = ArBoardTransform.squareCenterLocalZ(rank);
                for (int file = 0; file < ChessBoard.SIZE; file++) {
                    float wx = ArBoardTransform.squareCenterLocalX(file);
                    boolean light = ((file + rank) % 2) != 0;

                    float r = light ? 0.87f : 0.17f;
                    float g = light ? 0.81f : 0.21f;
                    float b = light ? 0.69f : 0.29f;
                    float spec = light ? 0.22f : 0.28f;
                    float rim = 0.06f;

                    String coord = ChessMove.toCoord(file, rank);
                    if (file == selectedFile && rank == selectedRank) {
                        r = 0.22f; g = 0.75f; b = 0.96f; spec = 0.45f; rim = 0.35f;
                    } else if (legalCoords.contains(coord)) {
                        ChessPiece occ = chessGame.getPiece(file, rank);
                        if (occ != null && occ.getColor() != chessGame.getCurrentTurn()) {
                            r = 0.94f; g = 0.35f; b = 0.35f; // capture square
                        } else {
                            r = 0.22f; g = 0.83f; b = 0.58f; // quiet legal destination
                        }
                        spec = 0.38f;
                        rim = 0.28f;
                    } else if (file == hoverFile && rank == hoverRank) {
                        r = 0.95f; g = 0.76f; b = 0.22f; rim = 0.26f;
                    } else if (lastMove != null && ((file == lastMove.getFromFile() && rank == lastMove.getFromRank())
                            || (file == lastMove.getToFile() && rank == lastMove.getToRank()))) {
                        r = light ? 0.88f : 0.28f;
                        g = light ? 0.84f : 0.36f;
                        b = light ? 0.52f : 0.34f;
                    }

                    setLocalTransform(pieceLocalMatrix, wx, 0f, wz, 0f, 1f, 1f, 1f);
                    ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);
                    drawLitMesh(raisedSquareMesh, pieceModelMatrix, r, g, b, 1.0f, spec, 32.0f, rim);
                }
            }
        }

        // 3. Soft holographic selection & legal move rings on board surface
        if (overlayProgram != 0 && selectedPiece != null) {
            GLES20.glUseProgram(overlayProgram);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            prepareOverlayCommonUniforms(0.0f);

            setLocalTransform(pieceLocalMatrix,
                    ArBoardTransform.squareCenterLocalX(selectedFile),
                    ArBoardTransform.BOARD_TOP_Y + 0.005f,
                    ArBoardTransform.squareCenterLocalZ(selectedRank),
                    0f, 1f, 1f, 1f);
            ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);
            drawOverlayMesh(highlightRingMesh, pieceModelMatrix, 0.22f, 0.88f, 1.0f, 0.92f);

            for (ChessMove m : chessGame.getLegalMovesFrom(selectedFile, selectedRank)) {
                ChessPiece occ = chessGame.getPiece(m.getToFile(), m.getToRank());
                boolean isCap = (occ != null || m.isEnPassant());
                setLocalTransform(pieceLocalMatrix,
                        ArBoardTransform.squareCenterLocalX(m.getToFile()),
                        ArBoardTransform.BOARD_TOP_Y + 0.005f,
                        ArBoardTransform.squareCenterLocalZ(m.getToRank()),
                        0f, 1f, 1f, 1f);
                ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);
                drawOverlayMesh(
                        isCap ? highlightRingMesh : highlightTileMesh,
                        pieceModelMatrix,
                        isCap ? 0.98f : 0.24f,
                        isCap ? 0.30f : 0.92f,
                        isCap ? 0.30f : 0.62f,
                        isCap ? 0.92f : 0.34f
                );
            }
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }

        // 4. All active chess pieces + contact shadows + move animations + fading captures
        ChessBoard boardSnapshot = chessGame.getBoardSnapshot();
        PieceMoveAnimator.FadingCapture fadingCapture = moveAnimator.getFadingCapture(nowNs);

        // Contact shadows pass (blended underneath bases)
        if (overlayProgram != 0 && shadowDiscMesh != null) {
            GLES20.glUseProgram(overlayProgram);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            prepareOverlayCommonUniforms(1.0f);

            for (int rank = 0; rank < ChessBoard.SIZE; rank++) {
                for (int file = 0; file < ChessBoard.SIZE; file++) {
                    ChessPiece piece = boardSnapshot.getPiece(file, rank);
                    if (piece == null) continue;
                    boolean isDragged = draggingPiece && file == selectedFile && rank == selectedRank;
                    float sx, sz, sScale;
                    if (isDragged) {
                        sx = dragLocalX; sz = dragLocalZ; sScale = 0.32f;
                    } else {
                        moveAnimator.samplePiecePose(file, rank, nowNs, poseSampleScratch, typeScratch);
                        sx = poseSampleScratch[0];
                        sz = poseSampleScratch[2];
                        float lift = Math.max(0f, poseSampleScratch[1] - ArBoardTransform.BOARD_TOP_Y);
                        sScale = clamp(0.41f - lift * 0.10f, 0.25f, 0.41f);
                    }
                    setLocalTransform(pieceLocalMatrix, sx, ArBoardTransform.BOARD_TOP_Y + 0.004f, sz,
                            0f, sScale, 1f, sScale);
                    ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);
                    drawOverlayMesh(shadowDiscMesh, pieceModelMatrix, 0.02f, 0.03f, 0.05f, 0.56f);
                }
            }
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }

        // Solid sculpted 3D chess piece geometry pass
        if (litProgram != 0) {
            GLES20.glUseProgram(litProgram);
            prepareLitCommonUniforms(useDepth);

            for (int rank = 0; rank < ChessBoard.SIZE; rank++) {
                for (int file = 0; file < ChessBoard.SIZE; file++) {
                    ChessPiece piece = boardSnapshot.getPiece(file, rank);
                    if (piece == null) continue;

                    boolean isDragged = draggingPiece && file == selectedFile && rank == selectedRank;
                    float px, py, pz, pScale;
                    Type renderType = piece.getType();
                    if (isDragged) {
                        px = dragLocalX;
                        py = ArBoardTransform.BOARD_TOP_Y + 0.42f;
                        pz = dragLocalZ;
                        pScale = 1.0f;
                    } else {
                        moveAnimator.samplePiecePose(file, rank, nowNs, poseSampleScratch, typeScratch);
                        px = poseSampleScratch[0];
                        py = poseSampleScratch[1];
                        pz = poseSampleScratch[2];
                        pScale = poseSampleScratch[3];
                        if (typeScratch[0] != null) {
                            renderType = typeScratch[0];
                        }
                    }
                    drawSinglePiece(boardModel, piece.getColor(), renderType, px, py, pz, pScale, 1.0f);
                }
            }

            if (fadingCapture != null) {
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                drawSinglePiece(
                        boardModel,
                        fadingCapture.piece.getColor(),
                        fadingCapture.piece.getType(),
                        fadingCapture.localX,
                        fadingCapture.localY,
                        fadingCapture.localZ,
                        fadingCapture.scale,
                        fadingCapture.alpha
                );
                GLES20.glDisable(GLES20.GL_BLEND);
            }
        }
    }

    private void drawSinglePiece(
            float[] boardModel,
            Color color,
            Type type,
            float px,
            float py,
            float pz,
            float scale,
            float alpha
    ) {
        ArGlMesh mesh = pieceMeshes.get(type);
        if (mesh == null) return;
        float yaw = (color == Color.WHITE) ? 0.0f : (float) Math.PI;
        setLocalTransform(pieceLocalMatrix, px, py, pz, yaw, scale, scale, scale);
        ArBoardTransform.multiplyMM(pieceModelMatrix, boardModel, pieceLocalMatrix);

        boolean white = (color == Color.WHITE);
        float r = white ? 0.95f : 0.16f;
        float g = white ? 0.91f : 0.18f;
        float b = white ? 0.83f : 0.23f;
        float spec = white ? 0.40f : 0.56f;
        float shininess = white ? 36.0f : 56.0f;
        drawLitMesh(mesh, pieceModelMatrix, r, g, b, alpha, spec, shininess, 0.24f);
    }

    private void prepareLitCommonUniforms(boolean useDepth) {
        GLES20.glUniform3fv(uLitViewLightDirLoc, 1, viewLightDir, 0);
        GLES20.glUniform3fv(uLitLightColorLoc, 1, lightColor, 0);
        GLES20.glUniform3fv(uLitAmbientColorLoc, 1, ambientColor, 0);
        GLES20.glUniform3fv(uLitColorCorrLoc, 1, colorCorrection, 0);
        GLES20.glUniform1f(uLitUseDepthLoc, useDepth ? 1.0f : 0.0f);
        GLES20.glUniform2f(uLitScreenSizeLoc, viewportWidth, viewportHeight);
        if (useDepth) {
            backgroundRenderer.getDepthUvMapping(depthOrigin, depthAxisX, depthAxisY);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backgroundRenderer.getDepthTextureId());
            GLES20.glUniform1i(uLitDepthTexLoc, 1);
            GLES20.glUniform2fv(uLitDepthOriginLoc, 1, depthOrigin, 0);
            GLES20.glUniform2fv(uLitDepthAxisXLoc, 1, depthAxisX, 0);
            GLES20.glUniform2fv(uLitDepthAxisYLoc, 1, depthAxisY, 0);
        }
    }

    private void prepareOverlayCommonUniforms(float radialFade) {
        boolean useDepth = (depthSupported && depthOcclusionEnabled && backgroundRenderer.hasDepthData());
        GLES20.glUniform1f(uOvRadialFadeLoc, radialFade);
        GLES20.glUniform1f(uOvUseDepthLoc, useDepth ? 1.0f : 0.0f);
        GLES20.glUniform2f(uOvScreenSizeLoc, viewportWidth, viewportHeight);
        if (useDepth) {
            backgroundRenderer.getDepthUvMapping(depthOrigin, depthAxisX, depthAxisY);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backgroundRenderer.getDepthTextureId());
            GLES20.glUniform1i(uOvDepthTexLoc, 1);
            GLES20.glUniform2fv(uOvDepthOriginLoc, 1, depthOrigin, 0);
            GLES20.glUniform2fv(uOvDepthAxisXLoc, 1, depthAxisX, 0);
            GLES20.glUniform2fv(uOvDepthAxisYLoc, 1, depthAxisY, 0);
        }
    }

    private void drawLitMesh(
            ArGlMesh mesh,
            float[] model,
            float r, float g, float b, float a,
            float spec, float shininess, float holoRim
    ) {
        if (mesh == null) return;
        ArBoardTransform.multiplyMM(mvMatrix, viewMatrix, model);
        ArBoardTransform.multiplyMM(mvpMatrix, vpMatrix, model);
        ArBoardTransform.computeNormalMatrix3x3(mvMatrix, normalMat9);

        GLES20.glUniformMatrix4fv(uLitMvLoc, 1, false, mvMatrix, 0);
        GLES20.glUniformMatrix4fv(uLitMvpLoc, 1, false, mvpMatrix, 0);
        GLES20.glUniformMatrix3fv(uLitNormalMatLoc, 1, false, normalMat9, 0);
        GLES20.glUniform4f(uLitBaseColorLoc, r, g, b, a);
        GLES20.glUniform1f(uLitSpecLoc, spec);
        GLES20.glUniform1f(uLitShininessLoc, shininess);
        GLES20.glUniform1f(uLitHoloRimLoc, holoRim);
        mesh.draw(aLitPosLoc, aLitNormLoc);
    }

    private void drawOverlayMesh(ArGlMesh mesh, float[] model, float r, float g, float b, float a) {
        if (mesh == null) return;
        ArBoardTransform.multiplyMM(mvMatrix, viewMatrix, model);
        ArBoardTransform.multiplyMM(mvpMatrix, vpMatrix, model);
        GLES20.glUniformMatrix4fv(uOvMvLoc, 1, false, mvMatrix, 0);
        GLES20.glUniformMatrix4fv(uOvMvpLoc, 1, false, mvpMatrix, 0);
        GLES20.glUniform4f(uOvColorLoc, r, g, b, a);
        mesh.draw(aOvPosLoc, aOvNormLoc);
    }

    private HitResult findHorizontalFloorHit(Frame frame, float screenX, float screenY) {
        for (HitResult hit : frame.hitTest(screenX, screenY)) {
            Trackable trackable = hit.getTrackable();
            if (trackable instanceof Plane plane
                    && plane.getType() == Plane.Type.HORIZONTAL_UPWARD_FACING
                    && plane.getTrackingState() == TrackingState.TRACKING
                    && plane.isPoseInPolygon(hit.getHitPose())) {
                return hit;
            }
        }
        return null;
    }

    private void reportPlacementState(BoardPlacementState next) {
        if (next != lastReportedState) {
            lastReportedState = next;
            if (listener != null) {
                listener.onPlacementStateChanged(next);
            }
        }
    }

    private void notifySelection(String msg) {
        if (listener != null) {
            listener.onSelectionChanged(selectedPiece, msg);
        }
    }

    private void clearPendingPointerActions() {
        synchronized (actionLock) {
            pendingPointerMove = false;
            pendingPointerDown = false;
            pendingPointerDrag = false;
            pendingPointerUp = false;
            pendingCancelDrag = false;
        }
    }

    private int getDisplayRotation() {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) {
            Display display = wm.getDefaultDisplay();
            if (display != null) {
                return display.getRotation();
            }
        }
        return 0;
    }

    private static void setLocalTransform(
            float[] out16,
            float tx, float ty, float tz,
            float yawRad,
            float sx, float sy, float sz
    ) {
        float c = (yawRad == 0f) ? 1f : (float) Math.cos(yawRad);
        float s = (yawRad == 0f) ? 0f : (float) Math.sin(yawRad);
        out16[0] =  c * sx; out16[4] = 0f; out16[8]  =  s * sz; out16[12] = tx;
        out16[1] =  0f;     out16[5] = sy; out16[9]  =  0f;     out16[13] = ty;
        out16[2] = -s * sx; out16[6] = 0f; out16[10] =  c * sz; out16[14] = tz;
        out16[3] =  0f;     out16[7] = 0f; out16[11] =  0f;     out16[15] = 1f;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
