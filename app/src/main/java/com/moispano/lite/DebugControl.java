package com.moispano.lite;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ADB-driven debug control plane.
 *
 * <p>Commands arrive as {@code am broadcast -a com.deepai.moispano.DEBUG --es cmd ...}.
 * Status is written to both {@code files/debug/status.json} (run-as) and
 * {@code Pictures/panoramas/debug_status.json} (adb pull).  This removes the need for
 * screen-coordinate taps while iterating on capture/stitch behaviour.</p>
 */
final class DebugControl {
    static final String ACTION = "com.deepai.moispano.DEBUG";

    private static final String TAG = "DEBUG";
    private static final int MAX_FRAME_LIST = 60;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private static WeakReference<CaptureActivity> activityRef;
    private static WeakReference<MainActivity> mainRef;
    private static volatile String lastError = "";
    private static volatile String lastResultPath = "";

    private static final Runnable STATUS_TICK = new Runnable() {
        @Override
        public void run() {
            CaptureActivity activity = activity();
            if (activity == null) {
                return;
            }
            writeStatus(activity);
            MAIN.postDelayed(this, 1000L);
        }
    };

    private DebugControl() {
    }

    static void attach(CaptureActivity activity) {
        activityRef = new WeakReference<>(activity);
        MAIN.removeCallbacks(STATUS_TICK);
        MAIN.postDelayed(STATUS_TICK, 1000L);
    }

    static void attachMain(MainActivity activity) {
        mainRef = new WeakReference<>(activity);
    }

    static void detachMain(MainActivity activity) {
        MainActivity current = main();
        if (current == activity || current == null) {
            mainRef = null;
        }
    }

    static void detach(CaptureActivity activity) {
        CaptureActivity current = activity();
        if (current == activity || current == null) {
            activityRef = null;
            MAIN.removeCallbacks(STATUS_TICK);
        }
    }

    static void clearError() {
        lastError = "";
    }

    static void noteError(String message) {
        lastError = message == null ? "" : message;
        DebugLog.append(TAG, "error: " + lastError);
    }

    static void handle(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null || cmd.trim().isEmpty()) {
            cmd = "status";
        }
        String command = cmd.trim().toLowerCase(Locale.US);
        CaptureActivity activity = activity();
        MainActivity main = main();
        DebugLog.append(TAG, "command=" + command + " activity=" + (activity != null));

        if ("page".equals(command)) {
            String target = intent.getStringExtra("page");
            if (target == null || target.trim().isEmpty()) {
                target = "home";
            }
            lastError = "page target=" + target + " main=" + (main != null)
                    + " capture=" + (activity != null);
            Intent launch = new Intent(context, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            launch.putExtra("debug_page", target);
            context.startActivity(launch);
            writeStatus(context);
            return;
        }
        if ("style".equals(command)) {
            if (main != null) {
                main.recreate();
            } else {
                Intent launch = new Intent(context, MainActivity.class);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launch);
            }
            writeStatus(context);
            return;
        }
        if ("capture".equals(command) && activity == null) {
            Intent launch = new Intent(context, CaptureActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            launch.putExtra("debug_cmd", "status");
            context.startActivity(launch);
            lastError = "capture launched";
            writeStatus(context);
            return;
        }

        if (activity == null) {
            if (!"status".equals(command)) {
                Intent launch = new Intent(context, CaptureActivity.class);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                launch.putExtra("debug_cmd", command);
                copyExtras(intent, launch);
                try {
                    context.startActivity(launch);
                    lastError = "activity not running; launch requested";
                } catch (Throwable error) {
                    lastError = "launch failed: " + error;
                }
            }
            writeStatus(context);
            return;
        }

        activity.runOnUiThread(() -> {
            activity.handleDebugCommand(command, intent);
            writeStatus(activity);
        });
    }

    private static CaptureActivity activity() {
        return activityRef == null ? null : activityRef.get();
    }

    private static MainActivity main() {
        return mainRef == null ? null : mainRef.get();
    }

    private static void copyExtras(Intent from, Intent to) {
        copyInt(from, to, "step");
        copyInt(from, to, "shots");
        copyInt(from, to, "speed");
        copyInt(from, to, "degrees");
        copyInt(from, to, "direction");
        if (from.hasExtra("force")) {
            to.putExtra("force", from.getBooleanExtra("force", false));
        }
    }

    private static void copyInt(Intent from, Intent to, String key) {
        if (from.hasExtra(key)) {
            to.putExtra(key, from.getIntExtra(key, 0));
        }
    }

    static String getLastResultPath() {
        return lastResultPath;
    }

    static void publishResult(Context context, File result) {
        if (result == null) {
            return;
        }
        lastResultPath = result.getAbsolutePath();
        IO.execute(() -> {
            File latest = new File(result.getParentFile(), "debug_latest.jpg");
            try {
                copyFile(result, latest);
                DebugLog.append(TAG, "published " + latest.getAbsolutePath());
            } catch (IOException error) {
                lastError = "publish failed: " + error;
                DebugLog.append(TAG, "publish failed: " + error);
            }
        });
        writeStatus(context);
    }

    static void writeStatus(Context context) {
        if (context == null) {
            return;
        }
        CaptureActivity activity = activity();
        String json = activity == null ? buildIdleStatus(context) : buildStatus(activity);
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            writeText(externalStatusFile(app), json);
            writeText(internalStatusFile(app), json);
        });
    }

    private static String buildStatus(CaptureActivity activity) {
        StitchEngine engine = activity.getEngine();
        GimbalController gimbal = activity.getGimbal();
        CaptureSequence sequence = activity.getSequence();
        File output = activity.getOutputFile();
        File framesDir = activity.getFramesDirectory();

        StringBuilder builder = new StringBuilder(1200);
        builder.append('{');
        builder.append("\"ts\":").append(System.currentTimeMillis());
        builder.append(",\"version\":").append(quote(BuildConfig.VERSION_NAME));
        builder.append(",\"activity\":true");
        builder.append(",\"resumed\":").append(activity.isActivityResumed());
        builder.append(",\"pendingCmd\":").append(quote(activity.getPendingDebugCommand()));
        builder.append(",\"engineReady\":").append(activity.isEngineReady());
        builder.append(",\"capturing\":").append(activity.isCaptureActive());
        builder.append(",\"stitching\":").append(activity.isStitching());
        builder.append(",\"sequenceRunning\":").append(sequence != null && sequence.isRunning());
        builder.append(",\"sequenceShot\":").append(sequence == null ? 0 : sequence.getCurrentShot());
        builder.append(",\"sequenceTarget\":").append(sequence == null ? 0 : sequence.getTarget());
        builder.append(",\"engine\":").append(engine == null ? "null" : quote(engine.getEngineName()));
        builder.append(",\"frames\":").append(engine == null ? 0 : engine.getAcceptedFrames());
        builder.append(",\"shots\":").append(engine == null ? 0 : engine.getRecommendedShots());
        builder.append(",\"step\":").append(engine == null ? "0.000000" : finite(engine.getStepDegreesExact()));
        builder.append(",\"gyroUpdates\":").append(engine == null ? 0 : engine.getGyroUpdates());
        builder.append(",\"shotIndex\":").append(engine == null ? 0 : engine.getShotIndex());
        builder.append(",\"engineError\":").append(engine == null ? "\"\"" : quote(engine.getDmdError()));
        builder.append(",\"lastPose\":");
        appendPose(builder, engine == null ? null : engine.getLastPose());
        builder.append(",\"gimbalReady\":").append(gimbal != null && gimbal.isReady());
        builder.append(",\"gimbalMoving\":").append(gimbal != null && gimbal.isMoving());
        builder.append(",\"gimbalState\":").append(gimbal == null ? "null" : quote(gimbal.getStateLabel()));
        builder.append(",\"gimbalBattery\":").append(gimbal == null ? -1 : gimbal.getBattery());
        builder.append(",\"gimbalRssi\":").append(gimbal == null ? 0 : gimbal.getRssi());
        builder.append(",\"gimbalDevice\":").append(gimbal == null ? "null" : quote(gimbal.getDeviceName()));
        GimbalProtocol.Status status = gimbal == null ? null : gimbal.getLastStatus();
        builder.append(",\"gimbalAngle\":").append(status == null ? "null" : finite(status.angleDegrees()));
        builder.append(",\"output\":").append(output == null ? "null" : quote(output.getAbsolutePath()));
        builder.append(",\"framesDir\":").append(framesDir == null ? "null" : quote(framesDir.getAbsolutePath()));
        builder.append(",\"frameFiles\":");
        appendFrameFiles(builder, framesDir, outputBaseName(output));
        builder.append(",\"lastResult\":").append(quote(lastResultPath));
        builder.append(",\"lastError\":").append(quote(lastError));
        builder.append(",\"logPath\":").append(quote(logPath()));
        builder.append(",\"statusPath\":").append(quote(pathOf(externalStatusFile(activity))));
        builder.append('}');
        return builder.toString();
    }

    private static String buildIdleStatus(Context context) {
        return String.format(Locale.US,
                "{\"ts\":%d,\"activity\":false,\"lastResult\":%s,\"lastError\":%s,"
                        + "\"logPath\":%s,\"statusPath\":%s}",
                System.currentTimeMillis(), quote(lastResultPath), quote(lastError),
                quote(logPath()), quote(pathOf(externalStatusFile(context))));
    }

    private static void appendPose(StringBuilder builder, double[] pose) {
        if (pose == null || pose.length < 4) {
            builder.append("null");
            return;
        }
        builder.append(String.format(Locale.US,
                "{\"r\":%.6f,\"p\":%.6f,\"y1\":%.6f,\"y2\":%.6f}",
                sanitize(pose[0]), sanitize(pose[1]), sanitize(pose[2]), sanitize(pose[3])));
    }

    private static void appendFrameFiles(StringBuilder builder, File directory, String outputBase) {
        builder.append('[');
        File[] files = directory == null ? null : directory.listFiles(
                (dir, name) -> name.toLowerCase(Locale.US).endsWith(".jpg"));
        String prefix = outputBase == null || outputBase.isEmpty() ? null : outputBase + "_";
        if (files != null) {
            Arrays.sort(files, (left, right) -> left.getName().compareTo(right.getName()));
            int count = 0;
            for (File file : files) {
                if (prefix != null && !file.getName().startsWith(prefix)) {
                    continue;
                }
                if (count >= MAX_FRAME_LIST) {
                    break;
                }
                if (count > 0) {
                    builder.append(',');
                }
                builder.append("{\"name\":").append(quote(file.getName()));
                builder.append(",\"bytes\":").append(file.length());
                builder.append(",\"mtime\":").append(file.lastModified()).append('}');
                count++;
            }
        }
        builder.append(']');
    }

    private static String outputBaseName(File output) {
        if (output == null) {
            return "";
        }
        String name = output.getName();
        return name.toLowerCase(Locale.US).endsWith(".jpg")
                ? name.substring(0, name.length() - 4)
                : name;
    }

    private static String logPath() {
        File file = DebugLog.getLogFile();
        return file == null ? "" : file.getAbsolutePath();
    }

    private static File externalStatusFile(Context context) {
        File directory = null;
        try {
            directory = PanoramaStore.worksDirectory(context);
        } catch (Throwable ignored) {
        }
        if (directory == null) {
            directory = context.getExternalFilesDir(null);
        }
        return directory == null ? null : new File(directory, "debug_status.json");
    }

    private static File internalStatusFile(Context context) {
        return new File(new File(context.getFilesDir(), "debug"), "status.json");
    }

    private static String pathOf(File file) {
        return file == null ? "" : file.getAbsolutePath();
    }

    private static void writeText(File file, String text) {
        if (file == null) {
            return;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return;
        }
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            DebugLog.append(TAG, "status write failed: " + error);
        }
    }

    private static void copyFile(File source, File destination) throws IOException {
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.flush();
        }
    }

    private static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder builder = new StringBuilder(value.length() + 2);
        builder.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    builder.append("\\\\");
                    break;
                case '"':
                    builder.append("\\\"");
                    break;
                case '\n':
                    builder.append("\\n");
                    break;
                case '\r':
                    builder.append("\\r");
                    break;
                case '\t':
                    builder.append("\\t");
                    break;
                default:
                    builder.append(c);
                    break;
            }
        }
        builder.append('"');
        return builder.toString();
    }

    private static String finite(double value) {
        return Double.isNaN(value) || Double.isInfinite(value)
                ? "0.000000"
                : String.format(Locale.US, "%.6f", value);
    }

    private static double sanitize(double value) {
        return Double.isNaN(value) || Double.isInfinite(value) ? 0.0 : value;
    }
}
