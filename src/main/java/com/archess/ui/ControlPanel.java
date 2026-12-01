package com.archess.ui;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JPanel;

/**
 * Reusable dark-themed action control bar providing consistently styled
 * primary and secondary Swing buttons across application screens.
 */
public class ControlPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final Color PRIMARY_BG = new Color(2, 132, 199);
    private static final Color PRIMARY_HOVER = new Color(14, 165, 233);
    private static final Color PRIMARY_PRESSED = new Color(3, 105, 161);
    private static final Color PRIMARY_BORDER = new Color(56, 189, 248);

    private static final Color SECONDARY_BG = new Color(30, 41, 59);
    private static final Color SECONDARY_HOVER = new Color(51, 65, 85);
    private static final Color SECONDARY_PRESSED = new Color(15, 23, 42);
    private static final Color SECONDARY_BORDER = new Color(71, 85, 105);

    private static final Color BUTTON_TEXT = new Color(248, 250, 252);
    private static final Dimension DEFAULT_BUTTON_SIZE = new Dimension(190, 44);

    /**
     * Creates a centered horizontal button container.
     */
    public ControlPanel() {
        setLayout(new FlowLayout(FlowLayout.CENTER, 18, 6));
        setOpaque(false);
    }

    /**
     * Creates, styles, and registers a button inside this control panel.
     *
     * @param text     label displayed on the button
     * @param primary  {@code true} for accent primary styling, {@code false} for secondary styling
     * @param listener action listener invoked when the button is clicked
     * @return the created {@link JButton} instance
     */
    public JButton addActionButton(String text, boolean primary, ActionListener listener) {
        JButton button = new RoundedButton(text, primary);
        button.setPreferredSize(DEFAULT_BUTTON_SIZE);
        button.setFont(new Font("Segoe UI", Font.BOLD, 14));
        button.setForeground(BUTTON_TEXT);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (listener != null) {
            button.addActionListener(listener);
        }
        add(button);
        return button;
    }

    /**
     * Custom-painted rounded Swing button ensuring uniform dark styling on Windows.
     */
    private static final class RoundedButton extends JButton {

        private static final long serialVersionUID = 1L;
        private static final int CORNER_RADIUS = 10;

        private final boolean primary;

        private RoundedButton(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 22, 10, 22));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                ButtonModel model = getModel();

                Color fillColor = resolveFillColor(model);
                Color borderColor = !model.isEnabled()
                        ? new Color(51, 65, 85)
                        : (primary ? PRIMARY_BORDER : SECONDARY_BORDER);

                int width = getWidth();
                int height = getHeight();

                g2.setColor(fillColor);
                g2.fillRoundRect(0, 0, width - 1, height - 1, CORNER_RADIUS, CORNER_RADIUS);

                g2.setColor(borderColor);
                g2.drawRoundRect(0, 0, width - 1, height - 1, CORNER_RADIUS, CORNER_RADIUS);
            } finally {
                g2.dispose();
            }
            super.paintComponent(g);
        }

        private Color resolveFillColor(ButtonModel model) {
            if (!model.isEnabled()) {
                return new Color(20, 29, 46);
            }
            if (model.isPressed()) {
                return primary ? PRIMARY_PRESSED : SECONDARY_PRESSED;
            }
            if (model.isRollover()) {
                return primary ? PRIMARY_HOVER : SECONDARY_HOVER;
            }
            return primary ? PRIMARY_BG : SECONDARY_BG;
        }
    }
}
