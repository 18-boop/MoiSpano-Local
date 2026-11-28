package com.moispano.lite;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** In-memory and on-disk debug log shared by BLE, capture and sensor modules. */
final class DebugLog {
    private static final String TAG = "MoisPano";
    private static final int MAX_LINES = 1600;
    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private static File logFile;

    private DebugLog() {
    }

    static void init(Context context) {
        synchronized (LOCK) {
            if (logFile != null) {
                return;
            }
            File directory = new File(context.getFilesDir(), "debug");
            if (!directory.exists() && !directory.mkdirs()) {
                return;
            }
            logFile = new File(directory, "moispano-debug.log");
            loadFromDiskLocked();
        }
    }

    /** Keep the last session visible after a cold start, capped at MAX_LINES. */
    private static void loadFromDiskLocked() {
        if (logFile == null || !logFile.isFile()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(logFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                LINES.addLast(line);
                while (LINES.size() > MAX_LINES) {
                    LINES.removeFirst();
                }
            }
        } catch (IOException ignored) {
        }
    }

    static void append(String tag, String message) {
        String line = TIME.format(new Date()) + "  " + tag + "  " + message;
        Log.i(TAG, tag + ": " + message);
        synchronized (LOCK) {
            LINES.addLast(line);
            while (LINES.size() > MAX_LINES) {
                LINES.removeFirst();
            }
            if (logFile != null) {
                try (FileOutputStream stream = new FileOutputStream(logFile, true)) {
                    stream.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                }
            }
        }
    }

    static String snapshot() {
        synchronized (LOCK) {
            StringBuilder builder = new StringBuilder(LINES.size() * 48);
            for (String line : LINES) {
                builder.append(line).append('\n');
            }
            return builder.toString();
        }
    }

    static void writeTo(OutputStream output) throws IOException {
        String snapshot = snapshot();
        output.write(snapshot.getBytes(StandardCharsets.UTF_8));
    }

    static void clear() {
        synchronized (LOCK) {
            LINES.clear();
        }
    }

    static File getLogFile() {
        synchronized (LOCK) {
            return logFile;
        }
    }
}
