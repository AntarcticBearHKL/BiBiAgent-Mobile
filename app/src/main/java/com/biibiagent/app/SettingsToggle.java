package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/* JADX INFO: loaded from: classes3.dex */
final class SettingsToggle extends View {
    private int accentColor;
    private boolean checked;
    private OnCheckedChangeListener listener;
    private final Paint textPaint;

    interface OnCheckedChangeListener {
        void onCheckedChanged(SettingsToggle settingsToggle, boolean z);
    }

    SettingsToggle(Context context) {
        super(context);
        this.textPaint = new Paint(1);
        this.checked = false;
        this.accentColor = NativeTheme.TAB_PINK;
        this.textPaint.setTextSize(NativeTheme.dp(context, 12.0f));
        this.textPaint.setTypeface(NativeTheme.bodyTypeface());
        this.textPaint.setTextAlign(Paint.Align.CENTER);
        setClickable(true);
        setFocusable(true);
        updateAppearance();
    }

    void setOnCheckedChangeListener(OnCheckedChangeListener newListener) {
        this.listener = newListener;
    }

    void setAccentColor(int color) {
        this.accentColor = color;
        updateAppearance();
        invalidate();
    }

    boolean isChecked() {
        return this.checked;
    }

    void setChecked(boolean value) {
        if (this.checked == value) {
            return;
        }
        this.checked = value;
        updateAppearance();
        invalidate();
    }

    void toggle() {
        setChecked(!this.checked);
        performHapticFeedback(4);
        if (this.listener != null) {
            this.listener.onCheckedChanged(this, this.checked);
        }
    }

    private void updateAppearance() {
        this.textPaint.setColor(this.checked ? this.accentColor : NativeTheme.secondary(getContext()));
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float baseline = (getHeight() / 2.0f) - ((this.textPaint.ascent() + this.textPaint.descent()) / 2.0f);
        canvas.drawText(this.checked ? "ON" : "OFF", getWidth() / 2.0f, baseline, this.textPaint);
    }

    @Override // android.view.View
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        setAlpha(isPressed() ? 0.82f : 1.0f);
    }

    @Override // android.view.View
    public boolean performClick() {
        super.performClick();
        toggle();
        return true;
    }
}
