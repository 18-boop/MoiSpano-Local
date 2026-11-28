package com.moispano.lite;

import java.util.Locale;

/** Wire format of the TL-6A gimbal, reverse-engineered from libcorenew.so. */
final class GimbalProtocol {
    static final String SERVICE_UUID = "00001910-0000-1000-8000-00805f9b34fb";
    static final String COMMAND_UUID = "0000fff1-0000-1000-8000-00805f9b34fb";
    static final String STATUS_UUID = "0000fff4-0000-1000-8000-00805f9b34fb";
    static final String CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb";
    static final String BATTERY_UUID = "00002a19-0000-1000-8000-00805f9b34fb";
    static final int FRAME_SIZE = 17;

    static final int SPEED_20S = 0;
    static final int SPEED_40S = 1;
    static final int SPEED_60S = 2;
    static final int SPEED_10S = 3;

    /**
     * Direction byte 8: two values, opposite rotations - and nothing more.
     *
     * <p>The protocol does not say which value is clockwise. The reverse-engineering pass recorded
     * this explicitly as unverified ("方向字节对应的物理顺时针/逆时针未做视觉标定"), and
     * libcorenew.so carries no left/right/winding strings at all. So "left" and "right" below are a
     * UI calibration, not a protocol fact - they are what the operator sees in the viewfinder.
     *
     * <p>Calibrated 2026-11-25 on TL-6A with the logo facing the operator: the old mapping
     * (left -> 0) turned the head the opposite way on screen, so the two are swapped here. If a head
     * is ever mounted the other way round, these two constants are the only thing to flip.
     *
     * <p>Panorama capture never uses these - CaptureSequence sends 0 throughout, which is the same
     * value the original app sends for a normal sweep, and a pan only needs one consistent winding.
     */
    static final int DIR_LEFT = 1;
    static final int DIR_RIGHT = 0;

    private GimbalProtocol() {
    }

    static int angleTick(double degrees) {
        int tick = (int) Math.round(degrees / 360.0 * 4096.0);
        return Math.max(0, Math.min(0xFFFF, tick));
    }

    static double tickAngle(int tick) {
        return tick * 360.0 / 4096.0;
    }

    static byte[] command(double degrees, int direction, int speed) {
        int tick = angleTick(degrees);
        return new byte[]{
                0x11, 0x01, 0x55, 0x01, 0x02, 0x08,
                (byte) ((tick >> 8) & 0xFF), (byte) (tick & 0xFF),
                (byte) (direction & 0x01), (byte) (speed & 0x03),
                (byte) 0x88, (byte) 0x88, 0x00, 0x00, 0x00, 0x0D, 0x0A
        };
    }

    static Status parseStatus(byte[] value) {
        if (value == null || value.length < FRAME_SIZE
                || (value[0] & 0xFF) != 0x11 || (value[1] & 0xFF) != 0x10) {
            return null;
        }
        int tick = ((value[6] & 0xFF) << 8) | (value[7] & 0xFF);
        return new Status(tick, value[8] & 0x01, value[9] & 0x03, value[10] & 0xFF,
                value.length, System.currentTimeMillis());
    }

    static String speedLabel(int speed) {
        switch (speed) {
            case SPEED_10S:
                return "10 秒/圈";
            case SPEED_20S:
                return "20 秒/圈";
            case SPEED_40S:
                return "40 秒/圈";
            case SPEED_60S:
                return "60 秒/圈";
            default:
                return "未知速度";
        }
    }

    static String hex(byte[] value) {
        if (value == null) {
            return "-";
        }
        StringBuilder builder = new StringBuilder(value.length * 3);
        for (int i = 0; i < value.length; i++) {
            if (i > 0) {
                builder.append(' ');
            }
            builder.append(String.format(Locale.US, "%02X", value[i] & 0xFF));
        }
        return builder.toString();
    }

    static final class Status {
        final int tick;
        final int direction;
        final int speed;
        final int state;
        final int length;
        final long receivedAt;

        Status(int tick, int direction, int speed, int state, int length, long receivedAt) {
            this.tick = tick;
            this.direction = direction;
            this.speed = speed;
            this.state = state;
            this.length = length;
            this.receivedAt = receivedAt;
        }

        boolean isMoving() {
            return state == 0x01;
        }

        boolean isIdle() {
            return state == 0x02;
        }

        double angleDegrees() {
            return tickAngle(tick);
        }

        String describe() {
            return "角度 " + String.format(Locale.US, "%.2f°", angleDegrees())
                    + " · 方向 " + direction + " · " + speedLabel(speed)
                    + " · " + (isMoving() ? "运动中" : isIdle() ? "到位/空闲" : "状态 " + state);
        }
    }
}
