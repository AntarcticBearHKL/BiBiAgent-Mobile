package com.biibiagent.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/* JADX INFO: loaded from: classes3.dex */
final class FavoriteFolderDrawer {
    private final LinearLayout body;
    private final Context context;
    private AlertDialog createDialog;
    private Dialog dialog;
    private final Host host;
    private String loadError;
    private final int maxHeight;
    private final ScrollView scroll;
    private final List<FavoriteFolder> folders = new ArrayList();
    private final Set<Long> busy = new HashSet();
    private boolean loading = false;
    private boolean loadStarted = false;

    interface CreateCallback {
        void done(FavoriteFolder favoriteFolder, String str);
    }

    interface Host {
        void createFolder(String str, CreateCallback createCallback);

        void loadFolders(LoadCallback loadCallback);

        void toggleFolder(FavoriteFolder favoriteFolder, boolean z, ToggleCallback toggleCallback);
    }

    interface LoadCallback {
        void done(List<FavoriteFolder> list, String str);
    }

    interface ToggleCallback {
        void done(boolean z);
    }

    FavoriteFolderDrawer(Context context, Host host, List<FavoriteFolder> initial) {
        this.context = context;
        this.host = host;
        if (initial != null) {
            this.folders.addAll(initial);
        }
        this.maxHeight = Math.round(context.getResources().getDisplayMetrics().heightPixels * 0.62f);
        this.body = new LinearLayout(context);
        this.body.setOrientation(1);
        this.scroll = new ScrollView(context) {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer.1
            @Override // android.widget.ScrollView, android.widget.FrameLayout, android.view.View
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int capped = View.MeasureSpec.makeMeasureSpec(FavoriteFolderDrawer.this.maxHeight, Integer.MIN_VALUE);
                super.onMeasure(widthMeasureSpec, capped);
            }
        };
        this.scroll.setClipToPadding(false);
        this.scroll.setVerticalScrollBarEnabled(false);
        this.scroll.addView(this.body, new FrameLayout.LayoutParams(-1, -2));
    }

    boolean isShowing() {
        return this.dialog != null && this.dialog.isShowing();
    }

    void dismiss() {
        if (this.createDialog != null) {
            this.createDialog.dismiss();
            this.createDialog = null;
        }
        if (this.dialog != null) {
            this.dialog.dismiss();
            this.dialog = null;
        }
    }

    void show() {
        if (isShowing()) {
            return;
        }
        final SideLyingDialog sideLyingDialog = new SideLyingDialog(this.context, android.R.style.Theme_Translucent_NoTitleBar);
        this.dialog = sideLyingDialog;
        final LinearLayout sheet = new LinearLayout(this.context);
        sheet.setOrientation(1);
        sheet.setClickable(true);
        sheet.setPadding(dp(12.0f), dp(12.0f), dp(12.0f), dp(12.0f) + navigationBar());
        sheet.setBackground(null);
        sheet.addView(this.scroll, new LinearLayout.LayoutParams(-1, -2));
        final FrameLayout sheetFrame = DrawerGlass.wrapSheet(this.context, sheet);
        Context context = this.context;
        ScrollView scrollView = this.scroll;
        Objects.requireNonNull(sideLyingDialog);
        final DrawerDragRoot root = new DrawerDragRoot(context, sheetFrame, scrollView, new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                sideLyingDialog.dismiss();
            }
        });
        root.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                root.dismissAnimated();
            }
        });
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(-1, -2);
        sheetParams.gravity = 80;
        root.addView(sheetFrame, sheetParams);
        sheetFrame.setTranslationY(this.context.getResources().getDisplayMetrics().heightPixels);
        sideLyingDialog.setContentView(root);
        Window window = sideLyingDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setDimAmount(0.0f);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            window.setStatusBarColor(0);
            window.setNavigationBarColor(0);
            window.getDecorView().setSystemUiVisibility(1792);
            window.setLayout(-1, -1);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.statusBars());
                }
            } else {
                window.getDecorView().setSystemUiVisibility(1284);
            }
        }
        sideLyingDialog.show();
        if (window != null) {
            window.setLayout(-1, -1);
        }
        this.loadStarted = false;
        this.loading = true;
        this.loadError = null;
        rebuild();
        root.post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                root.animateIn();
            }
        });
        loadFolders();
    }

    private void loadFolders() {
        if (this.loadStarted) {
            return;
        }
        this.loadStarted = true;
        this.loading = true;
        this.loadError = null;
        rebuild();
        this.host.loadFolders(new LoadCallback() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda2
            @Override // com.biibiagent.app.FavoriteFolderDrawer.LoadCallback
            public final void done(List list, String str) {
                this.f$0.lambda$loadFolders$2(list, str);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadFolders$2(List list, String error) {
        this.loading = false;
        this.loadStarted = false;
        this.loadError = error;
        if (list != null) {
            this.folders.clear();
            this.folders.addAll(list);
        }
        rebuild();
    }

    private void rebuild() {
        if (isShowing()) {
            int offset = this.scroll.getScrollY();
            this.body.removeAllViews();
            if (this.loading) {
                this.body.addView(loadingView(), new LinearLayout.LayoutParams(-1, dp(120.0f)));
                return;
            }
            this.body.addView(headerRow(), new LinearLayout.LayoutParams(-1, -2));
            if (this.folders.isEmpty()) {
                TextView status = new TextView(this.context);
                status.setText(this.loadError == null ? "还没有收藏夹" : this.loadError);
                status.setTextSize(2, 11.0f);
                status.setTextColor(NativeTheme.tertiary(this.context));
                status.setGravity(17);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(56.0f));
                params.bottomMargin = dp(6.0f);
                this.body.addView(status, params);
            } else {
                for (FavoriteFolder folder : this.folders) {
                    this.body.addView(folderRow(folder), rowParams(64));
                }
            }
            this.body.addView(newFolderRow(), rowParams(56));
            this.scroll.setScrollY(offset);
        }
    }

    private View loadingView() {
        LinearLayout box = new LinearLayout(this.context);
        box.setOrientation(1);
        box.setGravity(17);
        ProgressBar progress = new ProgressBar(this.context, null, android.R.attr.progressBarStyleSmall);
        progress.setIndeterminate(true);
        progress.getIndeterminateDrawable().setColorFilter(NativeTheme.TAB_PINK, android.graphics.PorterDuff.Mode.SRC_IN);
        box.addView(progress, new LinearLayout.LayoutParams(dp(28.0f), dp(28.0f)));
        return box;
    }

    private View headerRow() {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(dp(8.0f), dp(2.0f), dp(6.0f), dp(10.0f));
        LinearLayout copy = new LinearLayout(this.context);
        copy.setOrientation(1);
        TextView title = new TextView(this.context);
        title.setText("收藏到");
        title.setTextSize(2, 18.0f);
        title.setTypeface(NativeTheme.boldTypeface());
        title.setTextColor(NativeTheme.foreground(this.context));
        copy.addView(title);
        TextView hint = new TextView(this.context);
        hint.setText("可多选，再次轻点取消");
        hint.setTextSize(2, 11.0f);
        hint.setTypeface(NativeTheme.bodyTypeface());
        hint.setTextColor(NativeTheme.tertiary(this.context));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-2, -2);
        hintParams.topMargin = dp(2.0f);
        copy.addView(hint, hintParams);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView done = new TextView(this.context);
        done.setText("完成");
        done.setTextSize(2, 14.0f);
        done.setTypeface(NativeTheme.titleTypeface());
        done.setTextColor(NativeTheme.TAB_PINK);
        done.setPadding(dp(12.0f), dp(8.0f), dp(8.0f), dp(8.0f));
        done.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                dismiss();
            }
        });
        row.addView(done, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private int accentTint(int alpha) {
        return (alpha << 24) | (NativeTheme.TAB_PINK & 0xFFFFFF);
    }

    private int selectedRowColor() {
        return NativeTheme.tabPill(this.context);
    }

    private View folderRow(final FavoriteFolder folder) {
        LinearLayout linearLayout = new LinearLayout(this.context);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(dp(14.0f), dp(10.0f), dp(14.0f), dp(10.0f));
        GradientDrawable background = NativeTheme.rounded(folder.faved ? selectedRowColor() : rowColor(), dp(6.0f));
        if (folder.faved) {
            background.setStroke(Math.max(1, dp(0.5f)), accentTint(89));
        }
        linearLayout.setBackground(background);
        LinearLayout copy = new LinearLayout(this.context);
        copy.setOrientation(1);
        TextView title = new TextView(this.context);
        title.setText(folder.title);
        title.setTextSize(2, 14.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setTextColor(folder.faved ? NativeTheme.TAB_PINK : NativeTheme.foreground(this.context));
        title.setMaxLines(1);
        copy.addView(title);
        TextView count = new TextView(this.context);
        count.setText(folder.count + " 个内容");
        count.setTextSize(2, 11.0f);
        count.setTypeface(NativeTheme.bodyTypeface());
        count.setTextColor(folder.faved ? NativeTheme.blend(NativeTheme.tertiary(this.context), NativeTheme.TAB_PINK, 0.55f) : NativeTheme.tertiary(this.context));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
        countParams.topMargin = dp(2.0f);
        copy.addView(count, countParams);
        linearLayout.addView(copy, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.setOnClickListener(new View.OnClickListener() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda6
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$folderRow$3(folder, view);
            }
        });
        linearLayout.setEnabled(!this.busy.contains(Long.valueOf(folder.id)));
        return linearLayout;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$folderRow$3(FavoriteFolder folder, View v) {
        toggle(folder);
    }

    private View newFolderRow() {
        TextView row = new TextView(this.context);
        row.setText("+ 新建收藏夹");
        row.setTextSize(2, 14.0f);
        row.setTypeface(NativeTheme.titleTypeface());
        row.setTextColor(NativeTheme.TAB_PINK);
        row.setGravity(8388627);
        row.setPadding(dp(14.0f), 0, dp(14.0f), 0);
        GradientDrawable background = NativeTheme.rounded(rowColor(), dp(6.0f));
        background.setStroke(Math.max(1, dp(0.5f)), NativeTheme.hairline(this.context));
        row.setBackground(background);
        row.setOnClickListener(new View.OnClickListener() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda9
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$newFolderRow$4(view);
            }
        });
        return row;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$newFolderRow$4(View v) {
        showCreateDialog();
    }

    private void toggle(final FavoriteFolder folder) {
        if (this.busy.contains(Long.valueOf(folder.id))) {
            return;
        }
        final boolean next = !folder.faved;
        this.busy.add(Long.valueOf(folder.id));
        folder.faved = next;
        folder.count = Math.max(0, folder.count + (next ? 1 : -1));
        rebuild();
        this.host.toggleFolder(folder, next, new ToggleCallback() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda3
            @Override // com.biibiagent.app.FavoriteFolderDrawer.ToggleCallback
            public final void done(boolean z) {
                this.f$0.lambda$toggle$5(folder, next, z);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggle$5(FavoriteFolder folder, boolean next, boolean ok) {
        this.busy.remove(Long.valueOf(folder.id));
        if (!ok) {
            folder.faved = !next;
            folder.count = Math.max(0, folder.count + (next ? -1 : 1));
            Toast.makeText(this.context, "收藏操作失败", 0).show();
        }
        rebuild();
    }

    private void showCreateDialog() {
        final EditText input = new EditText(this.context);
        input.setHint("收藏夹名称");
        input.setSingleLine(true);
        input.setInputType(1);
        input.setTextSize(2, 14.0f);
        input.setPadding(dp(12.0f), dp(10.0f), dp(12.0f), dp(10.0f));
        FrameLayout field = new FrameLayout(this.context);
        field.setPadding(dp(20.0f), dp(8.0f), dp(20.0f), 0);
        field.addView(input, new FrameLayout.LayoutParams(-1, dp(48.0f)));
        final AlertDialog create = new AlertDialog.Builder(this.context).setTitle("新建收藏夹").setView(field).setPositiveButton("创建", (DialogInterface.OnClickListener) null).setNegativeButton("取消", (DialogInterface.OnClickListener) null).create();
        create.setOnShowListener(new DialogInterface.OnShowListener() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda7
            @Override // android.content.DialogInterface.OnShowListener
            public final void onShow(DialogInterface dialogInterface) {
                this.f$0.lambda$showCreateDialog$9(create, input, dialogInterface);
            }
        });
        create.setOnDismissListener(new DialogInterface.OnDismissListener() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda8
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(DialogInterface dialogInterface) {
                this.f$0.lambda$showCreateDialog$10(create, dialogInterface);
            }
        });
        this.createDialog = create;
        create.show();
        Window window = create.getWindow();
        if (window != null) {
            window.setSoftInputMode(5);
        }
        input.requestFocus();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showCreateDialog$9(final AlertDialog create, final EditText input, DialogInterface d) {
        create.getButton(-1).setOnClickListener(new View.OnClickListener() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$showCreateDialog$8(input, create, view);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showCreateDialog$8(final EditText input, final AlertDialog create, View v) {
        String name = input.getText().toString().trim();
        if (name.isEmpty()) {
            input.setError("请输入收藏夹名称");
        } else {
            this.host.createFolder(name, new CreateCallback() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda5
                @Override // com.biibiagent.app.FavoriteFolderDrawer.CreateCallback
                public final void done(FavoriteFolder favoriteFolder, String str) {
                    this.f$0.lambda$showCreateDialog$7(input, create, favoriteFolder, str);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showCreateDialog$7(EditText input, AlertDialog create, final FavoriteFolder folder, String error) {
        if (folder == null) {
            input.setError(error == null ? "新建收藏夹失败" : error);
            return;
        }
        create.dismiss();
        this.folders.add(folder);
        rebuild();
        this.host.toggleFolder(folder, true, new ToggleCallback() {
        final FavoriteFolderDrawer f$0 = FavoriteFolderDrawer.this; // from class: com.biibiagent.app.FavoriteFolderDrawer$$ExternalSyntheticLambda0
            @Override // com.biibiagent.app.FavoriteFolderDrawer.ToggleCallback
            public final void done(boolean z) {
                this.f$0.lambda$showCreateDialog$6(folder, z);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showCreateDialog$6(FavoriteFolder folder, boolean ok) {
        if (ok) {
            folder.faved = true;
            folder.count = Math.max(1, folder.count + 1);
            rebuild();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showCreateDialog$10(AlertDialog create, DialogInterface d) {
        if (this.createDialog == create) {
            this.createDialog = null;
        }
    }

    private int rowColor() {
        return NativeTheme.isDark(this.context) ? 352321535 : 167772160;
    }

    private LinearLayout.LayoutParams rowParams(int heightDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(heightDp));
        params.bottomMargin = dp(6.0f);
        return params;
    }

    private int dp(float value) {
        return NativeTheme.dp(this.context, value);
    }

    private int navigationBar() {
        int id = this.context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return this.context.getResources().getDimensionPixelSize(id);
        }
        return 0;
    }

    private static final class DrawerRoot extends FrameLayout {
        private final Runnable dismiss;
        private float downX;
        private float downY;
        private boolean dragging;
        private final ScrollView scroll;
        private final View sheet;

        DrawerRoot(Context context, View sheet, ScrollView scroll, Runnable dismiss) {
            super(context);
            this.sheet = sheet;
            this.scroll = scroll;
            this.dismiss = dismiss;
            setClickable(true);
        }

        @Override // android.view.ViewGroup
        public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case 0:
                    this.downY = event.getY();
                    this.downX = event.getX();
                    this.dragging = false;
                    break;
                case 2:
                    float dy = event.getY() - this.downY;
                    float dx = event.getX() - this.downX;
                    if (dy > NativeTheme.dp(getContext(), 12.0f) && dy > Math.abs(dx) && this.scroll.getScrollY() <= 0) {
                        this.dragging = true;
                        return true;
                    }
                    break;
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override // android.view.View
        public boolean onTouchEvent(MotionEvent event) {
            if (!this.dragging) {
                return super.onTouchEvent(event);
            }
            float dy = Math.max(0.0f, event.getY() - this.downY);
            float visualDy = Math.max(0.0f, dy - NativeTheme.dp(getContext(), 12.0f));
            int action = event.getActionMasked();
            if (action == 2) {
                this.sheet.setTranslationY(visualDy);
                return true;
            }
            if (action != 1 && action != 3) {
                return true;
            }
            this.dragging = false;
            if (dy > NativeTheme.dp(getContext(), 80.0f)) {
                float target = Math.max(1.0f, Math.max(this.sheet.getHeight(), getHeight()));
                float remaining = Math.max(0.0f, target - visualDy) / target;
                this.sheet.animate().translationY(target).setInterpolator(new DecelerateInterpolator(1.4f)).setDuration(Math.max(140, Math.round((180.0f * remaining) + 140.0f))).withEndAction(this.dismiss).start();
            } else {
                this.sheet.animate().translationY(0.0f).setDuration(180L).setInterpolator(new DecelerateInterpolator(1.4f)).start();
            }
            return true;
        }
    }
}
