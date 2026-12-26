package com.biibiagent.app;

import android.animation.TimeInterpolator;
import android.view.animation.DecelerateInterpolator;

/** Shared motion curve and timing for every bottom drawer slide-up transition. */
final class DrawerMotion {
    static final long OPEN_MS = 320L;
    static final long CLOSE_MS = 270L;
    static final long SETTLE_MS = 220L;

    private DrawerMotion() {
    }

    static TimeInterpolator easeOut() {
        return new DecelerateInterpolator(1.8f);
    }

    static long durationFor(boolean opening, float distanceFraction) {
        float clamped = Math.max(0f, Math.min(1f, distanceFraction));
        long base = opening ? OPEN_MS : CLOSE_MS;
        return Math.max(160L, Math.round(base * (0.65f + 0.35f * clamped)));
    }

    static long settleDuration(float remainingFraction) {
        float clamped = Math.max(0f, Math.min(1f, remainingFraction));
        return Math.max(140L, Math.round(SETTLE_MS * (0.55f + 0.45f * clamped)));
    }
}
