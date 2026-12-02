package com.archess.android.arcore;

import android.opengl.GLES20;
import com.google.ar.core.Frame;
import com.google.ar.core.Plane;
import com.google.ar.core.TrackingState;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.Collection;

/**
 * Renders subtle detected horizontal floor planes with a soft holographic cyan grid
 * while scanning for floor placement or repositioning the chessboard.
 */
public final class ArPlaneRenderer {

    private static final int INITIAL_VERTS = 128;
    private static final int COORDS_PER_VERT = 3; // localX, localZ, radialAlpha

    private int program = 0;
    private int uMvpLoc = -1;
    private int uModelLoc = -1;
    private int uColorLoc = -1;
    private int aLocalPosLoc = -1;

    private FloatBuffer vertexBuffer = allocateFloatBuffer(INITIAL_VERTS * COORDS_PER_VERT);
    private ShortBuffer indexBuffer = allocateShortBuffer(INITIAL_VERTS * 3);
    private final float[] modelMatrix = new float[16];
    private final float[] mvpMatrix = new float[16];

    public void initGl() {
        program = ArGlShaders.createProgram(ArGlShaders.PLANE_VERTEX, ArGlShaders.PLANE_FRAGMENT);
        uMvpLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix");
        uModelLoc = GLES20.glGetUniformLocation(program, "uModelMatrix");
        uColorLoc = GLES20.glGetUniformLocation(program, "uColor");
        aLocalPosLoc = GLES20.glGetAttribLocation(program, "aLocalPos");
    }

    /**
     * Draws detected horizontal upward-facing floor planes.
     *
     * @return number of horizontal upward-facing tracked planes currently available
     */
    public int drawFloorPlanes(
            Collection<Plane> allPlanes,
            float[] viewMatrix16,
            float[] projMatrix16,
            boolean visible,
            float opacityScale
    ) {
        if (allPlanes == null || allPlanes.isEmpty()) {
            return 0;
        }
        float[] vp = new float[16];
        ArBoardTransform.multiplyMM(vp, projMatrix16, viewMatrix16);

        int horizontalCount = 0;
        if (visible && program != 0) {
            GLES20.glUseProgram(program);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            GLES20.glUniform4f(uColorLoc, 0.22f, 0.85f, 0.98f, 0.52f * opacityScale);
        }

        for (Plane plane : allPlanes) {
            if (plane.getTrackingState() != TrackingState.TRACKING
                    || plane.getSubsumedBy() != null
                    || plane.getType() != Plane.Type.HORIZONTAL_UPWARD_FACING) {
                continue;
            }
            horizontalCount++;
            if (!visible || program == 0) {
                continue;
            }
            FloatBuffer poly = plane.getPolygon();
            if (poly == null) {
                continue;
            }
            int boundaryVerts = poly.limit() / 2;
            if (boundaryVerts < 3) {
                continue;
            }
            int totalVerts = 1 + boundaryVerts * 2;
            int totalIndices = boundaryVerts * 6;
            ensureCapacity(totalVerts, totalIndices);

            vertexBuffer.clear();
            vertexBuffer.put(0f).put(0f).put(1.0f); // Center fully visible

            poly.rewind();
            for (int i = 0; i < boundaryVerts; i++) {
                float x = poly.get();
                float z = poly.get();
                vertexBuffer.put(x).put(z).put(0.75f);
            }
            poly.rewind();
            for (int i = 0; i < boundaryVerts; i++) {
                float x = poly.get();
                float z = poly.get();
                vertexBuffer.put(x * 0.82f).put(z * 0.82f).put(0.95f);
            }
            vertexBuffer.flip();

            indexBuffer.clear();
            for (int i = 0; i < boundaryVerts; i++) {
                int next = (i + 1) % boundaryVerts;
                int inner0 = 1 + boundaryVerts + i;
                int inner1 = 1 + boundaryVerts + next;
                int outer0 = 1 + i;
                int outer1 = 1 + next;
                // Center fan to inner ring
                indexBuffer.put((short) 0).put((short) inner0).put((short) inner1);
                // Feather skirt from inner ring to outer edge
                indexBuffer.put((short) inner0).put((short) outer0).put((short) outer1);
                indexBuffer.put((short) inner0).put((short) outer1).put((short) inner1);
            }
            indexBuffer.flip();

            plane.getCenterPose().toMatrix(modelMatrix, 0);
            ArBoardTransform.multiplyMM(mvpMatrix, vp, modelMatrix);

            GLES20.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0);
            GLES20.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0);

            vertexBuffer.position(0);
            GLES20.glEnableVertexAttribArray(aLocalPosLoc);
            GLES20.glVertexAttribPointer(aLocalPosLoc, 3, GLES20.GL_FLOAT, false, 12, vertexBuffer);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, totalIndices, GLES20.GL_UNSIGNED_SHORT, indexBuffer);
            GLES20.glDisableVertexAttribArray(aLocalPosLoc);
        }

        if (visible && program != 0) {
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }
        return horizontalCount;
    }

    public int countHorizontalFloorPlanes(Frame frame) {
        int count = 0;
        for (Plane plane : frame.getUpdatedTrackables(Plane.class)) {
            if (plane.getTrackingState() == TrackingState.TRACKING
                    && plane.getSubsumedBy() == null
                    && plane.getType() == Plane.Type.HORIZONTAL_UPWARD_FACING) {
                count++;
            }
        }
        return count;
    }

    public void release() {
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
    }

    private void ensureCapacity(int verts, int indices) {
        if (vertexBuffer.capacity() < verts * COORDS_PER_VERT) {
            vertexBuffer = allocateFloatBuffer(verts * COORDS_PER_VERT);
        }
        if (indexBuffer.capacity() < indices) {
            indexBuffer = allocateShortBuffer(indices);
        }
    }

    private static FloatBuffer allocateFloatBuffer(int floats) {
        return ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    private static ShortBuffer allocateShortBuffer(int shorts) {
        return ByteBuffer.allocateDirect(shorts * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
    }
}
