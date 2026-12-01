package com.archess.graphics;

/**
 * Defines surface color and Blinn-Phong lighting properties for 3D board
 * elements and chess pieces.
 */
public class Material3D {

    public static final Material3D WHITE_PIECE = new Material3D(
            0.94f, 0.91f, 0.84f, 0.30f, 0.72f, 0.42f, 48.0f
    );
    public static final Material3D BLACK_PIECE = new Material3D(
            0.17f, 0.19f, 0.24f, 0.32f, 0.68f, 0.55f, 56.0f
    );
    public static final Material3D LIGHT_SQUARE = new Material3D(
            0.84f, 0.77f, 0.65f, 0.28f, 0.72f, 0.14f, 16.0f
    );
    public static final Material3D DARK_SQUARE = new Material3D(
            0.25f, 0.30f, 0.39f, 0.28f, 0.72f, 0.18f, 20.0f
    );
    public static final Material3D BOARD_BORDER = new Material3D(
            0.13f, 0.16f, 0.24f, 0.28f, 0.70f, 0.22f, 24.0f
    );
    public static final Material3D BOARD_BASE = new Material3D(
            0.08f, 0.10f, 0.16f, 0.28f, 0.68f, 0.18f, 18.0f
    );
    public static final Material3D HIGHLIGHT_SELECTED = new Material3D(
            0.22f, 0.74f, 0.97f, 0.45f, 0.75f, 0.35f, 32.0f
    );
    public static final Material3D HIGHLIGHT_LEGAL = new Material3D(
            0.20f, 0.83f, 0.60f, 0.40f, 0.75f, 0.30f, 28.0f
    );

    private final float red;
    private final float green;
    private final float blue;
    private final float ambientStrength;
    private final float diffuseStrength;
    private final float specularStrength;
    private final float shininess;

    public Material3D(
            float red,
            float green,
            float blue,
            float ambientStrength,
            float diffuseStrength,
            float specularStrength,
            float shininess
    ) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        this.ambientStrength = ambientStrength;
        this.diffuseStrength = diffuseStrength;
        this.specularStrength = specularStrength;
        this.shininess = shininess;
    }

    /**
     * Uploads material properties to the active {@link ShaderProgram}.
     */
    public void applyToShader(ShaderProgram shader) {
        shader.setUniform3f("uMaterialColor", red, green, blue);
        shader.setUniform1f("uAmbientStrength", ambientStrength);
        shader.setUniform1f("uDiffuseStrength", diffuseStrength);
        shader.setUniform1f("uSpecularStrength", specularStrength);
        shader.setUniform1f("uShininess", shininess);
    }

    public float getRed() {
        return red;
    }

    public float getGreen() {
        return green;
    }

    public float getBlue() {
        return blue;
    }
}
