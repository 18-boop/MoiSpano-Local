package com.moispano.lite;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Single source of truth for the defaults shared by the capture page and the
 * device/settings pages. Values are stored as plain indexes so the UI can
 * round-trip them without parsing labels.
 */
final class Prefs {

    private static final String NAME = "moispano_ui";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // ---- interface style (0 material / 1 liquid glass) --------------------

    // ---- capture grade (0 fast / 1 balanced / 2 quality) ------------------
    static int preset(Context c) {
        return clamp(sp(c).getInt("preset", 1), 0, 2);
    }

    static void preset(Context c, int value) {
        sp(c).edit().putInt("preset", clamp(value, 0, 2)).apply();
    }

    // ---- gimbal ----------------------------------------------------------
    static int step(Context c) {
        int[] allowed = {5, 10, 12, 18, 30};
        int value = sp(c).getInt("step", 18);
        for (int a : allowed) {
            if (a == value) {
                return value;
            }
        }
        return 18;
    }

    static void step(Context c, int value) {
        sp(c).edit().putInt("step", value).apply();
    }

    static int speed(Context c) {
        int value = sp(c).getInt("speed", GimbalProtocol.SPEED_20S);
        if (value == GimbalProtocol.SPEED_10S || value == GimbalProtocol.SPEED_20S
                || value == GimbalProtocol.SPEED_40S || value == GimbalProtocol.SPEED_60S) {
            return value;
        }
        return GimbalProtocol.SPEED_20S;
    }

    static void speed(Context c, int value) {
        sp(c).edit().putInt("speed", value).apply();
    }

    static boolean manualGimbal(Context c) {
        return sp(c).getBoolean("manual_gimbal", false);
    }

    static void manualGimbal(Context c, boolean value) {
        sp(c).edit().putBoolean("manual_gimbal", value).apply();
    }

    // ---- camera ----------------------------------------------------------
    static int aspect(Context c) {
        return clamp(sp(c).getInt("aspect", 0), 0, 1);
    }

    static void aspect(Context c, int value) {
        sp(c).edit().putInt("aspect", clamp(value, 0, 1)).apply();
    }

    static int resolution(Context c) {
        return clamp(sp(c).getInt("resolution", 0), 0, 1);
    }

    static void resolution(Context c, int value) {
        sp(c).edit().putInt("resolution", clamp(value, 0, 1)).apply();
    }

    static int lens(Context c) {
        return Math.max(0, sp(c).getInt("lens", 0));
    }

    static void lens(Context c, int value) {
        sp(c).edit().putInt("lens", Math.max(0, value)).apply();
    }

    // ---- stitch engine ---------------------------------------------------
    static boolean openCv(Context c) {
        return sp(c).getBoolean("opencv", true);
    }

    static void openCv(Context c, boolean value) {
        sp(c).edit().putBoolean("opencv", value).apply();
    }

    /**
     * OpenCV output tier: 0 = 标准 2048×1024, 1 = 高清 4096×2048, 2 = 超清 6144×3072.
     *
     * <p>Independent of the capture preset: the preset decides how many frames the gimbal
     * takes, this decides how big the canvas is when OpenCV has to do the stitching. The
     * default is the tier every earlier build produced, so upgrading changes nothing until
     * the user asks for more.
     */
    static int cvQuality(Context c) {
        return clamp(sp(c).getInt("cv_quality", 0), 0, 2);
    }

    static void cvQuality(Context c, int value) {
        sp(c).edit().putInt("cv_quality", clamp(value, 0, 2)).apply();
    }

    /**
     * Whether to dump every captured frame to disk.
     *
     * <p>Default off. It used to be unconditional, which silently collected 1,100 frames / 538 MB
     * in {@code debug_frames/} on a normal device - nobody asked for that, and it filled storage
     * with files the app never surfaced. Turning it on is a deliberate debugging act.
     */
    static boolean dumpFrames(Context c) {
        return sp(c).getBoolean("dump_frames", false);
    }

    static void dumpFrames(Context c, boolean value) {
        sp(c).edit().putBoolean("dump_frames", value).apply();
    }

    /**
     * Gallery layout: true = one wide row per panorama, false = the square grid.
     *
     * <p>Kept in prefs rather than in memory because it is a viewing habit, not a per-session
     * choice: a user who switched to the list to browse long strips should not have to switch
     * again on every launch.
     */
    static boolean albumList(Context c) {
        return sp(c).getBoolean("album_list", true);
    }

    static void albumList(Context c, boolean value) {
        sp(c).edit().putBoolean("album_list", value).apply();
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
