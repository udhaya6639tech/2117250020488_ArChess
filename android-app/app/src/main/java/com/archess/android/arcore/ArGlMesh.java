package com.archess.android.arcore;

import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Lightweight OpenGL ES VBO wrapper for interleaved {@code [x, y, z, nx, ny, nz]} meshes.
 */
public final class ArGlMesh {

    private static final int STRIDE_BYTES = ArPieceMeshBuilder.FLOATS_PER_VERTEX * 4;

    private final int vboId;
    private final int vertexCount;
    private boolean released = false;

    public ArGlMesh(float[] interleavedVertices) {
        this.vertexCount = interleavedVertices.length / ArPieceMeshBuilder.FLOATS_PER_VERTEX;
        int[] buffers = new int[1];
        GLES20.glGenBuffers(1, buffers, 0);
        this.vboId = buffers[0];

        FloatBuffer fb = ByteBuffer.allocateDirect(interleavedVertices.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        fb.put(interleavedVertices).position(0);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, interleavedVertices.length * 4, fb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    public void draw(int posAttr, int normalAttr) {
        if (released || vertexCount <= 0 || vboId == 0) {
            return;
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId);
        if (posAttr >= 0) {
            GLES20.glEnableVertexAttribArray(posAttr);
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, 0);
        }
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr);
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, 12);
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount);

        if (posAttr >= 0) {
            GLES20.glDisableVertexAttribArray(posAttr);
        }
        if (normalAttr >= 0) {
            GLES20.glDisableVertexAttribArray(normalAttr);
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    public void release() {
        if (!released && vboId != 0) {
            released = true;
            GLES20.glDeleteBuffers(1, new int[]{vboId}, 0);
        }
    }
}
