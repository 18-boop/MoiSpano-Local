package com.moispano.lite;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Live in-app debug console and log exporter. */
public final class DebugActivity extends Activity {
    private static final int REQUEST_EXPORT = 701;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView console;
    private TextView summary;
    private ScrollView scrollView;
    private boolean resumed;
    private String lastText = "";

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!resumed) {
                return;
            }
            String text = DebugLog.snapshot();
            if (!text.equals(lastText)) {
                lastText = text;
                console.setText(text);
                summary.setText("实时日志 · " + text.split("\n").length + " 行");
                scrollView.post(new Runnable() {
                    @Override
                    public void run() {
                        scrollView.fullScroll(ScrollView.FOCUS_DOWN);
                    }
                });
            }
            handler.postDelayed(this, 500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.applyStyle(this);
        DebugLog.init(this);
        Insets.edgeToEdge(this, 0);
        buildInterface();
    }

    private void buildInterface() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(T.BG);
        root.setBackgroundColor(T.BG);
        root.addView(new android.view.View(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = W.column(this);
        column.setPadding(T.dp(this, T.PAGE_PAD), T.dp(this, 10),
                T.dp(this, T.PAGE_PAD), T.dp(this, 16));
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Insets.padSystemBars(column, true, true, 6, 10);

        LinearLayout top = W.row(this);
        top.addView(W.iconButton(this, Glyph.Kind.BACK, 44, 20, new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }));
        top.addView(W.spacerH(this, 12));
        top.addView(W.medium(this, "调试日志", 22, T.TEXT),
                W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Chip clear = W.chip(this, "清空", false, new Runnable() {
            @Override
            public void run() {
                DebugLog.clear();
                lastText = "";
                console.setText("");
                summary.setText("实时日志 · 0 行");
                Toast.makeText(DebugActivity.this, "内存日志已清空，磁盘日志仍在",
                        Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(clear);
        Chip export = W.chip(this, "导出", true, new Runnable() {
            @Override
            public void run() {
                exportLog();
            }
        });
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ep.setMargins(T.dp(this, 8), 0, 0, 0);
        top.addView(export, ep);
        column.addView(top);
        column.addView(W.spacer(this, 12));

        summary = W.text(this, "实时日志 · 0 行", 11, T.TEXT_3);
        summary.setGravity(Gravity.START);
        column.addView(summary);
        column.addView(W.spacer(this, 8));

        ViewGroup consoleCard = W.card(this, 12, 18);
        consoleCard.setPadding(T.dp(this, 10), T.dp(this, 10), T.dp(this, 10), T.dp(this, 10));
        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        console = new TextView(this);
        console.setTextColor(T.TEXT);
        console.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        console.setTypeface(T.mono());
        console.setLineSpacing(0f, 1.25f);
        console.setPadding(T.dp(this, 2), T.dp(this, 2), T.dp(this, 2), T.dp(this, 2));
        console.setMovementMethod(new ScrollingMovementMethod());
        console.setTextIsSelectable(true);
        scrollView.addView(console, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        consoleCard.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        column.addView(consoleCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        column.addView(W.spacer(this, 10));

        TextView hint = W.text(this,
                "磁盘日志：" + (DebugLog.getLogFile() == null ? "-" : DebugLog.getLogFile().getAbsolutePath())
                        + "\n也可用 adb logcat -s MoisPano 实时查看。",
                10, T.TEXT_3);
        hint.setTextIsSelectable(true);
        column.addView(hint);

        setContentView(root);
    }

    private void exportLog() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "moispano-debug-" + stamp + ".txt");
        startActivityForResult(intent, REQUEST_EXPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
            if (stream == null) {
                throw new IllegalStateException("无法打开导出文件");
            }
            String header = "MoisPano debug log\n"
                    + "exported " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + "\n\n";
            stream.write(header.getBytes(StandardCharsets.UTF_8));
            DebugLog.writeTo(stream);
            Toast.makeText(this, "日志已导出", Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            Toast.makeText(this, "导出失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
