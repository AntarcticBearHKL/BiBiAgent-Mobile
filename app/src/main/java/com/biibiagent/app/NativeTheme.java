package com.biibiagent.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.upstream.CmcdData;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

/* JADX INFO: loaded from: classes3.dex */
final class NativeTheme {
    static final int ACCENT = -41867;
    static final int BLUE = -11756801;
    static final int DEFAULT_QUALITY = 116;
    static final int MAX_QUALITY = 116;
    static final int ORANGE = -24765;
    static final int PINK = -41846;
    static final int ROSE = -9762;
    /** Bilibili pink used for every selected tab pill / label / icon. */
    static final int TAB_PINK = -298343; // 0xFFFB7299
    private static Context appContext;
    private static Typeface roundBold;
    private static Typeface roundMedium;
    private static Typeface roundRegular;
    private static final long[] OWNER_TIER_MIN = {0, 1000, Renderer.DEFAULT_DURATION_TO_PROGRESS_US, SilenceSkippingAudioProcessor.DEFAULT_MINIMUM_SILENCE_DURATION_US, 1000000, DashMediaSource.MIN_LIVE_DEFAULT_START_POSITION_US, 10000000, 30000000};
    private static final int[][] OWNER_TIERS = {new int[]{-591879, -1446414, -6049601}, new int[]{-1182225, -2560801, -7949414}, new int[]{-1445125, -2759436, -8413242}, new int[]{-397840, -927521, -3897705}, new int[]{-267821, -668254, -2516398}, new int[]{-270124, -804957, -2984356}, new int[]{-468772, -1199424, -4102272}, new int[]{-732981, -1860708, -5485477}};
    private static final WeakHashMap<View, Boolean> edgeExclusionEnabled = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> edgeExclusionInstalled = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> edgeExclusionFull = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> edgeExclusionBoth = new WeakHashMap<>();

    private NativeTheme() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("biibiagent_native_ui", 0);
    }

    static String themeMode(Context context) {
        return prefs(context).getString("theme", "system");
    }

    static void setThemeMode(Context context, String mode) {
        prefs(context).edit().putString("theme", mode).apply();
    }

    static int clampQuality(int qn) {
        return Math.max(16, Math.min(AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID, qn <= 0 ? 116 : qn));
    }

    static int quality(Context context) {
        return clampQuality(prefs(context).getInt("quality", AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID));
    }

    static void setQuality(Context context, int qn) {
        prefs(context).edit().putInt("quality", clampQuality(qn)).apply();
    }

    static int previewQuality(Context context) {
        return quality(context);
    }

    static boolean isDark(Context context) {
        String mode = themeMode(context);
        if ("dark".equals(mode)) {
            return true;
        }
        if ("light".equals(mode)) {
            return false;
        }
        int flags = context.getResources().getConfiguration().uiMode & 48;
        return flags == 32;
    }

    static int background(Context context) {
        if (isDark(context)) {
            return ViewCompat.MEASURED_STATE_MASK;
        }
        return -1;
    }

    static int foreground(Context context) {
        if (isDark(context)) {
            return -1;
        }
        return ViewCompat.MEASURED_STATE_MASK;
    }

    static int foreground(Context context, boolean dark) {
        return dark ? -1 : ViewCompat.MEASURED_STATE_MASK;
    }

    static int secondary(Context context) {
        return isDark(context) ? -5855573 : -9539981;
    }

    static int secondary(Context context, boolean dark) {
        return dark ? -5855573 : -9539981;
    }

    static int tertiary(Context context) {
        return isDark(context) ? -9671566 : -6184538;
    }

    static int tertiary(Context context, boolean dark) {
        return dark ? -9671566 : -6184538;
    }

    static int hairline(Context context) {
        return isDark(context) ? 536870911 : 335544320;
    }

    static int hairline(Context context, boolean dark) {
        return dark ? 536870911 : 335544320;
    }

    static int commentSeparator(Context context) {
        return isDark(context) ? 1040187391 : 721420288;
    }

    static int glass(Context context) {
        return isDark(context) ? -1206643692 : -1191182337;
    }

    static int inputGlass(Context context) {
        return isDark(context) ? 352321535 : 234881024;
    }

    static int navBlue(Context context) {
        return isDark(context) ? -11229185 : -16752712;
    }

    static int tabActive(Context context) {
        return tabSelected(context);
    }

    static int tabInactive(Context context) {
        return tabUnselected(context);
    }

    /** Unified selected tab color: Bilibili pink on every tab strip in the app. */
    static int tabSelected(Context context) {
        return TAB_PINK;
    }

    /** Unified unselected tab color: the same gray as the home bottom toolbar. */
    static int tabUnselected(Context context) {
        return secondary(context);
    }

    /** Soft pink pill drawn behind the selected tab. */
    static int tabPill(Context context) {
        return isDark(context) ? 0x33FB7299 : 0xFFFFECF1;
    }

    static int tabPill(Context context, boolean dark) {
        return dark ? 0x33FB7299 : 0xFFFFECF1;
    }

    static int tabUnselected(Context context, boolean dark) {
        return secondary(context, dark);
    }

    static int tabPillStroke(Context context) {
        return isDark(context) ? 0x66FB7299 : 0x40FB7299;
    }

    static int navSoft(Context context) {
        return isDark(context) ? -15588033 : -2298113;
    }

    static int navPill() {
        return 439319798;
    }

    static int videoCornerRadius(Context context) {
        return dp(context, 6.0f);
    }

    static int playColor(Context context, long count) {
        boolean dark = isDark(context);
        if (count >= 10000000) {
            return dark ? -31368 : -2931395;
        }
        if (count >= 1000000) {
            return dark ? -19620 : -3705088;
        }
        if (count >= SilenceSkippingAudioProcessor.DEFAULT_MINIMUM_SILENCE_DURATION_US) {
            return dark ? -8407297 : -13665034;
        }
        if (count >= Renderer.DEFAULT_DURATION_TO_PROGRESS_US) {
            return dark ? -9776222 : -13661606;
        }
        return secondary(context);
    }

    static String commentTime(long pubdate) {
        if (pubdate <= 0) {
            return "";
        }
        long seconds = pubdate > 100000000000L ? pubdate / 1000 : pubdate;
        long age = Math.max(0L, (System.currentTimeMillis() / 1000) - seconds);
        if (age < 3600) {
            return Math.max(1L, age / 60) + "m";
        }
        if (age < 86400) {
            return (age / 3600) + CmcdData.Factory.STREAMING_FORMAT_HLS;
        }
        if (age < 2592000) {
            return (age / 86400) + "d";
        }
        return Math.max(1L, age / 2592000) + "m";
    }

    static String freshness(long pubdate) {
        if (pubdate <= 0) {
            return "";
        }
        long seconds = pubdate > 100000000000L ? pubdate / 1000 : pubdate;
        long age = Math.max(0L, (System.currentTimeMillis() / 1000) - seconds);
        if (age < 3600) {
            return "刚刚";
        }
        if (age < 86400) {
            return (age / 3600) + "小时前";
        }
        if (age < 604800) {
            return (age / 86400) + "天前";
        }
        if (age < 2592000) {
            return (age / 604800) + "周前";
        }
        if (age < 7776000) {
            return (age / 2592000) + "个月前";
        }
        if (age < 31536000) {
            return (age / 7776000) + "季度前";
        }
        return (age / 31536000) + "年前";
    }

    static String count(long value) {
        if (value >= 100000000) {
            double n = value / 1.0E8d;
            return trim(n) + "亿";
        }
        if (value >= Renderer.DEFAULT_DURATION_TO_PROGRESS_US) {
            double n2 = value / 10000.0d;
            return trim(n2) + "万";
        }
        return String.valueOf(value);
    }

    private static String trim(double value) {
        if (value >= 100.0d) {
            return String.valueOf(Math.round(value));
        }
        if (value >= 10.0d) {
            return String.format(Locale.CHINA, "%.1f", Double.valueOf(value)).replace(".0", "");
        }
        return String.format(Locale.CHINA, "%.1f", Double.valueOf(value)).replace(".0", "");
    }

    static int surface(Context context) {
        return isDark(context) ? ViewCompat.MEASURED_STATE_MASK : -1;
    }

    static int card(Context context) {
        return isDark(context) ? -14935010 : -1;
    }

    static int card(Context context, boolean dark) {
        return dark ? -14935010 : -1;
    }

    /** Slightly tinted drawer surface so rounded top corners stay visible on white pages. */
    static int drawerSheet(Context context) {
        return drawerSheet(context, isDark(context));
    }

    static int drawerSheet(Context context, boolean dark) {
        return dark ? 0xFF141416 : 0xFFF7F7FA;
    }

    /** Tint layered over the live blurred content sampled behind frosted drawers. */
    static int drawerTint(Context context, boolean dark) {
        return dark ? 0x9E141416 : 0xA8FCFCFD;
    }

    /** Light frosted tint for the player's bottom tab dock so blurred content stays visible. */
    static int dockGlassTint(Context context) {
        return isDark(context) ? 0x30000000 : 0x42FFFFFF;
    }

    /** Frosted-backdrop tint for chat/video Q&amp;A input shells. */
    static int inputGlassTint(Context context, boolean dark) {
        return dark ? 0x99141416 : 0xA8FCFCFD;
    }

    /** Shared live-glass tint for the video drawer and all player page headers. */
    static int videoGlassTint(Context context, boolean dark) {
        return dark ? 0x30000000 : 0x42FFFFFF;
    }

    /** Maximum software blur radius used by player page headers and glass chrome. */
    static final float MAX_GLASS_BLUR_DP = 60.0f;

    /** Extra-heavy backdrop blur shared by every bottom drawer surface. */
    static final float DRAWER_BLUR_DP = 120.0f;

    static int drawerOutline(Context context) {
        return drawerOutline(context, isDark(context));
    }

    static int drawerOutline(Context context, boolean dark) {
        return dark ? 0x2EFFFFFF : 0x20000000;
    }

    static int feedBackground(Context context) {
        if (isDark(context)) {
            return ViewCompat.MEASURED_STATE_MASK;
        }
        return -1;
    }

    static int mediaPlaceholder(Context context) {
        return isDark(context) ? -15065046 : -1775636;
    }

    static int freshnessColor(long pubdate) {
        if (pubdate <= 0) {
            return -7696484;
        }
        long seconds = pubdate > 100000000000L ? pubdate / 1000 : pubdate;
        long age = Math.max(0L, (System.currentTimeMillis() / 1000) - seconds);
        if (age < 86400) {
            return -2525087;
        }
        if (age < 604800) {
            return -3565233;
        }
        if (age < 2592000) {
            return -11560574;
        }
        if (age < 7776000) {
            return -10713657;
        }
        return age < 31536000 ? -7702344 : -7696484;
    }

    static int dp(Context context, float value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radiusPx);
        return drawable;
    }

    static GradientDrawable circle(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(1);
        drawable.setColor(color);
        return drawable;
    }

    static int glassBarColor(Context context) {
        return isDark(context) ? -536870912 : -1191182337;
    }

    static int glassBarColor(Context context, boolean dark) {
        return dark ? -536870912 : -1191182337;
    }

    static int solidGlassColor(Context context) {
        return surface(context);
    }

    static int glassChromeColor(Context context) {
        return isDark(context) ? -536870912 : -1191182337;
    }

    static GradientDrawable glassHeader(Context context) {
        return rounded(glassChromeColor(context), 0.0f);
    }

    private static int[] ownerTier(long followers) {
        int index = 0;
        for (int i = 0; i < OWNER_TIER_MIN.length; i++) {
            if (followers >= OWNER_TIER_MIN[i]) {
                index = i;
            }
        }
        return OWNER_TIERS[index];
    }

    static int[] ownerGradientColors(Context context, long followers) {
        int[] tier = ownerTier(Math.max(0L, followers));
        if (isDark(context)) {
            return new int[]{blend(tier[0], ViewCompat.MEASURED_STATE_MASK, 0.8f), blend(tier[1], ViewCompat.MEASURED_STATE_MASK, 0.86f)};
        }
        return new int[]{tier[0], tier[1]};
    }

    static int ownerAccent(Context context, long followers) {
        int[] tier = ownerTier(Math.max(0L, followers));
        return isDark(context) ? blend(tier[2], ViewCompat.MEASURED_STATE_MASK, 0.3f) : tier[2];
    }

    static int[] ownerRingColors(Context context, long followers) {
        int[] gradient = ownerGradientColors(context, followers);
        int accent = ownerAccent(context, followers);
        return new int[]{accent, gradient[0], gradient[1], accent};
    }

    static GradientDrawable ownerGradient(Context context, long followers, float radiusPx) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, ownerGradientColors(context, followers));
        drawable.setCornerRadius(radiusPx);
        drawable.setStroke(Math.max(1, dp(context, 0.5f)), hairline(context));
        return drawable;
    }

    /** Owner page top card: flush to the screen top, rounded only at the bottom. */
    static GradientDrawable ownerSheetGradient(Context context, long followers, float bottomRadiusPx) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, ownerGradientColors(context, followers));
        float radius = Math.max(0.0f, bottomRadiusPx);
        drawable.setCornerRadii(new float[]{0.0f, 0.0f, 0.0f, 0.0f, radius, radius, radius, radius});
        drawable.setStroke(Math.max(1, dp(context, 0.5f)), hairline(context));
        return drawable;
    }

    /** Opaque owner-colored glass fallback base for the UP page hero. */
    static GradientDrawable ownerGlassBase(Context context, long followers, float bottomRadiusPx) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, ownerGradientColors(context, followers));
        float radius = Math.max(0.0f, bottomRadiusPx);
        drawable.setCornerRadii(new float[]{0.0f, 0.0f, 0.0f, 0.0f, radius, radius, radius, radius});
        drawable.setStroke(Math.max(1, dp(context, 0.8f)), isDark(context) ? 0x2EFFFFFF : 0x66FFFFFF);
        return drawable;
    }

    /** Translucent owner-tier gradient layered over the frosted feed blur. */
    static GradientDrawable ownerGlassTint(Context context, long followers) {
        int[] base = ownerGradientColors(context, followers);
        int alpha = isDark(context) ? 0xA6 : 0x8C;
        int top = (base[0] & 0x00FFFFFF) | (alpha << 24);
        int bottom = (base[1] & 0x00FFFFFF) | (alpha << 24);
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
    }

    static int blend(int from, int to, float amount) {
        float t = Math.max(0.0f, Math.min(1.0f, amount));
        int a = Math.round(Color.alpha(from) + ((Color.alpha(to) - Color.alpha(from)) * t));
        int r = Math.round(Color.red(from) + ((Color.red(to) - Color.red(from)) * t));
        int g = Math.round(Color.green(from) + ((Color.green(to) - Color.green(from)) * t));
        int b = Math.round(Color.blue(from) + ((Color.blue(to) - Color.blue(from)) * t));
        return Color.argb(a, r, g, b);
    }

    static GradientDrawable glassPanel(Context context, float radiusPx) {
        GradientDrawable drawable = rounded(glass(context), radiusPx);
        drawable.setStroke(Math.max(1, dp(context, 0.5f)), hairline(context));
        return drawable;
    }

    static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
        loadRoundFonts();
    }

    static Context appContext() {
        return appContext;
    }

    private static void loadRoundFonts() {
        if (roundRegular != null || appContext == null) {
            return;
        }
        try {
            roundRegular = appContext.getResources().getFont(R.font.alibaba_puhuiti_regular);
            roundMedium = appContext.getResources().getFont(R.font.alibaba_puhuiti_medium);
            roundBold = appContext.getResources().getFont(R.font.alibaba_puhuiti_bold);
        } catch (Throwable th) {
            roundRegular = null;
            roundMedium = null;
            roundBold = null;
        }
    }

    static Typeface bodyTypeface() {
        loadRoundFonts();
        if (roundMedium != null) {
            return roundMedium;
        }
        return roundRegular != null ? roundRegular : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    }

    static Typeface titleTypeface() {
        loadRoundFonts();
        if (roundBold != null) {
            return roundBold;
        }
        return roundMedium != null ? roundMedium : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    }

    static Typeface lightTypeface() {
        loadRoundFonts();
        return roundRegular != null ? roundRegular : bodyTypeface();
    }

    static Typeface boldTypeface() {
        loadRoundFonts();
        return roundBold != null ? roundBold : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    }

    static Typeface numberTypeface() {
        return bodyTypeface();
    }

    static int cardTitleColor(Context context) {
        return (foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-1207959552);
    }

    static void applyIosLineHeight(TextView view, float lineHeightSp) {
        if (view == null) {
            return;
        }
        float scaledDensity = view.getResources().getDisplayMetrics().scaledDensity;
        Paint.FontMetrics metrics = view.getPaint().getFontMetrics();
        float fontLineHeight = metrics.descent - metrics.ascent;
        float target = lineHeightSp * scaledDensity;
        view.setLineSpacing(target - fontLineHeight, 1.0f);
    }

    static void excludeSystemEdgeGestures(View view) {
        requestSystemEdgeExclusion(view, false);
    }

    static void blockSystemBackGesture(View view) {
        requestSystemEdgeExclusion(view, true);
    }

    private static void requestSystemEdgeExclusion(final View view, boolean fullHeight) {
        if (view == null || Build.VERSION.SDK_INT < 29) {
            return;
        }
        edgeExclusionEnabled.put(view, Boolean.TRUE);
        edgeExclusionFull.put(view, Boolean.valueOf(fullHeight));
        if (!Boolean.TRUE.equals(edgeExclusionInstalled.get(view))) {
            edgeExclusionInstalled.put(view, Boolean.TRUE);
            view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override // android.view.View.OnLayoutChangeListener
                public final void onLayoutChange(View view2, int i, int i2, int i3, int i4, int i5, int i6, int i7, int i8) {
                    NativeTheme.applyEdgeExclusion(view2);
                }
            });
        }
        view.post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                NativeTheme.applyEdgeExclusion(view);
            }
        });
    }

    static void setBothSidesEdgeExclusion(View view, boolean bothSides) {
        if (view == null) return;
        edgeExclusionBoth.put(view, Boolean.valueOf(bothSides));
        applyEdgeExclusion(view);
    }

    static void allowSystemEdgeGestures(View view) {
        if (view == null || Build.VERSION.SDK_INT < 29) {
            return;
        }
        edgeExclusionEnabled.put(view, Boolean.FALSE);
        edgeExclusionBoth.put(view, Boolean.FALSE);
        try {
            view.setSystemGestureExclusionRects(Collections.emptyList());
        } catch (Throwable th) {
        }
    }

    static void excludeSystemEdgeGestures(Dialog dialog) {
        Window window;
        if (dialog != null && (window = dialog.getWindow()) != null) {
            excludeSystemEdgeGestures(window.getDecorView());
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void applyEdgeExclusion(View view) {
        if (view == null || Build.VERSION.SDK_INT < 29) {
            return;
        }
        if (Boolean.FALSE.equals(edgeExclusionEnabled.get(view))) {
            try {
                view.setSystemGestureExclusionRects(Collections.emptyList());
                return;
            } catch (Throwable th) {
                return;
            }
        }
        int width = view.getWidth();
        int height = view.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        Context context = view.getContext();
        List<Rect> rects = new ArrayList<>(2);
        if (Boolean.TRUE.equals(edgeExclusionFull.get(view))) {
            int edge = Math.min(width / 2, Math.round(dp(context, 200.0f)));
            rects.add(new Rect(0, 0, edge, height));
            rects.add(new Rect(width - edge, 0, width, height));
        } else {
            // Reserve the right band for the in-app edge search; when the home feed's
            // left/right swipe-to-search is enabled, reserve the matching left band too.
            int edge = Math.min(width / 2, Math.round(dp(context, 56.0f)));
            int band = Math.min(height, Math.round(dp(context, 200.0f)));
            int top = Math.max(0, (height - band) / 2);
            int bottom = Math.min(height, top + band);
            rects.add(new Rect(width - edge, top, width, bottom));
            if (Boolean.TRUE.equals(edgeExclusionBoth.get(view))) {
                rects.add(new Rect(0, top, edge, bottom));
            }
        }
        try {
            view.setSystemGestureExclusionRects(rects);
        } catch (Throwable th2) {
        }
    }

    static void applySystemBars(Activity activity) {
        Window window = activity.getWindow();
        int appearance = 0;
        window.setStatusBarColor(0);
        window.setNavigationBarColor(0);
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(1792);
        boolean dark = isDark(activity);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                if (!dark) {
                    appearance = 24;
                }
                controller.setSystemBarsAppearance(appearance, 24);
                return;
            }
            return;
        }
        if (!dark) {
            decor.setSystemUiVisibility(1792 | 8192);
        }
    }
}
