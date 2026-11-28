package com.moispano.lite;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Native widget factory. Everything here is a stock android.* view styled with
 * the liquid-glass tokens — no WebView, no Compose, no Material dependency, so
 * it behaves like a normal Android app (system fonts, ripple, TalkBack, RTL).
 */
final class W {

    private W() {
    }

    enum Style {PRIMARY, GLASS, DANGER, GHOST}

    interface OnSegment {
        void onSegment(int index);
    }

    // ------------------------------------------------------------------ text

    static TextView text(Context c, CharSequence value, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(T.regular());
        v.setGravity(Gravity.CENTER_VERTICAL);
        // Body copy wants the ~1.43 line-height ratio of the M3 scale, not the 1.18 the glass-era
        // build used: Chinese is a "medium language height" locale that needs roughly 7 % over the
        // Latin default, so tight leading made every two-line描述 look squashed.
        v.setLineSpacing(0f, T.LH_BODY);
        v.setIncludeFontPadding(false);
        return v;
    }

    static TextView medium(Context c, CharSequence value, float sp, int color) {
        TextView v = text(c, value, sp, color);
        v.setTypeface(T.medium());
        return v;
    }

    static TextView bold(Context c, CharSequence value, float sp, int color) {
        TextView v = text(c, value, sp, color);
        v.setTypeface(T.bold());
        return v;
    }

    static TextView title(Context c, CharSequence value) {
        return bold(c, value, T.TS_TITLE, T.TEXT);
    }

    static TextView display(Context c, CharSequence value) {
        // Headline Medium is weight 400, not 700 - M3 keeps regular tiers at 400 and only Title /
        // Label steps use 500. Bold in Chinese smears the strokes together at this size.
        TextView v = text(c, value, T.TS_DISPLAY, T.TEXT);
        v.setLetterSpacing(0f);
        return v;
    }

    static TextView caption(Context c, CharSequence value) {
        TextView v = medium(c, value, T.TS_CAPTION, T.TEXT_2);
        v.setLetterSpacing(0.02f);
        return v;
    }

    static TextView sectionLabel(Context c, CharSequence value) {
        TextView v = medium(c, value, T.TS_CAPTION, T.TEXT_3);
        v.setLetterSpacing(0.14f);
        v.setAllCaps(false);
        return v;
    }

    // ------------------------------------------------------------------ layout

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static LinearLayout.LayoutParams margin(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    static View spacer(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, T.dp(c, dp)));
        return v;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(T.HAIRLINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, T.dp(c, 0.8f))));
        return v;
    }

    // ------------------------------------------------------------------ surfaces

    /**
     * Card surface: a filled M3 plate with no outline and no shadow.
     *
     * <p>Returns {@code ViewGroup} rather than {@code LinearLayout} because it used to have a
     * second, blurred implementation for the glass skin. Callers only ever {@code addView} into
     * these, so the wider type costs nothing and keeps the call sites unchanged.
     */
    static ViewGroup card(Context c, float paddingDp) {
        return card(c, paddingDp, T.R_CARD);
    }

    static ViewGroup card(Context c, float paddingDp, float radiusDp) {
        LinearLayout card = column(c);
        int p = T.dp(c, paddingDp);
        card.setPadding(p, p, p, p);
        card.setBackground(Glass.card(c, radiusDp));
        return card;
    }

    // ------------------------------------------------------------------ controls

    static ActionButton action(Context c, CharSequence label, Style style) {
        ActionButton v = new ActionButton(c);
        v.setStyle(c, label, style);
        return v;
    }

    static FrameLayout iconButton(Context c, Glyph.Kind kind, int sizeDp, int iconDp,
                                  final Runnable onClick) {
        FrameLayout holder = new FrameLayout(c);
        int size = T.dp(c, sizeDp);
        holder.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        holder.setMinimumWidth(size);
        holder.setMinimumHeight(size);
        holder.setBackground(Glass.rippleCircle(c, Glass.circle(c, false)));
        // Icon buttons sit at elevation Level 0 - flat on the surface. No elevation call.
        Glyph glyph = new Glyph(c, kind, T.TEXT);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(
                T.dp(c, iconDp), T.dp(c, iconDp), Gravity.CENTER);
        holder.addView(glyph, gp);
        holder.setClickable(true);
        holder.setFocusable(true);
        holder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                press(v);
                if (onClick != null) {
                    onClick.run();
                }
            }
        });
        return holder;
    }

    static Chip chip(Context c, CharSequence label, boolean selected, final Runnable onClick) {
        // M3 filter chip: 32dp container, 16dp horizontal padding, Label Large. The 40dp/10dp/13sp
        // it had were a pill-era invention that matched no chip spec value.
        Chip v = new Chip(c, label, T.TS_BODY, 16, 0, Chip.HEIGHT_DP);
        v.restyle(selected);
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                press(view);
                if (onClick != null) {
                    onClick.run();
                }
            }
        });
        return v;
    }

    private static void styleChip(Context c, TextView v, boolean selected) {
        v.setBackground(selected ? Glass.pillSelected(c) : Glass.ripple(c, Glass.pill(c), (int) T.R_PILL));
        v.setTextColor(selected ? T.ON_TONAL : T.TEXT_2);
        v.setTypeface(selected ? T.medium() : T.regular());
    }

    /**
     * Pressed feedback.
     *
     * <p>M3 expresses press as a 10 % state layer (a ripple), not as a size change: the chip spec
     * says outright not to use height or scale variation for the pressed state. The previous
     * implementation shrank the view to 0.955 and bounced back with an overshoot, which is an iOS
     * idiom — and it fought with the ripple that every surface already carries. The method stays
     * because a dozen call sites invoke it; the ripple in {@link Glass#ripple} is the feedback.
     */
    static void press(final View v) {
        // intentionally empty: the ripple is the state layer
    }

    // ------------------------------------------------------------------ segmented

    static final class Segmented extends FrameLayout {
        private final LinearLayout row;
        private final TextView[] chips;
        private int selected;
        private final OnSegment listener;

        Segmented(Context c, String[] labels, int initial, OnSegment listener) {
            super(c);
            this.listener = listener;
            this.selected = Math.max(0, Math.min(labels.length - 1, initial));
            int pad = T.dp(c, 4);

            // M3 segmented button: a 1dp outline track at 40dp height with 12dp leading padding
            // per segment, and the selected segment filled with secondaryContainer.
            setBackground(Glass.plate(c, 0x00000000, T.R_PILL, T.M_STROKE));

            row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(pad, pad, pad, pad);
            addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            chips = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView chip = new TextView(c);
                chip.setText(labels[i]);
                chip.setTextSize(T.TS_BODY);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setMinHeight(T.dp(c, 32));
                // Spec: label medium, min 12dp leading padding, 1dp outline between segments.
                chip.setPadding(T.dp(c, 12), T.dp(c, 6), T.dp(c, 12), T.dp(c, 6));
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        setSelected(index, true);
                    }
                });
                chips[i] = chip;
                row.addView(chip, lp(0, T.dp(c, 32), 1f));
            }
            paint();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
        }

        void setSelected(int index, boolean notify) {
            if (index < 0 || index >= chips.length || index == selected && !notify) {
                return;
            }
            selected = index;
            paint();
            animateSelection();
            if (notify && listener != null) {
                listener.onSegment(index);
            }
        }

        void setSelectedSilently(int index) {
            if (index < 0 || index >= chips.length) {
                return;
            }
            selected = index;
            paint();
        }

        int selectedIndex() {
            return selected;
        }

        private void paint() {
            Context c = getContext();
            for (int i = 0; i < chips.length; i++) {
                TextView chip = chips[i];
                boolean on = i == selected;
                chip.setTypeface(on ? T.medium() : T.regular());
                // M3 segmented button: the selected segment takes the tonal container and the
                // on-container label, the rest stay transparent on the track.
                chip.setTextColor(on ? T.ON_TONAL : T.TEXT_2);
                chip.setBackground(on
                        ? Glass.ripple(c, Glass.tonalPill(c), (int) T.R_PILL)
                        : Glass.ripple(c, null, (int) T.R_PILL));
            }
        }

        private void animateSelection() {
            for (int i = 0; i < chips.length; i++) {
                TextView chip = chips[i];
                if (i == selected) {
                    chip.setScaleX(0.92f);
                    chip.setScaleY(0.92f);
                    chip.animate().scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(new OvershootInterpolator(1.8f)).start();
                }
            }
        }
    }

    // ------------------------------------------------------------------ rows

    static LinearLayout rowItem(Context c, Glyph.Kind icon, CharSequence title,
                                CharSequence subtitle, boolean chevron, final Runnable onClick) {
        LinearLayout row = row(c);
        int padH = T.dp(c, 16);
        row.setPadding(padH, T.dp(c, 10), T.dp(c, 14), T.dp(c, 10));
        row.setMinimumHeight(T.dp(c, 60));
        row.setBackground(Glass.ripple(c, new android.graphics.drawable.ColorDrawable(0x00000000),
                T.R_ITEM));
        if (icon != null) {
            FrameLayout badge = new FrameLayout(c);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(T.dp(c, 36), T.dp(c, 36));
            badge.setLayoutParams(bp);
            badge.setBackground(Glass.circle(c, false));
            badge.addView(new Glyph(c, icon, T.ACCENT),
                    new FrameLayout.LayoutParams(T.dp(c, 19), T.dp(c, 19), Gravity.CENTER));
            row.addView(badge);
            row.addView(spacerH(c, 14));
        }
        LinearLayout texts = column(c);
        TextView t = medium(c, title, T.TS_SECTION, T.TEXT);
        texts.addView(t);
        if (!TextUtils.isEmpty(subtitle)) {
            TextView s = text(c, subtitle, T.TS_CAPTION, T.TEXT_2);
            s.setMaxLines(2);
            s.setPadding(0, T.dp(c, 2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (chevron) {
            row.addView(new Glyph(c, Glyph.Kind.CHEVRON, T.TEXT_3),
                    new LinearLayout.LayoutParams(T.dp(c, 18), T.dp(c, 18)));
        }
        if (onClick != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    press(v);
                    onClick.run();
                }
            });
        }
        return row;
    }

    static View spacerH(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(T.dp(c, dp), 1));
        return v;
    }

    // ------------------------------------------------------------------ empty state

    static LinearLayout empty(Context c, Glyph.Kind icon, CharSequence title, CharSequence subtitle) {
        LinearLayout box = column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, T.dp(c, 46), 0, T.dp(c, 40));
        FrameLayout badge = new FrameLayout(c);
        badge.setLayoutParams(new LinearLayout.LayoutParams(T.dp(c, 76), T.dp(c, 76)));
        badge.setBackground(Glass.rippleCircle(c, Glass.circle(c, false)));
        badge.addView(new Glyph(c, icon, T.TEXT_2),
                new FrameLayout.LayoutParams(T.dp(c, 34), T.dp(c, 34), Gravity.CENTER));
        box.addView(badge);
        TextView t = medium(c, title, 17, T.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, T.dp(c, 16), 0, 0);
        box.addView(t);
        TextView s = text(c, subtitle, T.TS_CAPTION + 1, T.TEXT_2);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, T.dp(c, 6), 0, 0);
        box.addView(s);
        return box;
    }

    static void tint(View view, int color) {
        Drawable bg = view.getBackground();
        if (bg != null) {
            bg.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    static Typeface tabTypeface() {
        return T.medium();
    }
}
