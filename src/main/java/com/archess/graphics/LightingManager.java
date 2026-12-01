package com.archess.graphics;

/**
 * Configures directional and ambient lighting uniforms for the 3D chess scene.
 */
public class LightingManager {

    private float lightDirX = 0.45f;
    private float lightDirY = 0.85f;
    private float lightDirZ = 0.50f;

    private float lightColorR = 1.00f;
    private float lightColorG = 0.98f;
    private float lightColorB = 0.94f;

    private float ambientColorR = 0.88f;
    private float ambientColorG = 0.92f;
    private float ambientColorB = 1.00f;

    /**
     * Uploads scene lighting and viewer position uniforms to the active shader.
     */
    public void applyToShader(ShaderProgram shader, Camera3D camera) {
        shader.setUniform3f("uLightDir", lightDirX, lightDirY, lightDirZ);
        shader.setUniform3f("uLightColor", lightColorR, lightColorG, lightColorB);
        shader.setUniform3f("uAmbientColor", ambientColorR, ambientColorG, ambientColorB);
        shader.setUniform3f("uViewPos", camera.getPosX(), camera.getPosY(), camera.getPosZ());
    }
}
