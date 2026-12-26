package com.biibiagent.app;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/* JADX INFO: loaded from: classes3.dex */
final class ArticleView extends FrameLayout {
    private final WebView webView;

    ArticleView(Context context, long cvid, String articleTitle, Runnable onClose) {
        this(context, cvid > 0 ? "https://www.bilibili.com/read/cv" + cvid : null, articleTitle, onClose);
    }

    ArticleView(Context context, String url, String articleTitle, final Runnable onClose) {
        super(context);
        setBackgroundColor(NativeTheme.background(context));
        int status = statusBar(context);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setPadding(NativeTheme.dp(context, 8.0f), 0, NativeTheme.dp(context, 16.0f), 0);
        header.setBackgroundColor(NativeTheme.background(context));
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 48.0f) + status);
        headerParams.gravity = 48;
        addView(header, headerParams);
        header.setPadding(NativeTheme.dp(context, 8.0f), status, NativeTheme.dp(context, 16.0f), 0);
        ImageView back = new ImageView(context);
        back.setImageResource(R.drawable.ic_chevron_down);
        back.setRotation(90.0f);
        back.setColorFilter(NativeTheme.foreground(context));
        back.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 10.0f));
        back.setOnClickListener(new View.OnClickListener() {
        final ArticleView f$0 = ArticleView.this; // from class: com.biibiagent.app.ArticleView$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ArticleView.lambda$new$0(onClose, view);
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f)));
        TextView title = new TextView(context);
        title.setText((articleTitle == null || articleTitle.isEmpty()) ? "专栏" : articleTitle);
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.boldTypeface());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        titleParams.leftMargin = NativeTheme.dp(context, 4.0f);
        header.addView(title, titleParams);
        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context));
        FrameLayout.LayoutParams lineParams = new FrameLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
        lineParams.gravity = 48;
        lineParams.topMargin = NativeTheme.dp(context, 47.0f) + status;
        addView(line, lineParams);
        this.webView = new WebView(context);
        this.webView.setBackgroundColor(NativeTheme.background(context));
        WebSettings settings = this.webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
        this.webView.setWebViewClient(new WebViewClient() {
            @Override // android.webkit.WebViewClient
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='body{font-weight:500}';document.head.appendChild(s);})();", null);
            }
        });
        FrameLayout.LayoutParams webParams = new FrameLayout.LayoutParams(-1, -1);
        webParams.topMargin = NativeTheme.dp(context, 48.0f) + status;
        addView(this.webView, webParams);
        if (url != null && !url.isEmpty()) {
            this.webView.loadUrl(url);
        }
    }

    static /* synthetic */ void lambda$new$0(Runnable onClose, View v) {
        if (onClose != null) {
            onClose.run();
        }
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void destroy() {
        this.webView.stopLoading();
        this.webView.loadUrl("about:blank");
        this.webView.destroy();
    }

    private static int statusBar(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }
}
