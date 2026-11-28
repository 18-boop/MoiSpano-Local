package com.moispano.lite;

import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.opengl.GLSurfaceView;

final class PanoramaView extends GLSurfaceView {
    private final PanoramaRenderer panoramaRenderer;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private float previousX;
    private float previousY;
    private boolean scaling;

    PanoramaView(Context context, String path, PanoramaRenderer.Listener listener) {
        super(context);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        panoramaRenderer = new PanoramaRenderer(path, listener);
        setRenderer(panoramaRenderer);
        setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                panoramaRenderer.zoom(detector.getScaleFactor());
                requestRender();
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent event) {
                panoramaRenderer.reset();
                requestRender();
                return true;
            }
        });
    }

    /** Recentres the camera — used by the "复位视角" control. */
    void resetView() {
        panoramaRenderer.reset();
        requestRender();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                previousX = event.getX();
                previousY = event.getY();
                scaling = false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                scaling = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaling && event.getPointerCount() == 1) {
                    float x = event.getX();
                    float y = event.getY();
                    panoramaRenderer.pan(x - previousX, y - previousY);
                    previousX = x;
                    previousY = y;
                    requestRender();
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                previousX = event.getX();
                previousY = event.getY();
                scaling = event.getPointerCount() > 1;
                break;
            default:
                break;
        }
        return true;
    }
}
