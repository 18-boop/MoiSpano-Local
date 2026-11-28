package com.moispano.lite;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class PanoramaStore {
    /** Engine tag written into the filename, so the album can group by engine after the fact. */
    static final String ENGINE_DMD = "dmd";
    static final String ENGINE_CV = "cv";
    static final String ENGINE_UNKNOWN = "";

    private PanoramaStore() {
    }

    static File worksDirectory(Context context) {
        File base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (base == null) {
            base = new File(context.getFilesDir(), "Pictures");
        }
        File directory = new File(base, "panoramas");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("无法创建作品目录");
        }
        return directory;
    }

    static File newOutput(Context context) {
        return new File(worksDirectory(context), "pano_" + timestamp() + ".jpg");
    }

    /**
     * Renames a finished work to carry its engine tag: {@code pano_<time>_dmd.jpg}.
     *
     * <p>The engine is only known after stitching - DMD can fail and fall through to OpenCV - so the
     * tag cannot be part of the name decided up front. Writing it afterwards is what lets the album
     * group by engine without keeping a sidecar index that could drift from the files.
     *
     * <p>Best effort: if the rename fails the work keeps its plain name and simply shows as 未标注,
     * which is exactly how older works behave.
     */
    static File tagEngine(File output, String engineTag) {
        if (output == null || engineTag == null || engineTag.isEmpty() || !output.isFile()) {
            return output;
        }
        String name = output.getName();
        String suffix = "_" + engineTag + ".jpg";
        if (name.endsWith(suffix)) {
            return output;
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0) {
            return output;
        }
        File renamed = new File(output.getParentFile(), name.substring(0, dot) + suffix);
        if (renamed.exists()) {
            return output;
        }
        return output.renameTo(renamed) ? renamed : output;
    }

    /** Engine tag parsed from a work filename, or empty when the name carries none. */
    static String engineTagOf(File file) {
        if (file == null) {
            return ENGINE_UNKNOWN;
        }
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith("_" + ENGINE_DMD + ".jpg")) {
            return ENGINE_DMD;
        }
        if (name.endsWith("_" + ENGINE_CV + ".jpg")) {
            return ENGINE_CV;
        }
        return ENGINE_UNKNOWN;
    }

    /**
     * Debug artefacts, gathered from the two places they actually land.
     *
     * <p>They are not in the works directory: {@code publishResult} writes {@code debug_latest.jpg}
     * next to the finished pano, and {@code dumpFrame} writes per-frame JPEGs into
     * {@code debug_frames/} beside it. Both live under {@code Pictures/panoramas/}, which is why
     * {@link #listWorks} has to filter their names out - they are not panoramas.
     *
     * <p>Newest first, capped: a 20-shot session dumps 20 frames, and an album drawer that lists
     * every frame of every past session is a filesystem browser, not a debug organizer.
     */
    static List<File> listDebugImages(Context context) {
        List<File> all = new ArrayList<>();
        File works = worksDirectory(context);
        File latest = new File(works, "debug_latest.jpg");
        if (latest.isFile()) {
            all.add(latest);
        }
        File framesDirectory = new File(works, "debug_frames");
        File[] frames = framesDirectory.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".jpg") || lower.endsWith(".jpeg");
        });
        if (frames != null) {
            all.addAll(Arrays.asList(frames));
        }
        Collections.sort(all, (left, right) -> Long.compare(right.lastModified(), left.lastModified()));
        return all.size() > DEBUG_LIST_CAP ? new ArrayList<>(all.subList(0, DEBUG_LIST_CAP)) : all;
    }

    private static final int DEBUG_LIST_CAP = 60;

    static File newSessionDirectory(Context context) {
        File base = context.getExternalCacheDir();
        if (base == null) {
            base = context.getCacheDir();
        }
        sweepStaleSessions(base);
        File directory = new File(base, "capture_" + timestamp());
        if (!directory.mkdirs()) {
            throw new IllegalStateException("无法创建拍摄临时目录");
        }
        return directory;
    }

    /** Sessions older than this are leftovers: the engine that owned them is long gone. */
    private static final long SESSION_MAX_AGE_MS = 2L * 60L * 60L * 1000L;

    /**
     * Removes abandoned capture_* directories.  Every engine prepare allocates one, so an app
     * that is opened and closed repeatedly leaves one empty directory per launch behind.  Empty
     * ones go immediately; non-empty ones only once they are clearly abandoned, so a stitch that
     * is still running (or queued behind another) never has its frames pulled out from under it.
     */
    private static void sweepStaleSessions(File base) {
        File[] candidates = base.listFiles((dir, name) -> name.startsWith("capture_"));
        if (candidates == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (File candidate : candidates) {
            if (!candidate.isDirectory()) {
                continue;
            }
            String[] entries = candidate.list();
            boolean empty = entries == null || entries.length == 0;
            if (!empty && now - candidate.lastModified() < SESSION_MAX_AGE_MS) {
                continue;
            }
            if (deleteTree(candidate)) {
                DebugLog.append("QUEUE", "swept stale session " + candidate.getName()
                        + (empty ? " (empty)" : " (aged)"));
            }
        }
    }

    private static boolean deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        return file.delete();
    }

    /** Deletes a capture session directory and everything under it. */
    static void clearSession(File session) {
        if (session != null && session.isDirectory() && deleteTree(session)) {
            DebugLog.append("QUEUE", "cleared session " + session.getName());
        }
    }

    static List<File> listWorks(Context context) {
        File[] files = worksDirectory(context).listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.US);
            if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) {
                return false;
            }
            // Debug artefacts live next to the works (debug_latest.jpg, frame dumps). They are not
            // panoramas and must never show up in the album or the recent strip.
            if (lower.startsWith("debug_") || lower.startsWith("frame_")) {
                return false;
            }
            return true;
        });
        List<File> result = new ArrayList<>();
        if (files != null) {
            result.addAll(Arrays.asList(files));
        }
        java.util.Collections.sort(result, (left, right) -> Long.compare(right.lastModified(), left.lastModified()));
        return result;
    }

    static File importPanorama(Context context, Uri source) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream probe = context.getContentResolver().openInputStream(source);
        if (probe == null) {
            throw new IOException("无法读取所选图片");
        }
        try {
            BitmapFactory.decodeStream(probe, null, bounds);
        } finally {
            probe.close();
        }
        if (bounds.outWidth < 2 || bounds.outHeight < 1) {
            throw new IOException("所选文件不是有效图片");
        }
        double ratio = bounds.outWidth / (double) bounds.outHeight;
        if (bounds.outWidth < 512 || bounds.outHeight < 256 || ratio < 1.2) {
            throw new IOException("请选择宽度至少为高度 1.2 倍的全景或宽幅图片");
        }

        File destination = new File(worksDirectory(context), "import_" + timestamp() + ".jpg");
        InputStream input = context.getContentResolver().openInputStream(source);
        if (input == null) {
            throw new IOException("无法读取所选图片");
        }
        try {
            copy(input, new FileOutputStream(destination));
        } finally {
            input.close();
        }
        return destination;
    }

    static Uri saveToGallery(Context context, File source) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("无法读取成片尺寸");
        }

        File tagged = new File(context.getCacheDir(), "gallery_" + timestamp() + ".jpg");
        if (isSpherical(bounds.outWidth, bounds.outHeight)) {
            PanoramaMetadata.writeGpano(source, tagged, bounds.outWidth, bounds.outHeight);
        } else {
            copy(new FileInputStream(source), new FileOutputStream(tagged));
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, source.getName());
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MoisPano");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    throw new IOException("无法创建相册条目");
                }
                try {
                    OutputStream output = context.getContentResolver().openOutputStream(uri, "w");
                    if (output == null) {
                        throw new IOException("无法写入相册");
                    }
                    copy(new FileInputStream(tagged), output);
                    values.clear();
                    values.put(MediaStore.Images.Media.IS_PENDING, 0);
                    context.getContentResolver().update(uri, values, null, null);
                    return uri;
                } catch (IOException error) {
                    context.getContentResolver().delete(uri, null, null);
                    throw error;
                }
            }

            File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
            File directory = new File(pictures, "MoisPano");
            if (!directory.exists() && !directory.mkdirs()) {
                throw new IOException("无法创建相册目录");
            }
            File destination = new File(directory, source.getName());
            copy(new FileInputStream(tagged), new FileOutputStream(destination));
            final Uri[] scanned = new Uri[1];
            MediaScannerConnection.scanFile(context, new String[]{destination.getAbsolutePath()},
                    new String[]{"image/jpeg"}, (path, uri) -> scanned[0] = uri);
            return scanned[0] != null ? scanned[0] : Uri.fromFile(destination);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tagged.delete();
        }
    }

    private static boolean isSpherical(int width, int height) {
        double ratio = width / (double) height;
        return ratio >= 1.75 && ratio <= 2.25;
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        try {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.flush();
        } finally {
            input.close();
            output.close();
        }
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
    }
}
