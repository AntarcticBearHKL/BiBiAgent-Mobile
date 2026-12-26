package com.biibiagent.app;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;

/* JADX INFO: loaded from: classes3.dex */
final class VideoPageView extends FrameLayout {
    private final ImageView avatar;
    private final ImageView cover;
    private VideoItem item;
    final FrameLayout mediaHost;
    private Runnable onAvatar;
    private Runnable onOpen;
    private final TextView owner;
    private final TextView play;
    private final TextView time;
    private final TextView title;

    VideoPageView(Context context) {
        super(context);
        setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        setClipChildren(true);
        this.cover = new ImageView(context);
        this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.cover.setBackgroundColor(-15461356);
        addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
        this.mediaHost = new FrameLayout(context);
        this.mediaHost.setBackgroundColor(0);
        addView(this.mediaHost, new FrameLayout.LayoutParams(-1, -1));
        View gradient = new View(context);
        Drawable shade = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{-587202560, 1711276032, 0});
        gradient.setBackground(shade);
        addView(gradient, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(-1291845632);
        float radius = NativeTheme.dp(context, 18.0f);
        panelBg.setCornerRadii(new float[]{0.0f, 0.0f, 0.0f, 0.0f, radius, radius, radius, radius});
        panelBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), 587202559);
        linearLayout.setBackground(panelBg);
        linearLayout.setPadding(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 14.0f));
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(-1, -2);
        panelParams.gravity = 80;
        panelParams.bottomMargin = NativeTheme.dp(context, 76.0f);
        addView(linearLayout, panelParams);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        linearLayout.addView(header, new LinearLayout.LayoutParams(-1, -2));
        this.avatar = new ImageView(context);
        this.avatar.setBackground(NativeTheme.circle(587202559));
        this.avatar.setClipToOutline(true);
        header.addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 50.0f), NativeTheme.dp(context, 50.0f)));
        this.avatar.setOnClickListener(new View.OnClickListener() {
        final VideoPageView f$0 = VideoPageView.this; // from class: com.biibiagent.app.VideoPageView$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(view);
            }
        });
        this.title = new TextView(context);
        this.title.setTextColor(-1);
        this.title.setTextSize(2, 17.0f);
        this.title.setTypeface(NativeTheme.titleTypeface());
        this.title.setMaxLines(2);
        this.title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        titleParams.leftMargin = NativeTheme.dp(context, 12.0f);
        header.addView(this.title, titleParams);
        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(0);
        footer.setGravity(16);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = NativeTheme.dp(context, 12.0f);
        linearLayout.addView(footer, footerParams);
        this.owner = new TextView(context);
        this.owner.setTextColor(-1275068417);
        this.owner.setTextSize(2, 12.0f);
        this.owner.setTypeface(NativeTheme.bodyTypeface());
        this.owner.setSingleLine(true);
        this.owner.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(this.owner, new LinearLayout.LayoutParams(0, -2, 1.0f));
        this.play = new TextView(context);
        this.play.setTextSize(2, 12.0f);
        this.play.setTypeface(NativeTheme.numberTypeface());
        this.play.setGravity(17);
        footer.addView(this.play, new LinearLayout.LayoutParams(0, -2, 1.0f));
        this.time = new TextView(context);
        this.time.setTextColor(-1275068417);
        this.time.setTextSize(2, 12.0f);
        this.time.setTypeface(NativeTheme.numberTypeface());
        this.time.setGravity(GravityCompat.END);
        footer.addView(this.time, new LinearLayout.LayoutParams(0, -2, 1.0f));
        setOnClickListener(new View.OnClickListener() {
        final VideoPageView f$0 = VideoPageView.this; // from class: com.biibiagent.app.VideoPageView$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(view);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        final VideoPageView f$0 = VideoPageView.this;
        if (this.onAvatar != null) {
            this.onAvatar.run();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(View v) {
        final VideoPageView f$0 = VideoPageView.this;
        if (this.onOpen != null) {
            this.onOpen.run();
        }
    }

    void setItem(VideoItem value, Runnable avatarAction, Runnable openAction) {
        this.item = value;
        this.onAvatar = avatarAction;
        this.onOpen = openAction;
        this.title.setText(value.title);
        this.owner.setText(value.owner);
        this.play.setText(value.playText);
        this.play.setTextColor(NativeTheme.playColor(getContext(), value.play));
        this.time.setText(value.duration);
        Glide.with(this).load(value.pic).centerCrop().into(this.cover);
        if (value.ownerFace == null || value.ownerFace.isEmpty()) {
            this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
        } else {
            Glide.with(this).load(value.ownerFace).transform(new CircleCrop()).into(this.avatar);
        }
    }

    VideoItem item() {
        return this.item;
    }
}
