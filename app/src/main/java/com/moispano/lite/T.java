package com.moispano.lite;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.util.TypedValue;

/**
 * Design tokens - Material 3 with Material You dynamic colour.
 *
 * <p>Colours come from the system's dynamic palette ({@code system_accent1_*},
 * {@code system_neutral1_*}) and follow the device light/dark setting, exactly like LocalSend,
 * Mihon, Shizuku and the other reference apps in {@code 07_参考App截图_Material3}. Below API 31 the
 * same fields fall back to fixed values.
 *
 * <p>The colour fields are deliberately <i>not</i> final: {@link #applyStyle(Context)} re-paints
 * them once per Activity creation, so every existing {@code T.TEXT} / {@code T.BG} reference
 * follows the system (and the wallpaper) without touching the page code.
 *
 * <p>The liquid-glass skin and its second palette were removed in 1.5.0. There is one surface
 * language now, and it is Material 3.
 */
final class T {

    private T() {
    }

    // ---- colour (assigned by applyStyle) -----------------------------------
    static int BG;
    static int BG_SOFT;

    /** Brand accent: dynamic on Material You, teal on glass. */
    static int ACCENT;
    static int ACCENT_DEEP;
    static int ON_ACCENT;
    /** Label on a danger fill. Dark on the red in both appearances - white on this red is ~3:1. */
    static int ON_DANGER = 0xFF3A0508;
    /** Label colour for text sitting on a selected/chip surface (M_TONAL or an accent wash). */
    static int ON_TONAL;

    static int TEXT;
    static int TEXT_2;   // 70 %
    static int TEXT_3;   // 40 %
    /** Nav bar idle icon+label: deliberately more opaque than TEXT_3 so thin 24dp glyphs clear 3:1. */
    static int NAV_IDLE;

    static int WARN;
    static int DANGER;
    static int OK;

    static int HAIRLINE;

    /** Fill of an empty progress/battery track — must invert with the surface mode. */
    static int TRACK;

    /** Active-indicator fill behind a selected nav tab — must read against M_PANEL. */
    static int NAV_INDICATOR;
    /**
     * Selected nav icon colour: M3 {@code onSecondaryContainer}, i.e. the label that sits on the
     * indicator pill — deliberately <i>not</i> the accent. The bar spec separates the icon
     * ({@code onSecondaryContainer}) from the label ({@code secondary}); one token for both was
     * why a selected tab read as flat accent-on-accent.
     */
    static int NAV_ON_INDICATOR;
    /** Selected nav label: M3 {@code secondary}, one step calmer than the icon. */
    static int NAV_SELECTED_LABEL;

    private static boolean dark = true;

    /** M3 plate colours, re-assigned by applyStyle. */
    static int M_CARD;
    static int M_PILL;
    static int M_PANEL;
    static int M_STROKE;
    /** M3 secondary container - the "tonal" fill used for selected pills. */
    static int M_TONAL;
    /** M3 primary container - the hero card's fill. */
    static int M_PRIMARY_CONTAINER;
    /** Label on the primary container. */
    static int ON_PRIMARY_CONTAINER;

    static void applyStyle(Context c) {
        Configuration cfg = c.getResources().getConfiguration();
        dark = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        WARN = 0xFFFFB74D;
        DANGER = 0xFFFF5A5F;

        paintMaterialYou(c);
    }

    /**
     * Material You. Real dynamic colour on API 31+: the same {@code system_accent1/neutral1}
     * resources Material Components' DynamicColors reads, just without pulling the library in.
     */
    private static void paintMaterialYou(Context c) {
        int accent = sys(c, "system_accent1_500", dark ? 0xFF7FD8CD : 0xFF0E9C86);
        int accentDeep = sys(c, "system_accent1_700", dark ? 0xFF3FBFAF : 0xFF0B7F6D);
        int neutral0 = sys(c, "system_neutral1_0", 0xFFFFFFFF);
        int neutral100 = sys(c, "system_neutral1_100", 0xFFE3E2E6);
        int neutral200 = sys(c, "system_neutral1_200", 0xFFC8C7CC);
        int neutral700 = sys(c, "system_neutral1_700", 0xFF47464B);
        int neutral800 = sys(c, "system_neutral1_800", 0xFF2F2F33);
        int neutral900 = sys(c, "system_neutral1_900", 0xFF1B1B1F);
        int neutral1000 = sys(c, "system_neutral1_1000", 0xFF0E0E11);

        ACCENT = accent;
        ACCENT_DEEP = accentDeep;
        // Pick the label colour that actually wins on this fill. The old brightness threshold
        // (luminance > 0.55) put white on a light lavender primary in dark mode, measured around
        // 2:1 - the filled button was unreadable. WCAG contrast decides instead.
        ON_ACCENT = contrast(0xFFFFFFFF, accent) >= contrast(0xFF101014, accent)
                ? 0xFFFFFFFF : 0xFF101014;
        OK = accent;
        // Selected-pill label: on the dark tonal it can stay bright, on the pale light tonal it must
        // darken or the chip reads as one flat wash with no legible text.
        ON_TONAL = dark ? accent : blend(accent, neutral1000, 0.45f);

        if (dark) {
            BG = blend(neutral1000, accent, 0.04f);
            BG_SOFT = neutral900;
            TEXT = blend(neutral100, accent, 0.04f);
            TEXT_2 = withAlpha(TEXT, 0xC7);
            TEXT_3 = withAlpha(TEXT, 0xB0);
            NAV_IDLE = withAlpha(TEXT, 0xC4);
            M_CARD = blend(neutral800, accent, 0.05f);
            M_PILL = blend(neutral700, accent, 0.10f);
            M_PANEL = neutral900;
            M_STROKE = withAlpha(TEXT, 0x1F);
            // Selected chips sit on this, so keep it deep enough that the bright accent still reads.
            M_TONAL = blend(accent, neutral1000, 0.74f);
            M_PRIMARY_CONTAINER = blend(accent, neutral1000, 0.72f);
            ON_PRIMARY_CONTAINER = blend(accent, neutral100, 0.55f);
            HAIRLINE = withAlpha(TEXT, 0x24);
            TRACK = withAlpha(TEXT, 0x26);
            NAV_INDICATOR = blend(accent, neutral800, 0.52f);
            NAV_ON_INDICATOR = blend(accent, neutral100, 0.30f);
            NAV_SELECTED_LABEL = blend(accent, neutral100, 0.55f);
        } else {
            BG = blend(neutral0, accent, 0.04f);
            BG_SOFT = blend(neutral100, accent, 0.03f);
            TEXT = blend(neutral1000, accent, 0.06f);
            TEXT_2 = withAlpha(TEXT, 0xE6);
            TEXT_3 = withAlpha(TEXT, 0xC4);
            NAV_IDLE = withAlpha(TEXT, 0xD8);
            M_CARD = blend(neutral100, accent, 0.06f);
            M_PILL = blend(neutral200, accent, 0.10f);
            M_PANEL = blend(neutral0, accent, 0.02f);
            M_STROKE = withAlpha(TEXT, 0x14);
            // Pale tonal wash: a dark accent label on top clears 4.5:1, a mid-tone one does not.
            M_TONAL = blend(accent, neutral0, 0.86f);
            // A pale primary container with a deep on-container label: the dark accent on the
            // pale wash is what clears 4.5:1, not the accent itself.
            M_PRIMARY_CONTAINER = blend(accent, neutral0, 0.80f);
            ON_PRIMARY_CONTAINER = blend(accent, neutral1000, 0.55f);
            HAIRLINE = withAlpha(TEXT, 0x33);
            // A white track would vanish into the pale surface.
            TRACK = withAlpha(TEXT, 0x22);
            NAV_INDICATOR = blend(accent, neutral0, 0.82f);
            NAV_ON_INDICATOR = blend(accent, neutral1000, 0.45f);
            NAV_SELECTED_LABEL = blend(accent, neutral1000, 0.30f);
        }
    }

    static boolean isDark() {
        return dark;
    }

    /** Dynamic colour lookup by resource name, with a fixed fallback below API 31. */
    private static int sys(Context c, String name, int fallback) {
        try {
            int id = c.getResources().getIdentifier(name, "color", "android");
            if (id == 0) {
                return fallback;
            }
            return c.getColor(id);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Mix {@code overlay} into {@code base} by {@code amount} (0..1) — the M3 "surface tint". */
    static int blend(int base, int overlay, float amount) {
        float a = Math.max(0f, Math.min(1f, amount));
        int br = (base >> 16) & 0xFF, bg = (base >> 8) & 0xFF, bb = base & 0xFF;
        int or = (overlay >> 16) & 0xFF, og = (overlay >> 8) & 0xFF, ob = overlay & 0xFF;
        int r = Math.round(br + (or - br) * a);
        int g = Math.round(bg + (og - bg) * a);
        int b = Math.round(bb + (ob - bb) * a);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    /** WCAG 2.1 relative luminance. */
    private static double relLuminance(int color) {
        double[] ch = new double[3];
        int[] raw = {(color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF};
        for (int i = 0; i < 3; i++) {
            double c = raw[i] / 255.0;
            ch[i] = c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
    }

    /** WCAG 2.1 contrast ratio between two opaque colours. */
    static double contrast(int a, int b) {
        double la = relLuminance(a);
        double lb = relLuminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static float luminance(int color) {
        return (0.299f * ((color >> 16) & 0xFF) + 0.587f * ((color >> 8) & 0xFF)
                + 0.114f * (color & 0xFF)) / 255f;
    }

    // ---- geometry ---------------------------------------------------------
    // Radii come from the M3 ten-step shape scale (shape-system.md): 4 / 8 / 12 / 16 / 20 /
    // 28 / 32 / 48, plus Full. The previous values (22 / 28 / 16) put the card at a number that
    // exists in no scale step - M3 cards are medium, 12dp.
    static final float R_XS = 4f;
    static final float R_SM = 8f;
    static final float R_CARD = 12f;   // medium - M3 card default
    static final float R_ITEM = 16f;   // large - list rows, nested inside a 28 sheet
    static final float R_SHEET = 28f;  // extra large - dialog / sheet
    static final float R_PILL = 999f;  // Full

    // Spacing from the 8dp token scale (spacing.md): 8 / 12 / 16 / 20 / 24 / 32 / 48 / 56.
    static final int PAGE_PAD = 20;
    static final int GAP = 12;
    static final int TOUCH = 48;

    /**
     * True corner radius for a pill of the given height, in dp.
     * <p>
     * {@link #R_PILL} is {@code 999f}, a sentinel meaning "fully round it off". Callers that need
     * a real pixel radius - outline providers, path geometry - must use this instead of the
     * sentinel, because neither {@code Path.addRoundRect} nor {@code Outline.setRoundRect} clamps
     * an oversized radius: they draw an octagon instead of a pill.
     */
    static float pillRadiusFor(float heightDp) {
        return heightDp * 0.5f;
    }

    // ---- type -------------------------------------------------------------
    // M3 baseline type scale (typography.md, 15 steps): 11 / 12 / 14 / 16 / 22 / 24 / 28 / 32 /
    // 36 / 45 / 57. The old 30sp display and 15sp section were not steps at all, and the 11sp
    // nav label is Label Small where the nav bar spec asks for Label Medium (12sp).
    static final float TS_DISPLAY = 28f;  // Headline Medium
    static final float TS_TITLE = 22f;    // Title Large
    static final float TS_SECTION = 16f;  // Title Medium
    static final float TS_BODY = 14f;     // Body Medium
    static final float TS_CAPTION = 12f;  // Body Small
    static final float TS_TAB = 12f;      // Label Medium (nav bar label)

    /**
     * Line-height multipliers, from the official ratios rather than one global number.
     *
     * <p>Titles run ~1.27 (22/28), body and labels ~1.43 (14/20). The single {@code 1.18} the
     * text factory used before was tighter than either, and since Chinese is a "medium language
     * height" locale that needs roughly +7 % over the Latin default, multi-line paragraphs came
     * out visibly cramped.
     */
    static final float LH_DISPLAY = 1.27f;
    static final float LH_BODY = 1.43f;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                c.getResources().getDisplayMetrics());
    }

    static Typeface regular() {
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    static Typeface bold() {
        return Typeface.create("sans-serif", Typeface.BOLD);
    }

    static Typeface mono() {
        return Typeface.create("monospace", Typeface.NORMAL);
    }
}
