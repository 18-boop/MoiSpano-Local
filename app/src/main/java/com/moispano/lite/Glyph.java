package com.moispano.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Icon view backed by Material Symbols Outlined (weight 300).
 * <p>
 * Replaces the previous hand-drawn {@code Path} glyphs. Those were drawn on a 24×24 grid by
 * eyeballing coordinates, and it showed: inconsistent optical weight between shapes, curves that
 * did not sit on the grid, and silhouettes ("GIMBAL", "WAVE", "LINK" standing in for
 * resolution / lens / engine) that nobody could read without a label.
 * <p>
 * Material Symbols are real vector assets from Google's icon set (Apache 2.0), rendered from
 * {@code R.drawable.ic_*}. Keeping the same public surface as before — {@code new Glyph(c, kind,
 * color)} plus {@code color()/kind()/strokeWidthDp()} — means no call site had to change. The
 * stroke-width setter is kept as a no-op because these are filled vectors, not stroked paths; it
 * exists so legacy call sites still compile.
 */
final class Glyph extends View {

    /**
     * Icon vocabulary. Names describe the meaning in this app, not the asset name — several
     * mean something narrower here than their Material label suggests.
     */
    enum Kind {
        HOME, ALBUM, GIMBAL, SETTINGS,
        BACK, ADD, IMPORT, SAVE, SHARE, DELETE, INFO, CHEVRON, CHECK, MORE,
        SHUTTER, CLOSE, RESET, FOLDER, CLOCK, BATTERY, CAMERA, SCAN,
        ARROW_LEFT, ARROW_RIGHT, LINK, LOCK, STAR, WAVE,

        // Added while replacing the drawn glyphs: the old set reused one generic squiggle
        // ("WAVE") for resolution, stitching engine and a loading spinner, which read as three
        // unrelated things sharing a meaningless icon.
        RESOLUTION, ENGINE, STYLE, LOADING, ASPECT, STEP, SPEED, LENS, PANORAMA, IMPORT_FILE, LOG,
        GRID, LIST,
    }

    private Kind kind = Kind.HOME;
    private int color = T.TEXT;
    private Drawable icon;

    Glyph(Context context, Kind kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        int size = T.dp(context, 24);
        setLayoutParams(new android.view.ViewGroup.LayoutParams(size, size));
        setMinimumWidth(size);
        setMinimumHeight(size);
        load(context);
        setWillNotDraw(false);
    }

    /** Resolve the drawable for the current kind and tint it. */
    private void load(Context context) {
        int res = resFor(kind);
        icon = res == 0 ? null : context.getDrawable(res);
        if (icon != null) {
            icon = icon.mutate();
            icon.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        }
        invalidate();
    }

    private static int resFor(Kind kind) {
        switch (kind) {
            case HOME: return R.drawable.ic_home;
            case ALBUM: return R.drawable.ic_photo_library;
            case GIMBAL: return R.drawable.ic_3d_rotation;
            case SETTINGS: return R.drawable.ic_settings;
            case BACK: return R.drawable.ic_arrow_back;
            case ADD: return R.drawable.ic_add;
            case IMPORT:
            case IMPORT_FILE: return R.drawable.ic_file_download;
            case SAVE: return R.drawable.ic_save;
            case SHARE: return R.drawable.ic_share;
            case DELETE: return R.drawable.ic_delete;
            case INFO: return R.drawable.ic_info;
            case CHEVRON: return R.drawable.ic_chevron_right;
            case CHECK: return R.drawable.ic_check;
            case MORE: return R.drawable.ic_more_horiz;
            case SHUTTER: return R.drawable.ic_camera;
            case CLOSE: return R.drawable.ic_close;
            case RESET: return R.drawable.ic_restart_alt;
            case FOLDER: return R.drawable.ic_folder;
            case CLOCK: return R.drawable.ic_schedule;
            case BATTERY: return R.drawable.ic_battery_full;
            case CAMERA: return R.drawable.ic_photo_camera;
            case SCAN: return R.drawable.ic_bluetooth_searching;
            case ARROW_LEFT: return R.drawable.ic_arrow_back;
            case ARROW_RIGHT: return R.drawable.ic_arrow_forward;
            case LINK: return R.drawable.ic_camera_enhance;
            case LOCK: return R.drawable.ic_lock;
            case STAR: return R.drawable.ic_tune;
            case WAVE: return R.drawable.ic_graphic_eq;

            // Semantic ones.
            case RESOLUTION: return R.drawable.ic_high_quality;
            case ENGINE: return R.drawable.ic_hub;
            case STYLE: return R.drawable.ic_palette;
            case LOADING: return R.drawable.ic_progress_activity;
            case ASPECT: return R.drawable.ic_aspect_ratio;
            case STEP: return R.drawable.ic_straighten;
            case SPEED: return R.drawable.ic_speed;
            case LENS: return R.drawable.ic_camera_enhance;
            case PANORAMA: return R.drawable.ic_panorama_photosphere;
            case LOG: return R.drawable.ic_terminal;
            case GRID: return R.drawable.ic_grid_view;
            case LIST: return R.drawable.ic_view_list;
            default: return R.drawable.ic_info;
        }
    }

    Glyph kind(Kind kind) {
        this.kind = kind;
        load(getContext());
        return this;
    }

    Glyph color(int color) {
        this.color = color;
        if (icon != null) {
            icon.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        }
        invalidate();
        return this;
    }

    /**
     * Retained for call sites written against the stroked-glyph implementation. Material Symbols
     * are filled vectors, so there is no stroke to widen; the weight is fixed at the asset level
     * (300). Keeping the method means no page had to be edited for this refactor.
     */
    Glyph strokeWidthDp(float dp) {
        return this;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (icon == null) {
            return;
        }
        // Centre on the shorter edge so a non-square layout does not stretch the icon.
        int size = Math.min(getWidth(), getHeight());
        if (size <= 0) {
            return;
        }
        int left = (getWidth() - size) / 2;
        int top = (getHeight() - size) / 2;
        icon.setBounds(left, top, left + size, top + size);
        icon.draw(canvas);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (icon != null) {
            icon.setVisible(true, false);
        }
    }
}