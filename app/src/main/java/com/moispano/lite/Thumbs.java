package com.moispano.lite;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small async thumbnail loader with an in-memory LRU. */
final class Thumbs {

    private static final android.util.LruCache<String, Bitmap> CACHE =
            new android.util.LruCache<String, Bitmap>(24 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount() / 1024;
                }
            };

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Thumbs() {
    }

    static Bitmap cached(File file) {
        return CACHE.get(key(file));
    }

    static void load(final File file, final int reqWidth, final int reqHeight,
                     final ImageView target) {
        load(file, reqWidth, reqHeight, target, false);
    }

    /**
     * Loads a thumbnail, optionally discarding empty latitude bands.
     *
     * <p>An equirectangular panorama is always 2:1, but the camera only sweeps a horizontal ring:
     * the top and bottom of that 2:1 canvas are black by construction - about 60% of the rows on a
     * 4:3 capture. Shown whole in a list row, that reads as a fat black frame around a thin strip.
     * The finished file keeps its native 2:1 (360 viewers and exports need it); this only trims the
     * copy that goes on screen.
     *
     * <p>The cut is measured, not assumed: vertical FOV follows the aspect ratio and the lens, so a
     * fixed ratio would be wrong on any other capture setting.
     */
    static void load(final File file, final int reqWidth, final int reqHeight,
                     final ImageView target, final boolean trimBands) {
        final String key = key(file) + (trimBands ? "|trim" : "");
        Bitmap hit = CACHE.get(key);
        if (hit != null) {
            target.setImageBitmap(hit);
            return;
        }
        target.setTag(key);
        target.setImageBitmap(null);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bitmap = decode(file, reqWidth, reqHeight);
                if (bitmap == null) {
                    return;
                }
                if (trimBands) {
                    bitmap = trimEmptyBands(bitmap);
                }
                final Bitmap ready = bitmap;
                CACHE.put(key, ready);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(target.getTag())) {
                            target.setImageBitmap(ready);
                        }
                    }
                });
            }
        });
    }

    /**
     * Cuts the pure-black latitude bands off the top and bottom.
     *
     * <p>A row counts as empty only when essentially every sample on it is black - the pole rows of
     * a real scene are dark but never uniform, and a false positive here would silently crop away
     * picture. Returns the original bitmap when the bands are negligible.
     */
    private static Bitmap trimEmptyBands(Bitmap source) {
        try {
            int width = source.getWidth();
            int height = source.getHeight();
            if (width < 8 || height < 8) {
                return source;
            }
            final int dark = 16;
            int stepX = Math.max(1, width / 64);
            int top = 0;
            int bottom = height - 1;
            while (top < height && isBandRowEmpty(source, top, stepX, dark)) {
                top++;
            }
            while (bottom > top && isBandRowEmpty(source, bottom, stepX, dark)) {
                bottom--;
            }
            int kept = bottom - top + 1;
            // Trim only when it actually changes the shape; a couple of dark rows is noise.
            if (top <= 0 && bottom >= height - 1) {
                return source;
            }
            if (kept < height / 10) {
                return source;
            }
            Bitmap cropped = Bitmap.createBitmap(source, 0, top, width, kept);
            if (cropped != source) {
                source.recycle();
            }
            return cropped;
        } catch (Throwable ignored) {
            return source;
        }
    }

    private static boolean isBandRowEmpty(Bitmap bitmap, int y, int stepX, int dark) {
        int width = bitmap.getWidth();
        int samples = 0;
        int empty = 0;
        for (int x = 0; x < width; x += stepX) {
            int rgb = bitmap.getPixel(x, y);
            int r = (rgb >> 16) & 0xff;
            int g = (rgb >> 8) & 0xff;
            int b = rgb & 0xff;
            if (r <= dark && g <= dark && b <= dark) {
                empty++;
            }
            samples++;
        }
        return samples > 0 && empty >= samples * 19 / 20;
    }

    static Bitmap decode(File file, int reqWidth, int reqHeight) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                while (bounds.outWidth / (sample * 2) >= reqWidth
                        && bounds.outHeight / (sample * 2) >= reqHeight) {
                    sample *= 2;
                }
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String key(File file) {
        return file.getAbsolutePath() + "@" + file.lastModified() + "@" + file.length();
    }

    /**
     * Aspect ratio of a file, or 0 when it cannot be read.
     *
     * <p>Grid cells need the real ratio to size a row to the picture. Guessing one constant for
     * every panorama leaves letterboxing on the odd captures, and bounds-only decoding is cheap
     * enough to do per bound row.
     */
    static float aspectOf(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return 0f;
            }
            return bounds.outWidth / (float) bounds.outHeight;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static final java.util.Map<String, Float> CONTENT_ASPECT =
            new java.util.HashMap<String, Float>();

    /**
     * Aspect ratio of the picture *inside* the empty latitude bands.
     *
     * <p>A list row must be sized to what will actually be drawn. Sizing it to the file's own 2:1
     * while the thumbnail has its black bands trimmed leaves a fat empty strip above and below -
     * exactly the wasted space the trim was meant to remove.
     *
     * <p>Measured on a 160px-wide decode: enough rows to find the band edge, cheap enough to run
     * for every visible row (results are memoised per file).
     */
    static float contentAspectOf(File file) {
        String key = key(file);
        Float cached = CONTENT_ASPECT.get(key);
        if (cached != null) {
            return cached;
        }
        float result = aspectOf(file);
        try {
            Bitmap small = decode(file, 160, 160);
            if (small != null) {
                Bitmap trimmed = trimEmptyBands(small);
                if (trimmed != null && trimmed.getHeight() > 0) {
                    result = trimmed.getWidth() / (float) trimmed.getHeight();
                    if (trimmed != small) {
                        trimmed.recycle();
                    }
                }
            }
        } catch (Throwable ignored) {
            // Keep the file's own ratio: a wrong-but-close row beats a crash.
        }
        CONTENT_ASPECT.put(key, result);
        return result;
    }
}
