package com.archess;

import com.archess.ui.WelcomeFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Single-instance, single-window application entry point for AR CHESS.
 */
public class Main {

    private static WelcomeFrame mainWindow;

    /**
     * Launches (or focuses) the single AR CHESS Swing desktop window on the Event Dispatch Thread.
     */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            if (mainWindow != null && mainWindow.isDisplayable()) {
                mainWindow.setVisible(true);
                mainWindow.toFront();
                return;
            }
            configureLookAndFeel();
            mainWindow = new WelcomeFrame();
            mainWindow.setVisible(true);
        });
    }

    public static synchronized WelcomeFrame getMainWindow() {
        return mainWindow;
    }

    private static void configureLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to the default Swing Look and Feel if system L&F is unavailable
        }
    }
}
