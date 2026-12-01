package com.archess.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Reusable footer status bar displaying the current application status
 * and the AR CHESS technology stack.
 */
public class StatusPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final Color FOOTER_BG = new Color(8, 12, 22);
    private static final Color BORDER_TOP = new Color(30, 41, 59);
    private static final Color TEXT_STATUS = new Color(226, 232, 240);
    private static final Color TEXT_TECH = new Color(148, 163, 184);
    private static final Color DEFAULT_INDICATOR_COLOR = new Color(52, 211, 153);

    private static final String TECH_STACK_TEXT =
            "Java 21 | Java Swing | LWJGL | OpenCV | ONNX Runtime";

    private final StatusDot statusDot;
    private final JLabel statusLabel;

    /**
     * Creates a status panel initialized with the default ready state.
     */
    public StatusPanel() {
        this("READY TO START");
    }

    /**
     * Creates a status panel with the specified initial status text.
     *
     * @param initialStatus initial status label text
     */
    public StatusPanel(String initialStatus) {
        setLayout(new BorderLayout(16, 0));
        setBackground(FOOTER_BG);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_TOP),
                BorderFactory.createEmptyBorder(12, 24, 12, 24)
        ));

        this.statusDot = new StatusDot(DEFAULT_INDICATOR_COLOR);
        this.statusLabel = new JLabel();
        this.statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        this.statusLabel.setForeground(TEXT_STATUS);

        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        leftPanel.setOpaque(false);
        leftPanel.setAlignmentY(Component.CENTER_ALIGNMENT);
        leftPanel.add(statusDot);
        leftPanel.add(statusLabel);

        JLabel techLabel = new JLabel(TECH_STACK_TEXT);
        techLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        techLabel.setForeground(TEXT_TECH);

        add(leftPanel, BorderLayout.WEST);
        add(techLabel, BorderLayout.EAST);

        setStatus(initialStatus, DEFAULT_INDICATOR_COLOR);
    }

    /**
     * Updates the displayed application status text and indicator color.
     *
     * @param statusText     human-readable status text
     * @param indicatorColor color of the status indicator dot
     */
    public void setStatus(String statusText, Color indicatorColor) {
        statusLabel.setText("STATUS: " + statusText);
        if (indicatorColor != null) {
            statusDot.setDotColor(indicatorColor);
        }
    }

    /**
     * Small anti-aliased status indicator circle rendered beside the status text.
     */
    private static final class StatusDot extends JPanel {

        private static final long serialVersionUID = 1L;
        private Color dotColor;

        private StatusDot(Color dotColor) {
            this.dotColor = dotColor;
            setOpaque(false);
            setPreferredSize(new Dimension(12, 12));
        }

        private void setDotColor(Color dotColor) {
            this.dotColor = dotColor;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                // Soft outer halo for visual clarity on dark background
                g2.setColor(new Color(dotColor.getRed(), dotColor.getGreen(), dotColor.getBlue(), 70));
                g2.fillOval(0, 0, 12, 12);
                g2.setColor(dotColor);
                g2.fillOval(2, 2, 8, 8);
            } finally {
                g2.dispose();
            }
        }
    }
}
