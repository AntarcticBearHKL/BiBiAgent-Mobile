package com.biibiagent.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

/* JADX INFO: loaded from: classes3.dex */
final class LoginDialog {
    private static final String LOGIN_URL = "https://passport.bilibili.com/h5-app/passport/login?gourl=https%3A%2F%2Fwww.bilibili.com%2F";
    private final BiliApi api;
    private final Dialog dialog;
    private final boolean mandatory;
    private final OnLogin onLogin;
    private WebView webView;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean stopped = false;

    interface OnLogin {
        void onLogin();
    }

    static void show(Context context, BiliApi api, OnLogin onLogin) {
        show(context, api, onLogin, false);
    }

    static void show(Context context, BiliApi api, OnLogin onLogin, boolean mandatory) {
        new LoginDialog(context, api, onLogin, mandatory).start();
    }

    private LoginDialog(Context context, BiliApi api, OnLogin onLogin, boolean mandatory) {
        this.api = api;
        this.onLogin = onLogin;
        this.mandatory = mandatory;
        this.dialog = new SideLyingDialog(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.dialog.requestWindowFeature(1);
        this.dialog.setCancelable(!mandatory);
        this.dialog.setCanceledOnTouchOutside(false);
        if (this.dialog.getWindow() != null) {
            this.dialog.getWindow().setBackgroundDrawable(new ColorDrawable(NativeTheme.background(context)));
            this.dialog.getWindow().setStatusBarColor(0);
            this.dialog.getWindow().setNavigationBarColor(NativeTheme.background(context));
        }
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(NativeTheme.background(context));
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setPadding(NativeTheme.dp(context, 16.0f), statusBar(context) + NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 8.0f));
        linearLayout.addView(header, new LinearLayout.LayoutParams(-1, -2));
        View leftSpacer = new View(context);
        header.addView(leftSpacer, new LinearLayout.LayoutParams(NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f)));
        TextView title = new TextView(context);
        title.setText("登录 B 站");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setGravity(17);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, NativeTheme.dp(context, 40.0f), 1.0f);
        header.addView(title, titleParams);
        if (mandatory) {
            View spacer = new View(context);
            header.addView(spacer, new LinearLayout.LayoutParams(NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f)));
        } else {
            TextView close = new TextView(context);
            close.setText("×");
            close.setTextColor(NativeTheme.secondary(context));
            close.setTextSize(2, 24.0f);
            close.setTypeface(NativeTheme.bodyTypeface());
            close.setGravity(17);
            close.setOnClickListener(new View.OnClickListener() {
        final LoginDialog f$0 = LoginDialog.this; // from class: com.biibiagent.app.LoginDialog$$ExternalSyntheticLambda1
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$0(view);
                }
            });
            header.addView(close, new LinearLayout.LayoutParams(NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f)));
        }
        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context));
        linearLayout.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f))));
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
        final LoginDialog f$0 = LoginDialog.this; // from class: com.biibiagent.app.LoginDialog.1
            @Override // android.webkit.WebViewClient
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='.v-nav-bar-wrapper{display:none!important}.v-nav-bar__placeholder{height:0!important}.login-content{padding-top:8px!important}';document.head.appendChild(s);})();", null);
                LoginDialog.this.checkCookies();
            }
        });
        linearLayout.addView(this.webView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.dialog.setContentView(linearLayout);
        if (mandatory) {
            this.dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
        final LoginDialog f$0 = LoginDialog.this; // from class: com.biibiagent.app.LoginDialog$$ExternalSyntheticLambda2
                @Override // android.content.DialogInterface.OnKeyListener
                public final boolean onKey(DialogInterface dialogInterface, int i, KeyEvent keyEvent) {
                    return LoginDialog.lambda$new$1(dialogInterface, i, keyEvent);
                }
            });
        }
        this.dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
        final LoginDialog f$0 = LoginDialog.this; // from class: com.biibiagent.app.LoginDialog$$ExternalSyntheticLambda3
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(DialogInterface dialogInterface) {
                this.f$0.lambda$new$2(dialogInterface);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        dismiss();
    }

    static /* synthetic */ boolean lambda$new$1(DialogInterface d, int keyCode, KeyEvent event) {
        return keyCode == 4;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$2(DialogInterface d) {
        stop();
    }

    private void start() {
        this.dialog.show();
        this.webView.loadUrl(LOGIN_URL);
        this.main.postDelayed(new LoginDialog$$ExternalSyntheticLambda0(this), 1000L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void checkCookies() {
        if (this.stopped) {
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
            this.main.postDelayed(new LoginDialog$$ExternalSyntheticLambda0(this), 1000L);
            return;
        }
        cookies.flush();
        this.api.importCookieHeader(header);
        if (this.onLogin != null) {
            this.onLogin.onLogin();
        }
        dismiss();
    }

    private void stop() {
        this.stopped = true;
        this.main.removeCallbacksAndMessages(null);
        if (this.webView != null) {
            this.webView.stopLoading();
            this.webView.loadUrl("about:blank");
            this.webView.removeAllViews();
            this.webView.destroy();
            this.webView = null;
        }
    }

    private void dismiss() {
        if (this.stopped) {
            return;
        }
        stop();
        if (this.dialog.isShowing()) {
            this.dialog.dismiss();
        }
    }

    private static int statusBar(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }
}
