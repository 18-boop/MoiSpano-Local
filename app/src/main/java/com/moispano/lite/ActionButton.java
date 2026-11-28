package com.moispano.lite;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Action button - a Material 3 filled / tonal / text button.
 *
 * <p>Material 3 buttons are filled plates with a fully rounded end, no border and no shadow:
 * the fill carries the hierarchy, exactly like LocalSend's segmented control or Mihon's dialog
 * actions. Primary actions use the accent fill, secondary ones the tonal container, ghost ones
 * the accent label on nothing at all.
 *
 * <p>This used to be a {@code LiquidGlassButton} subclass. The liquid-glass skin is gone in
 * 1.5.0, and with it the material juggling this class needed: a glass widget had to be told the
 * backdrop, the veil, the bevel and the refraction band, and every one of those was a chance for
 * the surface to come out grey. A filled plate has none of that failure mode.
 */
final class ActionButton extends LinearLayout {

    private final TextView label;
    private W.Style style = W.Style.PRIMARY;

    ActionButton(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        setMinimumHeight(T.dp(c, T.TOUCH));

        label = new TextView(c);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setIncludeFontPadding(false);
        label.setTypeface(T.medium());
        addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
    }

    void setStyle(Context c, CharSequence text, W.Style style) {
        this.style = style;
        label.setText(text);
        // Label Large: 14sp / 500. The button spec's padding is 24dp horizontal on the Small
        // size; the 22dp/15sp pair here matched no step in either scale.
        label.setTextSize(T.TS_BODY);
        setPadding(T.dp(c, 24), T.dp(c, 10), T.dp(c, 24), T.dp(c, 10));
        setMinimumHeight(T.dp(c, 40));

        // M3 button: fully rounded ends, a filled plate, no stroke, no elevation. The label is
        // tinted for the fill it sits on so every style clears 4.5:1.
        switch (style) {
            case PRIMARY:
                label.setTextColor(T.ON_ACCENT);
                setBackground(Glass.ripple(c, Glass.accentPill(c), (int) T.R_PILL));
                break;
            case DANGER:
                label.setTextColor(T.ON_DANGER);
                setBackground(Glass.ripple(c, Glass.dangerPill(c), (int) T.R_PILL));
                break;
            case GHOST:
                label.setTextColor(T.ACCENT);
                setBackground(Glass.ripple(c, null, (int) T.R_PILL));
                break;
            default:
                // Tonal: the secondary-container wash with the on-container label. This is the
                // M3 "filled tonal button" and it is what LocalSend uses for its secondary action.
                label.setTextColor(T.ON_TONAL);
                setBackground(Glass.ripple(c, Glass.tonalPill(c), (int) T.R_PILL));
                break;
        }
    }

    W.Style style() {
        return style;
    }

    // ------------------------------------------------------------------ label pass-throughs
    // Call sites still treat this as a text-ish widget, as the previous implementation did.

    void setText(int resId) {
        label.setText(getContext().getString(resId));
    }

    void setText(CharSequence text) {
        label.setText(text);
    }

    CharSequence getText() {
        return label.getText();
    }

    void setTextColor(int color) {
        label.setTextColor(color);
    }

    void setTextSize(float sp) {
        label.setTextSize(sp);
    }

    void setTypeface(Typeface tf) {
        label.setTypeface(tf);
    }

    /** Layout gravity of the whole button - LinearLayout's own, not forwarded to the label. */

    /** Centred label; padding belongs to the button so the ripple covers the whole plate. */
    @Override
    public void setPadding(int left, int top, int right, int bottom) {
        super.setPadding(left, top, right, bottom);
    }

    @Override
    public void setBackground(Drawable background) {
        super.setBackground(background);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        label.setAlpha(enabled ? 1f : 0.38f);
    }
}
