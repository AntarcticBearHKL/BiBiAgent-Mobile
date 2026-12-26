package com.biibiagent.app;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: GitHub Releases updater with optional download-and-overwrite install. */
final class UpdateManager {
    private static final String TAG = "BiiBiiAgentUpdate";
    private static final String REPO = "AntarcticBearHKL/BiiBiiAgent-Mobile";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=30";
    private static final String KEY_AUTO = "github_auto_update";
    private static final String KEY_BETA = "github_beta_update";
    private static final String KEY_LAST_CHECK = "github_last_check";
    private static final long CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final Pattern VERSION_PATTERN = Pattern.compile(
        "^\\s*[vV]?(\\d+(?:\\.\\d+)*)(?:[-._]?([0-9A-Za-z][0-9A-Za-z._-]*))?\\s*$");
    private static final Pattern PRERELEASE_HINT = Pattern.compile(
        "(?i)(alpha|beta|rc|pre|preview|test|dev|nightly)");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static volatile boolean checking;

    static final class VersionInfo {
        final int[] core;
        final String[] pre;
        final boolean valid;

        VersionInfo(int[] core, String[] pre, boolean valid) {
            this.core = core;
            this.pre = pre;
            this.valid = valid;
        }

        boolean isPrerelease() {
            return this.pre.length > 0;
        }
    }

    static final class ReleaseInfo {
        final String apkUrl;
        final String body;
        final String name;
        final boolean prerelease;
        final long size;
        final String tag;
        final VersionInfo version;

        ReleaseInfo(String tag, String name, String body, String apkUrl, long size,
                    VersionInfo version, boolean prerelease) {
            this.tag = tag;
            this.name = name;
            this.body = body;
            this.apkUrl = apkUrl;
            this.size = size;
            this.version = version;
            this.prerelease = prerelease;
        }
    }

    private UpdateManager() {
    }

    static boolean autoUpdate(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_AUTO, false);
    }

    static void setAutoUpdate(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_AUTO, value).apply();
        if (value) {
            check(context, false);
        }
    }

    static boolean betaUpdate(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_BETA, false);
    }

    static void setBetaUpdate(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_BETA, value).apply();
        if (value && autoUpdate(context)) {
            check(context, false);
        }
    }

    static String currentVersion(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null || name.isEmpty() ? "0.0.0" : name;
        } catch (Throwable ignored) {
            return "0.0.0";
        }
    }

    static long currentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    static void autoCheck(Context context) {
        if (!autoUpdate(context)) {
            return;
        }
        long last = NativeTheme.prefs(context).getLong(KEY_LAST_CHECK, 0L);
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            return;
        }
        check(context, false);
    }

    static void manualCheck(Context context) {
        check(context, true);
    }

    private static void check(final Context context, final boolean manual) {
        final Context app = context.getApplicationContext();
        if (checking) {
            if (manual) {
                toast(app, "正在检查更新…");
            }
            return;
        }
        checking = true;
        if (manual) {
            toast(app, "正在检查更新…");
        }
        IO.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final ReleaseInfo latest;
                try {
                    latest = fetchLatest(betaUpdate(app));
                } catch (Throwable error) {
                    Log.w(TAG, "check failed", error);
                    MAIN.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            checking = false;
                            if (manual) {
                                toast(app, "检查更新失败，请稍后重试");
                            }
                        }
                    });
                    return;
                }
                MAIN.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        checking = false;
                        if (latest == null) {
                            if (manual) {
                                toast(app, "检查更新失败，请稍后重试");
                            }
                            return;
                        }
                        NativeTheme.prefs(app).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();
                        if (compareVersions(latest.version, parseVersion(currentVersion(app))) <= 0) {
                            if (manual) {
                                toast(app, "已是最新版本 " + currentVersion(app));
                            }
                            return;
                        }
                        if (!manual && !autoUpdate(app)) {
                            return;
                        }
                        toast(app, (latest.prerelease ? "发现测试版 " : "发现新版本 ")
                            + displayVersion(latest) + "，正在下载…");
                        downloadAndInstall(app, latest);
                    }
                });
            }
        });
    }

    private static ReleaseInfo fetchLatest(boolean includeBeta) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(API).openConnection();
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "BiiBiiAgent-Android");
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(18000);
        try {
            if (connection.getResponseCode() != 200) {
                return null;
            }
            String text = readAll(connection.getInputStream());
            JSONArray releases = new JSONArray(text);
            ReleaseInfo best = null;
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.optJSONObject(i);
                if (release == null || release.optBoolean("draft", false)) {
                    continue;
                }
                String tag = release.optString("tag_name", "");
                VersionInfo version = parseVersion(tag);
                if (!version.valid) {
                    continue;
                }
                boolean prerelease = release.optBoolean("prerelease", false)
                    || version.isPrerelease()
                    || PRERELEASE_HINT.matcher(tag).find();
                if (prerelease && !includeBeta) {
                    continue;
                }
                JSONArray assets = release.optJSONArray("assets");
                if (assets == null) {
                    continue;
                }
                String apkUrl = "";
                long size = 0L;
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject asset = assets.optJSONObject(j);
                    if (asset == null) {
                        continue;
                    }
                    String assetName = asset.optString("name", "");
                    if (assetName.toLowerCase(Locale.US).endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url", "");
                        size = asset.optLong("size", 0L);
                        break;
                    }
                }
                if (apkUrl.isEmpty()) {
                    continue;
                }
                int comparison = best == null ? 1 : compareVersions(version, best.version);
                if (comparison > 0 || (comparison == 0 && best.prerelease && !prerelease)) {
                    String name = release.optString("name", "");
                    if (name.isEmpty()) {
                        name = tag;
                    }
                    best = new ReleaseInfo(tag, name, release.optString("body", ""), apkUrl,
                        size, version, prerelease);
                }
            }
            return best;
        } finally {
            connection.disconnect();
        }
    }

    private static void downloadAndInstall(final Context app, final ReleaseInfo release) {
        IO.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                File file = null;
                try {
                    File dir = new File(app.getCacheDir(), "updates");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IOException("无法创建更新目录");
                    }
                    file = new File(dir, "biibiagent-" + release.tag.replaceAll("[^A-Za-z0-9._-]", "_") + ".apk");
                    if (file.exists() && !file.delete()) {
                        throw new IOException("无法清理旧安装包");
                    }
                    HttpURLConnection connection = (HttpURLConnection) new URL(release.apkUrl).openConnection();
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("Accept", "application/octet-stream");
                    connection.setRequestProperty("User-Agent", "BiiBiiAgent-Android");
                    connection.setConnectTimeout(15000);
                    connection.setReadTimeout(30000);
                    try {
                        if (connection.getResponseCode() != 200) {
                            throw new IOException("HTTP " + connection.getResponseCode());
                        }
                        long total = 0L;
                        InputStream input = connection.getInputStream();
                        FileOutputStream output = new FileOutputStream(file);
                        try {
                            byte[] buffer = new byte[65536];
                            int read;
                            while ((read = input.read(buffer)) != -1) {
                                output.write(buffer, 0, read);
                                total += read;
                            }
                            output.flush();
                        } finally {
                            try {
                                output.close();
                            } catch (Throwable ignored) {
                            }
                            try {
                                input.close();
                            } catch (Throwable ignored) {
                            }
                        }
                        if (total < 524288L) {
                            throw new IOException("安装包过小");
                        }
                    } finally {
                        connection.disconnect();
                    }
                    PackageManager manager = app.getPackageManager();
                    PackageInfo info = manager.getPackageArchiveInfo(file.getAbsolutePath(), 0);
                    if (info == null || !app.getPackageName().equals(info.packageName)) {
                        throw new IOException("安装包无效");
                    }
                    long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                    if (code <= currentVersionCode(app)) {
                        throw new IOException("版本号未提升");
                    }
                    final File ready = file;
                    MAIN.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            toast(app, "下载完成，正在打开安装器…");
                            install(app, ready);
                        }
                    });
                } catch (Throwable error) {
                    Log.w(TAG, "download failed", error);
                    if (file != null && file.exists()) {
                        file.delete();
                    }
                    MAIN.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            toast(app, "更新下载失败，请稍后重试");
                        }
                    });
                }
            }
        });
    }

    private static void install(Context app, File file) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !app.getPackageManager().canRequestPackageInstalls()) {
                toast(app, "请允许安装未知应用后重试");
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName()));
                settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(settings);
                return;
            }
            Uri uri = FileProvider.getUriForFile(app, app.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.setClipData(ClipData.newRawUri("apk", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(intent);
        } catch (Throwable error) {
            Log.w(TAG, "install failed", error);
            toast(app, "无法打开安装器");
        }
    }

    private static String displayVersion(ReleaseInfo release) {
        String value = release.name == null ? "" : release.name.trim();
        return value.isEmpty() ? release.tag : value;
    }

    private static VersionInfo parseVersion(String value) {
        if (value == null) {
            return new VersionInfo(new int[]{0}, new String[0], false);
        }
        Matcher matcher = VERSION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            return new VersionInfo(new int[]{0}, new String[0], false);
        }
        String[] parts = matcher.group(1).split("\\.");
        int[] core = new int[Math.max(3, parts.length)];
        for (int i = 0; i < parts.length; i++) {
            try {
                core[i] = Integer.parseInt(parts[i]);
            } catch (Throwable ignored) {
                core[i] = 0;
            }
        }
        List<String> identifiers = new ArrayList<String>();
        String suffix = matcher.group(2);
        if (suffix != null && !suffix.trim().isEmpty()) {
            for (String piece : suffix.split("[.\\-_]+")) {
                if (!piece.isEmpty()) {
                    identifiers.add(piece);
                }
            }
        }
        return new VersionInfo(core, identifiers.toArray(new String[0]), true);
    }

    private static int compareVersions(VersionInfo left, VersionInfo right) {
        int length = Math.max(left.core.length, right.core.length);
        for (int i = 0; i < length; i++) {
            int a = i < left.core.length ? left.core[i] : 0;
            int b = i < right.core.length ? right.core[i] : 0;
            if (a != b) {
                return a < b ? -1 : 1;
            }
        }
        boolean leftPre = left.pre.length > 0;
        boolean rightPre = right.pre.length > 0;
        if (!leftPre && !rightPre) {
            return 0;
        }
        // A release without a prerelease suffix outranks a beta of the same base.
        if (!leftPre) {
            return 1;
        }
        if (!rightPre) {
            return -1;
        }
        int preLength = Math.max(left.pre.length, right.pre.length);
        for (int i = 0; i < preLength; i++) {
            if (i >= left.pre.length) {
                return -1;
            }
            if (i >= right.pre.length) {
                return 1;
            }
            String a = left.pre[i];
            String b = right.pre[i];
            boolean aNumeric = isNumeric(a);
            boolean bNumeric = isNumeric(b);
            if (aNumeric && bNumeric) {
                long aValue = numericValue(a);
                long bValue = numericValue(b);
                if (aValue != bValue) {
                    return aValue < bValue ? -1 : 1;
                }
            } else if (aNumeric != bNumeric) {
                return aNumeric ? -1 : 1;
            } else {
                int comparison = a.compareToIgnoreCase(b);
                if (comparison != 0) {
                    return comparison < 0 ? -1 : 1;
                }
            }
        }
        return 0;
    }

    private static boolean isNumeric(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static long numericValue(String value) {
        try {
            return Long.parseLong(value);
        } catch (Throwable ignored) {
            return Long.MAX_VALUE;
        }
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toString("UTF-8");
        } finally {
            try {
                input.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void toast(Context context, String text) {
        MAIN.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
