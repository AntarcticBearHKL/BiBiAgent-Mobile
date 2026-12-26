package com.biibiagent.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.view.View;

/* JADX INFO: loaded from: classes3.dex */
final class FrostedGlyphView extends View {
    private static final int SHADOW_COLOR = 1929379840;
    private static final int SOLID_COLOR = -1;
    private final Path glyphPath;
    private final Paint solid;
    private final Drawable endedGlyph;
    private boolean playing = true;
    private boolean ended;

    interface FrameSource {
        Bitmap frame();
    }

    FrostedGlyphView(Context context) {
        super(context);
        this.solid = new Paint(1);
        this.glyphPath = new Path();
        this.endedGlyph = context.getDrawable(R.drawable.ic_refresh);
        if (this.endedGlyph != null) {
            this.endedGlyph.setColorFilter(-1, PorterDuff.Mode.SRC_IN);
        }
        setWillNotDraw(false);
        setLayerType(1, null);
        this.solid.setColor(-1);
        this.solid.setShadowLayer(dp(8.0f), 0.0f, dp(1.5f), SHADOW_COLOR);
    }

    void setFrameSource(FrameSource source) {
    }

    void setPlaying(boolean value) {
        if (this.playing == value) {
            return;
        }
        this.playing = value;
        invalidate();
    }

    void setEnded(boolean value) {
        if (this.ended == value) {
            return;
        }
        this.ended = value;
        invalidate();
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        if (this.ended && this.endedGlyph != null) {
            int size = Math.round(Math.min(dp(46.0f), Math.min(width, height) * 0.72f));
            int left = Math.round((width - size) / 2.0f);
            int top = Math.round((height - size) / 2.0f);
            this.endedGlyph.setBounds(left, top, left + size, top + size);
            this.endedGlyph.draw(canvas);
            return;
        }
        buildGlyphPath(width, height);
        canvas.drawPath(this.glyphPath, this.solid);
    }

    private void buildGlyphPath(float width, float height) {
        this.glyphPath.reset();
        float barWidth = dp(15.0f);
        float barHeight = dp(52.0f);
        float gap = dp(12.0f);
        float radius = dp(4.5f);
        float left = ((width - (barWidth * 2.0f)) - gap) / 2.0f;
        float top = (height - barHeight) / 2.0f;
        this.glyphPath.addRoundRect(left, top, left + barWidth, top + barHeight, radius, radius, Path.Direction.CW);
        this.glyphPath.addRoundRect(left + barWidth + gap, top, (2.0f * barWidth) + left + gap, top + barHeight, radius, radius, Path.Direction.CW);
    }

    private float dp(float value) {
        return getResources().getDisplayMetrics().density * value;
    }
}
