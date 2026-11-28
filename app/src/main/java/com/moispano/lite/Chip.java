package com.moispano.lite;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A chip: a Material 3 filter / assist chip.
 *
 * <p><b>Two things about the geometry, both of which were wrong before.</b>
 *
 * <p>First, the surface must span the chip's own slot, not the text. Painting the background on a
 * {@code WRAP_CONTENT} content row means the plate is only as wide as the label — so on a row of
 * evenly weighted chips the plate collapsed to about 15dp wide by 32dp tall, and the 8dp radius got
 * clamped to half the short side. It read as a capsule even though the radius was right: an 8dp
 * corner on a 15x32dp shape <i>is</i> a pill.
 *
 * <p>Second, the plate and the touch target are different sizes. The spec asks for a 32dp container
 * inside a >= 48dp target. So this view is 48dp tall and transparent, and a 32dp plate floats
 * centred inside it. Growing the chip itself to 48dp instead would have made the visible plate
 * 48dp tall, which is not the component.
 *
 * <p>The rest is straight from the spec: 8dp corners, Label Large, 16dp padding, 18dp icons,
 * selection shown by the secondary-container fill <i>and</i> a leading checkmark (colour alone
 * fails accessibility), and a 1dp outlineVariant border when unselected.
 */
final class Chip extends FrameLayout {

    /** M3 chip corner radius: 8dp ("small" on the ten-step shape scale). */
    static final int RADIUS_DP = 8;
    /** Official chip container height - the visible plate. */
    static final int HEIGHT_DP = 32;
    /** Chip icons are 18dp, not 24dp. */
    private static final int ICON_DP = 18;
    /** Icon-to-label gap inside a chip. */
    private static final int ICON_GAP_DP = 8;

    private final FrameLayout plate;
    private final LinearLayout content;
    private final Glyph check;
    private final TextView label;
    private boolean selected;

    Chip(Context c, CharSequence text, float textSp, int hPadDp, int vPadDp, int minHeightDp) {
        super(c);
        setClickable(true);
        setFocusable(true);
        // The touch target is >= 48dp even though the visible plate is HEIGHT_DP tall.
        setMinimumHeight(T.dp(c, T.TOUCH));

        plate = new FrameLayout(c);
        addView(plate, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, T.dp(c, minHeightDp), Gravity.CENTER));

        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(T.dp(c, hPadDp), 0, T.dp(c, hPadDp), 0);
        plate.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        check = new Glyph(c, Glyph.Kind.CHECK, T.ON_TONAL);
        check.setVisibility(View.GONE);
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                T.dp(c, ICON_DP), T.dp(c, ICON_DP));
        checkParams.setMargins(0, 0, T.dp(c, ICON_GAP_DP), 0);
        content.addView(check, checkParams);

        label = new TextView(c);
        label.setText(text);
        label.setTextSize(textSp);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        label.setTextColor(T.TEXT);
        content.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /**
     * Fill the chip for its selection state.
     *
     * <p>Selected = tonal container + checkmark; unselected = transparent + 1dp outline.
     */
    void restyle(boolean selected) {
        Context c = getContext();
        this.selected = selected;
        if (selected) {
            label.setTextColor(T.ON_TONAL);
            label.setTypeface(T.medium());
            check.color(T.ON_TONAL);
            check.setVisibility(View.VISIBLE);
        } else {
            label.setTextColor(T.TEXT_2);
            label.setTypeface(T.regular());
            check.setVisibility(View.GONE);
        }
        plate.setBackground(Glass.ripple(c, Glass.chipFill(c, selected), RADIUS_DP));
    }

    // ------------------------------------------------------------------ label pass-throughs

    void setText(CharSequence text) {
        label.setText(text);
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

    void setGravity(int gravity) {
        label.setGravity(gravity);
    }

    void setSingleLine(boolean single) {
        label.setSingleLine(single);
    }

    /** The chip owns its surface; a background set here belongs to the plate. */
    @Override
    public void setBackground(Drawable background) {
        if (plate == null) {
            super.setBackground(background);
            return;
        }
        plate.setBackground(background);
    }

    /**
     * Call sites still think of a chip as "a labelled box with padding". Horizontal padding goes
     * to the content row; vertical padding is meaningless on a fixed-height chip and is dropped.
     */
    @Override
    public void setPadding(int left, int top, int right, int bottom) {
        if (content != null) {
            content.setPadding(left, 0, right, 0);
        }
        super.setPadding(0, 0, 0, 0);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (label != null) {
            label.setEnabled(enabled);
            label.setAlpha(enabled ? 1f : 0.38f);
        }
    }
}
