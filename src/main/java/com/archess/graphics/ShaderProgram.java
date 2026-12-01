package com.archess.graphics;

import java.nio.FloatBuffer;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;

/**
 * Compiles, links, binds, and safely disposes OpenGL GLSL vertex and fragment shaders.
 */
public class ShaderProgram {

    private int programId;

    /**
     * Compiles the given vertex and fragment shader sources and links them into
     * an OpenGL shader program.
     *
     * @param vertexSource   GLSL vertex shader source
     * @param fragmentSource GLSL fragment shader source
     */
    public ShaderProgram(String vertexSource, String fragmentSource) {
        int vertexShader = compileShader(GL20.GL_VERTEX_SHADER, vertexSource, "Vertex");
        int fragmentShader = 0;
        int program = 0;

        try {
            fragmentShader = compileShader(GL20.GL_FRAGMENT_SHADER, fragmentSource, "Fragment");
            program = GL20.glCreateProgram();
            if (program == 0) {
                throw new IllegalStateException("glCreateProgram() returned 0.");
            }

            GL20.glAttachShader(program, vertexShader);
            GL20.glAttachShader(program, fragmentShader);
            GL20.glLinkProgram(program);

            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                String log = GL20.glGetProgramInfoLog(program, 2048);
                GL20.glDeleteProgram(program);
                throw new IllegalStateException("Shader program link failed:\n" + log);
            }

            GL20.glDetachShader(program, vertexShader);
            GL20.glDetachShader(program, fragmentShader);
            this.programId = program;
        } finally {
            GL20.glDeleteShader(vertexShader);
            if (fragmentShader != 0) {
                GL20.glDeleteShader(fragmentShader);
            }
        }
    }

    private static int compileShader(int type, String source, String label) {
        int shaderId = GL20.glCreateShader(type);
        if (shaderId == 0) {
            throw new IllegalStateException(label + " shader creation failed.");
        }

        GL20.glShaderSource(shaderId, source);
        GL20.glCompileShader(shaderId);

        if (GL20.glGetShaderi(shaderId, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shaderId, 2048);
            GL20.glDeleteShader(shaderId);
            throw new IllegalStateException(label + " shader compilation failed:\n" + log);
        }
        return shaderId;
    }

    public void bind() {
        if (programId != 0) {
            GL20.glUseProgram(programId);
        }
    }

    public void unbind() {
        GL20.glUseProgram(0);
    }

    /**
     * Uploads a 4x4 column-major matrix uniform.
     */
    public void setUniformMatrix4fv(String name, float[] matrix) {
        if (programId == 0) {
            return;
        }
        int location = GL20.glGetUniformLocation(programId, name);
        if (location >= 0) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FloatBuffer buffer = stack.mallocFloat(16);
                buffer.put(matrix).flip();
                GL20.glUniformMatrix4fv(location, false, buffer);
            }
        }
    }

    /**
     * Uploads a 3-component float vector uniform.
     */
    public void setUniform3f(String name, float x, float y, float z) {
        if (programId == 0) {
            return;
        }
        int location = GL20.glGetUniformLocation(programId, name);
        if (location >= 0) {
            GL20.glUniform3f(location, x, y, z);
        }
    }

    /**
     * Uploads a single float uniform.
     */
    public void setUniform1f(String name, float value) {
        if (programId == 0) {
            return;
        }
        int location = GL20.glGetUniformLocation(programId, name);
        if (location >= 0) {
            GL20.glUniform1f(location, value);
        }
    }

    /**
     * Deletes the underlying OpenGL shader program if allocated.
     */
    public void dispose() {
        if (programId != 0) {
            GL20.glDeleteProgram(programId);
            programId = 0;
        }
    }
}
