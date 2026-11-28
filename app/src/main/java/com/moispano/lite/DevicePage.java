package com.moispano.lite;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * 云台 — device connection, live telemetry, movement speed and manual nudging.
 * Everything the capture page needs before a shoot is decided here and stored
 * in Prefs, so the two screens never disagree about the plan.
 */
final class DevicePage {

    private final Context c;
    private final MainActivity host;

    private GimbalController gimbal;
    private Chip statePill;
    private TextView stateText;
    private TextView batteryText;
    private TextView rssiText;
    private ActionButton connectAction;
    private TextView hintText;
    private LevelBar levelBar;
    private ActionButton leftNudge;
    private ActionButton rightNudge;

    // 1° was removed: manualMove() hard-codes a 5° nudge, so the setting never reached the gimbal,
    // and startCapture() rejected anything under 5°, so selecting 1° only greyed out the shutter.
    // An option that disables capture and does nothing else is not an option.
    private final int[] stepOptions = {5, 10, 12, 18, 30};
    private final int[] speedOptions = {
            GimbalProtocol.SPEED_10S, GimbalProtocol.SPEED_20S,
            GimbalProtocol.SPEED_40S, GimbalProtocol.SPEED_60S
    };
    private final Chip[] stepChips = new Chip[stepOptions.length];
    private final Chip[] speedChips = new Chip[speedOptions.length];

    DevicePage(Context context, MainActivity host) {
        this.c = context;
        this.host = host;
    }

    View build() {
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout page = W.column(c);
        page.setPadding(T.dp(c, T.PAGE_PAD), T.dp(c, 12), T.dp(c, T.PAGE_PAD), T.dp(c, 96));
        scroll.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = W.row(c);
        LinearLayout titles = W.column(c);
        titles.addView(W.display(c, "云台"));
        TextView sub = W.text(c, "TL-6A · BLE 直连 · 无需账号", T.TS_CAPTION, T.TEXT_2);
        sub.setPadding(0, T.dp(c, 2), 0, 0);
        titles.addView(sub);
        header.addView(titles, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout scan = W.iconButton(c, Glyph.Kind.SCAN, 48, 22, new Runnable() {
            @Override
            public void run() {
                startGimbal();
            }
        });
        header.addView(scan);
        page.addView(header);
        page.addView(W.spacer(c, 18));

        // ---- live status card
        ViewGroup statusCard = W.card(c, 18);
        LinearLayout statusTop = W.row(c);
        FrameLayout bigIcon = new FrameLayout(c);
        bigIcon.setLayoutParams(new LinearLayout.LayoutParams(T.dp(c, 56), T.dp(c, 56)));
        bigIcon.setBackground(Glass.circle(c, true));
        bigIcon.addView(new Glyph(c, Glyph.Kind.GIMBAL, T.ACCENT),
                new FrameLayout.LayoutParams(T.dp(c, 28), T.dp(c, 28), Gravity.CENTER));
        statusTop.addView(bigIcon);
        statusTop.addView(W.spacerH(c, 14));
        LinearLayout nameBox = W.column(c);
        nameBox.addView(W.medium(c, "TL-6A 云台", 16, T.TEXT));
        stateText = W.text(c, "尚未连接", T.TS_CAPTION, T.TEXT_2);
        nameBox.addView(stateText);
        statusTop.addView(nameBox, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statePill = W.chip(c, "未连接", false, null);
        statePill.setClickable(false);
        statusTop.addView(statePill);
        statusCard.addView(statusTop);

        statusCard.addView(W.spacer(c, 16));
        LinearLayout levelRow = W.row(c);
        batteryText = W.text(c, "电量 --", T.TS_CAPTION, T.TEXT_2);
        levelRow.addView(batteryText, W.margin(T.dp(c, 74), ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, T.dp(c, 10), 0));
        levelBar = new LevelBar(c);
        levelRow.addView(levelBar, W.lp(0, T.dp(c, 6), 1f));
        statusCard.addView(levelRow);
        statusCard.addView(W.spacer(c, 8));
        rssiText = W.text(c, "信号 --", T.TS_CAPTION, T.TEXT_3);
        statusCard.addView(rssiText);

        statusCard.addView(W.spacer(c, 16));
        connectAction = W.action(c, "扫描并连接", W.Style.PRIMARY);
        connectAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                if (gimbal != null && gimbal.isReady()) {
                    disconnect();
                } else {
                    startGimbal();
                }
            }
        });
        statusCard.addView(connectAction, W.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        hintText = W.text(c, "连接后相机与云台可同时工作：云台串行转动，相机逐帧拍摄。",
                T.TS_CAPTION, T.TEXT_3);
        hintText.setPadding(0, T.dp(c, 10), 0, 0);
        hintText.setMaxLines(3);
        statusCard.addView(hintText);
        page.addView(statusCard);
        page.addView(W.spacer(c, T.GAP));

        // ---- movement plan
        ViewGroup plan = W.card(c, 16);
        LinearLayout planHead = W.row(c);
        planHead.addView(W.medium(c, "拍摄步进", T.TS_SECTION, T.TEXT),
                W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView shots = W.text(c, "", T.TS_CAPTION, T.ACCENT);
        planHead.addView(shots);
        plan.addView(planHead);
        plan.addView(W.spacer(c, 10));

        LinearLayout stepRow = W.row(c);
        for (int i = 0; i < stepOptions.length; i++) {
            final int index = i;
            Chip chip = W.chip(c, stepOptions[i] + "°", stepOptions[i] == Prefs.step(c),
                    new Runnable() {
                        @Override
                        public void run() {
                            Prefs.step(c, stepOptions[index]);
                            paintStepChips();
                        }
                    });
            stepChips[i] = chip;
            chip.setPadding(T.dp(c, 2), T.dp(c, 10), T.dp(c, 2), T.dp(c, 10));
            chip.setTextSize(T.TS_CAPTION);
            LinearLayout.LayoutParams stepParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            stepParams.setMargins(0, 0, T.dp(c, 5), 0);
            stepRow.addView(chip, stepParams);
        }
        plan.addView(stepRow);
        TextView stepNote = W.text(c,
                "一圈 = 360° ÷ 步进。步进 5° → 72 张，18° → 20 张，30° → 12 张。",
                T.TS_CAPTION, T.TEXT_3);
        stepNote.setPadding(0, T.dp(c, 8), 0, 0);
        stepNote.setMaxLines(3);
        plan.addView(stepNote);

        plan.addView(W.spacer(c, 16));
        plan.addView(W.medium(c, "转动速度", T.TS_SECTION, T.TEXT));
        plan.addView(W.spacer(c, 10));
        LinearLayout speedRow = W.row(c);
        for (int i = 0; i < speedOptions.length; i++) {
            final int index = i;
            Chip chip = W.chip(c, speedSeconds(speedOptions[i]) + "s",
                    speedOptions[i] == Prefs.speed(c), new Runnable() {
                        @Override
                        public void run() {
                            Prefs.speed(c, speedOptions[index]);
                            paintSpeedChips();
                        }
                    });
            speedChips[i] = chip;
            speedRow.addView(chip, W.margin(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, T.dp(c, 6), 0));
        }
        plan.addView(speedRow);
        TextView speedNote = W.text(c, "速度是一整圈的时间；越慢越稳，也越耗时。",
                T.TS_CAPTION, T.TEXT_3);
        speedNote.setPadding(0, T.dp(c, 8), 0, 0);
        plan.addView(speedNote);
        page.addView(plan);
        page.addView(W.spacer(c, T.GAP));

        // ---- test nudge
        // Deliberately NOT a copy of the capture screen's manual panel. That one exists so you can
        // aim the start angle while watching the viewfinder; this one is a device check - "does the
        // head turn, and does it turn the direction the label says" - which is what you want right
        // after pairing. The old copy explained the capture screen's workflow, which is a manual
        // for a different page.
        ViewGroup manual = W.card(c, 16);
        manual.addView(W.medium(c, "试转一下", T.TS_SECTION, T.TEXT));
        TextView manualNote = W.text(c,
                "连上后先确认云台能动、方向没接反。拍摄时的起始方向在取景页调，那里能看着画面。",
                T.TS_CAPTION, T.TEXT_3);
        manualNote.setPadding(0, T.dp(c, 6), 0, 0);
        manualNote.setMaxLines(3);
        manual.addView(manualNote);
        manual.addView(W.spacer(c, 12));

        LinearLayout nudgeRow = W.row(c);
        leftNudge = W.action(c, "左转 5°", W.Style.GLASS);
        leftNudge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                nudge(true);
            }
        });
        nudgeRow.addView(leftNudge, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rightNudge = W.action(c, "右转 5°", W.Style.GLASS);
        rightNudge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                nudge(false);
            }
        });
        LinearLayout.LayoutParams rightNudgeParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightNudgeParams.setMargins(T.dp(c, 10), 0, 0, 0);
        nudgeRow.addView(rightNudge, rightNudgeParams);
        manual.addView(nudgeRow);
        page.addView(manual);

        paintStepChips();
        paintSpeedChips();
        paintConnection();
        return scroll;
    }

    private void paintStepChips() {
        for (int i = 0; i < stepChips.length; i++) {
            styleChoice(stepChips[i], stepOptions[i] == Prefs.step(c));
        }
    }

    private void paintSpeedChips() {
        for (int i = 0; i < speedChips.length; i++) {
            styleChoice(speedChips[i], speedOptions[i] == Prefs.speed(c));
        }
    }

    private void styleChoice(Chip chip, boolean on) {
        // Delegates to Chip.restyle(). This used to paint the plate itself with
        // Glass.pillSelected / Glass.pill at R_PILL, which silently overrode the chip's own 8dp
        // corner radius and put every chip back to a capsule.
        chip.restyle(on);
    }

    private void startGimbal() {
        if (!host.ensureBlePermissions()) {
            return;
        }
        if (!c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            Toast.makeText(c, "本机不支持蓝牙低功耗", Toast.LENGTH_LONG).show();
            return;
        }
        if (gimbal == null) {
            gimbal = new GimbalController(c, listener);
        }
        stateText.setText("正在扫描 TL-6A…");
        gimbal.startScan();
        paintConnection();
    }

    private void disconnect() {
        if (gimbal != null) {
            gimbal.disconnect();
            gimbal = null;
        }
        stateText.setText("已断开");
        paintConnection();
    }

    void pause() {
        if (gimbal != null) {
            gimbal.disconnect();
            gimbal = null;
        }
        if (stateText != null) {
            stateText.setText("尚未连接");
            paintConnection();
        }
    }

    void resume() {
        paintConnection();
    }

    private void paintConnection() {
        if (statePill == null) {
            return;
        }
        boolean ready = gimbal != null && gimbal.isReady();
        boolean busy = gimbal != null && gimbal.isMoving();
        if (ready) {
            statePill.setText("已连接");
            // Connected is the primary state, so it gets the filled primary pill.
            statePill.setTextColor(T.ON_ACCENT);
            statePill.setBackground(Glass.accentPill(c));
        } else if (busy) {
            statePill.setText("转动中");
            statePill.setTextColor(T.ACCENT);
            statePill.setBackground(Glass.pillSelected(c));
        } else if (gimbal != null) {
            statePill.setText("连接中");
            statePill.setTextColor(T.ACCENT);
            statePill.setBackground(Glass.pillSelected(c));
        } else {
            statePill.setText("未连接");
            statePill.setTextColor(T.TEXT_3);
            statePill.setBackground(Glass.pill(c));
        }
        connectAction.setText(ready ? "断开云台" : "扫描并连接");
        // M3: the ready state is a secondary action (tonal), connecting is the primary one.
        connectAction.setTextColor(ready ? T.ON_TONAL : T.ON_ACCENT);
        connectAction.setBackground(Glass.ripple(c,
                ready ? Glass.tonalPill(c) : Glass.accentPill(c), (int) T.R_PILL));
        int battery = gimbal == null ? -1 : gimbal.getBattery();
        batteryText.setText(battery < 0 ? "电量 --" : "电量 " + battery + "%");
        levelBar.setLevel(battery < 0 ? 0 : battery);
        rssiText.setText(gimbal == null || gimbal.getRssi() == 0
                ? "信号 --" : "信号 " + gimbal.getRssi() + " dBm");
        boolean canNudge = ready && !busy;
        leftNudge.setEnabled(canNudge);
        rightNudge.setEnabled(canNudge);
        // setEnabled(false) already dims the label via the framework's own state list; stacking
        // setAlpha(0.5) on top dropped it to a quarter opacity, which read as "text missing"
        // rather than "control unavailable".
        leftNudge.setTextColor(canNudge ? T.TEXT : T.TEXT_3);
        rightNudge.setTextColor(canNudge ? T.TEXT : T.TEXT_3);
        if (stateText != null) {
            stateText.setText(gimbal == null ? "尚未连接" : gimbal.getStateLabel());
        }
    }

    private void nudge(boolean left) {
        if (gimbal == null || !gimbal.isReady()) {
            Toast.makeText(c, "请先连接云台", Toast.LENGTH_SHORT).show();
            return;
        }
        if (gimbal.isMoving()) {
            Toast.makeText(c, "请等本次转动完成", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!gimbal.move(5, left ? GimbalProtocol.DIR_LEFT : GimbalProtocol.DIR_RIGHT,
                Prefs.speed(c))) {
            Toast.makeText(c, "云台命令发送失败", Toast.LENGTH_SHORT).show();
        }
    }

    private int speedSeconds(int speed) {
        switch (speed) {
            case GimbalProtocol.SPEED_10S:
                return 10;
            case GimbalProtocol.SPEED_40S:
                return 40;
            case GimbalProtocol.SPEED_60S:
                return 60;
            default:
                return 20;
        }
    }

    private final GimbalController.Listener listener = new GimbalController.Listener() {
        @Override
        public void onScanStarted() {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    stateText.setText("正在扫描 TL-6A…");
                    paintConnection();
                }
            });
        }

        @Override
        public void onDeviceFound(final String name, final int rssi) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    stateText.setText("发现 " + name + "，正在连接…");
                }
            });
        }

        @Override
        public void onStateChanged(int state, String label) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onReady(int battery) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onBattery(int percent) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onRssi(int rssi) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onMoveStarted(double degrees, int direction, int speed) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onStatus(GimbalProtocol.Status status) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onMoveFinished(GimbalProtocol.Status status) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    paintConnection();
                }
            });
        }

        @Override
        public void onError(final String message) {
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    hintText.setText(message);
                    Toast.makeText(c, message, Toast.LENGTH_SHORT).show();
                    paintConnection();
                }
            });
        }
    };

    /** Thin battery meter with a glass track. */
    private static final class LevelBar extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int level;

        LevelBar(Context c) {
            super(c);
            track.setColor(T.TRACK);
            bar.setColor(T.ACCENT);
        }

        void setLevel(int level) {
            this.level = Math.max(0, Math.min(100, level));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float h = getHeight();
            float r = h / 2f;
            rect.set(0, 0, getWidth(), h);
            canvas.drawRoundRect(rect, r, r, track);
            if (level > 0) {
                rect.set(0, 0, Math.max(h, getWidth() * level / 100f), h);
                canvas.drawRoundRect(rect, r, r, bar);
            }
        }
    }

    static String fmt(double v) {
        return String.format(Locale.US, "%.0f", v);
    }
}
