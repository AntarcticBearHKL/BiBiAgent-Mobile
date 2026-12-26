package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * First page of the home setup pager: asks whether to use Bilibili or Douyin
 * mode, with a large animated preview and a 全屏模式 switch for Douyin mode.
 * Horizontal swiping is owned by HomeGuidePagerView so it moves between this
 * page and the search setting page without any close/reopen transition.
 */
final class HomeModeGuideView extends FrameLayout {
    static final String KEY = "feed_mode";

    interface Listener {
        void onContinue(boolean douyin, boolean fullscreen);
    }

    private static final int MODE_BILIBILI = 0;
    private static final int MODE_DOUYIN = 1;

    private Listener listener;
    private final int statusInset;
    private final int navigationInset;

    private FrameLayout previewFrame;
    private ModePreviewView bilibiliPreview;
    private ModePreviewView douyinPreview;
    private LinearLayout sheet;
    private TextView bilibiliTab;
    private TextView douyinTab;
    private LinearLayout fullscreenRow;
    private TextView fullscreenHint;
    private SettingsToggle fullscreenToggle;
    private TextView startButton;

    private int selectedMode = MODE_BILIBILI;
    private boolean fullscreenEnabled = true;
    private float modePosition;
    private ValueAnimator modeAnimator;
    private boolean destroyed;

    HomeModeGuideView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.statusInset = systemDimension("status_bar_height", 24);
        this.navigationInset = systemDimension("navigation_bar_height", 0);
        this.selectedMode = HomeFeedLayout.isDouyin(context) ? MODE_DOUYIN : MODE_BILIBILI;
        this.fullscreenEnabled = HomeFeedLayout.douyinFullscreen(context);
        this.modePosition = this.selectedMode;
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
        buildViews();
    }

    boolean isDouyinSelected() {
        return selectedMode == MODE_DOUYIN;
    }

    boolean isFullscreenEnabled() {
        return fullscreenEnabled;
    }

    private void buildViews() {
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        addView(content, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(getContext());
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = statusInset + dp(28);
        content.addView(header, hp);

        TextView title = label("你想用哪种首页？", 24f, NativeTheme.foreground(getContext()), true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = label("随时可以在设置里切换", 13.5f, NativeTheme.secondary(getContext()), false);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = dp(8);
        header.addView(subtitle, sp);

        PreviewArea previewArea = new PreviewArea(getContext());
        content.addView(previewArea, new LinearLayout.LayoutParams(-1, 0, 1f));

        previewFrame = new FrameLayout(getContext());
        previewFrame.setBackground(NativeTheme.rounded(NativeTheme.card(getContext()), dp(22)));
        previewFrame.setClipToOutline(true);
        previewFrame.setClipChildren(true);
        previewFrame.setElevation(dp(12));
        previewFrame.setContentDescription("首页浏览样式动画预览");
        previewArea.addView(previewFrame);

        bilibiliPreview = new ModePreviewView(getContext(), HomeFeedLayout.GRID);
        previewFrame.addView(bilibiliPreview, new FrameLayout.LayoutParams(-1, -1));

        douyinPreview = new ModePreviewView(getContext(), HomeFeedLayout.IMMERSIVE);
        previewFrame.addView(douyinPreview, new FrameLayout.LayoutParams(-1, -1));

        GradientDrawable borderBg = new GradientDrawable();
        borderBg.setColor(0);
        borderBg.setStroke(Math.max(1, dp(1f)), NativeTheme.hairline(getContext()));
        borderBg.setCornerRadius(dp(22));
        View border = new View(getContext());
        border.setBackground(borderBg);
        border.setClickable(false);
        previewFrame.addView(border, new FrameLayout.LayoutParams(-1, -1));

        previewFrame.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                updatePreviewTranslations();
            }
        });

        sheet = new LinearLayout(getContext());
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(18), dp(18), dp(18));
        sheet.setBackground(roundedCard(dp(24)));
        sheet.setElevation(dp(14));
        sheet.setClipChildren(true);
        sheet.setClipToOutline(true);
        LinearLayout.LayoutParams sheetParams = new LinearLayout.LayoutParams(-1, -2);
        sheetParams.leftMargin = dp(14);
        sheetParams.rightMargin = dp(14);
        sheetParams.topMargin = dp(8);
        sheetParams.bottomMargin = navigationInset + dp(14);
        content.addView(sheet, sheetParams);

        LinearLayout tabs = new LinearLayout(getContext());
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(NativeTheme.rounded(NativeTheme.isDark(getContext()) ? 0x1FFFFFFF : 0x0D000000, dp(18)));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        sheet.addView(tabs, new LinearLayout.LayoutParams(-1, -2));

        bilibiliTab = label("Bilibili 模式", 14.5f, NativeTheme.secondary(getContext()), false);
        bilibiliTab.setGravity(Gravity.CENTER);
        bilibiliTab.setClickable(true);
        bilibiliTab.setFocusable(true);
        bilibiliTab.setContentDescription("选择 Bilibili 模式");
        bilibiliTab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                selectMode(MODE_BILIBILI, true);
            }
        });
        tabs.addView(bilibiliTab, new LinearLayout.LayoutParams(0, dp(44), 1f));

        douyinTab = label("抖音模式", 14.5f, NativeTheme.secondary(getContext()), false);
        douyinTab.setGravity(Gravity.CENTER);
        douyinTab.setClickable(true);
        douyinTab.setFocusable(true);
        douyinTab.setContentDescription("选择抖音模式");
        douyinTab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                selectMode(MODE_DOUYIN, true);
            }
        });
        LinearLayout.LayoutParams dtp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        dtp.leftMargin = dp(2);
        tabs.addView(douyinTab, dtp);

        fullscreenRow = new LinearLayout(getContext());
        fullscreenRow.setOrientation(LinearLayout.HORIZONTAL);
        fullscreenRow.setGravity(Gravity.CENTER_VERTICAL);
        fullscreenRow.setPadding(dp(12), dp(8), dp(8), dp(8));
        fullscreenRow.setBackground(NativeTheme.rounded(NativeTheme.isDark(getContext()) ? 0x14FFFFFF : 0x0B000000, dp(16)));
        fullscreenRow.setClickable(true);
        fullscreenRow.setFocusable(true);
        LinearLayout.LayoutParams frp = new LinearLayout.LayoutParams(-1, -2);
        frp.topMargin = dp(12);
        sheet.addView(fullscreenRow, frp);

        LinearLayout fullscreenTexts = new LinearLayout(getContext());
        fullscreenTexts.setOrientation(LinearLayout.VERTICAL);
        fullscreenRow.addView(fullscreenTexts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView fullscreenTitle = label("全屏模式", 15f, NativeTheme.foreground(getContext()), true);
        fullscreenTexts.addView(fullscreenTitle, new LinearLayout.LayoutParams(-1, -2));

        fullscreenHint = label("", 11.5f, NativeTheme.secondary(getContext()), false);
        LinearLayout.LayoutParams fhp = new LinearLayout.LayoutParams(-1, -2);
        fhp.topMargin = dp(2);
        fullscreenTexts.addView(fullscreenHint, fhp);

        fullscreenToggle = new SettingsToggle(getContext());
        fullscreenToggle.setChecked(fullscreenEnabled);
        fullscreenToggle.setContentDescription("全屏模式");
        fullscreenToggle.setOnCheckedChangeListener(new SettingsToggle.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                fullscreenEnabled = checked;
                updateFullscreenText();
            }
        });
        fullscreenRow.addView(fullscreenToggle, new LinearLayout.LayoutParams(dp(64), dp(44)));
        fullscreenRow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                fullscreenToggle.toggle();
            }
        });

        startButton = label("", 15f, 0xFFFFFFFF, true);
        startButton.setGravity(Gravity.CENTER);
        startButton.setBackground(NativeTheme.rounded(NativeTheme.navBlue(getContext()), dp(20)));
        startButton.setClickable(true);
        startButton.setFocusable(true);
        startButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                if (destroyed || listener == null) return;
                listener.onContinue(selectedMode == MODE_DOUYIN, fullscreenEnabled);
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(50));
        bp.topMargin = dp(14);
        sheet.addView(startButton, bp);

        applySelection(selectedMode);
        updateFullscreenText();
    }

    private GradientDrawable roundedCard(float radius) {
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(getContext()), radius);
        bg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(getContext()));
        return bg;
    }

    private void applySelection(int mode) {
        selectedMode = mode == MODE_DOUYIN ? MODE_DOUYIN : MODE_BILIBILI;
        styleTab(bilibiliTab, selectedMode == MODE_BILIBILI);
        styleTab(douyinTab, selectedMode == MODE_DOUYIN);
        fullscreenRow.setVisibility(selectedMode == MODE_DOUYIN ? VISIBLE : GONE);
        if (startButton != null) {
            startButton.setText(selectedMode == MODE_DOUYIN ? "使用抖音模式" : "使用 Bilibili 模式");
        }
    }

    private void styleTab(TextView tab, boolean selected) {
        if (tab == null) return;
        if (selected) {
            tab.setBackground(NativeTheme.rounded(NativeTheme.navBlue(getContext()), dp(14)));
            tab.setTextColor(0xFFFFFFFF);
            tab.setTypeface(NativeTheme.titleTypeface());
        } else {
            tab.setBackground(null);
            tab.setTextColor(NativeTheme.secondary(getContext()));
            tab.setTypeface(NativeTheme.bodyTypeface());
        }
    }

    private void updateFullscreenText() {
        if (fullscreenHint != null) {
            fullscreenHint.setText(fullscreenEnabled
                ? "开启：首页全屏上下滑播放"
                : "关闭：首页使用普通双列布局");
        }
    }

    private void selectMode(int mode, boolean animate) {
        if (destroyed) return;
        int target = mode == MODE_DOUYIN ? MODE_DOUYIN : MODE_BILIBILI;
        applySelection(target);
        if (!animate) {
            setModePosition(target);
            return;
        }
        animateModeTo(target);
    }

    private void animateModeTo(final float target) {
        cancelModeAnimator();
        final float from = modePosition;
        if (Math.abs(target - from) < 0.001f) {
            setModePosition(target);
            return;
        }
        modeAnimator = ValueAnimator.ofFloat(from, target);
        modeAnimator.setDuration(190L);
        modeAnimator.setInterpolator(new DecelerateInterpolator());
        modeAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                setModePosition((Float) animation.getAnimatedValue());
            }
        });
        modeAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (modeAnimator == animation) modeAnimator = null;
            }
        });
        modeAnimator.start();
    }

    private void cancelModeAnimator() {
        if (modeAnimator != null) {
            modeAnimator.cancel();
            modeAnimator = null;
        }
    }

    private void setModePosition(float value) {
        modePosition = Math.max(0f, Math.min(1f, value));
        updatePreviewTranslations();
    }

    private void updatePreviewTranslations() {
        if (previewFrame == null || bilibiliPreview == null || douyinPreview == null) return;
        float width = previewFrame.getWidth();
        if (width <= 0f) return;
        bilibiliPreview.setTranslationX(-modePosition * width);
        douyinPreview.setTranslationX((1f - modePosition) * width);
    }

    /** Back bounces the sheet; mode selection is completed on this page. */
    boolean handleBack() {
        if (destroyed) return true;
        Haptics.tap(this);
        if (sheet != null) {
            sheet.animate().cancel();
            sheet.setTranslationY(0f);
            sheet.animate().translationY(-dp(5)).setDuration(90L).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (sheet != null) {
                        sheet.animate().translationY(0f).setDuration(140L).start();
                    }
                }
            }).start();
        }
        return true;
    }

    void destroy() {
        destroyed = true;
        cancelModeAnimator();
        if (bilibiliPreview != null) bilibiliPreview.stopAnimation();
        if (douyinPreview != null) douyinPreview.stopAnimation();
        listener = null;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updatePreviewTranslations();
    }

    // -------------------------------------------------------------- helpers

    private final class PreviewArea extends FrameLayout {
        PreviewArea(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            int frameWidth;
            int frameHeight;
            if (height <= 0) {
                frameWidth = dp(144);
                frameHeight = dp(240);
            } else {
                int maxWidth = Math.min(Math.max(1, width - dp(64)), dp(238));
                int maxHeight = Math.max(dp(120), height - dp(12));
                frameWidth = Math.min(maxWidth, Math.round(maxHeight * 0.60f));
                frameHeight = Math.round(frameWidth / 0.60f);
                if (frameHeight > maxHeight) {
                    frameHeight = maxHeight;
                    frameWidth = Math.round(frameHeight * 0.60f);
                }
                frameWidth = Math.max(dp(96), frameWidth);
                frameHeight = Math.round(frameWidth / 0.60f);
            }
            if (previewFrame != null) {
                previewFrame.measure(
                    MeasureSpec.makeMeasureSpec(frameWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(frameHeight, MeasureSpec.EXACTLY)
                );
            }
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            if (previewFrame == null) return;
            int frameWidth = previewFrame.getMeasuredWidth();
            int frameHeight = previewFrame.getMeasuredHeight();
            int frameLeft = (getWidth() - frameWidth) / 2;
            int frameTop = (getHeight() - frameHeight) / 2;
            previewFrame.layout(frameLeft, frameTop, frameLeft + frameWidth, frameTop + frameHeight);
        }
    }

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTypeface(bold ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private int systemDimension(String name, float fallbackDp) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        if (id > 0) {
            try {
                return getResources().getDimensionPixelSize(id);
            } catch (Throwable ignored) {
            }
        }
        return dp(fallbackDp);
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
