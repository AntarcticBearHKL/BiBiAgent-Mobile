package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/* JADX INFO: loaded from: classes3.dex */
final class GridProgressView extends View {
    private float lastX;
    private OnScrub onScrub;
    private final Paint paint;
    private double progress;
    private final RectF rect;
    private float startY;

    interface OnScrub {
        void onScrub(double d, boolean z);
    }

    GridProgressView(Context context) {
        super(context);
        this.paint = new Paint(1);
        this.rect = new RectF();
        this.progress = 0.0d;
        this.lastX = 0.0f;
        this.startY = 0.0f;
        setBackgroundColor(0);
    }

    void setOnScrub(OnScrub value) {
        this.onScrub = value;
    }

    void setProgress(long positionMs, long durationMs) {
        this.progress = durationMs > 0 ? Math.max(0.0d, Math.min(1.0d, ((double) positionMs) / ((double) durationMs))) : 0.0d;
        invalidate();
    }

    @Override // android.view.View
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(View.MeasureSpec.getSize(widthMeasureSpec), NativeTheme.dp(getContext(), 18.0f));
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        GridProgressView gridProgressView = this;
        super.onDraw(canvas);
        if (getWidth() <= 1) {
            return;
        }
        boolean light = !NativeTheme.isDark(getContext());
        float gap = NativeTheme.dp(getContext(), 3.0f);
        float cellWidth = (getWidth() - ((36 - 1) * gap)) / 36;
        if (cellWidth <= 0.0f) {
            return;
        }
        float cellHeight = Math.min(NativeTheme.dp(getContext(), 18.0f), getHeight());
        float y = (getHeight() - cellHeight) / 2.0f;
        float fraction = (float) Math.max(0.0d, Math.min(1.0d, gridProgressView.progress));
        int filled = (int) Math.ceil(((double) (36 * fraction)) - 1.0E-6d);
        int played = light ? -13665034 : -11229185;
        int empty = light ? 520093696 : 620756991;
        int index = 0;
        while (index < 36) {
            float left = index * (cellWidth + gap);
            gridProgressView.rect.set(left, y, left + cellWidth, y + cellHeight);
            gridProgressView.paint.setColor(index < filled ? played : empty);
            canvas.drawRoundRect(gridProgressView.rect, NativeTheme.dp(getContext(), 2.0f), NativeTheme.dp(getContext(), 2.0f), gridProgressView.paint);
            index++;
            gridProgressView = this;
            light = light;
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case 0:
                this.lastX = event.getX();
                this.startY = event.getY();
                this.progress = Math.max(0.0f, Math.min(1.0f, event.getX() / Math.max(1.0f, getWidth())));
                invalidate();
                if (this.onScrub != null) {
                    this.onScrub.onScrub(this.progress, false);
                }
                return true;
            case 1:
            case 3:
                if (this.onScrub != null) {
                    this.onScrub.onScrub(this.progress, true);
                }
                return true;
            case 2:
                float x = event.getX();
                float dx = x - this.lastX;
                this.lastX = x;
                float liftDp = (this.startY - event.getY()) / getResources().getDisplayMetrics().density;
                float damping = (float) Math.pow(0.5d, ((double) Math.max(0.0f, liftDp - 6.0f)) / 80.0d);
                this.progress = Math.max(0.0d, Math.min(1.0d, this.progress + ((double) ((dx / Math.max(1.0f, getWidth())) * damping))));
                invalidate();
                if (this.onScrub != null) {
                    this.onScrub.onScrub(this.progress, false);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}
