package com.moispano.lite;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dedicated OpenGL ES 2 context for DMD.
 *
 * <p>The native engine creates textures in {@code pano::firstShot} and therefore requires a
 * current EGL context.  The original app ran the whole engine on a tiny 1×1 GLSurfaceView
 * renderer thread.  This class recreates the same environment with a 1×1 pbuffer, without
 * requiring a visible surface.</p>
 */
final class DmdGlContext {
    private static final String TAG = "DmdGlContext";

    private HandlerThread thread;
    private Handler handler;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private volatile boolean ready;

    boolean start() {
        if (ready) {
            return true;
        }
        thread = new HandlerThread("DMD-GL", android.os.Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        handler = new Handler(thread.getLooper());
        Throwable error = execute(this::createContext, 15_000);
        if (error != null) {
            Log.e(TAG, "Unable to create DMD EGL context", error);
            ready = false;
        }
        return ready;
    }

    Throwable execute(Runnable task) {
        return execute(task, 120_000);
    }

    Throwable execute(Runnable task, long timeoutMillis) {
        Handler target = handler;
        if (target == null) {
            return new IllegalStateException("DMD GL thread is not running");
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        target.post(() -> {
            try {
                task.run();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (!latch.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
                return new IllegalStateException("DMD GL operation timed out");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return error;
        }
        return failure.get();
    }

    private void createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) {
            throw new IllegalStateException("eglGetDisplay failed");
        }
        int[] versions = new int[2];
        if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) {
            throw new IllegalStateException("eglInitialize failed: " + EGL14.eglGetError());
        }

        int[] attributes = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
                || count[0] <= 0) {
            throw new IllegalStateException("eglChooseConfig failed: " + EGL14.eglGetError());
        }

        int[] surfaceAttributes = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], surfaceAttributes, 0);
        if (surface == EGL14.EGL_NO_SURFACE) {
            throw new IllegalStateException("eglCreatePbufferSurface failed: " + EGL14.eglGetError());
        }

        int[] contextAttributes = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                contextAttributes, 0);
        if (context == EGL14.EGL_NO_CONTEXT) {
            throw new IllegalStateException("eglCreateContext failed: " + EGL14.eglGetError());
        }
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
            throw new IllegalStateException("eglMakeCurrent failed: " + EGL14.eglGetError());
        }
        ready = true;
        Log.i(TAG, "EGL ready: " + EGL14.eglQueryString(display, EGL14.EGL_VENDOR)
                + " / " + EGL14.eglQueryString(display, EGL14.EGL_VERSION));
    }

    void release() {
        ready = false;
        if (handler != null) {
            execute(this::destroyContext, 10_000);
        }
        if (thread != null) {
            thread.quitSafely();
            try {
                thread.join(5_000);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
        handler = null;
        thread = null;
    }

    private void destroyContext() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(display, surface);
            }
            if (context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(display, context);
            }
            EGL14.eglTerminate(display);
        }
        surface = EGL14.EGL_NO_SURFACE;
        context = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }
}
