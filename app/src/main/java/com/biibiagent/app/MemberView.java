package com.biibiagent.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class MemberView {
    private final LinearLayout content;
    private final Context context;
    private final Dialog dialog;
    private final BiliExtras extras;
    private final Runnable onLogin;
    private final TextView status;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean destroyed = false;

    static void show(Context context, BiliExtras extras, Runnable onLogin) {
        new MemberView(context, extras, onLogin).open();
    }

    private MemberView(Context context, BiliExtras extras, Runnable onLogin) {
        this.context = context;
        this.extras = extras;
        this.onLogin = onLogin;
        this.dialog = new SideLyingDialog(context);
        this.dialog.requestWindowFeature(1);
        this.dialog.setCanceledOnTouchOutside(true);
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        linearLayout.setBackground(NativeTheme.rounded(NativeTheme.background(context), NativeTheme.dp(context, 18.0f)));
        linearLayout.setClipChildren(true);
        linearLayout.setClipToOutline(true);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setPadding(NativeTheme.dp(context, 20.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 6.0f));
        linearLayout.addView(header, new LinearLayout.LayoutParams(-1, -2));
        TextView title = new TextView(context);
        title.setText("会员中心");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 20.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1.0f));
        ImageButton close = new ImageButton(context);
        close.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        close.setBackgroundColor(0);
        close.setColorFilter(NativeTheme.secondary(context));
        close.setOnClickListener(new View.OnClickListener() {
        final MemberView f$0 = MemberView.this; // from class: com.biibiagent.app.MemberView$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(view);
            }
        });
        header.addView(close, new LinearLayout.LayoutParams(NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f)));
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 11.0f);
        this.status.setGravity(17);
        this.status.setPadding(0, 0, 0, NativeTheme.dp(context, 20.0f));
        linearLayout.addView(this.status, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        this.content = new LinearLayout(context);
        this.content.setOrientation(1);
        this.content.setPadding(NativeTheme.dp(context, 20.0f), 0, NativeTheme.dp(context, 20.0f), NativeTheme.dp(context, 24.0f));
        scroll.addView(this.content, new FrameLayout.LayoutParams(-1, -2));
        linearLayout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.dialog.setContentView(linearLayout);
        Window window = this.dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            int width = context.getResources().getDisplayMetrics().widthPixels - NativeTheme.dp(context, 36.0f);
            int height = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.82f);
            window.setLayout(width, height);
            window.setGravity(17);
        }
        this.dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
        final MemberView f$0 = MemberView.this; // from class: com.biibiagent.app.MemberView$$ExternalSyntheticLambda3
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(DialogInterface dialogInterface) {
                this.f$0.lambda$new$1(dialogInterface);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        final MemberView f$0 = MemberView.this;
        dismiss();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(DialogInterface d) {
        final MemberView f$0 = MemberView.this;
        destroy();
    }

    private void open() {
        this.dialog.show();
        load();
    }

    private void load() {
        this.status.setText("正在加载会员信息…");
        this.status.setVisibility(0);
        this.content.removeAllViews();
        this.pool.execute(new Runnable() {
        final MemberView f$0 = MemberView.this; // from class: com.biibiagent.app.MemberView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$4();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4() {
        final JSONObject result = this.extras.memberCenter();
        this.main.post(new Runnable() {
        final MemberView f$0 = MemberView.this; // from class: com.biibiagent.app.MemberView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$3(result);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$3(JSONObject result) {
        if (this.destroyed) {
            return;
        }
        if (result == null || !result.optBoolean("ok", false)) {
            String message = result != null ? result.optString("error", "会员信息不可用") : "会员信息不可用";
            this.status.setText(message);
            this.status.setVisibility(0);
            if (message.contains("登录")) {
                TextView login = new TextView(this.context);
                login.setText("扫码登录");
                login.setTextColor(-1);
                login.setTextSize(2, 14.0f);
                login.setTypeface(NativeTheme.titleTypeface());
                login.setGravity(17);
                login.setBackground(NativeTheme.rounded(-41867, NativeTheme.dp(this.context, 18.0f)));
                login.setOnClickListener(new View.OnClickListener() {
        final MemberView f$0 = MemberView.this; // from class: com.biibiagent.app.MemberView$$ExternalSyntheticLambda4
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        this.f$0.lambda$load$2(view);
                    }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, NativeTheme.dp(this.context, 48.0f));
                params.topMargin = NativeTheme.dp(this.context, 16.0f);
                this.content.addView(login, params);
                return;
            }
            return;
        }
        this.status.setVisibility(8);
        render(result);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$2(View v) {
        dismiss();
        if (this.onLogin != null) {
            this.onLogin.run();
        }
    }

    private void render(JSONObject data) {
        int i;
        boolean vip = data.optBoolean("vip", false);
        long due = data.optLong("vipDue", 0L);
        int vipType = data.optInt("vipType", 0);
        LinearLayout card = new LinearLayout(this.context);
        card.setOrientation(1);
        card.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 16.0f));
        card.setBackground(NativeTheme.glassPanel(this.context, NativeTheme.dp(this.context, 18.0f)));
        this.content.addView(card, new LinearLayout.LayoutParams(-1, -2));
        TextView vipTitle = new TextView(this.context);
        String type = "大会员";
        vipTitle.setText(vip ? "大会员" : "普通用户");
        vipTitle.setTextColor(vip ? -24765 : NativeTheme.foreground(this.context));
        vipTitle.setTextSize(2, 18.0f);
        vipTitle.setTypeface(NativeTheme.titleTypeface());
        card.addView(vipTitle);
        TextView vipMeta = new TextView(this.context);
        if (vip) {
            if (vipType == 2) {
                type = "年度大会员";
            } else if (vipType == 1) {
                type = "月度大会员";
            }
            vipMeta.setText(type + " · 有效期至 " + formatDate(due));
        } else {
            vipMeta.setText("完成每日任务可积累经验，开通大会员享高清画质。");
        }
        vipMeta.setTextColor(NativeTheme.secondary(this.context));
        vipMeta.setTextSize(2, 11.0f);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-2, -2);
        metaParams.topMargin = NativeTheme.dp(this.context, 4.0f);
        card.addView(vipMeta, metaParams);
        JSONArray tasks = data.optJSONArray("tasks");
        if (tasks != null && tasks.length() > 0) {
            addSection("每日经验");
            LinearLayout linearLayoutCardColumn = cardColumn();
            int i2 = 0;
            while (true) {
                boolean vip2 = vip;
                if (i2 >= tasks.length()) {
                    break;
                }
                JSONObject task = tasks.optJSONObject(i2);
                if (task != null) {
                    LinearLayout row = new LinearLayout(this.context);
                    row.setOrientation(0);
                    row.setGravity(16);
                    TextView label = new TextView(this.context);
                    label.setText(task.optString("label", ""));
                    label.setTextColor(NativeTheme.foreground(this.context));
                    label.setTextSize(2, 13.0f);
                    row.addView(label, new LinearLayout.LayoutParams(0, -2, 1.0f));
                    TextView detail = new TextView(this.context);
                    String text = task.optString("detail", "");
                    if (text.isEmpty()) {
                        text = "+" + task.optInt("reward", 0) + " 经验";
                    }
                    detail.setText(text);
                    detail.setTextColor(NativeTheme.secondary(this.context));
                    detail.setTextSize(2, 11.0f);
                    detail.setTypeface(NativeTheme.bodyTypeface());
                    row.addView(detail);
                    ImageView check = new ImageView(this.context);
                    if (task.optBoolean("done", false)) {
                        i = android.R.drawable.checkbox_on_background;
                    } else {
                        i = android.R.drawable.checkbox_off_background;
                    }
                    check.setImageResource(i);
                    LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 20.0f), NativeTheme.dp(this.context, 20.0f));
                    checkParams.leftMargin = NativeTheme.dp(this.context, 10.0f);
                    row.addView(check, checkParams);
                    linearLayoutCardColumn.addView(row, rowParams());
                }
                i2++;
                vip = vip2;
                due = due;
                vipType = vipType;
                card = card;
                tasks = tasks;
                vipTitle = vipTitle;
            }
            this.content.addView(linearLayoutCardColumn, cardParams());
        }
        JSONArray log = data.optJSONArray("log");
        if (log != null && log.length() > 0) {
            addSection("最近经验");
            LinearLayout linearLayoutCardColumn2 = cardColumn();
            int i3 = 0;
            while (i3 < log.length()) {
                JSONObject entry = log.optJSONObject(i3);
                if (entry != null) {
                    LinearLayout row2 = new LinearLayout(this.context);
                    row2.setOrientation(0);
                    row2.setGravity(16);
                    TextView delta = new TextView(this.context);
                    int value = entry.optInt("delta", 0);
                    delta.setText((value > 0 ? "+" : "") + value + " 经验");
                    delta.setTextColor(value >= 0 ? -11751600 : NativeTheme.secondary(this.context));
                    delta.setTextSize(2, 11.0f);
                    delta.setTypeface(NativeTheme.numberTypeface());
                    row2.addView(delta, new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 74.0f), -2));
                    TextView reason = new TextView(this.context);
                    reason.setText(entry.optString("reason", ""));
                    reason.setTextColor(NativeTheme.foreground(this.context));
                    reason.setTextSize(2, 11.0f);
                    reason.setSingleLine(true);
                    reason.setEllipsize(TextUtils.TruncateAt.END);
                    row2.addView(reason, new LinearLayout.LayoutParams(0, -2, 1.0f));
                    TextView time = new TextView(this.context);
                    time.setText(entry.optString("time", ""));
                    time.setTextColor(NativeTheme.tertiary(this.context));
                    time.setTextSize(2, 11.0f);
                    time.setTypeface(NativeTheme.numberTypeface());
                    row2.addView(time);
                    linearLayoutCardColumn2.addView(row2, rowParams());
                }
                i3++;
                log = log;
            }
            this.content.addView(linearLayoutCardColumn2, cardParams());
        }
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = NativeTheme.dp(this.context, 8.0f);
        return params;
    }

    private LinearLayout cardColumn() {
        LinearLayout card = new LinearLayout(this.context);
        card.setOrientation(1);
        card.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 14.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 14.0f));
        card.setBackground(NativeTheme.glassPanel(this.context, NativeTheme.dp(this.context, 18.0f)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = NativeTheme.dp(this.context, 8.0f);
        card.setLayoutParams(params);
        return card;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = NativeTheme.dp(this.context, 10.0f);
        return params;
    }

    private void addSection(String text) {
        TextView label = new TextView(this.context);
        label.setText(text);
        label.setTextColor(NativeTheme.foreground(this.context));
        label.setTextSize(2, 14.0f);
        label.setTypeface(NativeTheme.titleTypeface());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = NativeTheme.dp(this.context, 20.0f);
        this.content.addView(label, params);
    }

    private String formatDate(long raw) {
        if (raw <= 0) {
            return "—";
        }
        long seconds = raw > 20000000000L ? raw / 1000 : raw;
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(1000 * seconds));
    }

    private void dismiss() {
        if (this.dialog.isShowing()) {
            this.dialog.dismiss();
        }
        destroy();
    }

    private void destroy() {
        if (this.destroyed) {
            return;
        }
        this.destroyed = true;
        this.main.removeCallbacksAndMessages(null);
        this.pool.shutdownNow();
    }
}
