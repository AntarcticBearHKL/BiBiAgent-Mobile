package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.Registry;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.engine.cache.LruResourceCache;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;
import com.google.common.net.HttpHeaders;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.Headers;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/* JADX INFO: loaded from: classes3.dex */
@GlideModule
public final class ImageGlideModule extends AppGlideModule {
    private static final String[] IMAGE_HOSTS = {"i0.hdslb.com", "i1.hdslb.com", "i2.hdslb.com"};
    private static final String PREFERRED_IMAGE_HOST = "i1.hdslb.com";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private static volatile OkHttpClient imageClient;

    @Override // com.bumptech.glide.module.AppGlideModule, com.bumptech.glide.module.AppliesOptions
    public void applyOptions(Context context, GlideBuilder builder) {
        builder.setMemoryCache(new LruResourceCache(83886080L));
        builder.setDiskCache(new InternalCacheDiskCacheFactory(context, "glide-image-cache", 268435456L));
        builder.setDefaultRequestOptions(new RequestOptions().diskCacheStrategy(DiskCacheStrategy.ALL).format(DecodeFormat.PREFER_ARGB_8888));
    }

    @Override // com.bumptech.glide.module.LibraryGlideModule, com.bumptech.glide.module.RegistersComponents
    public void registerComponents(Context context, Glide glide, Registry registry) {
        registry.replace(GlideUrl.class, InputStream.class, new OkHttpUrlLoader.Factory(client()));
    }

    @Override // com.bumptech.glide.module.AppGlideModule
    public boolean isManifestParsingEnabled() {
        return false;
    }

    private static OkHttpClient client() {
        OkHttpClient value;
        OkHttpClient value2 = imageClient;
        if (value2 != null) {
            return value2;
        }
        synchronized (ImageGlideModule.class) {
            value = imageClient;
            if (value == null) {
                Dispatcher dispatcher = new Dispatcher();
                dispatcher.setMaxRequests(48);
                dispatcher.setMaxRequestsPerHost(8);
                value = new OkHttpClient.Builder().dispatcher(dispatcher).dns(RobustDns.get()).connectTimeout(10L, TimeUnit.SECONDS).readTimeout(15L, TimeUnit.SECONDS).writeTimeout(15L, TimeUnit.SECONDS).retryOnConnectionFailure(true).connectionPool(new ConnectionPool(16, 5L, TimeUnit.MINUTES)).protocols(Collections.singletonList(Protocol.HTTP_1_1)).eventListener(RouteHealthListener.get()).addInterceptor(new HeadersInterceptor()).addInterceptor(new RetryInterceptor()).build();
                imageClient = value;
            }
        }
        return value;
    }

    static void clearLegacyDiskCacheOnce(Context context) {
        final Context app = context.getApplicationContext();
        final SharedPreferences prefs = app.getSharedPreferences("biibiagent_image_cache", 0);
        if (prefs.getBoolean("prefetch_fix_done", false) && prefs.getBoolean("image_pipeline_v2_done", false)) {
            return;
        }
        try {
            Glide.get(app);
        } catch (Throwable th) {
        }
        Thread thread = new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                ImageGlideModule.lambda$clearLegacyDiskCacheOnce$0(app, prefs);
            }
        }, "biibiagent-glide-cache-fix");
        thread.setDaemon(true);
        thread.start();
    }

    static /* synthetic */ void lambda$clearLegacyDiskCacheOnce$0(Context app, SharedPreferences prefs) {
        try {
            Glide.get(app).clearDiskCache();
            prefs.edit().putBoolean("prefetch_fix_done", true).putBoolean("image_pipeline_v2_done", true).apply();
        } catch (Throwable th) {
        }
    }

    static String imageHost(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        String out = url;
        for (String host : IMAGE_HOSTS) {
            if (out.contains("://" + host + "/")) {
                return out.replace("://" + host + "/", "://" + PREFERRED_IMAGE_HOST + "/");
            }
        }
        return out;
    }

    static String commentImageUrl(String url, int size) {
        String out = imageHost(url);
        if (out == null || out.isEmpty() || out.contains("@")) {
            return out;
        }
        if (out.toLowerCase(Locale.ROOT).contains(".gif")) {
            return out;
        }
        int query = out.indexOf('?');
        String base = query >= 0 ? out.substring(0, query) : out;
        String tail = query >= 0 ? out.substring(query) : "";
        int safeSize = Math.max(64, Math.min(2048, size));
        return base + "@" + safeSize + "w_" + safeSize + "h.webp" + tail;
    }

    static void prewarm() {        Thread thread = new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                ImageGlideModule.lambda$prewarm$1();
            }
        }, "biibiagent-image-prewarm");
        thread.setDaemon(true);
        thread.start();
    }

    static /* synthetic */ void lambda$prewarm$1() {
        try {
            Call call = client().newCall(new Request.Builder().url("https://i0.hdslb.com/").head().build());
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

    static void resetNetwork() {
        OkHttpClient value = imageClient;
        if (value != null) {
            try {
                value.connectionPool().evictAll();
            } catch (Throwable th) {
            }
        }
    }

    private static final class HeadersInterceptor implements Interceptor {
        private HeadersInterceptor() {
        }

        @Override // okhttp3.Interceptor
        public Response intercept(Interceptor.Chain chain) throws IOException {
            return chain.proceed(chain.request().newBuilder().header(HttpHeaders.USER_AGENT, ImageGlideModule.USER_AGENT).header(HttpHeaders.REFERER, "https://www.bilibili.com/").header(HttpHeaders.ACCEPT, "image/webp,image/*,*/*;q=0.8").build());
        }
    }

    private static final class RetryInterceptor implements Interceptor {
        private RetryInterceptor() {
        }

        @Override // okhttp3.Interceptor
        public Response intercept(Interceptor.Chain chain) throws IOException {
            Request request = chain.request();
            IOException last = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    Response response = chain.proceed(request);
                    if (response.isSuccessful()) {
                        return response;
                    }
                    // OkHttp does not allow another call on this chain while the
                    // previous response is still open, so snapshot and close it
                    // before trying the alternate image hosts.
                    Request responseRequest = response.request();
                    Protocol responseProtocol = response.protocol();
                    int responseCode = response.code();
                    String responseMessage = response.message();
                    Headers responseHeaders = response.headers();
                    response.close();
                    Response alternate = tryAlternateHosts(chain, request);
                    if (alternate != null) {
                        return alternate;
                    }
                    if (responseCode >= 500 && attempt != 2) {
                        continue;
                    }
                    return new Response.Builder()
                        .request(responseRequest)
                        .protocol(responseProtocol)
                        .code(responseCode)
                        .message(responseMessage)
                        .headers(responseHeaders)
                        .body(ResponseBody.create(MediaType.parse("image/*"), new byte[0]))
                        .build();
                } catch (IOException error) {
                    last = error;
                    Response alternate2 = tryAlternateHosts(chain, request);
                    if (alternate2 != null) {
                        return alternate2;
                    }
                    if (attempt == 2) {
                        throw error;
                    }
                }
                try {
                    Thread.sleep(400L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (last != null) {
                        throw last;
                    }
                    throw new IOException("image retry interrupted");
                }
            }
            if (last == null) {
                throw new IOException("image request failed");
            }
            throw last;
        }

        private static Response tryAlternateHosts(Interceptor.Chain chain, Request original) {
            String host = original.url().host();
            if (host == null) {
                return null;
            }
            boolean imageHost = false;
            for (String str : ImageGlideModule.IMAGE_HOSTS) {
                if (str.equals(host)) {
                    imageHost = true;
                    break;
                }
            }
            if (!imageHost) {
                return null;
            }
            for (String value : ImageGlideModule.IMAGE_HOSTS) {
                if (!value.equals(host)) {
                    try {
                        Request retry = original.newBuilder().url(original.url().newBuilder().host(value).build()).build();
                        Response response = chain.proceed(retry);
                        if (response.isSuccessful()) {
                            return response;
                        }
                        response.close();
                    } catch (IOException e) {
                    }
                }
            }
            return null;
        }
    }
}
