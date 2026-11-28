package com.moispano.lite;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * Material 3 surface factory.
 *
 * <p>The rules this encodes are the ones the reference apps share (LocalSend, Mihon, Shizuku,
 * WiFiAnalyzer, Salt Player): a filled plate for anything that needs to separate from the page,
 * no outline, no gradient, no elevation on in-page surfaces, and a tonal container for selection.
 * Hierarchy comes from the fill's tonal step, not from a border or a drop shadow.
 *
 * <p>The liquid-glass skin, its hand-rolled {@code Surface} drawable and the lens factories were
 * removed in 1.5.0. What is left is the M3 half, which had always been the other branch of every
 * method here.
 */
final class Glass {

    private Glass() {
    }

    // ------------------------------------------------------------------ surface

    /**
     * A plate whose radius is clamped to half its own short side.
     *
     * <p>{@code GradientDrawable.setCornerRadius} stores whatever it is given, and the "fully
     * round" sentinel is {@code 999dp}. Clamping against the real bounds at draw time is what
     * makes that sentinel mean "round": without it a pill's corners are drawn from an arc larger
     * than the shape and the result is an octagon with straight cuts.
     */
    private static final class RoundedRect extends GradientDrawable {
        private final float radiusPx;

        RoundedRect(int fill, Context c, float radiusDp) {
            setColor(fill);
            this.radiusPx = T.dpf(c, radiusDp);
        }

        @Override
        public void setBounds(int left, int top, int right, int bottom) {
            super.setBounds(left, top, right, bottom);
            int w = right - left;
            int h = bottom - top;
            if (w > 0 && h > 0) {
                super.setCornerRadius(Math.min(radiusPx, Math.min(w, h) / 2f));
            }
        }
    }

    // ------------------------------------------------------------------ factories

    /** Solid plate. The base every other surface is built from. */
    static Drawable plate(Context c, int fill, float radiusDp, int strokeColor) {
        GradientDrawable d = new RoundedRect(fill, c, radiusDp);
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, T.dp(c, 1)), strokeColor);
        }
        return d;
    }

    /** Standard card / panel surface. */
    static Drawable card(Context c) {
        return card(c, T.R_CARD);
    }

    static Drawable card(Context c, float radiusDp) {
        // Material 3 cards are filled, not outlined - the tonal fill carries the separation.
        return plate(c, T.M_CARD, radiusDp, 0);
    }

    /** Panel for chrome that floats over busy content (nav bar, top bar). */
    static Drawable panel(Context c, float radiusDp) {
        return plate(c, T.M_PANEL, radiusDp, 0);
    }

    /**
     * Accent-tinted card, used for the primary capture card.
     *
     * <p>M3 has no "highlighted card" variant and no outline on filled cards, so this is the
     * primary-container fill: the tint alone distinguishes it. The accent rim it used to carry was
     * a glass-era device and read as an outlined card, which is a different M3 component.
     */
    static Drawable accentCard(Context c) {
        return plate(c, T.M_PRIMARY_CONTAINER, T.R_CARD, 0);
    }

    /** Neutral pill (chips, small buttons). */
    static Drawable pill(Context c) {
        return plate(c, T.M_PILL, T.R_PILL, 0);
    }

    /** Selected chip: the M3 secondary-container wash. */
    static Drawable pillSelected(Context c) {
        return plate(c, T.M_TONAL, T.R_PILL, 0);
    }

    /**
     * Chip fill, at the chip's own radius rather than a pill.
     *
     * <p>{@link #tonalPill} and {@link #pill} paint {@code R_PILL}: correct for buttons, wrong for
     * chips, which are 8dp rectangles. Wiring a chip to the pill fill and only changing the ripple
     * mask leaves the visible plate fully rounded — which is exactly what happened, and why the
     * chips still read as capsules after the "8dp" change.
     */
    static Drawable chipFill(Context c, boolean selected) {
        return plate(c, selected ? T.M_TONAL : 0x00000000, Chip.RADIUS_DP,
                selected ? 0 : T.M_STROKE);
    }

    /** Tonal button plate - what a secondary action sits on. */
    static Drawable tonalPill(Context c) {
        return plate(c, T.M_TONAL, T.R_PILL, 0);
    }

    /** Selected bottom-nav tab: the M3 active indicator. */
    static Drawable navIndicator(Context c) {
        return plate(c, T.NAV_INDICATOR, T.R_ITEM, 0);
    }

    /** Solid brand button: one flat primary fill, no gradient, no stroke. */
    static Drawable accentPill(Context c) {
        return plate(c, T.ACCENT, T.R_PILL, 0);
    }

    /** Destructive / stop state. */
    static Drawable dangerPill(Context c) {
        return plate(c, T.DANGER, T.R_PILL, 0);
    }

    /** Selected-segment thumb, matching the tonal container family. */
    static Drawable liftedThumb(Context c) {
        return pillSelected(c);
    }

    /** Round icon button / shutter. */
    static Drawable circle(Context c, boolean accentGlow) {
        return plate(c, accentGlow ? T.withAlpha(T.ACCENT, 0x1F) : T.M_PILL, T.R_PILL,
                accentGlow ? T.withAlpha(T.ACCENT, 0x66) : 0);
    }

    static Drawable solidCircle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** Plain translucent rounded plate (labels, badges). */
    static Drawable rounded(Context c, int color, float radiusDp) {
        return plate(c, color, radiusDp, 0);
    }

    /** Adds a system ripple on top of any of the surfaces above. */
    static Drawable ripple(Context c, Drawable content, float radiusDp) {
        // Reuse RoundedRect for the mask so the 999dp "Full" sentinel is clamped to the real
        // bounds: a raw GradientDrawable mask with an oversized radius ripples as an octagon.
        Drawable mask = new RoundedRect(0xFFFFFFFF, c, radiusDp);
        // M3 state layer for pressed is 10 % of the content colour (hover 8 %, focus 10 %). The
        // 0x33 (20 %) this used to paint made every tap look like a 5 % lighter surface.
        return new RippleDrawable(ColorStateList.valueOf(stateLayer()), content, mask);
    }

    static Drawable rippleCircle(Context c, Drawable content) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(stateLayer()), content, mask);
    }

    /**
     * 10 % state layer, polarised for the surface: white on dark, black on light. A hard-coded
     * white ripple is invisible on the pale light palette, which is exactly what happened before.
     */
    static int stateLayer() {
        return T.isDark() ? 0x1AFFFFFF : 0x14000000;
    }

    // ------------------------------------------------------------------ elevation

    /**
     * Elevation + rounded outline so the system draws a real, soft shadow.
     *
     * <p>Only chrome that genuinely floats (sheet, nav bar, detached shutter) should use this. M3
     * in-page surfaces sit flat on the surface colour.
     */
    static void elevate(View view, float radiusDp, float elevationDp) {
        final float rp = T.dpf(view.getContext(), radiusDp);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                // Clamp exactly as RoundedRect does. Outline does not clamp an oversized radius
                // either, and the 999dp sentinel would make the shadow's silhouette an octagon:
                // shadow then shows outside corners whose fill is circular.
                int w = v.getWidth();
                int h = v.getHeight();
                outline.setRoundRect(0, 0, w, h, Math.min(rp, Math.min(w, h) / 2f));
            }
        });
        view.setElevation(T.dpf(view.getContext(), elevationDp));
    }

    /** Elevation only, for circular views. */
    static void elevateCircle(View view, float elevationDp) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                int size = Math.min(v.getWidth(), v.getHeight());
                outline.setOval(0, 0, size, size);
            }
        });
        view.setElevation(T.dpf(view.getContext(), elevationDp));
    }
}
