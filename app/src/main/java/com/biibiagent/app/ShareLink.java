package com.biibiagent.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.PersistableBundle;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bilibili share-text parser ported from the desktop client. It accepts full
 * video URLs, b23.tv / bili2233.cn short links, bvid query parameters, bare
 * BV/av ids and any of those wrapped in share text.
 */
final class ShareLink {
    static final class Target {
        String bvid = "";
        long aid = 0;
        int part = 1;
        long startMs = 0;
    }

    private static final class CacheEntry {
        final Target target;
        final long at;

        CacheEntry(Target target, long at) {
            this.target = target;
            this.at = at;
        }
    }

    private static final String SHARE_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    private static final long SHORT_CACHE_TTL = 10 * 60_000L;
    private static final Map<String, CacheEntry> shortShareCache = new ConcurrentHashMap<>();
    private static volatile String ownClipboardCopy = "";

    private static final Pattern SHARE_VIDEO_RE = Pattern.compile(
        "(?:https?://)?(?:www\\.|m\\.)?bilibili\\.com/video/(BV[0-9A-Za-z]{10}|av(\\d+))([^\\s【】]*)",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_SHORT_RE = Pattern.compile(
        "(?:https?://)?(b23\\.tv|bili2233\\.cn)/([A-Za-z0-9]+)(\\?[^\\s【】]*)?",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_BVID_QUERY_RE = Pattern.compile(
        "[?&]bvid=(BV[0-9A-Za-z]{10})", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_BV_RE = Pattern.compile("\\bBV[0-9A-Za-z]{10}\\b");
    private static final Pattern SHARE_AV_RE = Pattern.compile("\\bav(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_PATH_BV_RE = Pattern.compile("^BV[0-9A-Za-z]{10}$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_PATH_AV_RE = Pattern.compile("^av\\d+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_VIDEO_RE = Pattern.compile(
        "https?://[^\"'<>\\\\\\s]*bilibili\\.com/video/(?:BV[0-9A-Za-z]{10}|av\\d+)[^\"'<>\\\\\\s]*",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_TIME_RE = Pattern.compile(
        "[?&](?:t|start)=([^&#\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_TIME_PART_RE = Pattern.compile("(\\d+)(h|m|s)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARE_GATE_RE = Pattern.compile(
        "b23\\.tv|bili2233\\.cn|bilibili\\.com/video|BV[0-9A-Za-z]{10}", Pattern.CASE_INSENSITIVE);
    private static final Pattern AV_ONLY_RE = Pattern.compile("^\\s*av\\d+\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BILI_TEXT_RE = Pattern.compile("(?:bilibili|B站|哔哩)", Pattern.CASE_INSENSITIVE);

    private ShareLink() {
    }

    static void noteOwnShareCopy(String text) {
        ownClipboardCopy = text == null ? "" : text.trim();
    }

    /** Copy text silently: mark the clip sensitive so Android 13+ skips the preview popup. */
    static boolean copyShareText(Context context, String label, String text) {
        if (context == null) return false;
        ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null) return false;
        try {
            ClipData clip = ClipData.newPlainText(label == null ? "video" : label, text == null ? "" : text);
            try {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
            } catch (Throwable ignored) {
            }
            manager.setPrimaryClip(clip);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isOwnShareCopy(String text) {
        String value = text == null ? "" : text.trim();
        return !value.isEmpty() && value.equals(ownClipboardCopy);
    }

    static void clearOwnShareCopyIfChanged(String text) {
        String value = text == null ? "" : text.trim();
        if (!ownClipboardCopy.isEmpty() && !value.equals(ownClipboardCopy)) {
            ownClipboardCopy = "";
        }
    }

    /** Mirrors the desktop Ctrl+V gate so unrelated clipboard text is ignored. */
    static boolean hasShareCandidate(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        if (SHARE_GATE_RE.matcher(text).find()) return true;
        if (AV_ONLY_RE.matcher(text).matches()) return true;
        return BILI_TEXT_RE.matcher(text).find() && SHARE_AV_RE.matcher(text).find();
    }

    private static int shareQueryNumber(String text, String key) {
        if (text == null || text.isEmpty()) return 0;
        Matcher matcher = Pattern.compile("[?&]" + Pattern.quote(key) + "=(\\d+)", Pattern.CASE_INSENSITIVE)
            .matcher(text);
        if (!matcher.find()) return 0;
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static long shareTimeMs(String text) {
        if (text == null || text.isEmpty()) return 0L;
        Matcher match = SHARE_TIME_RE.matcher(text);
        if (!match.find()) return 0L;
        String raw = Uri.decode(match.group(1));
        if (raw == null) return 0L;
        raw = raw.trim();
        if (raw.matches("\\d+")) {
            try {
                return Long.parseLong(raw) * 1000L;
            } catch (Throwable ignored) {
                return 0L;
            }
        }
        long total = 0L;
        Matcher part = SHARE_TIME_PART_RE.matcher(raw);
        while (part.find()) {
            long amount;
            try {
                amount = Long.parseLong(part.group(1));
            } catch (Throwable ignored) {
                continue;
            }
            String unit = part.group(2).toLowerCase();
            if ("h".equals(unit)) total += amount * 3600L;
            else if ("m".equals(unit)) total += amount * 60L;
            else total += amount;
        }
        return total * 1000L;
    }

    static Target directShareTarget(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher match = SHARE_VIDEO_RE.matcher(text);
        if (!match.find()) return null;
        String id = match.group(1) == null ? "" : match.group(1);
        String tail = match.group(3) == null ? "" : match.group(3);
        int part = shareQueryNumber(tail, "p");
        if (part <= 0) part = 1;
        long startMs = shareTimeMs(tail);
        if (id.length() >= 2 && (id.charAt(0) == 'B' || id.charAt(0) == 'b')
            && (id.charAt(1) == 'V' || id.charAt(1) == 'v')) {
            Target target = new Target();
            target.bvid = id;
            target.part = part;
            target.startMs = startMs;
            return target;
        }
        long aid = 0L;
        try {
            String digits = match.group(2);
            if (digits == null || digits.isEmpty()) {
                digits = id.replaceAll("(?i)^av", "");
            }
            aid = Long.parseLong(digits);
        } catch (Throwable ignored) {
            aid = 0L;
        }
        if (aid <= 0) return null;
        Target target = new Target();
        target.aid = aid;
        target.part = part;
        target.startMs = startMs;
        return target;
    }

    private static HttpURLConnection open(String url, String method, boolean followRedirects) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setInstanceFollowRedirects(followRedirects);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setRequestProperty("User-Agent", SHARE_UA);
        connection.setRequestProperty("Referer", "https://www.bilibili.com/");
        connection.setRequestProperty("Accept", "*/*");
        return connection;
    }

    private static String readBody(HttpURLConnection connection, int maxBytes) throws Exception {
        InputStream input = null;
        try {
            int code = connection.getResponseCode();
            input = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (input == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            while (total < maxBytes) {
                int read = input.read(buffer, 0, Math.min(buffer.length, maxBytes - total));
                if (read <= 0) break;
                out.write(buffer, 0, read);
                total += read;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Target resolveShortShare(String host, String path, String query, int depth) {
        int part = shareQueryNumber(query, "p");
        if (part <= 0) part = 1;
        long startMs = shareTimeMs(query);
        if (SHARE_PATH_BV_RE.matcher(path).matches()) {
            Target target = new Target();
            target.bvid = path;
            target.part = part;
            target.startMs = startMs;
            return target;
        }
        if (SHARE_PATH_AV_RE.matcher(path).matches()) {
            try {
                Target target = new Target();
                target.aid = Long.parseLong(path.replaceAll("(?i)^av", ""));
                target.part = part;
                target.startMs = startMs;
                return target;
            } catch (Throwable ignored) {
                return null;
            }
        }
        String url = "https://" + host + "/" + path + (query == null ? "" : query);
        CacheEntry cached = shortShareCache.get(url);
        if (cached != null && System.currentTimeMillis() - cached.at < SHORT_CACHE_TTL) {
            return cached.target;
        }
        Target resolved = null;
        try {
            HttpURLConnection head = open(url, "HEAD", false);
            try {
                head.getResponseCode();
                String location = head.getHeaderField("Location");
                if (location != null && !location.isEmpty()) {
                    String absolute = new URL(new URL(url), location).toString();
                    Target direct = directShareTarget(absolute);
                    if (direct != null) {
                        resolved = direct;
                    } else {
                        Matcher queryBv = SHARE_BVID_QUERY_RE.matcher(absolute);
                        if (queryBv.find()) {
                            Target target = new Target();
                            target.bvid = queryBv.group(1);
                            target.part = shareQueryNumber(absolute, "p") <= 0 ? 1 : shareQueryNumber(absolute, "p");
                            target.startMs = shareTimeMs(absolute);
                            resolved = target;
                        } else {
                            Matcher next = SHARE_SHORT_RE.matcher(absolute);
                            if (next.find() && depth < 3) {
                                String nextHost = next.group(1);
                                String nextPath = next.group(2);
                                if (!nextHost.equalsIgnoreCase(host) || !nextPath.equals(path)) {
                                    Target nested = resolveShortShare(nextHost.toLowerCase(), nextPath,
                                        next.group(3) == null ? "" : next.group(3), depth + 1);
                                    if (nested != null) resolved = nested;
                                }
                            }
                        }
                    }
                }
            } finally {
                head.disconnect();
            }
        } catch (Throwable ignored) {
            // Fall back to a normal GET below.
        }
        if (resolved == null) {
            HttpURLConnection get = null;
            try {
                get = open(url, "GET", true);
                get.getResponseCode();
                String finalUrl = get.getURL() == null ? "" : get.getURL().toString();
                Target direct = directShareTarget(finalUrl);
                if (direct != null) {
                    resolved = direct;
                } else {
                    String html = readBody(get, 262144);
                    Matcher inline = INLINE_VIDEO_RE.matcher(html);
                    if (inline.find()) {
                        resolved = directShareTarget(inline.group());
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (get != null) get.disconnect();
            }
        }
        if (resolved != null) {
            shortShareCache.put(url, new CacheEntry(resolved, System.currentTimeMillis()));
        }
        return resolved;
    }

    /** Blocking parse + short-link resolution; call from a background thread. */
    static Target resolve(String text) {
        String raw = text == null ? "" : text.trim();
        if (raw.isEmpty()) return null;
        Target direct = directShareTarget(raw);
        if (direct != null) return direct;
        Matcher shortMatch = SHARE_SHORT_RE.matcher(raw);
        if (shortMatch.find()) {
            String host = shortMatch.group(1) == null ? "" : shortMatch.group(1).toLowerCase();
            String path = shortMatch.group(2) == null ? "" : shortMatch.group(2);
            String query = shortMatch.group(3) == null ? "" : shortMatch.group(3);
            Target target = resolveShortShare(host, path, query, 0);
            if (target != null) return target;
        }
        Matcher queryBv = SHARE_BVID_QUERY_RE.matcher(raw);
        if (queryBv.find()) {
            Target target = new Target();
            target.bvid = queryBv.group(1);
            int part = shareQueryNumber(raw, "p");
            target.part = part <= 0 ? 1 : part;
            target.startMs = shareTimeMs(raw);
            return target;
        }
        Matcher bv = SHARE_BV_RE.matcher(raw);
        if (bv.find()) {
            Target target = new Target();
            target.bvid = bv.group();
            return target;
        }
        Matcher av = SHARE_AV_RE.matcher(raw);
        if (av.find()) {
            try {
                Target target = new Target();
                target.aid = Long.parseLong(av.group(1));
                if (target.aid > 0) return target;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
