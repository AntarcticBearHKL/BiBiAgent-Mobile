package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/* JADX INFO: draggable 10-band equaliser curve used by the audio panel. */
final class EqCurveView extends View {
    interface OnGainChanged {
        void onGainChanged(int index, float gain);
    }

    private static final int ACCENT = 0xFF0F766E;
    private static final int GRID = 0x140F172A;
    private static final int LABEL = 0x990F172A;
    private static final float MIN_DB = -12.0f;
    private static final float MAX_DB = 12.0f;
    private final Paint paint = new Paint(1);
    private final Paint fill = new Paint(1);
    private final Paint text = new Paint(1);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float[] gains = new float[AudioFxController.BANDS.length];
    private OnGainChanged listener;
    private int selected = -1;

    EqCurveView(Context context) {
        super(context);
        this.text.setTypeface(NativeTheme.numberTypeface());
        this.text.setTextSize(NativeTheme.dp(context, 9.0f));
        setLayerType(1, null);
    }

    void setOnGainChanged(OnGainChanged value) {
        this.listener = value;
    }

    void setGains(float[] values) {
        for (int i = 0; i < this.gains.length; i++) {
            this.gains[i] = values != null && i < values.length ? values[i] : 0.0f;
        }
        invalidate();
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }
        float left = NativeTheme.dp(getContext(), 32.0f);
        float right = width - NativeTheme.dp(getContext(), 8.0f);
        float top = NativeTheme.dp(getContext(), 10.0f);
        float bottom = height - NativeTheme.dp(getContext(), 22.0f);
        if (right <= left || bottom <= top) {
            return;
        }
        this.paint.setStyle(Paint.Style.STROKE);
        this.paint.setStrokeWidth(Math.max(1.0f, NativeTheme.dp(getContext(), 0.6f)));
        this.paint.setColor(GRID);
        float[] marks = {MAX_DB, 6.0f, 0.0f, -6.0f, MIN_DB};
        for (float db : marks) {
            float y = yForGain(db, top, bottom);
            canvas.drawLine(left, y, right, y, this.paint);
            this.text.setColor(db == 0.0f ? 0xAAFFFFFF : LABEL);
            this.text.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText((db > 0 ? "+" : "") + ((int) db) + "dB", left - NativeTheme.dp(getContext(), 4.0f), y + NativeTheme.dp(getContext(), 3.0f), this.text);
        }
        int[] freqs = {31, 125, 500, 2000, 8000, 16000};
        this.text.setTextAlign(Paint.Align.CENTER);
        this.text.setColor(LABEL);
        for (int f : freqs) {
            float x = xForFrequency(f, left, right);
            canvas.drawLine(x, top, x, bottom, this.paint);
            String label = f >= 1000 ? (f / 1000) + "k" : String.valueOf(f);
            canvas.drawText(label, x, height - NativeTheme.dp(getContext(), 6.0f), this.text);
        }
        this.path.reset();
        int steps = 96;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            float f = (float) (20.0 * Math.pow(1000.0, t));
            float gain = responseAt(f);
            float x = left + (t * (right - left));
            float y = yForGain(gain, top, bottom);
            if (i == 0) {
                this.path.moveTo(x, y);
            } else {
                this.path.lineTo(x, y);
            }
        }
        Path area = new Path(this.path);
        area.lineTo(right, yForGain(0.0f, top, bottom));
        area.lineTo(left, yForGain(0.0f, top, bottom));
        area.close();
        this.fill.setStyle(Paint.Style.FILL);
        this.fill.setShader(new LinearGradient(0.0f, top, 0.0f, bottom,
                0x330F766E, 0x050F766E, Shader.TileMode.CLAMP));
        canvas.drawPath(area, this.fill);
        this.fill.setShader(null);
        this.paint.setStyle(Paint.Style.STROKE);
        this.paint.setStrokeWidth(NativeTheme.dp(getContext(), 4.0f));
        this.paint.setColor(0x330F766E);
        canvas.drawPath(this.path, this.paint);
        this.paint.setStrokeWidth(NativeTheme.dp(getContext(), 2.0f));
        this.paint.setColor(ACCENT);
        canvas.drawPath(this.path, this.paint);
        for (int i = 0; i < this.gains.length; i++) {
            float x = xForFrequency(AudioFxController.BANDS[i], left, right);
            float y = yForGain(this.gains[i], top, bottom);
            this.fill.setStyle(Paint.Style.FILL);
            this.fill.setShader(null);
            this.fill.setColor(0x22000000);
            canvas.drawCircle(x, y + NativeTheme.dp(getContext(), 1.0f), NativeTheme.dp(getContext(), i == this.selected ? 7.0f : 5.0f), this.fill);
            this.fill.setColor(i == this.selected ? 0xFFFFFFFF : ACCENT);
            canvas.drawCircle(x, y, NativeTheme.dp(getContext(), i == this.selected ? 6.0f : 4.0f), this.fill);
            if (i == this.selected) {
                this.paint.setStyle(Paint.Style.STROKE);
                this.paint.setStrokeWidth(NativeTheme.dp(getContext(), 1.5f));
                this.paint.setColor(0xAAFFFFFF);
                canvas.drawCircle(x, y, NativeTheme.dp(getContext(), 9.0f), this.paint);
            }
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            float left = NativeTheme.dp(getContext(), 32.0f);
            float right = getWidth() - NativeTheme.dp(getContext(), 8.0f);
            float top = NativeTheme.dp(getContext(), 10.0f);
            float bottom = getHeight() - NativeTheme.dp(getContext(), 22.0f);
            if (right <= left || bottom <= top) {
                return false;
            }
            int nearest = 0;
            float best = Float.MAX_VALUE;
            for (int i = 0; i < AudioFxController.BANDS.length; i++) {
                float dx = Math.abs(xForFrequency(AudioFxController.BANDS[i], left, right) - event.getX());
                if (dx < best) {
                    best = dx;
                    nearest = i;
                }
            }
            float gain = MAX_DB - (((event.getY() - top) / (bottom - top)) * (MAX_DB - MIN_DB));
            gain = Math.max(MIN_DB, Math.min(MAX_DB, gain));
            this.selected = nearest;
            this.gains[nearest] = gain;
            invalidate();
            if (this.listener != null) {
                this.listener.onGainChanged(nearest, gain);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            this.selected = -1;
            invalidate();
            return true;
        }
        return super.onTouchEvent(event);
    }

    private float xForFrequency(float frequency, float left, float right) {
        float t = (float) (Math.log10(frequency / 20.0f) / 3.0f);
        return left + (Math.max(0.0f, Math.min(1.0f, t)) * (right - left));
    }

    private float yForGain(float gain, float top, float bottom) {
        float t = (MAX_DB - Math.max(MIN_DB, Math.min(MAX_DB, gain))) / (MAX_DB - MIN_DB);
        return top + (t * (bottom - top));
    }

    private float responseAt(float frequency) {
        float[] bands = new float[AudioFxController.BANDS.length];
        for (int i = 0; i < bands.length; i++) {
            bands[i] = (float) Math.log10(AudioFxController.BANDS[i]);
        }
        float lf = (float) Math.log10(Math.max(20.0f, frequency));
        if (lf <= bands[0]) {
            return this.gains[0];
        }
        if (lf >= bands[bands.length - 1]) {
            return this.gains[this.gains.length - 1];
        }
        int hi = 1;
        while (hi < bands.length && bands[hi] < lf) {
            hi++;
        }
        int lo = hi - 1;
        float t = (lf - bands[lo]) / (bands[hi] - bands[lo]);
        t = t * t * (3.0f - (2.0f * t));
        return this.gains[lo] + ((this.gains[hi] - this.gains[lo]) * t);
    }
}

