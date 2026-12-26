package com.biibiagent.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/* Full-screen mandatory login page used as the root content while logged out. */
final class LoginGateView extends FrameLayout {
    private static final String LOGIN_URL = "https://passport.bilibili.com/h5-app/passport/login?gourl=https%3A%2F%2Fwww.bilibili.com%2F";

    interface OnLogin {
        void onLogin();
    }

    private final BiliApi api;
    private final OnLogin onLogin;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ProgressBar progress;
    private final TextView errorLabel;
    private WebView webView;
    private boolean started = false;
    private boolean stopped = false;
    private boolean destroyed = false;
    private final Runnable cookiePoller = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            checkCookies();
        }
    };

    LoginGateView(Context context, BiliApi api, OnLogin onLogin) {
        super(context);
        this.api = api;
        this.onLogin = onLogin;
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        setFocusable(true);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(NativeTheme.background(context));
        column.setPadding(0, 0, 0, navigationBar(context));
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        FrameLayout header = new FrameLayout(context);
        header.setPadding(dp(context, 16.0f),
                statusBar(context) + dp(context, 8.0f),
                dp(context, 16.0f), dp(context, 8.0f));
        column.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(context);
        title.setText("登录 B 站");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(context, 40.0f));
        titleParams.gravity = Gravity.CENTER;
        header.addView(title, titleParams);

        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context));
        column.addView(line, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 0.5f))));

        FrameLayout webHost = new FrameLayout(context);
        column.addView(webHost, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));

        this.webView = new WebView(context);
        this.webView.setBackgroundColor(NativeTheme.background(context));
        WebSettings settings = this.webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(this.webView, true);
        this.webView.setWebChromeClient(new WebChromeClient());
        this.webView.setWebViewClient(new WebViewClient() {
            @Override // android.webkit.WebViewClient
            public void onPageFinished(WebView view, String url) {
                if (LoginGateView.this.destroyed) {
                    return;
                }
                LoginGateView.this.progress.setVisibility(GONE);
                LoginGateView.this.errorLabel.setVisibility(GONE);
                view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='.v-nav-bar-wrapper{display:none!important}.v-nav-bar__placeholder{height:0!important}.login-content{padding-top:8px!important}';document.head.appendChild(s);})();", null);
                LoginGateView.this.checkCookies();
            }

            @Override // android.webkit.WebViewClient
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!LoginGateView.this.destroyed && request != null && request.isForMainFrame()) {
                    LoginGateView.this.showLoadError();
                }
            }
        });
        webHost.addView(this.webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        this.progress = new ProgressBar(context);
        this.progress.setIndeterminate(true);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                dp(context, 32.0f), dp(context, 32.0f));
        progressParams.gravity = Gravity.CENTER;
        webHost.addView(this.progress, progressParams);

        this.errorLabel = new TextView(context);
        this.errorLabel.setTextColor(NativeTheme.secondary(context));
        this.errorLabel.setTextSize(2, 14.0f);
        this.errorLabel.setTypeface(NativeTheme.bodyTypeface());
        this.errorLabel.setGravity(Gravity.CENTER);
        this.errorLabel.setPadding(dp(context, 24.0f), dp(context, 12.0f), dp(context, 24.0f), dp(context, 12.0f));
        this.errorLabel.setText("登录页加载失败，点击重试");
        this.errorLabel.setVisibility(GONE);
        this.errorLabel.setOnClickListener(new OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                LoginGateView.this.retryLoad();
            }
        });
        FrameLayout.LayoutParams errorParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        errorParams.gravity = Gravity.CENTER;
        webHost.addView(this.errorLabel, errorParams);

        if (getWindowToken() == null) {
            // Keep the surface opaque while the WebView paints its first frame.
            setBackgroundColor(NativeTheme.background(context));
        }
    }

    void start() {
        if (this.started || this.stopped || this.destroyed || this.webView == null) {
            return;
        }
        this.started = true;
        this.progress.setVisibility(VISIBLE);
        this.errorLabel.setVisibility(GONE);
        this.webView.loadUrl(LOGIN_URL);
        this.main.postDelayed(this.cookiePoller, 1000L);
    }

    private void retryLoad() {
        if (this.stopped || this.destroyed || this.webView == null) {
            return;
        }
        this.errorLabel.setVisibility(GONE);
        this.progress.setVisibility(VISIBLE);
        this.webView.loadUrl(LOGIN_URL);
        this.main.removeCallbacks(this.cookiePoller);
        this.main.postDelayed(this.cookiePoller, 1000L);
    }

    private void showLoadError() {
        this.progress.setVisibility(GONE);
        this.errorLabel.setVisibility(VISIBLE);
    }

    private void checkCookies() {
        if (this.stopped || this.destroyed) {
            return;
        }
        CookieManager cookies = CookieManager.getInstance();
        String header = cookies.getCookie("https://passport.bilibili.com");
        String www = cookies.getCookie("https://www.bilibili.com");
        if (header == null) {
            header = "";
        }
        if (www != null && !www.isEmpty()) {
            if (!header.isEmpty()) {
                header = header + "; ";
            }
            header = header + www;
        }
        if (!header.contains("SESSDATA=")) {
            this.main.postDelayed(this.cookiePoller, 1000L);
            return;
        }
        this.stopped = true;
        this.main.removeCallbacksAndMessages(null);
        cookies.flush();
        this.api.importCookieHeader(header);
        if (this.onLogin != null) {
            this.onLogin.onLogin();
        }
    }

    void destroy() {
        if (this.destroyed) {
            return;
        }
        this.stopped = true;
        this.destroyed = true;
        this.main.removeCallbacksAndMessages(null);
        if (this.webView != null) {
            try {
                this.webView.stopLoading();
                this.webView.loadUrl("about:blank");
                this.webView.removeAllViews();
                this.webView.destroy();
            } catch (Throwable ignored) {
            }
            this.webView = null;
        }
    }

    private static int dp(Context context, float value) {
        return NativeTheme.dp(context, value);
    }

    private static int statusBar(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : dp(context, 24.0f);
    }

    private static int navigationBar(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : 0;
    }
}
