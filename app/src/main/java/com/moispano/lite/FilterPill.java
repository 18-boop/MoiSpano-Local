package com.moispano.lite;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A collapsed filter: one chip that shows the current choice and a chevron, which reveals the
 * options when tapped.
 *
 * <p>Same geometry as {@link Chip} - 32dp container inside a 48dp target, 8dp corners, 16dp
 * horizontal padding, Label Large - because it sits in the same row position a chip would and the
 * two must line up when one is open and the other is closed.
 *
 * <p>The chevron rotates rather than swapping icons: it is one vector, and animating the rotation is
 * what tells the eye "this opened downward" instead of "the icon changed for some reason".
 */
final class FilterPill extends LinearLayout {

    static final int HEIGHT_DP = 32;

    private final TextView label;
    private final Glyph chevron;
    private boolean open;

    FilterPill(Context c, CharSequence initial) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        setMinimumHeight(T.dp(c, T.TOUCH));
        setPadding(0, 0, 0, 0);

        // Inner plate: the 48dp target is transparent, the visible pill is 32dp - same split as Chip.
        LinearLayout plate = new LinearLayout(c);
        plate.setOrientation(HORIZONTAL);
        plate.setGravity(Gravity.CENTER);
        plate.setPadding(T.dp(c, 16), 0, T.dp(c, 12), 0);
        plate.setBackground(Glass.ripple(c, Glass.chipFill(c, false), Chip.RADIUS_DP));
        addView(plate, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, T.dp(c, HEIGHT_DP)));

        label = new TextView(c);
        label.setText(initial);
        label.setTextSize(T.TS_BODY);
        label.setTextColor(T.TEXT_2);
        label.setTypeface(T.regular());
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        plate.addView(label);

        chevron = new Glyph(c, Glyph.Kind.CHEVRON, T.TEXT_2);
        // The glyph asset points right. A collapsed filter must point *down* - that is what reads
        // as "there is more below" - so the resting rotation is 90, and opening rotates it to -90
        // (pointing up) to say "this came from here and goes back". Leaving it at 0 pointed right,
        // which in a left-to-right row reads as "go to another screen", not "expand here".
        chevron.setRotation(90f);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                T.dp(c, 18), T.dp(c, 18));
        chevronParams.setMargins(T.dp(c, 6), 0, 0, 0);
        plate.addView(chevron, chevronParams);
    }

    void setOpen(boolean open) {
        if (this.open == open) {
            return;
        }
        this.open = open;
        // Resting is 90 (pointing down). Open is -90 (pointing up), so the chevron turns over to
        // say "the options are above this line and come back here when closed".
        chevron.animate().rotation(open ? -90f : 90f).setDuration(140).start();
        // An open filter is a state, not a selected value: it gets the container tint but never the
        // checkmark, because the checkmark belongs to the value the user picked.
        setBackground(Glass.ripple(getContext(), Glass.chipFill(getContext(), open), Chip.RADIUS_DP));
        label.setTextColor(open ? T.ON_TONAL : T.TEXT_2);
        label.setTypeface(open ? T.medium() : T.regular());
    }

    void setText(CharSequence text) {
        label.setText(text);
    }

    void setTextSize(float sp) {
        label.setTextSize(sp);
    }

    void setTypeface(Typeface tf) {
        label.setTypeface(tf);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        label.setAlpha(enabled ? 1f : 0.38f);
        chevron.setAlpha(enabled ? 1f : 0.38f);
    }

    @Override
    public void setBackground(android.graphics.drawable.Drawable background) {
        super.setBackground(background);
    }
}
