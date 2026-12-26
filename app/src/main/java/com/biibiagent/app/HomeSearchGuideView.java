package com.biibiagent.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Second page of the home setup pager: asks whether to turn on left/right edge
 * swipe to open search, showing its benefit/harm tradeoff, a large swipe preview
 * and the persistent switch. There is no toolbar-click explanation here.
 */
final class HomeSearchGuideView extends FrameLayout {
    static final String KEY = "search_guide";

    interface Listener {
        void onDone(HomeSearchGuideView view);
    }

    private Listener listener;
    private final int statusInset;
    private final int navigationInset;

    private FrameLayout previewFrame;
    private SearchWayPreviewView edgePreview;
    private LinearLayout sheet;
    private LinearLayout toggleRow;
    private TextView toggleHint;
    private SettingsToggle toggle;
    private TextView doneButton;
    private boolean finished;
    private boolean destroyed;

    HomeSearchGuideView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.statusInset = systemDimension("status_bar_height", 24);
        this.navigationInset = systemDimension("navigation_bar_height", 0);
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
        build();
    }

    private void build() {
        Context ctx = getContext();
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        addView(content, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = statusInset + dp(28);
        content.addView(header, hp);

        TextView title = label("要开启左右滑动打开搜索吗？", 24f, NativeTheme.foreground(ctx), true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(-1, -2));

        PreviewArea previewArea = new PreviewArea(ctx);
        content.addView(previewArea, new LinearLayout.LayoutParams(-1, 0, 1f));

        previewFrame = new FrameLayout(ctx);
        previewFrame.setBackground(NativeTheme.rounded(NativeTheme.card(ctx), dp(22)));
        previewFrame.setClipToOutline(true);
        previewFrame.setClipChildren(true);
        previewFrame.setElevation(dp(12));
        previewFrame.setContentDescription("左右滑动打开搜索动画预览");
        previewArea.addView(previewFrame);

        edgePreview = new SearchWayPreviewView(ctx);
        previewFrame.addView(edgePreview, new FrameLayout.LayoutParams(-1, -1));

        GradientDrawable borderBg = new GradientDrawable();
        borderBg.setColor(0);
        borderBg.setStroke(Math.max(1, dp(1f)), NativeTheme.hairline(ctx));
        borderBg.setCornerRadius(dp(22));
        View border = new View(ctx);
        border.setBackground(borderBg);
        border.setClickable(false);
        previewFrame.addView(border, new FrameLayout.LayoutParams(-1, -1));

        sheet = new LinearLayout(ctx);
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

        toggleRow = new LinearLayout(ctx);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(dp(12), dp(8), dp(8), dp(8));
        toggleRow.setBackground(NativeTheme.rounded(NativeTheme.isDark(ctx) ? 0x14FFFFFF : 0x0B000000, dp(16)));
        toggleRow.setClickable(true);
        toggleRow.setFocusable(true);
        sheet.addView(toggleRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout toggleTexts = new LinearLayout(ctx);
        toggleTexts.setOrientation(LinearLayout.VERTICAL);
        toggleRow.addView(toggleTexts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView toggleTitle = label("左右滑动打开搜索", 15f, NativeTheme.foreground(ctx), true);
        toggleTexts.addView(toggleTitle, new LinearLayout.LayoutParams(-1, -2));

        toggleHint = label("", 11.5f, NativeTheme.secondary(ctx), false);
        toggleHint.setLineSpacing(dp(1.5f), 1.15f);
        LinearLayout.LayoutParams thp = new LinearLayout.LayoutParams(-1, -2);
        thp.topMargin = dp(2);
        toggleTexts.addView(toggleHint, thp);

        final boolean initialEnabled = PlaybackSettings.searchSwipe(ctx);
        toggle = new SettingsToggle(ctx);
        toggle.setChecked(initialEnabled);
        toggle.setContentDescription("左右滑动打开搜索");
        toggle.setOnCheckedChangeListener(new SettingsToggle.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setSearchSwipe(getContext(), checked);
                updateSwipeState(checked);
            }
        });
        toggleRow.addView(toggle, new LinearLayout.LayoutParams(dp(64), dp(44)));
        toggleRow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle.toggle();
            }
        });

        doneButton = label("知道了", 15f, 0xFFFFFFFF, true);
        doneButton.setGravity(Gravity.CENTER);
        doneButton.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(20)));
        doneButton.setClickable(true);
        doneButton.setFocusable(true);
        doneButton.setContentDescription("关闭搜索引导");
        doneButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                notifyDone();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(50));
        bp.topMargin = dp(14);
        sheet.addView(doneButton, bp);

        updateSwipeState(initialEnabled);
    }

    private void notifyDone() {
        if (finished || destroyed) return;
        finished = true;
        if (listener != null) listener.onDone(this);
    }

    private GradientDrawable roundedCard(float radius) {
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(getContext()), radius);
        bg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(getContext()));
        return bg;
    }

    private void updateSwipeState(boolean enabled) {
        if (edgePreview != null) edgePreview.setAlpha(enabled ? 1f : 0.32f);
        if (toggleHint != null) {
            toggleHint.setText("开启后可能误触");
            toggleHint.setTextColor(NativeTheme.secondary(getContext()));
        }
    }

    void destroy() {
        destroyed = true;
        finished = true;
        if (edgePreview != null) edgePreview.stopAnimation();
        listener = null;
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
