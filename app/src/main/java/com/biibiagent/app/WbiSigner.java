package com.biibiagent.app;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.TreeMap;

/** Shared WBI signing helper for Web endpoints (keys are fetched from /nav). */
final class WbiSigner {
    private static final int[] MIXIN_KEY = {
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };

    private WbiSigner() {
    }

    static String mixinKey(String imgUrl, String subUrl) {
        String raw = fileKey(imgUrl) + fileKey(subUrl);
        if (raw.isEmpty()) return "";
        StringBuilder mixed = new StringBuilder();
        for (int index : MIXIN_KEY) {
            if (index < raw.length()) mixed.append(raw.charAt(index));
        }
        return mixed.length() >= 32 ? mixed.substring(0, 32) : mixed.toString();
    }

    private static String fileKey(String url) {
        if (url == null || url.isEmpty()) return "";
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8.name())
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
        } catch (Exception e) {
            return value == null ? "" : value;
        }
    }

    static String query(TreeMap<String, String> params) {
        StringBuilder out = new StringBuilder();
        for (java.util.Map.Entry<String, String> entry : params.entrySet()) {
            if (out.length() > 0) out.append('&');
            out.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return out.toString();
    }

    /** Returns the encoded query including wts and w_rid. */
    static String sign(TreeMap<String, String> params, String key) {
        String query = query(params);
        long wts = System.currentTimeMillis() / 1000L;
        String signed = query + "&wts=" + wts;
        try {
            String wRid = md5Hex(signed + key);
            return signed + "&w_rid=" + wRid;
        } catch (Exception e) {
            return signed;
        }
    }

    static String md5Hex(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            out.append(Character.forDigit((value >>> 4) & 0xF, 16));
            out.append(Character.forDigit(value & 0xF, 16));
        }
        return out.toString();
    }
}
