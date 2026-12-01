package com.archess.graphics.software;

/**
 * Lightweight 3D vertex holding position and surface normal.
 */
public final class Vertex3D {

    public final float x;
    public final float y;
    public final float z;
    public final float nx;
    public final float ny;
    public final float nz;

    public Vertex3D(float x, float y, float z, float nx, float ny, float nz) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.nx = nx;
        this.ny = ny;
        this.nz = nz;
    }
}
