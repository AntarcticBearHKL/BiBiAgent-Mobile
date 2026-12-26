package com.biibiagent.app;

import android.content.Context;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/* JADX INFO: loaded from: classes3.dex */
final class CoinStateView extends FrameLayout {
    private final ImageView backCoin;
    private int coins;
    private final ImageView frontCoin;
    private int neutralColor = -1;
    private int side;

    CoinStateView(Context context) {
        this(context, true);
    }

    CoinStateView(Context context, boolean outlined) {
        super(context);
        this.coins = 0;
        setClipChildren(false);
        setClipToPadding(false);
        this.side = NativeTheme.dp(context, 18.0f);
        this.backCoin = outlined ? new OutlinedIconView(context) : new ImageView(context);
        this.frontCoin = outlined ? new OutlinedIconView(context) : new ImageView(context);
        float density = context.getResources().getDisplayMetrics().density;
        ImageView[] imageViewArr = {this.backCoin, this.frontCoin};
        for (int i = 0; i < 2; i++) {
            ImageView coin = imageViewArr[i];
            coin.setImageResource(R.drawable.ic_coin);
            coin.setScaleType(ImageView.ScaleType.FIT_CENTER);
            coin.setCameraDistance(8000.0f * density);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(this.side, this.side);
            params.gravity = 17;
            addView(coin, params);
        }
        this.backCoin.setAlpha(0.0f);
        this.backCoin.setVisibility(4);
        this.frontCoin.setScaleX(1.2f);
        this.frontCoin.setScaleY(1.2f);
        updateTint(false);
    }

    void setNeutralColor(int color) {
        if (this.neutralColor == color) {
            return;
        }
        this.neutralColor = color;
        updateTint(this.coins > 0);
    }

    void setIconSizeDp(float value) {
        int next = Math.max(1, NativeTheme.dp(getContext(), value));
        if (next == this.side) {
            return;
        }
        this.side = next;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
            params.width = next;
            params.height = next;
            child.setLayoutParams(params);
        }
    }

    void setCoins(int value, boolean animated) {        int next = Math.max(0, Math.min(2, value));
        if (next == this.coins) {
            return;
        }
        int previous = this.coins;
        this.coins = next;
        float frontScale = next >= 2 ? 1.0f : 1.2f;
        float frontX = next >= 2 ? NativeTheme.dp(getContext(), 2.5f) : 0.0f;
        float frontY = next >= 2 ? NativeTheme.dp(getContext(), 2.5f) : 0.0f;
        float backX = -NativeTheme.dp(getContext(), 3.5f);
        float backY = -NativeTheme.dp(getContext(), 3.5f);
        if (!animated || next <= previous) {
            snap(next, frontX, frontY, frontScale, backX, backY);
            return;
        }
        if (next == 1 && previous == 0) {
            this.frontCoin.animate().cancel();
            this.frontCoin.setRotationX(0.0f);
            this.frontCoin.animate().rotationX(90.0f).setDuration(150L).withEndAction(new Runnable() {
        final CoinStateView f$0 = CoinStateView.this; // from class: com.biibiagent.app.CoinStateView$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$setCoins$0();
                }
            }).start();
            return;
        }
        if (next == 2 && previous == 1) {
            this.backCoin.animate().cancel();
            this.frontCoin.animate().cancel();
            this.frontCoin.setRotationX(0.0f);
            this.backCoin.setVisibility(0);
            this.backCoin.setAlpha(0.0f);
            this.backCoin.setTranslationX(0.0f);
            this.backCoin.setTranslationY(0.0f);
            this.backCoin.setScaleX(0.68f);
            this.backCoin.setScaleY(0.68f);
            updateTint(true);
            OvershootInterpolator spring = new OvershootInterpolator(0.9f);
            this.backCoin.animate().alpha(1.0f).translationX(backX).translationY(backY).scaleX(1.0f).scaleY(1.0f).setDuration(440L).setInterpolator(spring).start();
            this.frontCoin.animate().translationX(frontX).translationY(frontY).scaleX(frontScale).scaleY(frontScale).setDuration(440L).setInterpolator(spring).start();
            return;
        }
        snap(next, frontX, frontY, frontScale, backX, backY);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$setCoins$0() {
        updateTint(true);
        this.frontCoin.setRotationX(-90.0f);
        this.frontCoin.animate().rotationX(0.0f).setDuration(150L).start();
    }

    private void snap(int count, float frontX, float frontY, float frontScale, float backX, float backY) {
        this.backCoin.animate().cancel();
        this.frontCoin.animate().cancel();
        this.frontCoin.setRotationX(0.0f);
        this.backCoin.setVisibility(count >= 2 ? 0 : 4);
        this.backCoin.setAlpha(count >= 2 ? 1.0f : 0.0f);
        this.backCoin.setTranslationX(backX);
        this.backCoin.setTranslationY(backY);
        this.backCoin.setScaleX(count >= 2 ? 1.0f : 0.68f);
        this.backCoin.setScaleY(count < 2 ? 0.68f : 1.0f);
        this.frontCoin.setTranslationX(frontX);
        this.frontCoin.setTranslationY(frontY);
        this.frontCoin.setScaleX(frontScale);
        this.frontCoin.setScaleY(frontScale);
        updateTint(count > 0);
    }

    private void updateTint(boolean gold) {
        int front = gold ? ActionMotion.ACTIVE_GOLD : this.neutralColor;
        int back = gold ? 0xFFFF8F00 : this.neutralColor;
        this.backCoin.setColorFilter(back);
        this.frontCoin.setColorFilter(front);
    }
}
