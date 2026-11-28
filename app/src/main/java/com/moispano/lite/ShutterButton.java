package com.moispano.lite;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Round shutter: brand-coloured glass disc with the shutter ring and a short
 * status caption underneath ("12 张" / "连云台").
 */
final class ShutterButton extends FrameLayout {

    private final Glyph ring;
    private final TextView caption;
    private final TextView title;

    ShutterButton(Context c, final Runnable onClick) {
        super(c);
        // Glass skin: the shutter is a control, so it is glass with a shine rather than a solid
        // accent disc glued onto the glass console. Material skin keeps the filled FAB.
        setBackground(Glass.rippleCircle(c,
                Glass.accentPill(c)));
        // FAB-class control: elevation Level 3 (6dp) is where the official table puts a FAB.
        Glass.elevateCircle(this, 6f);

        LinearLayout inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ring = new Glyph(c, Glyph.Kind.SHUTTER, T.ON_ACCENT);
        inner.addView(ring, new LinearLayout.LayoutParams(T.dp(c, 30), T.dp(c, 30)));

        title = new TextView(c);
        title.setText("拍摄");
        title.setTextSize(11f);
        title.setTypeface(T.medium());
        // Full ON_ACCENT, no alpha. ON_ACCENT is already the correct pole for the accent (near-black
        // on a pale accent, white on a dark one); knocking it down to 70% turned "dark on brown" into
        // "brown on brown" and the shutter label disappeared on the Material palette.
        title.setTextColor(T.ON_ACCENT);
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        title.setPadding(0, T.dp(c, 2), 0, 0);
        inner.addView(title);

        caption = new TextView(c);
        caption.setTextSize(11f);
        caption.setTypeface(T.regular());
        caption.setTextColor(T.withAlpha(T.ON_ACCENT, 0xCC));
        caption.setGravity(Gravity.CENTER);
        caption.setIncludeFontPadding(false);
        caption.setMaxLines(1);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        inner.addView(caption);

        setClickable(true);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                if (onClick != null) {
                    onClick.run();
                }
            }
        });
    }

    /** The status text the capture logic pushes in (短状态，如“等待云台连接”). */
    public void setText(CharSequence text) {
        if (caption != null) {
            caption.setText(text);
        }
    }

    CharSequence getText() {
        return caption == null ? "" : caption.getText();
    }

    void setTitle(CharSequence text) {
        if (title != null) {
            title.setText(text);
        }
    }
}
