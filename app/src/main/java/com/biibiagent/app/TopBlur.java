package com.biibiagent.app;

import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

/* JADX INFO: loaded from: classes3.dex */
final class TopBlur {
    static final int EXTRA_DP = 14;

    private TopBlur() {
    }

    static int insetTop(View view) {
        return insetTop(view, null);
    }

    static int insetTop(View view, WindowInsets supplied) {
        DisplayCutout cutout;
        WindowInsets insets = supplied;
        if (insets == null && view != null) {
            insets = view.getRootWindowInsets();
        }
        int top = insets == null ? 0 : insets.getSystemWindowInsetTop();
        if (Build.VERSION.SDK_INT >= 28 && insets != null && (cutout = insets.getDisplayCutout()) != null) {
            top = Math.max(top, cutout.getSafeInsetTop());
        }
        if (top > 0) {
            return top;
        }
        if (view == null) {
            return 0;
        }
        int id = view.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? view.getResources().getDimensionPixelSize(id) : NativeTheme.dp(view.getContext(), 24.0f);
    }

    static int height(View view, int extraDp) {
        return insetTop(view) + NativeTheme.dp(view.getContext(), extraDp);
    }

    static void apply(FrostedBackdropView blur, View host, int extraDp) {
        if (blur == null || host == null) {
            return;
        }
        blur.setClickable(false);
        blur.setFadeBottom(true);
        blur.setGpuBlurEnabled(false);
        blur.setBlurRadiusDp(44.0f);
        blur.setTint(NativeTheme.glassBarColor(host.getContext()));
        update(blur, host, extraDp);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static void update(FrostedBackdropView blur, View host, int extraDp) {
        if (blur == null || host == null) {
            return;
        }
        int top = insetTop(host);
        int height = NativeTheme.dp(host.getContext(), extraDp) + top;
        ViewGroup.LayoutParams params = blur.getLayoutParams();
        if (params != null && params.height != height) {
            params.height = height;
            blur.setLayoutParams(params);
        }
        blur.setFadeStops(top / height, 1.0f);
    }

    static void install(final ViewGroup host, final FrostedBackdropView blur, final int extraDp) {
        apply(blur, host, extraDp);
        host.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override // android.view.View.OnApplyWindowInsetsListener
            public final WindowInsets onApplyWindowInsets(View view, WindowInsets windowInsets) {
                return TopBlur.lambda$install$0(blur, host, extraDp, view, windowInsets);
            }
        });
        host.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override // android.view.View.OnLayoutChangeListener
            public final void onLayoutChange(View view, int i, int i2, int i3, int i4, int i5, int i6, int i7, int i8) {
                TopBlur.update(blur, host, extraDp);
            }
        });
        host.requestApplyInsets();
    }

    static /* synthetic */ WindowInsets lambda$install$0(FrostedBackdropView blur, ViewGroup host, int extraDp, View view, WindowInsets insets) {
        update(blur, host, extraDp);
        return insets;
    }
}
