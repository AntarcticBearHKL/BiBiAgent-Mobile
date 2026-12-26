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
 * Visual player onboarding. Two guides:
 *  - edge swipe toggle: full-screen setup page with the large animated
 *    half-screen/full-screen edge swipe preview and bottom sheet (switch + 知道了);
 *  - fullscreen fallback: neutral gray scrim with one plain tooltip card.
 */
final class PlayerVisualGuideView extends FrameLayout {
    static final int TYPE_EDGE_SWIPE = 1;
    static final int TYPE_FULLSCREEN = 2;

    interface Listener {
        void onDismiss(PlayerVisualGuideView view);
    }

    private static final int SCRIM_COLOR = 0xA6222222;

    private final int guideType;
    private final Listener listener;
    private boolean landscape;
    private boolean dismissed;
    private int builtWidth;
    private int builtHeight;

    private FrameLayout edgePreviewFrame;
    private EdgeSwipeIllustrationView edgePreview;
    private TextView edgeHint;
    private SettingsToggle edgeToggle;

    PlayerVisualGuideView(Context context, int type, boolean landscape, Listener listener) {
        super(context);
        this.guideType = type;
        this.landscape = landscape;
        this.listener = listener;
        setClickable(true);
        setFocusable(true);
        rebuild();
    }

    int getGuideType() {
        return guideType;
    }

    boolean isLandscape() {
        return landscape;
    }

    void dismiss() {
        if (dismissed) return;
        dismissed = true;
        if (listener != null) listener.onDismiss(this);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        if (w == builtWidth && h == builtHeight) return;
        landscape = w > h;
        post(new Runnable() {
            @Override
            public void run() {
                if (!dismissed) rebuild();
            }
        });
    }

    private void rebuild() {
        removeAllViews();
        builtWidth = getWidth();
        builtHeight = getHeight();
        Context ctx = getContext();
        int screenW = builtWidth > 0 ? builtWidth : ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = builtHeight > 0 ? builtHeight : ctx.getResources().getDisplayMetrics().heightPixels;
        landscape = screenW > screenH;
        edgePreview = null;
        edgeHint = null;
        edgeToggle = null;
        edgePreviewFrame = null;

        if (guideType == TYPE_EDGE_SWIPE) {
            setBackgroundColor(NativeTheme.background(ctx));
            setOnClickListener(null);
            buildEdgePage(ctx);
            return;
        }

        setBackgroundColor(SCRIM_COLOR);
        int cardWidth = Math.min(screenW - dp(40), dp(360));
        if (cardWidth < dp(200)) cardWidth = Math.max(dp(180), screenW - dp(16));
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(18));
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(ctx), dp(18));
        bg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(ctx));
        card.setBackground(bg);
        card.setElevation(dp(12));
        card.setClickable(true);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(cardWidth, -2);
        cardParams.gravity = Gravity.CENTER;
        addView(card, cardParams);
        buildFullscreenCard(ctx, card);
    }

    // -------------------------------------------------------------- edge swipe page

    private void buildEdgePage(Context ctx) {
        int statusInset = systemDimension("status_bar_height", 24);
        int navigationInset = systemDimension("navigation_bar_height", 0);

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

        TextView title = label("开启左右边缘滑动切换全屏", 24f, NativeTheme.foreground(ctx), true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = label("推荐大屏幕开启", 13.5f, NativeTheme.secondary(ctx), false);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(-1, -2);
        subtitleLp.topMargin = dp(8);
        header.addView(subtitle, subtitleLp);

        PreviewArea previewArea = new PreviewArea(ctx);
        content.addView(previewArea, new LinearLayout.LayoutParams(-1, 0, 1f));

        edgePreviewFrame = new FrameLayout(ctx);
        edgePreviewFrame.setBackground(NativeTheme.rounded(NativeTheme.card(ctx), dp(22)));
        edgePreviewFrame.setClipToOutline(true);
        edgePreviewFrame.setClipChildren(true);
        edgePreviewFrame.setElevation(dp(12));
        edgePreviewFrame.setContentDescription("左右边缘上下滑动动画预览");
        previewArea.addView(edgePreviewFrame);

        edgePreview = new EdgeSwipeIllustrationView(ctx);
        edgePreviewFrame.addView(edgePreview, new FrameLayout.LayoutParams(-1, -1));

        GradientDrawable borderBg = new GradientDrawable();
        borderBg.setColor(0);
        borderBg.setStroke(Math.max(1, dp(1f)), NativeTheme.hairline(ctx));
        borderBg.setCornerRadius(dp(22));
        View border = new View(ctx);
        border.setBackground(borderBg);
        border.setClickable(false);
        edgePreviewFrame.addView(border, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(18), dp(18), dp(18));
        sheet.setBackground(roundedCard(ctx, dp(24)));
        sheet.setElevation(dp(14));
        sheet.setClipChildren(true);
        sheet.setClipToOutline(true);
        LinearLayout.LayoutParams sheetParams = new LinearLayout.LayoutParams(-1, -2);
        sheetParams.leftMargin = dp(14);
        sheetParams.rightMargin = dp(14);
        sheetParams.topMargin = dp(8);
        sheetParams.bottomMargin = navigationInset + dp(14);
        content.addView(sheet, sheetParams);

        LinearLayout toggleRow = new LinearLayout(ctx);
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

        // Keep only the state line next to the switch, promoted to the main title.
        edgeHint = label("", 15f, NativeTheme.foreground(ctx), true);
        edgeHint.setLineSpacing(dp(1.5f), 1.15f);
        toggleTexts.addView(edgeHint, new LinearLayout.LayoutParams(-1, -2));

        final boolean initialEnabled = PlaybackSettings.modeSwipe(ctx);
        edgeToggle = new SettingsToggle(ctx);
        edgeToggle.setChecked(initialEnabled);
        edgeToggle.setContentDescription("左右边缘上下滑动切换全屏/半屏");
        edgeToggle.setOnCheckedChangeListener(new SettingsToggle.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(SettingsToggle button, boolean checked) {
                PlaybackSettings.setModeSwipe(ctx, checked);
                updateEdgeState(checked);
            }
        });
        toggleRow.addView(edgeToggle, new LinearLayout.LayoutParams(dp(64), dp(44)));
        toggleRow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                edgeToggle.toggle();
            }
        });

        TextView doneButton = label("确定", 15f, 0xFFFFFFFF, true);
        doneButton.setGravity(Gravity.CENTER);
        doneButton.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(20)));
        doneButton.setClickable(true);
        doneButton.setFocusable(true);
        doneButton.setContentDescription("关闭手势说明");
        doneButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                dismiss();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(50));
        bp.topMargin = dp(14);
        sheet.addView(doneButton, bp);

        updateEdgeState(initialEnabled);
    }

    private void updateEdgeState(boolean enabled) {
        if (edgePreview != null) edgePreview.setButtonMode(!enabled);
        if (edgeHint != null) {
            edgeHint.setText(enabled
                ? "已开启：上下滑动切换半屏 / 全屏"
                : "已关闭：可点击右下角按钮切换");
            edgeHint.setTextColor(NativeTheme.foreground(getContext()));
        }
    }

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
            if (edgePreviewFrame != null) {
                edgePreviewFrame.measure(
                    MeasureSpec.makeMeasureSpec(frameWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(frameHeight, MeasureSpec.EXACTLY)
                );
            }
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            if (edgePreviewFrame == null) return;
            int frameWidth = edgePreviewFrame.getMeasuredWidth();
            int frameHeight = edgePreviewFrame.getMeasuredHeight();
            int frameLeft = (getWidth() - frameWidth) / 2;
            int frameTop = (getHeight() - frameHeight) / 2;
            edgePreviewFrame.layout(frameLeft, frameTop, frameLeft + frameWidth, frameTop + frameHeight);
        }
    }

    // -------------------------------------------------------------- fullscreen fallback

    private void buildFullscreenCard(Context ctx, LinearLayout card) {
        card.addView(label("全屏手势", 18f, NativeTheme.foreground(ctx), true),
            new LinearLayout.LayoutParams(-1, -2));
        String[] lines = {
            "长按画面：2 倍速播放，松开恢复原速",
            "左下角按钮：开启 / 关闭侧躺模式",
            "右下角按钮：退出全屏或缩小到半屏",
            "横屏时：左侧上下滑调亮度，右侧上下滑调音量"
        };
        for (int i = 0; i < lines.length; i += 1) {
            TextView line = label(lines[i], 13f, NativeTheme.secondary(ctx), false);
            line.setLineSpacing(dp(2), 1.25f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(i == 0 ? 10 : 6);
            card.addView(line, lp);
        }
        addDoneButton(ctx, card);
    }

    private void addDoneButton(Context ctx, LinearLayout card) {
        TextView done = label("知道了", 15f, 0xFFFFFFFF, true);
        done.setGravity(Gravity.CENTER);
        done.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(14)));
        done.setClickable(true);
        done.setFocusable(true);
        done.setContentDescription("关闭手势说明");
        done.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                dismiss();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(48));
        bp.topMargin = dp(16);
        card.addView(done, bp);
    }

    private GradientDrawable roundedCard(Context ctx, float radius) {
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(ctx), radius);
        bg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(ctx));
        return bg;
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

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTypeface(bold ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
