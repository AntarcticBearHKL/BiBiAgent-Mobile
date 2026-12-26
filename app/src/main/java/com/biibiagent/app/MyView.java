package com.biibiagent.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class MyView extends FrameLayout {
    private final TextView accountAction;
    private final BiliApi api;
    private final ImageView avatar;
    private final Context context;
    private final CookieStore cookies;
    private final BiliExtras extras;
    private final Host host;
    private boolean loggedIn;
    private final Handler main;
    private final TextView meta;
    private long mid;
    private final TextView name;
    private final ExecutorService pool;
    private View tourFirstRow;
    private View tourAccountBar;
    private boolean vip;

    interface Host {
        void closeMy();

        void openFish();

        void openModule(ModuleView.Type type, long j, String str);

        void openSettings();

        void logout();
    }

    MyView(final Context context, final BiliApi api, BiliExtras extras, CookieStore cookies, final Host host) {
        super(context);
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.avatar = new ImageView(getContext());
        this.name = new TextView(getContext());
        this.meta = new TextView(getContext());
        this.accountAction = new TextView(getContext());
        this.loggedIn = false;
        this.vip = false;
        this.mid = 0L;
        this.context = context;
        this.api = api;
        this.extras = extras;
        this.cookies = cookies;
        this.host = host;
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        addView(linearLayout, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setPadding(NativeTheme.dp(context, 10.0f), statusBar() + NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 16.0f), 0);
        linearLayout.addView(header, new LinearLayout.LayoutParams(-1, -2));
        ImageButton back = new ImageButton(context);
        back.setImageResource(R.drawable.ic_back);
        back.setBackgroundColor(0);
        back.setColorFilter(NativeTheme.foreground(context));
        back.setOnClickListener(new View.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda13
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                host.closeMy();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(NativeTheme.dp(context, 44.0f), NativeTheme.dp(context, 44.0f)));
        TextView title = new TextView(context);
        title.setText("用户");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 20.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        titleParams.leftMargin = NativeTheme.dp(context, 4.0f);
        header.addView(title, titleParams);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        linearLayout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(1);
        list.setPadding(NativeTheme.dp(context, 18.0f), 0, NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 8.0f));
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        addRow(list, "主页模块", "自定义首页内容", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda14
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showHomeModules();
            }
        });
        Objects.requireNonNull(host);
        addRow(list, "播放", "画质 / 硬解 / 默认", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda15
            @Override // java.lang.Runnable
            public final void run() {
                host.openSettings();
            }
        });
        addRow(list, "弹幕", "显示 / 字号 / 速度 / 屏蔽", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda16
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.showDanmakuSettings();
            }
        });
        Objects.requireNonNull(host);
        addRow(list, "外观", "主题 / 透明度 / 模糊", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda15
            @Override // java.lang.Runnable
            public final void run() {
                host.openSettings();
            }
        });
        addRow(list, "屏蔽", "关键词 / 正则 / 用户", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$1();
            }
        });
        addRow(list, "智能云屏蔽", "等级 / 同步", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$2();
            }
        });
        addRow(list, "优化", "预加载 / 性能", new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$3();
            }
        });
        this.tourFirstRow = list.getChildAt(0);
        View accountLine = new View(context);
        accountLine.setBackgroundColor(NativeTheme.hairline(context));
        linearLayout.addView(accountLine, new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f))));
        LinearLayout linearLayout2 = new LinearLayout(context);
        this.tourAccountBar = linearLayout2;
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setPadding(NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 18.0f), bottomInset() + NativeTheme.dp(context, 108.0f));
        linearLayout2.setBackgroundColor(NativeTheme.background(context));
        linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(-1, -2));
        this.avatar.setBackground(NativeTheme.circle(-15461356));
        this.avatar.setClipToOutline(true);
        linearLayout2.addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 50.0f), NativeTheme.dp(context, 50.0f)));
        LinearLayout names = new LinearLayout(context);
        names.setOrientation(1);
        LinearLayout.LayoutParams namesParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        namesParams.leftMargin = NativeTheme.dp(context, 12.0f);
        linearLayout2.addView(names, namesParams);
        this.name.setTextColor(NativeTheme.foreground(context));
        this.name.setTextSize(2, 16.0f);
        this.name.setTypeface(NativeTheme.boldTypeface());
        names.addView(this.name);
        this.meta.setTextColor(NativeTheme.secondary(context));
        this.meta.setTextSize(2, 11.0f);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-2, -2);
        metaParams.topMargin = NativeTheme.dp(context, 3.0f);
        names.addView(this.meta, metaParams);
        this.accountAction.setTextColor(NativeTheme.navBlue(context));
        this.accountAction.setTextSize(2, 11.0f);
        this.accountAction.setTypeface(NativeTheme.boldTypeface());
        this.accountAction.setGravity(17);
        this.accountAction.setMinHeight(NativeTheme.dp(context, 34.0f));
        this.accountAction.setPadding(NativeTheme.dp(context, 15.0f), 0, NativeTheme.dp(context, 15.0f), 0);
        GradientDrawable actionBg = NativeTheme.rounded(0, NativeTheme.dp(context, 18.0f));
        actionBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), NativeTheme.hairline(context));
        this.accountAction.setBackground(actionBg);
        this.accountAction.setOnClickListener(new View.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$4(context, api, view);
            }
        });
        linearLayout2.addView(this.accountAction);
        loadAccount();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1() {
        final MyView f$0 = MyView.this;
        showInfo("屏蔽", "关键词、正则和用户屏蔽保存在本机；与网页端使用同一套规则。");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$2() {
        final MyView f$0 = MyView.this;
        showInfo("智能云屏蔽", "云屏蔽等级跟随 B 站账号；当前使用默认等级。");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$3() {
        final MyView f$0 = MyView.this;
        showInfo("优化", "预加载下一段推荐并保留最近两段内容；可在播放设置中调整清晰度。");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$4(Context context, BiliApi api, View v) {
        final MyView f$0 = MyView.this;
        if (this.loggedIn) {
            showAccount();
        } else {
            LoginDialog.show(context, api, new MyView$$ExternalSyntheticLambda9(this));
        }
    }

    private void addRow(LinearLayout linearLayout, String label, String detail, final Runnable action) {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(NativeTheme.dp(this.context, 2.0f), 0, NativeTheme.dp(this.context, 2.0f), 0);
        row.setBackgroundColor(0);
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda12
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MyView.lambda$addRow$5(action, view);
            }
        });
        TextView text = new TextView(this.context);
        text.setText(label);
        text.setTextColor(NativeTheme.foreground(this.context));
        text.setTextSize(2, 14.0f);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView hint = new TextView(this.context);
        hint.setText(detail);
        hint.setTextColor(NativeTheme.tertiary(this.context));
        hint.setTextSize(2, 11.0f);
        hint.setSingleLine(true);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-2, -2);
        hintParams.leftMargin = NativeTheme.dp(this.context, 8.0f);
        row.addView(hint, hintParams);
        linearLayout.addView(row, new LinearLayout.LayoutParams(-1, NativeTheme.dp(this.context, 58.0f)));
        View line = new View(this.context);
        line.setBackgroundColor(NativeTheme.hairline(this.context));
        linearLayout.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f))));
    }

    static /* synthetic */ void lambda$addRow$5(Runnable action, View v) {
        Haptics.tap(v);
        action.run();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showHomeModules() {
        String[] modules = {"推荐", "热门", "排行", "影视", "分区", "关注", "收藏", "历史", "动态", "Agent"};
        final boolean[] enabled = new boolean[modules.length];
        int i = 0;
        while (i < enabled.length) {
            enabled[i] = i == 0;
            i++;
        }
        new AlertDialog.Builder(this.context).setTitle("主页模块").setMultiChoiceItems(modules, enabled, new DialogInterface.OnMultiChoiceClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnMultiChoiceClickListener
            public final void onClick(DialogInterface dialogInterface, int i2, boolean z) {
                MyView.lambda$showHomeModules$6(enabled, dialogInterface, i2, z);
            }
        }).setPositiveButton("完成", new DialogInterface.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda8
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                this.f$0.lambda$showHomeModules$7(dialogInterface, i2);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    static /* synthetic */ void lambda$showHomeModules$6(boolean[] enabled, DialogInterface dialog, int which, boolean checked) {
        enabled[which] = checked;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showHomeModules$7(DialogInterface dialog, int which) {
        showInfo("主页模块", "首页模块选择会保存在本机；当前首页固定展示推荐，稍后会按选择切换。");
    }

    private void showContentModules() {
        String[] items = {"热门", "排行", "影视", "分区", "收藏", "稍后再看", "历史", "关注", "动态", "消息", "会员中心", "Agent", "我的主页"};
        new AlertDialog.Builder(this.context).setTitle("内容模块").setItems(items, new DialogInterface.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda11
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                this.f$0.lambda$showContentModules$9(dialogInterface, i);
            }
        }).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showContentModules$9(DialogInterface dialog, int which) {
        which = which >= 2 ? which + 1 : which;
        switch (which) {
            case 0:
                this.host.openModule(ModuleView.Type.HOT, 0L, "热门");
                break;
            case 1:
                this.host.openModule(ModuleView.Type.RANK, 0L, "排行");
                break;
            case 2:
                this.host.openModule(ModuleView.Type.BANGUMI, 0L, "番剧");
                break;
            case 3:
                this.host.openModule(ModuleView.Type.MOVIE, 0L, "影视");
                break;
            case 4:
                this.host.openModule(ModuleView.Type.ZONE, 0L, "分区");
                break;
            case 5:
                this.host.openModule(ModuleView.Type.FAVORITES, 0L, "收藏");
                break;
            case 6:
                this.host.openModule(ModuleView.Type.WATCH_LATER, 0L, "稍后");
                break;
            case 7:
                this.host.openModule(ModuleView.Type.HISTORY, 0L, "历史");
                break;
            case 8:
                this.host.openModule(ModuleView.Type.FOLLOWING, 0L, "关注");
                break;
            case 9:
                this.host.openModule(ModuleView.Type.DYNAMIC, 0L, "动态");
                break;
            case 10:
                this.host.openModule(ModuleView.Type.MESSAGES, 0L, "消息");
                break;
            case 11:
                MemberView.show(this.context, this.extras, new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda6
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$showContentModules$8();
                    }
                });
                break;
            case 12:
                this.host.openFish();
                break;
            default:
                if (this.mid > 0) {
                    this.host.openModule(ModuleView.Type.SPACE, this.mid, "我的主页");
                }
                break;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showContentModules$8() {
        LoginDialog.show(this.context, this.api, new MyView$$ExternalSyntheticLambda9(this));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showDanmakuSettings() {
        DanmakuSettingsDialog.show(this.context);
    }

    private void showInfo(String title, String text) {
        new AlertDialog.Builder(this.context).setTitle(title).setMessage(text).setPositiveButton("好", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void loadAccount() {
        this.pool.execute(new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadAccount$11();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadAccount$11() {
        final JSONObject result = this.extras.account();
        this.main.post(new Runnable() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda10
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadAccount$10(result);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadAccount$10(JSONObject result) {
        String str;
        String str2;
        String str3;
        int iNavSoft = 0;
        this.loggedIn = result != null && result.optBoolean("loggedIn", false);
        this.mid = result != null ? result.optLong("mid", 0L) : 0L;
        String displayName = result == null ? "" : result.optString("name", "");
        TextView textView = this.name;
        if (this.loggedIn) {
            str = displayName.isEmpty() ? "已登录" : displayName;
        } else {
            str = "未登录";
        }
        textView.setText(str);
        int level = result == null ? 0 : result.optInt("level", 0);
        this.vip = result != null && result.optBoolean("vip", false);
        TextView textView2 = this.meta;
        if (this.loggedIn) {
            str2 = "UID " + this.mid + " · Lv" + level + (this.vip ? " · 大会员" : "");
        } else {
            str2 = "登录 B 站账号";
        }
        textView2.setText(str2);
        TextView textView3 = this.accountAction;
        if (this.loggedIn) {
            str3 = this.vip ? "大会员" : "账户";
        } else {
            str3 = "登录";
        }
        textView3.setText(str3);
        if (this.loggedIn && this.vip) {
            iNavSoft = NativeTheme.navSoft(this.context);
        }
        GradientDrawable actionBg = NativeTheme.rounded(iNavSoft, NativeTheme.dp(this.context, 18.0f));
        actionBg.setStroke(Math.max(1, NativeTheme.dp(this.context, 0.5f)), (this.loggedIn && this.vip) ? 1496284406 : NativeTheme.hairline(this.context));
        this.accountAction.setBackground(actionBg);
        String face = result != null ? result.optString("face", "") : "";
        if (face.isEmpty()) {
            this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
        } else {
            Glide.with(this).load(face).transform(new CircleCrop()).into(this.avatar);
        }
    }

    private void showAccount() {
        String message = "昵称  " + ((Object) this.name.getText()) + "\nUID  " + this.mid + "\n大会员  " + (this.vip ? "大会员" : "未开通");
        new AlertDialog.Builder(this.context).setTitle("账户").setMessage(message).setPositiveButton("退出登录", new DialogInterface.OnClickListener() {
        final MyView f$0 = MyView.this; // from class: com.biibiagent.app.MyView$$ExternalSyntheticLambda7
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                this.f$0.lambda$showAccount$12(dialogInterface, i);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showAccount$12(DialogInterface dialog, int which) {
        this.host.logout();
    }

    View tourFirstRow() {
        return this.tourFirstRow;
    }

    View tourAccountBar() {
        return this.tourAccountBar;
    }

    void destroy() {
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }

    void reload() {
        loadAccount();
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }

    private int bottomInset() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }
}
