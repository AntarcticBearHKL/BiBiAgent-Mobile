package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/* JADX INFO: static loading skeleton matching the home feed layouts. */
final class FeedSkeletonView extends View {
    private int mode = HomeFeedLayout.GRID;
    private final Paint paint = new Paint(1);
    private final RectF rect = new RectF();

    FeedSkeletonView(Context context) {
        super(context);
    }

    void setMode(int value) {
        int safe = value == HomeFeedLayout.IMMERSIVE ? HomeFeedLayout.IMMERSIVE : HomeFeedLayout.GRID;
        if (this.mode == safe) {
            return;
        }
        this.mode = safe;
        invalidate();
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        boolean dark = NativeTheme.isDark(getContext());
        boolean immersive = this.mode == HomeFeedLayout.IMMERSIVE;
        int background = immersive ? 0xFF050507 : NativeTheme.feedBackground(getContext());
        int surface = immersive ? 0xFF0C0C10 : NativeTheme.card(getContext());
        int block = immersive ? 0xFF202027 : (dark ? 0xFF24242A : 0xFFE8E8EE);
        int strong = immersive ? 0xFF2B2B34 : (dark ? 0xFF303038 : 0xFFD9D9E2);
        int accent = immersive ? 0xFF3A3A45 : (dark ? 0xFF3B3B44 : 0xFFC6C6CF);
        canvas.drawColor(background);
        if (immersive) {
            drawImmersive(canvas, width, height, surface, block, strong, accent);
        } else {
            drawGrid(canvas, width, surface, block, strong, accent);
        }
    }

    private void drawGrid(Canvas canvas, int width, int surface, int block, int strong, int accent) {
        int top = statusBar();
        int half = width / 2;
        int side = dp(2.0f);
        int cardWidth = half - (side * 2);
        int coverHeight = (cardWidth * 3) / 4;
        int infoHeight = dp(72.0f);
        int cardHeight = coverHeight + infoHeight;
        int bottomGap = dp(8.0f);
        float radius = dp(6.0f);
        for (int row = 0; row < 4 && top < getHeight(); row++) {
            for (int column = 0; column < 2; column++) {
                float left = (column * half) + side;
                float right = left + cardWidth;
                drawCard(canvas, left, top, right, top + cardHeight, radius, surface);
                drawBlock(canvas, left, top, right, top + coverHeight, radius, strong);
                drawBlock(canvas, left + dp(8.0f), top + coverHeight - dp(22.0f), left + (cardWidth * 0.62f), top + coverHeight - dp(12.0f), dp(3.0f), accent);
                drawBlock(canvas, right - dp(42.0f), top + coverHeight - dp(24.0f), right - dp(8.0f), top + coverHeight - dp(12.0f), dp(3.0f), accent);
                float infoTop = top + coverHeight;
                drawBlock(canvas, left + dp(8.0f), infoTop + dp(8.0f), right - dp(8.0f), infoTop + dp(22.0f), dp(3.0f), block);
                drawBlock(canvas, left + dp(8.0f), infoTop + dp(26.0f), left + dp(8.0f) + ((cardWidth - dp(16.0f)) * 0.6f), infoTop + dp(40.0f), dp(3.0f), block);
                drawBlock(canvas, left + dp(8.0f), infoTop + dp(52.0f), left + dp(8.0f) + dp(58.0f), infoTop + dp(62.0f), dp(3.0f), accent);
                drawBlock(canvas, right - dp(48.0f), infoTop + dp(52.0f), right - dp(8.0f), infoTop + dp(62.0f), dp(3.0f), accent);
            }
            top += cardHeight + bottomGap;
        }
    }

    private void drawImmersive(Canvas canvas, int width, int height, int surface, int block, int strong, int accent) {
        int nav = navigationBar();
        int titleTop = Math.max(dp(120.0f), height - nav - dp(146.0f) - dp(40.0f));
        int shareBottom = titleTop - dp(12.0f) + dp(60.0f);
        int blockHeight = dp(66.0f);
        int iconTotal = dp(230.0f);
        int gaps = dp(70.0f);
        int columnTop = Math.max(statusBar() + dp(20.0f), shareBottom - blockHeight - iconTotal - gaps);
        float centerX = width - dp(32.0f);
        this.paint.setColor(strong);
        canvas.drawCircle(centerX, columnTop + dp(25.0f), dp(25.0f), this.paint);
        drawBlock(canvas, centerX - dp(32.0f), columnTop + dp(53.0f), centerX + dp(32.0f), columnTop + dp(66.0f), dp(3.0f), accent);
        int actionTop = columnTop + blockHeight + dp(14.0f);
        int step = dp(60.0f);
        for (int i = 0; i < 5; i++) {
            int iconTop = actionTop + (i * step);
            drawBlock(canvas, centerX - dp(15.0f), iconTop, centerX + dp(15.0f), iconTop + dp(30.0f), dp(10.0f), block);
            drawBlock(canvas, centerX - dp(15.0f), iconTop + dp(36.0f), centerX + dp(15.0f), iconTop + dp(47.0f), dp(3.0f), accent);
        }
        drawBlock(canvas, dp(16.0f), titleTop - dp(17.0f), dp(16.0f) + dp(88.0f), titleTop - dp(5.0f), dp(3.0f), accent);
        drawBlock(canvas, dp(16.0f), titleTop, dp(16.0f) + (width * 0.6f), titleTop + dp(18.0f), dp(4.0f), block);
        drawBlock(canvas, dp(16.0f), titleTop + dp(24.0f), dp(16.0f) + (width * 0.42f), titleTop + dp(42.0f), dp(4.0f), block);
        drawBlock(canvas, dp(16.0f), titleTop + dp(50.0f), dp(16.0f) + dp(70.0f), titleTop + dp(61.0f), dp(3.0f), accent);
    }

    private void drawCard(Canvas canvas, float left, float top, float right, float bottom, float radius, int surface) {
        this.rect.set(left, top, right, bottom);
        this.paint.setStyle(Paint.Style.FILL);
        this.paint.setColor(surface);
        canvas.drawRoundRect(this.rect, radius, radius, this.paint);
        this.paint.setStyle(Paint.Style.STROKE);
        this.paint.setStrokeWidth(Math.max(1.0f, dp(0.5f)));
        this.paint.setColor(NativeTheme.hairline(getContext()));
        canvas.drawRoundRect(this.rect, radius, radius, this.paint);
        this.paint.setStyle(Paint.Style.FILL);
    }

    private void drawBlock(Canvas canvas, float left, float top, float right, float bottom, float radius, int color) {
        this.paint.setColor(color);
        this.rect.set(left, top, right, bottom);
        canvas.drawRoundRect(this.rect, radius, radius, this.paint);
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return dp(24.0f);
    }

    private int navigationBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return 0;
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
