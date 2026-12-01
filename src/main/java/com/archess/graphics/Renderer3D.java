package com.archess.graphics;

import com.archess.camera.CameraBackgroundRenderer;
import java.awt.image.BufferedImage;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

/**
 * Manages the OpenGL rendering lifecycle, shader program, depth testing,
 * viewport updates, and rendering of the complete {@link ChessScene}.
 */
public class Renderer3D {

    private static final String VERTEX_SHADER = """
            #version 330 core
            layout (location = 0) in vec3 aPos;
            layout (location = 1) in vec3 aNormal;

            uniform mat4 uModel;
            uniform mat4 uView;
            uniform mat4 uProjection;

            out vec3 vWorldPos;
            out vec3 vNormal;

            void main() {
                vec4 worldPos = uModel * vec4(aPos, 1.0);
                vWorldPos = worldPos.xyz;
                vNormal = mat3(uModel) * aNormal;
                gl_Position = uProjection * uView * worldPos;
            }
            """;

    private static final String FRAGMENT_SHADER = """
            #version 330 core
            in vec3 vWorldPos;
            in vec3 vNormal;

            uniform vec3 uMaterialColor;
            uniform float uAmbientStrength;
            uniform float uDiffuseStrength;
            uniform float uSpecularStrength;
            uniform float uShininess;

            uniform vec3 uLightDir;
            uniform vec3 uLightColor;
            uniform vec3 uAmbientColor;
            uniform vec3 uViewPos;

            out vec4 FragColor;

            void main() {
                vec3 norm = normalize(vNormal);
                vec3 lightDir = normalize(uLightDir);
                vec3 viewDir = normalize(uViewPos - vWorldPos);
                vec3 halfDir = normalize(lightDir + viewDir);

                vec3 ambient = uAmbientStrength * uAmbientColor * uMaterialColor;
                float diff = max(dot(norm, lightDir), 0.0);
                vec3 diffuse = uDiffuseStrength * diff * uLightColor * uMaterialColor;

                float spec = pow(max(dot(norm, halfDir), 0.0), uShininess);
                vec3 specular = uSpecularStrength * spec * uLightColor;

                FragColor = vec4(ambient + diffuse + specular, 1.0);
            }
            """;

    private final ChessScene scene = new ChessScene();
    private final CameraBackgroundRenderer backgroundRenderer = new CameraBackgroundRenderer();

    private ShaderProgram shaderProgram;
    private boolean initialized = false;

    /**
     * Initializes OpenGL capabilities, depth testing, shaders, and the 3D chess scene.
     *
     * @param width  initial framebuffer width
     * @param height initial framebuffer height
     */
    public void init(int width, int height) {
        GL.createCapabilities();

        GL11.glClearColor(0.035f, 0.051f, 0.094f, 1.0f);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_CULL_FACE);

        this.shaderProgram = new ShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        this.backgroundRenderer.init();
        this.scene.init();

        resize(width, height);
        this.initialized = true;
    }

    public void setBackgroundFrame(BufferedImage frame) {
        backgroundRenderer.updateFrame(frame);
    }

    public void clearBackgroundFrame() {
        backgroundRenderer.clear();
    }

    /**
     * Updates the OpenGL viewport and camera aspect ratio after resize.
     */
    public void resize(int width, int height) {
        int safeWidth = Math.max(1, width);
        int safeHeight = Math.max(1, height);
        GL11.glViewport(0, 0, safeWidth, safeHeight);
        scene.getCamera().setAspectRatio((float) safeWidth / safeHeight);
    }

    /**
     * Clears the framebuffer, draws live camera background (if active), and renders the 3D chess scene.
     */
    public void render() {
        if (!initialized) {
            return;
        }
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        backgroundRenderer.render();
        scene.render(shaderProgram);
    }

    public ChessScene getScene() {
        return scene;
    }

    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Releases all scene GPU buffers and shader programs.
     */
    public void dispose() {
        initialized = false;
        backgroundRenderer.dispose();
        scene.dispose();
        if (shaderProgram != null) {
            shaderProgram.dispose();
            shaderProgram = null;
        }
    }
}
