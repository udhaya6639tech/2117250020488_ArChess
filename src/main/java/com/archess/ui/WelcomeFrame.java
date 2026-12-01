package com.archess.ui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Single unified main application window ({@link JFrame}) for AR CHESS.
 * Hosts both the Welcome showcase view and the embedded AR Chess + Webcam
 * gameplay workspace inside a single {@link CardLayout} container so a second
 * window is never created.
 */
public class WelcomeFrame extends JFrame {

    private static final long serialVersionUID = 1L;
    public static final String CARD_WELCOME = "WELCOME";
    public static final String CARD_GAME = "GAME";

    private static final Color BG_NAVY = new Color(11, 17, 32);
    private static final Color SURFACE_DARK = new Color(17, 25, 44);
    private static final Color BORDER_SUBTLE = new Color(36, 52, 82);
    private static final Color ACCENT_CYAN = new Color(56, 189, 248);
    private static final Color ACCENT_GOLD = new Color(226, 183, 106);
    private static final Color ACCENT_EMERALD = new Color(52, 211, 153);
    private static final Color TEXT_PRIMARY = new Color(248, 250, 252);
    private static final Color TEXT_MUTED = new Color(148, 163, 184);

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardContainer = new JPanel(cardLayout);
    private final JButton startGameButton;
    private final JButton exitButton;
    private final StatusPanel statusPanel;
    private GameFrame activeGamePanel;
    private String currentCard = CARD_WELCOME;

    /**
     * Constructs and lays out the single unified AR CHESS desktop window.
     */
    public WelcomeFrame() {
        setTitle("AR CHESS – AUGMENTED REALITY CHESS GAME");
        setMinimumSize(new Dimension(980, 680));
        setSize(1180, 780);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setIconImage(createAppIcon());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exitApplication();
            }
        });

        JPanel welcomeRoot = new JPanel(new BorderLayout());
        welcomeRoot.setBackground(BG_NAVY);

        JPanel mainContent = new JPanel(new BorderLayout(0, 20));
        mainContent.setOpaque(false);
        mainContent.setBorder(BorderFactory.createEmptyBorder(28, 40, 22, 40));

        ControlPanel controlPanel = new ControlPanel();
        this.startGameButton = controlPanel.addActionButton("Start Game", true, e -> openGameScreen());
        this.exitButton = controlPanel.addActionButton("Exit", false, e -> exitApplication());

        this.statusPanel = new StatusPanel("READY TO START");

        mainContent.add(createHeaderPanel(), BorderLayout.NORTH);
        mainContent.add(createShowcaseCard(), BorderLayout.CENTER);
        mainContent.add(controlPanel, BorderLayout.SOUTH);

        welcomeRoot.add(mainContent, BorderLayout.CENTER);
        welcomeRoot.add(statusPanel, BorderLayout.SOUTH);

        cardContainer.setBackground(BG_NAVY);
        cardContainer.add(welcomeRoot, CARD_WELCOME);
        setContentPane(cardContainer);
    }

    private JPanel createHeaderPanel() {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);

        JLabel phaseBadge = new JLabel("PHASE 1  •  JAVA SWING FOUNDATION", SwingConstants.CENTER);
        phaseBadge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        phaseBadge.setForeground(ACCENT_GOLD);

        JLabel titleLabel = new JLabel("AR CHESS", SwingConstants.CENTER);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 44));
        titleLabel.setForeground(TEXT_PRIMARY);

        JLabel subtitleLabel = new JLabel(
                "AI-POWERED HAND GESTURE CONTROLLED AUGMENTED REALITY CHESS",
                SwingConstants.CENTER
        );
        subtitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        subtitleLabel.setForeground(ACCENT_CYAN);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 6, 0);
        header.add(phaseBadge, gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 6, 0);
        header.add(titleLabel, gbc);

        gbc.gridy = 2;
        gbc.insets = new Insets(0, 0, 0, 0);
        header.add(subtitleLabel, gbc);

        return header;
    }

    private JPanel createShowcaseCard() {
        JPanel card = new JPanel(new BorderLayout(32, 0));
        card.setBackground(SURFACE_DARK);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(26, 30, 26, 30)
        ));

        // Left: custom-painted decorative chessboard & AR targeting overlay
        ChessShowcasePanel showcasePanel = new ChessShowcasePanel();
        showcasePanel.setPreferredSize(new Dimension(310, 310));
        showcasePanel.setMinimumSize(new Dimension(260, 260));
        card.add(showcasePanel, BorderLayout.WEST);

        // Right: Phase 1 overview and readiness status
        card.add(createInfoColumn(), BorderLayout.CENTER);

        return card;
    }

    private JPanel createInfoColumn() {
        JPanel info = new JPanel(new GridBagLayout());
        info.setOpaque(false);

        JLabel sectionTitle = new JLabel("DESKTOP APPLICATION WORKSPACE");
        sectionTitle.setFont(new Font("Segoe UI", Font.BOLD, 15));
        sectionTitle.setForeground(TEXT_PRIMARY);

        JPanel descriptionPanel = createDescriptionLines(
                "Welcome to the Java 21 desktop shell for AR CHESS.",
                "This foundation initializes the Swing UI framework before",
                "adding webcam vision, ONNX hand gestures, and 3D rendering."
        );

        JLabel statusHeading = new JLabel("APPLICATION STATUS");
        statusHeading.setFont(new Font("Segoe UI", Font.BOLD, 11));
        statusHeading.setForeground(TEXT_MUTED);

        JLabel readyBadge = new JLabel("READY TO START");
        readyBadge.setFont(new Font("Segoe UI", Font.BOLD, 14));
        readyBadge.setForeground(ACCENT_EMERALD);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 10, 0);
        info.add(sectionTitle, gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 20, 0);
        info.add(descriptionPanel, gbc);

        gbc.gridy = 2;
        gbc.insets = new Insets(0, 0, 8, 0);
        info.add(createFeatureRow("Swing Desktop Shell", "Active (Phase 1)", ACCENT_EMERALD), gbc);

        gbc.gridy = 3;
        info.add(createFeatureRow("3D OpenGL Renderer", "LWJGL (Upcoming)", TEXT_MUTED), gbc);

        gbc.gridy = 4;
        gbc.insets = new Insets(0, 0, 22, 0);
        info.add(createFeatureRow("Hand Gesture Pipeline", "OpenCV & ONNX (Upcoming)", TEXT_MUTED), gbc);

        gbc.gridy = 5;
        gbc.insets = new Insets(0, 0, 4, 0);
        info.add(statusHeading, gbc);

        gbc.gridy = 6;
        gbc.insets = new Insets(0, 0, 0, 0);
        info.add(readyBadge, gbc);

        return info;
    }

    private JPanel createDescriptionLines(String... lines) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        Font descFont = new Font("Segoe UI", Font.PLAIN, 13);
        for (int i = 0; i < lines.length; i++) {
            JLabel lineLabel = new JLabel(lines[i]);
            lineLabel.setFont(descFont);
            lineLabel.setForeground(TEXT_MUTED);
            gbc.gridy = i;
            gbc.insets = new Insets(0, 0, (i == lines.length - 1) ? 0 : 4, 0);
            panel.add(lineLabel, gbc);
        }
        return panel;
    }

    private JPanel createFeatureRow(String moduleName, String stateText, Color stateColor) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(true);
        row.setBackground(new Color(22, 32, 54));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(38, 54, 84), 1),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)
        ));

        JLabel nameLabel = new JLabel(moduleName);
        nameLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        nameLabel.setForeground(TEXT_PRIMARY);

        JLabel stateLabel = new JLabel(stateText);
        stateLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        stateLabel.setForeground(stateColor);

        row.add(nameLabel, BorderLayout.WEST);
        row.add(stateLabel, BorderLayout.EAST);
        return row;
    }

    /**
     * Switches this single main {@link JFrame} to the embedded {@link GameFrame}
     * workspace panel without opening a second window.
     */
    public synchronized void openGameScreen() {
        if (activeGamePanel == null) {
            activeGamePanel = new GameFrame(this);
            cardContainer.add(activeGamePanel, CARD_GAME);
        }
        currentCard = CARD_GAME;
        cardLayout.show(cardContainer, CARD_GAME);
        cardContainer.revalidate();
        cardContainer.repaint();
        activeGamePanel.activateView();
    }

    /**
     * Returns from the embedded gameplay panel back to the Welcome card inside the same window.
     */
    public synchronized void showWelcomeScreen() {
        if (activeGamePanel != null) {
            GameFrame toDispose = activeGamePanel;
            activeGamePanel = null;
            cardLayout.show(cardContainer, CARD_WELCOME);
            cardContainer.remove(toDispose);
        } else {
            cardLayout.show(cardContainer, CARD_WELCOME);
        }
        currentCard = CARD_WELCOME;
        cardContainer.revalidate();
        cardContainer.repaint();
    }

    /**
     * Safely stops any active camera/tracking/rendering threads, disposes the single window,
     * and exits the Java application cleanly.
     */
    public void exitApplication() {
        if (activeGamePanel != null) {
            activeGamePanel.shutdownPanel();
            activeGamePanel = null;
        }
        dispose();
        System.exit(0);
    }

    public GameFrame getActiveGamePanel() {
        return activeGamePanel;
    }

    public String getCurrentCard() {
        return currentCard;
    }

    /**
     * Returns the Start Game button for inspection or automated UI tests.
     *
     * @return the Start Game {@link JButton}
     */
    public JButton getStartGameButton() {
        return startGameButton;
    }

    /**
     * Returns the Exit button for inspection or automated UI tests.
     *
     * @return the Exit {@link JButton}
     */
    public JButton getExitButton() {
        return exitButton;
    }

    /**
     * Returns the footer {@link StatusPanel}.
     *
     * @return the status panel instance
     */
    public StatusPanel getStatusPanel() {
        return statusPanel;
    }

    /**
     * Generates a crisp 32x32 chessboard application icon programmatically
     * without relying on external image files.
     *
     * @return generated {@link Image} icon
     */
    public static Image createAppIcon() {
        int size = 32;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(BG_NAVY);
            g2.fillRoundRect(0, 0, size, size, 8, 8);

            int cell = 10;
            int offset = 6;
            for (int r = 0; r < 2; r++) {
                for (int c = 0; c < 2; c++) {
                    g2.setColor(((r + c) % 2 == 0) ? ACCENT_CYAN : ACCENT_GOLD);
                    g2.fillRect(offset + c * cell, offset + r * cell, cell, cell);
                }
            }
            g2.setColor(new Color(148, 163, 184, 160));
            g2.drawRoundRect(0, 0, size - 1, size - 1, 8, 8);
        } finally {
            g2.dispose();
        }
        return image;
    }

    /**
     * Custom-painted decorative 8x8 chessboard with vector chess silhouettes
     * and an AR targeting reticle to visualize the Augmented Reality Chess theme.
     */
    private static final class ChessShowcasePanel extends JPanel {

        private static final long serialVersionUID = 1L;
        private static final int GRID_SIZE = 8;

        private static final Color LIGHT_SQUARE = new Color(36, 51, 78);
        private static final Color DARK_SQUARE = new Color(15, 23, 42);
        private static final Color HIGHLIGHT_SQUARE = new Color(14, 116, 144, 160);

        private ChessShowcasePanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(320, 320));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                int boardPixels = Math.min(getWidth(), getHeight()) - 28;
                boardPixels = Math.max(boardPixels, 160);
                int cell = boardPixels / GRID_SIZE;
                int actualBoard = cell * GRID_SIZE;
                int startX = (getWidth() - actualBoard) / 2;
                int startY = (getHeight() - actualBoard) / 2;

                // Subtle ambient glow behind the board
                g2.setPaint(new GradientPaint(
                        startX, startY, new Color(56, 189, 248, 35),
                        startX + actualBoard, startY + actualBoard, new Color(226, 183, 106, 25)
                ));
                g2.fillRoundRect(startX - 10, startY - 10, actualBoard + 20, actualBoard + 20, 16, 16);

                // Draw 8x8 chessboard squares
                for (int row = 0; row < GRID_SIZE; row++) {
                    for (int col = 0; col < GRID_SIZE; col++) {
                        int x = startX + col * cell;
                        int y = startY + row * cell;
                        boolean isLight = (row + col) % 2 == 0;
                        g2.setColor(isLight ? LIGHT_SQUARE : DARK_SQUARE);
                        g2.fillRect(x, y, cell, cell);
                    }
                }

                // Highlight target AR square (row 3, col 4 -> e5)
                int targetCol = 4;
                int targetRow = 3;
                int tx = startX + targetCol * cell;
                int ty = startY + targetRow * cell;
                g2.setColor(HIGHLIGHT_SQUARE);
                g2.fillRect(tx, ty, cell, cell);
                drawArReticle(g2, tx, ty, cell);

                // Vector chess silhouettes (King on e5, Knight on c3)
                drawKingSilhouette(g2, tx, ty, cell, ACCENT_GOLD);
                drawKnightSilhouette(g2, startX + 2 * cell, startY + 5 * cell, cell, ACCENT_CYAN);

                // Crisp outer frame
                g2.setColor(BORDER_SUBTLE);
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(startX, startY, actualBoard, actualBoard);
            } finally {
                g2.dispose();
            }
        }

        private void drawArReticle(Graphics2D g2, int x, int y, int cell) {
            int pad = 3;
            int arm = Math.max(6, cell / 4);
            int x1 = x + pad;
            int y1 = y + pad;
            int x2 = x + cell - pad;
            int y2 = y + cell - pad;

            g2.setColor(ACCENT_CYAN);
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(x1, y1, x1 + arm, y1);
            g2.drawLine(x1, y1, x1, y1 + arm);
            g2.drawLine(x2, y1, x2 - arm, y1);
            g2.drawLine(x2, y1, x2, y1 + arm);
            g2.drawLine(x1, y2, x1 + arm, y2);
            g2.drawLine(x1, y2, x1, y2 - arm);
            g2.drawLine(x2, y2, x2 - arm, y2);
            g2.drawLine(x2, y2, x2, y2 - arm);
        }

        private void drawKingSilhouette(Graphics2D g2, int x, int y, int cell, Color color) {
            double cx = x + cell / 2.0;
            double cy = y + cell / 2.0;
            double s = cell * 0.34;

            g2.setColor(color);
            // Cross emblem
            g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine((int) cx, (int) (cy - s * 1.15), (int) cx, (int) (cy - s * 0.55));
            g2.drawLine((int) (cx - s * 0.28), (int) (cy - s * 0.9), (int) (cx + s * 0.28), (int) (cy - s * 0.9));

            // Crown and pedestal silhouette
            Path2D.Double king = new Path2D.Double();
            king.moveTo(cx - s * 0.72, cy + s * 0.9);
            king.lineTo(cx + s * 0.72, cy + s * 0.9);
            king.lineTo(cx + s * 0.55, cy + s * 0.45);
            king.lineTo(cx + s * 0.80, cy - s * 0.25);
            king.lineTo(cx + s * 0.30, cy - s * 0.05);
            king.lineTo(cx, cy - s * 0.55);
            king.lineTo(cx - s * 0.30, cy - s * 0.05);
            king.lineTo(cx - s * 0.80, cy - s * 0.25);
            king.lineTo(cx - s * 0.55, cy + s * 0.45);
            king.closePath();
            g2.fill(king);
        }

        private void drawKnightSilhouette(Graphics2D g2, int x, int y, int cell, Color color) {
            double cx = x + cell / 2.0;
            double cy = y + cell / 2.0;
            double s = cell * 0.34;

            g2.setColor(color);
            Path2D.Double knight = new Path2D.Double();
            knight.moveTo(cx - s * 0.65, cy + s * 0.9);
            knight.lineTo(cx + s * 0.68, cy + s * 0.9);
            knight.lineTo(cx + s * 0.52, cy + s * 0.2);
            knight.lineTo(cx + s * 0.45, cy - s * 0.55);
            knight.lineTo(cx + s * 0.12, cy - s * 0.95);
            knight.lineTo(cx - s * 0.05, cy - s * 0.72);
            knight.lineTo(cx - s * 0.75, cy - s * 0.22);
            knight.lineTo(cx - s * 0.48, cy + s * 0.02);
            knight.lineTo(cx - s * 0.15, cy - s * 0.12);
            knight.lineTo(cx - s * 0.45, cy + s * 0.52);
            knight.closePath();
            g2.fill(knight);
        }
    }
}
