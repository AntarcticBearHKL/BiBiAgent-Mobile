package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebStorage;
import com.google.common.net.HttpHeaders;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class CookieStore {
    private static final MediaType FORM = MediaType.parse("application/x-www-form-urlencoded; charset=UTF-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(true).connectionPool(new ConnectionPool(10, 5, TimeUnit.MINUTES)).protocols(Collections.singletonList(Protocol.HTTP_1_1)).dns(RobustDns.get()).eventListenerFactory(new NetworkTrace.Factory("api")).build();
    private static final String KEY_BUVID = "buvid";
    private static final String KEY_COOKIES = "cookies";
    private static final String PREFS = "biibiagent_native";
    private static final String TAG = "BiiBiiAgentCookie";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private final Map<String, String> cookies = new LinkedHashMap();
    private final ThreadLocal<Boolean> ensuringBuvid = ThreadLocal.withInitial(new Supplier() {
        final CookieStore f$0 = CookieStore.this; // from class: com.biibiagent.app.CookieStore$$ExternalSyntheticLambda1
        @Override // java.util.function.Supplier
        public final Object get() {
            return CookieStore.lambda$new$0();
        }
    });
    private final SharedPreferences prefs;

    static {
        HTTP.dispatcher().setMaxRequests(64);
        HTTP.dispatcher().setMaxRequestsPerHost(10);
    }

    static void resetNetwork() {
        try {
            HTTP.connectionPool().evictAll();
        } catch (Throwable th) {
        }
        RobustDns.reset();
    }

    static /* synthetic */ Boolean lambda$new$0() {
        return false;
    }

    CookieStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS, 0);
        load();
    }

    private void load() {
        String raw = this.prefs.getString(KEY_COOKIES, "");
        if (TextUtils.isEmpty(raw)) {
            return;
        }
        for (String part : raw.split(";")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2) {
                this.cookies.put(pair[0], pair[1]);
            }
        }
    }

    synchronized String header() {
        StringBuilder out;
        out = new StringBuilder();
        for (Map.Entry<String, String> entry : this.cookies.entrySet()) {
            if (out.length() > 0) {
                out.append("; ");
            }
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.toString();
    }

    synchronized Map<String, String> snapshot() {
        return new LinkedHashMap(this.cookies);
    }

    synchronized boolean loggedIn() {
        String sess;
        sess = this.cookies.get("SESSDATA");
        return (sess == null || sess.isEmpty()) ? false : true;
    }

    synchronized String get(String name) {
        return this.cookies.get(name);
    }

    synchronized void put(String name, String value) {
        if (name != null) {
            if (!name.isEmpty()) {
                this.cookies.put(name, value == null ? "" : value);
                persist();
            }
        }
    }

    synchronized void importHeader(String header) {
        if (header != null) {
            if (!header.isEmpty()) {
                for (String part : header.split(";")) {
                    String[] pair = part.trim().split("=", 2);
                    if (pair.length == 2 && !pair[0].isEmpty()) {
                        this.cookies.put(pair[0].trim(), pair[1].trim());
                    }
                }
                persist();
            }
        }
    }

    synchronized void reload() {
        this.cookies.clear();
        load();
    }

    synchronized void clear() {
        this.cookies.clear();
        this.prefs.edit().remove(KEY_COOKIES).remove(KEY_BUVID).apply();
        clearWebViewCookies(null);
    }

    static void clearWebViewCookies(final Runnable onDone) {
        try {
            final CookieManager manager = CookieManager.getInstance();
            manager.setAcceptCookie(true);
            manager.removeAllCookies(new ValueCallback<Boolean>() {
                @Override // android.webkit.ValueCallback
                public void onReceiveValue(Boolean value) {
                    try {
                        manager.flush();
                    } catch (Throwable ignored) {
                    }
                    try {
                        WebStorage.getInstance().deleteAllData();
                    } catch (Throwable ignored) {
                    }
                    if (onDone != null) {
                        onDone.run();
                    }
                }
            });
            return;
        } catch (Throwable ignored) {
        }
        try {
            WebStorage.getInstance().deleteAllData();
        } catch (Throwable ignored) {
        }
        if (onDone != null) {
            onDone.run();
        }
    }

    private void persist() {
        StringBuilder raw = new StringBuilder();
        for (Map.Entry<String, String> entry : this.cookies.entrySet()) {
            if (raw.length() > 0) {
                raw.append("; ");
            }
            raw.append(entry.getKey()).append('=').append(entry.getValue());
        }
        this.prefs.edit().putString(KEY_COOKIES, raw.toString()).apply();
    }

    void prewarm() {
        Thread thread = new Thread(new Runnable() {
        final CookieStore f$0 = CookieStore.this; // from class: com.biibiagent.app.CookieStore$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                CookieStore.lambda$prewarm$1();
            }
        }, "biibiagent-api-prewarm");
        thread.setDaemon(true);
        thread.start();
    }

    static /* synthetic */ void lambda$prewarm$1() {
        try {
            Request request = new Request.Builder().url("https://api.bilibili.com/x/web-interface/nav").get().header(HttpHeaders.USER_AGENT, UA).header(HttpHeaders.REFERER, "https://www.bilibili.com/").build();
            Call call = HTTP.newCall(request);
            call.timeout().timeout(5L, TimeUnit.SECONDS);
            Response response = call.execute();
            try {
                if (response.body() != null) {
                    response.body().close();
                }
                if (response != null) {
                    response.close();
                }
            } catch (Throwable th) {
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable th2) {
                        th.addSuppressed(th2);
                    }
                }
                throw th;
            }
        } catch (Throwable th3) {
        }
    }

    synchronized void ensureBuvid() {
        Throwable error = null;
        if (this.cookies.containsKey("buvid3")) {
            return;
        }
        if (Boolean.TRUE.equals(this.ensuringBuvid.get())) {
            return;
        }
        this.ensuringBuvid.set(true);
        try {
            String json = request("https://api.bilibili.com/x/frontend/finger/spi", null, null);
            JSONObject data = new JSONObject(json).optJSONObject("data");
            if (data != null) {
                try {
                    String b3 = data.optString("b_3", "");
                    String b4 = data.optString("b_4", "");
                    if (!b3.isEmpty()) {
                        this.cookies.put("buvid3", b3);
                    }
                    if (!b4.isEmpty()) {
                        this.cookies.put("buvid4", b4);
                    }
                    persist();
                    Log.i(TAG, "buvid ready");
                } catch (Throwable th) {
                    error = th;
                    try {
                        String fallback = UUID.randomUUID().toString().replace("-", "") + "infoc";
                        this.cookies.put("buvid3", fallback);
                        persist();
                        Log.w(TAG, "buvid fallback", error);
                        this.ensuringBuvid.set(false);
                    } catch (Throwable th2) {
                        this.ensuringBuvid.set(false);
                        throw th2;
                    }
                }
            }
            this.ensuringBuvid.set(false);
        } catch (Throwable th3) {
            error = th3;
        }
    }

    void absorbSetCookies(Map<String, List<String>> fields) {
        if (fields == null) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : fields.entrySet()) {
            if (entry.getKey() != null && "set-cookie".equalsIgnoreCase(entry.getKey())) {
                for (String value : entry.getValue()) {
                    String[] first = value.split(";", 2)[0].split("=", 2);
                    if (first.length == 2) {
                        this.cookies.put(first[0].trim(), first[1].trim());
                    }
                }
            }
        }
        persist();
    }

    String request(String url, Map<String, String> extraHeaders, String method) throws Exception {
        return request(url, extraHeaders, method, null);
    }

    String request(String url, Map<String, String> extraHeaders, String method, String formBody) throws Exception {
        return request(url, extraHeaders, method, formBody, 0);
    }

    /* JADX WARN: Code duplicated, block: B:110:? A[SYNTHETIC] */
    /* JADX WARN: Code duplicated, block: B:98:0x01a2 A[EXC_TOP_SPLITTER, SYNTHETIC] */
    String requestNoCookies(String url, Map<String, String> extraHeaders, String method) throws Exception {
        return requestInternal(url, extraHeaders, method, null, 0, false);
    }

    String request(String url, Map<String, String> extraHeaders, String method, String formBody, int timeoutMs) throws Exception {
        return requestInternal(url, extraHeaders, method, formBody, timeoutMs, true);
    }

    private String requestInternal(String url, Map<String, String> extraHeaders, String method, String formBody, int timeoutMs, boolean includeCookies) throws Exception {
        Throwable th;
        String host;
        if (includeCookies) ensureBuvid();
        long startedAt = System.currentTimeMillis();
        String verb = method == null ? "GET" : method;
        Request.Builder builder = new Request.Builder().url(url).header(HttpHeaders.USER_AGENT, UA).header(HttpHeaders.REFERER, "https://www.bilibili.com/").header(HttpHeaders.ACCEPT, "application/json, text/plain, */*").header(HttpHeaders.ACCEPT_ENCODING, "gzip, deflate");
        if (includeCookies) {
            String cookie = header();
            if (!cookie.isEmpty()) {
                builder.header(HttpHeaders.COOKIE, cookie);
            }
        }
        if (extraHeaders != null) {
            for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                builder.header(e.getKey(), e.getValue());
            }
        }
        if ("POST".equalsIgnoreCase(verb)) {
            builder.post(RequestBody.create(formBody == null ? "" : formBody, FORM));
        } else {
            builder.method(verb, null);
        }
        Request request = builder.build();
        Response response = null;
        for (int attempt = 0; attempt < 1; attempt++) {
            try {
                Call call = HTTP.newCall(request);
                if (timeoutMs > 0) {
                    call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS);
                }
                response = call.execute();
                break;
            } catch (IOException error) {
                if ((error instanceof InterruptedIOException) || (error instanceof SocketTimeoutException)) {
                    try {
                        HTTP.connectionPool().evictAll();
                    } catch (Throwable th2) {
                    }
                }
                boolean retry = attempt + 1 < 1 && ((error instanceof UnknownHostException) || (error instanceof ConnectException));
                if (!retry) {
                    throw error;
                }
                try {
                    Thread.sleep(200L);
                } catch (InterruptedException e2) {
                    Thread.currentThread().interrupt();
                    throw error;
                }
            }
        }
        if (response == null) {
            throw new IOException("request failed");
        }
        Response responseToClose = response;
        try {
            String text = readBody(responseToClose);
            try {
                absorbSetCookies(responseToClose.headers().toMultimap());
                long elapsed = System.currentTimeMillis() - startedAt;
                if (elapsed >= 150) {
                    try {
                        String host2 = new URL(url).getHost();
                        host = host2;
                    } catch (Throwable th3) {
                        host = url;
                    }
                    try {
                        Log.i(TAG, "request " + host + " " + elapsed + "ms code=" + responseToClose.code() + " bytes=" + text.length());
                    } catch (Throwable th4) {
                        th = th4;
                        if (responseToClose != null) {
                            throw th;
                        }
                        try {
                            responseToClose.close();
                            throw th;
                        } catch (Throwable th5) {
                            th.addSuppressed(th5);
                            throw th;
                        }
                    }
                }
                if (!responseToClose.isSuccessful()) {
                    Log.w(TAG, "HTTP " + responseToClose.code() + " for " + url);
                }
                if (responseToClose != null) {
                    responseToClose.close();
                }
                return text;
            } catch (Throwable th6) {
                th = th6;
                th = th;
                if (responseToClose != null) {
                    throw th;
                }
                responseToClose.close();
                throw th;
            }
        } catch (Throwable th7) {
            th = th7;
        }
        return null;
    }

    private static String readBody(Response response) throws Exception {
        ResponseBody body = response.body();
        byte[] raw = body == null ? new byte[0] : body.bytes();
        String encoding = response.header(HttpHeaders.CONTENT_ENCODING);
        if (encoding != null) {
            String value = encoding.toLowerCase(Locale.ROOT);
            if (value.contains("deflate")) {
                byte[] decoded = null;
                try {
                    decoded = inflate(raw, true);
                } catch (Throwable th) {
                }
                if (decoded == null || decoded.length == 0) {
                    try {
                        decoded = inflate(raw, false);
                    } catch (Throwable th2) {
                    }
                }
                if (decoded != null && decoded.length > 0) {
                    return new String(decoded, StandardCharsets.UTF_8);
                }
            } else if (value.contains("gzip")) {
                try {
                    InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw));
                    try {
                        String str = new String(readAll(in), StandardCharsets.UTF_8);
                        in.close();
                        return str;
                    } catch (Throwable th3) {
                        try {
                            in.close();
                        } catch (Throwable th4) {
                            th3.addSuppressed(th4);
                        }
                        throw th3;
                    }
                } catch (Throwable th5) {
                }
            }
        }
        return new String(raw, StandardCharsets.UTF_8);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (true) {
            int read = in.read(buffer);
            if (read < 0) {
                return out.toByteArray();
            }
            out.write(buffer, 0, read);
        }
    }

    private static byte[] inflate(byte[] data, boolean nowrap) throws Exception {
        int read;
        Inflater inflater = new Inflater(nowrap);
        try {
            inflater.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!inflater.finished() && ((read = inflater.inflate(buffer)) != 0 || (!inflater.needsInput() && !inflater.needsDictionary()))) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            inflater.end();
        }
    }
}
