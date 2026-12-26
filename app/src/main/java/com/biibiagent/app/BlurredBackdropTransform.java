package com.biibiagent.app;

import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Tiny downsampled, box-blurred backdrop used by full-screen Douyin-style feed
 * pages instead of a full-screen GPU RenderEffect (much cheaper while scrolling).
 */
final class BlurredBackdropTransform extends BitmapTransformation {
    static final BlurredBackdropTransform INSTANCE = new BlurredBackdropTransform();
    private static final String ID = "com.biibiagent.app.BlurredBackdropTransform.v1";
    private static final byte[] ID_BYTES = ID.getBytes(StandardCharsets.UTF_8);

    private BlurredBackdropTransform() {
    }

    @Override
    protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap toTransform,
                               int outWidth, int outHeight) {
        int width = toTransform.getWidth();
        int height = toTransform.getHeight();
        if (width <= 1 || height <= 1) {
            return toTransform;
        }
        int[] pixels = new int[width * height];
        int[] temp = new int[width * height];
        toTransform.getPixels(pixels, 0, width, 0, 0, width, height);
        int radius = Math.max(2, Math.min(width, height) / 8);
        blurHorizontal(pixels, temp, width, height, radius);
        blurVertical(temp, pixels, width, height, radius);
        int radius2 = Math.max(1, radius / 2);
        blurHorizontal(pixels, temp, width, height, radius2);
        blurVertical(temp, pixels, width, height, radius2);
        Bitmap out = pool.get(width, height, Bitmap.Config.ARGB_8888);
        if (out == null) {
            out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        return out;
    }

    private static void blurHorizontal(int[] src, int[] dst, int w, int h, int radius) {
        int window = radius * 2 + 1;
        for (int y = 0; y < h; y += 1) {
            int row = y * w;
            int a = 0, r = 0, g = 0, b = 0;
            for (int k = -radius; k <= radius; k += 1) {
                int x = k < 0 ? 0 : Math.min(w - 1, k);
                int c = src[row + x];
                a += c >>> 24;
                r += (c >> 16) & 255;
                g += (c >> 8) & 255;
                b += c & 255;
            }
            for (int x = 0; x < w; x += 1) {
                dst[row + x] = ((a / window) << 24) | ((r / window) << 16)
                    | ((g / window) << 8) | (b / window);
                int add = Math.min(w - 1, x + radius + 1);
                int remove = Math.max(0, x - radius);
                int ca = src[row + add];
                int cr = src[row + remove];
                a += (ca >>> 24) - (cr >>> 24);
                r += ((ca >> 16) & 255) - ((cr >> 16) & 255);
                g += ((ca >> 8) & 255) - ((cr >> 8) & 255);
                b += (ca & 255) - (cr & 255);
            }
        }
    }

    private static void blurVertical(int[] src, int[] dst, int w, int h, int radius) {
        int window = radius * 2 + 1;
        for (int x = 0; x < w; x += 1) {
            int a = 0, r = 0, g = 0, b = 0;
            for (int k = -radius; k <= radius; k += 1) {
                int y = k < 0 ? 0 : Math.min(h - 1, k);
                int c = src[y * w + x];
                a += c >>> 24;
                r += (c >> 16) & 255;
                g += (c >> 8) & 255;
                b += c & 255;
            }
            for (int y = 0; y < h; y += 1) {
                dst[y * w + x] = ((a / window) << 24) | ((r / window) << 16)
                    | ((g / window) << 8) | (b / window);
                int add = Math.min(h - 1, y + radius + 1);
                int remove = Math.max(0, y - radius);
                int ca = src[add * w + x];
                int cr = src[remove * w + x];
                a += (ca >>> 24) - (cr >>> 24);
                r += ((ca >> 16) & 255) - ((cr >> 16) & 255);
                g += ((ca >> 8) & 255) - ((cr >> 8) & 255);
                b += (ca & 255) - (cr & 255);
            }
        }
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        messageDigest.update(ID_BYTES);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BlurredBackdropTransform;
    }

    @Override
    public int hashCode() {
        return ID.hashCode();
    }
}
