package com.biibiagent.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import androidx.core.view.ViewCompat;

/* JADX INFO: loaded from: classes3.dex */
final class LiveVideoBackdropView extends View implements FrostedGlyphView.FrameSource {
    private static final float BLUR_RADIUS_DP = 64.0f;
    private static final int DIM = 855638016;
    private long frameIntervalMs = 33;
    private static final float CAPTURE_HEIGHT = 240.0f;
    private static final float CAPTURE_MAX_WIDTH = 640.0f;
    private boolean captureEnabled;
    private boolean copyPending;
    private final Paint dimPaint;
    private Bitmap frame;
    private boolean frameFresh;
    private final Choreographer.FrameCallback frameCallback;
    private long lastCaptureAt;
    private long copyStartedAt;
    private final Handler main;
    private boolean opaqueFallback;
    private Runnable onFrameReady;
    private boolean frameReadyNotified;
    private final Paint paint;
    private final Rect drawSrcRect = new Rect();
    private final Rect drawDstRect = new Rect();
    private View sourceView;
    private SurfaceView surfaceView;
    private TextureView textureView;

    LiveVideoBackdropView(Context context) {
        super(context);
        this.paint = new Paint(3);
        this.dimPaint = new Paint();
        this.main = new Handler(Looper.getMainLooper());
        this.captureEnabled = true;
        this.frameCallback = new Choreographer.FrameCallback() {
        final LiveVideoBackdropView f$0 = LiveVideoBackdropView.this; // from class: com.biibiagent.app.LiveVideoBackdropView.1
            @Override // android.view.Choreographer.FrameCallback
            public void doFrame(long frameTimeNanos) {
                if (!LiveVideoBackdropView.this.isAttachedToWindow() || !LiveVideoBackdropView.this.captureEnabled) {
                    return;
                }
                long now = frameTimeNanos / 1000000;
                if (now - LiveVideoBackdropView.this.lastCaptureAt >= LiveVideoBackdropView.this.frameIntervalMs) {
                    LiveVideoBackdropView.this.lastCaptureAt = now;
                    LiveVideoBackdropView.this.capture();
                }
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        setWillNotDraw(false);
        this.dimPaint.setColor(DIM);
    }

    void setOpaqueFallback(boolean value) {
        this.opaqueFallback = value;
        invalidate();
    }

    void setDim(int color) {
        this.dimPaint.setColor(color);
        invalidate();
    }

    void setFrameIntervalMs(long value) {
        this.frameIntervalMs = Math.max(16L, value);
    }

    void setOnFrameReady(Runnable value) {
        this.onFrameReady = value;
    }

    void setCaptureEnabled(boolean enabled) {
        if (this.captureEnabled == enabled) {
            return;
        }
        this.captureEnabled = enabled;
        Choreographer.getInstance().removeFrameCallback(this.frameCallback);
        if (enabled && isAttachedToWindow()) {
            this.lastCaptureAt = 0L;
            Choreographer.getInstance().postFrameCallback(this.frameCallback);
        } else if (!enabled) {
            this.copyPending = false;
        }
        invalidate();
    }

    void setSourceView(View view) {
        this.sourceView = view;
        this.surfaceView = null;
        this.textureView = findTexture(view);
        this.frameReadyNotified = false;
        this.frameFresh = false;
        this.copyPending = false;
        invalidate();
    }

    void clearFrame() {
        this.frame = null;
        this.frameFresh = false;
        this.frameReadyNotified = false;
        this.copyPending = false;
        invalidate();
    }

    void restartCapture() {
        this.surfaceView = null;
        this.textureView = null;
        this.copyPending = false;
        this.copyStartedAt = 0L;
        this.lastCaptureAt = 0L;
        Choreographer.getInstance().removeFrameCallback(this.frameCallback);
        if (this.captureEnabled && isAttachedToWindow()) {
            Choreographer.getInstance().postFrameCallback(this.frameCallback);
        }
        invalidate();
    }

    @Override // com.biibiagent.app.FrostedGlyphView.FrameSource
    public Bitmap frame() {
        if (this.frame == null || this.frame.isRecycled()) {
            return null;
        }
        return this.frame;
    }

    @Override // android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Build.VERSION.SDK_INT >= 31) {
            float radius = getResources().getDisplayMetrics().density * BLUR_RADIUS_DP;
            setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
        this.lastCaptureAt = 0L;
        if (this.captureEnabled) {
            Choreographer.getInstance().postFrameCallback(this.frameCallback);
        }
    }

    @Override // android.view.View
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Choreographer.getInstance().removeFrameCallback(this.frameCallback);
        this.copyPending = false;
        this.surfaceView = null;
        this.textureView = null;
        if (this.frame != null && !this.frame.isRecycled()) {
        }
        this.frame = null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void capture() {
        if (!this.captureEnabled || !isShown() || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        if (this.copyPending && System.currentTimeMillis() - this.copyStartedAt > 500L) {
            this.copyPending = false;
        }
        TextureView tv = this.textureView;
        if (tv == null) {
            tv = findTexture(this.sourceView);
            this.textureView = tv;
        }
        if (tv != null) {
            if (!tv.isAvailable() || !tv.isShown()) {
                return;
            }
            int tw = tv.getWidth();
            int th = tv.getHeight();
            if (tw <= 1 || th <= 1) {
                return;
            }
            float textureScale = CAPTURE_HEIGHT / th;
            if (tw * textureScale > CAPTURE_MAX_WIDTH) {
                textureScale = CAPTURE_MAX_WIDTH / tw;
            }
            int targetWidth = Math.max(32, Math.round(tw * textureScale));
            int targetHeight = Math.max(32, Math.round(th * textureScale));
            if (this.frame == null || this.frame.getWidth() != targetWidth || this.frame.getHeight() != targetHeight) {
                this.frame = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
            }
            try {
                if (tv.getBitmap(this.frame) != null) {
                    this.frameFresh = true;
                    invalidate();
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        if (this.surfaceView == null || !this.surfaceView.isShown() || this.surfaceView.getHolder().getSurface() == null || !this.surfaceView.getHolder().getSurface().isValid()) {
            this.surfaceView = findSurface(this.sourceView);
        }
        if (this.surfaceView == null || this.copyPending) {
            return;
        }
        int width = this.surfaceView.getWidth();
        int height = this.surfaceView.getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }
        float scale = CAPTURE_HEIGHT / height;
        if (width * scale > CAPTURE_MAX_WIDTH) {
            scale = CAPTURE_MAX_WIDTH / width;
        }
        int targetWidth = Math.max(32, Math.round(width * scale));
        int targetHeight = Math.max(32, Math.round(height * scale));
        if (this.frame == null || this.frame.getWidth() != targetWidth || this.frame.getHeight() != targetHeight) {
            if (this.frame != null) {
            }
            this.frame = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
        }
        this.copyPending = true;
        this.copyStartedAt = System.currentTimeMillis();
        try {
            Rect src = new Rect(0, 0, width, height);
            PixelCopy.request(this.surfaceView, src, this.frame, new PixelCopy.OnPixelCopyFinishedListener() {
        final LiveVideoBackdropView f$0 = LiveVideoBackdropView.this; // from class: com.biibiagent.app.LiveVideoBackdropView$$ExternalSyntheticLambda0
                @Override // android.view.PixelCopy.OnPixelCopyFinishedListener
                public final void onPixelCopyFinished(int i) {
                    this.f$0.lambda$capture$0(i);
                }
            }, this.main);
        } catch (Throwable th) {
            this.copyPending = false;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$capture$0(int result) {
        this.copyPending = false;
        if (result == 0) {
            this.frameFresh = true;
            invalidate();
        }
    }

    private TextureView findTexture(View root) {
        if (root == null) {
            return null;
        }
        if (root instanceof TextureView) {
            return (TextureView) root;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextureView child = findTexture(group.getChildAt(i));
            if (child != null) {
                return child;
            }
        }
        return null;
    }

    private SurfaceView findSurface(View root) {
        if (root == null || !root.isShown()) {
            return null;
        }
        SurfaceView found = null;
        if (root instanceof SurfaceView) {
            SurfaceView candidate = (SurfaceView) root;
            if (!candidate.isShown() || candidate.getHolder().getSurface() == null || !candidate.getHolder().getSurface().isValid()) {
                return null;
            }
            return candidate;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            SurfaceView child = findSurface(group.getChildAt(i));
            if (child != null) {
                found = child;
            }
        }
        return found;
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        Bitmap bitmap = this.frame;
        if (bitmap == null || bitmap.isRecycled()) {
            if (this.opaqueFallback) {
                canvas.drawColor(ViewCompat.MEASURED_STATE_MASK);
                return;
            }
            return;
        }

        Rect src = this.drawSrcRect;
        src.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        if (!this.frameReadyNotified && this.frameFresh && bitmap.getWidth() > 0 && bitmap.getHeight() > 0) {
            int alpha = bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2) >>> 24;
            if (alpha > 0) {
                this.frameReadyNotified = true;
                if (this.onFrameReady != null) {
                    post(this.onFrameReady);
                }
            }
        }
        this.drawDstRect.set(0, 0, width, height);
        canvas.drawBitmap(bitmap, src, this.drawDstRect, this.paint);
        canvas.drawRect(0.0f, 0.0f, width, height, this.dimPaint);
    }
}
