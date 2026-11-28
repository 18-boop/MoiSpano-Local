package com.moispano.lite;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App shell: four native Material 3 pages and an edge-to-edge navigation bar.
 * the detached shutter button. Pages are plain Views — switching is a fade,
 * no fragments, no ViewPager, nothing to inflate.
 */
public final class MainActivity extends Activity implements HomePage.Host, SettingsPage.Host {

    private static final int REQUEST_IMPORT = 40;
    private static final int REQUEST_BLE = 41;

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private FrameLayout pageHost;
    private GlassNav nav;
    private HomePage homePage;
    private AlbumPage albumPage;
    private DevicePage devicePage;
    private SettingsPage settingsPage;
    private View[] pageViews;
    private final List<Dialog> sheets = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.applyStyle(this);
        Insets.edgeToEdge(this, 0);
        DebugLog.init(this);
        buildShell();
    }

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(T.BG);

        // Material 3 wants a flat dynamic surface, so the page host sits straight on the
        // background colour. The aurora atmosphere belonged to the glass skin and went with it.
        pageHost = new FrameLayout(this);
        FrameLayout.LayoutParams hostParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(pageHost, hostParams);
        Insets.padSystemBars(pageHost, true, false, 6, 0);

        homePage = new HomePage(this, this);
        albumPage = new AlbumPage(this, this);
        devicePage = new DevicePage(this, this);
        settingsPage = new SettingsPage(this, this);

        pageViews = new View[]{
                homePage.build(), albumPage.build(), devicePage.build(), settingsPage.build()
        };
        for (View page : pageViews) {
            page.setVisibility(View.GONE);
            pageHost.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        nav = new GlassNav(this, 0, new GlassNav.Listener() {
            @Override
            public void onTab(int index) {
                showPage(index);
            }

            @Override
            public void onShutter() {
                openShutter();
            }
        });
        FrameLayout.LayoutParams navParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(nav, navParams);
        Insets.padSystemBars(nav, false, true, 0, 0);

        setContentView(root);
        showPage(0, false);
        if (getIntent() != null) {
            debugSelectPage(getIntent().getStringExtra("debug_page"));
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            debugSelectPage(intent.getStringExtra("debug_page"));
        }
    }

    /** Debug entry point: {@code am broadcast ... --es cmd page --es page settings}. */
    void debugSelectPage(String page) {
        if (page == null) {
            return;
        }
        switch (page.trim().toLowerCase(java.util.Locale.US)) {
            case "album":
            case "works":
                showPage(1);
                break;
            case "device":
            case "gimbal":
                showPage(2);
                break;
            case "settings":
                showPage(3);
                break;
            case "home":
            default:
                showPage(0);
                break;
        }
    }

    private void showPage(int index) {
        showPage(index, true);
    }

    private void showPage(int index, final boolean animate) {
        if (index < 0 || index >= pageViews.length) {
            return;
        }
        for (int i = 0; i < pageViews.length; i++) {
            final View page = pageViews[i];
            if (i == index) {
                page.setVisibility(View.VISIBLE);
                if (animate) {
                    page.setAlpha(0f);
                    page.setTranslationY(T.dp(this, 12));
                    page.animate().alpha(1f).translationY(0f).setDuration(220).start();
                } else {
                    page.setAlpha(1f);
                    page.setTranslationY(0f);
                }
            } else {
                page.setVisibility(View.GONE);
            }
        }
        if (nav != null) {
            nav.select(index, false);
        }
        refreshPage(index);
    }

    private void refreshPage(int index) {
        switch (index) {
            case 0:
                homePage.refresh();
                break;
            case 1:
                albumPage.refresh();
                break;
            case 2:
                devicePage.resume();
                break;
            case 3:
                settingsPage.refresh();
                break;
            default:
                break;
        }
    }

    void refreshAll() {
        homePage.refresh();
        albumPage.refresh();
        settingsPage.refresh();
    }

    // ---- HomePage.Host ---------------------------------------------------

    @Override
    public void openShutter() {
        startActivity(new Intent(this, CaptureActivity.class));
    }

    @Override
    public void openTab(int index) {
        showPage(index);
    }

    @Override
    public void openViewer(File file) {
        Intent intent = new Intent(this, ViewerActivity.class);
        intent.putExtra(ViewerActivity.EXTRA_PATH, file.getAbsolutePath());
        startActivity(intent);
    }

    @Override
    public void importPanorama() {
        chooseImport();
    }

    @Override
    public void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // ---- SettingsPage.Host -----------------------------------------------

    @Override
    public void reloadUi() {
        recreate();
    }

    @Override
    public void chooseValue(CharSequence title, String[] labels, int selected,
                            final SettingsPage.Pick pick) {
        LinearLayout content = W.column(this);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == selected;
            LinearLayout row = W.row(this);
            row.setPadding(T.dp(this, 14), T.dp(this, 12), T.dp(this, 14), T.dp(this, 12));
            row.setMinimumHeight(T.dp(this, 52));
            row.setBackground(Glass.ripple(this,
                    new android.graphics.drawable.ColorDrawable(0x00000000), T.R_ITEM));
            TextView label = W.medium(this, labels[i], T.TS_BODY + 1, on ? T.ON_TONAL : T.TEXT);
            row.addView(label, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (on) {
                row.addView(new Glyph(this, Glyph.Kind.CHECK, T.ACCENT),
                        new LinearLayout.LayoutParams(T.dp(this, 20), T.dp(this, 20)));
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick.onPick(index);
                    dismissSheets();
                }
            });
            content.addView(row);
            if (i < labels.length - 1) {
                content.addView(W.divider(this));
            }
        }
        Dialog dialog = GlassSheet.show(this, title, content);
        track(dialog);
    }

    @Override
    public void openDebug() {
        startActivity(new Intent(this, DebugActivity.class));
    }

    // ---- import ----------------------------------------------------------

    void chooseImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        startActivityForResult(intent, REQUEST_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        Toast.makeText(this, "正在导入…", Toast.LENGTH_SHORT).show();
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final File imported = PanoramaStore.importPanorama(MainActivity.this,
                            data.getData());
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refreshAll();
                            openViewer(imported);
                        }
                    });
                } catch (final Exception error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "导入失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    // ---- bluetooth permission -------------------------------------------

    boolean ensureBlePermissions() {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        } else {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        if (missing.isEmpty()) {
            return true;
        }
        requestPermissions(missing.toArray(new String[0]), REQUEST_BLE);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_BLE) {
            boolean granted = results.length > 0;
            for (int r : results) {
                granted &= r == PackageManager.PERMISSION_GRANTED;
            }
            if (granted) {
                refreshPage(2);
                Toast.makeText(this, "蓝牙权限已授予，请再点一次连接", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "缺少蓝牙权限，无法连接云台", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---- share -----------------------------------------------------------

    void shareFile(File file) {
        try {
            Uri uri = ShareProvider.uriFor(this, file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/jpeg");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "分享全景图"));
        } catch (Exception e) {
            Toast.makeText(this, "分享失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ---- lifecycle -------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        DebugControl.attachMain(this);
        refreshPage(nav == null ? 0 : nav.selectedIndex());
    }

    @Override
    protected void onPause() {
        if (devicePage != null) {
            devicePage.pause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        DebugControl.detachMain(this);
        dismissSheets();
        ioExecutor.shutdownNow();
        super.onDestroy();
    }

    private void track(Dialog dialog) {
        sheets.add(dialog);
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                sheets.remove(d);
            }
        });
    }

    void dismissSheets() {
        List<Dialog> copy = new ArrayList<>(sheets);
        sheets.clear();
        for (Dialog d : copy) {
            if (d.isShowing()) {
                d.dismiss();
            }
        }
    }
}
