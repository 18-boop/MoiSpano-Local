package com.moispano.lite;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

final class PanoramaRenderer implements GLSurfaceView.Renderer {
    interface Listener {
        void onReady();
        void onError(String message);
    }

    private static final String TAG = "PanoramaRenderer";
    private static final String VERTEX_SHADER =
            "uniform mat4 uMvp;" +
            "attribute vec3 aPosition;" +
            "attribute vec2 aTexCoord;" +
            "varying vec2 vTexCoord;" +
            "void main() {" +
            "  gl_Position = uMvp * vec4(aPosition, 1.0);" +
            "  vTexCoord = aTexCoord;" +
            "}";
    private static final String FRAGMENT_SHADER =
            "precision mediump float;" +
            "uniform sampler2D uTexture;" +
            "varying vec2 vTexCoord;" +
            "void main() {" +
            "  gl_FragColor = texture2D(uTexture, vTexCoord);" +
            "}";

    private final String path;
    private final Listener listener;
    private final float[] projection = new float[16];
    private final float[] view = new float[16];
    private final float[] mvp = new float[16];

    private FloatBuffer vertices;
    private FloatBuffer textureCoordinates;
    private ShortBuffer indices;
    private int indexCount;
    private int program;
    private int textureId;
    private boolean spherical = true;
    private float imageAspect = 2f;
    private float yaw;
    private float pitch;
    private float fov = 72f;
    private float aspect = 1f;
    private int viewportWidth = 1;
    private int viewportHeight = 1;
    private float flatZoom = 1f;
    private float flatX;
    private float flatY;
    private float flatHalfWidth = 1f;
    private float flatHalfHeight = 1f;

    PanoramaRenderer(String path, Listener listener) {
        this.path = path;
        this.listener = listener;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        try {
            program = createProgram();
            textureId = loadTexture(path);
            if (spherical) {
                createSphereMesh();
            }
            listener.onReady();
        } catch (Exception error) {
            Log.e(TAG, "Unable to initialize panorama", error);
            listener.onError(error.getMessage() == null ? "全景图加载失败" : error.getMessage());
        }
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
        viewportWidth = Math.max(1, width);
        viewportHeight = Math.max(1, height);
        aspect = viewportWidth / (float) viewportHeight;
        if (spherical) {
            updateProjection();
        } else {
            Matrix.orthoM(projection, 0, -aspect, aspect, -1f, 1f, 0.1f, 20f);
            createFlatMesh();
        }
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (program == 0 || textureId == 0 || vertices == null || indices == null) {
            return;
        }
        if (spherical) {
            Matrix.setRotateM(view, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(view, 0, yaw, 0f, 1f, 0f);
        } else {
            Matrix.setIdentityM(view, 0);
            Matrix.translateM(view, 0, flatX, flatY, -2f);
            Matrix.scaleM(view, 0, flatZoom, flatZoom, 1f);
        }
        Matrix.multiplyMM(mvp, 0, projection, 0, view, 0);

        GLES20.glUseProgram(program);
        int mvpHandle = GLES20.glGetUniformLocation(program, "uMvp");
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0);
        int positionHandle = GLES20.glGetAttribLocation(program, "aPosition");
        int coordinateHandle = GLES20.glGetAttribLocation(program, "aTexCoord");
        GLES20.glEnableVertexAttribArray(positionHandle);
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, vertices);
        GLES20.glEnableVertexAttribArray(coordinateHandle);
        GLES20.glVertexAttribPointer(coordinateHandle, 2, GLES20.GL_FLOAT, false, 0, textureCoordinates);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indices);
        GLES20.glDisableVertexAttribArray(positionHandle);
        GLES20.glDisableVertexAttribArray(coordinateHandle);
    }

    void pan(float dx, float dy) {
        if (spherical) {
            float scale = fov / 72f;
            yaw = normalize(yaw + dx * 0.16f * scale);
            pitch = clamp(pitch + dy * 0.16f * scale, -88f, 88f);
        } else {
            flatX += dx / viewportWidth * 2f * aspect / flatZoom;
            flatY -= dy / viewportHeight * 2f / flatZoom;
            clampFlatPan();
        }
    }

    void zoom(float scaleFactor) {
        if (spherical) {
            fov = clamp(fov / scaleFactor, 28f, 105f);
            updateProjection();
        } else {
            flatZoom = clamp(flatZoom * scaleFactor, 1f, 8f);
            clampFlatPan();
        }
    }

    void reset() {
        yaw = 0f;
        pitch = 0f;
        fov = 72f;
        flatZoom = 1f;
        flatX = 0f;
        flatY = 0f;
        updateProjection();
    }

    private void updateProjection() {
        if (spherical) {
            Matrix.perspectiveM(projection, 0, fov, aspect, 0.1f, 20f);
        } else {
            Matrix.orthoM(projection, 0, -aspect, aspect, -1f, 1f, 0.1f, 20f);
        }
    }

    private void clampFlatPan() {
        float maxX = Math.max(0f, flatHalfWidth * flatZoom - aspect);
        float maxY = Math.max(0f, flatHalfHeight * flatZoom - 1f);
        flatX = clamp(flatX, -maxX, maxX);
        flatY = clamp(flatY, -maxY, maxY);
    }

    private void createFlatMesh() {
        if (imageAspect >= aspect) {
            flatHalfWidth = aspect;
            flatHalfHeight = aspect / imageAspect;
        } else {
            flatHalfHeight = 1f;
            flatHalfWidth = imageAspect;
        }
        float[] positions = {
                -flatHalfWidth, -flatHalfHeight, 0f,
                flatHalfWidth, -flatHalfHeight, 0f,
                -flatHalfWidth, flatHalfHeight, 0f,
                flatHalfWidth, flatHalfHeight, 0f};
        // Bitmap row 0 is the top of the image and samples at v=0, so the top
        // vertices read v=0 and the bottom vertices read v=1.
        float[] coordinates = {0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f};
        short[] triangleIndices = {0, 1, 2, 2, 1, 3};
        vertices = floatBuffer(positions);
        textureCoordinates = floatBuffer(coordinates);
        indices = shortBuffer(triangleIndices);
        indexCount = triangleIndices.length;
    }

    private void createSphereMesh() {
        int slices = 64;
        int stacks = 32;
        int vertexCount = (slices + 1) * (stacks + 1);
        float[] positions = new float[vertexCount * 3];
        float[] coordinates = new float[vertexCount * 2];
        short[] triangleIndices = new short[slices * stacks * 6];
        int vertex = 0;
        for (int lat = 0; lat <= stacks; lat++) {
            float v = lat / (float) stacks;
            float theta = (float) (v * Math.PI);
            float sinTheta = (float) Math.sin(theta);
            float y = (float) Math.cos(theta);
            for (int lon = 0; lon <= slices; lon++) {
                float u = lon / (float) slices;
                float phi = (float) (u * Math.PI * 2.0);
                positions[vertex * 3] = (float) (sinTheta * Math.cos(phi));
                positions[vertex * 3 + 1] = y;
                positions[vertex * 3 + 2] = (float) (sinTheta * Math.sin(phi));
                coordinates[vertex * 2] = u;
                coordinates[vertex * 2 + 1] = v;
                vertex++;
            }
        }
        int index = 0;
        for (int lat = 0; lat < stacks; lat++) {
            for (int lon = 0; lon < slices; lon++) {
                int first = lat * (slices + 1) + lon;
                int next = first + slices + 1;
                triangleIndices[index++] = (short) first;
                triangleIndices[index++] = (short) next;
                triangleIndices[index++] = (short) (first + 1);
                triangleIndices[index++] = (short) (first + 1);
                triangleIndices[index++] = (short) next;
                triangleIndices[index++] = (short) (next + 1);
            }
        }
        indexCount = triangleIndices.length;
        vertices = floatBuffer(positions);
        textureCoordinates = floatBuffer(coordinates);
        indices = shortBuffer(triangleIndices);
    }

    private static FloatBuffer floatBuffer(float[] values) {
        FloatBuffer buffer = ByteBuffer.allocateDirect(values.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        buffer.put(values).position(0);
        return buffer;
    }

    private static ShortBuffer shortBuffer(short[] values) {
        ShortBuffer buffer = ByteBuffer.allocateDirect(values.length * 2)
                .order(ByteOrder.nativeOrder()).asShortBuffer();
        buffer.put(values).position(0);
        return buffer;
    }

    private static int createProgram() {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (status[0] == 0) {
            String message = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException("全景着色器链接失败：" + message);
        }
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String message = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("全景着色器编译失败：" + message);
        }
        return shader;
    }

    private int loadTexture(String path) {
        int[] maximum = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maximum, 0);
        int target = Math.min(4096, maximum[0] > 0 ? maximum[0] : 2048);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IllegalArgumentException("无法读取全景图尺寸");
        }
        imageAspect = bounds.outWidth / (float) bounds.outHeight;
        // Back to the plain rule: a panorama is equirectangular and therefore 2:1. The trim
        // experiment produced 5:1 strips and this check had to grow a latitude-band remap to keep
        // showing them on the sphere; with trimming gone, that whole mechanism is dead weight and
        // a stray 5:1 file is better treated as a flat picture than silently guessed at.
        spherical = imageAspect >= 1.75f && imageAspect <= 2.25f;
        int largest = Math.max(bounds.outWidth, bounds.outHeight);
        int sample = 1;
        while (largest / (sample * 2) > target) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap = BitmapFactory.decodeFile(path, options);
        if (bitmap == null) {
            throw new IllegalArgumentException("无法解码全景图片");
        }
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        bitmap.recycle();
        return textures[0];
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float normalize(float value) {
        float result = value % 360f;
        return result < 0f ? result + 360f : result;
    }
}
