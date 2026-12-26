package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/* JADX INFO: loaded from: classes3.dex */
final class ProgressWheelView extends View {
    private final Paint bandPaint;
    private double durationSeconds;
    private final Paint labelPaint;
    private float lastX;
    private final Paint needlePaint;
    private OnScrub onScrub;
    private double progress;
    private final RectF rect;
    private float spacingScale;
    private final Paint tickPaint;

    interface OnScrub {
        void onScrub(double d, boolean z);
    }

    ProgressWheelView(Context context) {
        super(context);
        this.tickPaint = new Paint(1);
        this.labelPaint = new Paint(1);
        this.bandPaint = new Paint(1);
        this.needlePaint = new Paint(1);
        this.rect = new RectF();
        this.progress = 0.0d;
        this.durationSeconds = 0.0d;
        this.spacingScale = 1.0f;
        this.lastX = 0.0f;
        setBackgroundColor(0);
        this.tickPaint.setStyle(Paint.Style.FILL);
        this.labelPaint.setTypeface(NativeTheme.numberTypeface());
        this.bandPaint.setStyle(Paint.Style.FILL);
        this.needlePaint.setStyle(Paint.Style.FILL);
    }

    void setOnScrub(OnScrub value) {
        this.onScrub = value;
    }

    void setSpacingScale(float value) {
        this.spacingScale = Math.max(0.5f, Math.min(3.0f, value));
        invalidate();
    }

    void setProgress(long positionMs, long durationMs) {
        this.durationSeconds = Math.max(0.0d, durationMs / 1000.0d);
        this.progress = durationMs > 0 ? Math.max(0.0d, Math.min(1.0d, ((double) positionMs) / ((double) durationMs))) : 0.0d;
        invalidate();
    }

    @Override // android.view.View
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height;
        int width = View.MeasureSpec.getSize(widthMeasureSpec);
        if (View.MeasureSpec.getMode(heightMeasureSpec) == 1073741824) {
            height = View.MeasureSpec.getSize(heightMeasureSpec);
        } else {
            height = NativeTheme.dp(getContext(), 48.0f);
        }
        setMeasuredDimension(width, height);
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        double total;
        int dim;
        ProgressWheelView progressWheelView;
        Canvas canvas2;
        float height;
        float width;
        int color;
        ProgressWheelView progressWheelView2 = this;
        super.onDraw(canvas);
        if (getWidth() <= 1) {
            return;
        }
        Context context = getContext();
        boolean light = !NativeTheme.isDark(context);
        double total2 = Math.max(0.0d, progressWheelView2.durationSeconds);
        double centerTime = Math.max(0.0d, Math.min(total2, progressWheelView2.progress * total2));
        int accent = light ? -16752712 : -12671233;
        int dim2 = light ? -10526872 : -962946398;
        int faint = light ? -8882046 : -1936024926;
        int aim = light ? -3784646 : -36762;
        float centerX = getWidth() / 2.0f;
        float bandWidth = NativeTheme.dp(context, 48.0f);
        int aim2 = aim;
        int aim3 = NativeTheme.dp(context, 2.0f);
        progressWheelView2.rect.set(centerX - (bandWidth / 2.0f), aim3, centerX + (bandWidth / 2.0f), getHeight() - NativeTheme.dp(context, 4.0f));
        progressWheelView2.bandPaint.setColor((16777215 & accent) | 687865856);
        canvas.drawRoundRect(progressWheelView2.rect, NativeTheme.dp(context, 7.0f), NativeTheme.dp(context, 7.0f), progressWheelView2.bandPaint);
        float labelTop = NativeTheme.dp(context, 2.0f);
        float labelBottom = NativeTheme.dp(context, 17.0f);
        float tickTop = NativeTheme.dp(context, 20.0f);
        float tickBottom = getHeight() - NativeTheme.dp(context, 8.0f);
        float tickHeight = Math.max(1.0f, tickBottom - tickTop);
        float fDp = NativeTheme.dp(context, 12.0f);
        float labelBottom2 = progressWheelView2.spacingScale;
        float pxPerSecond = fDp * labelBottom2;
        int accent2 = accent;
        int dim3 = dim2;
        double halfSpan = (((double) getWidth()) / 2.0d) / ((double) Math.max(1.0f, pxPerSecond));
        double start = centerTime - halfSpan;
        double end = centerTime + halfSpan;
        int first = (int) Math.ceil(start / 0.5d);
        double start2 = Math.floor(end / 0.5d);
        int last = (int) start2;
        float fade = Math.min(NativeTheme.dp(context, 22.0f), getWidth() * 0.075f);
        progressWheelView2.labelPaint.setTextSize(NativeTheme.dp(context, 8.5f));
        int index = first;
        while (index <= last) {
            int first2 = first;
            int last2 = last;
            double seconds = ((double) index) * 0.5d;
            int accent3 = accent2;
            double centerTime2 = centerTime;
            float x = (float) (((double) centerX) + ((seconds - centerTime) * ((double) pxPerSecond)));
            if (x < (-NativeTheme.dp(context, 30.0f))) {
                total = total2;
                pxPerSecond = pxPerSecond;
                fade = fade;
                first2 = first2;
                dim = dim3;
                progressWheelView = this;
            } else if (x > getWidth() + NativeTheme.dp(context, 30.0f)) {
                total = total2;
                pxPerSecond = pxPerSecond;
                fade = fade;
                first2 = first2;
                dim = dim3;
                progressWheelView = this;
            } else {
                boolean major = index % 10 == 0;
                boolean second = index % 2 == 0;
                boolean inRange = seconds >= 0.0d && seconds <= total2;
                boolean atAim = Math.abs(x - centerX) < 1.0f;
                total = total2;
                float edge = Math.min(1.0f, Math.min(x / Math.max(1.0f, fade), (getWidth() - x) / Math.max(1.0f, fade)));
                int alpha = (int) (Math.max(0.0f, Math.min(1.0f, edge)) * 255.0f);
                if (atAim) {
                    canvas2 = canvas;
                    progressWheelView = this;
                } else {
                    if (!inRange) {
                        height = tickHeight;
                        width = 1.0f;
                        color = faint;
                    } else if (major) {
                        height = tickHeight;
                        width = NativeTheme.dp(context, 1.6f);
                        color = accent3;
                    } else if (second) {
                        height = (tickHeight * 2.0f) / 3.0f;
                        width = 1.0f;
                        color = dim3;
                    } else {
                        height = tickHeight / 3.0f;
                        width = 1.0f;
                        color = faint;
                    }
                    progressWheelView = this;
                    progressWheelView.tickPaint.setColor(color);
                    progressWheelView.tickPaint.setAlpha(alpha);
                    float f = tickBottom - height;
                    float height2 = x + (width / 2.0f);
                    progressWheelView.rect.set(x - (width / 2.0f), f, height2, tickBottom);
                    canvas2 = canvas;
                    canvas2.drawRoundRect(progressWheelView.rect, NativeTheme.dp(context, 0.5f), NativeTheme.dp(context, 0.5f), progressWheelView.tickPaint);
                }
                if (!inRange || !major) {
                    dim = dim3;
                } else if (x < NativeTheme.dp(context, 30.0f)) {
                    dim = dim3;
                } else if (x <= getWidth() - NativeTheme.dp(context, 30.0f)) {
                    String text = timeText(seconds);
                    dim = dim3;
                    progressWheelView.labelPaint.setColor(dim);
                    progressWheelView.labelPaint.setAlpha(alpha);
                    float width2 = progressWheelView.labelPaint.measureText(text);
                    canvas2.drawText(text, x - (width2 / 2.0f), labelTop + NativeTheme.dp(context, 1.0f) + progressWheelView.labelPaint.getTextSize(), progressWheelView.labelPaint);
                } else {
                    dim = dim3;
                }
            }
            index++;
            progressWheelView2 = progressWheelView;
            dim3 = dim;
            last = last2;
            accent2 = accent3;
            centerTime = centerTime2;
            total2 = total;
            pxPerSecond = pxPerSecond;
            fade = fade;
            first = first2;
        }
        ProgressWheelView progressWheelView3 = progressWheelView2;
        progressWheelView3.needlePaint.setColor(aim2);
        progressWheelView3.rect.set(centerX - NativeTheme.dp(context, 1.0f), labelBottom, NativeTheme.dp(context, 1.0f) + centerX, getHeight() - NativeTheme.dp(context, 2.0f));
        canvas.drawRoundRect(progressWheelView3.rect, NativeTheme.dp(context, 1.0f), NativeTheme.dp(context, 1.0f), progressWheelView3.needlePaint);
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case 0:
                this.lastX = event.getX();
                return true;
            case 1:
            case 3:
                if (this.onScrub != null) {
                    this.onScrub.onScrub(this.progress, true);
                }
                return true;
            case 2:
                float x = event.getX();
                float delta = x - this.lastX;
                this.lastX = x;
                if (this.durationSeconds > 0.0d) {
                    double pxPerSecond = NativeTheme.dp(getContext(), 12.0f) * this.spacingScale;
                    this.progress = Math.max(0.0d, Math.min(1.0d, this.progress - (((double) delta) / (this.durationSeconds * pxPerSecond))));
                } else {
                    this.progress = Math.max(0.0f, Math.min(1.0f, x / Math.max(1, getWidth())));
                }
                invalidate();
                if (this.onScrub != null) {
                    this.onScrub.onScrub(this.progress, false);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private static String timeText(double seconds) {
        int total = (int) Math.round(Math.max(0.0d, seconds));
        if (total >= 3600) {
            return String.format(Locale.CHINA, "%d:%02d:%02d", Integer.valueOf(total / 3600), Integer.valueOf((total % 3600) / 60), Integer.valueOf(total % 60));
        }
        return String.format(Locale.CHINA, "%02d:%02d", Integer.valueOf(total / 60), Integer.valueOf(total % 60));
    }
}
