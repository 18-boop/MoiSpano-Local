package com.moispano.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 首页 — the "one hero card" layout DJI uses: a single capture entry, the
 * device state, a grade selector, then the recent works.
 */
final class HomePage {

    interface Host {
        void openShutter();

        void openTab(int index);

        void openViewer(File file);

        void importPanorama();

        void toast(String message);
    }

    private final Context c;
    private final Host host;
    private final String[] gradeLabels = {"快速", "均衡", "质量"};
    private final int[] gradeShots = {12, 20, 30};
    private final String[] gradeDesc = {
            "12 帧 · 转得快，动态人物可能重影",
            "20 帧 · 画质与时间折中",
            "30 帧 · 适合静物与建筑"
    };

    private TextView gradeHint;
    private TextView gradeNote;
    private W.Segmented segmented;

    HomePage(Context context, Host host) {
        this.c = context;
        this.host = host;
    }

    View build() {
        ScrollView scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout page = W.column(c);
        // 80dp nav bar + 16dp breathing room: without this the last row of every page sat under
        // the bar. The old 152 was sized for a floating glass capsule with a 12dp margin.
        page.setPadding(T.dp(c, T.PAGE_PAD), T.dp(c, 12), T.dp(c, T.PAGE_PAD),
                T.dp(c, 96));
        scroll.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- header
        LinearLayout header = W.row(c);
        LinearLayout titles = W.column(c);
        TextView eyebrow = W.sectionLabel(c, "OFFLINE PANORAMA");
        eyebrow.setTextColor(T.ACCENT);
        titles.addView(eyebrow);
        titles.addView(W.display(c, "MoisPano"));
        TextView subtitle = W.text(c, "无账号 · 无云端 · DMD 引擎 · TL-6A 云台",
                T.TS_CAPTION, T.TEXT_2);
        subtitle.setPadding(0, T.dp(c, 2), 0, 0);
        titles.addView(subtitle);
        header.addView(titles, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(header);
        page.addView(W.spacer(c, 20));

        // ---- hero capture card
        LinearLayout hero = W.column(c);
        int hp = T.dp(c, 20);
        hero.setPadding(hp, hp, hp, hp);
        hero.setBackground(Glass.accentCard(c));
        // No elevation: an M3 filled card is elevation level 0, and the primary-container fill is
        // what separates it from the page. The 14dp shadow here was M2 thinking - a static card
        // with a drop shadow reads as a raised surface, which no M3 card variant is.

        LinearLayout heroTop = W.row(c);
        TextView heroTag = W.sectionLabel(c, "360° 全景");
        heroTag.setTextColor(T.ON_PRIMARY_CONTAINER);
        heroTop.addView(heroTag, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroTop);
        hero.addView(W.spacer(c, 12));

        TextView heroTitle = W.medium(c, "新建全景", T.TS_DISPLAY, T.ON_PRIMARY_CONTAINER);
        hero.addView(heroTitle);
        TextView heroDesc = W.text(c,
                "云台自动转一圈，相机逐帧拍摄，本地拼接成 360° 全景。",
                T.TS_BODY, T.withAlpha(T.ON_PRIMARY_CONTAINER, 0xCC));
        heroDesc.setPadding(0, T.dp(c, 6), 0, 0);
        heroDesc.setMaxLines(3);
        hero.addView(heroDesc);
        hero.addView(W.spacer(c, 16));

        ActionButton start = W.action(c, "开始拍摄", W.Style.PRIMARY);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                host.openShutter();
            }
        });
        hero.addView(start, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hero.addView(W.spacer(c, 8));
        ActionButton importBtn = W.action(c, "导入全景 / 宽幅图片", W.Style.GLASS);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                host.importPanorama();
            }
        });
        hero.addView(importBtn, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(hero);
        page.addView(W.spacer(c, T.GAP));

        // ---- grade card
        ViewGroup grade = W.card(c, 16);
        LinearLayout gradeHead = W.row(c);
        gradeHead.addView(W.medium(c, "拍摄挡位", T.TS_SECTION, T.TEXT),
                W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gradeHint = W.text(c, "", T.TS_CAPTION, T.TEXT_2);
        gradeHead.addView(gradeHint);
        grade.addView(gradeHead);
        grade.addView(W.spacer(c, 12));
        segmented = new W.Segmented(c, gradeLabels, Prefs.preset(c), new W.OnSegment() {
            @Override
            public void onSegment(int index) {
                Prefs.preset(c, index);
                updateGradeHint(index);
            }
        });
        grade.addView(segmented, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        grade.addView(W.spacer(c, 10));
        gradeNote = W.text(c, gradeDesc[Prefs.preset(c)], T.TS_CAPTION, T.TEXT_3);
        gradeNote.setMaxLines(3);
        grade.addView(gradeNote);
        page.addView(grade);
        page.addView(W.spacer(c, 22));

        updateGradeHint(Prefs.preset(c));
        refresh();
        return scroll;
    }

    void refresh() {
        // The recent-works strip is gone: the bottom tab bar already has a 作品 tab, so
        // duplicating the last shots on the home page was redundant.
        if (segmented != null) {
            segmented.setSelectedSilently(Prefs.preset(c));
            updateGradeHint(Prefs.preset(c));
        }
    }

    private void updateGradeHint(int index) {
        if (gradeHint == null) {
            return;
        }
        gradeHint.setText(gradeShots[index] + " 帧");
        if (gradeNote != null) {
            gradeNote.setText(gradeDesc[index]);
        }
        if (segmented != null) {
            segmented.setSelectedSilently(index);
        }
    }

    /** Short date label for a work file. */
    static String prettyDate(java.io.File file) {
        if (file == null) {
            return "";
        }
        try {
            java.text.SimpleDateFormat fmt =
                    new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA);
            return fmt.format(new java.util.Date(file.lastModified()));
        } catch (Exception e) {
            return "";
        }
    }

    /** Human-readable name for a work file; shared with the album and viewer screens. */
    static String niceName(java.io.File file) {
        if (file == null) {
            return "";
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.replace('_', ' ');
    }
}
