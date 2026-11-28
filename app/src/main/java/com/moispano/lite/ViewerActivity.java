package com.moispano.lite;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 查看器 — full-bleed panorama with floating glass chrome. The image owns the
 * screen; every control is a translucent capsule on top of it.
 */
public final class ViewerActivity extends Activity {

    public static final String EXTRA_PATH = "com.moispano.lite.extra.PATH";
    private static final int REQUEST_STORAGE = 51;

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private PanoramaView panoramaView;
    private File panoramaFile;
    private ActionButton saveButton;
    private TextView hint;
    private View loading;
    private android.app.Dialog sheet;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.applyStyle(this);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) {
            finish();
            return;
        }
        panoramaFile = new File(path);
        Insets.edgeToEdge(this, 0x66000000);
        buildInterface();
    }

    private void buildInterface() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        panoramaView = new PanoramaView(this, panoramaFile.getAbsolutePath(),
                new PanoramaRenderer.Listener() {
                    @Override
                    public void onReady() {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                loading.setVisibility(View.GONE);
                                hint.setText("拖动查看 · 双指缩放 · 双击复位");
                            }
                        });
                    }

                    @Override
                    public void onError(final String message) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                loading.setVisibility(View.GONE);
                                hint.setText(message);
                                hint.setTextColor(T.WARN);
                            }
                        });
                    }
                });
        root.addView(panoramaView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- top bar
        LinearLayout top = W.row(this);
        top.setPadding(T.dp(this, 12), T.dp(this, 8), T.dp(this, 12), T.dp(this, 8));
        top.addView(W.iconButton(this, Glyph.Kind.BACK, 44, 20, new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }));
        LinearLayout titleBox = W.column(this);
        titleBox.setPadding(T.dp(this, 12), T.dp(this, 8), T.dp(this, 12), T.dp(this, 8));
        titleBox.setBackground(Glass.pill(this));
        TextView name = W.medium(this, HomePage.niceName(panoramaFile), T.TS_BODY, T.TEXT);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBox.addView(name);
        TextView meta = W.text(this, "360° 全景 · " + HomePage.prettyDate(panoramaFile),
                T.TS_CAPTION - 1, T.TEXT_2);
        titleBox.addView(meta);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMargins(T.dp(this, 10), 0, T.dp(this, 10), 0);
        top.addView(titleBox, titleParams);
        top.addView(W.iconButton(this, Glyph.Kind.MORE, 44, 20, new Runnable() {
            @Override
            public void run() {
                showMore();
            }
        }));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(top, topParams);
        Insets.padSystemBars(top, true, false, 6, 0);

        // ---- bottom console
        LinearLayout bottom = W.column(this);
        bottom.setPadding(T.dp(this, 16), T.dp(this, 14), T.dp(this, 16), T.dp(this, 14));
        bottom.setBackground(Glass.card(this, T.R_SHEET));
        // Floating chrome over content: 3dp is elevation Level 2, the level the official table
        // gives the navigation bar. The 16dp it had was two levels past anything M3 assigns.
        Glass.elevate(bottom, T.R_SHEET, 3f);
        hint = W.text(this, "正在加载全景图…", T.TS_CAPTION, T.TEXT_2);
        hint.setGravity(Gravity.CENTER);
        hint.setMaxLines(2);
        bottom.addView(hint);
        bottom.addView(W.spacer(this, 12));
        LinearLayout actions = W.row(this);
        ActionButton reset = W.action(this, "复位视角", W.Style.GLASS);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                panoramaView.resetView();
            }
        });
        actions.addView(reset, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        saveButton = W.action(this, "保存到相册", W.Style.PRIMARY);
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                saveWithPermission();
            }
        });
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f);
        saveParams.setMargins(T.dp(this, 10), 0, 0, 0);
        actions.addView(saveButton, saveParams);
        bottom.addView(actions);
        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        bottomParams.setMargins(T.dp(this, 12), 0, T.dp(this, 12), T.dp(this, 10));
        root.addView(bottom, bottomParams);
        Insets.padSystemBars(bottom, false, true, 0, 6);

        // ---- loading overlay
        loading = W.empty(this, Glyph.Kind.LOADING, "正在载入全景",
                "本地解码 · 不联网");
        FrameLayout.LayoutParams loadParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(loading, loadParams);

        setContentView(root);
    }

    private void showMore() {
        LinearLayout content = W.column(this);
        content.addView(W.rowItem(this, Glyph.Kind.SAVE, "保存到相册",
                "写入 Pictures / MoisPanoLite", true, new Runnable() {
                    @Override
                    public void run() {
                        dismissSheet();
                        saveWithPermission();
                    }
                }));
        content.addView(W.divider(this));
        content.addView(W.rowItem(this, Glyph.Kind.SHARE, "分享", "通过系统分享面板发送", true,
                new Runnable() {
                    @Override
                    public void run() {
                        dismissSheet();
                        share();
                    }
                }));
        content.addView(W.divider(this));
        content.addView(W.rowItem(this, Glyph.Kind.INFO, "详细信息",
                "大小 " + Math.max(1, panoramaFile.length() / 1024) + " KB · 原图存储", false, null));
        content.addView(W.divider(this));
        content.addView(W.rowItem(this, Glyph.Kind.DELETE, "删除这张全景", "不可恢复", false,
                new Runnable() {
                    @Override
                    public void run() {
                        dismissSheet();
                        if (panoramaFile.delete()) {
                            Toast.makeText(ViewerActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                            finish();
                        } else {
                            Toast.makeText(ViewerActivity.this, "删除失败", Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        sheet = GlassSheet.show(this, "作品操作", content);
    }

    private void dismissSheet() {
        if (sheet != null && sheet.isShowing()) {
            sheet.dismiss();
        }
    }

    private void share() {
        try {
            Uri uri = ShareProvider.uriFor(this, panoramaFile);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/jpeg");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "分享全景图"));
        } catch (Exception e) {
            Toast.makeText(this, "分享失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void saveWithPermission() {
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        saveToGallery();
    }

    private void saveToGallery() {
        saveButton.setEnabled(false);
        saveButton.setText("正在保存…");
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    PanoramaStore.saveToGallery(ViewerActivity.this, panoramaFile);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(ViewerActivity.this,
                                    "已保存到相册 / Pictures / MoisPanoLite", Toast.LENGTH_LONG).show();
                            resetSaveButton();
                        }
                    });
                } catch (final Exception error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(ViewerActivity.this,
                                    "保存失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                            resetSaveButton();
                        }
                    });
                }
            }
        });
    }

    private void resetSaveButton() {
        saveButton.setEnabled(true);
        saveButton.setText("保存到相册");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            saveToGallery();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (panoramaView != null) {
            panoramaView.onResume();
        }
    }

    @Override
    protected void onPause() {
        if (panoramaView != null) {
            panoramaView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        dismissSheet();
        ioExecutor.shutdownNow();
        super.onDestroy();
    }
}
