package com.moispano.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs panorama stitching outside the capturing Activity's lifetime.
 *
 * <p>The activity used to own the whole stitch: {@code onDestroy()} cancelled the executor, so
 * leaving the screen (or the system reclaiming a backgrounded activity) threw away a completed
 * capture. That is the worst possible moment to lose work - the gimbal has already turned a full
 * circle and the frames are in memory with nothing on disk yet.
 *
 * <p>As a foreground service the process keeps its priority, so the stitch survives both an
 * activity destroy and normal background trimming. The notification doubles as progress UI and as
 * a way back into the result.
 */
public final class StitchService extends Service {
    static final String ACTION_STITCH = "com.moispano.lite.STITCH";
    static final String ACTION_CANCEL = "com.moispano.lite.STITCH_CANCEL";
    static final String EXTRA_TASK_ID = "task_id";

    private static final String TAG = "StitchService";
    private static final String CHANNEL_ID = "stitch";
    private static final int NOTIFICATION_ID = 41;
    /** How long a finished task keeps its result so a late-arriving activity can still read it. */
    private static final long RESULT_TTL_MS = 10 * 60 * 1000L;

    /** What the service needs from whoever submitted the job. */
    interface Task {
        /** Runs on the service's worker thread. Returns the finished file. */
        File run() throws Exception;

        /** Human-readable stage, e.g. "拼接中". */
        String label();

        /**
         * Scratch directory holding the shot frames, or null.  The service deletes it once the
         * task finishes: the frames are only inputs and keeping them permanently grew the cache
         * by a directory per capture.
         */
        default File sessionDirectory() {
            return null;
        }
    }

    /** A published outcome, kept around so a re-created activity can pick it up. */
    static final class Result {
        final File file;
        final String error;
        final String engine;
        final long finishedAt;

        Result(File file, String error, String engine) {
            this.file = file;
            this.error = error;
            this.engine = engine;
            this.finishedAt = System.currentTimeMillis();
        }

        boolean isSuccess() {
            return file != null && error == null;
        }
    }

    private static final class Job {
        final int id;
        final Task task;

        Job(int id, Task task) {
            this.id = id;
            this.task = task;
        }
    }

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final List<Job> QUEUE = new ArrayList<>();
    private static final List<Result> RESULTS = new ArrayList<>();
    private static ExecutorService WORKER;
    private static StitchService running;
    private static Listener listener;
    private PowerManager.WakeLock wakeLock;

    interface Listener {
        void onStitchQueued(int taskId, int queued);

        void onStitchStarted(int taskId);

        void onStitchFinished(int taskId, Result result);
    }

    static void setListener(Listener value) {
        listener = value;
    }

    /** Submits a job. Returns the task id, or -1 when the service could not be started. */
    static int submit(Context context, Task task) {
        int id = NEXT_ID.getAndIncrement();
        synchronized (QUEUE) {
            QUEUE.add(new Job(id, task));
        }
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, StitchService.class).setAction(ACTION_STITCH);
        intent.putExtra(EXTRA_TASK_ID, id);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent);
        } else {
            app.startService(intent);
        }
        DebugLog.append("QUEUE", "submitted task " + id + ", queued=" + pendingCount());
        return id;
    }

    static int pendingCount() {
        synchronized (QUEUE) {
            return QUEUE.size();
        }
    }

    static boolean isBusy() {
        return pendingCount() > 0;
    }

    /**
     * Most recent finished task, consumed by the activity. Results are kept briefly so an
     * activity that was recreated after the stitch finished still shows the panorama instead of
     * silently dropping it.
     */
    static Result takeResult(int taskId) {
        synchronized (RESULTS) {
            for (int i = 0; i < RESULTS.size(); i++) {
                long age = System.currentTimeMillis() - RESULTS.get(i).finishedAt;
                if (age > RESULT_TTL_MS) {
                    RESULTS.remove(i);
                    i--;
                }
            }
            // Results are not keyed by id: only the newest can belong to the screen the user is
            // looking at, and older ones have already been reported.
            if (RESULTS.isEmpty()) {
                return null;
            }
            return RESULTS.remove(RESULTS.size() - 1);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        createChannel();
        if (WORKER == null || WORKER.isShutdown()) {
            WORKER = Executors.newSingleThreadExecutor();
        }
        drain();
    }

    /**
     * Held for the duration of a stitch.
     *
     * <p>Some OEM ROMs (vivo/Funtouch confirmed) freeze a backgrounded app even while it runs a
     * started foreground service: the process sits in {@code do_freezer_trap} with a
     * {@code h-background} cpuset and makes no progress until the user returns. A partial
     * wakelock is the documented signal that the app has work to finish, and it is what these
     * freezers check before putting a process in the trap - without it a 6-second stitch turned
     * into "stuck forever" as soon as the screen lost focus.
     */
    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            return;
        }
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (power == null) {
            return;
        }
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MoiSpano:stitch");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(15 * 60 * 1000L);
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            cancelAll();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("全景拼接", "准备中…", false));
        drain();
        // START_STICKY would resurrect the service with no queue after a process kill, which only
        // creates an empty foreground notification the user cannot dismiss.
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = null;
        releaseWakeLock();
        super.onDestroy();
    }

    private void drain() {
        if (WORKER == null || WORKER.isShutdown()) {
            return;
        }
        WORKER.execute(this::runLoop);
    }

    private void runLoop() {
        while (true) {
            Job job;
            synchronized (QUEUE) {
                if (QUEUE.isEmpty()) {
                    break;
                }
                job = QUEUE.remove(0);
            }
            StitchService.Listener current = listener;
            if (current != null) {
                current.onStitchStarted(job.id);
            }
            acquireWakeLock();
            updateNotification("全景拼接", job.task.label(), true);
            Result result;
            try {
                File file = job.task.run();
                String engine = file == null ? null : engineOf(file);
                result = new Result(file, null, engine);
            } catch (Throwable error) {
                Log.e(TAG, "Stitch task " + job.id + " failed", error);
                String message = error.getMessage();
                result = new Result(null, message == null ? "全景拼接失败" : message, null);
            }
            // Frames are pure input. Only drop them on success: a failed stitch is worth being
            // able to re-run, and the age-based sweep in PanoramaStore catches leftovers later.
            if (result.isSuccess() && job.task.sessionDirectory() != null) {
                PanoramaStore.clearSession(job.task.sessionDirectory());
            }
            DebugLog.append("QUEUE", "task " + job.id + " finished"
                    + (result.isSuccess() ? " -> " + result.file.getName() : " error=" + result.error));
            StitchService.Listener finishedListener = listener;
            if (finishedListener != null) {
                finishedListener.onStitchFinished(job.id, result);
            } else {
                // No activity is bound: park it so the next onResume can pick it up. Stashing it
                // unconditionally would leave a stale copy behind after a live listener already
                // showed the panorama, and the next onResume would reopen it.
                synchronized (RESULTS) {
                    RESULTS.add(result);
                }
            }
            if (pendingCount() == 0) {
                releaseWakeLock();
                updateNotification("全景拼接", result.isSuccess() ? "已完成" : "失败", false);
                stopForeground(false);
                stopSelf();
                break;
            }
        }
    }

    private static String engineOf(File file) {
        String tag = PanoramaStore.engineTagOf(file);
        if (PanoramaStore.ENGINE_DMD.equals(tag)) {
            return "DMD 原生引擎";
        }
        if (PanoramaStore.ENGINE_CV.equals(tag)) {
            return "OpenCV 姿态";
        }
        return null;
    }

    private void cancelAll() {
        int dropped;
        synchronized (QUEUE) {
            dropped = QUEUE.size();
            QUEUE.clear();
        }
        DebugLog.append("QUEUE", "cancelled " + dropped + " queued task(s)");
        releaseWakeLock();
        updateNotification("全景拼接", "已取消", false);
        stopForeground(false);
        stopSelf();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        if (manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "全景拼接",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("在后台完成全景拼接");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(String title, String text, boolean ongoing) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true);
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        builder.setContentIntent(PendingIntent.getActivity(this, 0, open, flags));
        return builder.build();
    }

    private void updateNotification(String title, String text, boolean ongoing) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        manager.notify(NOTIFICATION_ID, buildNotification(title, text, ongoing));
    }

    /** True when a stitch is currently owned by the service rather than an activity. */
    static boolean isRunning() {
        return running != null;
    }
}
