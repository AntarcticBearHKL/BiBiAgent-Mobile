package com.biibiagent.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class CommentsView {
    private final CommentAdapter adapter;
    private final long aid;
    private final BiliApi api;
    private final Context context;
    private final Dialog dialog;
    private final BiliExtras extras;
    private final EditText input;
    private final RecyclerView list;
    private final long rootId;
    private final TextView status;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int page = 1;
    private boolean loading = false;

    /* JADX INFO: Access modifiers changed from: private */
    interface OnReplies {
        void open(CommentItem commentItem);
    }

    static void show(Context context, BiliApi api, BiliExtras extras, long aid) {
        new CommentsView(context, api, extras, aid, 0L).open();
    }

    static void showReplies(Context context, BiliApi api, BiliExtras extras, long aid, long root) {
        new CommentsView(context, api, extras, aid, root).open();
    }

    private CommentsView(Context context, BiliApi api, BiliExtras extras, long aid, long rootId) {
        this.context = context;
        this.api = api;
        this.extras = extras;
        this.aid = aid;
        this.rootId = rootId;
        this.dialog = new SideLyingDialog(context);
        this.dialog.requestWindowFeature(1);
        this.dialog.setCanceledOnTouchOutside(true);
        if (this.dialog.getWindow() != null) {
            this.dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        }
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        linearLayout.setBackground(NativeTheme.rounded(NativeTheme.background(context), NativeTheme.dp(context, 24.0f)));
        linearLayout.setClipChildren(true);
        linearLayout.setClipToOutline(true);
        linearLayout.setPadding(0, 0, 0, 0);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setPadding(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 8.0f));
        linearLayout.addView(header, new LinearLayout.LayoutParams(-1, -2));
        TextView title = new TextView(context);
        title.setText(rootId > 0 ? "回复" : "评论");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1.0f));
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 12.0f);
        this.status.setGravity(17);
        this.status.setVisibility(8);
        linearLayout.addView(this.status, new LinearLayout.LayoutParams(-1, -2));
        this.list = new RecyclerView(context);
        this.list.setLayoutManager(new LinearLayoutManager(context));
        this.list.setBackgroundColor(0);
        this.adapter = new CommentAdapter(context, rootId > 0 ? null : new OnReplies() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda3
            @Override // com.biibiagent.app.CommentsView.OnReplies
            public final void open(CommentsView.CommentItem commentItem) {
                this.f$0.openReplies(commentItem);
            }
        });
        this.list.setAdapter(this.adapter);
        this.list.addOnScrollListener(new RecyclerView.OnScrollListener() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView.1
            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (!recyclerView.canScrollVertically(1)) {
                    CommentsView.this.load();
                }
            }
        });
        linearLayout.addView(this.list, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        LinearLayout composer = new LinearLayout(context);
        composer.setOrientation(0);
        composer.setGravity(16);
        composer.setPadding(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 12.0f));
        linearLayout.addView(composer, new LinearLayout.LayoutParams(-1, -2));
        this.input = new EditText(context);
        this.input.setHint("发一条友善的评论");
        this.input.setSingleLine(true);
        this.input.setTextColor(NativeTheme.foreground(context));
        this.input.setHintTextColor(NativeTheme.tertiary(context));
        this.input.setTextSize(2, 15.0f);
        this.input.setImeOptions(4);
        this.input.setPadding(NativeTheme.dp(context, 12.0f), 0, NativeTheme.dp(context, 12.0f), 0);
        this.input.setBackground(NativeTheme.rounded(NativeTheme.isDark(context) ? 587202559 : 218103808, NativeTheme.dp(context, 18.0f)));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, NativeTheme.dp(context, 38.0f), 1.0f);
        composer.addView(this.input, inputParams);
        TextView send = new TextView(context);
        send.setText("发送");
        send.setTextColor(-41867);
        send.setTextSize(2, 14.0f);
        send.setTypeface(NativeTheme.titleTypeface());
        send.setGravity(17);
        send.setPadding(NativeTheme.dp(context, 12.0f), 0, 0, 0);
        send.setOnClickListener(new View.OnClickListener() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(view);
            }
        });
        composer.addView(send, new LinearLayout.LayoutParams(-2, NativeTheme.dp(context, 38.0f)));
        if (rootId > 0) {
            composer.setVisibility(8);
        }
        this.dialog.setContentView(linearLayout);
        this.dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda5
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(DialogInterface dialogInterface) {
                this.f$0.lambda$new$2(dialogInterface);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        final CommentsView f$0 = CommentsView.this;
        dismiss();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(View v) {
        final CommentsView f$0 = CommentsView.this;
        sendComment();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$2(DialogInterface d) {
        final CommentsView f$0 = CommentsView.this;
        destroy();
    }

    private void open() {
        this.dialog.show();
        Window window = this.dialog.getWindow();
        if (window != null) {
            WindowManager.LayoutParams params = new WindowManager.LayoutParams();
            params.copyFrom(window.getAttributes());
            params.width = -1;
            params.height = Math.round(this.context.getResources().getDisplayMetrics().heightPixels * 0.72f);
            params.gravity = 80;
            window.setAttributes(params);
        }
        load();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void load() {
        if (this.loading) {
            return;
        }
        this.loading = true;
        if (this.adapter.getItemCount() == 0) {
            this.status.setText("正在加载评论…");
            this.status.setVisibility(0);
        }
        final int request = this.page;
        this.pool.execute(new Runnable() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$4(request);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4(int request) {
        JSONObject result;
        if (this.rootId > 0) {
            result = this.extras.commentsReplies(this.aid, this.rootId, request);
        } else {
            result = this.api.comments(this.aid, request);
        }
        final JSONObject value = result;
        this.main.post(new Runnable() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$3(value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$3(JSONObject value) {
        this.loading = false;
        if (value == null || !value.optBoolean("ok", false)) {
            this.status.setText(value != null ? value.optString("error", "评论加载失败") : "评论加载失败");
            this.status.setVisibility(0);
            return;
        }
        List<CommentItem> rows = new ArrayList<>();
        JSONArray array = value.optJSONArray("items");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    rows.add(CommentItem.from(row));
                }
            }
        }
        this.adapter.append(rows);
        this.page++;
        this.status.setVisibility((rows.isEmpty() && this.adapter.getItemCount() == 0) ? 0 : 8);
        if (!rows.isEmpty() || this.adapter.getItemCount() != 0) {
            return;
        }
        this.status.setText("还没有评论…");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void openReplies(CommentItem item) {
        if (item == null || item.rpid <= 0) {
            return;
        }
        showReplies(this.context, this.api, this.extras, this.aid, item.rpid);
    }

    private void sendComment() {
        final String text = this.input.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        this.input.setText("");
        this.pool.execute(new Runnable() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda7
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$sendComment$6(text);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$sendComment$6(final String text) {
        final JSONObject result = this.extras.sendComment(this.aid, text);
        this.main.post(new Runnable() {
        final CommentsView f$0 = CommentsView.this; // from class: com.biibiagent.app.CommentsView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$sendComment$5(result, text);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$sendComment$5(JSONObject value, String text) {
        if (value == null || !value.optBoolean("ok", false)) {
            this.input.setText(text);
            this.status.setText(value != null ? value.optString("error", "发送失败") : "发送失败");
            this.status.setVisibility(0);
        } else {
            this.adapter.setItems(new ArrayList());
            this.page = 1;
            load();
        }
    }

    private void dismiss() {
        if (this.dialog.isShowing()) {
            this.dialog.dismiss();
        }
    }

    private void destroy() {
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }

    static final class CommentItem {
        long rpid = 0;
        String user = "";
        String avatar = "";
        String message = "";
        int like = 0;
        int rcount = 0;
        long time = 0;
        String location = "";
        final Map<String, String> emotes = new HashMap();

        CommentItem() {
        }

        static CommentItem from(JSONObject json) {
            CommentItem item = new CommentItem();
            item.rpid = json.optLong("rpid", 0L);
            item.user = json.optString("user", "用户");
            item.avatar = json.optString("avatar", "");
            item.message = json.optString("message", "");
            item.like = json.optInt("like", 0);
            item.rcount = json.optInt("rcount", 0);
            item.time = json.optLong("time", 0L);
            item.location = json.optString("location", "");
            JSONObject emoteJson = json.optJSONObject("emotes");
            if (emoteJson != null) {
                Iterator<String> keys = emoteJson.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    String url = emoteJson.optString(key, "");
                    if (!key.isEmpty() && !url.isEmpty()) {
                        item.emotes.put(key, VideoItem.https(url));
                    }
                }
            }
            return item;
        }
    }

    private static final class CommentAdapter extends RecyclerView.Adapter<CommentHolder> {
        private final Context context;
        private final List<CommentItem> items = new ArrayList();
        private final OnReplies onReplies;

        CommentAdapter(Context context, OnReplies onReplies) {
            this.context = context;
            this.onReplies = onReplies;
        }

        void setItems(List<CommentItem> values) {
            this.items.clear();
            if (values != null) {
                this.items.addAll(values);
            }
            notifyDataSetChanged();
        }

        void append(List<CommentItem> values) {
            if (values == null || values.isEmpty()) {
                return;
            }
            int start = this.items.size();
            this.items.addAll(values);
            notifyItemRangeInserted(start, values.size());
        }

        int getItemCountSafe() {
            return this.items.size();
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return this.items.size();
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public CommentHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            CommentRow row = new CommentRow(this.context);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new CommentHolder(row);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(CommentHolder holder, int position) {
            holder.row.setItem(this.items.get(position), this.onReplies);
        }
    }

    private static final class CommentHolder extends RecyclerView.ViewHolder {
        final CommentRow row;

        CommentHolder(CommentRow row) {
            super(row);
            this.row = row;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class CommentRow extends LinearLayout {
        private final ImageView avatar;
        private final TextView likes;
        private final TextView location;
        private final ImageView locationIcon;
        private final TextView message;
        private final TextView name;
        private final TextView replies;
        private final TextView replyCount;
        private final TextView time;

        CommentRow(Context context) {
            super(context);
            this.avatar = new ImageView(getContext());
            this.name = new TextView(getContext());
            this.locationIcon = new ImageView(getContext());
            this.location = new TextView(getContext());
            this.message = new JustifiedTextView(getContext());
            this.likes = new TextView(getContext());
            this.replyCount = new TextView(getContext());
            this.time = new TextView(getContext());
            this.replies = new TextView(getContext());
            setOrientation(0);
            setPadding(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 12.0f));
            this.avatar.setBackground(NativeTheme.circle(-15461356));
            boolean z = true;
            this.avatar.setClipToOutline(true);
            addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 38.0f), NativeTheme.dp(context, 38.0f)));
            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(1);
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            bodyParams.leftMargin = NativeTheme.dp(context, 12.0f);
            addView(linearLayout, bodyParams);
            LinearLayout linearLayout2 = new LinearLayout(context);
            linearLayout2.setOrientation(0);
            linearLayout2.setGravity(16);
            linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout linearLayout3 = new LinearLayout(context);
            linearLayout3.setOrientation(1);
            linearLayout2.addView(linearLayout3, new LinearLayout.LayoutParams(0, -2, 1.0f));
            this.name.setTextColor(NativeTheme.tertiary(context));
            this.name.setTextSize(2, 14.0f);
            this.name.setTypeface(NativeTheme.titleTypeface());
            this.name.setLetterSpacing(0.03f);
            this.name.setSingleLine(true);
            this.name.setEllipsize(TextUtils.TruncateAt.END);
            linearLayout3.addView(this.name, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout locationRow = new LinearLayout(context);
            locationRow.setOrientation(0);
            locationRow.setGravity(16);
            LinearLayout.LayoutParams locationParams = new LinearLayout.LayoutParams(-2, -2);
            locationParams.topMargin = NativeTheme.dp(context, 2.0f);
            linearLayout3.addView(locationRow, locationParams);
            this.locationIcon.setImageResource(R.drawable.ic_location);
            this.locationIcon.setColorFilter(NativeTheme.tertiary(context));
            locationRow.addView(this.locationIcon, new LinearLayout.LayoutParams(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 10.0f)));
            this.location.setTextColor(NativeTheme.tertiary(context));
            this.location.setTextSize(2, 12.0f);
            this.location.setTypeface(NativeTheme.bodyTypeface());
            this.location.setLetterSpacing(0.02f);
            this.location.setSingleLine(true);
            this.location.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams locationTextParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            locationTextParams.leftMargin = NativeTheme.dp(context, 3.0f);
            locationRow.addView(this.location, locationTextParams);
            LinearLayout stats = new LinearLayout(context);
            stats.setOrientation(0);
            stats.setGravity(16);
            linearLayout2.addView(stats, new LinearLayout.LayoutParams(0, -2, 1.0f));
            TextView[] textViewArr = {this.likes, this.replyCount};
            int i = 0;
            for (int i2 = 2; i < i2; i2 = 2) {
                TextView metric = textViewArr[i];
                metric.setTextColor(NativeTheme.tertiary(context));
                metric.setTextSize(i2, 12.0f);
                metric.setTypeface(NativeTheme.bodyTypeface());
                metric.setLetterSpacing(0.03f);
                metric.setSingleLine(z);
                metric.setGravity(8388627);
                stats.addView(metric, new LinearLayout.LayoutParams(0, -2, 0.3f));
                i++;
                locationTextParams = locationTextParams;
                z = true;
            }
            this.time.setTextColor(NativeTheme.tertiary(context));
            this.time.setTextSize(2, 12.0f);
            this.time.setTypeface(NativeTheme.bodyTypeface());
            this.time.setLetterSpacing(0.03f);
            this.time.setSingleLine(true);
            this.time.setGravity(8388629);
            stats.addView(this.time, new LinearLayout.LayoutParams(0, -2, 0.4f));
            this.likes.setCompoundDrawablePadding(NativeTheme.dp(context, 4.0f));
            this.likes.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(context, R.drawable.ic_heart, -41867), null, null, null);
            this.replyCount.setCompoundDrawablePadding(NativeTheme.dp(context, 4.0f));
            this.replyCount.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(context, R.drawable.ic_comment_bubble, NativeTheme.TAB_PINK), null, null, null);
            this.message.setTextColor(NativeTheme.foreground(context));
            this.message.setTextSize(2, 15.0f);
            this.message.setTypeface(NativeTheme.bodyTypeface());
            NativeTheme.applyIosLineHeight(this.message, 22.5f);
            this.message.setLetterSpacing(0.015f);
            LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
            messageParams.topMargin = NativeTheme.dp(context, 8.0f);
            linearLayout.addView(this.message, messageParams);
            this.replies.setTextColor(-41867);
            this.replies.setTextSize(2, 12.0f);
            this.replies.setVisibility(8);
            LinearLayout.LayoutParams replyParams = new LinearLayout.LayoutParams(-2, -2);
            replyParams.topMargin = NativeTheme.dp(context, 8.0f);
            linearLayout.addView(this.replies, replyParams);
        }

        void setItem(final CommentItem item, final OnReplies onReplies) {
            this.name.setText(item.user);
            String place = normalizeLocation(item.location);
            this.location.setText(place);
            this.message.setText(CommentText.build(getContext(), item.message, item.emotes, 18, this.message));
            String when = NativeTheme.freshness(item.time);
            this.time.setText(when);
            this.time.setTextColor(NativeTheme.freshnessColor(item.time));
            this.likes.setText(" " + item.like);
            this.likes.setTextColor(-41867);
            this.replyCount.setText(" " + item.rcount);
            this.replyCount.setTextColor(NativeTheme.TAB_PINK);
            if (item.avatar == null || item.avatar.isEmpty()) {
                this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
            } else {
                Glide.with(this).load(item.avatar).override(NativeTheme.dp(getContext(), 76.0f), NativeTheme.dp(getContext(), 76.0f)).transform(new CircleCrop()).into(this.avatar);
            }
            if (onReplies != null && item.rcount > 0) {
                this.replies.setText("查看 " + item.rcount + " 条回复");
                this.replies.setVisibility(0);
                this.replies.setOnClickListener(new View.OnClickListener() {
        final CommentRow f$0 = CommentRow.this; // from class: com.biibiagent.app.CommentsView$CommentRow$$ExternalSyntheticLambda0
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        CommentsView.CommentRow.lambda$setItem$0(onReplies, item, view);
                    }
                });
                setOnClickListener(new View.OnClickListener() {
        final CommentRow f$0 = CommentRow.this; // from class: com.biibiagent.app.CommentsView$CommentRow$$ExternalSyntheticLambda1
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        CommentsView.CommentRow.lambda$setItem$1(onReplies, item, view);
                    }
                });
                setClickable(true);
                return;
            }
            this.replies.setVisibility(8);
            this.replies.setOnClickListener(null);
            setOnClickListener(null);
            setClickable(false);
        }

        static /* synthetic */ void lambda$setItem$0(OnReplies onReplies, CommentItem item, View v) {
            Haptics.tap(v);
            onReplies.open(item);
        }

        static /* synthetic */ void lambda$setItem$1(OnReplies onReplies, CommentItem item, View v) {
            Haptics.tap(v);
            onReplies.open(item);
        }

        private static String normalizeLocation(String raw) {
            String value = raw == null ? "" : raw.trim();
            String[] strArr = {"IP属地：", "IP属地:", "IP：", "IP:"};
            for (int i = 0; i < 4; i++) {
                String prefix = strArr[i];
                if (value.startsWith(prefix)) {
                    value = value.substring(prefix.length()).trim();
                    break;
                }
            }
            return value.isEmpty() ? "未知" : value;
        }
    }
}
