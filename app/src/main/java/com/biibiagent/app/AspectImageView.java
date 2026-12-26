package com.biibiagent.app;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;

/* JADX INFO: loaded from: classes3.dex */
final class AspectImageView extends ImageView {
    private float ratio;

    AspectImageView(Context context) {
        super(context);
        this.ratio = 1.0f;
    }

    AspectImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.ratio = 1.0f;
    }

    void setAspect(float value) {
        this.ratio = value > 0.0f ? value : 1.0f;
        requestLayout();
    }

    @Override // android.widget.ImageView, android.view.View
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = View.MeasureSpec.getSize(widthSpec);
        if (View.MeasureSpec.getMode(widthSpec) == 0) {
            super.onMeasure(widthSpec, heightSpec);
        } else {
            int height = Math.max(1, Math.round(width * this.ratio));
            setMeasuredDimension(width, height);
        }
    }
}
