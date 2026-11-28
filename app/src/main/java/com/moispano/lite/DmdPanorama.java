package com.moispano.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.util.Log;

import com.nativesystem.Core;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Locale;

/**
 * Thin, headless wrapper around the original Dermandar engine.
 *
 * <p>The engine performs pose-aware stitching.  Camera frames are fed with the orientation
 * values reported by the engine itself, matching the original DMD capture pipeline.</p>
 */
final class DmdPanorama {
    static final class Frame {
        final byte[] jpeg;
        final double roll;
        final double pitch;
        final double yaw1;
        final double yaw2;

        Frame(byte[] jpeg, double roll, double pitch, double yaw1, double yaw2) {
            this.jpeg = jpeg;
            this.roll = roll;
            this.pitch = pitch;
            this.yaw1 = yaw1;
            this.yaw2 = yaw2;
        }
    }

    private static final String TAG = "DmdPanorama";
    private static final int NCC_LEVEL = 2;
    private static final int OUTPUT_HEIGHT = 2048;
    private static final int OUTPUT_MAX_WIDTH = 4096;

    /**
     * Yaw span handed to the engine per frame, in radians.
     *
     * <p>This is a placement hint, not a field of view. The engine lays frames out along the
     * horizontal axis using the *spacing* of the yaw centres it receives, and treats the span
     * between yaw1 and yaw2 as the frame's own width. Measured on this device:
     *
     * <pre>
     *   span 0.5 deg, 20 shots -> canvas 1300 x 45688  (stacked into a vertical strip)
     *   span 6 deg,   36 shots -> canvas 2600 x 1300   (usable band ~11% of output)
     *   span 58 deg,  36 shots -> canvas 2600 x 1300   (usable band ~10.4% of output)
     * </pre>
     *
     * A span far below the shot spacing leaves the sweep unconsumed and the engine keeps
     * extending the canvas. The right value is the shot spacing itself - i.e. 360/shots - so
     * consecutive frames tile the circle exactly once.
     */
    private static final double PLACEMENT_SPAN = 0.31416;  // 18 deg = real shot spacing
    /**
     * A/B switch used while calibrating: when true each frame is placed by the engine's own
     * integrator (Core.gety1/gety2, which advances only ~5 deg over a whole turn on this device)
     * instead of the sensor heading.  v1.3.3 shipped that way and produced a 62.7 deg vertical
     * field versus 46.1 deg here - the difference comes from the engine having to magnify 20
     * frames squeezed into a few degrees in order to cover the circle, not from any parameter.
     */
    private volatile double forceF35;
    private static final int DEFAULT_SHOTS = 12;
    /**
     * Camera2 writes landscape pixels and marks the portrait rotation in EXIF, which DMD never
     * reads, so the frame must be told it is rotated a quarter turn.  -pi/2 is the value v1.8.4
     * shipped: with it the engine returned 4096x2048 in ~1.1 s; with 0.0 (an experiment) every
     * stitch collapsed to 1300x9591.
     */
    private static final double JPEG_ROLL_OFFSET = -1.5707963267948966;

    private final Context context;
    private final File sessionDirectory;
    private final File output;
    private final Camera2Controller camera;
    private final Object lock = new Object();
    private final DmdGlContext gl = new DmdGlContext();

    private volatile boolean ready;
    private volatile boolean started;
    private volatile boolean stitching;
    private volatile String lastError = "";
    private int recommendedShots = DEFAULT_SHOTS;
    private int beginHeight = 1024;
    private int outputHeight = OUTPUT_HEIGHT;
    private int shotIndex;
    private long gyroUpdates;
    private boolean hasPose;
    private boolean hasSensorYaw;
    private double sensorYaw;
    private boolean hasFirstYaw;
    private double firstYaw;
    private double lastRoll;
    private double lastPitch;
    private double lastYaw1;
    private double lastYaw2;

    DmdPanorama(Context context, File sessionDirectory, File output, Camera2Controller camera,
                int outputHeight) {
        this.context = context.getApplicationContext();
        this.sessionDirectory = sessionDirectory;
        this.output = output;
        this.camera = camera;
        this.outputHeight = Math.max(512, Math.min(4096, outputHeight));
    }

    boolean initialize() {
        synchronized (lock) {
            try {
                File engineDirectory = new File(context.getFilesDir(),
                        "dmd_" + sessionDirectory.getName());
                if (!engineDirectory.exists() && !engineDirectory.mkdirs()) {
                    throw new IllegalStateException("无法创建 DMD 引擎目录");
                }

                Core.mContext = context;
                Core.circleCallback = null;
                if (!gl.start()) {
                    throw new IllegalStateException("无法创建 DMD OpenGL 上下文");
                }

                Throwable error = gl.execute(() -> {
                    Core.setRotatorMode(false);
                    Core.init2(NCC_LEVEL, engineDirectory.getAbsolutePath(), true,
                            camera.getAspectType());
                    Core.setF35(camera.getFocalLength35());
                    Core.setIsLandscapeShot(false);
                    // setLens must stay.  Dropping it to "match the vendor" (DMD_Capture$16 has no
                    // setLens between setF35 and set) removed the per-aspect lens model and made
                    // every stitch afterwards fail or collapse: with it, v1.8.4 produced
                    // 4096x2048 in 1.1 s; without it the canvas came back 1300x9591.
                    Core.setLens(0, camera.getAspectType());
                    Core.set();

                    int shots = Core.getNBShots();
                    if (shots <= 0) {
                        throw new IllegalStateException("DMD 未返回有效拍摄张数");
                    }
                    recommendedShots = Math.max(6, Math.min(30, shots));
                    int nativeHeight = Core.getPanoHeight(false);
                    // Reproduce the vendor clamp from Globals.getPanoHeight(): with IS_HD/IS_HD2
                    // both false it returns min(native, 512).  beginHeight is the height of the
                    // stitcher's working canvas; handing it the raw 1300 makes every frame cover a
                    // thinner slice of it, which showed up as a usable latitude band of only ~11%
                    // of the sphere.  The final genEqui still writes OUTPUT_HEIGHT, so the sphere
                    // is resampled up, not limited by this.
                    int stitchedHeight = nativeHeight > 0 ? nativeHeight : outputHeight;
                    beginHeight = Math.max(512, Math.min(outputHeight, stitchedHeight));
                    // fx is the engine's own per-frame step.  Logging it (and each lens's max
                    // field of view) is what tells us whether setF35 actually reached the
                    // lens model: fx=0 means the engine never learned any field of view, so it
                    // falls back to whatever yaw span we hand it per frame.
                    StringBuilder lensProbe = new StringBuilder();
                    for (int lens = 0; lens < 4; lens++) {
                        int fov = 0;
                        try {
                            fov = Core.getMaxFovX(lens);
                        } catch (Throwable ignored) {
                            fov = -1;
                        }
                        lensProbe.append(" lens").append(lens).append("=").append(fov);
                    }
                    Log.i(TAG, "DMD ready, shots=" + recommendedShots + ", beginHeight="
                            + beginHeight + ", outputHeight=" + outputHeight
                            + ", fx=" + Core.getFx() + ", fovX:" + lensProbe
                            + ", f35=" + camera.getFocalLength35()
                            + ", aspectType=" + camera.getAspectType()
                            + ", whiteLabel=" + Core.isWhiteLabeled());
                }, 45_000);
                if (error != null) {
                    throw error;
                }
                ready = true;
                return true;
            } catch (Throwable error) {
                lastError = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                Log.e(TAG, "DMD initialization failed; using OpenCV fallback", error);
                ready = false;
                return false;
            }
        }
    }

    boolean isReady() {
        return ready;
    }

    /** Calibration only: override the 35mm-equivalent focal length handed to the engine. */
    void setForceF35(double value) {
        forceF35 = value;
        DebugLog.append("DMD", "forceF35=" + value);
    }

    int getRecommendedShots() {
        return recommendedShots;
    }

    String getLastError() {
        return lastError;
    }

    /** Last pose actually handed to loadImage, or null before the first frame. */
    double[] getLastPose() {
        synchronized (lock) {
            if (!hasPose) {
                return null;
            }
            return new double[]{lastRoll, lastPitch, lastYaw1, lastYaw2};
        }
    }

    long getGyroUpdates() {
        synchronized (lock) {
            return gyroUpdates;
        }
    }

    int getShotIndex() {
        synchronized (lock) {
            return shotIndex;
        }
    }

    boolean start() {
        synchronized (lock) {
            if (!ready || started || stitching) {
                return false;
            }
            try {
                boolean[] success = new boolean[1];
                shotIndex = 0;
                gyroUpdates = 0;
                hasPose = false;
                hasSensorYaw = false;
                sensorYaw = 0.0;
                hasFirstYaw = false;
                firstYaw = 0.0;
                Throwable glError = gl.execute(() -> {
                    Core.startShooting();
                    File preview = new File(sessionDirectory, "dmd_preview.jpg");
                    boolean savePath = Core.canUseSavePath();
                    Log.i(TAG, "DMD canUseSavePath=" + savePath);
                    if (savePath) {
                        Core.setSavePath(preview.getAbsolutePath());
                    }
                    Core.beginStitching(beginHeight, 360);
                    Log.i(TAG, "beginStitching fx=" + Core.getFx() + "°");
                    success[0] = true;
                }, 30_000);
                if (glError != null) {
                    throw glError;
                }
                started = success[0];
                return started;
            } catch (Throwable error) {
                started = false;
                lastError = messageOf(error);
                Log.e(TAG, "Unable to start DMD capture", error);
                return false;
            }
        }
    }

    /** Feeds the real sensor pose straight into DMD's shooting state machine. */
    void updateGyro(double[] gyroscope, double[] rotationMatrix, double[] quaternion,
                    double continuousYaw) {
        if (!ready || stitching || gyroscope == null || gyroscope.length < 3
                || rotationMatrix == null || rotationMatrix.length != 9
                || quaternion == null || quaternion.length < 4) {
            return;
        }
        synchronized (lock) {
            if (!ready || stitching) {
                return;
            }
            // SensorBridge already transposed the row-major Android matrix into the
            // column-major layout the native engine expects.  Never transpose it again.
            Core.updateGyro(gyroscope, rotationMatrix, quaternion);
            gyroUpdates++;
            sensorYaw = continuousYaw;
            hasSensorYaw = true;
            if ((gyroUpdates % 200L) == 0L) {
                DebugLog.append("DMD", String.format(Locale.US,
                        "gyro stream %d r=%.4f p=%.4f y1=%.4f y2=%.4f sensorYaw=%.4f",
                        gyroUpdates, Core.getr(), Core.getp(), Core.gety1(), Core.gety2(),
                        sensorYaw));
            }
        }
    }

    void updateCompass(double[] acceleration, double[] magnetic) {
        if (!ready || stitching || acceleration == null || acceleration.length < 3
                || magnetic == null || magnetic.length < 3) {
            return;
        }
        synchronized (lock) {
            if (!ready || stitching) {
                return;
            }
            Core.updateCompass(acceleration, magnetic, 1.0);
        }
    }

    /** Registers the shot before the shutter, like the original pre-shutter call. */
    void beforeCapture() {
        synchronized (lock) {
            if (!ready || !started || stitching) {
                return;
            }
            boolean canTake = Core.canTakePhoto();
            Core.takingPhoto();
            DebugLog.append("DMD", "takingPhoto shot=" + (shotIndex + 1)
                    + " canTakeBefore=" + canTake);
        }
    }

    /**
     * Computes the frame pose with the engine itself.  {@code photoReady} snapshots the
     * current sensor pose into the native getters, so loadImage receives exactly the
     * orientation of this frame instead of a gimbal-step estimate.
     */
    Frame onJpeg(byte[] jpeg) {
        synchronized (lock) {
            if (!ready || !started || stitching) {
                return null;
            }
            Core.readExposure(jpeg);
            Core.photoReady(false);
            double roll = Core.getr() + JPEG_ROLL_OFFSET;
            double pitch = Core.getp();
            double nativeYaw1 = Core.gety1();
            double nativeYaw2 = Core.gety2();
            // yaw1/yaw2 per frame.  v1.8.4 shape: the heading centre comes from the sensor so
            // frames follow the gimbal, and the frame *width* is the engine's own native span
            // (0.10472 rad = 6 deg) taken from Core.gety1()/gety2() - not the lens field of view.
            //
            // Measured on this device (20 shots, 16:9):
            //   span 0.5 deg  -> canvas 1300 x 45688, stacked into a vertical strip
            //   span 6 deg    -> 4096 x 2048, usable band ~26% (v1.8.4 baseline)
            //   span 57.8 deg -> 4096 x 2048, usable band ~12%
            // So the native span is the only value the engine both tiles and keeps the vertical
            // extent for.
            double yaw1;
            double yaw2;
            double nativeSpan = nativeYaw2 - nativeYaw1;
            if (nativeSpan <= 0.0) {
                nativeSpan = 0.10472;
            }
            // v1.3.3 shape: the engine's own integrator supplies both ends of the span.
            // Overriding the centre with the sensor heading left the engine's internal state
            // inconsistent with the pose it was handed, and its reported native span drifted
            // between 5.000 deg and 6.000 deg, which moved the vertical field by ~17 deg.
            yaw1 = nativeYaw1;
            yaw2 = nativeYaw2;
            if (!hasFirstYaw) {
                firstYaw = yaw1;
                hasFirstYaw = true;
            }
            shotIndex++;
            lastRoll = roll;
            lastPitch = pitch;
            lastYaw1 = yaw1;
            lastYaw2 = yaw2;
            hasPose = true;
        DebugLog.append("DMD", "frame " + shotIndex + " pose r=" + roll + " p=" + pitch
                + " y1=" + yaw1 + " y2=" + yaw2
                + " span=" + Math.toDegrees(yaw2 - yaw1)
                + " nativeYaw=" + nativeYaw1 + "/" + nativeYaw2
                + " sensorYaw=" + sensorYaw);
            if (Double.isNaN(roll) || Double.isNaN(pitch)
                    || Double.isNaN(yaw1) || Double.isNaN(yaw2)) {
                Log.w(TAG, "native pose contains NaN for frame " + shotIndex);
            }
            return new Frame(jpeg, roll, pitch, yaw1, yaw2);
        }
    }

    boolean stitch(List<Frame> frames) {        synchronized (lock) {
            if (!ready || stitching || frames.size() < 3) {
                return false;
            }
            started = false;
            stitching = true;
            try {
                Log.i(TAG, "DMD stitching " + frames.size() + " frames");
                if (output.exists() && !output.delete()) {
                    throw new IllegalStateException("无法覆盖旧的全景图");
                }
                Throwable glError = gl.execute(() -> {
                    for (Frame frame : frames) {
                        Core.loadImage(frame.jpeg, frame.jpeg.length, 0,
                                frame.roll, frame.pitch, frame.yaw1, frame.yaw2);
                    }
                    Core.finishStitching();
                    Core.genEqui(output.getAbsolutePath(), outputHeight, 0, OUTPUT_MAX_WIDTH,
                            false, false, true);
                    Core.set();
                }, 240_000);
                if (glError != null) {
                    throw glError;
                }
                if (!output.isFile() || output.length() == 0) {
                    throw new IllegalStateException("DMD 没有生成有效图片");
                }
                return normalizeOutput();
            } catch (Throwable error) {
                lastError = messageOf(error);
                Log.e(TAG, "DMD stitching failed", error);
                return false;
            } finally {
                stitching = false;
            }
        }
    }

    private boolean normalizeOutput() {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(output.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            lastError = "DMD 输出不是有效 JPEG";
            return false;
        }
        double ratio = bounds.outWidth / (double) bounds.outHeight;
        if (ratio >= 1.6 && ratio <= 2.4) {
            return true;
        }
        double inverse = bounds.outHeight / (double) bounds.outWidth;
        if (inverse < 1.6 || inverse > 2.4) {
            lastError = "DMD 输出比例异常：" + bounds.outWidth + "×" + bounds.outHeight;
            return false;
        }

        Bitmap source = BitmapFactory.decodeFile(output.getAbsolutePath());
        if (source == null) {
            lastError = "DMD 输出解码失败";
            return false;
        }
        Bitmap rotated = null;
        try {
            Matrix matrix = new Matrix();
            matrix.postRotate(90f);
            rotated = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(),
                    matrix, true);
            try (FileOutputStream stream = new FileOutputStream(output)) {
                if (!rotated.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    lastError = "DMD 输出旋转后写入失败";
                    return false;
                }
            }
            return true;
        } catch (Throwable error) {
            lastError = messageOf(error);
            Log.e(TAG, "Unable to normalize DMD output", error);
            return false;
        } finally {
            if (rotated != null && rotated != source) {
                rotated.recycle();
            }
            source.recycle();
        }
    }

    void cancel() {
        synchronized (lock) {
            started = false;
            shotIndex = 0;
        }
    }

    void release() {
        synchronized (lock) {
            started = false;
            ready = false;
        }
        gl.release();
    }

    private static String messageOf(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
