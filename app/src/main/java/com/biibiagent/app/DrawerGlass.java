package com.biibiagent.app;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;

/** Shared frosted-glass backdrop helpers for dialog-hosted drawers. */
final class DrawerGlass {
    private DrawerGlass() {
    }

    /** Rounded top clip with a solid fallback tint and deliberately no stroke. */
    static GradientDrawable clipBackground(Context context) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(NativeTheme.drawerSheet(context));
        float radius = NativeTheme.dp(context, 18.0f);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0.0f, 0.0f, 0.0f, 0.0f});
        return background;
    }

    static FrostedBackdropView backdrop(Context context) {
        FrostedBackdropView blur = new FrostedBackdropView(context);
        blur.setBlurRadiusDp(NativeTheme.DRAWER_BLUR_DP);
        blur.setGpuBlurEnabled(false);
        blur.setTint(NativeTheme.drawerTint(context, NativeTheme.isDark(context)));
        View source = activitySource(context);
        if (source != null) {
            blur.setSource(source);
        }
        return blur;
    }

    /**
     * Wrap bottom-drawer dialog content with a blurred backdrop that matches the
     * measured content height (kept at 1px during measure so it never stretches a
     * wrap-content sheet to the whole window).
     */
    static FrameLayout wrapSheet(Context context, View content) {
        FrameLayout frame = new FrameLayout(context);
        frame.setBackground(clipBackground(context));
        frame.setClipChildren(true);
        frame.setClipToOutline(true);
        final FrostedBackdropView blur = backdrop(context);
        frame.addView(blur, new FrameLayout.LayoutParams(-1, 1));
        frame.addView(content, new FrameLayout.LayoutParams(-1, -2));
        frame.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                View backdrop = frame.getChildAt(0);
                if (backdrop == null || frame.getHeight() <= 0) return;
                if (backdrop.getLayoutParams().height != frame.getHeight()) {
                    backdrop.getLayoutParams().height = frame.getHeight();
                    backdrop.requestLayout();
                }
            }
        });
        return frame;
    }

    static View activitySource(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                Activity activity = (Activity) current;
                if (activity.getWindow() != null) {
                    View decor = activity.getWindow().getDecorView();
                    if (decor != null) return decor;
                }
                return activity.findViewById(android.R.id.content);
            }
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == null || base == current) break;
            current = base;
        }
        return null;
    }
}
