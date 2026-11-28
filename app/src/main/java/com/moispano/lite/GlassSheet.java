package com.moispano.lite;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Glass bottom sheet (native Dialog, no library).
 *
 * 28 dp top radius, drag handle, dimmed backdrop, spring-in animation, and a
 * hard 86 % height cap so long parameter lists always stay scrollable.
 */
final class GlassSheet {

    private GlassSheet() {
    }

    static Dialog show(Activity activity, CharSequence title, View content) {
        return show(activity, title, content, null);
    }

    static Dialog show(Activity activity, CharSequence title, View content, View footer) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setCancelable(true);

        Context c = activity;
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        int screenH = c.getResources().getDisplayMetrics().heightPixels;
        int sideMargin = T.dp(c, 8);
        int pad = T.dp(c, 18);
        int contentWidth = screenW - sideMargin * 2 - pad * 2;

        LinearLayout shell = W.column(c);
        shell.setPadding(pad, T.dp(c, 8), pad, T.dp(c, 14));
        // M3 bottom sheet: a filled surface-container plate with a scrim behind it. No blur.
        shell.setBackground(Glass.panel(c, T.R_SHEET));
        View sheetBody = shell;
        // Modal bottom sheet is elevation Level 1 (1dp) per the official component table; the
        // surface-container fill does the separating, the shadow only confirms it floats.
        Glass.elevate(shell, T.R_SHEET, 1f);

        // drag handle
        FrameLayout handleBox = new FrameLayout(c);
        handleBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, T.dp(c, 18)));
        View handle = new View(c);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(T.dp(c, 38), T.dp(c, 4), Gravity.CENTER);
        handle.setLayoutParams(hp);
        handle.setBackground(rounded(c, T.TEXT_3, 99));
        handleBox.addView(handle);
        shell.addView(handleBox);

        // header
        LinearLayout header = W.row(c);
        header.setMinimumHeight(T.dp(c, 46));
        TextView heading = W.medium(c, title, 22, T.TEXT);
        header.addView(heading, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout close = W.iconButton(c, Glyph.Kind.CLOSE, 36, 16, new Runnable() {
            @Override
            public void run() {
                dialog.dismiss();
            }
        });
        close.setBackground(Glass.rippleCircle(c, Glass.circle(c, false)));
        header.addView(close);
        shell.addView(header);
        shell.addView(W.spacer(c, 6));

        // body
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(scroll, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (footer != null) {
            shell.addView(W.spacer(c, 10));
            shell.addView(footer);
        }

        dialog.setContentView(sheetBody);
        Insets.padSystemBars(shell, false, true, 0, 14);
        dialog.show();

        // measure and cap the height
        content.measure(View.MeasureSpec.makeMeasureSpec(contentWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int contentH = content.getMeasuredHeight();
        int chromeH = T.dp(c, 18 + 46 + 6 + 14)
                + (footer == null ? 0 : footer.getMeasuredHeight() + T.dp(c, 10))
                + Insets.navigationBarHeight(c)
                + T.dp(c, 12);
        int maxH = (int) (screenH * 0.86f);
        int desired = contentH + chromeH;
        int height = Math.min(desired, maxH);
        boolean scrollable = desired > maxH;
        LinearLayout.LayoutParams sp = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        sp.height = scrollable
                ? Math.max(T.dp(c, 120), height - chromeH)
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        scroll.setLayoutParams(sp);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            window.setWindowAnimations(R.style.MoiSheetAnim);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            params.horizontalMargin = 0f;
            window.setAttributes(params);
            window.setLayout(screenW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    /** A tiny "toast-like" glass popover used for transient confirmations. */
    static Dialog info(Activity activity, CharSequence title, CharSequence body,
                       CharSequence confirmLabel) {
        LinearLayout content = W.column(activity);
        TextView text = W.text(activity, body, T.TS_BODY, T.TEXT_2);
        content.addView(text);
        final Dialog[] holder = new Dialog[1];
        ActionButton ok = W.action(activity, confirmLabel, W.Style.PRIMARY);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
            }
        });
        content.addView(W.spacer(activity, 16));
        content.addView(ok, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder[0] = show(activity, title, content);
        return holder[0];
    }

    static android.graphics.drawable.Drawable rounded(Context c, int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(T.dpf(c, radiusDp));
        return d;
    }

    static TextView note(Context c, CharSequence text) {
        TextView v = W.text(c, text, T.TS_CAPTION, T.TEXT_3);
        v.setPadding(T.dp(c, 2), T.dp(c, 6), T.dp(c, 2), T.dp(c, 2));
        if (TextUtils.isEmpty(text)) {
            v.setVisibility(View.GONE);
        }
        return v;
    }
}
