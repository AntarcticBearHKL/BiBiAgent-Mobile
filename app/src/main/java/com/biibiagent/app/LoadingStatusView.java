package com.biibiagent.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.Locale;

/* JADX INFO: background-less playback load status. */
final class LoadingStatusView extends LinearLayout {
    static final int STEP_RESOLVE = 1;
    static final int STEP_PREPARE = 2;
    static final int STEP_CONNECT = 3;
    static final int STEP_NETWORK = 4;
    static final int STEP_START = 5;
    private static final int STEP_DONE = 0;
    private final TextView detail;
    private VideoEngine engine;
    private int forcedStep;
    private final Handler main;
    private final TextView primary;
    private boolean showing;
    private final ProgressBar spinner;
    private final Runnable ticker;

    LoadingStatusView(Context context) {
        super(context);
        this.main = new Handler(Looper.getMainLooper());
        this.forcedStep = 0;
        this.showing = false;
        this.ticker = new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (!LoadingStatusView.this.showing) {
                    return;
                }
                LoadingStatusView.this.updateNow();
                LoadingStatusView.this.main.postDelayed(this, 250L);
            }
        };
        setOrientation(1);
        setGravity(17);
        setPadding(NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 6.0f));
        setBackground(null);
        setClickable(false);
        setFocusable(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(0);
        row.setGravity(16);
        this.spinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        this.spinner.setIndeterminateTintList(ColorStateList.valueOf(-1));
        row.addView(this.spinner, new LinearLayout.LayoutParams(NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 18.0f)));
        this.primary = new TextView(context);
        this.primary.setTextColor(-1);
        this.primary.setTextSize(2, 12.0f);
        this.primary.setTypeface(NativeTheme.boldTypeface());
        this.primary.setGravity(17);
        this.primary.setMaxLines(1);
        this.primary.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1073741824);
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(-2, -2);
        primaryParams.leftMargin = NativeTheme.dp(context, 8.0f);
        row.addView(this.primary, primaryParams);
        addView(row, new LinearLayout.LayoutParams(-2, -2));
        this.detail = new TextView(context);
        this.detail.setTextColor(-855638017);
        this.detail.setTextSize(2, 10.5f);
        this.detail.setTypeface(NativeTheme.bodyTypeface());
        this.detail.setGravity(17);
        this.detail.setMaxLines(2);
        this.detail.setMaxWidth(NativeTheme.dp(context, 340.0f));
        this.detail.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1073741824);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-2, -2);
        detailParams.topMargin = NativeTheme.dp(context, 3.0f);
        addView(this.detail, detailParams);
        this.detail.setVisibility(8);
        setVisibility(8);
    }

    void bind(VideoEngine value) {
        this.engine = value;
        this.forcedStep = 0;
        if (this.showing) {
            updateNow();
        }
    }

    void showStep(int step) {
        this.forcedStep = step;
        if (step == STEP_RESOLVE) {
            this.engine = null;
        }
        show();
    }

    void show() {
        if (!this.showing) {
            this.showing = true;
            setVisibility(0);
            this.main.removeCallbacks(this.ticker);
            this.main.post(this.ticker);
        }
        updateNow();
    }

    void hide() {
        this.showing = false;
        this.main.removeCallbacks(this.ticker);
        setVisibility(8);
        this.detail.setVisibility(8);
    }

    boolean isShowing() {
        return this.showing;
    }

    private void updateNow() {
        if (!this.showing) {
            return;
        }
        MediaProxy proxy = MediaProxy.get(getContext());
        MediaProxy.NetworkSnapshot snapshot = this.engine == null ? proxy.snapshot() : proxy.snapshot(this.engine.currentVideoUrl(), this.engine.currentAudioUrl());
        int state = this.engine == null ? 1 : this.engine.player().getPlaybackState();
        boolean firstFrame = this.engine != null && this.engine.hasRenderedFirstFrame();
        int step;
        if (this.forcedStep == STEP_RESOLVE && !snapshot.active) {
            step = STEP_RESOLVE;
        } else if (firstFrame && state != 2) {
            hide();
            return;
        } else if (snapshot.active) {
            if (state == 3 && !firstFrame) {
                step = STEP_START;
            } else if (snapshot.bytesSinceStart <= 0L && snapshot.threads > 0) {
                step = STEP_CONNECT;
            } else {
                step = STEP_NETWORK;
            }
        } else if (state == 2) {
            step = STEP_CONNECT;
        } else if (state == 3) {
            step = STEP_START;
        } else if (this.forcedStep > 0) {
            step = this.forcedStep;
        } else {
            step = STEP_PREPARE;
        }
        if (step == STEP_DONE) {
            hide();
            return;
        }
        this.primary.setText(stageText(step, snapshot));
        String extra = (step == STEP_CONNECT || step == STEP_NETWORK) ? detailText(snapshot) : "";
        this.detail.setText(extra);
        this.detail.setVisibility(extra.isEmpty() ? 8 : 0);
    }

    static String stageText(int step, MediaProxy.NetworkSnapshot snapshot) {
        String text;
        if (step == STEP_RESOLVE) {
            text = "1/5 获取播放地址";
        } else if (step == STEP_PREPARE) {
            text = "2/5 准备播放缓存";
        } else if (step == STEP_CONNECT) {
            text = "3/5 连接 CDN";
        } else if (step == STEP_NETWORK) {
            text = "4/5 网络加载";
        } else if (step == STEP_START) {
            text = "5/5 起播";
        } else {
            text = "";
        }
        if (step == STEP_NETWORK && snapshot != null) {
            String quality = snapshot.qualityLabel;
            if (quality.isEmpty() && snapshot.width > 0 && snapshot.height > 0) {
                quality = snapshot.width + "×" + snapshot.height;
            }
            if (!quality.isEmpty()) {
                text = text + " · " + quality;
            }
        }
        return text;
    }

    static String detailText(MediaProxy.NetworkSnapshot snapshot) {
        if (snapshot == null) {
            return "";
        }
        return "码率 " + formatBitrate(snapshot.requiredBitrateBps) + " · 速度 " + formatSpeed(snapshot.speedBps) + " · " + snapshot.threads + " 线程";
    }

    static String formatBitrate(long bps) {
        if (bps <= 0L) {
            return "--";
        }
        if (bps >= 1000000L) {
            return String.format(Locale.US, "%.1f Mbps", bps / 1000000.0d);
        }
        if (bps >= 1000L) {
            return String.format(Locale.US, "%.0f kbps", bps / 1000.0d);
        }
        return bps + " bps";
    }

    static String formatSpeed(long bytesPerSecond) {
        long bps = Math.max(0L, bytesPerSecond) * 8L;
        if (bps >= 1000000L) {
            return String.format(Locale.US, "%.1f Mbps", bps / 1000000.0d);
        }
        if (bps >= 1000L) {
            return String.format(Locale.US, "%.0f kbps", bps / 1000.0d);
        }
        return bps + " bps";
    }
}
