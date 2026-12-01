package com.archess.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Live diagnostic and pinch-calibration panel displaying real-time metrics from
 * the webcam, 21-landmark hand tracking, multi-frame pinch/release confirmation,
 * 3D board square mapping, and chess move validation pipeline.
 */
public class DiagnosticPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final Color PANEL_BG = new Color(15, 23, 42);
    private static final Color ROW_BG = new Color(22, 33, 56);
    private static final Color BORDER_COLOR = new Color(36, 52, 82);
    private static final Color ACCENT_CYAN = new Color(56, 189, 248);
    private static final Color ACCENT_EMERALD = new Color(52, 211, 153);
    private static final Color ACCENT_AMBER = new Color(251, 191, 36);
    private static final Color ACCENT_RED = new Color(248, 113, 113);
    private static final Color TEXT_MUTED = new Color(148, 163, 184);
    private static final Color TEXT_PRIMARY = new Color(241, 245, 249);

    private final JLabel cameraVal;
    private final JLabel cameraFpsVal;
    private final JLabel handVal;
    private final JLabel handCountVal;
    private final JLabel confidenceVal;
    private final JLabel landmarksVal;
    private final JLabel thumbVal;
    private final JLabel indexVal;
    private final JLabel trackingFpsVal;
    private final JLabel pinchDistVal;
    private final JLabel pinchThreshVal;
    private final JLabel pinchStateVal;
    private final JLabel pinchConfirmVal;
    private final JLabel releaseConfirmVal;
    private final JLabel boardSquareVal;
    private final JLabel selectedPieceVal;
    private final JLabel draggingVal;
    private final JLabel releaseVal;
    private final JLabel renderFpsVal;

    private final JButton tighterPinchBtn;
    private final JButton looserPinchBtn;
    private final JButton calibratePinchBtn;

    public DiagnosticPanel() {
        this(null, null, null);
    }

    public DiagnosticPanel(
            ActionListener onTighterPinch,
            ActionListener onLooserPinch,
            ActionListener onCalibratePinch
    ) {
        setLayout(new BorderLayout(0, 6));
        setBackground(PANEL_BG);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));
        setPreferredSize(new Dimension(282, 0));

        JLabel header = new JLabel("PIPELINE DIAGNOSTICS", SwingConstants.LEFT);
        header.setFont(new Font("Segoe UI", Font.BOLD, 12));
        header.setForeground(ACCENT_CYAN);
        add(header, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridLayout(19, 1, 0, 2));
        grid.setOpaque(false);

        this.cameraVal = addRow(grid, "CAMERA", "OFF", ACCENT_AMBER);
        this.cameraFpsVal = addRow(grid, "CAMERA FPS", "--", TEXT_MUTED);
        this.handVal = addRow(grid, "HAND STATUS", "LOST", TEXT_MUTED);
        this.handCountVal = addRow(grid, "DETECTED HANDS", "0", TEXT_MUTED);
        this.confidenceVal = addRow(grid, "CONFIDENCE", "--", TEXT_MUTED);
        this.landmarksVal = addRow(grid, "LANDMARKS", "0/21", TEXT_MUTED);
        this.thumbVal = addRow(grid, "THUMB TIP (4)", "--, --", TEXT_MUTED);
        this.indexVal = addRow(grid, "INDEX TIP (8)", "--, --", TEXT_MUTED);
        this.trackingFpsVal = addRow(grid, "TRACKING FPS", "--", TEXT_MUTED);
        this.pinchDistVal = addRow(grid, "PINCH DISTANCE", "--", TEXT_MUTED);
        this.pinchThreshVal = addRow(grid, "THRESHOLD (S/R)", "0.28 / 0.44", ACCENT_CYAN);
        this.pinchStateVal = addRow(grid, "INDICATOR / STATE", "WHITE (OPEN)", TEXT_PRIMARY);
        this.pinchConfirmVal = addRow(grid, "PINCH CONFIRM", "0/3", TEXT_MUTED);
        this.releaseConfirmVal = addRow(grid, "RELEASE CONFIRM", "0/3", TEXT_MUTED);
        this.boardSquareVal = addRow(grid, "DEST SQUARE", "--", TEXT_MUTED);
        this.selectedPieceVal = addRow(grid, "SELECTED PIECE", "NONE", TEXT_MUTED);
        this.draggingVal = addRow(grid, "DRAGGING", "NO", TEXT_MUTED);
        this.releaseVal = addRow(grid, "MOVE RESULT", "--", TEXT_MUTED);
        this.renderFpsVal = addRow(grid, "RENDER FPS", "--", TEXT_MUTED);

        add(grid, BorderLayout.CENTER);

        JPanel calBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 2));
        calBar.setOpaque(false);
        this.tighterPinchBtn = createMiniButton("Strict -", onTighterPinch);
        this.looserPinchBtn = createMiniButton("Sens +", onLooserPinch);
        this.calibratePinchBtn = createMiniButton("Calibrate Pinch", onCalibratePinch);
        calBar.add(tighterPinchBtn);
        calBar.add(looserPinchBtn);
        calBar.add(calibratePinchBtn);
        add(calBar, BorderLayout.SOUTH);
    }

    private JButton createMiniButton(String label, ActionListener listener) {
        JButton b = new JButton(label);
        b.setFont(new Font("Segoe UI", Font.BOLD, 10));
        b.setFocusPainted(false);
        b.setOpaque(true);
        b.setContentAreaFilled(true);
        b.setBorderPainted(true);
        b.setBackground(ROW_BG);
        b.setForeground(ACCENT_CYAN);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ACCENT_CYAN, 1),
                BorderFactory.createEmptyBorder(3, 7, 3, 7)
        ));
        if (listener != null) {
            b.addActionListener(listener);
        }
        return b;
    }

    private JLabel addRow(JPanel parent, String key, String initial, Color valColor) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBackground(ROW_BG);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1),
                BorderFactory.createEmptyBorder(2, 7, 2, 7)
        ));

        JLabel k = new JLabel(key);
        k.setFont(new Font("Segoe UI", Font.BOLD, 9));
        k.setForeground(TEXT_MUTED);

        JLabel v = new JLabel(initial, SwingConstants.RIGHT);
        v.setFont(new Font("Consolas", Font.BOLD, 11));
        v.setForeground(valColor);

        row.add(k, BorderLayout.WEST);
        row.add(v, BorderLayout.CENTER);
        parent.add(row);
        return v;
    }

    public void setCameraActive(boolean on) {
        cameraVal.setText(on ? "ON" : "OFF");
        cameraVal.setForeground(on ? ACCENT_EMERALD : ACCENT_AMBER);
    }

    public void setTrackingValues(
            String handText, Color handColor,
            int handCount,
            float confidence,
            int landmarkCount,
            String thumbText,
            String indexText,
            float pinchDist,
            float startThreshold,
            float releaseThreshold,
            String pinchState, Color pinchColor,
            int pinchConfirmFrames, int requiredPinchFrames,
            int releaseConfirmFrames, int requiredReleaseFrames,
            String squareCoord
    ) {
        handVal.setText(handText);
        handVal.setForeground(handColor);

        handCountVal.setText(Integer.toString(handCount));
        handCountVal.setForeground(handCount > 0 ? ACCENT_EMERALD : TEXT_MUTED);

        confidenceVal.setText(confidence >= 0.0f ? String.format("%.0f%%", confidence * 100.0f) : "--");
        confidenceVal.setForeground(confidence >= 0.5f ? ACCENT_EMERALD : (confidence > 0.0f ? ACCENT_AMBER : TEXT_MUTED));

        landmarksVal.setText(landmarkCount + "/21");
        landmarksVal.setForeground(landmarkCount == 21 ? ACCENT_EMERALD : TEXT_MUTED);

        thumbVal.setText(thumbText);
        thumbVal.setForeground(landmarkCount == 21 ? TEXT_PRIMARY : TEXT_MUTED);

        indexVal.setText(indexText);
        indexVal.setForeground(landmarkCount == 21 ? TEXT_PRIMARY : TEXT_MUTED);

        pinchDistVal.setText(pinchDist >= 0.0f ? String.format("%.3f", pinchDist) : "--");
        pinchDistVal.setForeground(pinchDist >= 0.0f
                ? (pinchDist <= startThreshold ? ACCENT_EMERALD : ACCENT_CYAN) : TEXT_MUTED);

        pinchThreshVal.setText(String.format("%.2f / %.2f", startThreshold, releaseThreshold));
        pinchThreshVal.setForeground(ACCENT_CYAN);

        pinchStateVal.setText(pinchState);
        pinchStateVal.setForeground(pinchColor);

        pinchConfirmVal.setText(pinchConfirmFrames + "/" + requiredPinchFrames);
        pinchConfirmVal.setForeground(pinchConfirmFrames >= requiredPinchFrames ? ACCENT_EMERALD
                : (pinchConfirmFrames > 0 ? ACCENT_AMBER : TEXT_MUTED));

        releaseConfirmVal.setText(releaseConfirmFrames + "/" + requiredReleaseFrames);
        releaseConfirmVal.setForeground(releaseConfirmFrames >= requiredReleaseFrames ? ACCENT_EMERALD
                : (releaseConfirmFrames > 0 ? ACCENT_AMBER : TEXT_MUTED));

        boardSquareVal.setText(squareCoord);
        boardSquareVal.setForeground("--".equals(squareCoord) ? TEXT_MUTED : ACCENT_CYAN);
    }

    public void setTrackingValues(
            String handText, Color handColor,
            float confidence,
            int landmarkCount,
            String thumbText,
            String indexText,
            float pinchDist,
            String pinchState, Color pinchColor,
            String squareCoord
    ) {
        setTrackingValues(
                handText, handColor,
                landmarkCount > 0 ? 1 : 0,
                confidence, landmarkCount,
                thumbText, indexText, pinchDist,
                0.28f, 0.44f,
                pinchState, pinchColor,
                0, 3, 0, 3,
                squareCoord
        );
    }

    public void setTrackingValues(
            String handText, Color handColor,
            int landmarkCount,
            String thumbText,
            String indexText,
            float pinchDist,
            String pinchState, Color pinchColor,
            String squareCoord
    ) {
        setTrackingValues(handText, handColor, -1.0f, landmarkCount, thumbText, indexText, pinchDist, pinchState, pinchColor, squareCoord);
    }

    public void setThresholdDisplay(float startThreshold, float releaseThreshold) {
        pinchThreshVal.setText(String.format("%.2f / %.2f", startThreshold, releaseThreshold));
    }

    public void setInteractionValues(String pieceText, boolean dragging) {
        selectedPieceVal.setText(pieceText);
        selectedPieceVal.setForeground("NONE".equals(pieceText) ? TEXT_MUTED : ACCENT_EMERALD);
        draggingVal.setText(dragging ? "YES" : "NO");
        draggingVal.setForeground(dragging ? ACCENT_CYAN : TEXT_MUTED);
    }

    public void setReleaseStatus(String status, boolean success) {
        releaseVal.setText(status);
        if ("SUCCESS".equals(status)) {
            releaseVal.setForeground(ACCENT_EMERALD);
        } else if ("WAITING".equals(status) || "CONFIRMING...".equals(status)) {
            releaseVal.setForeground(ACCENT_AMBER);
        } else if ("ILLEGAL MOVE".equals(status) || "CANCELLED".equals(status) || "FAILED".equals(status)) {
            releaseVal.setForeground(ACCENT_RED);
        } else {
            releaseVal.setForeground(TEXT_MUTED);
        }
    }

    public void setFpsValues(double cameraFps, double trackingFps, double renderFps) {
        cameraFpsVal.setText(cameraFps > 0.0 ? String.format("%.1f FPS", cameraFps) : "--");
        cameraFpsVal.setForeground(cameraFps > 0.0 ? ACCENT_EMERALD : TEXT_MUTED);
        trackingFpsVal.setText(trackingFps > 0.0 ? String.format("%.1f FPS", trackingFps) : "--");
        trackingFpsVal.setForeground(trackingFps > 0.0 ? ACCENT_CYAN : TEXT_MUTED);
        renderFpsVal.setText(renderFps > 0.0 ? String.format("%.1f FPS", renderFps) : "--");
        renderFpsVal.setForeground(renderFps > 0.0 ? ACCENT_EMERALD : TEXT_MUTED);
    }

    public JLabel getCameraVal() { return cameraVal; }
    public JLabel getCameraFpsVal() { return cameraFpsVal; }
    public JLabel getHandVal() { return handVal; }
    public JLabel getHandCountVal() { return handCountVal; }
    public JLabel getConfidenceVal() { return confidenceVal; }
    public JLabel getLandmarksVal() { return landmarksVal; }
    public JLabel getThumbVal() { return thumbVal; }
    public JLabel getIndexVal() { return indexVal; }
    public JLabel getTrackingFpsVal() { return trackingFpsVal; }
    public JLabel getPinchDistVal() { return pinchDistVal; }
    public JLabel getPinchThreshVal() { return pinchThreshVal; }
    public JLabel getPinchStateVal() { return pinchStateVal; }
    public JLabel getPinchConfirmVal() { return pinchConfirmVal; }
    public JLabel getReleaseConfirmVal() { return releaseConfirmVal; }
    public JLabel getBoardSquareVal() { return boardSquareVal; }
    public JLabel getSelectedPieceVal() { return selectedPieceVal; }
    public JLabel getDraggingVal() { return draggingVal; }
    public JLabel getReleaseVal() { return releaseVal; }
    public JLabel getRenderFpsVal() { return renderFpsVal; }
    public JButton getTighterPinchBtn() { return tighterPinchBtn; }
    public JButton getLooserPinchBtn() { return looserPinchBtn; }
    public JButton getCalibratePinchBtn() { return calibratePinchBtn; }
}
