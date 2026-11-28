package com.moispano.lite;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.provider.MediaStore;
import android.os.Environment;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nativesystem.Core;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertTrue;

/**
 * Drives the native DMD engine with a synthetic cylindrical sequence.
 *
 * <p>This verifies the native call chain independently of the camera and gyroscope:
 * init2 -> setLens -> beginStitching -> loadImage -> finishStitching -> genEqui.
 * All calls run on a 1×1 EGL thread, matching the original renderer-thread contract.</p>
 */
@RunWith(AndroidJUnit4.class)
public class DmdEngineInstrumentedTest {
    private static final String TAG = "DmdEngineTest";
    private static final int FRAME_WIDTH = 1920;
    private static final int FRAME_HEIGHT = 1080;
    private static final int FRAME_COUNT = 16;
    private static final int STEP_PX = 400;

    @Test
    public void stitchesSyntheticCylinder() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File engineDir = new File(context.getFilesDir(), "dmd_probe/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(null), "dmd_probe_result.jpg");
        if (output.exists()) {
            assertTrue(output.delete());
        }

        List<byte[]> frames = new ArrayList<>();
        Bitmap scene = makeCylinderScene();
        try {
            for (int i = 0; i < FRAME_COUNT; i++) {
                int x = (i * STEP_PX) % (scene.getWidth() - FRAME_WIDTH);
                Bitmap frame = Bitmap.createBitmap(scene, x, 0, FRAME_WIDTH, FRAME_HEIGHT);
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                frame.compress(Bitmap.CompressFormat.JPEG, 92, jpeg);
                frames.add(jpeg.toByteArray());
                frame.recycle();
            }
        } finally {
            scene.recycle();
        }

        DmdGlContext gl = new DmdGlContext();
        assertTrue("Unable to create EGL context", gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.setLogPath(engineDir.getAbsolutePath());
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();

                int shots = Core.getNBShots();
                Log.i(TAG, "NBShots=" + shots + ", fx=" + Core.getFx()
                        + ", whiteLabel=" + Core.isWhiteLabeled());
                if (shots <= 0) {
                    throw new IllegalStateException("Native engine did not initialize");
                }

                Core.startShooting();
                File preview = new File(engineDir, "preview.jpg");
                Log.i(TAG, "canUseSavePath=" + Core.canUseSavePath());
                if (Core.canUseSavePath()) {
                    Core.setSavePath(preview.getAbsolutePath());
                }
                int beginHeight = Math.max(1024, Math.min(2048, Core.getPanoHeight(false)));
                Core.beginStitching(beginHeight, 360);

                for (int i = 0; i < frames.size(); i++) {
                    byte[] bytes = frames.get(i);
                    double yaw = i * Math.PI * 2.0 / FRAME_COUNT;
                    Core.loadImage(bytes, bytes.length, 0, 0.0, 0.0, yaw, yaw);
                    Log.i(TAG, "loaded frame " + i + ", yaw=" + yaw + ", bytes=" + bytes.length);
                }

                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) {
                throw new AssertionError("DMD GL operation failed", error);
            }
        } finally {
            gl.release();
        }

        assertTrue("DMD did not write an output", output.isFile() && output.length() > 0);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(output.getAbsolutePath(), bounds);
        Log.i(TAG, "DMD output " + bounds.outWidth + "x" + bounds.outHeight
                + ", " + output.length() + " bytes at " + output.getAbsolutePath());
        assertTrue("Unexpected DMD output dimensions", bounds.outWidth >= 1024
                && bounds.outHeight >= 512);
        publishToPictures(context, output);
    }

    /**
     * Re-stitches the exact 20 JPEGs captured by the gimbal run, but replaces the broken
     * rotation-vector yaw with the known 360°/20 step.  This isolates the pose input from the
     * camera and gimbal hardware.
     */
    @Test
    public void stitchesCapturedFramesWithIndexYaw() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File framesDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "panoramas/debug_frames");
        assertTrue("Missing dumped frames at " + framesDir, framesDir.isDirectory());
        File[] candidates = framesDir.listFiles((dir, name) -> name.endsWith(".jpg"));
        assertTrue("No dumped JPEG frames", candidates != null);
        Arrays.sort(candidates, (left, right) -> left.getName().compareTo(right.getName()));
        int count = Math.min(20, candidates.length);
        assertTrue("Need at least 10 frames, found " + count, count >= 10);

        List<byte[]> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            frames.add(readFile(candidates[i]));
        }

        File engineDir = new File(context.getFilesDir(), "dmd_real_test/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_real_index_yaw.jpg");
        if (output.exists()) {
            assertTrue(output.delete());
        }

        DmdGlContext gl = new DmdGlContext();
        assertTrue("Unable to create EGL context", gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();

                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview_real.jpg").getAbsolutePath());
                }
                int beginHeight = Math.max(1024, Math.min(2048, Core.getPanoHeight(false)));
                Core.beginStitching(beginHeight, 360);

                for (int i = 0; i < frames.size(); i++) {
                    byte[] bytes = frames.get(i);
                    double yaw = i * Math.PI * 2.0 / frames.size();
                    Core.loadImage(bytes, bytes.length, 0, 0.0, 0.0, yaw, yaw);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) {
                throw new AssertionError("DMD real-frame stitch failed", error);
            }
        } finally {
            gl.release();
        }

        assertTrue("No output", output.isFile() && output.length() > 0);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(output.getAbsolutePath(), bounds);
        Log.i(TAG, "real frames output " + bounds.outWidth + "x" + bounds.outHeight
                + ", " + output.length() + " bytes at " + output.getAbsolutePath());
        assertTrue(bounds.outWidth > 1024 && bounds.outHeight > 512);
    }

    private static byte[] readFile(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    /**
     * Same real frames, but gives DMD the horizontal field-of-view edges instead of a zero-width
     * center yaw, and rotates the landscape sensor image upright with roll=90°.
     */
    @Test
    public void stitchesCapturedFramesWithFovYaw() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        List<byte[]> frames = loadDumpedFrames(context, 20);
        File engineDir = new File(context.getFilesDir(), "dmd_real_fov/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_real_fov_yaw.jpg");
        if (output.exists()) {
            assertTrue(output.delete());
        }

        double halfFov = Math.toRadians(69.4 / 2.0);
        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview.jpg").getAbsolutePath());
                }
                Core.beginStitching(2048, 360);

                for (int i = 0; i < frames.size(); i++) {
                    byte[] bytes = frames.get(i);
                    double center = i * Math.PI * 2.0 / frames.size();
                    Core.loadImage(bytes, bytes.length, 0, Math.PI / 2.0, 0.0,
                            center - halfFov, center + halfFov);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
        assertTrue(output.isFile() && output.length() > 0);
        Log.i(TAG, "fov output " + output.length() + " bytes at " + output.getAbsolutePath());
    }

    private static List<byte[]> loadDumpedFrames(Context context, int max) throws Exception {
        File framesDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "panoramas/debug_frames");
        assertTrue("Missing dumped frames at " + framesDir, framesDir.isDirectory());
        File[] candidates = framesDir.listFiles((dir, name) -> name.endsWith(".jpg"));
        assertTrue("No dumped JPEG frames", candidates != null);
        Arrays.sort(candidates, (left, right) -> left.getName().compareTo(right.getName()));
        int count = Math.min(max, candidates.length);
        assertTrue("Need at least 10 frames, found " + count, count >= 10);
        List<byte[]> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) frames.add(readFile(candidates[i]));
        return frames;
    }

    /**
     * FOV-edge yaw with the first frame shifted inward by half a FOV so that its left edge lands
     * exactly on 0°.  This removes the isolated clipped first strip seen in the previous run.
     */
    @Test
    public void stitchesCapturedFramesWithShiftedFovYaw() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        List<byte[]> frames = loadDumpedFrames(context, 20);
        File engineDir = new File(context.getFilesDir(), "dmd_real_shift/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_real_shift_yaw.jpg");
        if (output.exists()) assertTrue(output.delete());

        double halfFov = Math.toRadians(69.4 / 2.0);
        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview.jpg").getAbsolutePath());
                }
                Core.beginStitching(2048, 360);
                for (int i = 0; i < frames.size(); i++) {
                    byte[] bytes = frames.get(i);
                    double center = halfFov + i * Math.PI * 2.0 / frames.size();
                    Core.loadImage(bytes, bytes.length, 0, Math.PI / 2.0, 0.0,
                            center - halfFov, center + halfFov);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
        assertTrue(output.isFile() && output.length() > 0);
        Log.i(TAG, "shift output " + output.length() + " bytes at " + output.getAbsolutePath());
    }

    /**
     * Mirrors the original DMD rotator mode: native yaw is advanced by feeding a synthetic
     * gyro vector, then gety1/gety2/getr/getp are used for each real frame.
     */
    @Test
    public void stitchesCapturedFramesWithNativeRotatorPose() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        List<byte[]> frames = loadDumpedFrames(context, 20);
        File engineDir = new File(context.getFilesDir(), "dmd_native_rotator/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_native_rotator.jpg");
        if (output.exists()) assertTrue(output.delete());

        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(true);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview.jpg").getAbsolutePath());
                }
                Core.beginStitching(2048, 360);

                double[] gyro = {0.0, -Math.PI / 10.0, 0.0};
                double[] matrix = {1, 0, 0, 0, 1, 0, 0, 0, 1};
                double[] quat = {0, 0, 0, 1};
                for (int i = 0; i < frames.size(); i++) {
                    if (i > 0) {
                        for (int step = 0; step < 100; step++) {
                            Core.updateGyro(gyro, matrix, quat);
                        }
                    }
                    Core.photoReady(false);
                    double r = Core.getr();
                    double p = Core.getp();
                    double y1 = Core.gety1();
                    double y2 = Core.gety2();
                    Log.i(TAG, "native frame " + i + " r=" + r + " p=" + p
                            + " y1=" + y1 + " y2=" + y2);
                    byte[] bytes = frames.get(i);
                    Core.loadImage(bytes, bytes.length, 0, r, p, y1, y2);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
        assertTrue(output.isFile() && output.length() > 0);
        Log.i(TAG, "native rotator output " + output.length() + " bytes at "
                + output.getAbsolutePath());
    }

    /** Logs the native pose produced by an explicit yaw rotation matrix (no camera). */
    @Test
    public void probesNativePoseFromRotationMatrix() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File engineDir = new File(context.getFilesDir(), "dmd_pose_probe/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                Core.beginStitching(2048, 360);
                double[] zeroGyro = {0, 0, 0};
                for (int i = 0; i <= 20; i++) {
                    double a = i * Math.PI * 2.0 / 20.0;
                    double[] matrix = {Math.cos(a), 0, Math.sin(a),
                            0, 1, 0,
                            -Math.sin(a), 0, Math.cos(a)};
                    double[] quat = {0, Math.sin(a / 2.0), 0, Math.cos(a / 2.0)};
                    Core.updateGyro(zeroGyro, matrix, quat);
                    Core.photoReady(false);
                    Log.i(TAG, "matrix pose i=" + i + " yawDeg=" + Math.toDegrees(a)
                            + " r=" + Core.getr() + " p=" + Core.getp()
                            + " y1=" + Core.gety1() + " y2=" + Core.gety2());
                }
                Core.set();
            }, 120_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
    }

    /** FOV-edge stitch with the captured order rotated by one frame to move the seam. */
    @Test
    public void stitchesCapturedFramesWithRotatedOrder() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        List<byte[]> frames = loadDumpedFrames(context, 20);
        File engineDir = new File(context.getFilesDir(), "dmd_real_rotated/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_real_rotated.jpg");
        if (output.exists()) assertTrue(output.delete());

        double halfFov = Math.toRadians(69.4 / 2.0);
        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview.jpg").getAbsolutePath());
                }
                Core.beginStitching(2048, 360);
                for (int i = 0; i < frames.size(); i++) {
                    int source = (i + 1) % frames.size();
                    byte[] bytes = frames.get(source);
                    double center = halfFov + i * Math.PI * 2.0 / frames.size();
                    Core.loadImage(bytes, bytes.length, 0, Math.PI / 2.0, 0.0,
                            center - halfFov, center + halfFov);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
        assertTrue(output.isFile() && output.length() > 0);
        Log.i(TAG, "rotated output " + output.length() + " bytes");
    }

    /** Portrait capture has a narrower horizontal FOV than the raw landscape sensor. */
    @Test
    public void stitchesCapturedFramesWithPortraitFov() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        List<byte[]> frames = loadDumpedFrames(context, 20);
        File engineDir = new File(context.getFilesDir(), "dmd_real_portrait/engine");
        assertTrue(engineDir.exists() || engineDir.mkdirs());
        File output = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "dmd_real_portrait.jpg");
        if (output.exists()) assertTrue(output.delete());

        double halfFov = Math.toRadians(42.4 / 2.0);
        DmdGlContext gl = new DmdGlContext();
        assertTrue(gl.start());
        try {
            Throwable error = gl.execute(() -> {
                Core.mContext = context;
                Core.circleCallback = null;
                Core.setRotatorMode(false);
                Core.init2(2, engineDir.getAbsolutePath(), true, 0);
                Core.setF35(26.0);
                Core.setIsLandscapeShot(false);
                Core.setLens(0, 0);
                Core.set();
                Core.startShooting();
                if (Core.canUseSavePath()) {
                    Core.setSavePath(new File(engineDir, "preview.jpg").getAbsolutePath());
                }
                Core.beginStitching(2048, 360);
                for (int i = 0; i < frames.size(); i++) {
                    byte[] bytes = frames.get(i);
                    double center = halfFov + i * Math.PI * 2.0 / frames.size();
                    Core.loadImage(bytes, bytes.length, 0, Math.PI / 2.0, 0.0,
                            center - halfFov, center + halfFov);
                }
                Core.finishStitching();
                Core.genEqui(output.getAbsolutePath(), 2048, 0, 0, false, false, true);
                Core.set();
            }, 240_000);
            if (error != null) throw new AssertionError(error);
        } finally {
            gl.release();
        }
        assertTrue(output.isFile() && output.length() > 0);
        Log.i(TAG, "portrait fov output " + output.length() + " bytes");
    }

    private void publishToPictures(Context context, File source) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "moispano_dmd_probe.jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MoisPano");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = context.getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IllegalStateException("无法写入公共图片目录");
        }
        try (OutputStream out = context.getContentResolver().openOutputStream(uri);
             FileInputStream in = new FileInputStream(source)) {
            if (out == null) {
                throw new IllegalStateException("无法打开公共图片输出流");
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
        values.clear();
        values.put(MediaStore.Images.Media.IS_PENDING, 0);
        context.getContentResolver().update(uri, values, null, null);
        Log.i(TAG, "published probe to Pictures/MoisPano via " + uri);
    }

    private Bitmap makeCylinderScene() {
        int width = 8000;
        int height = FRAME_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.rgb(26, 33, 45));
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random random = new Random(20261121L);

        for (int i = 0; i < 520; i++) {
            int x = random.nextInt(width - 100);
            int y = random.nextInt(height - 100);
            int size = 12 + random.nextInt(70);
            paint.setColor(Color.rgb(60 + random.nextInt(196), 60 + random.nextInt(196),
                    60 + random.nextInt(196)));
            if (i % 2 == 0) {
                canvas.drawRect(x, y, x + size, y + size, paint);
            } else {
                canvas.drawCircle(x + size / 2f, y + size / 2f, size / 2f, paint);
            }
            paint.setColor(Color.WHITE);
            paint.setTextSize(14f + random.nextInt(18));
            canvas.drawText(Integer.toString(i), x + 3, y + size + 18, paint);
        }

        paint.setColor(Color.rgb(250, 190, 40));
        paint.setTextSize(58f);
        for (int i = 0; i < 16; i++) {
            int x = 240 + i * 400;
            canvas.drawText("SECTOR " + i, x, 90, paint);
            canvas.drawRect(x, 120, x + 250, 132, paint);
        }
        return bitmap;
    }
}
