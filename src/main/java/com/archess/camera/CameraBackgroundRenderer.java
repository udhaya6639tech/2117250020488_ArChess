package com.archess.camera;

import com.archess.graphics.ShaderProgram;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicReference;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * Renders the live OpenCV webcam feed as a fullscreen textured quad behind
 * the 3D chessboard inside {@code OpenGLCanvas}. Must be initialized, rendered,
 * and disposed on the active OpenGL context thread.
 */
public class CameraBackgroundRenderer {

    private static final String BG_VERTEX_SHADER = """
            #version 330 core
            layout (location = 0) in vec2 aPos;
            layout (location = 1) in vec2 aTexCoord;
            out vec2 vTexCoord;
            void main() {
                vTexCoord = aTexCoord;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
            """;

    private static final String BG_FRAGMENT_SHADER = """
            #version 330 core
            in vec2 vTexCoord;
            uniform sampler2D uTexture;
            out vec4 FragColor;
            void main() {
                vec3 cam = texture(uTexture, vTexCoord).rgb;
                FragColor = vec4(cam * 0.92, 1.0);
            }
            """;

    private static final float[] QUAD_VERTICES = {
        -1f, -1f,  0f, 1f,
         1f, -1f,  1f, 1f,
         1f,  1f,  1f, 0f,
        -1f, -1f,  0f, 1f,
         1f,  1f,  1f, 0f,
        -1f,  1f,  0f, 0f
    };

    private final AtomicReference<BufferedImage> pendingFrame = new AtomicReference<>();

    private ShaderProgram shader;
    private int vaoId;
    private int vboId;
    private int textureId;
    private int texWidth;
    private int texHeight;
    private boolean hasFrame = false;
    private boolean initialized = false;

    public void init() {
        if (initialized) {
            return;
        }
        this.shader = new ShaderProgram(BG_VERTEX_SHADER, BG_FRAGMENT_SHADER);
        this.vaoId = GL30.glGenVertexArrays();
        this.vboId = GL15.glGenBuffers();

        GL30.glBindVertexArray(vaoId);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
        FloatBuffer fb = MemoryUtil.memAllocFloat(QUAD_VERTICES.length);
        try {
            fb.put(QUAD_VERTICES).flip();
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, fb, GL15.GL_STATIC_DRAW);
        } finally {
            MemoryUtil.memFree(fb);
        }
        int stride = 4 * Float.BYTES;
        GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, stride, 0L);
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, 2L * Float.BYTES);
        GL20.glEnableVertexAttribArray(1);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GL30.glBindVertexArray(0);

        this.textureId = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);

        this.initialized = true;
    }

    public void updateFrame(BufferedImage frame) {
        if (frame != null) {
            pendingFrame.set(frame);
        }
    }

    public void clear() {
        pendingFrame.set(null);
        hasFrame = false;
    }

    public boolean render() {
        if (!initialized) {
            return false;
        }
        BufferedImage next = pendingFrame.getAndSet(null);
        if (next != null) {
            uploadTexture(next);
            hasFrame = true;
        }
        if (!hasFrame) {
            return false;
        }

        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);

        shader.bind();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
        GL30.glBindVertexArray(vaoId);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
        GL30.glBindVertexArray(0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        shader.unbind();

        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        return true;
    }

    private void uploadTexture(BufferedImage img) {
        if (img.getType() != BufferedImage.TYPE_3BYTE_BGR) {
            return;
        }
        byte[] data = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
        ByteBuffer buf = MemoryUtil.memAlloc(data.length);
        try {
            buf.put(data).flip();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            if (img.getWidth() != texWidth || img.getHeight() != texHeight) {
                texWidth = img.getWidth();
                texHeight = img.getHeight();
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, texWidth, texHeight,
                        0, GL12.GL_BGR, GL11.GL_UNSIGNED_BYTE, buf);
            } else {
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, texWidth, texHeight,
                        GL12.GL_BGR, GL11.GL_UNSIGNED_BYTE, buf);
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        } finally {
            MemoryUtil.memFree(buf);
        }
    }

    public void dispose() {
        initialized = false;
        hasFrame = false;
        pendingFrame.set(null);
        if (textureId != 0) {
            GL11.glDeleteTextures(textureId);
            textureId = 0;
        }
        if (vboId != 0) {
            GL15.glDeleteBuffers(vboId);
            vboId = 0;
        }
        if (vaoId != 0) {
            GL30.glDeleteVertexArrays(vaoId);
            vaoId = 0;
        }
        if (shader != null) {
            shader.dispose();
            shader = null;
        }
    }
}
