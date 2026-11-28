package com.moispano.lite;

import android.os.SystemClock;

/**
 * Detects phone shake / accidental bump / unstable environment. It only produces a hint and
 * never pauses or triggers the camera; the gimbal owns the capture rhythm.
 */
final class StabilityMonitor {
    private static final double GYRO_SHAKE_RAD_PER_SEC = 0.22;
    private static final double ACCEL_BUMP_MPS2 = 1.0;
    private static final double YAW_PITCH_DRIFT_DEG = 2.0;
    private static final double ROLL_DRIFT_DEG = 2.5;
    private static final long BAD_HOLD_MS = 120L;
    private static final long GOOD_HOLD_MS = 700L;
    private static final long QUIET_REBASE_MS = 1_200L;
    private static final long POST_MOVE_SUPPRESS_MS = 700L;

    private boolean baselineSet;
    private boolean stable = true;
    private boolean suppressed;
    private String reason = "画面稳定";
    private double baseYaw;
    private double basePitch;
    private double baseRoll;
    private long badSince;
    private long goodSince;
    private long quietSince;
    private long suppressUntil;

    void reset() {
        baselineSet = false;
        stable = true;
        suppressed = false;
        reason = "画面稳定";
        badSince = 0L;
        goodSince = 0L;
        quietSince = 0L;
        suppressUntil = 0L;
    }

    void update(double gyroMagnitude, double accelerationDeviation,
                double yaw, double pitch, double roll, boolean gimbalMoving, boolean settling,
                boolean gimbalMounted) {
        long now = SystemClock.elapsedRealtime();
        if (gimbalMoving || settling) {
            suppressUntil = now + POST_MOVE_SUPPRESS_MS;
            baselineSet = false;
            badSince = 0L;
            goodSince = 0L;
            quietSince = 0L;
            setStable(true, "云台转动中，暂不检测");
            suppressed = true;
            return;
        }
        if (now < suppressUntil) {
            suppressed = true;
            baselineSet = false;
            setStable(true, "等待云台停稳");
            return;
        }
        suppressed = false;
        if (!baselineSet) {
            baseYaw = yaw;
            basePitch = pitch;
            baseRoll = roll;
            baselineSet = true;
            quietSince = now;
            setStable(true, "画面稳定");
            return;
        }

        boolean quiet = gyroMagnitude < 0.08 && accelerationDeviation < 0.25;
        if (quiet) {
            if (quietSince == 0L) {
                quietSince = now;
            } else if (now - quietSince >= QUIET_REBASE_MS) {
                // Rotation-vector yaw can drift or jump while the phone is completely still.
                // Rebase only after a sustained quiet period so slow real movement still warns.
                baseYaw = yaw;
                basePitch = pitch;
                baseRoll = roll;
                quietSince = now;
                setStable(true, "画面稳定");
                return;
            }
        } else {
            quietSince = 0L;
        }

        double deltaYaw = Math.abs(angleDifference(yaw, baseYaw)) * 180.0 / Math.PI;
        double deltaPitch = Math.abs(pitch - basePitch) * 180.0 / Math.PI;
        double deltaRoll = Math.abs(roll - baseRoll) * 180.0 / Math.PI;
        String cause = null;
        if (gyroMagnitude > GYRO_SHAKE_RAD_PER_SEC) {
            cause = "检测到抖动，建议等画面稳定再拍";
        } else if (accelerationDeviation > ACCEL_BUMP_MPS2) {
            cause = "检测到碰动，请勿触碰手机或云台";
        } else if (!gimbalMounted && (deltaYaw > YAW_PITCH_DRIFT_DEG
                || deltaPitch > YAW_PITCH_DRIFT_DEG)) {
            cause = "手机姿态偏移，请检查是否被碰动";
        } else if (!gimbalMounted && deltaRoll > ROLL_DRIFT_DEG) {
            cause = "手机发生倾斜，请重新放稳";
        }

        if (cause != null) {
            goodSince = 0L;
            if (badSince == 0L) {
                badSince = now;
            } else if (now - badSince >= BAD_HOLD_MS) {
                setStable(false, cause);
            }
        } else {
            badSince = 0L;
            if (!stable) {
                if (goodSince == 0L) {
                    goodSince = now;
                } else if (now - goodSince >= GOOD_HOLD_MS) {
                    baseYaw = yaw;
                    basePitch = pitch;
                    baseRoll = roll;
                    setStable(true, "画面稳定");
                }
            } else {
                baseYaw = yaw;
                basePitch = pitch;
                baseRoll = roll;
            }
        }
    }

    private void setStable(boolean value, String description) {
        if (stable != value) {
            DebugLog.append("SENSOR", (value ? "stable: " : "unstable: ") + description);
        }
        stable = value;
        reason = description;
    }

    boolean isStable() {
        return stable;
    }

    boolean isSuppressed() {
        return suppressed;
    }

    String describe() {
        return reason;
    }

    private static double angleDifference(double left, double right) {
        double difference = left - right;
        while (difference > Math.PI) {
            difference -= Math.PI * 2.0;
        }
        while (difference < -Math.PI) {
            difference += Math.PI * 2.0;
        }
        return difference;
    }
}
