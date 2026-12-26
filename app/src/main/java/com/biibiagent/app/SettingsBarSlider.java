package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/* JADX INFO: loaded from: classes3.dex */
final class SettingsBarSlider extends View {
    private int accentColor;
    private float downValue;
    private boolean dragging;
    private final Paint fillPaint;
    private OnValueChanged listener;
    private final float radius;
    private final RectF rect;
    private String title;
    private final Paint titlePaint;
    private int titleColor;
    private float value;
    private final Paint valuePaint;
    private int valueColor;
    private String valueText;

    interface OnValueChanged {
        void onChanged(float f);
    }

    SettingsBarSlider(Context context) {
        super(context);
        this.fillPaint = new Paint(1);
        this.titlePaint = new Paint(1);
        this.valuePaint = new Paint(1);
        this.rect = new RectF();
        this.value = 0.0f;
        this.title = "";
        this.valueText = "";
        this.dragging = false;
        this.downValue = 0.0f;
        this.radius = NativeTheme.dp(context, 6.0f);
        this.accentColor = NativeTheme.TAB_PINK;
        this.fillPaint.setColor(NativeTheme.tabPill(context));
        this.titleColor = NativeTheme.TAB_PINK;
        this.valueColor = NativeTheme.secondary(context);
        this.titlePaint.setTextSize(NativeTheme.dp(context, 13.0f));
        this.titlePaint.setTypeface(NativeTheme.bodyTypeface());
        this.titlePaint.setColor(this.titleColor);
        this.valuePaint.setTextSize(NativeTheme.dp(context, 11.0f));
        this.valuePaint.setTypeface(NativeTheme.bodyTypeface());
        this.valuePaint.setFontFeatureSettings("'tnum' 1");
        this.valuePaint.setColor(this.valueColor);
        this.valuePaint.setTextAlign(Paint.Align.LEFT);
        setClickable(true);
        setFocusable(true);
    }

    void configure(String title, String valueText, float value) {
        this.title = title == null ? "" : title;
        this.valueText = valueText != null ? valueText : "";
        setValue(value);
    }

    void setValue(float newValue) {
        this.value = Math.max(0.0f, Math.min(1.0f, newValue));
        invalidate();
    }

    void setValueText(String text) {
        this.valueText = text == null ? "" : text;
        invalidate();
    }

    void setPalette(int fillColor, int titleColor, int valueColor) {
        this.fillPaint.setColor(fillColor);
        this.titleColor = titleColor;
        this.valueColor = valueColor;
        this.titlePaint.setColor(titleColor);
        this.valuePaint.setColor(valueColor);
        invalidate();
    }

    float getValue() {
        return this.value;
    }

    void setOnValueChangedListener(OnValueChanged newListener) {
        this.listener = newListener;
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float filled = getWidth() * this.value;
        if (filled > 0.5f) {
            this.rect.set(0.0f, 0.0f, filled, getHeight());
            canvas.drawRoundRect(this.rect, this.radius, this.radius, this.fillPaint);
        }
        float centerY = getHeight() / 2.0f;
        float titleBaseline = centerY - ((this.titlePaint.ascent() + this.titlePaint.descent()) / 2.0f);
        float valueBaseline = centerY - ((this.valuePaint.ascent() + this.valuePaint.descent()) / 2.0f);
        float valueX = Math.max(1.0f, (getWidth() - NativeTheme.dp(getContext(), 72.0f)) + NativeTheme.dp(getContext(), 1.0f));
        this.titlePaint.setColor(this.titleColor);
        this.valuePaint.setColor(this.valueColor);
        canvas.drawText(this.title, NativeTheme.dp(getContext(), 1.0f), titleBaseline, this.titlePaint);
        canvas.drawText(this.valueText, valueX, valueBaseline, this.valuePaint);
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case 0:
                this.dragging = true;
                this.downValue = this.value;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                update(event.getX());
                return true;
            case 1:
                if (this.dragging) {
                    update(event.getX());
                    this.dragging = false;
                    performClick();
                    if (Math.abs(this.value - this.downValue) > 0.001f) {
                        Haptics.tap(this);
                    }
                    return true;
                }
                break;
            case 2:
                if (this.dragging) {
                    update(event.getX());
                    return true;
                }
                break;
            case 3:
                this.dragging = false;
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override // android.view.View
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void update(float x) {
        if (getWidth() <= 0) {
            return;
        }
        float next = Math.max(0.0f, Math.min(1.0f, x / getWidth()));
        if (Math.abs(next - this.value) > 1.0E-4f) {
            this.value = next;
            invalidate();
            if (this.listener != null) {
                this.listener.onChanged(this.value);
            }
        }
    }
}
