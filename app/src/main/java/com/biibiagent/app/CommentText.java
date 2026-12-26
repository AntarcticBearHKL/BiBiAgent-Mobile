package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.text.style.ReplacementSpan;
import android.text.style.TypefaceSpan;
import android.util.LruCache;
import android.widget.TextView;
import androidx.media3.common.C;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/* JADX INFO: loaded from: classes3.dex */
final class CommentText {
    private static final LruCache<String, Drawable.ConstantState> CACHE = new LruCache<String, Drawable.ConstantState>(64) {
        /* JADX INFO: Access modifiers changed from: protected */
        @Override // android.util.LruCache
        public int sizeOf(String key, Drawable.ConstantState value) {
            return 1;
        }
    };
    private static final LruCache<String, String> HTML_CACHE = new LruCache<>(256);

    private CommentText() {
    }

    static CharSequence build(Context context, String raw, Map<String, String> emotes, int emoteDp, TextView host) {
        String text = raw == null ? "" : raw;
        if (text.indexOf('<') >= 0 || text.indexOf('&') >= 0) {
            String cached;
            synchronized (HTML_CACHE) {
                cached = HTML_CACHE.get(text);
            }
            if (cached == null) {
                try {
                    cached = Html.fromHtml(text, 0).toString();
                } catch (Throwable th) {
                    cached = text;
                }
                synchronized (HTML_CACHE) {
                    HTML_CACHE.put(text, cached);
                }
            }
            text = cached;
        }
        if (text.isEmpty()) {
            return text;
        }
        Map<String, String> emoteMap = emotes == null ? Collections.<String, String>emptyMap() : emotes;
        List<String> keys = new ArrayList<>(emoteMap.keySet());
        Collections.sort(keys, new Comparator() {
            @Override // java.util.Comparator
            public final int compare(Object obj, Object obj2) {
                return CommentText.lambda$build$0((String) obj, (String) obj2);
            }
        });
        int size = Math.max(1, NativeTheme.dp(context, emoteDp));
        SpannableStringBuilder out = new SpannableStringBuilder();
        int index = 0;
        while (index < text.length()) {
            String matched = null;
            for (String key : keys) {
                if (!key.isEmpty() && text.startsWith(key, index)) {
                    matched = key;
                    break;
                }
            }
            if (matched == null) {
                int emojiEnd = emojiClusterEnd(text, index);
                if (emojiEnd > index) {
                    int start = out.length();
                    out.append(text, index, emojiEnd);
                    // Force the system sans-serif (with color-emoji fallback) so
                    // emoji never inherit the custom rounded CJK typeface.
                    out.setSpan(new TypefaceSpan(C.SANS_SERIF_NAME), start, out.length(), 33);
                    index = emojiEnd;
                } else {
                    int cp = text.codePointAt(index);
                    int count = Character.charCount(cp);
                    out.append(text, index, index + count);
                    index += count;
                }
            } else {
                String url = emoteMap.get(matched);
                if (url != null && !url.isEmpty()) {
                    EmoteDrawable drawable = new EmoteDrawable(host, size);
                    drawable.setBounds(0, 0, size, size);
                    int start2 = out.length();
                    out.append((char) 65532);
                    out.setSpan(new EmoteSpan(drawable, size), start2, start2 + 1, 33);
                    load(context, url, drawable, size);
                    index += matched.length();
                } else {
                    out.append(matched);
                    index += matched.length();
                }
            }
        }
        return out;
    }

    static /* synthetic */ int lambda$build$0(String a, String b) {
        return b.length() - a.length();
    }

    /** End of a full emoji cluster (ZWJ sequences, skin tones, keycaps, variation selectors). */
    private static int emojiClusterEnd(String text, int start) {
        int first = text.codePointAt(start);
        if (!isEmoji(first)) return start;
        int index = start + Character.charCount(first);
        if (isRegionalIndicator(first) && index < text.length()) {
            int second = text.codePointAt(index);
            if (isRegionalIndicator(second)) return index + Character.charCount(second);
        }
        while (index < text.length()) {
            int cp = text.codePointAt(index);
            if (cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3
                || (cp >= 0x1F3FB && cp <= 0x1F3FF)) {
                index += Character.charCount(cp);
                continue;
            }
            if (cp == 0x200D) {
                index += Character.charCount(cp);
                if (index < text.length()) {
                    index += Character.charCount(text.codePointAt(index));
                }
                continue;
            }
            break;
        }
        return index;
    }

    private static boolean isRegionalIndicator(int cp) {
        return cp >= 0x1F1E6 && cp <= 0x1F1FF;
    }

    private static boolean isEmoji(int cp) {
        if (cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049
            || cp == 0x2122 || cp == 0x2139) return true;
        if (cp >= 0x2194 && cp <= 0x21AA) return true;
        if (cp >= 0x231A && cp <= 0x23FF) return true;
        if (cp >= 0x2600 && cp <= 0x27BF) return true;
        if (cp >= 0x2B00 && cp <= 0x2BFF) return true;
        if (cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299) return true;
        if (cp >= 0x1F000 && cp <= 0x1FAFF) return true;
        return cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp == 0x200D;
    }

    private static void load(Context context, final String url, final EmoteDrawable drawable, int size) {
        Drawable.ConstantState cached = CACHE.get(url);
        if (cached != null) {
            Drawable copy = null;
            try {
                copy = cached.newDrawable(context.getResources());
                if (copy == null) copy = cached.newDrawable();
            } catch (Throwable ignored) {
                copy = null;
            }
            if (copy != null) {
                drawable.setImage(copy.mutate());
                return;
            }
        }
        CustomTarget<Drawable> target = new CustomTarget<Drawable>(size, size) {
            @Override // com.bumptech.glide.request.target.Target
            public void onResourceReady(Drawable resource, Transition<? super Drawable> transition) {
                if (resource != null) {
                    Drawable.ConstantState state = resource.getConstantState();
                    if (state != null) CommentText.CACHE.put(url, state);
                }
                drawable.loadTarget = null;
                drawable.setImage(resource);
            }

            @Override // com.bumptech.glide.request.target.Target
            public void onLoadCleared(Drawable placeholder) {
                if (drawable.loadTarget == this) drawable.loadTarget = null;
            }

            @Override // com.bumptech.glide.request.target.Target
            public void onLoadFailed(Drawable errorDrawable) {
                if (drawable.loadTarget == this) drawable.loadTarget = null;
            }
        };
        // Glide only keeps a weak reference to CustomTarget; hold it on the
        // drawable until the request finishes so the image actually arrives.
        drawable.loadTarget = target;
        Glide.with(context)
                .load(ImageGlideModule.imageHost(url))
                .override(size, size)
                .format(com.bumptech.glide.load.DecodeFormat.PREFER_ARGB_8888)
                .disallowHardwareConfig()
                .into(target);
    }

    /**
     * Replacement span that keeps the emote inside the line box. ImageSpan with
     * ALIGN_BASELINE anchors the image to the baseline, and JustifiedTextView
     * clips every line to its line box, so taller emotes were cut off. This span
     * leaves the text line metrics alone and vertically centers the emote
     * between the text's glyph top/bottom, shrinking only if the line is too
     * short to hold it.
     */
    private static final class EmoteSpan extends ReplacementSpan {
        private final EmoteDrawable drawable;
        private final int size;

        EmoteSpan(EmoteDrawable drawable, int size) {
            this.drawable = drawable;
            this.size = size;
        }

        @Override // android.text.style.ReplacementSpan
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            // Do not report the image height through fm: reporting it as the
            // run's ascent made emoji lines grow taller than the surrounding
            // text. The draw pass below fits the emote inside the line instead.
            return this.size;
        }

        @Override // android.text.style.ReplacementSpan
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
                         int top, int y, int bottom, Paint paint) {
            int side = this.size;
            int available = bottom - top;
            if (available > 0 && side > available) {
                side = available;
            }
            if (side <= 0) {
                return;
            }
            Paint.FontMetricsInt fm = paint.getFontMetricsInt();
            float centerY = y + ((fm.ascent + fm.descent) * 0.5f);
            float drawTop = centerY - (side * 0.5f);
            if (drawTop < top) {
                drawTop = top;
            }
            if (drawTop + side > bottom) {
                drawTop = bottom - side;
            }
            int save = canvas.save();
            canvas.translate(x, drawTop);
            if (side != this.size) {
                float scale = side / (float) this.size;
                canvas.scale(scale, scale);
            }
            this.drawable.setBounds(0, 0, this.size, this.size);
            this.drawable.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class EmoteDrawable extends Drawable {
        Drawable image;
        Object loadTarget;
        private final TextView host;
        private final int size;
        private final Rect bounds = new Rect();

        EmoteDrawable(TextView host, int size) {
            this.host = host;
            this.size = size;
        }

        void setImage(Drawable value) {
            if (this.image != null && this.image != value) {
                this.image.setCallback(null);
            }
            this.image = value;
            if (this.image != null) {
                this.image.setCallback(this.host);
                if (this.image instanceof android.graphics.drawable.Animatable) {
                    try {
                        ((android.graphics.drawable.Animatable) this.image).start();
                    } catch (Throwable th) {
                    }
                }
            }
            try {
                if (this.host instanceof JustifiedTextView) {
                    ((JustifiedTextView) this.host).invalidateLineCache();
                }
            } catch (Throwable ignored) {
            }
            invalidateSelf();
            if (this.host != null) {
                try {
                    this.host.invalidate();
                } catch (Throwable th) {
                }
            }
        }

        @Override // android.graphics.drawable.Drawable
        public void draw(Canvas canvas) {
            Drawable value = this.image;
            if (value == null) {
                return;
            }
            this.bounds.set(getBounds());
            value.setBounds(this.bounds);
            value.draw(canvas);
        }

        @Override // android.graphics.drawable.Drawable
        public void setAlpha(int alpha) {
            if (this.image != null) {
                this.image.setAlpha(alpha);
            }
        }

        @Override // android.graphics.drawable.Drawable
        public void setColorFilter(ColorFilter colorFilter) {
            if (this.image != null) {
                this.image.setColorFilter(colorFilter);
            }
        }

        @Override // android.graphics.drawable.Drawable
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override // android.graphics.drawable.Drawable
        public int getIntrinsicWidth() {
            return this.size;
        }

        @Override // android.graphics.drawable.Drawable
        public int getIntrinsicHeight() {
            return this.size;
        }
    }
}
