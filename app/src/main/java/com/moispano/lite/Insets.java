package com.moispano.lite;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/** Edge-to-edge helpers. targetSdk 35 forces edge-to-edge on Android 15+. */
final class Insets {

    private Insets() {
    }

    static void edgeToEdge(Activity activity, int navigationBarContrast) {
        Window window = activity.getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (navigationBarContrast > 0) {
            window.setNavigationBarColor(navigationBarContrast);
        }
        applyBarIconContrast(activity);
    }

    /**
     * Light Material You surfaces need dark status/nav icons — without this the system keeps the
     * white icons it uses over the dark glass canvas and the clock disappears into the wallpaper.
     */
    static void applyBarIconContrast(Activity activity) {
        if (activity == null) {
            return;
        }
        boolean lightSurface = !T.isDark();
        View decor = activity.getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = decor.getWindowInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(lightSurface ? mask : 0, mask);
            }
        } else {
            int flags = decor.getSystemUiVisibility();
            if (lightSurface) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    static int statusBarHeight(Context context) {
        return systemBarHeight(context, "status_bar_height");
    }

    static int navigationBarHeight(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return context.getResources().getDimensionPixelSize(id);
        }
        return T.dp(context, 48);
    }

    private static int systemBarHeight(Context context, String name) {
        int id = context.getResources().getIdentifier(name, "dimen", "android");
        if (id > 0) {
            return context.getResources().getDimensionPixelSize(id);
        }
        return T.dp(context, 24);
    }

    /**
     * Applies top padding for the status bar and bottom padding that clears the
     * gesture/navigation bar, keeping the original padding intact.
     */
    static void padSystemBars(View view, final boolean top, final boolean bottom,
                              final int extraTopDp, final int extraBottomDp) {
        final int pL = view.getPaddingLeft();
        final int pT = view.getPaddingTop();
        final int pR = view.getPaddingRight();
        final int pB = view.getPaddingBottom();
        // Extra margins are authored in dp like every other dimension in the UI.
        final int extraTop = T.dp(view.getContext(), extraTopDp);
        final int extraBottom = T.dp(view.getContext(), extraBottomDp);
        view.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int topInset = 0;
                int bottomInset = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    topInset = bars.top;
                    bottomInset = bars.bottom;
                } else {
                    //noinspection deprecation
                    topInset = insets.getSystemWindowInsetTop();
                    //noinspection deprecation
                    bottomInset = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(pL,
                        pT + (top ? topInset + extraTop : 0),
                        pR,
                        pB + (bottom ? bottomInset + extraBottom : 0));
                return insets;
            }
        });
        view.requestApplyInsets();
    }
}
