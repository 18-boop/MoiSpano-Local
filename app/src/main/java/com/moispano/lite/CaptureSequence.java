package com.moispano.lite;

import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * Serial capture loop: shoot one frame, command one gimbal step, wait for the gimbal's idle
 * notification, settle briefly, then shoot the next frame. The TL-6A has no emergency stop,
 * so only one move may be in flight at a time.
 */
final class CaptureSequence {
    interface Listener {
        void onPhase(String phase);

        void onFrameCount(int count, int target);

        void onComplete(File output);

        void onError(String message);

        void onFinishedWithoutOutput();
    }

    private static final long FIRST_SETTLE_MS = 450L;
    private static final long POST_MOVE_SETTLE_MS = 650L;
    private static final long CAMERA_RETRY_MS = 350L;
    private static final long SHOT_TIMEOUT_MS = 3000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final StitchEngine engine;
    private final GimbalController gimbal;
    private final Camera2Controller camera;
    private final Listener listener;

    private volatile boolean running;
    private volatile boolean settling;
    private volatile int target;
    private volatile int stepDegrees;
    private volatile double stepDegreesExact;
    private volatile int speed = GimbalProtocol.SPEED_20S;
    private volatile int direction = 0;
    private volatile int currentShot;
    private volatile int shotAttempt;
    private volatile boolean closingShot;
    private volatile boolean preRolling;

    CaptureSequence(StitchEngine engine, GimbalController gimbal,
                    Camera2Controller camera, Listener listener) {
        this.engine = engine;
        this.gimbal = gimbal;
        this.camera = camera;
        this.listener = listener;
    }

    void setManualSpeed(int speed) {
        this.speed = speed;
    }

    /** Apply the UI step and speed to the automatic circle, not just manual nudges. */
    void setCapturePlan(int stepDegrees, int speed) {
        this.speed = speed;
        engine.setCapturePlan(stepDegrees);
    }

    int getManualSpeed() {
        return speed;
    }

    boolean isRunning() {
        return running;
    }

    boolean isSettling() {
        return settling;
    }

    int getTarget() {
        return target;
    }

    int getCurrentShot() {
        return currentShot;
    }

    void start() {
        if (running) {
            return;
        }
        if (!engine.isReady() || engine.isCapturing() || engine.isStitching()) {
            listener.onError("拼接引擎尚未就绪");
            return;
        }
        if (!gimbal.isReady()) {
            listener.onError("云台尚未连接");
            return;
        }
        engine.start(false);
        if (!engine.isCapturing()) {
            listener.onError("无法启动拍摄");
            return;
        }
        running = true;
        settling = true;
        target = engine.getRecommendedShots();
        stepDegrees = Math.max(1, engine.getStepDegrees());
        stepDegreesExact = engine.getStepDegreesExact();
        currentShot = 0;
        shotAttempt = 0;
        closingShot = false;
        preRolling = true;
        DebugLog.append("SEQ", "start target=" + target + " step=" + stepDegrees + "° speed=" + speed);
        listener.onFrameCount(0, target);
        listener.onPhase("预转半格，让接缝落在首尾重叠区");
        // Shift the whole arc by half a step so azimuth 0° falls between the
        // closing frame and the first frame instead of on a single-sided edge.
        if (!gimbal.move(stepDegreesExact / 2.0, direction, speed)) {
            running = false;
            settling = false;
            preRolling = false;
            listener.onError("云台预转命令发送失败");
        }
    }

    /** Called by StitchEngine after a JPEG has been accepted into the frame list. */
    void onFrameAccepted(int count, int targetShots) {
        if (!running) {
            return;
        }
        shotAttempt++;
        currentShot = count;
        target = targetShots;
        DebugLog.append("SEQ", "frame accepted " + count + "/" + target);
        listener.onFrameCount(count, target);
        if (count >= target) {
            DebugLog.append("SEQ", "target reached, stitch without an extra closing shot");
            listener.onPhase("已拍满 " + count + " 张，正在拼接全景…");
            finish();
            return;
        }
        listener.onPhase("已拍 " + count + "/" + target + "，准备转动 " + stepDegrees + "°");
        main.post(this::sendMove);
    }

    private void takeShot() {
        if (!running) {
            return;
        }
        if (!camera.isReady() || camera.isBusy()) {
            DebugLog.append("SEQ", "camera not ready, retry shot " + (currentShot + 1));
            main.postDelayed(this::takeShot, CAMERA_RETRY_MS);
            return;
        }
        settling = false;
        listener.onPhase("拍摄第 " + (currentShot + 1) + "/" + target + " 张");
        DebugLog.append("SEQ", "trigger camera for shot " + (currentShot + 1));
        engine.markPhotoInFlight();
        final int attempt = ++shotAttempt;
        if (!camera.takePicture()) {
            DebugLog.append("SEQ", "camera rejected shot " + (currentShot + 1) + ", retry");
            main.postDelayed(this::takeShot, CAMERA_RETRY_MS);
            return;
        }
        main.postDelayed(() -> {
            if (running && attempt == shotAttempt) {
                DebugLog.append("SEQ", "shot timeout " + (currentShot + 1) + ", retry");
                takeShot();
            }
        }, SHOT_TIMEOUT_MS);
    }

    private void sendMove() {
        if (!running) {
            return;
        }
        settling = true;
        listener.onPhase("云台转动中，目标 "
                + String.format(java.util.Locale.US, "%.2f°", stepDegreesExact));
        if (!gimbal.move(stepDegreesExact, direction, speed)) {
            running = false;
            settling = false;
            listener.onError("云台转动命令发送失败");
        }
    }

    void onGimbalMoveStarted(double degrees, int direction, int speed) {
        if (!running) {
            return;
        }
        settling = true;
        listener.onPhase("云台转动 " + String.format(java.util.Locale.US, "%.0f°", degrees)
                + " · " + GimbalProtocol.speedLabel(speed));
    }

    void onGimbalMoveFinished(GimbalProtocol.Status status) {
        if (!running) {
            return;
        }
        boolean wasPreRoll = preRolling;
        preRolling = false;
        settling = true;
        listener.onPhase(wasPreRoll ? "预转到位，准备拍摄" : "云台已到位，等待画面稳定");
        DebugLog.append("SEQ", "gimbal idle, scheduling shot " + (currentShot + 1)
                + " after " + POST_MOVE_SETTLE_MS + " ms" + (wasPreRoll ? " (pre-roll)" : ""));
        main.postDelayed(() -> {
            settling = false;
            takeShot();
        }, POST_MOVE_SETTLE_MS);
    }

    void onGimbalError(String message) {
        if (!running) {
            return;
        }
        running = false;
        settling = false;
        DebugLog.append("SEQ", "gimbal error: " + message);
        listener.onError(message);
    }

    /** Finish with whatever frames have been accepted; requires at least three. */
    boolean finish() {
        if (!running) {
            return false;
        }
        running = false;
        settling = false;
        if (engine.getAcceptedFrames() < 3) {
            DebugLog.append("SEQ", "finish rejected, only " + engine.getAcceptedFrames() + " frames");
            listener.onError("至少需要 3 张才能拼接");
            return false;
        }
        DebugLog.append("SEQ", "finish with " + engine.getAcceptedFrames() + " frames");
        listener.onPhase("正在拼接全景…");
        if (!engine.finish()) {
            listener.onError("拼接引擎未能启动，请重试");
            return false;
        }
        return true;
    }

    /** Stop scheduling more shots but keep the already accepted frames for stitching. */
    void abort() {
        running = false;
        settling = false;
        shotAttempt++;
        main.removeCallbacksAndMessages(null);
        DebugLog.append("SEQ", "abort, keep " + engine.getAcceptedFrames() + " frames");
    }

    void cancel() {
        running = false;
        settling = false;
        shotAttempt++;
        main.removeCallbacksAndMessages(null);
        DebugLog.append("SEQ", "cancel");
        engine.cancel();
    }

    void reset() {
        running = false;
        settling = false;
        shotAttempt++;
        currentShot = 0;
        main.removeCallbacksAndMessages(null);
    }
}
