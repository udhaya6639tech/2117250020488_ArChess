package com.archess.android.ar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import com.archess.android.game.SharedChessSession;
import com.archess.android.hand.CursorStateTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.engine.ChessBoard;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Type;
import com.archess.graphics.software.Projection3D;
import com.archess.graphics.software.SoftwareCamera;
import com.archess.graphics.software.SoftwareChessboardRenderer;
import com.archess.graphics.software.SoftwareChessPieceRenderer;
import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Full-screen 3D chessboard view combining:
 * <ul>
 *   <li>Clean opaque 3D 8x8 chessboard &amp; all 32 sculpted pieces with contact shadows</li>
 *   <li>High-contrast large (~2.7x) virtual mouse arrow cursor with tip reticle, pressed scale &amp; drag ring</li>
 *   <li>Smooth 60 FPS cursor glide interpolation</li>
 *   <li>Full touchscreen tap-to-move, drag-and-drop, 1-finger orbit, and 2-finger zoom</li>
 * </ul>
 */
public class ArChessOverlayView extends View {

    public interface GameListener {
        void onMoveCommitted(String algebraic, ChessGame game);
        void onSelectionChanged(ChessPiece piece, String actionText);
        void onFeedbackMessage(String message);
        void onTrackingHudUpdate(TrackingStatus status, boolean cursorVisible, double trackingFps);
        default void onPromotionRequired(int fromFile, int fromRank, int toFile, int toRank) {
        }
    }

    private static final int MAX_RENDER_DIM = 520;
    private static final int BG_SLATE = 0xFF090D18;

    // Large ~2.7x mouse arrow geometry (tip anchored at (0, 0) in dp units)
    private static final float[] ARROW_DP_X = {0f, 0f, 13.5f, 22.0f, 30.0f, 21.5f, 38.0f};
    private static final float[] ARROW_DP_Y = {0f, 52.0f, 40.5f, 59.0f, 54.0f, 35.5f, 35.5f};

    private static final int CURSOR_GLOW_IDLE = Color.argb(95, 0, 229, 255);
    private static final int CURSOR_GLOW_PRESSED = Color.argb(135, 0, 255, 127);
    private static final int CURSOR_SHADOW = Color.argb(150, 0, 0, 0);
    private static final int CURSOR_OUTER_DARK = Color.rgb(5, 8, 20);
    private static final int CURSOR_FILL_IDLE = Color.rgb(0, 229, 255);       // Electric cyan: clear over ivory & charcoal
    private static final int CURSOR_FILL_PRESSED = Color.rgb(0, 255, 127);    // Bright emerald green on pinch/drag
    private static final int CURSOR_INNER_HIGHLIGHT = Color.argb(235, 255, 255, 255);

    private final ChessGame chessGame = SharedChessSession.getGame();
    private final SoftwareCamera camera = new SoftwareCamera();
    private final Projection3D projection = new Projection3D();
    private final SoftwareChessboardRenderer boardRenderer = new SoftwareChessboardRenderer();
    private final SoftwareChessPieceRenderer pieceRenderer = new SoftwareChessPieceRenderer();
    private final float[] basisScratch = new float[12];

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint cursorFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorInnerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cursorPath = new Path();
    private final Path cursorShadowPath = new Path();
    private final Rect srcRect = new Rect();
    private final Rect boardDestRect = new Rect();

    private ScaleGestureDetector scaleDetector;
    private GameListener listener;

    private int[] renderPixels;
    private float[] zBuffer;
    private Bitmap boardBitmap;
    private int renderW = 0;
    private int renderH = 0;

    private volatile boolean fingerMouseMode = true;
    private volatile boolean virtualCursorVisible = false;
    private volatile boolean virtualMouseButtonDown = false;
    private volatile float targetCursorX = 0.5f;
    private volatile float targetCursorY = 0.5f;
    private float displayCursorX = 0.5f;
    private float displayCursorY = 0.5f;
    private boolean hasDisplayCursor = false;
    private float pressScaleAnim = 1.0f;

    private int safeTopPx = 180;
    private int safeBottomPx = 150;

    // Chess interaction state
    private int selectedFile = -1;
    private int selectedRank = -1;
    private ChessPiece selectedPiece = null;
    private Set<String> legalCoords = Set.of();
    private boolean draggingPiece = false;
    private boolean selectedByClickIdle = false;
    private int hoverFile = -1;
    private int hoverRank = -1;
    private float dragWorldX = 0.0f;
    private float dragWorldZ = 0.0f;

    // Touchscreen state (camera tracking never interferes while active)
    private boolean touchActive = false;
    private boolean touchDraggingPiece = false;
    private boolean touchHandledAtDown = false;
    private float downX;
    private float downY;
    private float lastTouchX;
    private float lastTouchY;
    private boolean touchOrbitMoved = false;
    private boolean cameraConfiguredForOrientation = false;

    public ArChessOverlayView(Context context) {
        super(context);
        init(context);
    }

    public ArChessOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ArChessOverlayView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        safeTopPx = Math.round(92 * density);
        safeBottomPx = Math.round(74 * density);

        cursorFillPaint.setStyle(Paint.Style.FILL);

        cursorOutlinePaint.setStyle(Paint.Style.STROKE);
        cursorOutlinePaint.setStrokeCap(Paint.Cap.ROUND);
        cursorOutlinePaint.setStrokeJoin(Paint.Join.ROUND);
        cursorOutlinePaint.setStrokeWidth(4.2f * density);
        cursorOutlinePaint.setColor(CURSOR_OUTER_DARK);

        cursorInnerStrokePaint.setStyle(Paint.Style.STROKE);
        cursorInnerStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        cursorInnerStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        cursorInnerStrokePaint.setStrokeWidth(1.5f * density);
        cursorInnerStrokePaint.setColor(CURSOR_INNER_HIGHLIGHT);

        reticlePaint.setStyle(Paint.Style.STROKE);
        reticlePaint.setStrokeCap(Paint.Cap.ROUND);

        resetCameraView();

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                camera.zoom((1.0f - factor) * 8.0f);
                invalidate();
                return true;
            }
        });
    }

    public ChessGame getChessGame() {
        return chessGame;
    }

    public void setGameListener(GameListener listener) {
        this.listener = listener;
    }

    public void setSafeInsets(int topPx, int bottomPx) {
        this.safeTopPx = Math.max(40, topPx);
        this.safeBottomPx = Math.max(40, bottomPx);
        invalidate();
    }

    public void setFingerMouseMode(boolean enabled) {
        this.fingerMouseMode = enabled;
        if (!enabled) {
            hideVirtualCursorAndCancelDrag();
        }
        invalidate();
    }

    public boolean isFingerMouseMode() {
        return fingerMouseMode;
    }

    public boolean isVirtualCursorVisible() {
        return virtualCursorVisible;
    }

    public void hideVirtualCursorAndCancelDrag() {
        virtualCursorVisible = false;
        virtualMouseButtonDown = false;
        hasDisplayCursor = false;
        pressScaleAnim = 1.0f;
        if (draggingPiece) {
            clearSelection();
        } else {
            hoverFile = -1;
            hoverRank = -1;
        }
        invalidate();
    }

    public void resetCameraView() {
        camera.orbit(-camera.getYawDegrees(), 90.0f - camera.getPitchDegrees());
        camera.orbit(0.0f, -24.0f);
        float targetDist = (getWidth() > 0 && getWidth() < getHeight()) ? 16.4f : 14.0f;
        camera.zoom(targetDist - camera.getDistance());
        invalidate();
    }

    public void clearSelection() {
        selectedFile = -1;
        selectedRank = -1;
        selectedPiece = null;
        legalCoords = Set.of();
        draggingPiece = false;
        selectedByClickIdle = false;
        invalidate();
    }

    public boolean undoMove() {
        clearSelection();
        boolean ok = chessGame.undo();
        invalidate();
        return ok;
    }

    public void restartGame() {
        chessGame.restart();
        clearSelection();
        invalidate();
    }

    /**
     * Receives hidden-camera finger tracking updates from the background analyzer thread.
     */
    public void onTrackingUpdate(HandTrackingResult result, TrackingStatus status, double trackingFps) {
        if (result == null) {
            return;
        }
        post(() -> {
            if (!isAttachedToWindow()) {
                return;
            }
            if (!fingerMouseMode || touchActive) {
                if (virtualCursorVisible && touchActive) {
                    virtualCursorVisible = false;
                    invalidate();
                }
                return;
            }
            processTrackingGesture(result, status, trackingFps);
            invalidate();
        });
    }

    private void processTrackingGesture(HandTrackingResult tr, TrackingStatus status, double trackingFps) {
        if (tr.getHandStatus() == HandStatus.HAND_LOST
                || tr.getHandStatus() == HandStatus.HAND_NOT_DETECTED
                || !tr.hasCursor()) {
            boolean wasDragging = draggingPiece || selectedPiece != null;
            virtualCursorVisible = false;
            virtualMouseButtonDown = false;
            hasDisplayCursor = false;
            hoverFile = -1;
            hoverRank = -1;
            if (wasDragging) {
                clearSelection();
                if (tr.getHandStatus() == HandStatus.HAND_LOST && listener != null) {
                    listener.onFeedbackMessage("Hand lost — active drag cancelled safely.");
                }
            }
            if (listener != null) {
                listener.onTrackingHudUpdate(status, false, trackingFps);
            }
            return;
        }

        boolean portrait = getHeight() > getWidth();
        float[] mapped = CursorStateTracker.mapCameraToBoard(tr.getSmoothedIndexX(), tr.getSmoothedIndexY(), portrait);
        float bx = mapped[0];
        float by = mapped[1];

        virtualCursorVisible = true;
        targetCursorX = bx;
        targetCursorY = by;
        if (!hasDisplayCursor) {
            displayCursorX = bx;
            displayCursorY = by;
            hasDisplayCursor = true;
        }

        GestureState gesture = tr.getGestureState();
        switch (gesture) {
            case PINCH_DETECTED -> {
                if (!virtualMouseButtonDown) {
                    virtualMouseButtonDown = true;
                    onPointerDown(bx, by);
                } else {
                    onPointerDrag(bx, by);
                }
            }
            case PINCH_HOLDING, RELEASE_CONFIRMING -> {
                if (virtualMouseButtonDown) {
                    onPointerDrag(bx, by);
                } else {
                    onPointerMove(bx, by);
                }
            }
            case PINCH_RELEASED -> {
                boolean wasDown = virtualMouseButtonDown;
                virtualMouseButtonDown = false;
                if (wasDown) {
                    onPointerUp(bx, by);
                } else {
                    onPointerMove(bx, by);
                }
            }
            case NO_PINCH, PINCH_CONFIRMING -> {
                virtualMouseButtonDown = false;
                if (draggingPiece) {
                    clearSelection();
                }
                onPointerMove(bx, by);
            }
        }

        if (listener != null) {
            TrackingStatus hudStatus = draggingPiece
                    ? TrackingStatus.DRAGGING
                    : (virtualMouseButtonDown ? TrackingStatus.PINCH_PRESSED : status);
            listener.onTrackingHudUpdate(hudStatus, true, trackingFps);
        }
    }

    // --- Unified Pointer State Machine (Virtual Mouse + Touchscreen) ---

    private void onPointerMove(float boardNormX, float boardNormY) {
        float[] mapped = mapBoardNormToSquare(boardNormX, boardNormY);
        if (mapped != null) {
            hoverFile = (int) mapped[0];
            hoverRank = (int) mapped[1];
        } else {
            hoverFile = -1;
            hoverRank = -1;
        }
    }

    private void onPointerDown(float boardNormX, float boardNormY) {
        float[] mapped = mapBoardNormToSquare(boardNormX, boardNormY);
        if (mapped == null) {
            clearSelection();
            return;
        }
        int f = (int) mapped[0];
        int r = (int) mapped[1];
        float wx = mapped[2];
        float wz = mapped[3];
        hoverFile = f;
        hoverRank = r;

        if (selectedPiece != null && !draggingPiece && selectedByClickIdle) {
            if (f == selectedFile && r == selectedRank) {
                clearSelection();
                notifySelection("Deselected");
                return;
            }
            String coord = "" + (char) ('A' + f) + (r + 1);
            if (legalCoords.contains(coord)) {
                commitOrRejectMove(f, r);
                return;
            }
        }

        if (draggingPiece && selectedPiece != null) {
            return;
        }

        ChessPiece candidate = chessGame.getPiece(f, r);
        if (candidate != null && candidate.getColor() == chessGame.getCurrentTurn()) {
            selectSquare(f, r, candidate);
            draggingPiece = true;
            selectedByClickIdle = false;
            dragWorldX = clamp(wx, -4.0f, 4.0f);
            dragWorldZ = clamp(wz, -4.0f, 4.0f);
            notifySelection("Selected " + candidate.getDisplayName());
        } else {
            clearSelection();
            notifySelection(candidate != null ? "Opponent piece" : "No piece selected");
        }
    }

    private void onPointerDrag(float boardNormX, float boardNormY) {
        float[] mapped = mapBoardNormToSquare(boardNormX, boardNormY);
        if (mapped != null) {
            hoverFile = (int) mapped[0];
            hoverRank = (int) mapped[1];
            if (draggingPiece && selectedPiece != null) {
                dragWorldX = clamp(mapped[2], -4.0f, 4.0f);
                dragWorldZ = clamp(mapped[3], -4.0f, 4.0f);
            }
        }
    }

    private void onPointerUp(float boardNormX, float boardNormY) {
        if (!draggingPiece || selectedPiece == null) {
            return;
        }
        float[] mapped = mapBoardNormToSquare(boardNormX, boardNormY);
        if (mapped == null) {
            clearSelection();
            notifySelection("Move cancelled");
            return;
        }
        int f = (int) mapped[0];
        int r = (int) mapped[1];
        hoverFile = f;
        hoverRank = r;

        if (f == selectedFile && r == selectedRank) {
            draggingPiece = false;
            selectedByClickIdle = true;
            notifySelection("Tap target square or tap again to deselect");
            return;
        }
        commitOrRejectMove(f, r);
    }

    private void commitOrRejectMove(int toFile, int toRank) {
        int fromF = selectedFile;
        int fromR = selectedRank;
        if (chessGame.isPromotionMove(fromF, fromR, toFile, toRank) && listener != null) {
            clearSelection();
            listener.onPromotionRequired(fromF, fromR, toFile, toRank);
            return;
        }
        commitMoveWithPromotion(fromF, fromR, toFile, toRank, null);
    }

    public void commitMoveWithPromotion(int fromFile, int fromRank, int toFile, int toRank, Type promotionChoice) {
        ChessGame.MoveOutcome outcome = chessGame.tryMoveWithResult(fromFile, fromRank, toFile, toRank, promotionChoice);
        clearSelection();
        if (outcome != null) {
            if (listener != null) {
                listener.onMoveCommitted(chessGame.getLastMoveText(), chessGame);
            }
        } else if (listener != null) {
            listener.onFeedbackMessage("Illegal move — piece restored.");
        }
    }

    private void notifySelection(String action) {
        if (listener != null) {
            listener.onSelectionChanged(selectedPiece, action);
        }
    }

    private float[] mapBoardNormToSquare(float boardNormX, float boardNormY) {
        int rw = Math.max(1, renderW > 0 ? renderW : MAX_RENDER_DIM);
        int rh = Math.max(1, renderH > 0 ? renderH : MAX_RENDER_DIM);
        float[] world = camera.screenToBoardPlane(
                clamp(boardNormX, 0.0f, 1.0f), clamp(boardNormY, 0.0f, 1.0f), rw, rh);
        if (world == null) {
            return null;
        }
        int f = (int) Math.floor(world[0] + 4.0f);
        int r = (int) Math.floor(4.0f - world[1]);
        if (!ChessBoard.isInBounds(f, r)) {
            return null;
        }
        return new float[]{f, r, world[0], world[1]};
    }

    private void selectSquare(int file, int rank, ChessPiece piece) {
        selectedFile = file;
        selectedRank = rank;
        selectedPiece = piece;
        List<ChessMove> moves = chessGame.getLegalMovesFrom(file, rank);
        Set<String> coords = new HashSet<>(moves.size());
        for (ChessMove m : moves) {
            coords.add("" + (char) ('A' + m.getToFile()) + (m.getToRank() + 1));
        }
        legalCoords = coords;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!cameraConfiguredForOrientation || (w < h) != (oldw < oldh)) {
            cameraConfiguredForOrientation = true;
            float desiredDist = (w < h) ? 16.4f : 14.0f;
            camera.zoom(desiredDist - camera.getDistance());
        }
    }

    // --- Touchscreen Controls (Tap + Drag-and-Drop + Orbit/Zoom) ---

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (event.getPointerCount() > 1) {
            touchOrbitMoved = true;
            if (touchDraggingPiece) {
                clearSelection();
                touchDraggingPiece = false;
            }
            return true;
        }

        computeBoardRect(getWidth(), getHeight(), boardDestRect);
        float bnx = (event.getX() - boardDestRect.left) / Math.max(1.0f, boardDestRect.width());
        float bny = (event.getY() - boardDestRect.top) / Math.max(1.0f, boardDestRect.height());

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                touchActive = true;
                downX = event.getX();
                downY = event.getY();
                lastTouchX = downX;
                lastTouchY = downY;
                touchOrbitMoved = false;
                touchHandledAtDown = false;
                boolean wasIdleSelection = (selectedPiece != null && !draggingPiece && selectedByClickIdle);

                float[] hit = mapBoardNormToSquare(bnx, bny);
                if (hit != null) {
                    int hf = (int) hit[0];
                    int hr = (int) hit[1];
                    ChessPiece tapped = chessGame.getPiece(hf, hr);
                    String coord = "" + (char) ('A' + hf) + (hr + 1);
                    if ((tapped != null && tapped.getColor() == chessGame.getCurrentTurn())
                            || (wasIdleSelection && legalCoords.contains(coord))) {
                        onPointerDown(bnx, bny);
                        touchHandledAtDown = true;
                        touchDraggingPiece = draggingPiece;
                        invalidate();
                        return true;
                    }
                }
                touchDraggingPiece = false;
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                if (touchDraggingPiece) {
                    onPointerDrag(bnx, bny);
                    invalidate();
                } else if (Math.hypot(event.getX() - downX, event.getY() - downY) > 14.0) {
                    touchOrbitMoved = true;
                    camera.orbit(-dx * 0.35f, dy * 0.28f);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP -> {
                if (touchDraggingPiece) {
                    onPointerUp(bnx, bny);
                } else if (!touchOrbitMoved && !touchHandledAtDown) {
                    onPointerDown(bnx, bny);
                    if (draggingPiece) {
                        onPointerUp(bnx, bny);
                    }
                }
                touchDraggingPiece = false;
                touchHandledAtDown = false;
                touchActive = false;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL -> {
                if (touchDraggingPiece) {
                    clearSelection();
                }
                touchDraggingPiece = false;
                touchHandledAtDown = false;
                touchActive = false;
                invalidate();
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int viewW = getWidth();
        int viewH = getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }

        computeBoardRect(viewW, viewH, boardDestRect);
        int bw = Math.max(1, boardDestRect.width());
        int bh = Math.max(1, boardDestRect.height());

        float scale = Math.min(1.0f, (float) MAX_RENDER_DIM / Math.max(bw, bh));
        int targetW = Math.max(64, Math.round(bw * scale));
        int targetH = Math.max(64, Math.round(bh * scale));
        ensureRenderBuffers(targetW, targetH);

        Arrays.fill(renderPixels, BG_SLATE);
        Arrays.fill(zBuffer, Float.POSITIVE_INFINITY);

        camera.copyBasis(basisScratch);

        boardRenderer.render(
                projection, basisScratch, renderW, renderH,
                renderPixels, zBuffer,
                selectedFile, selectedRank, hoverFile, hoverRank,
                legalCoords, 255
        );
        pieceRenderer.render(
                projection, chessGame.getBoardSnapshot(), basisScratch, renderW, renderH,
                renderPixels, zBuffer,
                selectedFile, selectedRank, draggingPiece, dragWorldX, dragWorldZ
        );

        boardBitmap.setPixels(renderPixels, 0, renderW, 0, 0, renderW, renderH);
        canvas.drawColor(BG_SLATE);
        srcRect.set(0, 0, renderW, renderH);
        canvas.drawBitmap(boardBitmap, srcRect, boardDestRect, bitmapPaint);

        // Always render the redesigned virtual mouse pointer LAST above all board & piece elements
        if (virtualCursorVisible && fingerMouseMode && !touchActive) {
            boolean needNextAnimFrame = stepCursorAnimation();
            drawVirtualMouseCursor(canvas, boardDestRect);
            if (needNextAnimFrame || draggingPiece) {
                postInvalidateOnAnimation();
            }
        }
    }

    private boolean stepCursorAnimation() {
        float dx = targetCursorX - displayCursorX;
        float dy = targetCursorY - displayCursorY;
        displayCursorX += dx * 0.45f;
        displayCursorY += dy * 0.45f;
        boolean moving = (Math.abs(dx) > 0.0015f || Math.abs(dy) > 0.0015f);
        if (!moving) {
            displayCursorX = targetCursorX;
            displayCursorY = targetCursorY;
        }

        float targetScale = virtualMouseButtonDown ? 0.87f : 1.0f;
        float ds = targetScale - pressScaleAnim;
        pressScaleAnim += ds * 0.42f;
        boolean scaling = Math.abs(ds) > 0.01f;
        if (!scaling) {
            pressScaleAnim = targetScale;
        }
        return moving || scaling;
    }

    private void drawVirtualMouseCursor(Canvas canvas, Rect rect) {
        float density = getResources().getDisplayMetrics().density;
        float cx = clamp(rect.left + displayCursorX * rect.width(), rect.left, rect.right);
        float cy = clamp(rect.top + displayCursorY * rect.height(), rect.top, rect.bottom);

        boolean pressed = virtualMouseButtonDown;
        boolean dragging = draggingPiece;

        // 1. Subtle contrasting outer glow + exact interaction-tip reticle ring
        float tipRadius = 7.0f * density;
        reticlePaint.setColor(pressed ? CURSOR_GLOW_PRESSED : CURSOR_GLOW_IDLE);
        reticlePaint.setStrokeWidth(7.5f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        // Pulsing outer ring while dragging a chess piece
        if (dragging) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(SystemClock.uptimeMillis() * 0.012);
            float dragRadius = (12.0f + 5.0f * pulse) * density;
            reticlePaint.setColor(Color.argb(Math.round(140 + 90 * pulse), 0, 255, 127));
            reticlePaint.setStrokeWidth(2.6f * density);
            canvas.drawCircle(cx, cy, dragRadius, reticlePaint);
        }

        // Exact interaction point dark outline + crisp white/green tip precision ring
        reticlePaint.setColor(CURSOR_OUTER_DARK);
        reticlePaint.setStrokeWidth(4.0f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        reticlePaint.setColor(pressed ? CURSOR_FILL_PRESSED : Color.WHITE);
        reticlePaint.setStrokeWidth(2.0f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        // 2. Large ~2.7x high-contrast mouse arrow anchored cleanly at hotspot tip (cx, cy)
        float s = pressScaleAnim;
        cursorShadowPath.reset();
        cursorPath.reset();
        for (int i = 0; i < ARROW_DP_X.length; i++) {
            float px = cx + ARROW_DP_X[i] * density * s;
            float py = cy + ARROW_DP_Y[i] * density * s;
            float sx = px + 3.5f * density;
            float sy = py + 4.0f * density;
            if (i == 0) {
                cursorPath.moveTo(px, py);
                cursorShadowPath.moveTo(sx, sy);
            } else {
                cursorPath.lineTo(px, py);
                cursorShadowPath.lineTo(sx, sy);
            }
        }
        cursorPath.close();
        cursorShadowPath.close();

        // Dark outer shadow -> heavy navy-black outline -> bright cyan/emerald fill -> inner white bevel
        cursorFillPaint.setColor(CURSOR_SHADOW);
        canvas.drawPath(cursorShadowPath, cursorFillPaint);

        canvas.drawPath(cursorPath, cursorOutlinePaint);

        cursorFillPaint.setColor(pressed ? CURSOR_FILL_PRESSED : CURSOR_FILL_IDLE);
        canvas.drawPath(cursorPath, cursorFillPaint);

        canvas.drawPath(cursorPath, cursorInnerStrokePaint);
    }

    private void computeBoardRect(int viewW, int viewH, Rect outRect) {
        int top = Math.min(safeTopPx, viewH / 4);
        int bottom = Math.max(top + 80, viewH - Math.min(safeBottomPx, viewH / 4));
        int availW = viewW;
        int availH = Math.max(80, bottom - top);

        if (viewW < viewH) {
            int boxH = Math.min(availH, Math.round(availW * 1.05f));
            int cy = top + availH / 2;
            outRect.set(0, cy - boxH / 2, viewW, cy + boxH / 2);
        } else {
            outRect.set(0, top, viewW, bottom);
        }
    }

    private void ensureRenderBuffers(int w, int h) {
        if (renderW == w && renderH == h && boardBitmap != null) {
            return;
        }
        renderW = w;
        renderH = h;
        renderPixels = new int[w * h];
        zBuffer = new float[w * h];
        if (boardBitmap != null && !boardBitmap.isRecycled()) {
            boardBitmap.recycle();
        }
        boardBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
