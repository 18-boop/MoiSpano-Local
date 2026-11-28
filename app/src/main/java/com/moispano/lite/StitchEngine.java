package com.moispano.lite;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.util.Log;

import org.opencv.android.OpenCVLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Capture guidance with a native Dermandar engine and an OpenCV fallback. */
final class StitchEngine {
    interface Listener {
        void onEngineReady(String engineName, int shots, int stepDegrees);
        void onCaptureStarted();
        void onProgress(int acceptedFrames, double coverage, boolean vertical);
        void onFrameAccepted(int count, int target);
        void onComplete(File output);
        void onError(String message);
    }

    private static final String TAG = "StitchEngine";
    private static final int FALLBACK_SHOTS = 20;

    private final Listener listener;
    private final File output;
    private final Context context;
    private final DmdPanorama dmd;
    private final boolean preferDmd;
    private final List<DmdPanorama.Frame> frames = new CopyOnWriteArrayList<>();
    private final ExecutorService stitchExecutor = Executors.newSingleThreadExecutor();

    private volatile boolean initialized;
    private volatile boolean capturing;
    private volatile boolean stitching;
    private volatile boolean closed;
    private volatile boolean noClosingFrame;
    private volatile boolean pendingRelease;
    private volatile boolean detached;
    private volatile boolean frameInFlight;
    private volatile boolean dmdActive;
    private volatile String engineName = "OpenCV 姿态";
    private volatile int recommendedShots = FALLBACK_SHOTS;
    private volatile double lastSensorYaw;
    private volatile boolean hasSensorYaw;
    private final double horizontalFovDegrees;
    private volatile OpenCvPanorama.Quality cvQuality;
    private final File sessionDirectory;

    StitchEngine(Context context, File sessionDirectory, File output, Camera2Controller camera,
                 boolean preferDmd, int outputHeight, Listener listener) {
        this(context, sessionDirectory, output, camera, preferDmd, outputHeight, listener,
                OpenCvPanorama.DEFAULT_QUALITY);
    }

    StitchEngine(Context context, File sessionDirectory, File output, Camera2Controller camera,
                 boolean preferDmd, int outputHeight, Listener listener,
                 OpenCvPanorama.Quality cvQuality) {
        this.listener = listener;
        this.cvQuality = cvQuality != null ? cvQuality : OpenCvPanorama.DEFAULT_QUALITY;
        this.output = output;
        this.sessionDirectory = sessionDirectory;
        this.context = context;
        this.preferDmd = preferDmd;
        this.horizontalFovDegrees = camera != null ? camera.getHorizontalFovDegrees() : 60.0;
        if (!OpenCVLoader.initDebug()) {
            throw new IllegalStateException("OpenCV 原生库加载失败");
        }
        dmd = new DmdPanorama(context, sessionDirectory, output, camera, outputHeight);
        stitchExecutor.execute(this::initializeEngine);
    }

    private void initializeEngine() {
        boolean nativeReady = false;
        if (preferDmd) {
            try {
                nativeReady = dmd.initialize();
            } catch (Throwable error) {
                Log.e(TAG, "DMD initialization threw", error);
            }
        }

        if (nativeReady) {
            dmdActive = true;
            engineName = "DMD 原生引擎";
            recommendedShots = dmd.getRecommendedShots();
            Log.i(TAG, "Using DMD engine with " + recommendedShots + " recommended shots");
            DebugLog.append("DMD", "engine ready, shots=" + recommendedShots
                    + " step=" + getStepDegrees() + "°");
        } else {
            dmdActive = false;
            engineName = "OpenCV 姿态";
            recommendedShots = FALLBACK_SHOTS;
            Log.i(TAG, preferDmd ? "Using OpenCV fallback: " + dmd.getLastError()
                    : "OpenCV selected by user");
            DebugLog.append("DMD", preferDmd
                    ? "fallback to OpenCV: " + dmd.getLastError()
                    : "OpenCV selected by user");
        }
        recommendedShots = Math.max(6, Math.min(30, recommendedShots));
        initialized = true;
        if (!closed) {
            listener.onEngineReady(engineName, recommendedShots, getStepDegrees());
        }
    }

    /**
     * Keeps capture density in sync with the gimbal step.  This no longer touches DMD's
     * pose: frames are placed solely from the phone sensors.
     */
    void setCapturePlan(int stepDegrees) {
        int requested = Math.max(3, Math.min(72, (int) Math.round(360.0 / Math.max(1, stepDegrees))));
        recommendedShots = requested;
        DebugLog.append("SEQ", "capture plan step=" + stepDegrees + "° shots=" + requested
                + " exact=" + String.format(Locale.US, "%.3f", 360.0 / requested) + "°");
    }

    void updateGyro(double[] gyro, double[] rotationMatrix, double[] quaternion,
                    double continuousYaw) {
        if (!initialized || closed || stitching || rotationMatrix == null || rotationMatrix.length != 9) {
            return;
        }
        lastSensorYaw = continuousYaw;
        hasSensorYaw = true;
        if (dmdActive) {
            dmd.updateGyro(gyro, rotationMatrix, quaternion, continuousYaw);
        }
    }

    /** Test hook: feeds a synthetic yaw when no sensor bridge is attached. */
    void debugSetYawRadians(double radians) {
        lastSensorYaw = radians;
        hasSensorYaw = true;
    }

    double getSensorYawDegrees() {
        if (!hasSensorYaw) {
            return Double.NaN;
        }
        double degrees = Math.toDegrees(lastSensorYaw) % 360.0;
        return degrees < 0.0 ? degrees + 360.0 : degrees;
    }

    void updateCompass(double[] acceleration, double[] magnetic) {
        if (!initialized || closed || stitching) {
            return;
        }
        if (dmdActive) {
            dmd.updateCompass(acceleration, magnetic);
        }
    }

    void markPhotoInFlight() {
        if (dmdActive) {
            dmd.beforeCapture();
        }
        frameInFlight = true;
    }

    void onJpeg(byte[] jpeg) {
        if (!capturing || closed || stitching) {
            frameInFlight = false;
            return;
        }
        DmdPanorama.Frame frame;
        if (dmdActive) {
            frame = dmd.onJpeg(jpeg);
            if (frame == null) {
                frameInFlight = false;
                DebugLog.append("DMD", "frame dropped: engine not ready/closed");
                return;
            }
        } else {
            double yaw = hasSensorYaw ? lastSensorYaw : 0.0;
            frame = new DmdPanorama.Frame(jpeg, 0.0, 0.0, yaw, yaw);
        }
        frames.add(frame);
        frameInFlight = false;
        dumpFrame(jpeg, frames.size(), frame);
        if (frames.size() == 1) {
            // One line that pins down what the engine was actually fed: the JPEG's own pixel
            // shape (Camera2 writes sensor-landscape pixels plus an EXIF rotation) versus the
            // aspect type handed to init2/setLens. A mismatch here is what squashes the
            // panorama's vertical field of view.
            String shape = "unknown";
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, bounds);
                double jpegAspect = bounds.outHeight > 0
                        ? bounds.outWidth / (double) bounds.outHeight : 0.0;
                shape = bounds.outWidth + "x" + bounds.outHeight
                        + " aspect=" + String.format(Locale.US, "%.3f", jpegAspect)
                        + " land=" + (jpegAspect >= 1.0);
            } catch (Throwable ignored) {
                // Diagnostics only: never lose a frame over a log line.
            }
            DebugLog.append("DMD", "first frame " + shape
                    + " fovH=" + String.format(Locale.US, "%.2f", horizontalFovDegrees) + "deg");
        }
        DebugLog.append("DMD", "jpeg accepted " + jpeg.length + " bytes, frames=" + frames.size());
        listener.onFrameAccepted(frames.size(), recommendedShots);
    }

    /** Keep the exact JPEGs and pose metadata fed to the engine, one file per shot. */
    private void dumpFrame(byte[] jpeg, int index, DmdPanorama.Frame frame) {
        // Opt-in only. This used to run on every shot, which quietly accumulated 1,100 frames and
        // 538 MB in debug_frames/ on one device without ever being surfaced to the user.
        if (!Prefs.dumpFrames(context)) {
            return;
        }
        File directory = new File(output.getParentFile(), "debug_frames");
        if (!directory.exists() && !directory.mkdirs()) {
            return;
        }
        String base = output.getName();
        if (base.toLowerCase(Locale.US).endsWith(".jpg")) {
            base = base.substring(0, base.length() - 4);
        }
        String stem = String.format(Locale.US, "%s_%02d", base, index);
        File file = new File(directory, stem + ".jpg");
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(jpeg);
            DebugLog.append("DUMP", file.getName() + " " + jpeg.length + " bytes");
        } catch (IOException error) {
            DebugLog.append("DUMP", "write failed: " + error);
        }
        File meta = new File(directory, stem + ".json");
        String json = String.format(Locale.US,
                "{\"index\":%d,\"bytes\":%d,\"roll\":%.6f,\"pitch\":%.6f,"
                        + "\"yaw1\":%.6f,\"yaw2\":%.6f,\"capturedAt\":%d}%n",
                index, jpeg.length, frame.roll, frame.pitch, frame.yaw1, frame.yaw2,
                System.currentTimeMillis());
        try (FileOutputStream stream = new FileOutputStream(meta)) {
            stream.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            DebugLog.append("DUMP", "meta write failed: " + error);
        }
    }

    void start(boolean unused) {
        if (!initialized || capturing || stitching || closed) {
            return;
        }
        frames.clear();
        frameInFlight = false;

        if (dmdActive) {
            if (!dmd.start()) {
                Log.w(TAG, "DMD start failed, falling back to OpenCV: " + dmd.getLastError());
                dmdActive = false;
                engineName = "OpenCV 姿态";
            }
        }
        capturing = true;
        listener.onCaptureStarted();
    }

    /**
     * Starts stitching the retained frames.  Returns false when there is nothing to stitch.
     *
     * <p>The work is handed to {@link StitchService} rather than this object's own executor: the
     * activity owns the engine and destroys it in {@code onDestroy()}, which used to cancel the
     * stitch thread mid-panorama. The service keeps the process at foreground priority and owns
     * the queue, so leaving the screen no longer costs a completed capture.
     */
    boolean finish() {
        if (!initialized || closed || stitching || frames.size() < 3) {
            return false;
        }
        capturing = false;
        stitching = true;
        final StitchEngine self = this;
        StitchService.submit(context, new StitchService.Task() {
            @Override
            public File run() throws Exception {
                return self.stitchNow();
            }

            @Override
            public String label() {
                return "拼接 " + frames.size() + " 帧";
            }

            @Override
            public File sessionDirectory() {
                return sessionDirectory;
            }
        });
        return true;
    }

    /**
     * The stitch itself, run on the service's worker thread.
     *
     * <p>Returns the finished file on success and throws with the user-facing message on failure,
     * so the service can tell a real result from a failed one without this method also having to
     * fire callbacks that may belong to a dead activity.
     */
    File stitchNow() throws Exception {
        try {
            File result = stitchInternal();
            if (!closed && !detached) {
                listener.onComplete(result);
            }
            return result;
        } catch (Throwable error) {
            if (!closed && !detached) {
                String message = error.getMessage();
                listener.onError(message == null ? "全景拼接失败" : message);
            }
            if (error instanceof Exception) {
                throw (Exception) error;
            }
            throw new IllegalStateException(error);
        } finally {
            stitching = false;
            if (pendingRelease) {
                pendingRelease = false;
                DebugLog.append("QUEUE", "deferred release running now");
                releaseNative();
            }
        }
    }

    /**
     * Reuses the opening frame as the 360° closing frame.  A separately captured closing shot
     * repeats the same view about a minute later, so any person or object that moved lands
     * twice at the seam.  Duplicating the opening JPEG keeps both sides of the seam identical.
     */
    private List<DmdPanorama.Frame> withSyntheticClosingFrame(List<DmdPanorama.Frame> source) {
        if (source.size() < 3) {
            return source;
        }
        DmdPanorama.Frame first = source.get(0);
        DmdPanorama.Frame last = source.get(source.size() - 1);
        double span = Math.abs(last.yaw1 - first.yaw1);
        double fullTurn = Math.PI * 2.0;
        // Close the ring whenever the sweep stopped short of a full turn.  The old guard also
        // skipped the 306..374 degree band, which swallowed the common case: a 36-shot sweep
        // with sensor jitter typically lands at ~353 degrees, i.e. a real 7 degree gap at the
        // seam.  Treating that as "already closed" left the gap uncovered, and the two ends of
        // the panorama did not match (measured: 12x the difference of neighbouring columns).
        // Only a sweep that genuinely overshoots a full turn needs no closing frame.
        if (span < fullTurn * 0.85 || span > fullTurn + 0.10) {
            return source;
        }
        List<DmdPanorama.Frame> closed = new ArrayList<>(source);
        closed.add(new DmdPanorama.Frame(first.jpeg, first.roll, first.pitch,
                first.yaw1 + fullTurn, first.yaw2 + fullTurn));
        DebugLog.append("DMD", String.format(Locale.US,
                "synthetic closing frame from first shot, span=%.4f rad (%.1f deg), gap=%.1f deg",
                span, Math.toDegrees(span), Math.toDegrees(fullTurn - span)));
        return closed;
    }

    private File stitchInternal() throws Exception {
        String usedEngine = engineName;
        long startedAt = System.currentTimeMillis();
        DebugLog.append("DMD", "stitch start engine=" + usedEngine + " frames=" + frames.size());
        try {
            boolean nativeSuccess = false;
            if (dmdActive && frames.size() >= 3) {
                // Calibration switch: the synthetic closing frame adds a 21st frame, and the
                // engine then lays out 21 frames over the same circle, shrinking each one's
                // vertical field.  v1.3.3 (no closing frame) measured 62.9 deg vertical, v1.8.4
                // (with it) 46.1 deg on identical settings.  Kept behind a flag because the
                // closing frame is what closes the visible seam gap.
                List<DmdPanorama.Frame> toStitch = noClosingFrame
                        ? new ArrayList<>(frames)
                        : withSyntheticClosingFrame(frames);
                DebugLog.append("DMD", "stitch path noClosingFrame=" + noClosingFrame
                        + " frames=" + frames.size() + " -> " + toStitch.size()
                        + " on engine@" + Integer.toHexString(System.identityHashCode(this)));
                nativeSuccess = dmd.stitch(toStitch);
                if (nativeSuccess) {
                    usedEngine = "DMD 原生引擎";
                } else {
                    Log.w(TAG, "DMD stitching failed, trying OpenCV: " + dmd.getLastError());
                }
            }
            if (!nativeSuccess) {
                if (output.exists() && !output.delete()) {
                    Log.w(TAG, "Unable to delete partial DMD output");
                }
                List<byte[]> jpegs = new ArrayList<>();
                List<Double> yaws = new ArrayList<>();
                for (DmdPanorama.Frame frame : frames) {
                    jpegs.add(frame.jpeg);
                    yaws.add(frame.yaw1);
                }
                OpenCvPanorama.stitch(jpegs, yaws, horizontalFovDegrees, output, cvQuality);
                usedEngine = "OpenCV 姿态";
            }
            if (!output.isFile() || output.length() == 0) {
                throw new IllegalStateException("没有生成有效成片");
            }
            // Stamp the engine into the filename now that it is actually known - DMD may have
            // failed and fallen through to OpenCV above. Kept in a local because `output` is final
            // and later callbacks still need the original path.
            File stamped = PanoramaStore.tagEngine(output,
                    usedEngine.startsWith("DMD") ? PanoramaStore.ENGINE_DMD : PanoramaStore.ENGINE_CV);
            DebugLog.append("DMD", "stitch finished engine=" + usedEngine
                    + " in " + (System.currentTimeMillis() - startedAt) + " ms, bytes=" + output.length());
            Log.i(TAG, "Panorama completed with " + usedEngine + ", "
                    + output.length() + " bytes");
            return stamped;
        } catch (Throwable error) {
            Log.e(TAG, "Panorama stitching failure", error);
            DebugLog.append("DMD", "stitch failed: " + error);
            if (error instanceof Exception) {
                throw (Exception) error;
            }
            throw new IllegalStateException(error);
        }
    }

    boolean isReady() {
        return initialized;
    }

    /** Calibration only: override the focal length handed to DMD. */
    void setForceF35(double value) {
        dmd.setForceF35(value);
    }

    /** Calibration only: skip the synthetic closing frame (v1.3.3 behaviour). */
    void setNoClosingFrame(boolean skip) {
        noClosingFrame = skip;
        DebugLog.append("DMD", "noClosingFrame=" + skip + " on engine@" 
                + Integer.toHexString(System.identityHashCode(this)));
    }

    boolean isCapturing() {
        return capturing;
    }

    boolean isStitching() {
        return stitching;
    }

    int getAcceptedFrames() {
        return frames.size();
    }

    double[] getLastPose() {
        return dmdActive ? dmd.getLastPose() : null;
    }

    long getGyroUpdates() {
        return dmdActive ? dmd.getGyroUpdates() : 0L;
    }

    int getShotIndex() {
        return dmdActive ? dmd.getShotIndex() : 0;
    }

    String getDmdError() {
        return dmd.getLastError();
    }

    int getRecommendedShots() {
        return recommendedShots;
    }

    int getStepDegrees() {
        return (int) Math.round(360.0 / Math.max(1, recommendedShots));
    }

    double getStepDegreesExact() {
        return 360.0 / Math.max(1, recommendedShots);
    }

    String getEngineName() {
        return engineName;
    }

    void cancel() {
        capturing = false;
        frameInFlight = false;
        frames.clear();
        if (dmdActive) {
            dmd.cancel();
        }
    }

    void release() {
        closed = true;
        capturing = false;
        if (dmdActive) {
            dmd.cancel();
        }
        // A stitch handed to StitchService may still be running against `dmd` and `frames`.
        // Releasing the native context underneath it crashes the process rather than failing
        // cleanly, so the teardown waits for the worker to finish. `frames` is cleared there.
        if (stitching) {
            pendingRelease = true;
            DebugLog.append("QUEUE", "release deferred: stitch still running");
            return;
        }
        frames.clear();
        dmd.release();
        stitchExecutor.shutdownNow();
    }

    private void releaseNative() {
        frames.clear();
        dmd.release();
        stitchExecutor.shutdownNow();
    }

    /**
     * Called when the activity is destroyed mid-stitch.  The service already owns the work, so
     * this only marks the engine as detached: callbacks stop going to the dead activity, but the
     * native context stays alive until the worker's own finally block tears it down.
     */
    void detachForBackground() {
        detached = true;
        DebugLog.append("QUEUE", "engine detached to background, frames=" + frames.size());
    }
}
