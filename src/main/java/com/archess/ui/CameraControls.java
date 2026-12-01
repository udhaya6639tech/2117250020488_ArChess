package com.archess.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JCheckBox;

/**
 * Action button bar for AR CHESS gameplay: Start Camera, Stop Camera,
 * Undo, Restart, Diagnostics, Show Hand Landmarks toggle, and Back to Home.
 */
public class CameraControls extends ControlPanel {

    private static final long serialVersionUID = 1L;
    private static final Dimension COMPACT_SIZE = new Dimension(132, 40);

    private final JButton startCameraButton;
    private final JButton stopCameraButton;
    private final JButton undoButton;
    private final JButton restartButton;
    private final JButton diagnosticsButton;
    private final JCheckBox showLandmarksCheckBox;
    private final JButton backToHomeButton;

    public CameraControls(
            ActionListener onStartCamera,
            ActionListener onStopCamera,
            ActionListener onUndo,
            ActionListener onRestart,
            ActionListener onToggleDiagnostics,
            ActionListener onToggleLandmarks,
            ActionListener onBackToHome
    ) {
        setLayout(new FlowLayout(FlowLayout.CENTER, 10, 6));
        this.startCameraButton = addCompactButton("Start Camera", true, onStartCamera);
        this.stopCameraButton = addCompactButton("Stop Camera", false, onStopCamera);
        this.undoButton = addCompactButton("Undo", false, onUndo);
        this.restartButton = addCompactButton("Restart", false, onRestart);
        this.diagnosticsButton = addCompactButton("Diagnostics", false, onToggleDiagnostics);
        this.showLandmarksCheckBox = new JCheckBox("Show Hand Landmarks", true);
        this.showLandmarksCheckBox.setOpaque(false);
        this.showLandmarksCheckBox.setForeground(new Color(226, 232, 240));
        this.showLandmarksCheckBox.setFont(new Font("Segoe UI", Font.BOLD, 12));
        this.showLandmarksCheckBox.setFocusPainted(false);
        this.showLandmarksCheckBox.addActionListener(onToggleLandmarks);
        add(showLandmarksCheckBox);
        this.backToHomeButton = addCompactButton("Back to Home", false, onBackToHome);
        this.stopCameraButton.setEnabled(false);
        this.undoButton.setEnabled(false);
    }

    private JButton addCompactButton(String text, boolean primary, ActionListener listener) {
        JButton btn = addActionButton(text, primary, listener);
        btn.setPreferredSize(COMPACT_SIZE);
        return btn;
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
