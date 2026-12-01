package com.archess.ui;

import com.archess.graphics.software.Software3DRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Top real-time HUD displaying AR CHESS title, camera state, hand tracking
 * status, pinch gesture state, selected piece, action, turn, last move, and game result.
 */
public class StatusHUD extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final Color HUD_BG = new Color(15, 23, 42);
    private static final Color CELL_BG = new Color(22, 32, 54);
    private static final Color BORDER_COLOR = new Color(38, 54, 84);
    private static final Color ACCENT_CYAN = new Color(56, 189, 248);
    private static final Color ACCENT_EMERALD = new Color(52, 211, 153);
    private static final Color ACCENT_AMBER = new Color(251, 191, 36);
    private static final Color ACCENT_RED = new Color(248, 113, 113);
    private static final Color TEXT_PRIMARY = new Color(248, 250, 252);
    private static final Color TEXT_MUTED = new Color(148, 163, 184);

    private final JLabel modeLabel;
    private final JLabel cameraValue;
    private final JLabel handValue;
    private final JLabel gestureValue;
    private final JLabel handCountValue;
    private final JLabel pieceValue;
    private final JLabel actionValue;
    private final JLabel turnValue;
    private final JLabel lastMoveValue;
    private final JLabel resultValue;

    public StatusHUD(boolean openGlActive) {
        setLayout(new BorderLayout(16, 8));
        setBackground(HUD_BG);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1),
                BorderFactory.createEmptyBorder(10, 16, 10, 16)
        ));

        JPanel titlePanel = new JPanel(new BorderLayout(0, 2));
        titlePanel.setOpaque(false);

        JLabel titleLabel = new JLabel("AR CHESS");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 22));
        titleLabel.setForeground(TEXT_PRIMARY);

        this.modeLabel = new JLabel(openGlActive
                ? "3D OPENGL AR MODE"
                : Software3DRenderer.MODE_STATUS_TEXT);
        this.modeLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        this.modeLabel.setForeground(openGlActive ? ACCENT_CYAN : ACCENT_AMBER);

        titlePanel.add(titleLabel, BorderLayout.NORTH);
        titlePanel.add(modeLabel, BorderLayout.SOUTH);

        JPanel metricsGrid = new JPanel(new GridLayout(2, 5, 10, 6));
        metricsGrid.setOpaque(false);

        this.cameraValue = createMetricCell(metricsGrid, "CAMERA", "OFF", ACCENT_AMBER);
        this.handValue = createMetricCell(metricsGrid, "HAND", "HAND NOT DETECTED", TEXT_MUTED);
        this.gestureValue = createMetricCell(metricsGrid, "GESTURE", "NO PINCH", TEXT_MUTED);
        this.handCountValue = createMetricCell(metricsGrid, "HANDS", "0", TEXT_PRIMARY);
        this.pieceValue = createMetricCell(metricsGrid, "PIECE", "NO PIECE SELECTED", TEXT_MUTED);

        this.actionValue = createMetricCell(metricsGrid, "ACTION", "READY", ACCENT_CYAN);
        this.turnValue = createMetricCell(metricsGrid, "TURN", "WHITE", TEXT_PRIMARY);
        this.lastMoveValue = createMetricCell(metricsGrid, "LAST MOVE", "NONE", TEXT_MUTED);
        this.resultValue = createMetricCell(metricsGrid, "RESULT", "ACTIVE", ACCENT_EMERALD);
        createMetricCell(metricsGrid, "RENDERER", openGlActive ? "LWJGL 3D" : "SOFTWARE 3D",
                openGlActive ? ACCENT_EMERALD : ACCENT_CYAN);

        add(titlePanel, BorderLayout.WEST);
        add(metricsGrid, BorderLayout.CENTER);
    }

    private JLabel createMetricCell(JPanel parent, String key, String initialValue, Color valueColor) {
        JPanel cell = new JPanel(new BorderLayout(0, 2));
        cell.setBackground(CELL_BG);
        cell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));

        JLabel keyLabel = new JLabel(key, SwingConstants.LEFT);
        keyLabel.setFont(new Font("Segoe UI", Font.BOLD, 9));
        keyLabel.setForeground(TEXT_MUTED);

        JLabel valLabel = new JLabel(initialValue, SwingConstants.LEFT);
        valLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        valLabel.setForeground(valueColor);

        cell.add(keyLabel, BorderLayout.NORTH);
        cell.add(valLabel, BorderLayout.CENTER);
        parent.add(cell);
        return valLabel;
    }

    public void setCameraState(String text, Color color) {
        cameraValue.setText(text);
        cameraValue.setForeground(color);
    }

    public void setHandState(String handText, Color handColor, String gestureText, Color gestureColor, int count) {
        handValue.setText(handText);
        handValue.setForeground(handColor);
        gestureValue.setText(gestureText);
        gestureValue.setForeground(gestureColor);
        handCountValue.setText(String.valueOf(count));
    }

    public void setPieceAndAction(String pieceText, Color pieceColor, String actionText, Color actionColor) {
        pieceValue.setText(pieceText);
        pieceValue.setForeground(pieceColor);
        actionValue.setText(actionText);
        actionValue.setForeground(actionColor);
    }

    public void setChessMatchState(String turn, String lastMove, String result, Color resultColor) {
        turnValue.setText(turn);
        lastMoveValue.setText(lastMove);
        resultValue.setText(result);
        resultValue.setForeground(resultColor);
    }

    public void setModeText(String text, Color color) {
        modeLabel.setText(text);
        modeLabel.setForeground(color);
    }

    public JLabel getCameraValueLabel() {
        return cameraValue;
    }

    public JLabel getHandValueLabel() {
        return handValue;
    }

    public JLabel getGestureValueLabel() {
        return gestureValue;
    }

    public JLabel getPieceValueLabel() {
        return pieceValue;
    }

    public JLabel getActionValueLabel() {
        return actionValue;
    }

    public JLabel getTurnValueLabel() {
        return turnValue;
    }

    public JLabel getResultValueLabel() {
        return resultValue;
    }
}
