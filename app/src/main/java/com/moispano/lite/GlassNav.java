package com.moispano.lite;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bottom navigation - a Material 3 NavigationBar.
 *
 * <p>What that means concretely, and what the reference apps in
 * {@code 07_参考App截图_Material3} all show: icon above label, three or four destinations spread
 * evenly across the full width, the selected destination carrying a pill-shaped active indicator
 * in the secondary container colour, the bar itself a filled surface that runs edge to edge and
 * sits flat (no shadow, no floating capsule).
 *
 * <p>The liquid-glass skin and the floating glass capsule it used were removed in 1.5.0. The
 * previous implementation also had a detached shutter to its right and, later, a library tab bar
 * whose labels came out start-aligned; both are gone, and this is a plain LinearLayout that the
 * platform layouts correctly.
 */
final class GlassNav extends FrameLayout {

    interface Listener {
        void onTab(int index);

        void onShutter();
    }

    static final String[] TABS = {"首页", "作品", "云台", "设置"};
    private static final Glyph.Kind[] ICONS = {
            Glyph.Kind.HOME, Glyph.Kind.ALBUM, Glyph.Kind.GIMBAL, Glyph.Kind.SETTINGS
    };

    /** M3 nav bar height, plus room for the gesture inset the caller adds. */
    private static final int BAR_HEIGHT_DP = 80;
    /**
     * Active indicator, from the official measurements image: 64 x 32dp, not the 56 x 30 the
     * first pass used. The pill wraps the icon only; padding above/below is 12/16dp and the
     * icon-to-label gap is 4dp.
     */
    private static final int INDICATOR_W_DP = 64;
    private static final int INDICATOR_H_DP = 32;

    private final Listener listener;
    private final LinearLayout[] items = new LinearLayout[TABS.length];
    private final Glyph[] icons = new Glyph[TABS.length];
    private final TextView[] labels = new TextView[TABS.length];
    private final View[] indicators = new View[TABS.length];
    private int selected;

    GlassNav(Context c, int initial, Listener listener) {
        super(c);
        this.listener = listener;
        this.selected = Math.max(0, Math.min(TABS.length - 1, initial));
        setWillNotDraw(false);
        setBackgroundColor(T.M_PANEL);

        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        // M3 nav bar padding: 12dp top, 16dp bottom (80 = 12 + 32 indicator + 4 gap + label +
        // 16). The old 8/8 was a guess, not a spec value.
        bar.setPadding(T.dp(c, 12), T.dp(c, 12), T.dp(c, 12), T.dp(c, 16));

        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            items[i] = buildItem(c, index, bar);
        }

        addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, T.dp(c, BAR_HEIGHT_DP), Gravity.BOTTOM));
        // M3 places the navigation bar at elevation Level 2 (3dp) - it is the one always-visible
        // surface that needs to read as above the scrolling content behind it.
        Glass.elevate(this, 0f, 3f);
        paint(false);
    }

    /** One destination: active indicator pill, icon, label. */
    private LinearLayout buildItem(Context c, final int index, LinearLayout bar) {
        LinearLayout item = new LinearLayout(c);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        item.setMinimumHeight(T.dp(c, T.TOUCH));

        // Active indicator: wraps the icon only, as M3 draws it.
        FrameLayout iconHolder = new FrameLayout(c);
        View indicator = new View(c);
        indicator.setBackground(Glass.navIndicator(c));
        indicator.setLayoutParams(new FrameLayout.LayoutParams(
                T.dp(c, INDICATOR_W_DP), T.dp(c, INDICATOR_H_DP), Gravity.CENTER));
        indicators[index] = indicator;

        Glyph icon = new Glyph(c, ICONS[index], T.NAV_IDLE);
        iconHolder.addView(indicator);
        iconHolder.addView(icon, new FrameLayout.LayoutParams(
                T.dp(c, 22), T.dp(c, 22), Gravity.CENTER));
        icons[index] = icon;

        TextView label = new TextView(c);
        label.setText(TABS[index]);
        label.setTextSize(T.TS_TAB);
        label.setTypeface(T.medium());
        label.setTextColor(T.NAV_IDLE);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        label.setPadding(0, T.dp(c, 4), 0, 0);
        labels[index] = label;

        item.addView(iconHolder, new LinearLayout.LayoutParams(
                T.dp(c, INDICATOR_W_DP), T.dp(c, INDICATOR_H_DP)));
        item.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(index, true);
            }
        });

        bar.addView(item, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return item;
    }

    void select(int index, boolean notify) {
        if (index < 0 || index >= TABS.length) {
            return;
        }
        boolean changed = index != selected;
        selected = index;
        paint(true);
        if (changed && notify && listener != null) {
            listener.onTab(index);
        }
    }

    int selectedIndex() {
        return selected;
    }

    private void paint(boolean animate) {
        for (int i = 0; i < items.length; i++) {
            boolean on = i == selected;
            // M3 splits these: the icon on the pill is onSecondaryContainer, the label beside it
            // is secondary. Using one accent token for both flattened the distinction.
            icons[i].color(on ? T.NAV_ON_INDICATOR : T.NAV_IDLE);
            labels[i].setTextColor(on ? T.NAV_SELECTED_LABEL : T.NAV_IDLE);
            labels[i].setTypeface(on ? T.medium() : T.regular());
            // M3 shows the indicator only on the active destination; the pill is the state.
            indicators[i].setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            if (!on) {
                indicators[i].setScaleX(0.6f);
            } else if (animate) {
                indicators[i].setScaleX(0.6f);
                indicators[i].animate().scaleX(1f).setDuration(180)
                        .setInterpolator(new OvershootInterpolator(1.4f)).start();
            } else {
                indicators[i].setScaleX(1f);
            }
        }
    }

    /** Kept for callers; this nav has no shutter. */
    void setShutterEnabled(boolean enabled) {
        // no-op: the detached shutter was removed
    }
}
