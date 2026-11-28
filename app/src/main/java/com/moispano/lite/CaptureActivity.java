package com.moispano.lite;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CaptureActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 61;
    private static final int COLOR_WARNING = Color.rgb(255, 183, 77);

    private android.view.TextureView textureView;
    private Camera2Controller camera;
    private SensorBridge sensors;
    private StitchEngine engine;
    private GimbalController gimbal;
    private CaptureSequence sequence;
    private StabilityMonitor stability;
    private File output;

    private TextView status;
    private TextView detail;
    private TextView planText;
    private TextView gimbalStatusText;
    private TextView stabilityText;
    private ThinProgress progress;
    private ShutterButton startButton;
    private ActionButton finishButton;
    private ActionButton connectButton;
    private ActionButton leftButton;
    private ActionButton rightButton;
    private Chip stepButton;
    private Chip speedButton;
    private Chip lensButton;
    private Chip ratioButton;
    private Chip resolutionButton;
    private LinearLayout manualPanel;
    private LinearLayout presetRow;
    private LinearLayout chipBar;
    private LinearLayout drawer;
    private Chip chipStep;
    private Chip chipSpeed;
    private Chip chipLens;
    private Chip chipRatio;
    private Chip chipRes;
    private Chip chipEngine;
    private Chip chipMode;
    private int openDrawerKind = -1;

    private static final int P_STEP = 1;
    private static final int P_SPEED = 2;
    private static final int P_LENS = 3;
    private static final int P_RATIO = 4;
    private static final int P_RES = 5;
    private static final int P_ENGINE = 6;
    private static final int P_MODE = 7;
    private W.Segmented gradeSegment;
    private Chip sheetPresetFastButton;
    private Chip sheetPresetBalancedButton;
    private Chip sheetPresetQualityButton;
    private ActionButton engineButton;
    private ActionButton qualityButton;
    private View settingsButton;
    private Chip autoModeButton;
    private Chip manualModeButton;
    private TextView manualAngleText;
    private Dialog settingsSheet;

    private boolean engineReady;
    private boolean captureActive;
    private boolean resultOpened;
    private boolean activityResumed;
    private boolean manualGimbal;
    private volatile long lastStabilityUiMs;
    private volatile long lastSensorLogMs;
    private String pendingDebugCommand;
    private int debugStepOverride;

    private int presetIndex = 1;
    private int stepIndex = 3;
    private int speedIndex = 1;
    private int lensIndex = 0;
    private int aspectIndex = 0;
    private int resolutionIndex = 0;
    private boolean preferOpenCv = true;
    private String currentEngineName = "DMD 原生引擎";
    private Camera2Controller engineCamera;
    private List<Camera2Controller.LensInfo> lensOptions = new ArrayList<>();

    private final int[] stepOptions = {5, 10, 12, 18, 30};
    private final int[] presetStepOptions = {30, 18, 12};
    private final int[] presetSpeedOptions = {
            GimbalProtocol.SPEED_10S,
            GimbalProtocol.SPEED_20S,
            GimbalProtocol.SPEED_40S
    };
    private final int[] speedOptions = {
            GimbalProtocol.SPEED_10S,
            GimbalProtocol.SPEED_20S,
            GimbalProtocol.SPEED_40S,
            GimbalProtocol.SPEED_60S
    };
    private final String[] aspectLabels = {"16:9", "4:3"};
    private final double[] aspectValues = {16.0 / 9.0, 4.0 / 3.0};
    private final String[] resolutionLabels = {"1080P", "720P"};
    private final int[] resolutionLongSides = {1920, 1280};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.applyStyle(this);
        DebugLog.init(this);
        manualGimbal = Prefs.manualGimbal(this);
        presetIndex = Prefs.preset(this);
        int savedStep = indexOfStep(Prefs.step(this));
        stepIndex = savedStep < 0 ? indexOfStep(18) : savedStep;
        speedIndex = Math.max(0, indexOfSpeed(Prefs.speed(this)));
        aspectIndex = Prefs.aspect(this);
        resolutionIndex = Prefs.resolution(this);
        lensIndex = Prefs.lens(this);
        preferOpenCv = Prefs.openCv(this);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        pendingDebugCommand = getIntent() == null ? null : getIntent().getStringExtra("debug_cmd");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stability = new StabilityMonitor();
        buildInterface();
        ensurePermissions();
    }

    private void buildInterface() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        textureView = new android.view.TextureView(this);
        root.addView(textureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updatePreviewAspect();

        // ---- top glass row: back · gimbal state · parameters
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(T.dp(this, 12), T.dp(this, 10), T.dp(this, 12), T.dp(this, 10));
        top.addView(W.iconButton(this, Glyph.Kind.BACK, 44, 20, new Runnable() {
            @Override
            public void run() {
                onBackPressed();
            }
        }));
        gimbalStatusText = W.medium(this, "云台 · 连接中", 11, T.TEXT_2);
        gimbalStatusText.setGravity(Gravity.CENTER);
        gimbalStatusText.setSingleLine(true);
        gimbalStatusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        gimbalStatusText.setBackground(Glass.pill(this));
        gimbalStatusText.setPadding(T.dp(this, 14), 0, T.dp(this, 14), 0);
        LinearLayout.LayoutParams gimbalParams = new LinearLayout.LayoutParams(0, T.dp(this, 34), 1f);
        gimbalParams.setMargins(T.dp(this, 8), 0, T.dp(this, 8), 0);
        top.addView(gimbalStatusText, gimbalParams);
        settingsButton = W.iconButton(this, Glyph.Kind.SETTINGS, 44, 20, new Runnable() {
            @Override
            public void run() {
                showSettingsSheet();
            }
        });
        top.addView(settingsButton);
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(top, topParams);
        Insets.padSystemBars(top, true, false, 6, 0);

        // ---- stability pill floating under the top row
        FrameLayout stabilityWrap = new FrameLayout(this);
        stabilityText = W.medium(this, "稳定提示待传感器就绪", 11, T.TEXT_2);
        stabilityText.setGravity(Gravity.CENTER);
        stabilityText.setSingleLine(true);
        stabilityText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        stabilityText.setBackground(Glass.pill(this));
        stabilityText.setPadding(T.dp(this, 14), T.dp(this, 7), T.dp(this, 14), T.dp(this, 7));
        stabilityWrap.addView(stabilityText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));
        FrameLayout.LayoutParams stabilityParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(stabilityWrap, stabilityParams);
        Insets.padSystemBars(stabilityWrap, true, false, 64, 0);

        // ---- bottom console: an M3 filled surface. This used to be a blur over the live
        //      preview in glass mode; the console is content, and content is opaque in M3.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(T.dp(this, 18), T.dp(this, 14), T.dp(this, 18), T.dp(this, 16));
        bottom.setBackground(Glass.card(this, 28));
        View bottomShell = bottom;

        presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.VERTICAL);
        gradeSegment = new W.Segmented(this, new String[]{"快速", "均衡", "质量"}, presetIndex,
                new W.OnSegment() {
                    @Override
                    public void onSegment(int index) {
                        applyPreset(index);
                    }
                });
        presetRow.addView(gradeSegment, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(presetRow);
        bottom.addView(W.spacer(this, 10));

        status = W.bold(this, "正在准备相机…", 22, T.TEXT);
        status.setGravity(Gravity.CENTER);
        bottom.addView(status);
        bottom.addView(W.spacer(this, 4));

        detail = W.text(this, "云台连接后开始拍摄", 12, T.TEXT_2);
        detail.setGravity(Gravity.CENTER);
        detail.setMaxLines(2);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bottom.addView(detail);

        planText = W.text(this, "", 11, T.TEXT_3);
        planText.setGravity(Gravity.CENTER);
        planText.setPadding(0, T.dp(this, 4), 0, 0);
        bottom.addView(planText);

        progress = new ThinProgress(this);
        progress.setMax(20);
        progress.setProgress(0);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, T.dp(this, 5));
        progressParams.setMargins(0, T.dp(this, 12), 0, T.dp(this, 4));
        bottom.addView(progress, progressParams);

        // ---- parameter bar: one compact row of current values; tap a chip to
        //      expand that group inline, pick an option, and it folds away again.
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        // OVER_SCROLL_NEVER kept the row from hinting that it scrolls; the last chip just looked
        // chopped off at the card edge. Let the edge glow instead.
        chipScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        // Fading edge is the standard affordance for "there is more this way" and costs nothing.
        chipScroll.setHorizontalFadingEdgeEnabled(true);
        chipScroll.setFadingEdgeLength(T.dp(this, 28));
        chipScroll.setClipToPadding(false);
        chipBar = W.row(this);
        chipScroll.addView(chipBar, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams chipBarParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipBarParams.setMargins(0, T.dp(this, 10), 0, 0);
        bottom.addView(chipScroll, chipBarParams);

        drawer = W.column(this);
        drawer.setVisibility(View.GONE);
        LinearLayout.LayoutParams drawerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drawerParams.setMargins(0, T.dp(this, 10), 0, 0);
        bottom.addView(drawer, drawerParams);

        manualPanel = new LinearLayout(this);
        manualPanel.setOrientation(LinearLayout.VERTICAL);
        manualAngleText = W.text(this, "手动方向 · 当前 -- · 按快门从此方向开始", 11, T.TEXT_2);
        manualAngleText.setGravity(Gravity.CENTER);
        manualPanel.addView(manualAngleText);
        manualPanel.addView(W.spacer(this, 8));
        LinearLayout manualRow = W.row(this);
        leftButton = W.action(this, "左 5°", W.Style.GLASS);
        leftButton.setTextSize(T.TS_BODY);
        leftButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                manualMove(GimbalProtocol.DIR_LEFT);
            }
        });
        manualRow.addView(leftButton, new LinearLayout.LayoutParams(0, T.dp(this, 44), 1f));
        rightButton = W.action(this, "右 5°", W.Style.GLASS);
        rightButton.setTextSize(T.TS_BODY);
        rightButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                manualMove(GimbalProtocol.DIR_RIGHT);
            }
        });
        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, T.dp(this, 44), 1f);
        rightParams.setMargins(T.dp(this, 8), 0, 0, 0);
        manualRow.addView(rightButton, rightParams);
        manualPanel.addView(manualRow);
        manualPanel.setVisibility(View.GONE);
        bottom.addView(manualPanel);
        bottom.addView(W.spacer(this, 8));

        LinearLayout actions = W.column(this);
        actions.setGravity(Gravity.CENTER_HORIZONTAL);
        startButton = new ShutterButton(this, new Runnable() {
            @Override
            public void run() {
                startCapture();
            }
        });
        startButton.setEnabled(false);
        LinearLayout.LayoutParams shutterParams = new LinearLayout.LayoutParams(
                T.dp(this, 84), T.dp(this, 84));
        shutterParams.gravity = Gravity.CENTER_HORIZONTAL;
        shutterParams.topMargin = T.dp(this, 10);
        actions.addView(startButton, shutterParams);
        finishButton = W.action(this, "完成并拼接", W.Style.PRIMARY);
        finishButton.setVisibility(View.GONE);
        finishButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finishCapture(false);
            }
        });
        LinearLayout.LayoutParams finishParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        finishParams.setMargins(0, T.dp(this, 8), 0, 0);
        actions.addView(finishButton, finishParams);
        bottom.addView(actions);

        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        bottomParams.setMargins(T.dp(this, 12), 0, T.dp(this, 12), T.dp(this, 10));
        root.addView(bottomShell, bottomParams);
        Insets.padSystemBars(bottom, false, true, 0, 6);

        setContentView(root);
        buildParamChips();
        updatePresetButtons();
        updateManualVisibility();
    }

    private Chip sheetButton(String label) {
        Chip button = W.chip(this, label, false, null);
        button.setTextSize(T.TS_BODY);
        return button;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, T.dp(this, 40), 1f);
        params.setMargins(T.dp(this, 3), 0, T.dp(this, 3), 0);
        return params;
    }

    private void applyPreset(int index) {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        presetIndex = Math.max(0, Math.min(2, index));
        stepIndex = Math.max(0, indexOfStep(presetStepOptions[presetIndex]));
        speedIndex = Math.max(0, indexOfSpeed(presetSpeedOptions[presetIndex]));
        // The gear used to force the engine as well (balanced/quality -> OpenCV).  Measured on
        // this device DMD stitches 30 frames in ~1.5 s and keeps a wider latitude band than the
        // 20-frame setting, while OpenCV needs 17-29 s for the same run, so the gear now only
        // picks frame count / step / gimbal speed and the engine stays wherever the user put it.
        Prefs.preset(this, presetIndex);
        Prefs.step(this, stepOptions[stepIndex]);
        Prefs.speed(this, speedOptions[speedIndex]);
        updateManualLabels();
        updatePresetButtons();
        detail.setText(presetIndex == 0 ? "快速：12 帧，快转，动态人物可能重影"
                : presetIndex == 1 ? "均衡：20 帧，画质与时间折中"
                : "质量：30 帧，视野最全，适合静物和建筑");
    }

    private void updatePresetButtons() {
        if (gradeSegment != null) {
            gradeSegment.setSelectedSilently(presetIndex);
        }
        styleChoice(sheetPresetFastButton, presetIndex == 0);
        styleChoice(sheetPresetBalancedButton, presetIndex == 1);
        styleChoice(sheetPresetQualityButton, presetIndex == 2);
    }

    private void styleChoice(Chip button, boolean selected) {
        if (button == null) {
            return;
        }
        // Delegates to Chip.restyle() - see the note in DevicePage. Painting the plate here with
        // R_PILL is what kept these chips looking like capsules after the chip was fixed.
        button.restyle(selected);
    }

    // ------------------------------------------------------------------ 折叠参数条

    /** Builds the compact row of current values that expands one group at a time. */
    private void buildParamChips() {
        if (chipBar == null) {
            return;
        }
        chipBar.removeAllViews();
        chipStep = addParamChip(P_STEP);
        chipSpeed = addParamChip(P_SPEED);
        chipLens = addParamChip(P_LENS);
        chipRatio = addParamChip(P_RATIO);
        chipRes = addParamChip(P_RES);
        chipEngine = addParamChip(P_ENGINE);
        chipMode = addParamChip(P_MODE);
        refreshParamChips();
    }

    private Chip addParamChip(final int kind) {
        Chip chip = W.chip(this, "", false, new Runnable() {
            @Override
            public void run() {
                openParamDrawer(kind);
            }
        });
        chip.setTextSize(12f);
        chip.setPadding(T.dp(this, 12), T.dp(this, 7), T.dp(this, 12), T.dp(this, 7));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, T.dp(this, 6), 0);
        chipBar.addView(chip, params);
        return chip;
    }

    private void refreshParamChips() {
        if (chipStep == null) {
            return;
        }
        chipStep.setText(stepOptions[stepIndex] + "°");
        chipSpeed.setText(speedSeconds(speedOptions[speedIndex]) + "s");
        chipLens.setText(currentLensLabel());
        chipRatio.setText(aspectLabels[aspectIndex]);
        chipRes.setText(resolutionLabels[resolutionIndex]);
        chipEngine.setText(preferOpenCv ? "OpenCV" : "DMD");
        chipMode.setText(manualGimbal ? "手动" : "自动");
        paintParamChip(chipStep, openDrawerKind == P_STEP);
        paintParamChip(chipSpeed, openDrawerKind == P_SPEED);
        paintParamChip(chipLens, openDrawerKind == P_LENS);
        paintParamChip(chipRatio, openDrawerKind == P_RATIO);
        paintParamChip(chipRes, openDrawerKind == P_RES);
        paintParamChip(chipEngine, openDrawerKind == P_ENGINE);
        paintParamChip(chipMode, openDrawerKind == P_MODE);
    }

    private void paintParamChip(Chip chip, boolean active) {
        if (chip == null) {
            return;
        }
        chip.setBackground(active ? Glass.pillSelected(this)
                : Glass.ripple(this, Glass.pill(this), (int) T.R_PILL));
        chip.setTextColor(active ? T.ON_TONAL : T.TEXT_2);
        chip.setTypeface(active ? T.medium() : T.regular());
    }

    private void openParamDrawer(int kind) {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        if (openDrawerKind == kind) {
            closeParamDrawer(true);
            return;
        }
        openDrawerKind = kind;
        drawer.removeAllViews();
        drawer.addView(buildDrawerContent(kind));
        drawer.setVisibility(View.VISIBLE);
        drawer.setAlpha(0f);
        drawer.setTranslationY(T.dp(this, 6));
        drawer.animate().alpha(1f).translationY(0f).setDuration(160).start();
        refreshParamChips();
        updateManualVisibility();
    }

    private void closeParamDrawer(boolean animateOut) {
        openDrawerKind = -1;
        if (drawer == null) {
            return;
        }
        drawer.animate().cancel();
        if (animateOut) {
            drawer.animate().alpha(0f).translationY(T.dp(this, 6)).setDuration(120)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            drawer.setVisibility(View.GONE);
                        }
                    }).start();
        } else {
            drawer.setVisibility(View.GONE);
        }
        refreshParamChips();
    }

    /** Pick → apply → the drawer folds straight back to one row. */
    private void pickAndFold(final Runnable apply) {
        apply.run();
        if (drawer != null) {
            drawer.postDelayed(new Runnable() {
                @Override
                public void run() {
                    closeParamDrawer(true);
                }
            }, 170L);
        }
    }

    private String drawerTitle(int kind) {
        switch (kind) {
            case P_STEP:
                return "拍摄步进";
            case P_SPEED:
                return "转动速度";
            case P_LENS:
                return "后置镜头";
            case P_RATIO:
                return "画幅比例";
            case P_RES:
                return "拍摄分辨率";
            case P_ENGINE:
                return "拼接引擎";
            case P_MODE:
                return "云台模式";
            default:
                return "参数";
        }
    }

    private View buildDrawerContent(int kind) {
        LinearLayout box = W.column(this);
        box.setBackground(Glass.card(this, 20));
        box.setPadding(T.dp(this, 14), T.dp(this, 12), T.dp(this, 14), T.dp(this, 12));

        LinearLayout head = W.row(this);
        head.addView(W.medium(this, drawerTitle(kind), T.TS_BODY, T.TEXT),
                W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Chip fold = W.chip(this, "收起", false, new Runnable() {
            @Override
            public void run() {
                closeParamDrawer(true);
            }
        });
        fold.setTextSize(T.TS_CAPTION);
        fold.setPadding(T.dp(this, 10), T.dp(this, 5), T.dp(this, 10), T.dp(this, 5));
        head.addView(fold);
        box.addView(head);
        box.addView(W.spacer(this, 8));

        LinearLayout options = W.row(this);
        switch (kind) {
            case P_STEP: {
                String[] labels = new String[stepOptions.length];
                for (int i = 0; i < stepOptions.length; i++) {
                    labels[i] = stepOptions[i] + "°";
                }
                addOptionChips(options, labels, stepIndex, new OnOption() {
                    @Override
                    public void onOption(int i) {
                        stepIndex = i;
                        presetIndex = -1;
                        Prefs.step(CaptureActivity.this, stepOptions[i]);
                        updateManualLabels();
                        updatePresetButtons();
                    }
                });
                break;
            }
            case P_SPEED: {
                String[] labels = new String[speedOptions.length];
                for (int i = 0; i < speedOptions.length; i++) {
                    labels[i] = speedSeconds(speedOptions[i]) + "s";
                }
                addOptionChips(options, labels, speedIndex, new OnOption() {
                    @Override
                    public void onOption(int i) {
                        speedIndex = i;
                        presetIndex = -1;
                        Prefs.speed(CaptureActivity.this, speedOptions[i]);
                        if (sequence != null) {
                            sequence.setManualSpeed(speedOptions[i]);
                        }
                        updateManualLabels();
                        updatePresetButtons();
                    }
                });
                break;
            }
            case P_LENS: {
                if (lensOptions.isEmpty()) {
                    box.addView(W.text(this, "相机尚未就绪，稍后再试", T.TS_CAPTION, T.TEXT_3));
                    break;
                }
                String[] labels = new String[lensOptions.size()];
                for (int i = 0; i < lensOptions.size(); i++) {
                    labels[i] = lensOptions.get(i).label;
                }
                addOptionChips(options, labels, Math.min(lensIndex, labels.length - 1),
                        new OnOption() {
                            @Override
                            public void onOption(int i) {
                                lensIndex = i;
                                Prefs.lens(CaptureActivity.this, i);
                                restartCameraForSettings();
                                updatePlanLabels();
                            }
                        });
                break;
            }
            case P_RATIO:
                addOptionChips(options, aspectLabels, aspectIndex, new OnOption() {
                    @Override
                    public void onOption(int i) {
                        aspectIndex = i;
                        Prefs.aspect(CaptureActivity.this, i);
                        updatePreviewAspect();
                        updatePlanLabels();
                    }
                });
                break;
            case P_RES:
                addOptionChips(options, resolutionLabels, resolutionIndex, new OnOption() {
                    @Override
                    public void onOption(int i) {
                        resolutionIndex = i;
                        Prefs.resolution(CaptureActivity.this, i);
                        restartCameraForSettings();
                        updatePlanLabels();
                    }
                });
                break;
            case P_ENGINE:
                addOptionChips(options, new String[]{"DMD 原生", "OpenCV 姿态"},
                        preferOpenCv ? 1 : 0, new OnOption() {
                            @Override
                            public void onOption(int i) {
                                setEngineMode(i == 1);
                            }
                        });
                break;
            case P_MODE:
                addOptionChips(options, new String[]{"自动", "手动"},
                        manualGimbal ? 1 : 0, new OnOption() {
                            @Override
                            public void onOption(int i) {
                                setManualGimbal(i == 1);
                            }
                        });
                break;
            default:
                break;
        }
        box.addView(options);
        return box;
    }

    private interface OnOption {
        void onOption(int index);
    }

    private void addOptionChips(LinearLayout row, String[] labels, int selected,
                                final OnOption onOption) {
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Chip chip = W.chip(this, labels[i], i == selected, new Runnable() {
                @Override
                public void run() {
                    pickAndFold(new Runnable() {
                        @Override
                        public void run() {
                            onOption.onOption(index);
                        }
                    });
                }
            });
            chip.setTextSize(12f);
            chip.setPadding(T.dp(this, 4), T.dp(this, 9), T.dp(this, 4), T.dp(this, 9));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            params.setMargins(0, 0, i == labels.length - 1 ? 0 : T.dp(this, 6), 0);
            row.addView(chip, params);
        }
    }

    private void updateManualVisibility() {
        if (captureActive && openDrawerKind != -1) {
            closeParamDrawer(false);
        }
        if (manualPanel == null) {
            return;
        }
        boolean show = manualGimbal && !captureActive
                && (engine == null || !engine.isStitching());
        manualPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (presetRow != null) {
            presetRow.setVisibility(captureActive ? View.GONE : View.VISIBLE);
        }
        styleChoice(autoModeButton, !manualGimbal);
        styleChoice(manualModeButton, manualGimbal);
    }

    private void setManualGimbal(boolean manual) {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        manualGimbal = manual;
        Prefs.manualGimbal(this, manual);
        getPreferences(MODE_PRIVATE).edit().putBoolean("manual_gimbal", manual).apply();
        updateManualVisibility();
        detail.setText(manual ? "手动已开：先调到想要的起点，再按拍摄自动跑完一圈"
                : "自动：按拍摄从当前方向开始，云台自动跑完一圈");
        refreshGimbalUi();
    }

    private void showSettingsSheet() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        if (settingsSheet != null && settingsSheet.isShowing()) {
            return;
        }

        LinearLayout content = W.column(this);

        content.addView(W.sectionLabel(this, "拍摄挡位"));
        content.addView(W.spacer(this, 8));
        LinearLayout presetRowSheet = W.row(this);
        sheetPresetFastButton = sheetButton("快速 12 张");
        sheetPresetFastButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                applyPreset(0);
            }
        });
        presetRowSheet.addView(sheetPresetFastButton, weighted());
        sheetPresetBalancedButton = sheetButton("均衡 20 张");
        sheetPresetBalancedButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                applyPreset(1);
            }
        });
        presetRowSheet.addView(sheetPresetBalancedButton, weighted());
        sheetPresetQualityButton = sheetButton("质量 30 张");
        sheetPresetQualityButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                applyPreset(2);
            }
        });
        presetRowSheet.addView(sheetPresetQualityButton, weighted());
        content.addView(presetRowSheet);
        content.addView(GlassSheet.note(this, "挡位同时决定步进、整圈时间与拼接引擎。"));
        content.addView(W.spacer(this, 16));

        content.addView(W.sectionLabel(this, "云台"));
        content.addView(W.spacer(this, 8));
        LinearLayout gimbalModeRow = W.row(this);
        autoModeButton = sheetButton("自动");
        autoModeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setManualGimbal(false);
            }
        });
        gimbalModeRow.addView(autoModeButton, weighted());
        manualModeButton = sheetButton("手动");
        manualModeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setManualGimbal(true);
            }
        });
        gimbalModeRow.addView(manualModeButton, weighted());
        content.addView(gimbalModeRow);
        content.addView(GlassSheet.note(this,
                "自动：按快门后云台从当前方向跑完一圈。\n手动：先按方向键调到起点，再按快门。"));
        content.addView(W.spacer(this, 10));
        connectButton = W.action(this, "连接云台", W.Style.GLASS);
        connectButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (gimbal == null) {
                    startGimbal();
                } else if (!gimbal.isReady()) {
                    gimbal.startScan();
                }
            }
        });
        content.addView(connectButton, W.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(W.spacer(this, 16));

        content.addView(W.sectionLabel(this, "拍摄参数"));
        content.addView(W.spacer(this, 8));
        LinearLayout paramRow = W.row(this);
        stepButton = sheetButton("步进 18°");
        stepButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                stepIndex = (stepIndex + 1) % stepOptions.length;
                presetIndex = -1;
                Prefs.step(CaptureActivity.this, stepOptions[stepIndex]);
                updateManualLabels();
                updatePresetButtons();
            }
        });
        paramRow.addView(stepButton, weighted());
        speedButton = sheetButton("速度 20s");
        speedButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                speedIndex = (speedIndex + 1) % speedOptions.length;
                presetIndex = -1;
                Prefs.speed(CaptureActivity.this, speedOptions[speedIndex]);
                updateManualLabels();
                updatePresetButtons();
                if (sequence != null) {
                    sequence.setManualSpeed(speedOptions[speedIndex]);
                }
            }
        });
        paramRow.addView(speedButton, weighted());
        content.addView(paramRow);
        content.addView(W.spacer(this, 8));

        LinearLayout cameraRow = W.row(this);
        lensButton = sheetButton("主摄");
        lensButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                cycleLens();
            }
        });
        cameraRow.addView(lensButton, weighted());
        ratioButton = sheetButton(aspectLabels[aspectIndex]);
        ratioButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                cycleAspect();
            }
        });
        cameraRow.addView(ratioButton, weighted());
        resolutionButton = sheetButton(resolutionLabels[resolutionIndex]);
        resolutionButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                cycleResolution();
            }
        });
        cameraRow.addView(resolutionButton, weighted());
        content.addView(cameraRow);
        content.addView(W.spacer(this, 16));

        content.addView(W.sectionLabel(this, "拼接"));
        content.addView(W.spacer(this, 8));
        engineButton = W.action(this, "", W.Style.GLASS);
        engineButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showEngineDialog();
            }
        });
        content.addView(engineButton, W.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        qualityButton = W.action(this, "", W.Style.GLASS);
        qualityButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showQualityDialog();
            }
        });
        content.addView(qualityButton, W.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(GlassSheet.note(this,
                "DMD 原生保留更多细节；OpenCV 姿态按传感器 yaw 投到球面，近景视差仍可能重影。画质档只影响 OpenCV，DMD 固定 4096×2048。"));
        content.addView(W.spacer(this, 16));

        content.addView(W.sectionLabel(this, "调试"));
        content.addView(W.spacer(this, 8));
        LinearLayout debugRow = W.row(this);
        Chip logButton = sheetButton("调试日志");
        logButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (settingsSheet != null) {
                    settingsSheet.dismiss();
                }
                startActivity(new Intent(CaptureActivity.this, DebugActivity.class));
            }
        });
        debugRow.addView(logButton, weighted());
        Chip resetButton = sheetButton("恢复默认");
        resetButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                presetIndex = 1;
                stepIndex = indexOfStep(18);
                speedIndex = indexOfSpeed(GimbalProtocol.SPEED_20S);
                aspectIndex = 0;
                resolutionIndex = 0;
                lensIndex = 0;
                manualGimbal = false;
                Prefs.preset(CaptureActivity.this, 1);
                Prefs.step(CaptureActivity.this, 18);
                Prefs.speed(CaptureActivity.this, GimbalProtocol.SPEED_20S);
                Prefs.aspect(CaptureActivity.this, 0);
                Prefs.resolution(CaptureActivity.this, 0);
                Prefs.lens(CaptureActivity.this, 0);
                Prefs.manualGimbal(CaptureActivity.this, false);
                updatePreviewAspect();
                updateManualLabels();
                updatePresetButtons();
                updateManualVisibility();
                detail.setText("已恢复默认：均衡挡 · 自动云台 · 引擎保持当前选择");
                restartCameraForSettings();
            }
        });
        debugRow.addView(resetButton, weighted());
        content.addView(debugRow);

        settingsSheet = GlassSheet.show(this, "拍摄参数", content);
        updateManualLabels();
        updatePresetButtons();
        updateManualVisibility();
        refreshGimbalUi();
    }

    private static int speedSeconds(int speed) {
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

    private void updateManualLabels() {
        int shots = autoShots();
        if (stepButton != null) {
            stepButton.setText("步进 " + stepOptions[stepIndex] + "°");
        }
        if (speedButton != null) {
            speedButton.setText("速度 " + speedSeconds(speedOptions[speedIndex]) + "s");
        }
        if (engineButton != null) {
            engineButton.setText("拼接引擎 · " + (preferOpenCv ? "OpenCV 姿态" : "DMD 原生"));
        }
        refreshQualityLabel();
        updatePresetButtons();
        refreshParamChips();
        updatePlanLabels();
        refreshGimbalUi();
    }

    private int autoShots() {
        int step = Math.max(1, stepOptions[stepIndex]);
        return Math.max(1, (int) Math.round(360.0 / step));
    }

    private int estimatedAutoSeconds() {
        int shots = autoShots();
        double moveSeconds = speedSeconds(speedOptions[speedIndex])
                * (stepOptions[stepIndex] / 360.0);
        return (int) Math.round(shots * (moveSeconds + 0.85));
    }

    private String currentLensLabel() {
        if (lensOptions.isEmpty()) {
            return "主摄";
        }
        return lensOptions.get(Math.min(lensIndex, lensOptions.size() - 1)).label;
    }

    private void updatePlanLabels() {
        if (planText == null) {
            return;
        }
        planText.setText("画幅 " + aspectLabels[aspectIndex] + " · " + resolutionLabels[resolutionIndex]
                + " · " + currentLensLabel() + " · " + autoShots() + "张 · 拍摄约 "
                + estimatedAutoSeconds() + "s");
        if (lensButton != null) {
            lensButton.setText(currentLensLabel());
        }
        if (ratioButton != null) {
            ratioButton.setText(aspectLabels[aspectIndex]);
        }
        if (resolutionButton != null) {
            resolutionButton.setText(resolutionLabels[resolutionIndex]);
        }
        refreshStartButton();
    }

    private void cycleLens() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        lensOptions = Camera2Controller.listBackLenses(this);
        if (lensOptions.size() <= 1) {
            Toast.makeText(this, "本机只暴露一个后置镜头", Toast.LENGTH_SHORT).show();
            return;
        }
        lensIndex = (lensIndex + 1) % lensOptions.size();
        Prefs.lens(this, lensIndex);
        updatePlanLabels();
        restartCameraForSettings();
    }

    private void cycleAspect() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        aspectIndex = (aspectIndex + 1) % aspectLabels.length;
        Prefs.aspect(this, aspectIndex);
        updatePreviewAspect();
        updatePlanLabels();
        restartCameraForSettings();
    }

    private void updatePreviewAspect() {
        if (textureView == null) {
            return;
        }
        FrameLayout.LayoutParams params =
                (FrameLayout.LayoutParams) textureView.getLayoutParams();
        int width = getResources().getDisplayMetrics().widthPixels;
        int height = (int) (width * aspectValues[aspectIndex]);
        params.width = width;
        params.height = height;
        params.gravity = Gravity.CENTER;
        textureView.setLayoutParams(params);
    }

    private void cycleResolution() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        resolutionIndex = (resolutionIndex + 1) % resolutionLabels.length;
        Prefs.resolution(this, resolutionIndex);
        updatePlanLabels();
        restartCameraForSettings();
    }

    private void restartCameraForSettings() {
        if (camera == null) {
            return;
        }
        if (engine != null) {
            engine.release();
            engine = null;
        }
        engineCamera = null;
        engineReady = false;
        camera.close();
        camera = null;
        status.setText("正在切换画幅、分辨率或镜头…");
        detail.setText("重建相机与拼接参数");
        startCameraAndSensors();
    }

    /** OpenCV canvas tier. DMD has its own fixed output, so this only matters for the fallback. */
    private OpenCvPanorama.Quality cvQuality() {
        return OpenCvPanorama.Quality.values()[Prefs.cvQuality(this)];
    }

    private void showQualityDialog() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!preferOpenCv) {
            Toast.makeText(this, "画质档只对 OpenCV 生效；当前是 DMD 原生（固定 4096×2048）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        OpenCvPanorama.Quality[] tiers = OpenCvPanorama.Quality.values();
        String[] labels = new String[tiers.length];
        for (int i = 0; i < tiers.length; i++) {
            labels[i] = tiers[i].describe();
        }
        new AlertDialog.Builder(this)
                .setTitle("OpenCV 画质")
                .setSingleChoiceItems(labels, Prefs.cvQuality(this), (dialog, which) -> {
                    dialog.dismiss();
                    setCvQuality(which);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void setCvQuality(int index) {
        int clamped = Math.max(0, Math.min(OpenCvPanorama.Quality.values().length - 1, index));
        if (Prefs.cvQuality(this) == clamped) {
            return;
        }
        Prefs.cvQuality(this, clamped);
        refreshQualityLabel();
        // The tier is read when the canvas is allocated, but the engine holding the frames is
        // rebuilt so a tier change never mixes two canvas sizes within one panorama.
        if (engine != null && !engine.isCapturing() && !engine.isStitching()) {
            engine.release();
            engine = null;
            engineCamera = null;
            engineReady = false;
            if (camera != null) {
                prepareEngine(camera);
            }
        }
        DebugLog.append("CV", "quality tier -> " + OpenCvPanorama.Quality.values()[clamped]);
    }

    private void refreshQualityLabel() {
        if (qualityButton == null) {
            return;
        }
        qualityButton.setText("画质 · " + cvQuality().describe()
                + (preferOpenCv ? "" : "（仅 OpenCV）"));
    }

    private void showEngineDialog() {
        if (captureActive || (engine != null && engine.isStitching())) {
            Toast.makeText(this, "请先结束本次拍摄", Toast.LENGTH_SHORT).show();
            return;
        }
        DebugLog.append("UI", "engine dialog requested");
        int checked = preferOpenCv ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("拼接引擎")
                .setSingleChoiceItems(new String[]{"DMD 原生（推荐 360°）", "OpenCV 姿态球面（实验）"}, checked,
                        (dialog, which) -> {
                            dialog.dismiss();
                            setEngineMode(which == 1);
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void setEngineMode(boolean openCv) {
        if (preferOpenCv == openCv) {
            return;
        }
        preferOpenCv = openCv;
        Prefs.openCv(this, openCv);
        if (engine != null) {
            engine.release();
            engine = null;
        }
        engineCamera = null;
        engineReady = false;
        if (engineButton != null) {
            engineButton.setText("拼接引擎 · " + (openCv ? "OpenCV 姿态" : "DMD 原生"));
        }
        refreshQualityLabel();
        status.setText("正在切换拼接引擎…");
        detail.setText(openCv ? "OpenCV 用传感器 yaw 投到球面；近景视差仍可能重影" : "DMD 原生引擎将接管拼接");
        if (camera != null) {
            prepareEngine(camera);
        } else {
            startCameraAndSensors();
        }
    }

    private void ensurePermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT <= 28) {
            permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN);
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        List<String> missing = new ArrayList<>();
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQUEST_PERMISSIONS);
        } else {
            startCameraAndSensors();
            startGimbal();
        }
    }

    private void startCameraAndSensors() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            status.setText("需要相机权限才能拍摄");
            return;
        }
        if (camera == null) {
            camera = new Camera2Controller(this, textureView, new Camera2Controller.Listener() {
                @Override
                public void onCameraReady(Camera2Controller controller) {
                    runOnUiThread(() -> prepareEngine(controller));
                }

                @Override
                public void onPictureTaken(byte[] jpeg) {
                    if (engine != null) {
                        engine.onJpeg(jpeg);
                    }
                }

                @Override
                public void onCameraError(String message) {
                    DebugLog.append("CAM", "error: " + message);
                    runOnUiThread(() -> showError(message));
                }
            }, lensIndex, resolutionLongSides[resolutionIndex], aspectValues[aspectIndex]);
            camera.start();
        }
        if (sensors == null) {
            sensors = new SensorBridge(this, new SensorBridge.Listener() {
                @Override
                public void onGyro(double[] gyro, double[] rotationMatrix, double[] quaternion,
                                   double continuousYaw) {
                    onSensorUpdate(false, gyro, rotationMatrix, quaternion, continuousYaw);
                }

                @Override
                public void onCompass(double[] acceleration, double[] magnetic) {
                    onSensorUpdate(true, acceleration, magnetic, null, 0.0);
                }

                @Override
                public void onMotion(double gyroMagnitude, double accelerationDeviation,
                                     double yaw, double pitch, double roll) {
                    onMotionSample(gyroMagnitude, accelerationDeviation, yaw, pitch, roll);
                }
            });
            sensors.start();
        }
        if (engineReady) {
            status.setText(engine.getEngineName() + " 就绪");
        }
        refreshStartButton();
    }

    private void startGimbal() {
        if (gimbal != null) {
            if (!gimbal.isReady() && gimbal.getState() != GimbalController.STATE_SCANNING) {
                gimbal.startScan();
            }
            return;
        }
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            gimbalStatusText.setText("云台 · 不支持 BLE");
            return;
        }
        gimbal = new GimbalController(this, gimbalListener);
        gimbalStatusText.setText("云台：正在扫描");
        gimbal.startScan();
    }

    private void onSensorUpdate(boolean compass, double[] first, double[] second,
                                double[] third, double continuousYaw) {
        StitchEngine current = engine;
        if (current == null || resultOpened) {
            return;
        }
        try {
            if (compass) {
                current.updateCompass(first, second);
            } else {
                current.updateGyro(first, second, third, continuousYaw);
            }
        } catch (Throwable error) {
            runOnUiThread(() -> showError("传感器数据处理失败"));
        }
    }

    private void onMotionSample(double gyroMagnitude, double accelerationDeviation,
                                double yaw, double pitch, double roll) {
        StabilityMonitor monitor = stability;
        if (monitor == null || resultOpened) {
            return;
        }
        boolean moving = gimbal != null && gimbal.isMoving();
        boolean settling = sequence != null && sequence.isSettling();
        boolean gimbalMounted = gimbal != null && gimbal.isReady();
        monitor.update(gyroMagnitude, accelerationDeviation, yaw, pitch, roll, moving, settling,
                gimbalMounted);
        long now = SystemClock.elapsedRealtime();
        if (now - lastSensorLogMs >= 1000L) {
            lastSensorLogMs = now;
            DebugLog.append("SENSOR", String.format(Locale.US,
                    "gyro=%.3f rad/s accelDev=%.2f m/s2 yaw=%.1f° pitch=%.1f° roll=%.1f° moving=%s",
                    gyroMagnitude, accelerationDeviation,
                    Math.toDegrees(yaw), Math.toDegrees(pitch), Math.toDegrees(roll), moving));
        }
        if (now - lastStabilityUiMs < 350L) {
            return;
        }
        lastStabilityUiMs = now;
        final boolean stable = monitor.isStable();
        final boolean suppressed = monitor.isSuppressed();
        final String message = monitor.describe();
        runOnUiThread(() -> updateStabilityUi(stable, suppressed, message));
    }

    private void updateStabilityUi(boolean stable, boolean suppressed, String message) {
        if (stabilityText == null) {
            return;
        }
        if (suppressed) {
            stabilityText.setText(message);
            stabilityText.setTextColor(T.TEXT_2);
        } else if (stable) {
            stabilityText.setText("稳定 · " + message);
            stabilityText.setTextColor(T.ACCENT);
        } else {
            stabilityText.setText("提示 · " + message);
            stabilityText.setTextColor(COLOR_WARNING);
        }
    }

    private void prepareEngine(Camera2Controller controller) {
        if (engine != null && engineCamera == controller) {
            status.setText(engineReady ? "相机已恢复" : "正在初始化拼接引擎…");
            refreshStartButton();
            return;
        }
        if (engine != null) {
            engine.release();
            engine = null;
        }
        engineReady = false;
        engineCamera = controller;
        lensOptions = Camera2Controller.listBackLenses(this);
        if (lensIndex >= lensOptions.size()) {
            lensIndex = 0;
        }
        StringBuilder lensNames = new StringBuilder();
        for (Camera2Controller.LensInfo lens : lensOptions) {
            if (lensNames.length() > 0) {
                lensNames.append(", ");
            }
            lensNames.append(lens.label).append(" ").append(lens.cameraId);
        }
        DebugLog.append("CAM", "back lenses=" + lensOptions.size() + " [" + lensNames + "]");
        try {
            output = PanoramaStore.newOutput(this);
            File session = PanoramaStore.newSessionDirectory(this);
            int outputHeight = resolutionIndex == 0 ? 2048 : 1024;
            DebugLog.append("DMD", "prepare engine preferOpenCv=" + preferOpenCv
                    + " outputHeight=" + outputHeight + " lens=" + currentLensLabel()
                    + " jpeg=" + controller.getResolutionLabel());
            engine = new StitchEngine(this, session, output, controller, !preferOpenCv,
                    outputHeight, engineListener, cvQuality());
            status.setText("正在初始化拼接引擎…");
            detail.setText("单帧 " + controller.getResolutionLabel() + " · "
                    + aspectLabels[aspectIndex] + " · " + currentLensLabel()
                    + " · 本地离线拼接");
            updatePlanLabels();
        } catch (Throwable error) {
            showError("拼接引擎初始化失败：" + error.getMessage());
        }
    }

    /**
     * Service-side view of the stitch.  The engine still reports through
     * {@link StitchEngine.Listener}, but the activity can be destroyed while a stitch runs, so
     * the service is the authoritative source for "did it finish and where did it land".
     */
    private final StitchService.Listener stitchQueueListener = new StitchService.Listener() {
        @Override
        public void onStitchQueued(int taskId, int queued) {
            DebugLog.append("QUEUE", "activity sees task " + taskId + " queued, depth=" + queued);
        }

        @Override
        public void onStitchStarted(int taskId) {
            DebugLog.append("QUEUE", "activity sees task " + taskId + " started");
        }

        @Override
        public void onStitchFinished(int taskId, StitchService.Result result) {
            if (isFinishing() || isDestroyed()) {
                // The panorama is already on disk and the notification said so; re-opening the
                // viewer here would resurrect a dead activity.
                return;
            }
            runOnUiThread(() -> {
                if (result.isSuccess()) {
                    openResult(result.file);
                } else {
                    showError(result.error);
                }
            });
        }
    };

    private final StitchEngine.Listener engineListener = new StitchEngine.Listener() {
        @Override
        public void onEngineReady(String engineName, int shots, int stepDegrees) {
            DebugLog.append("DMD", "engine ready: " + engineName + " shots=" + shots
                    + " step=" + stepDegrees);
            runOnUiThread(() -> {
                currentEngineName = engineName;
                engineReady = true;
                if (engineButton != null) {
                    engineButton.setText("拼接引擎 · " + (engineName.contains("DMD") ? "DMD 原生" : "OpenCV 姿态"));
                }
                status.setText(engineName + " 就绪");
                // The engine can finish initialising *after* the gimbal has already connected -
                // re-initialising it (FOV probe, span change) made that the normal order.  Writing
                // "waiting for gimbal" unconditionally then overwrote the "ready" text that
                // onReady had just set, and nothing ever set it back: the panel claimed it was
                // waiting for a gimbal while the header showed 已连接.  Only show the waiting text
                // when the gimbal really is not ready yet.
                if (gimbal != null && gimbal.isReady()) {
                    status.setText("云台与相机已就绪");
                    detail.setText(manualGimbal
                            ? "手动：先调方向到起点，再按拍摄"
                            : "自动：按拍摄，云台自己跑完一圈");
                } else {
                    detail.setText("等待云台连接 · 单圈约 " + autoShots() + " 张");
                }
                progress.setMax(Math.max(1, autoShots()));
                updatePlanLabels();
                updateManualVisibility();
                refreshStartButton();
                DebugControl.writeStatus(CaptureActivity.this);
                maybeRunPendingDebugCommand();
            });
        }

        @Override
        public void onCaptureStarted() {
            DebugLog.append("SEQ", "engine capture started");
            runOnUiThread(() -> {
                captureActive = true;
                startButton.setVisibility(View.GONE);
                finishButton.setVisibility(View.VISIBLE);
                finishButton.setEnabled(false);
                presetRow.setVisibility(View.GONE);
                manualPanel.setVisibility(View.GONE);
                progress.setIndeterminate(false);
                progress.setProgress(0);
                status.setText("云台串行拍摄");
                detail.setText(manualGimbal ? "从手动起点开始 → 拍一张 → 转一步" : "拍一张 → 转一步 → 到位后再拍");
                refreshStartButton();
                DebugControl.writeStatus(CaptureActivity.this);
            });
        }

        @Override
        public void onProgress(int acceptedFrames, double coverage, boolean vertical) {
            // The gimbal drives the sequence; coverage is not used as a trigger anymore.
        }

        @Override
        public void onFrameAccepted(int count, int target) {
            runOnUiThread(() -> {
                if (!captureActive) {
                    return;
                }
                progress.setMax(Math.max(1, target));
                progress.setProgress(Math.min(count, target));
                finishButton.setEnabled(count >= 3);
                detail.setText("已记录 " + count + " / " + target + " 张");
            });
            if (sequence != null) {
                sequence.onFrameAccepted(count, target);
            }
            DebugControl.writeStatus(CaptureActivity.this);
            maybeRunPendingDebugCommand();
        }

        @Override
        public void onComplete(File result) {
            runOnUiThread(() -> openResult(result));
        }

        @Override
        public void onError(String message) {
            runOnUiThread(() -> showError(message));
        }
    };

    private final GimbalController.Listener gimbalListener = new GimbalController.Listener() {
        @Override
        public void onScanStarted() {
            runOnUiThread(() -> {
                gimbalStatusText.setText("云台 · 扫描中");
                refreshGimbalUi();
            });
        }

        @Override
        public void onDeviceFound(String name, int rssi) {
            runOnUiThread(() -> gimbalStatusText.setText("云台：发现 " + name));
        }

        @Override
        public void onStateChanged(int state, String label) {
            runOnUiThread(() -> {
                DebugLog.append("UI", "gimbal state " + label);
                refreshGimbalUi();
                if (captureActive && sequence != null && sequence.isRunning()
                        && (state == GimbalController.STATE_IDLE
                        || state == GimbalController.STATE_ERROR)) {
                    sequence.onGimbalError("云台连接中断");
                }
            });
        }

        @Override
        public void onReady(int battery) {
            runOnUiThread(() -> {
                stability.reset();
                updateStabilityUi(true, false, "画面稳定");
                refreshGimbalUi();
                if (engineReady && !captureActive) {
                    status.setText("云台与相机已就绪");
                    detail.setText(manualGimbal
                            ? "手动：先调方向到起点，再按拍摄"
                            : "自动：按拍摄，云台自己跑完一圈");
                }
                refreshStartButton();
                DebugControl.writeStatus(CaptureActivity.this);
                maybeRunPendingDebugCommand();
            });
        }

        @Override
        public void onBattery(int percent) {
            runOnUiThread(CaptureActivity.this::refreshGimbalUi);
        }

        @Override
        public void onRssi(int rssi) {
            runOnUiThread(CaptureActivity.this::refreshGimbalUi);
        }

        @Override
        public void onMoveStarted(double degrees, int direction, int speed) {
            runOnUiThread(() -> {
                refreshGimbalUi();
                if (captureActive) {
                    finishButton.setEnabled(false);
                }
                if (sequence != null && sequence.isRunning()) {
                    sequence.onGimbalMoveStarted(degrees, direction, speed);
                }
            });
        }

        @Override
        public void onStatus(GimbalProtocol.Status status) {
            runOnUiThread(CaptureActivity.this::refreshGimbalUi);
        }

        @Override
        public void onMoveFinished(GimbalProtocol.Status status) {
            runOnUiThread(() -> {
                refreshGimbalUi();
                stability.reset();
                updateStabilityUi(true, false, "画面稳定");
                if (captureActive) {
                    finishButton.setEnabled(engine != null && engine.getAcceptedFrames() >= 3);
                }
                if (sequence != null && sequence.isRunning()) {
                    sequence.onGimbalMoveFinished(status);
                }
            });
        }

        @Override
        public void onError(String message) {
            runOnUiThread(() -> {
                DebugLog.append("UI", "gimbal error: " + message);
                refreshGimbalUi();
                if (captureActive && sequence != null && sequence.isRunning()) {
                    sequence.onGimbalError(message);
                } else {
                    status.setText("云台未就绪");
                    detail.setText(message);
                    Toast.makeText(CaptureActivity.this, message, Toast.LENGTH_SHORT).show();
                }
                refreshStartButton();
            });
        }
    };

    private void manualMove(int direction) {
        if (!manualGimbal) {
            Toast.makeText(this, "先在设置里切换到手动云台", Toast.LENGTH_SHORT).show();
            return;
        }
        if (gimbal == null || !gimbal.isReady()) {
            Toast.makeText(this, "请先连接云台", Toast.LENGTH_SHORT).show();
            return;
        }
        if (gimbal.isMoving() || (sequence != null && sequence.isRunning())) {
            Toast.makeText(this, "请等本次转动完成", Toast.LENGTH_SHORT).show();
            return;
        }
        int step = 5;
        int speed = GimbalProtocol.SPEED_20S;
        if (sequence != null) {
            sequence.setManualSpeed(speed);
        }
        if (!gimbal.move(step, direction, speed)) {
            Toast.makeText(this, "云台命令发送失败", Toast.LENGTH_SHORT).show();
        } else {
            detail.setText("手动微调 5° · 当前方向即拍摄起点");
        }
    }

    private void refreshGimbalUi() {
        if (gimbalStatusText == null) {
            return;
        }
        if (gimbal == null) {
            gimbalStatusText.setText("云台 · 未连接");
            return;
        }
        StringBuilder builder = new StringBuilder("云台 · ");
        builder.append(gimbal.isReady() ? "已连接" : gimbal.getStateLabel());
        if (gimbal.getBattery() >= 0) {
            builder.append(" · ").append(gimbal.getBattery()).append("%");
        }
        gimbalStatusText.setText(builder.toString());
        boolean canManual = gimbal.isReady() && !gimbal.isMoving()
                && !captureActive && (sequence == null || !sequence.isRunning());
        if (leftButton != null) {
            leftButton.setEnabled(canManual);
        }
        if (rightButton != null) {
            rightButton.setEnabled(canManual);
        }
        if (stepButton != null) {
            stepButton.setEnabled(!captureActive && !gimbal.isMoving());
        }
        if (speedButton != null) {
            speedButton.setEnabled(!captureActive && !gimbal.isMoving());
        }
        if (lensButton != null) {
            lensButton.setEnabled(!captureActive && !gimbal.isMoving());
            ratioButton.setEnabled(!captureActive && !gimbal.isMoving());
            resolutionButton.setEnabled(!captureActive && !gimbal.isMoving());
        }
        if (connectButton != null) {
            boolean ready = gimbal.isReady();
            connectButton.setVisibility(ready ? View.GONE : View.VISIBLE);
            connectButton.setEnabled(!ready);
            connectButton.setText("连接云台");
        }
        if (manualAngleText != null) {
            double yaw = engine == null ? Double.NaN : engine.getSensorYawDegrees();
            manualAngleText.setText(Double.isNaN(yaw)
                    ? "手动方向 · 当前 -- · 按快门从此方向开始"
                    : String.format(Locale.US,
                    "手动方向 · 当前 %.1f° · 按快门从此方向开始", yaw));
        }
        updateManualVisibility();
        refreshStartButton();
    }

    private void refreshStartButton() {
        if (startButton == null) {
            return;
        }
        boolean ready = engineReady && gimbal != null && gimbal.isReady() && !captureActive
                && engine != null && !engine.isStitching();
        startButton.setEnabled(ready);
        startButton.setAlpha(ready ? 1f : 0.5f);
        if (!engineReady) {
            startButton.setText("准备中");
        } else if (gimbal == null || !gimbal.isReady()) {
            startButton.setText("连云台");
        } else if (gimbal.isMoving()) {
            startButton.setText("转动中");
        } else {
            startButton.setText(autoShots() + " 张");
        }
    }

    private void startCapture() {
        if (!engineReady || engine == null || camera == null) {
            return;
        }
        if (gimbal == null || !gimbal.isReady()) {
            Toast.makeText(this, "请先连接云台", Toast.LENGTH_SHORT).show();
            return;
        }
        if (gimbal.isMoving()) {
            Toast.makeText(this, "请等云台停稳再开始", Toast.LENGTH_SHORT).show();
            return;
        }
        if (settingsSheet != null && settingsSheet.isShowing()) {
            settingsSheet.dismiss();
        }
        int step = debugStepOverride > 0 ? debugStepOverride : stepOptions[stepIndex];
        resultOpened = false;
        if (sequence == null) {
            sequence = new CaptureSequence(engine, gimbal, camera, sequenceListener);
        }
        sequence.setCapturePlan(step, speedOptions[speedIndex]);
        progress.setMax(Math.max(1, (int) Math.round(360.0 / step)));
        progress.setProgress(0);
        detail.setText((manualGimbal ? "从当前方向开始 · " : "")
                + autoShots() + " 张 · " + step + "°/步 · "
                + speedSeconds(speedOptions[speedIndex]) + "s/圈 · 约 "
                + estimatedAutoSeconds() + "s");
        startButton.setEnabled(false);
        status.setText("正在启动云台串行拍摄…");
        presetRow.setVisibility(View.GONE);
        manualPanel.setVisibility(View.GONE);
        // Arm the lock before the first frame so the whole panorama shares one exposure. This is
        // what removes the brightness step at the seams; without it every shot re-meters.
        camera.beginExposureLock();
        sequence.start();
        debugStepOverride = 0;
        refreshGimbalUi();
    }

    private final CaptureSequence.Listener sequenceListener = new CaptureSequence.Listener() {
        @Override
        public void onPhase(String phase) {
            runOnUiThread(() -> {
                if (captureActive) {
                    status.setText(phase);
                }
            });
            DebugLog.append("SEQ", phase);
        }

        @Override
        public void onFrameCount(int count, int target) {
            runOnUiThread(() -> {
                if (!captureActive) {
                    return;
                }
                progress.setMax(Math.max(1, target));
                progress.setProgress(Math.min(count, target));
                finishButton.setEnabled(count >= 3);
            });
        }

        @Override
        public void onComplete(File output) {
            // StitchEngine also reports completion; this is kept for sequence-level logging.
        }

        @Override
        public void onError(String message) {
            runOnUiThread(() -> showError(message));
        }

        @Override
        public void onFinishedWithoutOutput() {
            runOnUiThread(() -> showError("本次没有生成全景图"));
        }
    };

    private void finishCapture(boolean automatic) {
        if (!captureActive || engine == null) {
            return;
        }
        if (gimbal != null && gimbal.isMoving()) {
            Toast.makeText(this, "请等本次转动完成", Toast.LENGTH_SHORT).show();
            return;
        }
        if (sequence != null && sequence.isRunning()) {
            if (!sequence.finish()) {
                return;
            }
        } else if (engine.getAcceptedFrames() >= 3) {
            if (!engine.finish()) {
                Toast.makeText(this, "拼接引擎未能启动，请重试", Toast.LENGTH_SHORT).show();
                return;
            }
        } else {
            return;
        }
        captureActive = false;
        finishButton.setEnabled(false);
        manualPanel.setVisibility(View.GONE);
        presetRow.setVisibility(View.GONE);
        progress.setIndeterminate(true);
        status.setText("正在生成全景图");
        detail.setText("请勿退出，" + engine.getEngineName() + " 正在本地拼接");
    }

    private void openResult(File result) {
        if (resultOpened || isFinishing()) {
            return;
        }
        resultOpened = true;
        captureActive = false;
        // Release the lock as soon as the panorama ends - preview and the next run meter normally.
        if (camera != null) {
            camera.endExposureLock();
        }
        DebugControl.publishResult(this, result);
        DebugControl.writeStatus(CaptureActivity.this);
        if (sequence != null) {
            sequence.reset();
        }
        progress.setIndeterminate(false);
        Toast.makeText(this, "拼接完成，已保存到本地作品", Toast.LENGTH_LONG).show();
        if (activityResumed) {
            Intent intent = new Intent(this, ViewerActivity.class);
            intent.putExtra(ViewerActivity.EXTRA_PATH, result.getAbsolutePath());
            startActivity(intent);
        }
        finish();
    }

    private void showError(String message) {
        DebugLog.append("UI", "flow error: " + message);
        DebugControl.noteError(message);
        captureActive = false;
        if (sequence != null) {
            sequence.reset();
        }
        // A failed run must not leave the camera pinned to the old exposure, otherwise every
        // later framing looks wrong until the app restarts.
        if (camera != null) {
            camera.endExposureLock();
        }
        boolean fatal = message != null && (message.contains("OpenCV")
                || message.contains("无法生成有效全景"));
        boolean hasPartial = !fatal && engine != null && !engine.isStitching()
                && engine.getAcceptedFrames() >= 3;
        if (hasPartial) {
            captureActive = true;
            int accepted = engine.getAcceptedFrames();
            status.setText("云台中断，已保留 " + accepted + " 张");
            detail.setText(message == null ? "可完成并拼接已拍帧" : message);
            startButton.setVisibility(View.GONE);
            finishButton.setVisibility(View.VISIBLE);
            finishButton.setEnabled(true);
            manualPanel.setVisibility(View.GONE);
            presetRow.setVisibility(View.GONE);
            progress.setIndeterminate(false);
            progress.setMax(Math.max(accepted, engine.getRecommendedShots()));
            progress.setProgress(accepted);
            refreshGimbalUi();
            String notice = message == null ? "云台流程中断" : message;
            Toast.makeText(this, notice + "；已拍帧已保留，可完成拼接", Toast.LENGTH_LONG).show();
            return;
        }
        status.setText("本次流程未完成");
        detail.setText(message == null ? "未知错误" : message);
        if (engine != null && !engine.isStitching()) {
            engine.cancel();
        }
        startButton.setVisibility(View.VISIBLE);
        finishButton.setVisibility(View.GONE);
        presetRow.setVisibility(View.VISIBLE);
        manualPanel.setVisibility(manualGimbal ? View.VISIBLE : View.GONE);
        progress.setIndeterminate(false);
        refreshGimbalUi();
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_PERMISSIONS) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraAndSensors();
        } else {
            status.setText("没有相机权限");
            detail.setText("请在系统设置中允许相机权限后重试");
        }
        if (gimbal == null) {
            startGimbal();
        } else if (!gimbal.hasBluetoothPermission()) {
            gimbalStatusText.setText("云台 · 缺少权限");
        }
    }

    @Override
    public void onBackPressed() {
        if (engine != null && engine.isStitching()) {
            Toast.makeText(this, "正在拼接，请等待完成", Toast.LENGTH_SHORT).show();
            return;
        }
        if (captureActive) {
            new AlertDialog.Builder(this)
                    .setTitle("放弃本次拍摄？")
                    .setMessage("退出后，本次尚未生成的全景图不会保留。")
                    .setNegativeButton("继续拍摄", null)
                    .setPositiveButton("退出", (dialog, which) -> {
                        if (sequence != null) {
                            sequence.cancel();
                        }
                        finish();
                    })
                    .show();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String command = intent == null ? null : intent.getStringExtra("debug_cmd");
        if (command != null && !command.isEmpty()) {
            pendingDebugCommand = command;
            maybeRunPendingDebugCommand();
        }
    }

    void handleDebugCommand(String command, Intent intent) {
        if (command == null) {
            return;
        }
        if (!"status".equals(command)) {
            DebugControl.clearError();
        }
        DebugLog.append("DEBUG", "handle " + command);
        switch (command) {
            case "start":
                debugStartCapture(
                        intent == null ? 18 : intent.getIntExtra("step", 18),
                        intent == null ? -1 : intent.getIntExtra("speed", -1),
                        intent == null ? -1 : intent.getIntExtra("shots", -1));
                break;
            case "stop":
            case "reset":
                debugStopCapture();
                break;
            case "finish":
                debugFinishCapture(intent != null && intent.getBooleanExtra("force", false));
                break;
            case "shot":
                debugSingleShot();
                break;
            case "step":
                debugMove(intent == null ? 18 : intent.getIntExtra("degrees", 18),
                        intent == null ? 1 : intent.getIntExtra("direction", 1),
                        intent == null ? speedOptions[speedIndex]
                                : intent.getIntExtra("speed", speedOptions[speedIndex]));
                break;
            case "engine":
                setEngineMode(intent != null && intent.getBooleanExtra("opencv", false));
                break;
            case "f35":
                // Calibration A/B: --ef f35 29.0
                if (engine != null) {
                    engine.setForceF35(intent == null ? 0.0 : intent.getFloatExtra("f35", 0f));
                }
                break;
            case "close":
                // Calibration A/B: --ez skip true drops the synthetic closing frame.
                if (engine != null) {
                    engine.setNoClosingFrame(intent != null && intent.getBooleanExtra("skip", false));
                }
                break;
            case "drawer":
                debugOpenDrawer(intent == null ? null : intent.getStringExtra("group"));
                break;
            case "fold":
                closeParamDrawer(true);
                break;
            case "pose":
                debugPoseRestitch(intent == null ? Prefs.cvQuality(this)
                                : intent.getIntExtra("tier", Prefs.cvQuality(this)),
                        intent != null && intent.getBooleanExtra("leave", false));
                break;
            case "cvtest":
                debugCvSelfTest(intent == null ? 2 : intent.getIntExtra("tier", 2),
                        intent == null ? 12 : intent.getIntExtra("count", 12),
                        intent != null && intent.getBooleanExtra("leave", false));
                break;
            case "status":
                break;
            case "view":
                debugOpenResult();
                break;
            default:
                DebugControl.noteError("unknown debug command: " + command);
                break;
        }
        DebugControl.writeStatus(CaptureActivity.this);
    }

    /** Opens one parameter group by name, exactly like tapping its chip. */
    void debugOpenDrawer(String group) {
        if (group == null) {
            DebugControl.noteError("drawer needs --es group step|speed|lens|ratio|res|engine|mode");
            return;
        }
        int kind;
        switch (group.trim().toLowerCase(Locale.US)) {
            case "step":
                kind = P_STEP;
                break;
            case "speed":
                kind = P_SPEED;
                break;
            case "lens":
                kind = P_LENS;
                break;
            case "ratio":
            case "aspect":
                kind = P_RATIO;
                break;
            case "res":
            case "resolution":
                kind = P_RES;
                break;
            case "engine":
                kind = P_ENGINE;
                break;
            case "mode":
            case "gimbal":
                kind = P_MODE;
                break;
            default:
                DebugControl.noteError("unknown drawer group: " + group);
                return;
        }
        openParamDrawer(kind);
    }

    void debugStartCapture(int step, int speed, int shots) {
        if (!activityResumed) {
            DebugControl.noteError("activity is not resumed");
            return;
        }
        if (captureActive || (engine != null && engine.isStitching())) {
            DebugControl.noteError("capture already active");
            return;
        }
        if (shots > 0) {
            step = (int) Math.round(360.0 / Math.max(1, shots));
        }
        if (step > 0) {
            debugStepOverride = step;
            int index = indexOfStep(step);
            if (index >= 0) {
                stepIndex = index;
            }
        }
        if (speed >= 0) {
            int index = indexOfSpeed(speed);
            if (index >= 0) {
                speedIndex = index;
            }
        }
        DebugLog.append("DEBUG", "start step=" + step + " shots=" + shots + " speed=" + speed);
        startCapture();
    }

    void debugOpenResult() {
        String path = DebugControl.getLastResultPath();
        if (path == null || path.isEmpty()) {
            DebugControl.noteError("没有可查看的成片");
            return;
        }
        File file = new File(path);
        if (!file.isFile()) {
            DebugControl.noteError("成片不存在：" + path);
            return;
        }
        resultOpened = false;
        openResult(file);
    }

    /**
     * Debug-only: re-stitches the newest retained DMD frame set through the OpenCV pose
     * renderer, without moving the gimbal.  Used to validate the equirect math on device.
     */
    void debugPoseRestitch(int tier, boolean leave) {
        tier = Math.max(0, Math.min(OpenCvPanorama.Quality.values().length - 1, tier));
        File directory = new File(getExternalFilesDir(null),
                "Pictures/panoramas/debug_frames");
        if (!directory.isDirectory()) {
            DebugControl.noteError("没有已保留的帧目录");
            return;
        }
        File[] metadata = directory.listFiles((dir, name) -> name.endsWith(".json"));
        if (metadata == null || metadata.length == 0) {
            DebugControl.noteError("没有帧姿态文件");
            return;
        }
        String bestPrefix = null;
        long bestTime = 0;
        for (File file : metadata) {
            try {
                org.json.JSONObject meta = new org.json.JSONObject(readTextFile(file));
                if (Math.abs(meta.optDouble("yaw1", 0.0)) < 0.3) {
                    continue;
                }
                if (file.lastModified() > bestTime) {
                    bestTime = file.lastModified();
                    bestPrefix = file.getName().substring(0, file.getName().length() - 5);
                    int cut = bestPrefix.lastIndexOf('_');
                    if (cut > 0) {
                        bestPrefix = bestPrefix.substring(0, cut);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (bestPrefix == null) {
            DebugControl.noteError("没有带传感器姿态的帧");
            return;
        }
        final String prefix = bestPrefix;
        final String tierName = OpenCvPanorama.Quality.values()[tier].name().toLowerCase(Locale.US);
        final File outputFile = new File(directory.getParentFile(), "pose_restitch_" + tierName + ".jpg");
        final int qualityIndex = tier;
        status.setText("姿态离线重拼中…");
        new Thread(() -> {
            try {
                File[] jpgs = directory.listFiles((dir, name) ->
                        name.startsWith(prefix + "_") && name.endsWith(".jpg"));
                if (jpgs == null || jpgs.length < 4) {
                    throw new IOException("帧数不足");
                }
                java.util.Arrays.sort(jpgs, (left, right) ->
                        left.getName().compareTo(right.getName()));
                final List<byte[]> jpegs = new ArrayList<>();
                final List<Double> yaws = new ArrayList<>();
                for (File jpg : jpgs) {
                    File metaFile = new File(directory,
                            jpg.getName().substring(0, jpg.getName().length() - 4) + ".json");
                    org.json.JSONObject meta = new org.json.JSONObject(readTextFile(metaFile));
                    yaws.add(meta.getDouble("yaw1"));
                    jpegs.add(readBytes(jpg));
                }
                final double hfov = camera != null ? camera.getHorizontalFovDegrees() : 38.4;
                DebugLog.append("CV", "restitch queue frames=" + jpegs.size()
                        + " tier=" + OpenCvPanorama.Quality.values()[qualityIndex]
                        + " leave=" + leave);
                int id = StitchService.submit(CaptureActivity.this, new StitchService.Task() {
                    @Override
                    public File run() throws Exception {
                        OpenCvPanorama.stitch(jpegs, yaws, hfov, outputFile,
                                OpenCvPanorama.Quality.values()[qualityIndex]);
                        return outputFile;
                    }

                    @Override
                    public String label() {
                        return "重拼 " + jpegs.size() + " 帧";
                    }
                });
                if (id < 0) {
                    throw new IOException("拼接队列未启动");
                }
                DebugLog.append("CV", "restitch queued id=" + id);
                if (leave) {
                    runOnUiThread(CaptureActivity.this::finish);
                }
            } catch (Throwable error) {
                DebugLog.append("CV", "pose restitch failed: " + error);
                DebugControl.noteError("姿态重拼失败：" + error.getMessage());
                runOnUiThread(() -> status.setText("姿态离线重拼失败"));
            }
        }, "pose-restitch").start();
    }

    /**
     * Debug-only: builds a synthetic 360° frame set and pushes it through the real OpenCV tier
     * pipeline and {@link StitchService} queue, so canvas allocation and the background hand-off
     * can be exercised without a gimbal.  Not a quality test — the frames are drawn patterns.
     */
    void debugCvSelfTest(int tier, int count, boolean leave) {
        tier = Math.max(0, Math.min(OpenCvPanorama.Quality.values().length - 1, tier));
        final int frameCount = Math.max(6, Math.min(30, count));
        final int qualityIndex = tier;
        final boolean leavePage = leave;
        final String tierName = OpenCvPanorama.Quality.values()[tier].name().toLowerCase(Locale.US);
        final File session = PanoramaStore.newSessionDirectory(this);
        final File output = new File(getExternalFilesDir(null), "Pictures/panoramas/cvtest_" + tierName + ".jpg");
        final StitchEngine[] holder = new StitchEngine[1];
        status.setText("画质自检中…");
        DebugLog.append("CV", "selftest start tier=" + OpenCvPanorama.Quality.values()[tier]
                + " frames=" + frameCount + " leave=" + leave);
        holder[0] = new StitchEngine(getApplicationContext(), session, output, null, false, 2048,
                new StitchEngine.Listener() {
                    @Override
                    public void onEngineReady(String name, int shots, int step) {
                        DebugLog.append("CV", "selftest engine ready " + name);
                        new Thread(() -> feedSelfTest(holder[0], output, frameCount, qualityIndex,
                                leavePage), "cv-selftest").start();
                    }

                    @Override
                    public void onCaptureStarted() {
                    }

                    @Override
                    public void onProgress(int accepted, double coverage, boolean vertical) {
                    }

                    @Override
                    public void onFrameAccepted(int accepted, int target) {
                    }

                    @Override
                    public void onComplete(File file) {
                        DebugLog.append("CV", "selftest complete " + file.getName()
                                + " " + file.length() + " bytes");
                    }

                    @Override
                    public void onError(String message) {
                        DebugLog.append("CV", "selftest error " + message);
                    }
                }, OpenCvPanorama.Quality.values()[tier]);
    }

    private void feedSelfTest(StitchEngine engine, File output, int frameCount, int qualityIndex,
                              boolean leavePage) {
        try {
            Thread.sleep(400);
            engine.start(true);
            double step = Math.toRadians(360.0 / frameCount);
            for (int i = 0; i < frameCount; i++) {
                engine.debugSetYawRadians(i * step);
                engine.onJpeg(syntheticFrame(i));
                Thread.sleep(120);
            }
            boolean submitted = engine.finish();
            DebugLog.append("CV", "selftest finish submitted=" + submitted + " output="
                    + output.getName());
            if (leavePage) {
                runOnUiThread(this::finish);
            }
        } catch (Throwable error) {
            DebugLog.append("CV", "selftest feed failed " + error);
        }
    }

    /** Wide test frame: colour per index plus vertical stripes so overlaps are visible. */
    private static byte[] syntheticFrame(int index) {
        int width = 1280;
        int height = 720;
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(width, height,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        android.graphics.Paint paint = new android.graphics.Paint();
        canvas.drawColor(android.graphics.Color.HSVToColor(
                new float[]{(index * 30f) % 360f, 0.55f, 0.85f}));
        paint.setColor(android.graphics.Color.argb(110, 255, 255, 255));
        for (int x = 0; x < width; x += 64) {
            canvas.drawRect(x, 0, x + 32, height, paint);
        }
        paint.setColor(android.graphics.Color.BLACK);
        paint.setTextSize(160f);
        paint.setAntiAlias(true);
        canvas.drawText("F" + index, 80f, 420f, paint);
        java.io.ByteArrayOutputStream stream = new java.io.ByteArrayOutputStream();
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, stream);
        bitmap.recycle();
        return stream.toByteArray();
    }

    private static String readTextFile(File file) throws IOException {
        java.io.FileInputStream input = new java.io.FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toString("UTF-8");
        } finally {
            input.close();
        }
    }

    private static byte[] readBytes(File file) throws IOException {
        java.io.FileInputStream input = new java.io.FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } finally {
            input.close();
        }
    }

    void debugSingleShot() {
        if (!activityResumed) {
            DebugControl.noteError("activity is not resumed");
            return;
        }
        if (engine == null || camera == null || !engineReady) {
            DebugControl.noteError("engine or camera is not ready");
            return;
        }
        if (engine.isStitching()) {
            DebugControl.noteError("engine is stitching");
            return;
        }
        if (sequence != null && sequence.isRunning()) {
            DebugControl.noteError("capture sequence is running");
            return;
        }
        if (!engine.isCapturing()) {
            engine.start(false);
            if (!engine.isCapturing()) {
                DebugControl.noteError("unable to start capture engine");
                return;
            }
        }
        if (camera.isBusy()) {
            DebugControl.noteError("camera is busy");
            return;
        }
        if (!camera.isReady()) {
            DebugControl.noteError("camera preview is not ready");
            return;
        }
        try {
            engine.markPhotoInFlight();
            if (!camera.takePicture()) {
                DebugControl.noteError("camera rejected the shot");
                return;
            }
            captureActive = true;
            status.setText("调试单帧拍摄");
            detail.setText("已请求第 " + (engine.getAcceptedFrames() + 1) + " 帧，等待 JPEG");
            DebugLog.append("DEBUG", "single shot requested");
            refreshGimbalUi();
        } catch (Throwable error) {
            DebugControl.noteError("single shot failed: " + error);
        }
    }

    void debugFinishCapture(boolean force) {
        if (engine == null) {
            DebugControl.noteError("engine is not initialized");
            return;
        }
        if (engine.isStitching()) {
            DebugControl.noteError("engine is already stitching");
            return;
        }
        if (!engine.isCapturing() && engine.getAcceptedFrames() < 3) {
            DebugControl.noteError("engine is not capturing");
            return;
        }
        if (engine.getAcceptedFrames() < 3) {
            DebugControl.noteError("at least 3 frames are required");
            return;
        }
        if (force) {
            if (sequence != null) {
                sequence.abort();
            }
            captureActive = false;
            startButton.setVisibility(View.GONE);
            finishButton.setVisibility(View.VISIBLE);
            finishButton.setEnabled(false);
            manualPanel.setVisibility(View.GONE);
            progress.setIndeterminate(true);
            status.setText("正在生成全景图（调试强制）");
            detail.setText("已拍 " + engine.getAcceptedFrames() + " 张，直接拼接");
            DebugLog.append("DEBUG", "force finish frames=" + engine.getAcceptedFrames());
            engine.finish();
            return;
        }
        if (!captureActive) {
            captureActive = true;
        }
        finishCapture(false);
    }

    void debugStopCapture() {
        if (engine != null && engine.isStitching()) {
            DebugControl.noteError("engine is stitching");
            return;
        }
        if (sequence != null) {
            sequence.cancel();
            sequence.reset();
        } else if (engine != null) {
            engine.cancel();
        }
        pendingDebugCommand = null;
        captureActive = false;
        startButton.setVisibility(View.VISIBLE);
        finishButton.setVisibility(View.GONE);
        manualPanel.setVisibility(View.VISIBLE);
        progress.setIndeterminate(false);
        progress.setProgress(0);
        status.setText("拍摄已取消（调试）");
        detail.setText("可重新开始");
        DebugLog.append("DEBUG", "stop");
        refreshGimbalUi();
    }

    void debugMove(int degrees, int direction, int speed) {
        if (!activityResumed) {
            DebugControl.noteError("activity is not resumed");
            return;
        }
        if (gimbal == null || !gimbal.isReady()) {
            DebugControl.noteError("gimbal is not ready");
            return;
        }
        if (gimbal.isMoving() || (sequence != null && sequence.isRunning())) {
            DebugControl.noteError("gimbal or sequence is busy");
            return;
        }
        if (degrees <= 0 || degrees > 360) {
            DebugControl.noteError("invalid degrees: " + degrees);
            return;
        }
        if (speed < 0 || speed > 3) {
            DebugControl.noteError("invalid speed: " + speed);
            return;
        }
        if (sequence != null) {
            sequence.setManualSpeed(speed);
        }
        if (!gimbal.move(degrees, direction, speed)) {
            DebugControl.noteError("gimbal move failed");
            return;
        }
        detail.setText("调试转动 " + degrees + "° · " + GimbalProtocol.speedLabel(speed));
        DebugLog.append("DEBUG", "step " + degrees + "° dir=" + direction + " speed=" + speed);
    }

    private void maybeRunPendingDebugCommand() {
        String command = pendingDebugCommand;
        if (command == null || !activityResumed) {
            return;
        }
        if ("start".equals(command)) {
            if (!engineReady || gimbal == null || !gimbal.isReady()) {
                return;
            }
            if (captureActive) {
                pendingDebugCommand = null;
                DebugLog.append("DEBUG", "pending start ignored, already capturing");
                return;
            }
        } else if ("shot".equals(command)) {
            if (!engineReady || engine == null) {
                return;
            }
        } else if ("finish".equals(command)) {
            if (engine == null || engine.getAcceptedFrames() < 3) {
                return;
            }
        } else if ("step".equals(command)) {
            if (gimbal == null || !gimbal.isReady()) {
                return;
            }
        }
        pendingDebugCommand = null;
        DebugLog.append("DEBUG", "pending command execute: " + command);
        handleDebugCommand(command, getIntent());
    }

    private int indexOfStep(int step) {
        for (int i = 0; i < stepOptions.length; i++) {
            if (stepOptions[i] == step) {
                return i;
            }
        }
        return -1;
    }

    private int indexOfSpeed(int speed) {
        for (int i = 0; i < speedOptions.length; i++) {
            if (speedOptions[i] == speed) {
                return i;
            }
        }
        return -1;
    }

    boolean isActivityResumed() {
        return activityResumed;
    }

    boolean isEngineReady() {
        return engineReady;
    }

    boolean isCaptureActive() {
        return captureActive;
    }

    boolean isStitching() {
        return engine != null && engine.isStitching();
    }

    File getOutputFile() {
        return output;
    }

    File getFramesDirectory() {
        return output == null ? null : new File(output.getParentFile(), "debug_frames");
    }

    StitchEngine getEngine() {
        return engine;
    }

    GimbalController getGimbal() {
        return gimbal;
    }

    CaptureSequence getSequence() {
        return sequence;
    }

    String getPendingDebugCommand() {
        return pendingDebugCommand;
    }

    @Override
    protected void onResume() {
        super.onResume();
        StitchService.setListener(stitchQueueListener);
        activityResumed = true;
        DebugControl.attach(this);
        startCameraAndSensors();
        if (gimbal == null) {
            startGimbal();
        } else if (!gimbal.isReady() && gimbal.getState() == GimbalController.STATE_IDLE) {
            gimbal.startScan();
        }
        refreshGimbalUi();
        drainBackgroundResult();
        maybeRunPendingDebugCommand();
    }

    /**
     * A stitch handed to {@link StitchService} keeps running while this activity is gone, and its
     * {@link StitchService.Listener} callback is dropped when the activity detaches. Pick the
     * result up here instead, so coming back after the notification says "done" lands on the
     * panorama rather than on an idle camera preview.
     */
    private void drainBackgroundResult() {
        StitchService.Result pending = StitchService.takeResult(-1);
        if (pending == null) {
            return;
        }
        DebugLog.append("QUEUE", "resumed, taking background result: "
                + (pending.isSuccess() ? pending.file.getName() : pending.error));
        if (pending.isSuccess()) {
            openResult(pending.file);
        } else {
            showError(pending.error);
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        DebugControl.detach(this);
        if (captureActive && engine != null && !engine.isStitching()) {
            if (sequence != null) {
                sequence.cancel();
            } else {
                engine.cancel();
            }
            captureActive = false;
            startButton.setVisibility(View.VISIBLE);
            finishButton.setVisibility(View.GONE);
            presetRow.setVisibility(View.VISIBLE);
            manualPanel.setVisibility(manualGimbal ? View.VISIBLE : View.GONE);
            status.setText("拍摄已取消");
            detail.setText("返回后可重新开始");
        }
        if (sensors != null) {
            sensors.close();
            sensors = null;
        }
        if (camera != null) {
            camera.close();
            camera = null;
        }
        // Detach rather than cancel: a stitch already handed to the service keeps running and
        // reports through the notification. Only the UI binding goes away.
        StitchService.setListener(null);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        DebugControl.detach(this);
        if (sequence != null) {
            sequence.reset();
        }
        if (engine != null) {
            if (engine.isStitching()) {
                // Hand ownership to the service: release() defers the native teardown until the
                // worker finishes, and dropping the reference here must not cancel the stitch.
                DebugLog.append("QUEUE", "activity destroyed while stitching; service owns it");
                engine.detachForBackground();
            } else {
                engine.release();
            }
            engine = null;
        }
        if (gimbal != null) {
            gimbal.disconnect();
        }
        super.onDestroy();
    }
}
