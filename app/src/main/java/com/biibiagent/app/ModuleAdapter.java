package com.biibiagent.app;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/* JADX INFO: loaded from: classes3.dex */
final class ModuleAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_MEDIA = 1;
    private static final int TYPE_MESSAGE = 2;
    private final Context context;
    private final int horizontalPadding;
    private final boolean videoRowStyle;
    private final List<ModuleItem> items = new ArrayList();
    private final OnClick onClick;

    interface OnClick {
        void onClick(ModuleItem moduleItem, View view);
    }

    ModuleAdapter(Context context, int horizontalPadding, boolean videoRowStyle, OnClick onClick) {
        this.context = context;
        this.horizontalPadding = horizontalPadding;
        this.videoRowStyle = videoRowStyle;
        this.onClick = onClick;
    }

    void setItems(List<ModuleItem> values) {
        this.items.clear();
        if (values != null) {
            this.items.addAll(values);
        }
        notifyDataSetChanged();
    }

    void append(List<ModuleItem> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        int start = this.items.size();
        this.items.addAll(values);
        notifyItemRangeInserted(start, values.size());
    }

    int removeByAid(long aid) {
        if (aid <= 0) return 0;
        int removed = 0;
        for (int i = this.items.size() - 1; i >= 0; i -= 1) {
            ModuleItem item = this.items.get(i);
            if (item == null) continue;
            long itemAid = item.aid;
            if (itemAid <= 0) {
                VideoItem video = item.toVideo();
                itemAid = video == null ? 0L : video.aid;
            }
            if (itemAid == aid) {
                this.items.remove(i);
                notifyItemRemoved(i);
                removed += 1;
            }
        }
        return removed;
    }

    int itemCount() {
        return this.items.size();
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public int getItemViewType(int position) {
        return this.items.get(position).kind == ModuleItem.Kind.MESSAGE ? 2 : 1;
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        if (viewType == 2) {
            MessageRow row = new MessageRow(this.context);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new MessageHolder(row);
        }
        if (this.videoRowStyle) {
            VideoRowView row = new VideoRowView(this.context);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
            params.topMargin = NativeTheme.dp(this.context, 6.0f);
            row.setLayoutParams(params);
            return new VideoRowHolder(row);
        }
        MediaRow row2 = new MediaRow(this.context, this.horizontalPadding);
        row2.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        return new MediaHolder(row2);
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public void onBindViewHolder(final RecyclerView.ViewHolder holder, int position) {
        final ModuleItem item = this.items.get(position);
        if (holder instanceof MessageHolder) {
            ((MessageHolder) holder).row.setItem(item);
            holder.itemView.setOnClickListener(new View.OnClickListener() {
        final ModuleAdapter f$0 = ModuleAdapter.this; // from class: com.biibiagent.app.ModuleAdapter$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$0(item, holder, view);
                }
            });
        } else if (holder instanceof VideoRowHolder) {
            final VideoRowHolder video = (VideoRowHolder) holder;
            video.row.setItem(item.toVideo(), new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    Haptics.tap(video.row);
                    if (ModuleAdapter.this.onClick != null) {
                        ModuleAdapter.this.onClick.onClick(item, video.row);
                    }
                }
            });
        } else {
            final MediaHolder media = (MediaHolder) holder;
            media.row.setItem(item);
            media.row.setOnClickListener(new View.OnClickListener() {
        final ModuleAdapter f$0 = ModuleAdapter.this; // from class: com.biibiagent.app.ModuleAdapter$$ExternalSyntheticLambda1
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$1(item, media, view);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$onBindViewHolder$0(ModuleItem item, RecyclerView.ViewHolder holder, View v) {
        Haptics.tap(v);
        if (this.onClick != null) {
            this.onClick.onClick(item, holder.itemView);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$onBindViewHolder$1(ModuleItem item, MediaHolder media, View v) {
        Haptics.tap(v);
        if (this.onClick != null) {
            this.onClick.onClick(item, media.row.cover);
        }
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public int getItemCount() {
        return this.items.size();
    }

    static final class MediaHolder extends RecyclerView.ViewHolder {
        final MediaRow row;

        MediaHolder(MediaRow row) {
            super(row);
            this.row = row;
        }
    }

    static final class VideoRowHolder extends RecyclerView.ViewHolder {
        final VideoRowView row;

        VideoRowHolder(VideoRowView row) {
            super(row);
            this.row = row;
        }
    }

    static final class MessageHolder extends RecyclerView.ViewHolder {
        final MessageRow row;

        MessageHolder(MessageRow row) {
            super(row);
            this.row = row;
        }
    }

    static final class MediaRow extends LinearLayout {
        private final TextView badge;
        final ImageView cover;
        private final TextView duration;
        private final TextView meta;
        private final TextView title;

        MediaRow(Context context, int horizontalPadding) {
            super(context);
            this.cover = new ImageView(getContext());
            this.title = new TextView(getContext());
            this.meta = new TextView(getContext());
            this.duration = new TextView(getContext());
            this.badge = new TextView(getContext());
            setOrientation(0);
            setGravity(16);
            setPadding(horizontalPadding, NativeTheme.dp(context, 8.0f), horizontalPadding, NativeTheme.dp(context, 8.0f));
            FrameLayout thumb = new FrameLayout(context);
            thumb.setBackground(NativeTheme.rounded(NativeTheme.mediaPlaceholder(context), NativeTheme.videoCornerRadius(context)));
            thumb.setClipToOutline(true);
            this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            this.cover.setBackgroundColor(-15461356);
            thumb.addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
            this.duration.setTextColor(-1);
            this.duration.setTextSize(2, 11.0f);
            this.duration.setTypeface(NativeTheme.numberTypeface());
            this.duration.setGravity(17);
            this.duration.setBackground(NativeTheme.rounded(-1728053248, NativeTheme.dp(context, 4.0f)));
            this.duration.setPadding(NativeTheme.dp(context, 4.0f), 0, NativeTheme.dp(context, 4.0f), 0);
            FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 17.0f));
            durationParams.gravity = 8388693;
            durationParams.rightMargin = NativeTheme.dp(context, 4.0f);
            durationParams.bottomMargin = NativeTheme.dp(context, 4.0f);
            thumb.addView(this.duration, durationParams);
            this.badge.setTextColor(-1);
            this.badge.setTextSize(2, 9.0f);
            this.badge.setTypeface(NativeTheme.numberTypeface());
            this.badge.setGravity(17);
            this.badge.setBackground(NativeTheme.rounded(-855679883, NativeTheme.dp(context, 18.0f)));
            this.badge.setPadding(NativeTheme.dp(context, 4.0f), 0, NativeTheme.dp(context, 4.0f), 0);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 18.0f));
            badgeParams.gravity = 8388659;
            badgeParams.leftMargin = NativeTheme.dp(context, 4.0f);
            badgeParams.topMargin = NativeTheme.dp(context, 4.0f);
            thumb.addView(this.badge, badgeParams);
            addView(thumb, new LinearLayout.LayoutParams(NativeTheme.dp(context, 142.0f), NativeTheme.dp(context, 86.0f)));
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(1);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            textParams.leftMargin = NativeTheme.dp(context, 12.0f);
            addView(texts, textParams);
            this.title.setTextColor(NativeTheme.foreground(context));
            this.title.setTextSize(2, 14.0f);
            this.title.setTypeface(NativeTheme.bodyTypeface());
            this.title.setMaxLines(2);
            this.title.setEllipsize(TextUtils.TruncateAt.END);
            NativeTheme.applyIosLineHeight(this.title, 17.0f);
            texts.addView(this.title, new LinearLayout.LayoutParams(-1, -2));
            this.meta.setTextColor(NativeTheme.secondary(context));
            this.meta.setTextSize(2, 11.0f);
            this.meta.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
            metaParams.topMargin = NativeTheme.dp(context, 8.0f);
            texts.addView(this.meta, metaParams);
            setMinimumHeight(NativeTheme.dp(context, 102.0f));
        }

        void setItem(ModuleItem item) {
            this.title.setText(item.title);
            this.meta.setText((item.meta == null || item.meta.isEmpty()) ? item.owner : item.meta);
            this.duration.setText((item.duration == null || item.duration.isEmpty()) ? "" : item.duration);
            this.duration.setVisibility((item.duration == null || item.duration.isEmpty()) ? 8 : 0);
            this.badge.setText(item.badge);
            this.badge.setVisibility((item.badge == null || item.badge.isEmpty()) ? 8 : 0);
            if (item.kind == ModuleItem.Kind.SEASON) {
                View thumb = (View) this.cover.getParent();
                ViewGroup.LayoutParams lp = thumb.getLayoutParams();
                lp.width = NativeTheme.dp(getContext(), 100.0f);
                lp.height = NativeTheme.dp(getContext(), 136.0f);
                thumb.setLayoutParams(lp);
            } else {
                View thumb2 = (View) this.cover.getParent();
                ViewGroup.LayoutParams lp2 = thumb2.getLayoutParams();
                lp2.width = NativeTheme.dp(getContext(), 142.0f);
                lp2.height = NativeTheme.dp(getContext(), 86.0f);
                thumb2.setLayoutParams(lp2);
            }
            Glide.with(this).load(item.pic).centerCrop().into(this.cover);
        }
    }

    static final class MessageRow extends LinearLayout {
        private final ImageView avatar;
        private final TextView name;
        private final TextView text;
        private final TextView time;

        MessageRow(Context context) {
            super(context);
            this.avatar = new ImageView(getContext());
            this.name = new TextView(getContext());
            this.text = new TextView(getContext());
            this.time = new TextView(getContext());
            setOrientation(0);
            setPadding(NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 12.0f));
            this.avatar.setBackground(NativeTheme.circle(-15461356));
            this.avatar.setClipToOutline(true);
            addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 42.0f), NativeTheme.dp(context, 42.0f)));
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(1);
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            bodyParams.leftMargin = NativeTheme.dp(context, 12.0f);
            addView(body, bodyParams);
            this.name.setTextColor(NativeTheme.secondary(context));
            this.name.setTextSize(2, 12.0f);
            this.name.setTypeface(NativeTheme.bodyTypeface());
            body.addView(this.name);
            this.text.setTextColor(NativeTheme.foreground(context));
            this.text.setTextSize(2, 14.0f);
            this.text.setTypeface(NativeTheme.bodyTypeface());
            NativeTheme.applyIosLineHeight(this.text, 17.0f);
            this.text.setMaxLines(3);
            this.text.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
            textParams.topMargin = NativeTheme.dp(context, 4.0f);
            body.addView(this.text, textParams);
            this.time.setTextColor(NativeTheme.tertiary(context));
            this.time.setTextSize(2, 11.0f);
            this.time.setTypeface(NativeTheme.numberTypeface());
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
            timeParams.topMargin = NativeTheme.dp(context, 6.0f);
            body.addView(this.time, timeParams);
        }

        void setItem(ModuleItem item) {
            this.name.setText(item.user);
            this.text.setText(item.text);
            if (item.time > 0) {
                long j = item.time;
                long seconds = item.time;
                if (j > 100000000000L) {
                    seconds /= 1000;
                }
                this.time.setText(new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(1000 * seconds)));
            } else {
                this.time.setText("");
            }
            if (item.avatar == null || item.avatar.isEmpty()) {
                this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
            } else {
                Glide.with(this).load(item.avatar).transform(new CircleCrop()).into(this.avatar);
            }
        }
    }
}
