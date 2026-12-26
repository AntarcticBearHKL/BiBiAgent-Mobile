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
import java.util.ArrayList;
import java.util.List;

/* JADX INFO: loaded from: classes3.dex */
final class VideoRowAdapter extends RecyclerView.Adapter<VideoRowAdapter.Holder> {
    private final Context context;
    private final List<VideoItem> items = new ArrayList();
    private final OnClick onClick;

    interface OnClick {
        void onClick(VideoItem videoItem, View view);
    }

    VideoRowAdapter(Context context, OnClick onClick) {
        this.context = context;
        this.onClick = onClick;
    }

    void setItems(List<VideoItem> values) {
        this.items.clear();
        if (values != null) {
            this.items.addAll(values);
        }
        notifyDataSetChanged();
    }

    void append(List<VideoItem> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        int start = this.items.size();
        this.items.addAll(values);
        notifyItemRangeInserted(start, values.size());
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        VideoRowView row = new VideoRowView(this.context);
        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
        params.topMargin = NativeTheme.dp(this.context, 6.0f);
        row.setLayoutParams(params);
        return new Holder(row);
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public void onBindViewHolder(final Holder holder, int position) {
        final VideoItem item = this.items.get(position);
        holder.row.setItem(item, new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                if (VideoRowAdapter.this.onClick != null) {
                    VideoRowAdapter.this.onClick.onClick(item, holder.row.cover);
                }
            }
        });
    }

    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
    public int getItemCount() {
        return this.items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final VideoRowView row;

        Holder(VideoRowView row) {
            super(row);
            this.row = row;
        }
    }
}
