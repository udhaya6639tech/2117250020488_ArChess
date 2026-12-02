package com.archess.android.arcore;

import android.opengl.GLES20;
import android.util.Log;

/**
 * Compiles and links OpenGL ES 2.0 / 3.0 shaders for:
 * <ul>
 *   <li>Live ARCore camera OES pass-through background</li>
 *   <li>Subtle detected-floor holographic grid planes</li>
 *   <li>Physically shaded 3D hologram board &amp; sculpted pieces with Environmental HDR lighting &amp; Depth API occlusion</li>
 *   <li>Soft contact shadows, floor placement preview, and square highlights</li>
 * </ul>
 */
public final class ArGlShaders {

    private static final String TAG = "ArGlShaders";

    public static final String BG_VERTEX =
            "attribute vec4 aPosition;\n"
                    + "attribute vec2 aTexCoord;\n"
                    + "varying vec2 vTexCoord;\n"
                    + "void main() {\n"
                    + "  gl_Position = aPosition;\n"
                    + "  vTexCoord = aTexCoord;\n"
                    + "}\n";

    public static final String BG_FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "varying vec2 vTexCoord;\n"
                    + "uniform samplerExternalOES uCameraTexture;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uCameraTexture, vTexCoord);\n"
                    + "}\n";

    public static final String PLANE_VERTEX =
            "uniform mat4 uMvpMatrix;\n"
                    + "uniform mat4 uModelMatrix;\n"
                    + "attribute vec3 aLocalPos;\n"
                    + "varying vec3 vWorldPos;\n"
                    + "varying float vAlpha;\n"
                    + "void main() {\n"
                    + "  vec4 world = uModelMatrix * vec4(aLocalPos.x, 0.0, aLocalPos.y, 1.0);\n"
                    + "  vWorldPos = world.xyz;\n"
                    + "  vAlpha = aLocalPos.z;\n"
                    + "  gl_Position = uMvpMatrix * vec4(aLocalPos.x, 0.0, aLocalPos.y, 1.0);\n"
                    + "}\n";

    public static final String PLANE_FRAGMENT =
            "precision mediump float;\n"
                    + "varying vec3 vWorldPos;\n"
                    + "varying float vAlpha;\n"
                    + "uniform vec4 uColor;\n"
                    + "void main() {\n"
                    + "  vec2 grid = abs(fract(vWorldPos.xz * 6.0 - 0.5) - 0.5) / 0.07;\n"
                    + "  float line = 1.0 - min(min(grid.x, grid.y), 1.0);\n"
                    + "  float alpha = vAlpha * uColor.a * (0.16 + 0.55 * line);\n"
                    + "  if (alpha < 0.01) discard;\n"
                    + "  gl_FragColor = vec4(uColor.rgb, alpha);\n"
                    + "}\n";

    public static final String LIT_VERTEX =
            "uniform mat4 uMvpMatrix;\n"
                    + "uniform mat4 uModelViewMatrix;\n"
                    + "uniform mat3 uNormalMatrix;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec3 aNormal;\n"
                    + "varying vec3 vViewPos;\n"
                    + "varying vec3 vViewNormal;\n"
                    + "void main() {\n"
                    + "  vec4 viewPos = uModelViewMatrix * vec4(aPosition, 1.0);\n"
                    + "  vViewPos = viewPos.xyz;\n"
                    + "  vViewNormal = normalize(uNormalMatrix * aNormal);\n"
                    + "  gl_Position = uMvpMatrix * vec4(aPosition, 1.0);\n"
                    + "}\n";

    public static final String LIT_FRAGMENT =
            "precision highp float;\n"
                    + "varying vec3 vViewPos;\n"
                    + "varying vec3 vViewNormal;\n"
                    + "uniform vec4 uBaseColor;\n"
                    + "uniform float uSpecStrength;\n"
                    + "uniform float uShininess;\n"
                    + "uniform float uHolRim;\n"
                    + "uniform vec3 uViewLightDir;\n"
                    + "uniform vec3 uLightColor;\n"
                    + "uniform vec3 uAmbientColor;\n"
                    + "uniform vec3 uColorCorrection;\n"
                    + "uniform float uUseDepth;\n"
                    + "uniform sampler2D uDepthTexture;\n"
                    + "uniform vec2 uScreenSize;\n"
                    + "uniform vec2 uDepthUvOrigin;\n"
                    + "uniform vec2 uDepthUvAxisX;\n"
                    + "uniform vec2 uDepthUvAxisY;\n"
                    + "void main() {\n"
                    + "  vec3 N = normalize(vViewNormal);\n"
                    + "  vec3 V = normalize(-vViewPos);\n"
                    + "  vec3 L = normalize(uViewLightDir);\n"
                    + "  vec3 H = normalize(L + V);\n"
                    + "  float ndotl = max(dot(N, L), 0.0);\n"
                    + "  float hemi = 0.5 + 0.5 * N.y;\n"
                    + "  vec3 ambient = uAmbientColor * mix(0.68, 1.08, hemi);\n"
                    + "  vec3 diffuse = uLightColor * ndotl;\n"
                    + "  float spec = pow(max(dot(N, H), 0.0), uShininess) * uSpecStrength;\n"
                    + "  float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.0) * uHolRim;\n"
                    + "  vec3 rgb = uBaseColor.rgb * (ambient + diffuse) + vec3(spec) * uLightColor + vec3(0.22, 0.78, 0.98) * fresnel;\n"
                    + "  rgb *= uColorCorrection;\n"
                    + "  float alpha = uBaseColor.a;\n"
                    + "  if (uUseDepth > 0.5 && uScreenSize.x > 1.0 && uScreenSize.y > 1.0) {\n"
                    + "    float sx = gl_FragCoord.x / uScreenSize.x;\n"
                    + "    float sy = 1.0 - (gl_FragCoord.y / uScreenSize.y);\n"
                    + "    vec2 duv = clamp(uDepthUvOrigin + sx * uDepthUvAxisX + sy * uDepthUvAxisY, 0.0, 1.0);\n"
                    + "    vec2 depthPacked = texture2D(uDepthTexture, duv).ra;\n"
                    + "    float realMm = dot(depthPacked, vec2(255.0, 65280.0));\n"
                    + "    if (realMm > 40.0) {\n"
                    + "      float virtualMm = -vViewPos.z * 1000.0;\n"
                    + "      float occ = smoothstep(realMm - 18.0, realMm + 48.0, virtualMm);\n"
                    + "      alpha *= (1.0 - occ);\n"
                    + "    }\n"
                    + "  }\n"
                    + "  if (alpha < 0.02) discard;\n"
                    + "  gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), alpha);\n"
                    + "}\n";

    public static final String OVERLAY_VERTEX =
            "uniform mat4 uMvpMatrix;\n"
                    + "uniform mat4 uModelViewMatrix;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec3 aNormal;\n"
                    + "varying vec3 vViewPos;\n"
                    + "varying float vRadialFactor;\n"
                    + "void main() {\n"
                    + "  vec4 viewPos = uModelViewMatrix * vec4(aPosition, 1.0);\n"
                    + "  vViewPos = viewPos.xyz;\n"
                    + "  vRadialFactor = aNormal.x;\n"
                    + "  gl_Position = uMvpMatrix * vec4(aPosition, 1.0);\n"
                    + "}\n";

    public static final String OVERLAY_FRAGMENT =
            "precision highp float;\n"
                    + "varying vec3 vViewPos;\n"
                    + "varying float vRadialFactor;\n"
                    + "uniform vec4 uColor;\n"
                    + "uniform float uRadialFade;\n"
                    + "uniform float uUseDepth;\n"
                    + "uniform sampler2D uDepthTexture;\n"
                    + "uniform vec2 uScreenSize;\n"
                    + "uniform vec2 uDepthUvOrigin;\n"
                    + "uniform vec2 uDepthUvAxisX;\n"
                    + "uniform vec2 uDepthUvAxisY;\n"
                    + "void main() {\n"
                    + "  float alpha = uColor.a;\n"
                    + "  if (uRadialFade > 0.5) {\n"
                    + "    float falloff = clamp(1.0 - vRadialFactor, 0.0, 1.0);\n"
                    + "    alpha *= falloff * falloff;\n"
                    + "  }\n"
                    + "  if (uUseDepth > 0.5 && uScreenSize.x > 1.0 && uScreenSize.y > 1.0) {\n"
                    + "    float sx = gl_FragCoord.x / uScreenSize.x;\n"
                    + "    float sy = 1.0 - (gl_FragCoord.y / uScreenSize.y);\n"
                    + "    vec2 duv = clamp(uDepthUvOrigin + sx * uDepthUvAxisX + sy * uDepthUvAxisY, 0.0, 1.0);\n"
                    + "    vec2 depthPacked = texture2D(uDepthTexture, duv).ra;\n"
                    + "    float realMm = dot(depthPacked, vec2(255.0, 65280.0));\n"
                    + "    if (realMm > 40.0) {\n"
                    + "      float virtualMm = -vViewPos.z * 1000.0;\n"
                    + "      float occ = smoothstep(realMm - 18.0, realMm + 48.0, virtualMm);\n"
                    + "      alpha *= (1.0 - occ);\n"
                    + "    }\n"
                    + "  }\n"
                    + "  if (alpha < 0.01) discard;\n"
                    + "  gl_FragColor = vec4(uColor.rgb, alpha);\n"
                    + "}\n";

    private ArGlShaders() {
    }

    public static int createProgram(String vertexSrc, String fragmentSrc) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (linked[0] == 0) {
            String err = GLES20.glGetProgramInfoLog(prog);
            GLES20.glDeleteProgram(prog);
            throw new IllegalStateException("Shader link failed: " + err);
        }
        return prog;
    }

    private static int compileShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String err = GLES20.glGetShaderInfoLog(shader);
            Log.e(TAG, "Shader compile error: " + err);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("Shader compile failed: " + err);
        }
        return shader;
    }
}
