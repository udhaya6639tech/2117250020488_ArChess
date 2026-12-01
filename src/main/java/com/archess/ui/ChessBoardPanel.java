package com.archess.ui;

import com.archess.engine.ChessBoard;
import com.archess.engine.ChessMove;
import com.archess.engine.ChessPiece;
import com.archess.handtracking.HandLandmarks;
import com.archess.handtracking.HandTrackingResult;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Pure Java Swing / Java2D 8x8 AR chessboard fallback panel rendered when
 * LWJGL/OpenGL hardware rendering is unavailable. Supports live webcam background,
 * 21-landmark hand skeleton overlay, square highlights, and piece dragging.
 */
public class ChessBoardPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    public static final int BOARD_SIZE = 8;
    public static final String MODE_STATUS_TEXT = "2D Chess Mode – OpenGL unavailable";

    private static final Color PANEL_BG = new Color(9, 13, 24);
    private static final Color BOARD_FRAME_BG = new Color(19, 28, 49);
    private static final Color BOARD_FRAME_BORDER = new Color(46, 66, 102);
    private static final Color LIGHT_SQUARE = new Color(214, 196, 166);
    private static final Color DARK_SQUARE = new Color(63, 77, 102);
    private static final Color SELECTED_HIGHLIGHT = new Color(56, 189, 248, 175);
    private static final Color LEGAL_DOT_COLOR = new Color(52, 211, 153, 220);
    private static final Color COORD_TEXT = new Color(148, 163, 184);
    private static final Color STATUS_AMBER = new Color(251, 191, 36);

    private static final Color WHITE_FILL = new Color(245, 239, 226);
    private static final Color WHITE_OUTLINE = new Color(30, 41, 59);
    private static final Color BLACK_FILL = new Color(23, 27, 36);
    private static final Color BLACK_OUTLINE = new Color(148, 163, 184);

    private final JLabel modeStatusLabel;

    private ChessBoard boardSnapshot = new ChessBoard();
    private BufferedImage cameraFrame;
    private HandTrackingResult trackingResult = HandTrackingResult.notDetected();

    private int selectedFile = -1;
    private int selectedRank = -1;
    private Set<String> legalCoordinates = Set.of();
    private boolean draggingPiece = false;
    private float cursorNormX = 0.5f;
    private float cursorNormY = 0.5f;

    public ChessBoardPanel() {
        setLayout(new BorderLayout());
        setBackground(PANEL_BG);
        setOpaque(true);
        setPreferredSize(new Dimension(760, 480));
        setMinimumSize(new Dimension(360, 280));

        this.modeStatusLabel = new JLabel(MODE_STATUS_TEXT, SwingConstants.CENTER);
        this.modeStatusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        this.modeStatusLabel.setForeground(STATUS_AMBER);
        this.modeStatusLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));

        BoardCanvas canvas = new BoardCanvas();
        add(canvas, BorderLayout.CENTER);
        add(modeStatusLabel, BorderLayout.SOUTH);
    }

    public void updateBoardSnapshot(ChessBoard snapshot) {
        if (snapshot != null) {
            this.boardSnapshot = snapshot;
            repaint();
        }
    }

    public void updateCameraFrame(BufferedImage frame) {
        this.cameraFrame = frame;
        repaint();
    }

    public void clearCameraOverlay() {
        this.cameraFrame = null;
        this.trackingResult = HandTrackingResult.notDetected();
        this.draggingPiece = false;
        repaint();
    }

    public void updateTracking(HandTrackingResult result) {
        if (result != null) {
            this.trackingResult = result;
            if (result.hasCursor()) {
                this.cursorNormX = result.getSmoothedIndexX();
                this.cursorNormY = result.getSmoothedIndexY();
            }
            repaint();
        }
    }

    public void setInteractionState(
            int selectedFile,
            int selectedRank,
            List<ChessMove> legalMoves,
            boolean dragging
    ) {
        this.selectedFile = selectedFile;
        this.selectedRank = selectedRank;
        this.draggingPiece = dragging;
        if (legalMoves == null || legalMoves.isEmpty()) {
            this.legalCoordinates = Set.of();
        } else {
            Set<String> coords = new HashSet<>(legalMoves.size());
            for (ChessMove m : legalMoves) {
                coords.add(m.getToCoordinate());
            }
            this.legalCoordinates = coords;
        }
        repaint();
    }

    public int getSquareCount() {
        return BOARD_SIZE * BOARD_SIZE;
    }

    public int getPieceCount() {
        int count = 0;
        for (int f = 0; f < BOARD_SIZE; f++) {
            for (int r = 0; r < BOARD_SIZE; r++) {
                if (boardSnapshot.getPiece(f, r) != null) {
                    count++;
                }
            }
        }
        return count;
    }

    public ChessPiece getPieceAt(char file, int rank) {
        int fileIdx = Character.toLowerCase(file) - 'a';
        int rankIdx = rank - 1;
        return boardSnapshot.getPiece(fileIdx, rankIdx);
    }

    public boolean isLightSquare(char file, int rank) {
        int fileIdx = Character.toLowerCase(file) - 'a';
        int rankIdx = rank - 1;
        return ((fileIdx + rankIdx) % 2) != 0;
    }

    public JLabel getModeStatusLabel() {
        return modeStatusLabel;
    }

    private final class BoardCanvas extends JPanel {

        private static final long serialVersionUID = 1L;

        private BoardCanvas() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                int w = getWidth();
                int h = getHeight();

                // 1. Live webcam AR background when camera is active
                if (cameraFrame != null) {
                    drawCameraBackground(g2, w, h, cameraFrame);
                }

                // 2. Centered 8x8 chessboard over camera background
                int coordMargin = 22;
                int outerPad = 14;
                int avail = Math.min(w, h) - (outerPad * 2) - coordMargin;
                if (avail < 80) {
                    return;
                }

                int cell = avail / BOARD_SIZE;
                int boardPx = cell * BOARD_SIZE;
                int boardX = (w - boardPx + coordMargin) / 2;
                int boardY = (h - boardPx - coordMargin) / 2;

                Composite origComp = g2.getComposite();
                if (cameraFrame != null) {
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.80f));
                }

                int framePad = 6;
                g2.setColor(BOARD_FRAME_BG);
                g2.fillRoundRect(boardX - coordMargin - framePad, boardY - framePad,
                        boardPx + coordMargin + framePad * 2, boardPx + coordMargin + framePad * 2, 10, 10);
                g2.setColor(BOARD_FRAME_BORDER);
                g2.setStroke(new BasicStroke(1.5f));
                g2.drawRoundRect(boardX - coordMargin - framePad, boardY - framePad,
                        boardPx + coordMargin + framePad * 2, boardPx + coordMargin + framePad * 2, 10, 10);

                ChessPiece draggedPieceObj = null;

                for (int row = 0; row < BOARD_SIZE; row++) {
                    int rankIdx = 7 - row;
                    for (int col = 0; col < BOARD_SIZE; col++) {
                        int sx = boardX + col * cell;
                        int sy = boardY + row * cell;
                        boolean light = ((col + rankIdx) % 2) != 0;

                        g2.setColor(light ? LIGHT_SQUARE : DARK_SQUARE);
                        g2.fillRect(sx, sy, cell, cell);

                        if (col == selectedFile && rankIdx == selectedRank) {
                            g2.setColor(SELECTED_HIGHLIGHT);
                            g2.fillRect(sx, sy, cell, cell);
                        }

                        String coord = "" + (char) ('A' + col) + (rankIdx + 1);
                        if (legalCoordinates.contains(coord)) {
                            g2.setColor(LEGAL_DOT_COLOR);
                            int rDot = Math.max(8, cell / 4);
                            g2.fillOval(sx + (cell - rDot) / 2, sy + (cell - rDot) / 2, rDot, rDot);
                        }

                        ChessPiece piece = boardSnapshot.getPiece(col, rankIdx);
                        if (piece != null) {
                            if (draggingPiece && col == selectedFile && rankIdx == selectedRank) {
                                draggedPieceObj = piece;
                            } else {
                                drawPiece(g2, piece, sx, sy, cell);
                            }
                        }
                    }
                }

                g2.setComposite(origComp);

                g2.setColor(BOARD_FRAME_BORDER);
                g2.drawRect(boardX, boardY, boardPx, boardPx);

                // Coordinate labels
                g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(10, Math.min(13, cell / 4))));
                g2.setColor(COORD_TEXT);
                FontMetrics fm = g2.getFontMetrics();
                for (int row = 0; row < BOARD_SIZE; row++) {
                    String rankLabel = String.valueOf(8 - row);
                    int tx = boardX - coordMargin + (coordMargin - fm.stringWidth(rankLabel)) / 2;
                    int ty = boardY + row * cell + (cell + fm.getAscent() - fm.getDescent()) / 2;
                    g2.drawString(rankLabel, tx, ty);
                }
                for (int col = 0; col < BOARD_SIZE; col++) {
                    String fileLabel = String.valueOf((char) ('a' + col));
                    int tx = boardX + col * cell + (cell - fm.stringWidth(fileLabel)) / 2;
                    int ty = boardY + boardPx + coordMargin - 4;
                    g2.drawString(fileLabel, tx, ty);
                }

                // 3. Hand landmarks & skeleton overlay
                if (cameraFrame != null && trackingResult.getHandCount() > 0) {
                    drawHandLandmarks(g2, w, h, trackingResult.getHands());
                }

                // 4. Dragged piece following smoothed fingertip
                if (draggedPieceObj != null && trackingResult.hasCursor()) {
                    int px = Math.round(cursorNormX * w) - cell / 2;
                    int py = Math.round(cursorNormY * h) - cell / 2;
                    drawPiece(g2, draggedPieceObj, px, py, cell);
                }
            } finally {
                g2.dispose();
            }
        }

        private void drawCameraBackground(Graphics2D g2, int panelW, int panelH, BufferedImage cam) {
            double scale = Math.max((double) panelW / cam.getWidth(), (double) panelH / cam.getHeight());
            int drawW = (int) Math.round(cam.getWidth() * scale);
            int drawH = (int) Math.round(cam.getHeight() * scale);
            int drawX = (panelW - drawW) / 2;
            int drawY = (panelH - drawH) / 2;
            g2.drawImage(cam, drawX, drawY, drawW, drawH, null);
        }

        private void drawHandLandmarks(Graphics2D g2, int w, int h, List<HandLandmarks> hands) {
            for (HandLandmarks hand : hands) {
                g2.setColor(new Color(56, 189, 248, 210));
                g2.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int[] conn : HandLandmarks.CONNECTIONS) {
                    int x1 = Math.round(hand.getX(conn[0]) * w);
                    int y1 = Math.round(hand.getY(conn[0]) * h);
                    int x2 = Math.round(hand.getX(conn[1]) * w);
                    int y2 = Math.round(hand.getY(conn[1]) * h);
                    g2.drawLine(x1, y1, x2, y2);
                }

                for (int i = 0; i < HandLandmarks.LANDMARK_COUNT; i++) {
                    int px = Math.round(hand.getX(i) * w);
                    int py = Math.round(hand.getY(i) * h);
                    boolean isTip = (i == HandLandmarks.THUMB_TIP || i == HandLandmarks.INDEX_TIP);
                    int r = isTip ? 6 : 4;
                    g2.setColor(isTip ? new Color(251, 191, 36) : new Color(52, 211, 153));
                    g2.fillOval(px - r, py - r, r * 2, r * 2);
                }
            }
        }

        private void drawPiece(Graphics2D g2, ChessPiece piece, int sx, int sy, int cell) {
            Color fill = (piece.getColor() == ChessPiece.Color.WHITE) ? WHITE_FILL : BLACK_FILL;
            Color outline = (piece.getColor() == ChessPiece.Color.WHITE) ? WHITE_OUTLINE : BLACK_OUTLINE;

            double cx = sx + cell * 0.5;
            double cy = sy + cell * 0.5;
            double s = cell * 0.36;

            g2.setStroke(new BasicStroke(Math.max(1.4f, cell * 0.038f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (piece.getType()) {
                case PAWN -> drawPawn(g2, cx, cy, s, fill, outline);
                case ROOK -> drawRook(g2, cx, cy, s, fill, outline);
                case KNIGHT -> drawKnight(g2, cx, cy, s, fill, outline);
                case BISHOP -> drawBishop(g2, cx, cy, s, fill, outline);
                case QUEEN -> drawQueen(g2, cx, cy, s, fill, outline);
                case KING -> drawKing(g2, cx, cy, s, fill, outline);
            }
        }

        private void fillAndStroke(Graphics2D g2, java.awt.Shape shape, Color fill, Color outline) {
            g2.setColor(fill);
            g2.fill(shape);
            g2.setColor(outline);
            g2.draw(shape);
        }

        private void drawPawn(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double body = new Path2D.Double();
            body.moveTo(cx - s * 0.62, cy + s * 0.92);
            body.lineTo(cx + s * 0.62, cy + s * 0.92);
            body.lineTo(cx + s * 0.44, cy + s * 0.55);
            body.lineTo(cx + s * 0.24, cy - s * 0.05);
            body.lineTo(cx - s * 0.24, cy - s * 0.05);
            body.lineTo(cx - s * 0.44, cy + s * 0.55);
            body.closePath();
            fillAndStroke(g2, body, fill, outline);

            double headR = s * 0.36;
            fillAndStroke(g2, new Ellipse2D.Double(cx - headR, cy - s * 0.72, headR * 2, headR * 2), fill, outline);
        }

        private void drawRook(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(cx - s * 0.68, cy + s * 0.92);
            p.lineTo(cx + s * 0.68, cy + s * 0.92);
            p.lineTo(cx + s * 0.52, cy + s * 0.58);
            p.lineTo(cx + s * 0.48, cy - s * 0.38);
            p.lineTo(cx + s * 0.64, cy - s * 0.52);
            p.lineTo(cx + s * 0.64, cy - s * 0.90);
            p.lineTo(cx + s * 0.34, cy - s * 0.90);
            p.lineTo(cx + s * 0.34, cy - s * 0.68);
            p.lineTo(cx + s * 0.14, cy - s * 0.68);
            p.lineTo(cx + s * 0.14, cy - s * 0.90);
            p.lineTo(cx - s * 0.14, cy - s * 0.90);
            p.lineTo(cx - s * 0.14, cy - s * 0.68);
            p.lineTo(cx - s * 0.34, cy - s * 0.68);
            p.lineTo(cx - s * 0.34, cy - s * 0.90);
            p.lineTo(cx - s * 0.64, cy - s * 0.90);
            p.lineTo(cx - s * 0.64, cy - s * 0.52);
            p.lineTo(cx - s * 0.48, cy - s * 0.38);
            p.lineTo(cx - s * 0.52, cy + s * 0.58);
            p.closePath();
            fillAndStroke(g2, p, fill, outline);
        }

        private void drawKnight(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(cx - s * 0.66, cy + s * 0.92);
            p.lineTo(cx + s * 0.68, cy + s * 0.92);
            p.lineTo(cx + s * 0.54, cy + s * 0.25);
            p.lineTo(cx + s * 0.48, cy - s * 0.48);
            p.lineTo(cx + s * 0.14, cy - s * 0.94);
            p.lineTo(cx - s * 0.04, cy - s * 0.68);
            p.lineTo(cx - s * 0.74, cy - s * 0.20);
            p.lineTo(cx - s * 0.46, cy + s * 0.06);
            p.lineTo(cx - s * 0.10, cy - s * 0.12);
            p.lineTo(cx - s * 0.44, cy + s * 0.56);
            p.closePath();
            fillAndStroke(g2, p, fill, outline);
        }

        private void drawBishop(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(cx - s * 0.66, cy + s * 0.92);
            p.lineTo(cx + s * 0.66, cy + s * 0.92);
            p.lineTo(cx + s * 0.46, cy + s * 0.55);
            p.lineTo(cx + s * 0.36, cy - s * 0.18);
            p.lineTo(cx + s * 0.22, cy - s * 0.64);
            p.lineTo(cx, cy - s * 0.88);
            p.lineTo(cx - s * 0.22, cy - s * 0.64);
            p.lineTo(cx - s * 0.36, cy - s * 0.18);
            p.lineTo(cx - s * 0.46, cy + s * 0.55);
            p.closePath();
            fillAndStroke(g2, p, fill, outline);

            double finR = s * 0.12;
            fillAndStroke(g2, new Ellipse2D.Double(cx - finR, cy - s * 1.04, finR * 2, finR * 2), fill, outline);
            g2.setColor(outline);
            g2.drawLine((int) (cx - s * 0.16), (int) (cy - s * 0.48), (int) (cx + s * 0.16), (int) (cy - s * 0.22));
        }

        private void drawQueen(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(cx - s * 0.72, cy + s * 0.92);
            p.lineTo(cx + s * 0.72, cy + s * 0.92);
            p.lineTo(cx + s * 0.54, cy + s * 0.48);
            p.lineTo(cx + s * 0.78, cy - s * 0.48);
            p.lineTo(cx + s * 0.40, cy - s * 0.14);
            p.lineTo(cx + s * 0.32, cy - s * 0.76);
            p.lineTo(cx + s * 0.12, cy - s * 0.22);
            p.lineTo(cx, cy - s * 0.86);
            p.lineTo(cx - s * 0.12, cy - s * 0.22);
            p.lineTo(cx - s * 0.32, cy - s * 0.76);
            p.lineTo(cx - s * 0.40, cy - s * 0.14);
            p.lineTo(cx - s * 0.78, cy - s * 0.48);
            p.lineTo(cx - s * 0.54, cy + s * 0.48);
            p.closePath();
            fillAndStroke(g2, p, fill, outline);

            double orbR = s * 0.10;
            fillAndStroke(g2, new Ellipse2D.Double(cx - orbR, cy - s * 1.00, orbR * 2, orbR * 2), fill, outline);
        }

        private void drawKing(Graphics2D g2, double cx, double cy, double s, Color fill, Color outline) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(cx - s * 0.72, cy + s * 0.92);
            p.lineTo(cx + s * 0.72, cy + s * 0.92);
            p.lineTo(cx + s * 0.54, cy + s * 0.44);
            p.lineTo(cx + s * 0.70, cy - s * 0.28);
            p.lineTo(cx + s * 0.28, cy - s * 0.46);
            p.lineTo(cx - s * 0.28, cy - s * 0.46);
            p.lineTo(cx - s * 0.70, cy - s * 0.28);
            p.lineTo(cx - s * 0.54, cy + s * 0.44);
            p.closePath();
            fillAndStroke(g2, p, fill, outline);

            g2.setColor(outline);
            g2.drawLine((int) cx, (int) (cy - s * 1.02), (int) cx, (int) (cy - s * 0.48));
            g2.drawLine((int) (cx - s * 0.24), (int) (cy - s * 0.80), (int) (cx + s * 0.24), (int) (cy - s * 0.80));
        }
    }
}
