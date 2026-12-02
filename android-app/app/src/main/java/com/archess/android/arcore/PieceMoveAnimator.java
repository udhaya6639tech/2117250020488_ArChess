package com.archess.android.arcore;

import com.archess.engine.ChessGame.MoveOutcome;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Type;

/**
 * Pure-Java move animator for 3D AR pieces driven by {@link MoveOutcome}:
 * handles smooth piece flight with Knight hop arc, dual-piece castling rook animation,
 * captured-piece fade/shrink (including en passant), and promotion model transitions.
 */
public final class PieceMoveAnimator {

    public static final long DEFAULT_DURATION_NS = 380_000_000L;

    public static final class FadingCapture {
        public final ChessPiece piece;
        public final float localX;
        public final float localY;
        public final float localZ;
        public final float scale;
        public final float alpha;

        FadingCapture(ChessPiece piece, float localX, float localY, float localZ, float scale, float alpha) {
            this.piece = piece;
            this.localX = localX;
            this.localY = localY;
            this.localZ = localZ;
            this.scale = scale;
            this.alpha = alpha;
        }
    }

    private final long durationNs;
    private MoveOutcome activeOutcome;
    private long startTimeNs = 0L;
    private boolean active = false;

    public PieceMoveAnimator() {
        this(DEFAULT_DURATION_NS);
    }

    public PieceMoveAnimator(long durationNs) {
        this.durationNs = Math.max(50_000_000L, durationNs);
    }

    public synchronized void startMoveAnimation(MoveOutcome outcome, long nowNs) {
        if (outcome == null) {
            clear();
            return;
        }
        this.activeOutcome = outcome;
        this.startTimeNs = nowNs;
        this.active = true;
    }

    public synchronized void clear() {
        this.activeOutcome = null;
        this.startTimeNs = 0L;
        this.active = false;
    }

    public synchronized boolean isAnimating(long nowNs) {
        if (!active || activeOutcome == null) {
            return false;
        }
        if (nowNs - startTimeNs >= durationNs) {
            active = false;
            return false;
        }
        return true;
    }

    public synchronized long getAnimatedStateVersion() {
        return (activeOutcome != null) ? activeOutcome.stateVersion() : -1L;
    }

    /**
     * Samples the board-local pose {@code {localX, localY, localZ, scale}} for the piece
     * currently resting at {@code (file, rank)} on the board, returning {@code true} if it is
     * actively animating and {@code overrideRenderType[0]} with its visual {@link Type}.
     */
    public synchronized boolean samplePiecePose(
            int file,
            int rank,
            long nowNs,
            float[] outXyzScale,
            Type[] overrideRenderType
    ) {
        float destX = ArBoardTransform.squareCenterLocalX(file);
        float destZ = ArBoardTransform.squareCenterLocalZ(rank);
        outXyzScale[0] = destX;
        outXyzScale[1] = ArBoardTransform.BOARD_TOP_Y;
        outXyzScale[2] = destZ;
        outXyzScale[3] = 1.0f;
        if (overrideRenderType != null && overrideRenderType.length > 0) {
            overrideRenderType[0] = null;
        }

        if (!isAnimating(nowNs)) {
            return false;
        }

        ChessMove move = activeOutcome.move();
        float t = Math.max(0.0f, Math.min(1.0f, (float) (nowNs - startTimeNs) / durationNs));
        float eased = easeInOutCubic(t);

        if (file == move.getToFile() && rank == move.getToRank()) {
            float fromX = ArBoardTransform.squareCenterLocalX(move.getFromFile());
            float fromZ = ArBoardTransform.squareCenterLocalZ(move.getFromRank());
            boolean isKnight = activeOutcome.movedPiece() != null
                    && activeOutcome.movedPiece().getType() == Type.KNIGHT;
            float arcHeight = isKnight ? 1.20f : 0.46f;
            float lift = (float) Math.sin(Math.PI * t) * arcHeight;

            outXyzScale[0] = fromX + (destX - fromX) * eased;
            outXyzScale[1] = ArBoardTransform.BOARD_TOP_Y + lift;
            outXyzScale[2] = fromZ + (destZ - fromZ) * eased;

            if (move.getPromotionType() != null && overrideRenderType != null && overrideRenderType.length > 0) {
                overrideRenderType[0] = (t < 0.85f) ? Type.PAWN : move.getPromotionType();
            }
            return true;
        }

        if (move.isCastling() && rank == move.getFromRank()) {
            int rookToFile = (move.getToFile() == 6) ? 5 : 3;
            int rookFromFile = (move.getToFile() == 6) ? 7 : 0;
            if (file == rookToFile) {
                float fromX = ArBoardTransform.squareCenterLocalX(rookFromFile);
                float lift = (float) Math.sin(Math.PI * t) * 0.25f;
                outXyzScale[0] = fromX + (destX - fromX) * eased;
                outXyzScale[1] = ArBoardTransform.BOARD_TOP_Y + lift;
                outXyzScale[2] = destZ;
                return true;
            }
        }

        return false;
    }

    /**
     * Returns an animating captured piece (normal capture or en passant) while it fades away,
     * or {@code null} when no capture animation is active.
     */
    public synchronized FadingCapture getFadingCapture(long nowNs) {
        if (!isAnimating(nowNs) || activeOutcome.capturedPiece() == null) {
            return null;
        }
        float t = Math.max(0.0f, Math.min(1.0f, (float) (nowNs - startTimeNs) / durationNs));
        if (t >= 0.72f) {
            return null;
        }
        float fadeT = t / 0.72f;
        float scale = 1.0f - 0.85f * fadeT;
        float alpha = 1.0f - fadeT;
        float x = ArBoardTransform.squareCenterLocalX(activeOutcome.capturedFile());
        float z = ArBoardTransform.squareCenterLocalZ(activeOutcome.capturedRank());
        float y = ArBoardTransform.BOARD_TOP_Y - 0.12f * fadeT;
        return new FadingCapture(activeOutcome.capturedPiece(), x, y, z, scale, alpha);
    }

    private static float easeInOutCubic(float t) {
        return (t < 0.5f)
                ? 4.0f * t * t * t
                : 1.0f - (float) Math.pow(-2.0 * t + 2.0, 3) * 0.5f;
    }
}
