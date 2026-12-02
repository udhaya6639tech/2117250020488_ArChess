package com.archess.android.arcore;

import android.media.Image;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.Frame;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Renders ARCore's live rear-camera OES feed as the full-screen background and maintains
 * the optional 16-bit ARCore Depth texture for smooth physical occlusion.
 */
public final class ArCameraBackgroundRenderer {

    private static final float[] QUAD_NDC = {
            -1.0f, -1.0f,
            -1.0f,  1.0f,
             1.0f, -1.0f,
             1.0f,  1.0f
    };

    private static final float[] VIEW_CORNERS = {
            0.0f, 0.0f, // top-left
            1.0f, 0.0f, // top-right
            0.0f, 1.0f  // bottom-left
    };

    private final FloatBuffer quadCoords;
    private final FloatBuffer quadTexCoords;
    private final FloatBuffer quadTexTransformed;
    private final FloatBuffer viewCornersBuf;
    private final FloatBuffer viewCornersUvOut;

    private int cameraTextureId = 0;
    private int depthTextureId = 0;
    private int depthWidth = 0;
    private int depthHeight = 0;
    private ByteBuffer depthUploadBuffer;
    private boolean hasDepthData = false;

    private int bgProgram = 0;
    private int aPosLoc = -1;
    private int aTexLoc = -1;
    private int uCamTexLoc = -1;

    private final float[] depthUvOrigin = {0f, 0f};
    private final float[] depthUvAxisX = {1f, 0f};
    private final float[] depthUvAxisY = {0f, 1f};

    public ArCameraBackgroundRenderer() {
        quadCoords = ByteBuffer.allocateDirect(QUAD_NDC.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadCoords.put(QUAD_NDC).position(0);

        quadTexCoords = ByteBuffer.allocateDirect(QUAD_NDC.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        float[] initUv = {0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f};
        quadTexCoords.put(initUv).position(0);

        quadTexTransformed = ByteBuffer.allocateDirect(QUAD_NDC.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadTexTransformed.put(initUv).position(0);

        viewCornersBuf = ByteBuffer.allocateDirect(VIEW_CORNERS.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        viewCornersBuf.put(VIEW_CORNERS).position(0);

        viewCornersUvOut = ByteBuffer.allocateDirect(VIEW_CORNERS.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    public int getCameraTextureId() {
        return cameraTextureId;
    }

    public int getDepthTextureId() {
        return depthTextureId;
    }

    public boolean hasDepthData() {
        return hasDepthData && depthTextureId != 0;
    }

    public void getDepthUvMapping(float[] outOrigin, float[] outAxisX, float[] outAxisY) {
        outOrigin[0] = depthUvOrigin[0];
        outOrigin[1] = depthUvOrigin[1];
        outAxisX[0] = depthUvAxisX[0];
        outAxisX[1] = depthUvAxisX[1];
        outAxisY[0] = depthUvAxisY[0];
        outAxisY[1] = depthUvAxisY[1];
    }

    public void initGl() {
        int[] tex = new int[2];
        GLES20.glGenTextures(2, tex, 0);
        cameraTextureId = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);

        depthTextureId = tex[1];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);

        bgProgram = ArGlShaders.createProgram(ArGlShaders.BG_VERTEX, ArGlShaders.BG_FRAGMENT);
        aPosLoc = GLES20.glGetAttribLocation(bgProgram, "aPosition");
        aTexLoc = GLES20.glGetAttribLocation(bgProgram, "aTexCoord");
        uCamTexLoc = GLES20.glGetUniformLocation(bgProgram, "uCameraTexture");
    }

    public void updateUvTransform(Frame frame) {
        if (frame.hasDisplayGeometryChanged() || true) {
            quadCoords.position(0);
            quadTexTransformed.position(0);
            frame.transformCoordinates2d(
                    Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                    quadCoords,
                    Coordinates2d.TEXTURE_NORMALIZED,
                    quadTexTransformed
            );
            viewCornersBuf.position(0);
            viewCornersUvOut.position(0);
            frame.transformCoordinates2d(
                    Coordinates2d.VIEW_NORMALIZED,
                    viewCornersBuf,
                    Coordinates2d.TEXTURE_NORMALIZED,
                    viewCornersUvOut
            );
            viewCornersUvOut.position(0);
            float u0 = viewCornersUvOut.get(0);
            float v0 = viewCornersUvOut.get(1);
            float ux = viewCornersUvOut.get(2);
            float vx = viewCornersUvOut.get(3);
            float uy = viewCornersUvOut.get(4);
            float vy = viewCornersUvOut.get(5);
            depthUvOrigin[0] = u0;
            depthUvOrigin[1] = v0;
            depthUvAxisX[0] = ux - u0;
            depthUvAxisX[1] = vx - v0;
            depthUvAxisY[0] = uy - u0;
            depthUvAxisY[1] = vy - v0;
        }
    }

    public void updateDepthImage(Image depthImage) {
        if (depthImage == null || depthTextureId == 0) {
            hasDepthData = false;
            return;
        }
        int w = depthImage.getWidth();
        int h = depthImage.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        Image.Plane plane = depthImage.getPlanes()[0];
        ByteBuffer src = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int rowBytes = w * 2;
        int totalBytes = rowBytes * h;

        if (depthUploadBuffer == null || depthUploadBuffer.capacity() < totalBytes) {
            depthUploadBuffer = ByteBuffer.allocateDirect(totalBytes).order(ByteOrder.nativeOrder());
        }
        depthUploadBuffer.clear();
        src.rewind();
        if (rowStride == rowBytes) {
            src.limit(Math.min(src.capacity(), totalBytes));
            depthUploadBuffer.put(src);
        } else {
            byte[] rowScratch = new byte[rowBytes];
            for (int r = 0; r < h; r++) {
                src.position(r * rowStride);
                src.get(rowScratch, 0, rowBytes);
                depthUploadBuffer.put(rowScratch);
            }
        }
        depthUploadBuffer.flip();

        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId);
        if (depthWidth != w || depthHeight != h) {
            depthWidth = w;
            depthHeight = h;
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE_ALPHA, w, h, 0,
                    GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, depthUploadBuffer);
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, w, h,
                    GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, depthUploadBuffer);
        }
        hasDepthData = true;
    }

    public void clearDepthData() {
        hasDepthData = false;
    }

    public void draw(Frame frame) {
        if (frame.getTimestamp() == 0L || bgProgram == 0 || cameraTextureId == 0) {
            return;
        }
        updateUvTransform(frame);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);

        GLES20.glUseProgram(bgProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
        GLES20.glUniform1i(uCamTexLoc, 0);

        quadCoords.position(0);
        quadTexTransformed.position(0);
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadCoords);
        GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 0, quadTexTransformed);
        GLES20.glEnableVertexAttribArray(aPosLoc);
        GLES20.glEnableVertexAttribArray(aTexLoc);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPosLoc);
        GLES20.glDisableVertexAttribArray(aTexLoc);

        GLES20.glDepthMask(true);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    public void release() {
        if (bgProgram != 0) {
            GLES20.glDeleteProgram(bgProgram);
            bgProgram = 0;
        }
        int[] tex = {cameraTextureId, depthTextureId};
        GLES20.glDeleteTextures(2, tex, 0);
        cameraTextureId = 0;
        depthTextureId = 0;
        hasDepthData = false;
    }
}
