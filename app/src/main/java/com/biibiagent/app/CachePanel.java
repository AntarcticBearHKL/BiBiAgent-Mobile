package com.biibiagent.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/* JADX INFO: cache size breakdown and safe clear actions. */
final class CachePanel {
    private static final int BG = 0xFFF3F6F5;
    private static final int CARD = 0xFFFFFFFF;
    private static final int STROKE = 0x14000000;
    private static final int ACCENT = 0xFF0F766E;
    private static final int TEXT = 0xFF1A1C1E;
    private static final int MUTED = 0xFF6B7280;

    private CachePanel() {
    }

    static void show(final Context context, final Runnable onDismiss) {
        final SideLyingDialog dialog = new SideLyingDialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(BG);
        final boolean[] busy = {false};

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 18.0f), dp(context, 18.0f), dp(context, 18.0f), dp(context, 24.0f));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(context);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(context, "缓存管理", 25.0f, TEXT);
        TextView subtitle = label(context, "视频分段 · 图片 · 播放地址", 11.0f, MUTED);
        titles.addView(title);
        titles.addView(subtitle);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView close = label(context, "×", 28.0f, MUTED);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("关闭");
        close.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                Haptics.tap(view);
                dialog.dismiss();
            }
        });
        header.addView(close, new LinearLayout.LayoutParams(dp(context, 44.0f), dp(context, 44.0f)));
        content.addView(header, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout totalCard = card(context);
        TextView totalLabel = label(context, "当前缓存", 12.0f, MUTED);
        final TextView totalValue = label(context, CacheManager.format(CacheManager.totalSize(context)), 30.0f, TEXT);
        final TextView webView = label(context, "WebView 登录数据 " + CacheManager.format(CacheManager.webViewSize(context)) + "，未计入清理", 10.0f, MUTED);
        totalCard.addView(totalLabel);
        totalCard.addView(totalValue);
        totalCard.addView(webView);
        content.addView(totalCard, cardParams(context));

        final TextView mediaValue = label(context, CacheManager.format(CacheManager.localMediaSize(context)), 13.0f, MUTED);
        final TextView glideValue = label(context, CacheManager.format(CacheManager.glideSize(context)), 13.0f, MUTED);
        final TextView playValue = label(context, CacheManager.format(CacheManager.playCacheSize(context)), 13.0f, MUTED);

        content.addView(cacheRow(context, "视频分段缓存", mediaValue, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                clear(context, busy, new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        CacheManager.clearLocalMedia(context, new Runnable() {
                            @Override // java.lang.Runnable
                            public final void run() {
                                done(context, busy, totalValue, mediaValue, glideValue, playValue);
                            }
                        });
                    }
                }, totalValue, mediaValue, glideValue, playValue);
            }
        }), cardParams(context));

        content.addView(cacheRow(context, "图片缓存", glideValue, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                clear(context, busy, new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        CacheManager.clearGlide(context, new Runnable() {
                            @Override // java.lang.Runnable
                            public final void run() {
                                done(context, busy, totalValue, mediaValue, glideValue, playValue);
                            }
                        });
                    }
                }, totalValue, mediaValue, glideValue, playValue);
            }
        }), cardParams(context));

        content.addView(cacheRow(context, "播放地址缓存", playValue, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                clear(context, busy, new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        CacheManager.clearPlayCache(context, new Runnable() {
                            @Override // java.lang.Runnable
                            public final void run() {
                                done(context, busy, totalValue, mediaValue, glideValue, playValue);
                            }
                        });
                    }
                }, totalValue, mediaValue, glideValue, playValue);
            }
        }), cardParams(context));

        TextView all = new TextView(context);
        all.setText("清理全部缓存");
        all.setTextSize(2, 14.0f);
        all.setTypeface(NativeTheme.bodyTypeface());
        all.setTextColor(0xFFFFFFFF);
        all.setGravity(Gravity.CENTER);
        all.setPadding(0, dp(context, 14.0f), 0, dp(context, 14.0f));
        GradientDrawable allBg = NativeTheme.rounded(ACCENT, dp(context, 16.0f));
        all.setBackground(allBg);
        all.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                clear(context, busy, new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        CacheManager.clearAllCaches(context, new Runnable() {
                            @Override // java.lang.Runnable
                            public final void run() {
                                done(context, busy, totalValue, mediaValue, glideValue, playValue);
                            }
                        });
                    }
                }, totalValue, mediaValue, glideValue, playValue);
            }
        });
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(-1, -2);
        allParams.topMargin = dp(context, 16.0f);
        content.addView(all, allParams);

        TextView note = label(context, "只清理可再生成的缓存，不会清除登录状态、设置和收藏。", 10.0f, MUTED);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(context, 12.0f);
        content.addView(note, noteParams);
        TextView retentionNote = label(context, "AI 对话记录保留 " + AgentRetention.TTL_LABEL
            + "，到期后会在下次空闲时自动清理", 10.0f, MUTED);
        LinearLayout.LayoutParams retentionParams = new LinearLayout.LayoutParams(-1, -2);
        retentionParams.topMargin = dp(context, 6.0f);
        content.addView(retentionNote, retentionParams);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setStatusBarColor(0);
            dialog.getWindow().setNavigationBarColor(0);
        }
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(android.content.DialogInterface dialogInterface) {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            }
        });
        dialog.show();
    }

    private static void clear(Context context, boolean[] busy, Runnable action, TextView total, TextView media, TextView glide, TextView play) {
        if (busy[0]) {
            return;
        }
        busy[0] = true;
        action.run();
    }

    private static void done(Context context, boolean[] busy, TextView total, TextView media, TextView glide, TextView play) {
        busy[0] = false;
        total.setText(CacheManager.format(CacheManager.totalSize(context)));
        media.setText(CacheManager.format(CacheManager.localMediaSize(context)));
        glide.setText(CacheManager.format(CacheManager.glideSize(context)));
        play.setText(CacheManager.format(CacheManager.playCacheSize(context)));
        Toast.makeText(context, "缓存已清理", Toast.LENGTH_SHORT).show();
    }

    private static LinearLayout cacheRow(Context context, String title, TextView value, View.OnClickListener listener) {
        LinearLayout card = card(context);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(context, title, 15.0f, TEXT));
        texts.addView(value);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView action = label(context, "清理", 12.0f, ACCENT);
        action.setPadding(dp(context, 12.0f), dp(context, 8.0f), dp(context, 4.0f), dp(context, 8.0f));
        action.setOnClickListener(listener);
        row.addView(action, new LinearLayout.LayoutParams(-2, -2));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 14.0f), dp(context, 12.0f), dp(context, 14.0f), dp(context, 12.0f));
        GradientDrawable background = NativeTheme.rounded(CARD, dp(context, 18.0f));
        background.setStroke(Math.max(1, dp(context, 0.5f)), STROKE);
        card.setBackground(background);
        return card;
    }

    private static LinearLayout.LayoutParams cardParams(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(context, 12.0f);
        return params;
    }

    private static TextView label(Context context, String value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(2, size);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setTextColor(color);
        return view;
    }

    private static int dp(Context context, float value) {
        return NativeTheme.dp(context, value);
    }
}
