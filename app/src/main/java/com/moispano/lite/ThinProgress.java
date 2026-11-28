package com.moispano.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Slim capture progress line with an indeterminate breathing state. */
final class ThinProgress extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int max = 20;
    private int progress;
    private boolean indeterminate;
    private float phase;

    ThinProgress(Context c) {
        super(c);
        track.setColor(T.TRACK);
        bar.setColor(T.ACCENT);
    }

    void setMax(int max) {
        this.max = Math.max(1, max);
        invalidate();
    }

    void setProgress(int value) {
        progress = Math.max(0, Math.min(max, value));
        invalidate();
    }

    void setIndeterminate(boolean value) {
        if (indeterminate != value) {
            indeterminate = value;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float r = h / 2f;
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, r, r, track);

        if (indeterminate) {
            float seg = w * 0.34f;
            float x = (w - seg) * (0.5f + 0.35f * (float) Math.sin(phase));
            rect.set(Math.max(0, x), 0, Math.min(w, Math.max(seg, x + seg)), h);
            canvas.drawRoundRect(rect, r, r, bar);
            phase += 0.05f;
            postInvalidateOnAnimation();
        } else if (progress > 0) {
            rect.set(0, 0, Math.max(h, w * progress / max), h);
            canvas.drawRoundRect(rect, r, r, bar);
        }
    }
}
