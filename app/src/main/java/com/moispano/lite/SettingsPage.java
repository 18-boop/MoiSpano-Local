package com.moispano.lite;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.List;

/**
 * 设置 — grouped rows in glass cards, the DJI "我的" pattern reduced to what
 * this app actually needs. No fake account, no fake store.
 */
final class SettingsPage {

    interface Host {
        void chooseValue(CharSequence title, String[] labels, int selected, Pick pick);

        void openDebug();

        /** Rebuild the shell after the interface style changed. */
        void reloadUi();
    }

    interface Pick {
        void onPick(int index);
    }

    private final Context c;
    private final Host host;

    private TextView presetValue;
    private TextView aspectValue;
    private TextView resolutionValue;
    private TextView lensValue;
    private TextView engineValue;
    private TextView styleValue;

    SettingsPage(Context context, Host host) {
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

        LinearLayout header = W.column(c);
        header.addView(W.display(c, "设置"));
        TextView sub = W.text(c, "参数会保存，拍摄页与云台页共用同一套默认值",
                T.TS_CAPTION, T.TEXT_2);
        sub.setPadding(0, T.dp(c, 2), 0, 0);
        header.addView(sub);
        page.addView(header);
        page.addView(W.spacer(c, 20));

        // ---- capture
        page.addView(W.sectionLabel(c, "拍摄"));
        page.addView(W.spacer(c, 8));
        ViewGroup captureCard = W.card(c, 6);
        captureCard.addView(row(Glyph.Kind.PANORAMA, "默认挡位", "决定步进、转速与拼接引擎",
                new Runnable() {
                    @Override
                    public void run() {
                        host.chooseValue("默认挡位",
                                new String[]{"快速 · 12 帧", "均衡 · 20 帧", "质量 · 30 帧"},
                                Prefs.preset(c), new Pick() {
                                    @Override
                                    public void onPick(int index) {
                                        Prefs.preset(c, index);
                                        applyPresetDefaults(index);
                                        refresh();
                                    }
                                });
                    }
                }));
        presetValue = valueOf(captureCard);
        captureCard.addView(W.divider(c));
        captureCard.addView(row(Glyph.Kind.ASPECT, "画幅比例", "16:9 电影感 / 4:3 更多上下内容",
                new Runnable() {
                    @Override
                    public void run() {
                        host.chooseValue("画幅比例", new String[]{"16:9", "4:3"},
                                Prefs.aspect(c), new Pick() {
                                    @Override
                                    public void onPick(int index) {
                                        Prefs.aspect(c, index);
                                        refresh();
                                    }
                                });
                    }
                }));
        aspectValue = valueOf(captureCard);
        captureCard.addView(W.divider(c));
        captureCard.addView(row(Glyph.Kind.RESOLUTION, "拍摄分辨率", "单帧长边，越高越清晰也越慢",
                new Runnable() {
                    @Override
                    public void run() {
                        host.chooseValue("拍摄分辨率", new String[]{"1080P", "720P"},
                                Prefs.resolution(c), new Pick() {
                                    @Override
                                    public void onPick(int index) {
                                        Prefs.resolution(c, index);
                                        refresh();
                                    }
                                });
                    }
                }));
        resolutionValue = valueOf(captureCard);
        captureCard.addView(W.divider(c));
        captureCard.addView(row(Glyph.Kind.LENS, "后置镜头", "多摄机型可切换主摄 / 广角",
                new Runnable() {
                    @Override
                    public void run() {
                        List<Camera2Controller.LensInfo> lenses =
                                Camera2Controller.listBackLenses(c);
                        String[] labels = new String[lenses.size()];
                        for (int i = 0; i < lenses.size(); i++) {
                            labels[i] = lenses.get(i).label;
                        }
                        host.chooseValue("后置镜头", labels.length == 0 ? new String[]{"主摄"} : labels,
                                Prefs.lens(c), new Pick() {
                                    @Override
                                    public void onPick(int index) {
                                        Prefs.lens(c, index);
                                        refresh();
                                    }
                                });
                    }
                }));
        lensValue = valueOf(captureCard);
        page.addView(captureCard);
        page.addView(W.spacer(c, 18));

        // ---- stitching
        page.addView(W.sectionLabel(c, "拼接"));
        page.addView(W.spacer(c, 8));
        ViewGroup stitchCard = W.card(c, 6);
        stitchCard.addView(row(Glyph.Kind.ENGINE, "拼接引擎", "DMD 原生保留细节 / OpenCV 用传感器姿态",
                new Runnable() {
                    @Override
                    public void run() {
                        host.chooseValue("拼接引擎",
                                new String[]{"DMD 原生（推荐 360°）", "OpenCV 姿态球面（实验）"},
                                Prefs.openCv(c) ? 1 : 0, new Pick() {
                                    @Override
                                    public void onPick(int index) {
                                        Prefs.openCv(c, index == 1);
                                        refresh();
                                    }
                                });
                    }
                }));
        engineValue = valueOf(stitchCard);
        stitchCard.addView(W.divider(c));
        stitchCard.addView(W.rowItem(c, Glyph.Kind.FOLDER, "保存位置",
                PanoramaStore.worksDirectory(c).getAbsolutePath(), false, new Runnable() {
                    @Override
                    public void run() {
                        File dir = PanoramaStore.worksDirectory(c);
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                c.getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("path",
                                dir.getAbsolutePath()));
                        android.widget.Toast.makeText(c, "已复制保存路径",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                }));
        page.addView(stitchCard);
        page.addView(W.spacer(c, 18));

        // ---- other
        page.addView(W.sectionLabel(c, "其他"));
        page.addView(W.spacer(c, 8));
        ViewGroup otherCard = W.card(c, 6);
        otherCard.addView(row(Glyph.Kind.LOG, "调试日志", "实时日志 · 可导出分享",
                new Runnable() {
                    @Override
                    public void run() {
                        host.openDebug();
                    }
                }));
        otherCard.addView(W.divider(c));
        otherCard.addView(W.rowItem(c, Glyph.Kind.INFO, "关于 MoisPano",
                "版本 " + BuildConfig.VERSION_NAME + " · 本地离线 · 无账号体系", false,
                new Runnable() {
                    @Override
                    public void run() {
                        showAbout();
                    }
                }));
        page.addView(otherCard);
        page.addView(W.spacer(c, 24));

        LinearLayout footer = W.column(c);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView f1 = W.text(c, "MoisPano · 开源全景相机", T.TS_CAPTION, T.TEXT_3);
        f1.setGravity(Gravity.CENTER);
        footer.addView(f1);
        TextView f2 = W.text(c, "相机 · 云台 · 拼接全部在本机完成", T.TS_CAPTION, T.TEXT_3);
        f2.setGravity(Gravity.CENTER);
        f2.setPadding(0, T.dp(c, 4), 0, 0);
        footer.addView(f2);
        page.addView(footer);

        refresh();
        return scroll;
    }

    private LinearLayout row(Glyph.Kind icon, String title, String subtitle, Runnable onClick) {
        return W.rowItem(c, icon, title, subtitle, true, onClick);
    }

    private TextView valueOf(ViewGroup card) {
        // the value is added as a right-aligned label before the chevron
        TextView value = W.text(c, "", T.TS_CAPTION, T.TEXT_2);
        value.setGravity(Gravity.END);
        value.setPadding(T.dp(c, 8), 0, T.dp(c, 6), 0);
        View tail = (card instanceof android.view.ViewGroup
                        && ((android.view.ViewGroup) card).getChildCount() > 0)
                ? ((android.view.ViewGroup) card).getChildAt(
                        ((android.view.ViewGroup) card).getChildCount() - 1)
                : card.getChildAt(card.getChildCount() - 1);
        LinearLayout last = (LinearLayout) tail;
        last.addView(value, last.getChildCount() - 1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return value;
    }

    void refresh() {
        if (presetValue == null) {
            return;
        }
        String[] presets = {"快速", "均衡", "质量"};
        presetValue.setText(presets[Prefs.preset(c)]);
        aspectValue.setText(Prefs.aspect(c) == 0 ? "16:9" : "4:3");
        resolutionValue.setText(Prefs.resolution(c) == 0 ? "1080P" : "720P");
        List<Camera2Controller.LensInfo> lenses = Camera2Controller.listBackLenses(c);
        int lens = Math.min(Prefs.lens(c), Math.max(0, lenses.size() - 1));
        lensValue.setText(lenses.isEmpty() ? "主摄" : lenses.get(lens).label);
        engineValue.setText(Prefs.openCv(c) ? "OpenCV" : "DMD 原生");
    }

    private void applyPresetDefaults(int index) {
        int step = index == 0 ? 30 : index == 1 ? 18 : 12;
        int speed = index == 0 ? GimbalProtocol.SPEED_10S
                : index == 1 ? GimbalProtocol.SPEED_20S : GimbalProtocol.SPEED_40S;
        Prefs.step(c, step);
        Prefs.speed(c, speed);
        Prefs.openCv(c, index > 0);
    }

    private void showAbout() {
        LinearLayout content = W.column(c);
        content.addView(W.text(c,
                "MoisPano 是一台不依赖云端的全景相机：手机负责取景，云台负责转动，拼接在本机完成。",
                T.TS_BODY, T.TEXT_2));
        content.addView(W.spacer(c, 12));
        content.addView(W.text(c,
                "· 引擎：DMD 原生拼接 / OpenCV 姿态球面\n"
                        + "· 云台：TL-6A BLE 直连\n"
                        + "· 权限：相机、蓝牙；低版本额外需要存储\n"
                        + "· 不含账号、上传、统计 SDK",
                T.TS_CAPTION, T.TEXT_2));
        content.addView(W.spacer(c, 12));
        content.addView(W.text(c, "构建 " + BuildConfig.VERSION_NAME
                + "（" + BuildConfig.VERSION_CODE + "）· minSdk 23 · arm64-v8a", T.TS_CAPTION, T.TEXT_3));
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        ActionButton ok = W.action(c, "知道了", W.Style.PRIMARY);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
            }
        });
        content.addView(W.spacer(c, 16));
        content.addView(ok, W.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        holder[0] = GlassSheet.show((android.app.Activity) c, "关于", content);
    }
}
