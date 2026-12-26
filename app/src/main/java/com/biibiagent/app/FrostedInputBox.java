package com.biibiagent.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * Shared input shell used by drawer chat, new-chat and video Q&amp;A.
 * It carries no fill: a low-radius outline sits directly on the shared frosted
 * drawer sheet so every part samples one backdrop.
 */
final class FrostedInputBox {
    static final float HEIGHT_DP = 54.0f;
    static final float RADIUS_DP = 6.0f;

    final FrameLayout frame;
    final LinearLayout row;
    private final Context context;

    FrostedInputBox(Context context, View source, boolean dark) {
        this.context = context;
        this.frame = new FrameLayout(context);
        this.frame.setClipChildren(true);
        this.row = new LinearLayout(context);
        this.row.setOrientation(LinearLayout.HORIZONTAL);
        this.row.setGravity(Gravity.CENTER_VERTICAL);
        this.row.setPadding(NativeTheme.dp(context, 12.0f), 0, NativeTheme.dp(context, 5.0f), 0);
        this.frame.addView(this.row, new FrameLayout.LayoutParams(-1, -1));
        applyTheme(dark, source);
    }

    void applyTheme(boolean dark, View source) {
        // Border only (no fill / blur layer); the drawer frosted backdrop shows through.
        GradientDrawable border = NativeTheme.rounded(0, NativeTheme.dp(context, RADIUS_DP));
        border.setStroke(Math.max(1, NativeTheme.dp(context, 0.8f)),
            NativeTheme.hairline(context, dark));
        this.frame.setBackground(border);
        this.frame.setForeground(null);
    }

    void setSource(View source) {
    }
}
