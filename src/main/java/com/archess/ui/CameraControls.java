package com.archess.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JCheckBox;

/**
 * Action button bar for AR CHESS gameplay featuring a CAMERA VIEW [ON / OFF]
 * visibility toggle, Undo, Restart, Diagnostics, and Back to Home.
 */
public class CameraControls extends ControlPanel {

    private static final long serialVersionUID = 1L;
    private static final Dimension COMPACT_SIZE = new Dimension(126, 40);
    private static final Dimension TOGGLE_SIZE = new Dimension(174, 40);

    private static final Color TOGGLE_OFF_BG = new Color(30, 41, 59);
    private static final Color TOGGLE_OFF_FG = new Color(226, 232, 240);
    private static final Color TOGGLE_ON_BG = new Color(16, 185, 129);
    private static final Color TOGGLE_ON_FG = new Color(9, 13, 24);

    private final JButton cameraViewToggleButton;
    private final JButton startCameraButton;
    private final JButton stopCameraButton;
    private final JButton undoButton;
    private final JButton restartButton;
    private final JButton diagnosticsButton;
    private final JCheckBox showLandmarksCheckBox;
    private final JButton backToHomeButton;

    public CameraControls(
            ActionListener onToggleCameraView,
            ActionListener onUnusedStop,
            ActionListener onUndo,
            ActionListener onRestart,
            ActionListener onToggleDiagnostics,
            ActionListener onToggleLandmarks,
            ActionListener onBackToHome
    ) {
        setLayout(new FlowLayout(FlowLayout.CENTER, 10, 6));

        this.cameraViewToggleButton = addActionButton("CAMERA VIEW: OFF", false, onToggleCameraView);
        this.cameraViewToggleButton.setPreferredSize(TOGGLE_SIZE);
        this.cameraViewToggleButton.setFont(new Font("Segoe UI", Font.BOLD, 12));
        setCameraViewVisible(false);

        // Hidden compatibility references (unused on visible toolbar)
        this.startCameraButton = new JButton("Start Camera");
        this.stopCameraButton = new JButton("Stop Camera");
        this.showLandmarksCheckBox = new JCheckBox("Show Hand Landmarks", false);
        this.showLandmarksCheckBox.setVisible(false);

        this.undoButton = addCompactButton("Undo", false, onUndo);
        this.restartButton = addCompactButton("Restart", false, onRestart);
        this.diagnosticsButton = addCompactButton("Diagnostics", false, onToggleDiagnostics);
        this.backToHomeButton = addCompactButton("Back to Home", false, onBackToHome);
        this.undoButton.setEnabled(false);
    }

    public void setCameraViewVisible(boolean visible) {
        cameraViewToggleButton.setText(visible ? "CAMERA VIEW: ON" : "CAMERA VIEW: OFF");
        cameraViewToggleButton.setBackground(visible ? TOGGLE_ON_BG : TOGGLE_OFF_BG);
        cameraViewToggleButton.setForeground(visible ? TOGGLE_ON_FG : TOGGLE_OFF_FG);
    }

    private JButton addCompactButton(String text, boolean primary, ActionListener listener) {
        JButton btn = addActionButton(text, primary, listener);
        btn.setPreferredSize(COMPACT_SIZE);
        return btn;
    }

    public JButton getCameraViewToggleButton() {
        return cameraViewToggleButton;
    }

    public JButton getStartCameraButton() {
        return startCameraButton;
    }

    public JButton getStopCameraButton() {
        return stopCameraButton;
    }

    public JButton getUndoButton() {
        return undoButton;
    }

    public JButton getRestartButton() {
        return restartButton;
    }

    public JButton getDiagnosticsButton() {
        return diagnosticsButton;
    }

    public JCheckBox getShowLandmarksCheckBox() {
        return showLandmarksCheckBox;
    }

    public JButton getBackToHomeButton() {
        return backToHomeButton;
    }
}
