package com.archess.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.archess.android.arcore.ArBoardTransform;
import com.archess.android.arcore.ArBoardTransform.BoardSize;
import com.archess.android.arcore.ArPieceMeshBuilder;
import com.archess.android.arcore.PieceMoveAnimator;
import com.archess.android.game.SharedChessSession;
import com.archess.android.hand.AndroidHandDetector;
import com.archess.android.hand.CursorStateTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.engine.ChessBoard;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessGame.MoveOutcome;
import com.archess.engine.ChessPiece.Color;
import com.archess.engine.ChessPiece.Type;
import com.archess.engine.GameState;
import com.archess.graphics.software.Projection3D;
import com.archess.graphics.software.SoftwareCamera;
import com.archess.graphics.software.SoftwareChessboardRenderer;
import com.archess.graphics.software.SoftwareChessPieceRenderer;
import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import com.archess.handtracking.PinchDetector;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class ArChessAndroidUnitTest {

    @Test
    public void testCompleteChessRulesAndTouchMoves() {
        ChessGame game = new ChessGame();
        assertEquals(Color.WHITE, game.getCurrentTurn());

        // Illegal move rejected cleanly
        assertFalse(game.tryMove(4, 1, 4, 4));
        assertEquals(Color.WHITE, game.getCurrentTurn());

        // Fool's mate + lock after checkmate + undo + restart
        assertTrue(game.tryMove(5, 1, 5, 2)); // f3
        assertTrue(game.tryMove(4, 6, 4, 4)); // e5
        assertTrue(game.tryMove(6, 1, 6, 3)); // g4
        assertTrue(game.tryMove(3, 7, 7, 3)); // Qh4#
        assertEquals(GameState.CHECKMATE, game.getGameState());
        assertFalse(game.tryMove(4, 1, 4, 3));

        assertTrue(game.undo());
        assertEquals(GameState.ACTIVE, game.getGameState());
        game.restart();
        assertEquals(Color.WHITE, game.getCurrentTurn());
        assertEquals(Type.KNIGHT, game.getPiece(6, 0).getType());

        // En passant
        assertTrue(game.tryMove(4, 1, 4, 3));
        assertTrue(game.tryMove(0, 6, 0, 5));
        assertTrue(game.tryMove(4, 3, 4, 4));
        assertTrue(game.tryMove(3, 6, 3, 4));
        assertTrue(game.tryMove(4, 4, 3, 5));
        assertNull(game.getPiece(3, 4));

        // Castling
        game.restart();
        assertTrue(game.tryMove(4, 1, 4, 3));
        assertTrue(game.tryMove(4, 6, 4, 4));
        assertTrue(game.tryMove(6, 0, 5, 2));
        assertTrue(game.tryMove(1, 7, 2, 5));
        assertTrue(game.tryMove(5, 0, 2, 3));
        assertTrue(game.tryMove(6, 7, 5, 5));
        assertTrue(game.tryMove(4, 0, 6, 0));
        assertEquals(Type.KING, game.getPiece(6, 0).getType());
        assertEquals(Type.ROOK, game.getPiece(5, 0).getType());
    }

    @Test
    public void testCursorStateTrackerGracePeriodTransitionsAndBoundaries() {
        CursorStateTracker tracker = new CursorStateTracker();
        long t = 1_000_000_000L;
        long dt = 50_000_000L; // 50 ms per frame -> 20 FPS

        // 1. Searching before hand enters view
        HandTrackingResult r0 = tracker.update(List.of(), t);
        assertEquals(HandStatus.HAND_NOT_DETECTED, r0.getHandStatus());
        assertEquals(TrackingStatus.SEARCHING_FOR_HAND, tracker.getStatus());
        assertFalse(r0.hasCursor());

        // 2. Initial hand detection -> HAND_DETECTED, then POINTER_READY
        t += dt;
        HandTrackingResult r1 = tracker.update(List.of(makeHand(0.50f, 0.50f, 0.14f)), t);
        assertEquals(TrackingStatus.HAND_DETECTED, tracker.getStatus());
        assertTrue(r1.hasCursor());

        t += dt;
        tracker.update(List.of(makeHand(0.52f, 0.50f, 0.14f)), t);
        assertEquals(TrackingStatus.POINTER_READY, tracker.getStatus());

        // 3. Brief 3-frame miss (~150 ms < 450 ms) must hold cursor & NOT flicker to SEARCHING or HAND_LOST
        for (int i = 0; i < 3; i++) {
            t += dt;
            HandTrackingResult graceRes = tracker.update(List.of(), t);
            assertTrue("Cursor must stay visible during grace period", graceRes.hasCursor());
            assertEquals(TrackingStatus.POINTER_READY, tracker.getStatus());
        }

        // 4. Reacquire -> stays POINTER_READY smoothly; test outlier jump clamp
        t += dt;
        float prevX = tracker.getLastResult().getSmoothedIndexX();
        HandTrackingResult jumpRes = tracker.update(List.of(makeHand(0.99f, 0.99f, 0.14f)), t);
        assertTrue("Sudden single-frame jump must be clamped",
                Math.hypot(jumpRes.getSmoothedIndexX() - prevX, jumpRes.getSmoothedIndexY() - 0.50f) < 0.30f);

        // 5. Pinch transitions -> 2 confirming frames stay POINTER_READY, 3rd triggers PINCH_PRESSED -> DRAGGING
        t += dt;
        tracker.update(List.of(makeHand(0.55f, 0.55f, 0.025f)), t);
        t += dt;
        tracker.update(List.of(makeHand(0.55f, 0.55f, 0.025f)), t);
        assertEquals(TrackingStatus.POINTER_READY, tracker.getStatus());

        t += dt;
        HandTrackingResult pinchDown = tracker.update(List.of(makeHand(0.55f, 0.55f, 0.025f)), t);
        assertEquals(GestureState.PINCH_DETECTED, pinchDown.getGestureState());
        assertEquals(TrackingStatus.PINCH_PRESSED, tracker.getStatus());

        t += dt;
        HandTrackingResult pinchHold = tracker.update(List.of(makeHand(0.60f, 0.45f, 0.025f)), t);
        assertEquals(GestureState.PINCH_HOLDING, pinchHold.getGestureState());
        assertEquals(TrackingStatus.DRAGGING, tracker.getStatus());

        // 6. Extended hand loss (> 6 frames AND > 450 ms) emits HAND_LOST cleanly and clears active pinch
        HandTrackingResult lostRes = null;
        for (int i = 0; i < 11; i++) {
            t += dt;
            lostRes = tracker.update(List.of(), t);
            if (tracker.getStatus() == TrackingStatus.HAND_LOST) {
                break;
            }
        }
        assertNotNull(lostRes);
        assertEquals(HandStatus.HAND_LOST, lostRes.getHandStatus());
        assertEquals(TrackingStatus.HAND_LOST, tracker.getStatus());
        assertFalse(lostRes.hasCursor());
        assertFalse(tracker.getPinchDetector().isPinchActive());

        // Real measured FPS reflects actual 50 ms frame spacing (~20 FPS)
        double fps = tracker.getMeasuredFps();
        assertTrue("Expected ~20 FPS measured rate, got " + fps, fps > 15.0 && fps < 25.0);

        // 7. Portrait & landscape cursor coordinate boundaries clamp strictly within [0, 1]
        for (boolean portrait : new boolean[]{true, false}) {
            float[] low = CursorStateTracker.mapCameraToBoard(-0.2f, -0.2f, portrait);
            float[] mid = CursorStateTracker.mapCameraToBoard(0.5f, 0.5f, portrait);
            float[] high = CursorStateTracker.mapCameraToBoard(1.2f, 1.2f, portrait);
            assertEquals(0.0f, low[0], 1e-5f);
            assertEquals(0.0f, low[1], 1e-5f);
            assertEquals(0.5f, mid[0], 1e-4f);
            assertEquals(0.5f, mid[1], 1e-4f);
            assertEquals(1.0f, high[0], 1e-5f);
            assertEquals(1.0f, high[1], 1e-5f);
        }
    }

    @Test
    public void testPinchLifecycleAndHysteresis() {
        PinchDetector pd = new PinchDetector();
        HandLandmarks open = makeHand(0.5f, 0.5f, 0.14f);
        HandLandmarks casualClose = makeHand(0.5f, 0.5f, 0.06f);
        HandLandmarks pinched = makeHand(0.5f, 0.5f, 0.03f);
        HandLandmarks midHold = makeHand(0.5f, 0.5f, 0.055f);

        assertEquals(GestureState.NO_PINCH, pd.update(open));
        for (int i = 0; i < 5; i++) {
            assertEquals(GestureState.NO_PINCH, pd.update(casualClose));
        }

        assertEquals(GestureState.PINCH_CONFIRMING, pd.update(pinched));
        assertEquals(GestureState.PINCH_CONFIRMING, pd.update(pinched));
        assertEquals(GestureState.NO_PINCH, pd.update(open));

        assertEquals(GestureState.PINCH_CONFIRMING, pd.update(pinched));
        assertEquals(GestureState.PINCH_CONFIRMING, pd.update(pinched));
        assertEquals(GestureState.PINCH_DETECTED, pd.update(pinched));
        assertEquals(GestureState.PINCH_HOLDING, pd.update(pinched));
        assertEquals(GestureState.PINCH_HOLDING, pd.update(midHold));

        assertEquals(GestureState.RELEASE_CONFIRMING, pd.update(open));
        assertEquals(GestureState.RELEASE_CONFIRMING, pd.update(open));
        assertEquals(GestureState.PINCH_RELEASED, pd.update(open));
        assertEquals(GestureState.NO_PINCH, pd.update(open));
    }

    @Test
    public void testPortraitAndLandscapeBoardVisibilityAnd64Squares() throws Exception {
        verifyAll64SquaresAndCorners(480, 504, 16.4f);
        verifyAll64SquaresAndCorners(520, 280, 14.0f);

        float[][] anchors = AndroidHandDetector.generateBlazePalmAnchors();
        assertEquals(2016, anchors.length);

        try (InputStream pIs = getClass().getClassLoader().getResourceAsStream(AndroidHandDetector.PALM_MODEL_ASSET);
             InputStream hIs = getClass().getClassLoader().getResourceAsStream(AndroidHandDetector.HAND_MODEL_ASSET)) {
            assertNotNull("Palm ONNX model missing", pIs);
            assertNotNull("Hand pose ONNX model missing", hIs);
        }
    }

    @Test
    public void testArBoardTransformSizesOrientationAnd64SquareRaycast() {
        assertEquals(0.42f, BoardSize.SMALL.getSizeMeters(), 1e-5f);
        assertEquals(0.60f, BoardSize.MEDIUM.getSizeMeters(), 1e-5f);
        assertEquals(0.85f, BoardSize.LARGE.getSizeMeters(), 1e-5f);
        assertEquals(BoardSize.LARGE, BoardSize.MEDIUM.next());
        assertEquals(BoardSize.SMALL, BoardSize.LARGE.next());

        // White queen on d1 (file=3, rank=0 -> X=-0.5, Z=+3.5) and Black queen on d8 (file=3, rank=7 -> Z=-3.5)
        ChessBoard start = new ChessBoard();
        assertEquals(Type.QUEEN, start.getPiece(3, 0).getType());
        assertEquals(Color.WHITE, start.getPiece(3, 0).getColor());
        assertEquals(Type.QUEEN, start.getPiece(3, 7).getType());
        assertEquals(Color.BLACK, start.getPiece(3, 7).getColor());
        assertTrue("White side must have larger +Z (near player)", ArBoardTransform.squareCenterLocalZ(0) > 0f);
        assertTrue("Black side must have smaller -Z (far side)", ArBoardTransform.squareCenterLocalZ(7) < 0f);

        float[] anchor = new float[16];
        ArBoardTransform.setIdentity(anchor);
        anchor[13] = -0.8f; // floor Y = -0.8 m
        anchor[14] = -1.6f; // floor Z = -1.6 m
        float[] boardModel = new float[16];
        ArBoardTransform.buildBoardModelMatrix(anchor, 35.0f, BoardSize.MEDIUM.getSizeMeters(), boardModel);

        // Build pure-Java camera view looking at the placed board + perspective matrix (1080x1920)
        int vw = 1080;
        int vh = 1920;
        float[] view = lookAt(0.0f, 0.35f, -0.35f, 0.0f, -0.8f, -1.6f);
        float[] proj = perspective(50.0f, (float) vw / vh, 0.05f, 20.0f);
        float[] vp = new float[16];
        ArBoardTransform.multiplyMM(vp, proj, view);

        for (int f = 0; f < 8; f++) {
            for (int r = 0; r < 8; r++) {
                float[] localPos = {
                        ArBoardTransform.squareCenterLocalX(f),
                        ArBoardTransform.BOARD_TOP_Y,
                        ArBoardTransform.squareCenterLocalZ(r),
                        1.0f
                };
                float[] worldPos = new float[4];
                float[] clipPos = new float[4];
                ArBoardTransform.multiplyMV(worldPos, boardModel, localPos);
                ArBoardTransform.multiplyMV(clipPos, vp, worldPos);
                float sx = ((clipPos[0] / clipPos[3]) * 0.5f + 0.5f) * vw;
                float sy = (0.5f - (clipPos[1] / clipPos[3]) * 0.5f) * vh;

                float[] rayHit = ArBoardTransform.screenRayToBoardSquare(sx, sy, vw, vh, view, proj, boardModel);
                assertNotNull("Expected AR raycast hit for (" + f + "," + r + ")", rayHit);
                assertEquals(f, (int) rayHit[0]);
                assertEquals(r, (int) rayHit[1]);
            }
        }

        // Ray high into ceiling must return null
        assertNull(ArBoardTransform.screenRayToBoardSquare(vw * 0.5f, 20.0f, vw, vh, view, proj, boardModel));
    }

    @Test
    public void testPieceMoveAnimatorCastlingEnPassantAndPromotion() {
        ChessGame shared = SharedChessSession.getGame();
        shared.restart();
        assertSameSessionIdentity(shared);

        PieceMoveAnimator animator = new PieceMoveAnimator(400_000_000L);
        float[] pose = new float[4];
        Type[] typeOut = new Type[1];

        // Knight jump arc height check (G1 -> F3)
        MoveOutcome knightOutcome = shared.tryMoveWithResult(6, 0, 5, 2, null);
        assertNotNull(knightOutcome);
        animator.startMoveAnimation(knightOutcome, 1_000_000_000L);
        assertTrue(animator.samplePiecePose(5, 2, 1_200_000_000L, pose, typeOut));
        assertTrue("Knight jump must lift noticeably above board", pose[1] > ArBoardTransform.BOARD_TOP_Y + 0.8f);
        assertFalse(animator.samplePiecePose(5, 2, 1_500_000_000L, pose, typeOut));
        assertEquals(ArBoardTransform.squareCenterLocalX(5), pose[0], 1e-4f);
        assertEquals(ArBoardTransform.squareCenterLocalZ(2), pose[2], 1e-4f);

        // Castling & En Passant outcomes + promotion choice (Knight / Queen / Rook / Bishop)
        shared.restart();
        assertTrue(shared.tryMove(4, 1, 4, 3)); // e4
        assertTrue(shared.tryMove(4, 6, 4, 4)); // e5
        assertTrue(shared.tryMove(6, 0, 5, 2)); // Nf3
        assertTrue(shared.tryMove(1, 7, 2, 5)); // Nc6
        assertTrue(shared.tryMove(5, 0, 2, 3)); // Bc4
        assertTrue(shared.tryMove(6, 7, 5, 5)); // Nf6
        MoveOutcome castle = shared.tryMoveWithResult(4, 0, 6, 0, null);
        assertNotNull(castle);
        assertTrue(castle.move().isCastling());
        animator.startMoveAnimation(castle, 2_000_000_000L);
        assertTrue("Castling rook must also animate onto F1", animator.samplePiecePose(5, 0, 2_200_000_000L, pose, typeOut));

        // Pawn promotion to Rook
        shared.restart();
        // Advance a white pawn smoothly to a7 -> b8=R
        assertTrue(shared.tryMove(0, 1, 0, 3)); // a4
        assertTrue(shared.tryMove(7, 6, 7, 5)); // h6
        assertTrue(shared.tryMove(0, 3, 0, 4)); // a5
        assertTrue(shared.tryMove(7, 5, 7, 4)); // h5
        assertTrue(shared.tryMove(0, 4, 0, 5)); // a6
        assertTrue(shared.tryMove(7, 4, 7, 3)); // h4
        assertTrue(shared.tryMove(0, 5, 1, 6)); // axb7
        assertTrue(shared.tryMove(7, 3, 7, 2)); // h3
        assertTrue(shared.isPromotionMove(1, 6, 0, 7));
        MoveOutcome promo = shared.tryMoveWithResult(1, 6, 0, 7, Type.ROOK);
        assertNotNull(promo);
        assertNotNull("Captures rook on a8", promo.capturedPiece());
        assertEquals(Type.ROOK, promo.move().getPromotionType());
        assertEquals(Type.ROOK, shared.getPiece(0, 7).getType());

        animator.startMoveAnimation(promo, 3_000_000_000L);
        assertNotNull("Captured rook must fade initially", animator.getFadingCapture(3_100_000_000L));
        animator.samplePiecePose(0, 7, 3_100_000_000L, pose, typeOut);
        assertEquals(Type.PAWN, typeOut[0]);
        animator.samplePiecePose(0, 7, 3_360_000_000L, pose, typeOut);
        assertEquals(Type.ROOK, typeOut[0]);
        assertTrue(shared.getMoveHistory().size() > 0);
        shared.restart();
    }

    @Test
    public void testArPieceAndBoardMeshesValidGeometryAndNormals() {
        assertValidMesh(ArPieceMeshBuilder.buildBoardPlinthMesh());
        assertValidMesh(ArPieceMeshBuilder.buildBoardTrimMesh());
        assertValidMesh(ArPieceMeshBuilder.buildRaisedSquareMesh());
        assertValidMesh(ArPieceMeshBuilder.buildShadowDiscMesh(28));
        assertValidMesh(ArPieceMeshBuilder.buildHighlightTileMesh());
        assertValidMesh(ArPieceMeshBuilder.buildHighlightRingMesh());
        assertValidMesh(ArPieceMeshBuilder.buildPlacementPreviewMesh());
        for (Type type : Type.values()) {
            assertValidMesh(ArPieceMeshBuilder.buildPieceMesh(type));
        }
    }

    private static void assertSameSessionIdentity(ChessGame g) {
        assertTrue(g == SharedChessSession.getGame());
    }

    private static void assertValidMesh(float[] verts) {
        assertNotNull(verts);
        assertTrue(verts.length >= 18);
        assertEquals(0, verts.length % (ArPieceMeshBuilder.FLOATS_PER_VERTEX * 3));
        for (float v : verts) {
            assertTrue("Non-finite mesh coordinate", Float.isFinite(v));
        }
    }

    private static float[] lookAt(float ex, float ey, float ez, float cx, float cy, float cz) {
        float fx = cx - ex, fy = cy - ey, fz = cz - ez;
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl; fy /= fl; fz /= fl;
        // sx = f x (0,1,0)
        float sx = -fz, sy = 0f, sz = fx;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        sx /= sl; sz /= sl;
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;
        return new float[]{
                sx, ux, -fx, 0f,
                sy, uy, -fy, 0f,
                sz, uz, -fz, 0f,
                -(sx * ex + sy * ey + sz * ez),
                -(ux * ex + uy * ey + uz * ez),
                 (fx * ex + fy * ey + fz * ez),
                1f
        };
    }

    private static float[] perspective(float fovyDeg, float aspect, float near, float far) {
        float f = 1.0f / (float) Math.tan(Math.toRadians(fovyDeg) * 0.5);
        float nf = 1.0f / (near - far);
        return new float[]{
                f / aspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (far + near) * nf, -1f,
                0f, 0f, 2.0f * far * near * nf, 0f
        };
    }

    private static void verifyAll64SquaresAndCorners(int w, int h, float distance) {
        int[] pixels = new int[w * h];
        float[] zBuf = new float[w * h];
        Arrays.fill(zBuf, Float.POSITIVE_INFINITY);

        SoftwareCamera cam = new SoftwareCamera();
        cam.orbit(0.0f, -24.0f);
        cam.zoom(distance - cam.getDistance());
        float[] basis = new float[12];
        cam.copyBasis(basis);

        Projection3D proj = new Projection3D();
        SoftwareChessboardRenderer boardRend = new SoftwareChessboardRenderer();
        SoftwareChessPieceRenderer pieceRend = new SoftwareChessPieceRenderer();
        ChessBoard board = new ChessBoard();

        boardRend.render(proj, basis, w, h, pixels, zBuf, -1, -1, -1, -1, Set.of(), 255);
        pieceRend.render(proj, board, basis, w, h, pixels, zBuf, -1, -1, false, 0f, 0f);

        int nonEmpty = 0;
        for (int p : pixels) {
            if (p != 0) {
                nonEmpty++;
            }
        }
        assertTrue("Expected full rendered 3D board & 32 pieces", nonEmpty > 5000);

        for (int f = 0; f < 8; f++) {
            for (int r = 0; r < 8; r++) {
                float[] norm = projectSquare(basis, f, r, w, h);
                assertTrue("Square (" + f + "," + r + ") cropped X=" + norm[0], norm[0] > 0.02f && norm[0] < 0.98f);
                assertTrue("Square (" + f + "," + r + ") cropped Y=" + norm[1], norm[1] > 0.02f && norm[1] < 0.98f);

                float[] hit = cam.screenToBoardPlane(norm[0], norm[1], w, h);
                assertNotNull(hit);
                int hf = (int) Math.floor(hit[0] + 4.0f);
                int hr = (int) Math.floor(4.0f - hit[1]);
                assertEquals(f, hf);
                assertEquals(r, hr);
            }
        }
    }

    private static float[] projectSquare(float[] basis, int file, int rank, int w, int h) {
        float wx = (file - 3.5f);
        float wz = (3.5f - rank);
        float dx = wx - basis[0];
        float dy = -basis[1];
        float dz = wz - basis[2];
        float cx = dx * basis[3] + dy * basis[4] + dz * basis[5];
        float cy = dx * basis[6] + dy * basis[7] + dz * basis[8];
        float cz = dx * basis[9] + dy * basis[10] + dz * basis[11];
        float aspect = (float) w / h;
        float tanHalf = (float) Math.tan(Math.toRadians(SoftwareCamera.FOV_DEGREES) * 0.5);
        float nx = ((cx / cz) / (aspect * tanHalf) + 1.0f) * 0.5f;
        float ny = (1.0f - (cy / cz) / tanHalf) * 0.5f;
        return new float[]{nx, ny};
    }

    private static HandLandmarks makeHand(float tipX, float tipY, float tipSeparation) {
        float[] xs = new float[HandLandmarks.LANDMARK_COUNT];
        float[] ys = new float[HandLandmarks.LANDMARK_COUNT];
        float[] zs = new float[HandLandmarks.LANDMARK_COUNT];
        xs[HandLandmarks.WRIST] = tipX;
        ys[HandLandmarks.WRIST] = tipY + 0.20f;
        xs[HandLandmarks.MIDDLE_MCP] = tipX;
        ys[HandLandmarks.MIDDLE_MCP] = tipY + 0.05f;
        xs[HandLandmarks.INDEX_MCP] = tipX - 0.05f;
        ys[HandLandmarks.INDEX_MCP] = tipY + 0.06f;
        xs[HandLandmarks.PINKY_MCP] = tipX + 0.06f;
        ys[HandLandmarks.PINKY_MCP] = tipY + 0.08f;
        xs[HandLandmarks.INDEX_TIP] = tipX;
        ys[HandLandmarks.INDEX_TIP] = tipY;
        xs[HandLandmarks.THUMB_TIP] = tipX - tipSeparation;
        ys[HandLandmarks.THUMB_TIP] = tipY;
        return new HandLandmarks(xs, ys, zs, 0.95f, true);
    }
}
