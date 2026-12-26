package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/* JADX INFO: icons that keep their own colors and paint a dark outline behind them. */
final class OutlinedIconView extends ImageView {
    private static final int OUTLINE_COLOR = 0xB3000000;
    private final ColorFilter outlineFilter = new PorterDuffColorFilter(OUTLINE_COLOR, PorterDuff.Mode.SRC_IN);
    private final int outlineOffset;

    OutlinedIconView(Context context) {
        super(context);
        this.outlineOffset = Math.max(1, Math.round(NativeTheme.dp(context, 1.15f)));
    }

    @Override // android.widget.ImageView, android.view.View
    protected void onDraw(Canvas canvas) {
        Drawable drawable = getDrawable();
        if (drawable == null) {
            super.onDraw(canvas);
            return;
        }
        ColorFilter original = drawable.getColorFilter();
        drawable.setColorFilter(this.outlineFilter);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) {
                    continue;
                }
                int save = canvas.save();
                canvas.translate(dx * this.outlineOffset, dy * this.outlineOffset);
                super.onDraw(canvas);
                canvas.restoreToCount(save);
            }
        }
        drawable.setColorFilter(original);
        super.onDraw(canvas);
    }
}
