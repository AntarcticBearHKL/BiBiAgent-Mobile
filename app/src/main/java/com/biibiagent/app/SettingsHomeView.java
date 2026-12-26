package com.biibiagent.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewPropertyAnimator;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class SettingsHomeView extends FrameLayout implements SideLyingMode.Listener {
    private final Context context;
    private final FrameLayout contentHost;
    private ImageView transitionLayer;
    private TextView cacheValue;
    private Dialog drawer;
    private final Host host;
    private final String[] layoutLabels;
    private TextView layoutValue;
    private final String[] storyLabels;
    private TextView storyValue;
    private final LinearLayout list;
    private final String[] qualityLabels;
    private TextView qualityValue;
    private final int[] qualityValues;
    private final ScrollView scroll;
    private final Handler accountMain = new Handler(Looper.getMainLooper());
    private JSONObject accountInfo;
    private long accountLoadedAt;
    private int accountGeneration;
    private boolean accountLoadFailed;
    private ImageView accountAvatar;
    private TextView accountName;
    private TextView accountMeta;
    private TextView accountStats;
    private TextView accountSign;
    private boolean sectionAnimating;
    private int section = -1;
    private int buildingSection = -1;
    private final int[] sectionStarts = new int[8];
    private final int[] sectionEnds = new int[8];
    private View appearanceRow;
    private SettingsToggle sideLyingToggle;
    private final String[] themeLabels;
    private TextView themeValue;
    private final String[] themeValues;
    private TextView sourceValue;
    private TextView danmakuWeightValue;

    interface Host {
        void settingsFeedFilterChanged();

        void settingsLayoutChanged(int i);

        void settingsStoryModeChanged();

        boolean settingsLoggedIn();

        JSONObject settingsAccount();

        void settingsResetTutorials();

        void settingsLogin();

        void settingsLogout();

        void settingsThemeChanged();
    }

    /* JADX INFO: Access modifiers changed from: private */
    interface Picker {
        void onPick(int i);
    }

    SettingsHomeView(Context context, Host host) {
        super(context);
        this.themeLabels = new String[]{"跟随系统", "浅色", "深色"};
        this.themeValues = new String[]{"system", "light", "dark"};
        this.qualityLabels = new String[]{"1080P60", "1080P+", "1080P", "720P60", "720P", "480P", "360P"};
        this.qualityValues = new int[]{AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID, 112, 80, 74, 64, 32, 16};
        this.layoutLabels = HomeFeedLayout.labels;
        this.storyLabels = HomeFeedLayout.storyLabels;
        this.context = context;
        this.host = host;
        ProviderStore.init(context);
        SideLyingMode.addListener(this);
        setBackgroundColor(NativeTheme.background(context));
        this.scroll = new ScrollView(context);
        this.scroll.setFillViewport(true);
        this.scroll.setVerticalScrollBarEnabled(false);
        this.contentHost = new FrameLayout(context);
        this.contentHost.setBackgroundColor(NativeTheme.background(context));
        this.contentHost.addView(this.scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(this.contentHost, new FrameLayout.LayoutParams(-1, -1));
        this.list = new LinearLayout(context);
        this.list.setOrientation(1);
        this.list.setPadding(dp(2.0f), TopBlur.insetTop(this) + dp(8.0f), dp(2.0f), dp(28.0f) + navigationBar());
        this.scroll.addView(this.list, new FrameLayout.LayoutParams(-1, -2));
        int topHeight = TopBlur.height(this, 14);
        FrostedBackdropView topBlur = new FrostedBackdropView(context);
        topBlur.setSource(this.contentHost);
        addView(topBlur, new FrameLayout.LayoutParams(-1, topHeight));
        TopBlur.install(this, topBlur, 14);
        rebuild();
    }

    void refreshAccountState() {
        this.accountInfo = null;
        this.accountLoadedAt = 0L;
        this.accountGeneration++;
        rebuild();
        if (this.section == 6) {
            loadAccount(false);
        }
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animate().cancel();
        clearTransitionLayer();
        this.sectionAnimating = false;
        setTranslationX(0.0f);
        setAlpha(1.0f);
        if (this.list.getChildCount() > 0) {
            this.section = -1;
            rebuild();
        }
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onDetachedFromWindow() {
        if (this.drawer != null) {
            Dialog current = this.drawer;
            this.drawer = null;
            try {
                if (current.isShowing()) {
                    current.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
        clearTransitionLayer();
        super.onDetachedFromWindow();
    }

    private void clearTransitionLayer() {
        ImageView layer = this.transitionLayer;
        if (layer == null) {
            return;
        }
        this.transitionLayer = null;
        layer.animate().cancel();
        removeView(layer);
        Drawable drawable = layer.getDrawable();
        layer.setImageDrawable(null);
        if (drawable instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    @Override // com.biibiagent.app.SideLyingMode.Listener
    public void onSideLyingChanged(boolean enabled) {
        if (this.sideLyingToggle != null) {
            this.sideLyingToggle.setChecked(enabled);
        }
    }

    private void rebuild() {
        final int keepY = this.scroll.getScrollY();
        this.list.removeAllViews();
        this.appearanceRow = null;
        this.buildingSection = -1;
        int rootStart = this.list.getChildCount();
        addRoot();
        int rootEnd = this.list.getChildCount();
        addSection("外观");
        this.themeValue = addNavigation("色彩主题", themeLabel(), new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda26
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showThemeDrawer();
            }
        });
        this.sideLyingToggle = addToggle("侧躺模式", SideLyingMode.enabled(this.context), new SettingsToggle.OnCheckedChangeListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda3
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public final void onCheckedChanged(SettingsToggle settingsToggle, boolean z) {
                this.f$0.lambda$rebuild$0(settingsToggle, z);
            }
        });
        addToggle("无摩擦模式", FrictionlessSettings.enabled(this.context), new SettingsToggle.OnCheckedChangeListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda4
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public final void onCheckedChanged(SettingsToggle settingsToggle, boolean z) {
                this.f$0.lambda$rebuild$1(settingsToggle, z);
            }
        });
        addSpeedSlider();
        addSection("播放");
        this.qualityValue = addNavigation("播放", qualityLabel(NativeTheme.quality(this.context)), new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showQualityDrawer();
            }
        });
        addToggle("小窗播放", PlaybackSettings.pip(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setPip(SettingsHomeView.this.context, checked);
            }
        });
        addToggle("锁屏播放", PlaybackSettings.lockScreen(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setLockScreen(SettingsHomeView.this.context, checked);
                if (!checked) {
                    PlaybackSession.detach(null);
                }
            }
        });
        addToggle("滑动切换半屏/全屏", PlaybackSettings.modeSwipe(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setModeSwipe(SettingsHomeView.this.context, checked);
            }
        });
        addToggle("左右边缘滑动打开搜索", PlaybackSettings.searchSwipe(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setSearchSwipe(SettingsHomeView.this.context, checked);
            }
        });
        addToggle("自动跳过广告分段", PlaybackSettings.skipAd(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setSkipAd(SettingsHomeView.this.context, checked);
            }
        });
        addSection("音效");
        final AudioFxController audioFx = AudioFxController.get(this.context);
        final EqCurveView eqCurve = new EqCurveView(this.context);
        final LinearLayout eqChips = new LinearLayout(this.context);
        eqCurve.setGains(audioFx.gains());
        eqCurve.setOnGainChanged(new EqCurveView.OnGainChanged() {
            @Override // com.biibiagent.app.EqCurveView.OnGainChanged
            public void onGainChanged(int index, float value) {
                audioFx.setGain(index, value);
                updateEqualizerChips(eqChips, audioFx, eqCurve);
            }
        });
        final LinearLayout eqCard = buildEqualizerCard(audioFx, eqCurve, eqChips);
        eqCard.setAlpha(audioFx.isEnabled() ? 1.0f : 0.45f);
        addToggle("启用音效", audioFx.isEnabled(), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                audioFx.setEnabled(checked);
                eqCard.setAlpha(checked ? 1.0f : 0.45f);
            }
        });
        LinearLayout.LayoutParams eqParams = new LinearLayout.LayoutParams(-1, -2);
        eqParams.leftMargin = dp(4.0f);
        eqParams.rightMargin = dp(4.0f);
        eqParams.topMargin = dp(8.0f);
        eqParams.bottomMargin = dp(6.0f);
        this.list.addView(eqCard, eqParams);
        final SettingsBarSlider unifyStrength = new SettingsBarSlider(this.context);
        unifyStrength.configure("音量统一强度", audioPercent(audioFx.unifyStrength()), audioFx.unifyStrength());
        unifyStrength.setPalette(0x33FB7299, NativeTheme.TAB_PINK, NativeTheme.secondary(this.context));
        unifyStrength.setEnabled(audioFx.isUnify());
        unifyStrength.setAlpha(audioFx.isUnify() ? 1.0f : 0.4f);
        unifyStrength.setOnValueChangedListener(new SettingsBarSlider.OnValueChanged() {
            @Override // com.biibiagent.app.SettingsBarSlider.OnValueChanged
            public void onChanged(float value) {
                audioFx.setUnifyStrength(value);
                unifyStrength.setValueText(audioPercent(value));
            }
        });
        addToggle("音量统一", audioFx.isUnify(), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                audioFx.setUnify(checked);
                unifyStrength.setEnabled(checked);
                unifyStrength.setAlpha(checked ? 1.0f : 0.4f);
            }
        });
        addSettingsSlider(unifyStrength);
        final SettingsBarSlider outputGain = new SettingsBarSlider(this.context);
        outputGain.configure("输出增益", audioDb(audioFx.preamp()), (audioFx.preamp() + 6.0f) / 12.0f);
        outputGain.setPalette(0x33FB7299, NativeTheme.TAB_PINK, NativeTheme.secondary(this.context));
        outputGain.setOnValueChangedListener(new SettingsBarSlider.OnValueChanged() {
            @Override // com.biibiagent.app.SettingsBarSlider.OnValueChanged
            public void onChanged(float value) {
                float db = (value * 12.0f) - 6.0f;
                audioFx.setPreamp(db);
                outputGain.setValueText(audioDb(db));
            }
        });
        addSettingsSlider(outputGain);
        addNavigation("恢复默认音效", "重置", new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                AudioFxController.get(SettingsHomeView.this.context).reset();
                SettingsHomeView.this.rebuild();
            }
        });
        addSection("存储");
        this.cacheValue = addNavigation("缓存管理", CacheManager.format(CacheManager.totalSize(this.context)), new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this;
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showCachePanel();
            }
        });
        addSection("播放列表");
        this.layoutValue = addNavigation("首页布局", HomeFeedLayout.title(this.context), new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showLayoutDrawer();
            }
        });
        this.storyValue = addNavigation("抖音模式", HomeFeedLayout.storyTitle(this.context), new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                SettingsHomeView.this.showStoryDrawer();
            }
        });
        this.sourceValue = addNavigation("推荐来源", FeedSourceSettings.title(this.context), new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                SettingsHomeView.this.showSourceDrawer();
            }
        });
        if (HomeFeedLayout.isDouyin(this.context)) {
            addToggle("全屏模式", HomeFeedLayout.douyinFullscreen(this.context), new SettingsToggle.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(SettingsToggle button, boolean checked) {
                    HomeFeedLayout.setDouyinFullscreen(SettingsHomeView.this.context, checked);
                    SettingsHomeView.this.host.settingsLayoutChanged(HomeFeedLayout.mode(SettingsHomeView.this.context));
                }
            });
        }
        addToggle("过滤看过的", FeedFilterSettings.filterWatched(this.context), new SettingsToggle.OnCheckedChangeListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda7
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public final void onCheckedChanged(SettingsToggle settingsToggle, boolean z) {
                this.f$0.lambda$rebuild$2(settingsToggle, z);
            }
        });
        addSection("弹幕");
        addToggle("弹幕显示", DanmakuSettings.enabled(this.context), new SettingsToggle.OnCheckedChangeListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda10
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public final void onCheckedChanged(SettingsToggle settingsToggle, boolean z) {
                this.f$0.lambda$rebuild$4(settingsToggle, z);
            }
        });
        this.danmakuWeightValue = addNavigation("字体粗细", DanmakuSettings.weightLabel(DanmakuSettings.weight(this.context)), new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                SettingsHomeView.this.showDanmakuWeightDrawer();
            }
        });
        addDanmakuSlider("不透明度", 0.0f, 100.0f, 1.0f, DanmakuSettings.opacity(this.context), new Function() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda12
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return SettingsHomeView.lambda$rebuild$5((Float) obj);
            }
        }, new Consumer() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda27
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                this.f$0.lambda$rebuild$6((Float) obj);
            }
        });
        addDanmakuSlider("字号", 50.0f, 150.0f, 1.0f, DanmakuSettings.size(this.context), new Function() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda28
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return SettingsHomeView.lambda$rebuild$7((Float) obj);
            }
        }, new Consumer() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda29
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                this.f$0.lambda$rebuild$8((Float) obj);
            }
        });
        addDanmakuSlider("速度", 50.0f, 200.0f, 1.0f, DanmakuSettings.speed(this.context), new Function() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda30
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return String.format(Locale.CHINA, "%.1f×", Float.valueOf(((Float) obj).floatValue() / 100.0f));
            }
        }, new Consumer() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda31
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                this.f$0.lambda$rebuild$10((Float) obj);
            }
        });
        addDanmakuSlider("显示区域", 5.0f, 100.0f, 5.0f, DanmakuSettings.area(this.context), new Function() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda32
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return SettingsHomeView.lambda$rebuild$11((Float) obj);
            }
        }, new Consumer() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda1
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                this.f$0.lambda$rebuild$12((Float) obj);
            }
        });
        addSection("账号");
        addAccountCard();
        addLogout();
        addSection("更新");
        addInfo("当前版本", UpdateManager.currentVersion(this.context));
        addNavigation("检查更新", "", new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                UpdateManager.manualCheck(SettingsHomeView.this.context);
            }
        });
        addToggle("下载测试版", UpdateManager.betaUpdate(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                UpdateManager.setBetaUpdate(SettingsHomeView.this.context, checked);
            }
        });
        addToggle("自动更新", UpdateManager.autoUpdate(this.context), new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                UpdateManager.setAutoUpdate(SettingsHomeView.this.context, checked);
            }
        });
        closeSection();
        for (int i = rootStart; i < rootEnd; i++) {
            this.list.getChildAt(i).setVisibility(this.section < 0 ? 0 : 8);
        }
        for (int i = rootEnd; i < this.list.getChildCount(); i++) {
            boolean visible = false;
            if (this.section >= 0) {
                visible = i >= this.sectionStarts[this.section] && i < this.sectionEnds[this.section];
            }
            this.list.getChildAt(i).setVisibility(visible ? 0 : 8);
        }
        final int targetY = this.section < 0 ? keepY : 0;
        this.scroll.post(new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$rebuild$13(targetY);
            }
        });
    }

    private void addRoot() {
        TextView title = new TextView(this.context);
        title.setText("设置");
        title.setTextSize(2, 26.0f);
        title.setTypeface(NativeTheme.boldTypeface());
        title.setTextColor(NativeTheme.foreground(this.context));
        title.setPadding(dp(8.0f), dp(4.0f), dp(8.0f), dp(10.0f));
        this.list.addView(title, new LinearLayout.LayoutParams(-1, -2));
        this.appearanceRow = addCategory("外观", 0);
        addCategory("播放", 1);
        addCategory("音效", 2);
        addCategory("存储", 3);
        addCategory("播放列表", 4);
        addCategory("弹幕", 5);
        addRootNavigation("模型接入", null, new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                ProviderSettingsActivity.open(SettingsHomeView.this.context);
            }
        });
        addRootNavigation("重置教程", null, new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                SettingsHomeView.this.host.settingsResetTutorials();
            }
        });
        addCategory("账号", 6);
        addCategory("更新", 7);
    }

    void refreshProviderSummary() {
        // Model access no longer shows a trailing provider/model summary in settings.
    }

    private LinearLayout addRootNavigation(String title, String value, final Runnable action) {
        LinearLayout row = row();
        TextView titleView = new TextView(this.context);
        titleView.setText(title);
        titleView.setTextSize(2, 16.0f);
        titleView.setTypeface(NativeTheme.titleTypeface());
        titleView.setTextColor(NativeTheme.foreground(this.context));
        titleView.setMaxLines(1);
        row.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        if (value != null && !value.isEmpty()) {
            TextView valueView = valueView(value);
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
            valueParams.rightMargin = dp(4.0f);
            row.addView(valueView, valueParams);
        }
        TextView chevron = new TextView(this.context);
        chevron.setText("›");
        chevron.setTextSize(2, 15.0f);
        chevron.setTextColor(NativeTheme.tertiary(this.context));
        chevron.setGravity(17);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(24.0f), -1));
        row.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                action.run();
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(56.0f));
        params.bottomMargin = dp(4.0f);
        this.list.addView(row, params);
        return row;
    }

    private LinearLayout addCategory(String title, final int target) {
        LinearLayout row = row();
        TextView titleView = new TextView(this.context);
        titleView.setText(title);
        titleView.setTextSize(2, 16.0f);
        titleView.setTypeface(NativeTheme.titleTypeface());
        titleView.setTextColor(NativeTheme.foreground(this.context));
        titleView.setMaxLines(1);
        row.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView chevron = new TextView(this.context);
        chevron.setText("›");
        chevron.setTextSize(2, 15.0f);
        chevron.setTextColor(NativeTheme.tertiary(this.context));
        chevron.setGravity(17);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(24.0f), -1));
        row.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                openSection(target);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(56.0f));
        params.bottomMargin = dp(4.0f);
        this.list.addView(row, params);
        return row;
    }

    private void openSection(int target) {
        clearTransitionLayer();
        this.sectionAnimating = false;
        this.section = target;
        this.scroll.scrollTo(0, 0);
        rebuild();
        if (target == 6) {
            loadAccount(false);
        }
    }

    boolean handleBack() {
        if (this.section < 0) {
            return false;
        }
        if (this.sectionAnimating) {
            return true;
        }
        int w = this.contentHost.getWidth();
        int h = this.contentHost.getHeight();
        if (w <= 0 || h <= 0) {
            this.section = -1;
            this.scroll.scrollTo(0, 0);
            rebuild();
            return true;
        }
        this.sectionAnimating = true;
        Bitmap snapshot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(snapshot);
        this.contentHost.draw(canvas);
        final ImageView layer = new ImageView(this.context);
        layer.setScaleType(ImageView.ScaleType.FIT_XY);
        layer.setImageBitmap(snapshot);
        addView(layer, 1, new FrameLayout.LayoutParams(-1, -1));
        this.transitionLayer = layer;
        this.section = -1;
        this.scroll.scrollTo(0, 0);
        rebuild();
        float width = getResources().getDisplayMetrics().widthPixels;
        layer.animate().translationX(width).setDuration(220L).setInterpolator(new DecelerateInterpolator(1.4f)).withEndAction(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (SettingsHomeView.this.transitionLayer == layer) {
                    SettingsHomeView.this.clearTransitionLayer();
                }
                SettingsHomeView.this.sectionAnimating = false;
            }
        }).start();
        return true;
    }

    private int sectionOf(String title) {
        if ("外观".equals(title)) {
            return 0;
        }
        if ("播放".equals(title)) {
            return 1;
        }
        if ("音效".equals(title)) {
            return 2;
        }
        if ("存储".equals(title)) {
            return 3;
        }
        if ("播放列表".equals(title)) {
            return 4;
        }
        if ("弹幕".equals(title)) {
            return 5;
        }
        if ("账号".equals(title)) {
            return 6;
        }
        if ("更新".equals(title)) {
            return 7;
        }
        return -1;
    }

    private void closeSection() {
        if (this.buildingSection >= 0) {
            this.sectionEnds[this.buildingSection] = this.list.getChildCount();
            this.buildingSection = -1;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$0(SettingsToggle button, boolean checked) {
        SideLyingMode.setEnabled(this.context, checked);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$1(SettingsToggle button, boolean checked) {
        FrictionlessSettings.setEnabled(this.context, checked);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$2(SettingsToggle button, boolean checked) {
        FeedFilterSettings.setFilterWatched(this.context, checked);
        this.host.settingsFeedFilterChanged();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$4(SettingsToggle button, boolean checked) {
        DanmakuSettings.setEnabled(this.context, checked);
    }

    static /* synthetic */ String lambda$rebuild$5(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$6(Float value) {
        DanmakuSettings.setOpacity(this.context, value.floatValue());
    }

    static /* synthetic */ String lambda$rebuild$7(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$8(Float value) {
        DanmakuSettings.setSize(this.context, value.floatValue());
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$10(Float value) {
        DanmakuSettings.setSpeed(this.context, value.floatValue());
    }

    static /* synthetic */ String lambda$rebuild$11(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$12(Float value) {
        DanmakuSettings.setArea(this.context, value.floatValue());
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$rebuild$13(int keepY) {
        this.scroll.scrollTo(0, keepY);
    }

    private LinearLayout buildEqualizerCard(final AudioFxController fx, final EqCurveView curve, final LinearLayout chips) {
        LinearLayout card = new LinearLayout(this.context);
        card.setOrientation(1);
        card.setPadding(dp(12.0f), dp(12.0f), dp(12.0f), dp(12.0f));
        GradientDrawable background = NativeTheme.rounded(NativeTheme.surface(this.context), dp(16.0f));
        background.setStroke(Math.max(1, dp(0.5f)), NativeTheme.hairline(this.context));
        card.setBackground(background);
        TextView title = new TextView(this.context);
        title.setText("均衡器");
        title.setTextSize(2, 15.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setTextColor(NativeTheme.foreground(this.context));
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView subtitle = new TextView(this.context);
        subtitle.setText("DynamicsProcessing 10 段管线");
        subtitle.setTextSize(2, 11.0f);
        subtitle.setTypeface(NativeTheme.bodyTypeface());
        subtitle.setTextColor(NativeTheme.secondary(this.context));
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(2.0f);
        card.addView(subtitle, subtitleParams);
        LinearLayout.LayoutParams curveParams = new LinearLayout.LayoutParams(-1, dp(210.0f));
        curveParams.topMargin = dp(8.0f);
        card.addView(curve, curveParams);
        TextView hint = new TextView(this.context);
        hint.setText("拖动节点调节频段");
        hint.setTextSize(2, 11.0f);
        hint.setTypeface(NativeTheme.bodyTypeface());
        hint.setTextColor(NativeTheme.secondary(this.context));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(4.0f);
        card.addView(hint, hintParams);
        HorizontalScrollView scroller = new HorizontalScrollView(this.context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(2);
        chips.setOrientation(0);
        chips.setPadding(0, dp(6.0f), 0, 0);
        scroller.addView(chips, new FrameLayout.LayoutParams(-2, -2));
        card.addView(scroller, new LinearLayout.LayoutParams(-1, -2));
        TextView reset = new TextView(this.context);
        reset.setText("恢复均衡器默认");
        reset.setTextSize(2, 13.0f);
        reset.setTypeface(NativeTheme.titleTypeface());
        reset.setTextColor(NativeTheme.TAB_PINK);
        reset.setGravity(17);
        reset.setPadding(0, dp(10.0f), 0, dp(2.0f));
        reset.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                fx.resetEqualizer();
                curve.setGains(fx.gains());
                updateEqualizerChips(chips, fx, curve);
            }
        });
        card.addView(reset, new LinearLayout.LayoutParams(-1, -2));
        updateEqualizerChips(chips, fx, curve);
        return card;
    }

    private void updateEqualizerChips(final LinearLayout chips, final AudioFxController fx, final EqCurveView curve) {
        chips.removeAllViews();
        int selected = fx.preset();
        for (int i = 0; i < AudioFxController.PRESET_NAMES.length; i++) {
            final int index = i;
            TextView chip = new TextView(this.context);
            chip.setText(AudioFxController.PRESET_NAMES[i]);
            chip.setTextSize(2, 11.0f);
            chip.setTypeface(NativeTheme.bodyTypeface());
            chip.setGravity(17);
            chip.setPadding(dp(12.0f), dp(7.0f), dp(12.0f), dp(7.0f));
            GradientDrawable background = NativeTheme.rounded(
                    i == selected ? NativeTheme.TAB_PINK : NativeTheme.tabPill(this.context),
                    dp(14.0f));
            background.setStroke(Math.max(1, dp(0.5f)), i == selected ? 0x00000000 : NativeTheme.hairline(this.context));
            chip.setBackground(background);
            chip.setTextColor(i == selected ? 0xFFFFFFFF : NativeTheme.foreground(this.context));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Haptics.tap(view);
                    fx.setPreset(index);
                    curve.setGains(fx.gains());
                    updateEqualizerChips(chips, fx, curve);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.rightMargin = dp(7.0f);
            chips.addView(chip, params);
        }
    }

    private void addSettingsSlider(SettingsBarSlider bar) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(52.0f));
        params.leftMargin = dp(7.0f);
        params.rightMargin = dp(11.0f);
        params.bottomMargin = dp(4.0f);
        this.list.addView(bar, params);
    }

    private static String audioPercent(float value) {
        return Math.round(value * 100.0f) + "%";
    }

    private static String audioDb(float value) {
        return (value > 0.0f ? "+" : "") + String.format(Locale.CHINA, "%.1f", value) + " dB";
    }

    private void showCachePanel() {
        CachePanel.show(this.context, new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                SettingsHomeView.this.rebuild();
            }
        });
    }

    private void addSection(String title) {
        if (this.buildingSection >= 0) {
            this.sectionEnds[this.buildingSection] = this.list.getChildCount();
        }
        if (this.list.getChildCount() > 0) {
            addDivider();
        }
        TextView header = new TextView(this.context);
        header.setText(title);
        header.setTextSize(2, 15.0f);
        header.setTypeface(NativeTheme.bodyTypeface());
        header.setTextColor(NativeTheme.foreground(this.context));
        header.setPadding(dp(8.0f), dp(16.0f), dp(8.0f), dp(8.0f));
        this.list.addView(header, new LinearLayout.LayoutParams(-1, -2));
        int id = sectionOf(title);
        this.buildingSection = id;
        if (id >= 0) {
            this.sectionStarts[id] = this.list.getChildCount() - 1;
        }
    }

    private TextView addNavigation(String title, String value, final Runnable action) {
        LinearLayout linearLayoutRow = row();
        TextView titleView = titleView(title);
        linearLayoutRow.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView valueView = null;
        if (value != null && !value.isEmpty()) {
            FrameLayout trailing = new FrameLayout(this.context);
            LinearLayout.LayoutParams trailingParams = new LinearLayout.LayoutParams(dp(72.0f), -1);
            linearLayoutRow.addView(trailing, trailingParams);
            valueView = valueView(value);
            FrameLayout.LayoutParams valueParams = new FrameLayout.LayoutParams(dp(56.0f), -2, 8388627);
            trailing.addView(valueView, valueParams);
            TextView chevron = new TextView(this.context);
            chevron.setText("›");
            chevron.setTextSize(2, 15.0f);
            chevron.setTextColor(NativeTheme.tertiary(this.context));
            FrameLayout.LayoutParams chevronParams = new FrameLayout.LayoutParams(-2, -2, 8388629);
            trailing.addView(chevron, chevronParams);
        }
        linearLayoutRow.setOnClickListener(new View.OnClickListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                SettingsHomeView.lambda$addNavigation$14(action, view);
            }
        });
        this.list.addView(linearLayoutRow, rowParams());
        return valueView;
    }

    private void addInfo(String title, String value) {
        LinearLayout linearLayoutRow = row();
        linearLayoutRow.addView(titleView(title), new LinearLayout.LayoutParams(0, -2, 1.0f));
        FrameLayout trailing = new FrameLayout(this.context);
        LinearLayout.LayoutParams trailingParams = new LinearLayout.LayoutParams(dp(72.0f), -1);
        linearLayoutRow.addView(trailing, trailingParams);
        TextView valueView = valueView(value);
        valueView.setGravity(17);
        trailing.addView(valueView, new FrameLayout.LayoutParams(-1, -2, 8388627));
        this.list.addView(linearLayoutRow, rowParams());
    }

    private void addNote(String text) {
        TextView note = new TextView(this.context);
        note.setText(text);
        note.setTextSize(2, 11.0f);
        note.setTextColor(NativeTheme.secondary(this.context));
        note.setLineSpacing(NativeTheme.dp(this.context, 2.0f), 1.0f);
        note.setPadding(dp(8.0f), dp(2.0f), dp(8.0f), dp(10.0f));
        this.list.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    static /* synthetic */ void lambda$addNavigation$14(Runnable action, View v) {
        Haptics.tap(v);
        action.run();
    }

    private SettingsToggle addToggle(String title, boolean isOn, SettingsToggle.OnCheckedChangeListener listener) {
        LinearLayout linearLayoutRow = row();
        TextView titleView = titleView(title);
        linearLayoutRow.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        FrameLayout trailing = new FrameLayout(this.context);
        LinearLayout.LayoutParams trailingParams = new LinearLayout.LayoutParams(dp(72.0f), -1);
        linearLayoutRow.addView(trailing, trailingParams);
        final SettingsToggle toggle = new SettingsToggle(this.context);
        toggle.setChecked(isOn);
        toggle.setContentDescription(title);
        toggle.setOnCheckedChangeListener(listener);
        linearLayoutRow.setOnClickListener(new View.OnClickListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda23
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                toggle.toggle();
            }
        });
        trailing.addView(toggle, new FrameLayout.LayoutParams(dp(72.0f), dp(52.0f), 8388627));
        this.list.addView(linearLayoutRow, rowParams());
        return toggle;
    }

    private void addSpeedSlider() {
        final SettingsBarSlider bar = new SettingsBarSlider(this.context);
        bar.configure("滚动速度", speedLabel(FrictionlessSettings.multiplier(this.context)), speedFraction(FrictionlessSettings.multiplier(this.context)));
        bar.setOnValueChangedListener(new SettingsBarSlider.OnValueChanged() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda19
            @Override // com.biibiagent.app.SettingsBarSlider.OnValueChanged
            public final void onChanged(float f) {
                this.f$0.lambda$addSpeedSlider$16(bar, f);
            }
        });
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(52.0f));
        barParams.leftMargin = dp(7.0f);
        barParams.rightMargin = dp(11.0f);
        barParams.bottomMargin = dp(4.0f);
        this.list.addView(bar, barParams);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$addSpeedSlider$16(SettingsBarSlider bar, float value) {
        bar.setValueText(speedLabel(speedValue(value)));
        FrictionlessSettings.setMultiplier(this.context, speedValue(value));
    }

    private void addDanmakuSlider(String title, final float min, final float max, final float step, float current, final Function<Float, String> format, final Consumer<Float> setter) {
        final SettingsBarSlider bar = new SettingsBarSlider(this.context);
        float fraction = (current - min) / (max - min);
        bar.configure(title, format.apply(Float.valueOf(current)), fraction);
        bar.setOnValueChangedListener(new SettingsBarSlider.OnValueChanged() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda21
            @Override // com.biibiagent.app.SettingsBarSlider.OnValueChanged
            public final void onChanged(float f) {
                SettingsHomeView.lambda$addDanmakuSlider$17(min, max, step, bar, format, setter, f);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(52.0f));
        params.leftMargin = dp(7.0f);
        params.rightMargin = dp(11.0f);
        params.bottomMargin = dp(4.0f);
        this.list.addView(bar, params);
    }

    static /* synthetic */ void lambda$addDanmakuSlider$17(float min, float max, float step, SettingsBarSlider bar, Function format, Consumer setter, float value) {
        float raw = ((max - min) * value) + min;
        if (step > 0.0f) {
            raw = Math.round(raw / step) * step;
        }
        float raw2 = Math.max(min, Math.min(max, raw));
        bar.setValueText((String) format.apply(Float.valueOf(raw2)));
        setter.accept(Float.valueOf(raw2));
    }

    private void addAccountCard() {
        LinearLayout card = new LinearLayout(this.context);
        card.setOrientation(0);
        card.setGravity(16);
        card.setPadding(dp(12.0f), dp(12.0f), dp(12.0f), dp(12.0f));
        card.setBackground(NativeTheme.rounded(NativeTheme.surface(this.context), dp(16.0f)));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(2.0f);
        cardParams.bottomMargin = dp(6.0f);
        cardParams.leftMargin = dp(4.0f);
        cardParams.rightMargin = dp(4.0f);
        this.list.addView(card, cardParams);
        this.accountAvatar = new ImageView(this.context);
        this.accountAvatar.setBackground(NativeTheme.circle(NativeTheme.tertiary(this.context)));
        this.accountAvatar.setClipToOutline(true);
        card.addView(this.accountAvatar, new LinearLayout.LayoutParams(dp(56.0f), dp(56.0f)));
        LinearLayout texts = new LinearLayout(this.context);
        texts.setOrientation(1);
        LinearLayout.LayoutParams textsParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        textsParams.leftMargin = dp(12.0f);
        card.addView(texts, textsParams);
        this.accountName = new TextView(this.context);
        this.accountName.setTextSize(2, 16.0f);
        this.accountName.setTypeface(NativeTheme.boldTypeface());
        this.accountName.setTextColor(NativeTheme.foreground(this.context));
        this.accountName.setSingleLine(true);
        this.accountName.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(this.accountName, new LinearLayout.LayoutParams(-1, -2));
        this.accountMeta = new TextView(this.context);
        this.accountMeta.setTextSize(2, 12.0f);
        this.accountMeta.setTextColor(NativeTheme.secondary(this.context));
        this.accountMeta.setSingleLine(true);
        this.accountMeta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(3.0f);
        texts.addView(this.accountMeta, metaParams);
        this.accountStats = new TextView(this.context);
        this.accountStats.setTextSize(2, 12.0f);
        this.accountStats.setTextColor(NativeTheme.secondary(this.context));
        this.accountStats.setSingleLine(true);
        this.accountStats.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statsParams = new LinearLayout.LayoutParams(-1, -2);
        statsParams.topMargin = dp(2.0f);
        texts.addView(this.accountStats, statsParams);
        this.accountSign = new TextView(this.context);
        this.accountSign.setTextSize(2, 12.0f);
        this.accountSign.setTextColor(NativeTheme.secondary(this.context));
        this.accountSign.setMaxLines(2);
        this.accountSign.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams signParams = new LinearLayout.LayoutParams(-1, -2);
        signParams.topMargin = dp(2.0f);
        texts.addView(this.accountSign, signParams);
        renderAccount();
    }

    private void loadAccount(boolean reset) {
        if (!this.host.settingsLoggedIn()) {
            this.accountInfo = null;
            this.accountLoadedAt = 0L;
            this.accountLoadFailed = false;
            this.accountGeneration++;
            renderAccount();
            return;
        }
        if (reset) {
            this.accountInfo = null;
            this.accountLoadedAt = 0L;
        }
        final boolean hadInfo = this.accountInfo != null;
        this.accountLoadFailed = false;
        if (!hadInfo) {
            renderAccount();
        }
        final int generation = ++this.accountGeneration;
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject result = SettingsHomeView.this.host.settingsAccount();
                SettingsHomeView.this.accountMain.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (generation != SettingsHomeView.this.accountGeneration) {
                            return;
                        }
                        if (result != null && result.optBoolean("ok", false)) {
                            SettingsHomeView.this.accountInfo = result;
                            SettingsHomeView.this.accountLoadedAt = System.currentTimeMillis();
                            SettingsHomeView.this.accountLoadFailed = false;
                        } else if (SettingsHomeView.this.accountInfo == null) {
                            SettingsHomeView.this.accountLoadFailed = true;
                        }
                        SettingsHomeView.this.renderAccount();
                    }
                });
            }
        }, "settings-account").start();
    }

    private void renderAccount() {
        if (this.accountAvatar == null || this.accountName == null || this.accountMeta == null
                || this.accountStats == null || this.accountSign == null) {
            return;
        }
        if (!this.host.settingsLoggedIn()) {
            this.accountAvatar.setImageResource(android.R.drawable.sym_def_app_icon);
            this.accountName.setText("未登录");
            this.accountMeta.setText("登录后查看账号信息");
            this.accountStats.setVisibility(8);
            this.accountSign.setVisibility(8);
            return;
        }
        JSONObject info = this.accountInfo;
        if (info == null) {
            this.accountAvatar.setImageResource(android.R.drawable.sym_def_app_icon);
            this.accountName.setText("B 站账号");
            this.accountMeta.setText(this.accountLoadFailed ? "账号信息加载失败" : "正在加载账号信息…");
            this.accountStats.setVisibility(8);
            this.accountSign.setVisibility(8);
            return;
        }
        if (!info.optBoolean("loggedIn", false)) {
            this.accountAvatar.setImageResource(android.R.drawable.sym_def_app_icon);
            String name = info.optString("name", "");
            this.accountName.setText(name.isEmpty() ? "B 站账号" : name);
            this.accountMeta.setText(info.optBoolean("ok", false) ? "登录状态已失效，请重新登录" : "账号信息加载失败");
            this.accountStats.setVisibility(8);
            this.accountSign.setVisibility(8);
            return;
        }
        String name = info.optString("name", "");
        this.accountName.setText(name.isEmpty() ? "B 站账号" : name);
        String face = info.optString("face", "");
        if (face.isEmpty()) {
            this.accountAvatar.setImageResource(android.R.drawable.sym_def_app_icon);
        } else {
            Glide.with(this.context).load(face).transform(new CircleCrop()).into(this.accountAvatar);
        }
        long mid = info.optLong("mid", 0L);
        int level = info.optInt("level", 0);
        boolean vip = info.optBoolean("vip", false);
        String vipLabel = info.optString("vipLabel", "");
        StringBuilder meta = new StringBuilder();
        if (mid > 0) {
            meta.append("UID ").append(mid);
        }
        if (level > 0) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append("Lv").append(level);
        }
        if (vip) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(vipLabel.isEmpty() ? "大会员" : vipLabel);
        }
        this.accountMeta.setText(meta.length() == 0 ? "已登录" : meta.toString());
        this.accountStats.setVisibility(0);
        this.accountStats.setText("硬币 " + NativeTheme.count(info.optLong("coins", 0L))
                + "  ·  关注 " + NativeTheme.count(info.optLong("following", 0L))
                + "  ·  粉丝 " + NativeTheme.count(info.optLong("follower", 0L)));
        String sign = info.optString("sign", "");
        if (sign.isEmpty()) {
            this.accountSign.setVisibility(8);
        } else {
            this.accountSign.setVisibility(0);
            this.accountSign.setText(sign);
        }
    }

    private void addLogout() {
        if (this.list.getChildCount() > 0) {
            addDivider();
        }
        TextView button = new TextView(this.context);
        button.setText(this.host.settingsLoggedIn() ? "退出登录" : "登录");
        button.setTextSize(2, 14.0f);
        button.setTypeface(NativeTheme.titleTypeface());
        button.setTextColor(-4044958);
        button.setGravity(17);
        GradientDrawable background = new GradientDrawable();
        background.setColor(-8731);
        background.setCornerRadius(dp(6.0f));
        button.setBackground(background);
        button.setOnClickListener(new View.OnClickListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda22
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$addLogout$18(view);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(54.0f));
        params.topMargin = dp(10.0f);
        params.bottomMargin = dp(24.0f);
        this.list.addView(button, params);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$addLogout$18(View v) {
        Haptics.tap(v);
        if (!this.host.settingsLoggedIn()) {
            this.host.settingsLogin();
        } else {
            this.host.settingsLogout();
        }
    }

    private void addDivider() {
        View divider = new View(this.context);
        divider.setBackgroundColor(NativeTheme.commentSeparator(this.context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        params.leftMargin = dp(10.0f);
        params.rightMargin = dp(10.0f);
        params.topMargin = dp(8.0f);
        this.list.addView(divider, params);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(dp(8.0f), 0, dp(10.0f), 0);
        row.setClickable(true);
        return row;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(52.0f));
        params.bottomMargin = dp(4.0f);
        return params;
    }

    private TextView titleView(String text) {
        TextView view = new TextView(this.context);
        view.setText(text);
        view.setTextSize(2, 14.0f);
        view.setTextColor(optionTextColor());
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setMaxLines(1);
        return view;
    }

    private int optionTextColor() {
        return (NativeTheme.foreground(this.context) & ViewCompat.MEASURED_SIZE_MASK) | (-1073741824);
    }

    private TextView valueView(String text) {
        TextView view = new TextView(this.context);
        view.setText(text);
        view.setTextSize(2, 11.0f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setTextColor(NativeTheme.secondary(this.context));
        view.setGravity(8388627);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showThemeDrawer() {
        int selected = 0;
        String current = NativeTheme.themeMode(this.context);
        for (int i = 0; i < this.themeValues.length; i++) {
            if (this.themeValues[i].equals(current)) {
                selected = i;
            }
        }
        showDrawer(this.themeLabels, selected, new Picker() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda25
            @Override // com.biibiagent.app.SettingsHomeView.Picker
            public final void onPick(int i2) {
                this.f$0.lambda$showThemeDrawer$19(i2);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showThemeDrawer$19(int index) {
        NativeTheme.setThemeMode(this.context, this.themeValues[index]);
        if (this.themeValue != null) {
            this.themeValue.setText(this.themeLabels[index]);
        }
        this.host.settingsThemeChanged();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showQualityDrawer() {
        int selected = 3;
        int current = NativeTheme.quality(this.context);
        for (int i = 0; i < this.qualityValues.length; i++) {
            if (this.qualityValues[i] == current) {
                selected = i;
            }
        }
        showDrawer(this.qualityLabels, selected, new Picker() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda24
            @Override // com.biibiagent.app.SettingsHomeView.Picker
            public final void onPick(int i2) {
                this.f$0.lambda$showQualityDrawer$20(i2);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showQualityDrawer$20(int index) {
        NativeTheme.setQuality(this.context, this.qualityValues[index]);
        if (this.qualityValue != null) {
            this.qualityValue.setText(this.qualityLabels[index]);
        }
        Toast.makeText(this.context, "已设为 " + this.qualityLabels[index], 0).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showLayoutDrawer() {
        showDrawer(this.layoutLabels, HomeFeedLayout.displayIndex(this.context), new Picker() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda13
            @Override // com.biibiagent.app.SettingsHomeView.Picker
            public final void onPick(int i) {
                this.f$0.lambda$showLayoutDrawer$21(i);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showLayoutDrawer$21(int index) {
        int mode = HomeFeedLayout.modeAtDisplayIndex(index);
        HomeFeedLayout.setMode(this.context, mode);
        if (this.layoutValue != null) {
            this.layoutValue.setText(this.layoutLabels[index]);
        }
        this.host.settingsLayoutChanged(mode);
        this.rebuild();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showStoryDrawer() {
        showDrawer(this.storyLabels, HomeFeedLayout.storyIndex(this.context), new Picker() {
            @Override // com.biibiagent.app.SettingsHomeView.Picker
            public void onPick(int index) {
                SettingsHomeView.this.applyStoryMode(index);
            }
        });
    }

    private void applyStoryMode(int index) {
        HomeFeedLayout.setStoryIndex(this.context, index);
        if (this.storyValue != null) {
            this.storyValue.setText(this.storyLabels[index]);
        }
        this.host.settingsStoryModeChanged();
    }

    private void showSourceDrawer() {
        showDrawer(FeedSourceSettings.LABELS, FeedSourceSettings.index(this.context), new Picker() {
            @Override
            public void onPick(int index) {
                FeedSourceSettings.setSource(SettingsHomeView.this.context, FeedSourceSettings.valueAt(index));
                if (SettingsHomeView.this.sourceValue != null) {
                    SettingsHomeView.this.sourceValue.setText(FeedSourceSettings.LABELS[index]);
                }
                SettingsHomeView.this.host.settingsFeedFilterChanged();
                Toast.makeText(SettingsHomeView.this.context,
                    index == 1
                        ? "已切换为官方 App 游客推荐（账号个性化请使用 B站 Web）"
                        : "已切换推荐来源，首页将重新加载",
                    Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showDanmakuWeightDrawer() {
        showDrawer(DanmakuSettings.WEIGHT_LABELS, DanmakuSettings.weight(this.context), new Picker() {
            @Override
            public void onPick(int index) {
                DanmakuSettings.setWeight(SettingsHomeView.this.context, index);
                if (SettingsHomeView.this.danmakuWeightValue != null) {
                    SettingsHomeView.this.danmakuWeightValue.setText(DanmakuSettings.weightLabel(index));
                }
            }
        });
    }

    private void showDrawer(String[] labels, int selected, final Picker picker) {
        int i;
        int iSecondary;
        int iHairline;
        Haptics.tap(this);
        if (this.drawer != null && this.drawer.isShowing()) {
            this.drawer.dismiss();
        }
        final SideLyingDialog sideLyingDialog = new SideLyingDialog(this.context, android.R.style.Theme_Translucent_NoTitleBar);
        this.drawer = sideLyingDialog;
        final LinearLayout linearLayout = new LinearLayout(this.context);
        int i2 = 1;
        linearLayout.setOrientation(1);
        linearLayout.setClickable(true);
        linearLayout.setPadding(dp(12.0f), dp(12.0f), dp(12.0f), dp(12.0f) + navigationBar());
        linearLayout.setBackground(null);
        final FrameLayout sheetFrame = DrawerGlass.wrapSheet(this.context, linearLayout);
        int i3 = 0;
        int i4 = 2;
        final boolean[] closed = {false};
        final Runnable close = new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda14
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$showDrawer$23(closed, sheetFrame, sideLyingDialog);
            }
        };
        sideLyingDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialogInterface) {
                if (SettingsHomeView.this.drawer == sideLyingDialog) {
                    SettingsHomeView.this.drawer = null;
                }
                SettingsHomeView.lambda$showDrawer$24(closed, sheetFrame, dialogInterface);
            }
        });
        int i5 = 0;
        while (i5 < labels.length) {
            final int index = i5;
            TextView button = new TextView(this.context);
            button.setText(labels[i5]);
            button.setGravity(17);
            button.setTextSize(i4, 14.0f);
            button.setTypeface(NativeTheme.titleTypeface());
            int i6 = index == selected ? i2 : i3;
            if (i6 != 0) {
                iSecondary = NativeTheme.TAB_PINK;
            } else {
                iSecondary = NativeTheme.secondary(this.context);
            }
            button.setTextColor(iSecondary);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(i6 != 0 ? NativeTheme.tabPill(this.context) : 0);
            outline.setCornerRadius(dp(6.0f));
            int navBlue = NativeTheme.TAB_PINK;
            int iMax = Math.max(i2, dp(1.0f));
            if (i6 != 0) {
                iHairline = (navBlue & ViewCompat.MEASURED_SIZE_MASK) | 1711276032;
            } else {
                iHairline = NativeTheme.hairline(this.context);
            }
            outline.setStroke(iMax, iHairline);
            button.setBackground(outline);
            button.setOnClickListener(new View.OnClickListener() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda16
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    SettingsHomeView.lambda$showDrawer$25(close, picker, index, view);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(50.0f));
            params.bottomMargin = dp(6.0f);
            linearLayout.addView(button, params);
            i5++;
            i2 = 1;
            i3 = 0;
            i4 = 2;
        }
        final DrawerDragRoot drawerRoot = new DrawerDragRoot(this.context, sheetFrame, null, new Runnable() {
            @Override
            public void run() {
                sideLyingDialog.dismiss();
            }
        });
        drawerRoot.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                drawerRoot.dismissAnimated();
            }
        });
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(-1, -2);
        sheetParams.gravity = 80;
        drawerRoot.addView(sheetFrame, sheetParams);
        sheetFrame.setTranslationY(getResources().getDisplayMetrics().heightPixels);
        sideLyingDialog.setContentView(drawerRoot);
        Window window = sideLyingDialog.getWindow();
        if (window == null) {
            i = -1;
        } else {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setDimAmount(0.0f);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            window.setStatusBarColor(0);
            window.setNavigationBarColor(0);
            window.getDecorView().setSystemUiVisibility(1792);
            i = -1;
            window.setLayout(-1, -1);
        }
        sideLyingDialog.setOnBack(close);
        sideLyingDialog.show();
        if (window != null) {
            window.setLayout(i, i);
        }
        drawerRoot.post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                drawerRoot.animateIn();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showDrawer$23(boolean[] closed, View sheet, final SideLyingDialog dialog) {
        if (closed[0]) {
            return;
        }
        closed[0] = true;
        sheet.performHapticFeedback(1);
        if (sheet.getParent() instanceof DrawerDragRoot) {
            ((DrawerDragRoot) sheet.getParent()).dismissAnimated();
            return;
        }
        float target = Math.max(sheet.getHeight(), getResources().getDisplayMetrics().heightPixels);
        ViewPropertyAnimator interpolator = sheet.animate().translationY(target).setDuration(200L).setInterpolator(new DecelerateInterpolator(1.4f));
        Objects.requireNonNull(dialog);
        interpolator.withEndAction(new Runnable() {
        final SettingsHomeView f$0 = SettingsHomeView.this; // from class: com.biibiagent.app.SettingsHomeView$$ExternalSyntheticLambda20
            @Override // java.lang.Runnable
            public final void run() {
                dialog.dismiss();
            }
        }).start();
    }

    static /* synthetic */ void lambda$showDrawer$24(boolean[] closed, View sheet, DialogInterface d) {
        if (closed[0]) {
            return;
        }
        closed[0] = true;
        if (sheet.isAttachedToWindow()) {
            sheet.performHapticFeedback(1);
        }
    }

    static /* synthetic */ void lambda$showDrawer$25(Runnable close, Picker picker, int index, View v) {
        Haptics.tap(v);
        close.run();
        picker.onPick(index);
    }

    static /* synthetic */ void lambda$showDrawer$27(View sheet) {
        sheet.performHapticFeedback(1);
        sheet.animate().translationY(0.0f).setDuration(220L).start();
    }

    private static final class DrawerRoot extends FrameLayout {
        private final Runnable dismiss;
        private float downX;
        private float downY;
        private boolean dragging;
        private final View sheet;

        DrawerRoot(Context context, View sheet, Runnable dismiss) {
            super(context);
            this.sheet = sheet;
            this.dismiss = dismiss;
            setClickable(true);
        }

        @Override // android.view.ViewGroup
        public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case 0:
                    this.downY = event.getY();
                    this.downX = event.getX();
                    this.dragging = false;
                    break;
                case 2:
                    float dy = event.getY() - this.downY;
                    float dx = event.getX() - this.downX;
                    if (dy > NativeTheme.dp(getContext(), 12.0f) && dy > Math.abs(dx)) {
                        this.dragging = true;
                        return true;
                    }
                    break;
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override // android.view.View
        public boolean onTouchEvent(MotionEvent event) {
            if (!this.dragging) {
                return super.onTouchEvent(event);
            }
            float dy = Math.max(0.0f, event.getY() - this.downY);
            float visualDy = Math.max(0.0f, dy - NativeTheme.dp(getContext(), 12.0f));
            int action = event.getActionMasked();
            if (action == 2) {
                this.sheet.setTranslationY(visualDy);
                return true;
            }
            if (action != 1 && action != 3) {
                return true;
            }
            this.dragging = false;
            if (dy > NativeTheme.dp(getContext(), 80.0f)) {
                float target = Math.max(1.0f, Math.max(this.sheet.getHeight(), getHeight()));
                float remaining = Math.max(0.0f, target - visualDy) / target;
                this.sheet.animate().translationY(target).setInterpolator(new DecelerateInterpolator(1.4f)).setDuration(Math.max(140, Math.round((180.0f * remaining) + 140.0f))).withEndAction(this.dismiss).start();
            } else {
                this.sheet.animate().translationY(0.0f).setDuration(180L).setInterpolator(new DecelerateInterpolator(1.4f)).start();
            }
            return true;
        }
    }

    private SharedPreferences prefs() {
        return NativeTheme.prefs(this.context);
    }

    private String themeLabel() {
        String current = NativeTheme.themeMode(this.context);
        for (int i = 0; i < this.themeValues.length; i++) {
            if (this.themeValues[i].equals(current)) {
                return this.themeLabels[i];
            }
        }
        return this.themeLabels[0];
    }

    private static String qualityLabel(int qn) {
        if (qn >= 116) {
            return "1080P60";
        }
        if (qn >= 112) {
            return "1080P+";
        }
        if (qn >= 80) {
            return "1080P";
        }
        if (qn >= 74) {
            return "720P60";
        }
        if (qn >= 64) {
            return "720P";
        }
        return qn >= 32 ? "480P" : "360P";
    }

    private static float speedFraction(float speed) {
        float value = Math.max(0.5f, Math.min(3.0f, speed));
        return value <= 1.0f ? ((value - 0.5f) / 0.5f) * 0.5f : (((value - 1.0f) / 2.0f) * 0.5f) + 0.5f;
    }

    private static float speedValue(float fraction) {
        float value = Math.max(0.0f, Math.min(1.0f, fraction));
        if (value > 0.5f) {
            return (((value - 0.5f) / 0.5f) * 2.0f) + 1.0f;
        }
        return ((value / 0.5f) * 0.5f) + 0.5f;
    }

    private static String speedLabel(float value) {
        return String.format(Locale.CHINA, "%.1fx", Float.valueOf(value));
    }

    private int dp(float value) {
        return NativeTheme.dp(this.context, value);
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24.0f);
    }

    private int navigationBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return 0;
    }
}
