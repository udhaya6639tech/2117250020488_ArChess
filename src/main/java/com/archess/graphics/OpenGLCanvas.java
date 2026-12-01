package com.archess.graphics;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.awt.AWTGLCanvas;
import org.lwjgl.opengl.awt.GLData;

/**
 * AWT/Swing-compatible OpenGL canvas powered by LWJGL 3 ({@code lwjgl3-awt}).
 * Manages a single dedicated render thread, viewport resizing, and safe context shutdown.
 */
public class OpenGLCanvas extends AWTGLCanvas {

    private static final long serialVersionUID = 1L;
    private static final long FRAME_INTERVAL_MS = 16L;

    /**
     * Listener notified on the Swing EDT about OpenGL initialization or errors.
     */
    public interface GraphicsListener {
        void onGraphicsInitialized(String glInfo);

        void onGraphicsError(String errorMessage);
    }

    private final Renderer3D renderer = new Renderer3D();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private GraphicsListener graphicsListener;
    private Thread renderThread;
    private int lastWidth = -1;
    private int lastHeight = -1;
    private int lastMouseX;
    private int lastMouseY;

    /**
     * Creates an embedded OpenGL 3.3 Core canvas with 24-bit depth buffer,
     * double buffering, and mouse orbit/zoom controls.
     */
    public OpenGLCanvas() {
        super(createDefaultGLData());
        setPreferredSize(new Dimension(460, 440));
        setMinimumSize(new Dimension(280, 260));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        installMouseControls();
    }

    private void installMouseControls() {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                lastMouseX = e.getX();
                lastMouseY = e.getY();
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();

                if (SwingUtilities.isLeftMouseButton(e)) {
                    renderer.getScene().getCamera().orbit(-dx * 0.45f, dy * 0.35f);
                }
            }
        });

        addMouseWheelListener((MouseWheelEvent e) ->
                renderer.getScene().getCamera().zoom((float) (e.getPreciseWheelRotation() * 0.9))
        );
    }

    private static GLData createDefaultGLData() {
        GLData data = new GLData();
        data.doubleBuffer = true;
        data.depthSize = 24;
        data.majorVersion = 3;
        data.minorVersion = 3;
        data.profile = GLData.Profile.CORE;
        data.swapInterval = 1;
        return data;
    }

    public void setGraphicsListener(GraphicsListener listener) {
        this.graphicsListener = listener;
    }

    /**
     * Starts a single background OpenGL render loop. Calling while already running is a no-op.
     */
    public synchronized void startRenderLoop() {
        if (running.get() || (renderThread != null && renderThread.isAlive())) {
            return;
        }
        running.set(true);
        renderThread = new Thread(this::runRenderLoop, "ARChess-OpenGLRender");
        renderThread.setDaemon(true);
        renderThread.start();
    }

    /**
     * Signals the background render loop to stop and release OpenGL resources
     * without blocking the Swing Event Dispatch Thread.
     */
    public void shutdown() {
        Thread threadToStop;
        synchronized (this) {
            running.set(false);
            threadToStop = renderThread;
            renderThread = null;
        }
        if (threadToStop != null && threadToStop != Thread.currentThread()) {
            threadToStop.interrupt();
        }
    }

    private void runRenderLoop() {
        try {
            while (running.get() && !Thread.currentThread().isInterrupted()) {
                if (isDisplayable() && isShowing() && getWidth() > 0 && getHeight() > 0) {
                    try {
                        render();
                    } catch (Throwable t) {
                        if (running.get() && graphicsListener != null) {
                            String msg = t.getClass().getSimpleName() + ": " + t.getMessage();
                            SwingUtilities.invokeLater(() -> graphicsListener.onGraphicsError(msg));
                        }
                        running.set(false);
                        break;
                    }
                }
                try {
                    Thread.sleep(FRAME_INTERVAL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } finally {
            if (initCalled && renderer.isInitialized() && isDisplayable()) {
                try {
                    runInContext(renderer::dispose);
                } catch (Exception ignored) {
                    // Context or surface may already be torn down during window disposal
                }
            }
            try {
                disposeCanvas();
            } catch (Exception ignored) {
                // Safe cleanup when native peer is already gone
            }
        }
    }

    @Override
    public void initGL() {
        int fbW = Math.max(1, getFramebufferWidth());
        int fbH = Math.max(1, getFramebufferHeight());
        lastWidth = fbW;
        lastHeight = fbH;

        renderer.init(fbW, fbH);

        String version = GL11.glGetString(GL11.GL_VERSION);
        String glInfo = (version != null) ? "OpenGL " + version.split(" ")[0] : "OpenGL 3.3+";
        if (graphicsListener != null) {
            SwingUtilities.invokeLater(() -> graphicsListener.onGraphicsInitialized(glInfo));
        }
    }

    @Override
    public void paintGL() {
        int fbW = Math.max(1, getFramebufferWidth());
        int fbH = Math.max(1, getFramebufferHeight());
        if (fbW != lastWidth || fbH != lastHeight) {
            lastWidth = fbW;
            lastHeight = fbH;
            renderer.resize(fbW, fbH);
        }

        renderer.render();
        swapBuffers();
    }

    public boolean isRenderLoopRunning() {
        return running.get();
    }

    public boolean isRendererInitialized() {
        return renderer.isInitialized();
    }

    public Renderer3D getRenderer() {
        return renderer;
    }

    public void updateCameraBackground(BufferedImage frame) {
        renderer.setBackgroundFrame(frame);
    }

    public void clearCameraBackground() {
        renderer.clearBackgroundFrame();
    }
}
