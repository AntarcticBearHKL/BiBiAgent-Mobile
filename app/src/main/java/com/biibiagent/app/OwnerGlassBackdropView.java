package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * Soft owner-tier color field sampled by the global FrostedBackdropView behind
 * the UP page hero. The blur turns these palette blobs into tinted frosted
 * glass while keeping the creator's original gradient colors.
 */
final class OwnerGlassBackdropView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long followers;
    private int topColor;
    private int bottomColor;
    private int accentColor;

    OwnerGlassBackdropView(Context context) {
        super(context);
        refreshColors();
    }

    void setFollowers(long value) {
        if (this.followers == value) return;
        this.followers = value;
        refreshColors();
        invalidate();
    }

    private void refreshColors() {
        int[] base = NativeTheme.ownerGradientColors(getContext(), this.followers);
        this.topColor = base[0];
        this.bottomColor = base[1];
        this.accentColor = NativeTheme.ownerAccent(getContext(), this.followers);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0.0f, 0.0f, width * 0.35f, height,
            new int[]{this.topColor, this.bottomColor}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0.0f, 0.0f, width, height, paint);
        paint.setShader(null);

        // Large overlapping fields give the 48dp backdrop blur visible glass depth.
        drawBlob(canvas, -width * 0.08f, height * 0.12f, width * 0.58f,
            withAlpha(this.accentColor, 0x66));
        drawBlob(canvas, width * 0.96f, height * 0.72f, width * 0.62f,
            withAlpha(this.bottomColor, 0xD8));
        drawBlob(canvas, width * 0.68f, -height * 0.18f, width * 0.48f, 0x66FFFFFF);
        drawBlob(canvas, width * 0.18f, height * 1.12f, width * 0.56f,
            withAlpha(this.topColor, 0xD8));
        drawBlob(canvas, width * 0.42f, height * 0.34f, width * 0.30f,
            withAlpha(this.accentColor, 0x44));
    }

    private void drawBlob(Canvas canvas, float cx, float cy, float radius, int color) {
        paint.setColor(color);
        canvas.drawCircle(cx, cy, radius, paint);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
