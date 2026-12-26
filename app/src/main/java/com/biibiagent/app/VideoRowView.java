package com.biibiagent.app;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.GravityCompat;
import com.bumptech.glide.Glide;

/* Shared video row used by the player recommendations and search results. */
final class VideoRowView extends LinearLayout {
    final ImageView cover;
    private final TextView duration;
    private final TextView fresh;
    private final TextView owner;
    private final TextView play;
    private final TextView title;

    VideoRowView(Context context) {
        super(context);
        setOrientation(0);
        setGravity(48);
        setPadding(0, NativeTheme.dp(context, 6.0f), 0, NativeTheme.dp(context, 6.0f));

        FrameLayout thumb = new FrameLayout(context);
        thumb.setBackground(NativeTheme.rounded(NativeTheme.mediaPlaceholder(context), NativeTheme.videoCornerRadius(context)));
        thumb.setClipToOutline(true);
        addView(thumb, new LinearLayout.LayoutParams(NativeTheme.dp(context, 132.0f), NativeTheme.dp(context, 74.0f)));

        this.cover = new ImageView(context);
        this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(this.cover, new FrameLayout.LayoutParams(-1, -1));

        this.duration = new TextView(context);
        this.duration.setTextColor(-1);
        this.duration.setTextSize(2, 11.0f);
        this.duration.setTypeface(NativeTheme.numberTypeface());
        this.duration.setPadding(NativeTheme.dp(context, 4.0f), 0, NativeTheme.dp(context, 4.0f), 0);
        this.duration.setBackground(NativeTheme.rounded(-1291845632, NativeTheme.dp(context, 4.0f)));
        FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, -2);
        durationParams.gravity = 8388693;
        durationParams.rightMargin = NativeTheme.dp(context, 4.0f);
        durationParams.bottomMargin = NativeTheme.dp(context, 4.0f);
        thumb.addView(this.duration, durationParams);

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(1);
        copy.setMinimumHeight(NativeTheme.dp(context, 74.0f));
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        copyParams.leftMargin = NativeTheme.dp(context, 10.0f);
        addView(copy, copyParams);

        this.title = new TextView(context);
        this.title.setTextColor(NativeTheme.foreground(context));
        this.title.setTextSize(2, 14.0f);
        this.title.setTypeface(NativeTheme.bodyTypeface());
        this.title.setMaxLines(2);
        this.title.setEllipsize(TextUtils.TruncateAt.END);
        NativeTheme.applyIosLineHeight(this.title, 17.0f);
        copy.addView(this.title, new LinearLayout.LayoutParams(-1, -2));

        this.owner = new TextView(context);
        this.owner.setTextColor(NativeTheme.secondary(context));
        this.owner.setTextSize(2, 11.0f);
        this.owner.setTypeface(NativeTheme.bodyTypeface());
        this.owner.setSingleLine(true);
        this.owner.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ownerParams = new LinearLayout.LayoutParams(-1, -2);
        ownerParams.topMargin = NativeTheme.dp(context, 3.0f);
        copy.addView(this.owner, ownerParams);

        View spacer = new View(context);
        copy.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1.0f));

        LinearLayout metaRow = new LinearLayout(context);
        metaRow.setOrientation(0);
        metaRow.setGravity(16);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = NativeTheme.dp(context, 4.0f);
        copy.addView(metaRow, metaParams);

        this.play = new TextView(context);
        this.play.setTextSize(2, 11.0f);
        this.play.setTypeface(NativeTheme.bodyTypeface());
        this.play.setSingleLine(true);
        metaRow.addView(this.play);

        View metaGap = new View(context);
        metaRow.addView(metaGap, new LinearLayout.LayoutParams(0, 1, 1.0f));

        this.fresh = new TextView(context);
        this.fresh.setTextSize(2, 11.0f);
        this.fresh.setTypeface(NativeTheme.bodyTypeface());
        this.fresh.setSingleLine(true);
        this.fresh.setGravity(GravityCompat.END);
        metaRow.addView(this.fresh);
    }

    void setItem(final VideoItem video, final Runnable open) {
        this.title.setText(video.title);
        this.owner.setText(video.owner == null ? "" : video.owner);
        this.owner.setVisibility(this.owner.getText().length() == 0 ? 8 : 0);
        this.duration.setText(video.duration);
        this.play.setTextColor(NativeTheme.playColor(getContext(), video.play));
        this.play.setText(NativeTheme.count(Math.max(0L, video.play)) + "播放");
        this.play.setVisibility(0);
        this.fresh.setText(NativeTheme.freshness(video.pubdate));
        this.fresh.setTextColor(NativeTheme.freshnessColor(video.pubdate));
        this.fresh.setVisibility(this.fresh.getText().length() == 0 ? 8 : 0);
        Glide.with(this).load(video.pic).centerCrop().into(this.cover);
        setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                if (open != null) {
                    open.run();
                }
            }
        });
    }
}
